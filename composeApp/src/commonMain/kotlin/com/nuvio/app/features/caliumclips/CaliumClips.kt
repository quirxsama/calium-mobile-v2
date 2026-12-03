package com.nuvio.app.features.caliumclips

import com.nuvio.app.core.calium.CaliumDataMethod
import com.nuvio.app.core.calium.CaliumDataRequest
import com.nuvio.app.core.calium.CaliumRuntimeHolder
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumcontent.CaliumEpisodeSources
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val MaxClipMs = 90_000L

@Serializable
internal data class CaliumClip(
    val id: String,
    val title: String,
    val animeName: String,
    val episodeName: String,
    val startMs: Long,
    val endMs: Long,
    val isPublic: Boolean,
) {
    val url: String? get() = CaliumRuntimeHolder.current?.environment?.apiOrigin?.let { "$it/klip/$id" }
}

@Serializable
internal data class CaliumClipInput(
    val animeId: String,
    val season: Int,
    val episode: Int,
    val durationMs: Long,
    val startMs: Long,
    val endMs: Long,
    val isPublic: Boolean,
    val title: String,
)

@Serializable
private data class ClipEnvelope(val clip: CaliumClip)

@Serializable
private data class Visibility(val isPublic: Boolean)

private val clipJson = Json { ignoreUnknownKeys = true }

internal suspend fun saveCaliumClip(input: CaliumClipInput): CaliumClip {
    val data = checkNotNull(CaliumRuntimeHolder.current).data
    val response = data.execute(CaliumDataRequest(
        method = CaliumDataMethod.Post,
        path = "/api/clips",
        body = clipJson.encodeToString(CaliumClipInput.serializer(), input),
    ))
    check(response.isSuccessful)
    return clipJson.decodeFromString(ClipEnvelope.serializer(), response.body).clip
}

internal suspend fun updateCaliumClip(clip: CaliumClip, remove: Boolean) {
    val data = checkNotNull(CaliumRuntimeHolder.current).data
    val response = data.execute(CaliumDataRequest(
        method = if (remove) CaliumDataMethod.Delete else CaliumDataMethod.Patch,
        path = "/api/clips/${clip.id}",
        body = if (remove) null else clipJson.encodeToString(Visibility.serializer(), Visibility(!clip.isPublic)),
    ))
    check(response.isSuccessful)
}

@Serializable
private data class ClipPlaybackEnvelope(val clip: ClipEpisode)

@Serializable
private data class ClipEpisode(val animeId: String, val season: Int, val episode: Int)

internal suspend fun caliumClipSources(id: String): CaliumEpisodeSources {
    val runtime = checkNotNull(CaliumRuntimeHolder.current)
    val response = runtime.data.get("/api/clips/$id")
    check(response.isSuccessful)
    val clip = clipJson.decodeFromString(ClipPlaybackEnvelope.serializer(), response.body).clip
    return checkNotNull(CaliumContentProvider.source)
        .episodeSources(clip.animeId, clip.season, clip.episode)
}
