package com.nuvio.app.features.downloads

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlin.math.ceil
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
internal data class HlsDownloadCheckpoint(
    val identity: String,
    val segments: Int,
    val bytes: Long,
)

private const val MAX_PLAYLIST_BYTES = 4L * 1024L * 1024L
private const val MAX_PLAYLIST_DEPTH = 4

/**
 * Saves an unencrypted VOD HLS playlist as one local transport-stream file.
 *
 * Segment progress is checkpointed next to the partial file, so a retry or a
 * process restart resumes at the first segment that was not committed instead
 * of downloading the playlist again. A checkpoint is only trusted when it
 * matches the current playlist identity and does not claim more bytes than the
 * partial file actually holds.
 */
internal suspend fun transferAndroidHlsDownload(
    item: DownloadItem,
    directory: File,
    client: OkHttpClient = downloadHttpClient,
    onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
): File = coroutineScope {
    require(File(item.fileName).name == item.fileName && item.fileName.isNotBlank())
    check(directory.isDirectory || directory.mkdirs()) { "Cannot create downloads directory" }

    val partial = File(directory, "${item.fileName}.part")
    val checkpointFile = File(directory, "${item.fileName}.part.json")

    val playlist = loadHlsPlaylist(item.sourceUrl, item.sourceHeaders, client)
    val checkpoint = readHlsCheckpoint(checkpointFile)
        ?.takeIf { saved ->
            saved.identity == playlist.identity &&
                saved.segments in 0..playlist.segmentUrls.size &&
                saved.bytes >= 0L &&
                saved.bytes <= partial.length()
        }
    var writtenBytes = checkpoint?.bytes ?: 0L
    var nextSegment = checkpoint?.segments ?: 0

    // RandomAccessFile never truncates on open, so a resumed checkpoint keeps prefix bytes.
    RandomAccessFile(partial, "rw").use { output ->
        output.setLength(writtenBytes)
        output.seek(writtenBytes)
        if (writtenBytes == 0L) {
            playlist.initSegmentUrl?.let { initUrl ->
                val initBytes = fetchHlsBytes(client, initUrl, item.sourceHeaders, maxBytes = null)
                if (initBytes.isEmpty()) throw IOException("HLS initialization segment is empty")
                requireAndroidDownloadSpace(directory, initBytes.size.toLong())
                output.write(initBytes)
                writtenBytes += initBytes.size
                writeHlsCheckpoint(
                    checkpointFile,
                    HlsDownloadCheckpoint(playlist.identity, segments = 0, bytes = writtenBytes),
                )
            }
        }
        onProgress(writtenBytes, null)
        while (nextSegment < playlist.segmentUrls.size) {
            ensureActive()
            val segment = fetchHlsBytes(
                client = client,
                url = playlist.segmentUrls[nextSegment],
                headers = item.sourceHeaders,
                maxBytes = null,
            )
            if (segment.isEmpty()) throw IOException("HLS segment is empty")
            requireAndroidDownloadSpace(directory, segment.size.toLong())
            output.write(segment)
            writtenBytes += segment.size
            nextSegment += 1
            writeHlsCheckpoint(
                checkpointFile,
                HlsDownloadCheckpoint(playlist.identity, segments = nextSegment, bytes = writtenBytes),
            )
            onProgress(writtenBytes, null)
        }
        output.fd.sync()
    }
    partial
}

private val estimateHlsClient by lazy {
    downloadHttpClient.newBuilder().callTimeout(6, TimeUnit.SECONDS).build()
}

internal suspend fun estimateAndroidHlsBytes(url: String, headers: Map<String, String>): Long? = coroutineScope {
    val playlist = loadHlsPlaylist(url, headers, estimateHlsClient)
    val segments = playlist.segmentUrls
    val last = segments.lastIndex
    val samples = listOf(last / 4, last / 2, last - last / 4).distinct().map { segments[it] }
    val sampleSizes = samples.map { segment ->
        async { estimateDirectDownloadBytes(segment, headers) }
    }.awaitAll().filterNotNull()
    if (sampleSizes.isEmpty()) return@coroutineScope null
    val initialization = playlist.initSegmentUrl?.let { estimateDirectDownloadBytes(it, headers) } ?: 0L
    // Sample across the playlist to estimate variable bitrate videos without downloading segments.
    ceil(sampleSizes.average() * segments.size + initialization).toLong()
}

private suspend fun loadHlsPlaylist(
    sourceUrl: String,
    headers: Map<String, String>,
    client: OkHttpClient,
): HlsMediaPlaylist {
    var url = sourceUrl.trim().toHttpUrlOrNull()
        ?: throw HlsDownloadUnsupportedException("HLS URL is invalid")
    repeat(MAX_PLAYLIST_DEPTH) {
        val content = fetchHlsBytes(client, url.toString(), headers, maxBytes = MAX_PLAYLIST_BYTES)
            .decodeToString()
        val variant = hlsVariantUrl(content, url)
        if (variant == null) return parseHlsMediaPlaylist(content, url)
        url = variant.toHttpUrlOrNull()
            ?: throw HlsDownloadUnsupportedException("HLS variant URL is invalid")
    }
    throw HlsDownloadUnsupportedException("HLS playlist nesting is too deep")
}

private suspend fun fetchHlsBytes(
    client: OkHttpClient,
    url: String,
    headers: Map<String, String>,
    maxBytes: Long?,
): ByteArray = coroutineScope {
    val activeCall = AtomicReference<Call?>()
    val request = async(Dispatchers.IO) {
        val httpRequest = Request.Builder().url(url).apply {
            headers.forEach { (key, value) ->
                if (!key.equals("Range", true) && !key.equals("If-Range", true) &&
                    !key.equals("Accept-Encoding", true)) header(key, value)
            }
            header("Accept-Encoding", "identity")
        }.build()
        val call = client.newCall(httpRequest)
        activeCall.set(call)
        ensureActive()
        call.execute().use { response ->
            if (!response.isSuccessful) throw DownloadHttpException(response.code)
            val body = response.body ?: throw IOException("HLS response is empty")
            val declaredLength = body.contentLength().takeIf { it >= 0L }
            if (maxBytes != null && declaredLength != null && declaredLength > maxBytes) {
                throw HlsDownloadUnsupportedException("HLS playlist is too large")
            }
            val output = ByteArrayOutputStream(declaredLength?.coerceAtMost(1L * 1024L * 1024L)?.toInt() ?: 8 * 1024)
            var total = 0L
            body.byteStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read == -1) break
                    total += read
                    if (maxBytes != null && total > maxBytes) {
                        throw HlsDownloadUnsupportedException("HLS playlist is too large")
                    }
                    output.write(buffer, 0, read)
                }
            }
            if (declaredLength != null && total != declaredLength) {
                throw IOException("HLS response ended before all bytes were received")
            }
            output.toByteArray()
        }
    }
    try {
        request.await()
    } finally {
        // Closing a cancelled HTTP call unblocks its read; the caller then sees the cancellation.
        activeCall.get()?.cancel()
    }
}

private val hlsCheckpointJson = Json { ignoreUnknownKeys = true }

internal fun readHlsCheckpoint(file: File): HlsDownloadCheckpoint? =
    runCatching {
        file.takeIf(File::isFile)
            ?.readText()
            ?.let { hlsCheckpointJson.decodeFromString<HlsDownloadCheckpoint>(it) }
    }.getOrNull()

internal fun writeHlsCheckpoint(file: File, checkpoint: HlsDownloadCheckpoint) {
    val temp = File(file.path + ".tmp")
    temp.writeText(hlsCheckpointJson.encodeToString(checkpoint))
    if (!temp.renameTo(file)) {
        file.writeText(hlsCheckpointJson.encodeToString(checkpoint))
        temp.delete()
    }
}
