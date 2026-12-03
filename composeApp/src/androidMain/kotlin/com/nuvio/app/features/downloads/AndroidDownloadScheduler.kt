package com.nuvio.app.features.downloads

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.net.Network
import android.os.Build
import android.os.PersistableBundle
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool

internal class AndroidDownloadScheduler(val context: Context) {
    val store = AndroidDownloadStore(File(context.filesDir, "download-transfers"))
    val directory = File(context.filesDir, "downloads")
    private val running = MutableStateFlow<Set<String>>(emptySet())
    private val ready = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val admission = Mutex()
    val runningGenerations: Set<String> get() = running.value
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Synchronized
    fun enqueue(item: DownloadItem): AndroidDownloadTransfer {
        val previous = store.get(item.fileName)
        val transfer = store.begin(item)
        val existing = previous?.generation == transfer.generation
        if (existing && usesUserInitiatedJob(transfer)) return transfer
        try {
            if (Build.VERSION.SDK_INT >= 34 && usesUserInitiatedJob(transfer)) {
                check(jobScheduler().schedule(buildJob(transfer)) == JobScheduler.RESULT_SUCCESS) {
                    "Android could not start the download. Open the app and try again."
                }
            } else {
                val work = OneTimeWorkRequestBuilder<DownloadsTransferWorker>()
                    .setInputData(workDataOf(FILE_NAME to item.fileName, GENERATION to transfer.generation))
                    .setConstraints(
                        Constraints.Builder().setRequiredNetworkType(
                            if (item.smartDownload) NetworkType.UNMETERED else NetworkType.CONNECTED,
                        ).build(),
                    )
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()
                val operation = WorkManager.getInstance(context).enqueueUniqueWork(
                    workName(transfer), if (existing) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE, work,
                )
                operation.result.addListener({
                    try {
                        operation.result.get()
                    } catch (error: Exception) {
                        fail(transfer, error)
                        DownloadsLiveStatusPlatform.refreshNotification()
                    }
                }, ContextCompat.getMainExecutor(context))
            }
        } catch (error: Exception) {
            fail(transfer, error)
        }
        return store.get(item.fileName) ?: transfer
    }

    @RequiresApi(34)
    internal fun buildJob(transfer: AndroidDownloadTransfer): JobInfo =
        JobInfo.Builder(transfer.jobId, ComponentName(context, DownloadsTransferJobService::class.java))
            .setUserInitiated(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .setEstimatedNetworkBytes(transfer.item.totalBytes ?: transfer.item.estimatedBytes ?: JobInfo.NETWORK_BYTES_UNKNOWN.toLong(), 0L)
            .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .setExtras(PersistableBundle().apply {
                putString(FILE_NAME, transfer.item.fileName)
                putString(GENERATION, transfer.generation)
            })
            .build()

    @RequiresApi(34)
    private fun jobScheduler(): JobScheduler =
        context.getSystemService(JobScheduler::class.java).forNamespace(JOB_NAMESPACE)

    fun restore(item: DownloadItem): DownloadItem {
        var transfer = store.get(item.fileName)?.takeIf { it.item.id == item.id }
            ?: return if (item.status == DownloadStatus.Downloading) {
                item.copy(status = DownloadStatus.Paused, errorMessage = null)
            } else item
        if (transfer.item.status == DownloadStatus.Downloading && Build.VERSION.SDK_INT >= 34 &&
            usesUserInitiatedJob(transfer) &&
            jobScheduler().getPendingJob(transfer.jobId) == null) {
            pause(item.fileName)
            transfer = store.get(item.fileName) ?: transfer
        }
        return transfer.item
    }

    fun pause(fileName: String) {
        val transfer = store.get(fileName) ?: return
        if (transfer.item.status != DownloadStatus.Downloading) return
        val paused = store.update(fileName, transfer.generation) {
            it.copy(item = it.item.copy(status = DownloadStatus.Paused, errorMessage = null))
        }
        cancelScheduled(transfer)
        paused?.let { DownloadsLiveStatusPlatform.refreshNotification() }
    }

    fun remove(fileName: String) {
        val transfer = store.get(fileName)
        store.remove(fileName)
        transfer?.let(::cancelScheduled)
        DownloadsLiveStatusPlatform.refreshNotification()
        cleanupScope.launch {
            lock(fileName).withLock {
                if (store.get(fileName) == null) {
                    File(directory, "$fileName.part").delete()
                    File(directory, "$fileName.part.json").delete()
                    File(directory, "$fileName.part.json.tmp").delete()
                    DownloadSubtitleStorage(File(directory, fileName).toURI().toString()).remove()
                }
            }
        }
    }

    private fun usesUserInitiatedJob(transfer: AndroidDownloadTransfer): Boolean =
        Build.VERSION.SDK_INT >= 34 && !transfer.item.smartDownload

    private fun cancelScheduled(transfer: AndroidDownloadTransfer) {
        if (Build.VERSION.SDK_INT >= 34 && usesUserInitiatedJob(transfer)) jobScheduler().cancel(transfer.jobId)
        else WorkManager.getInstance(context).cancelUniqueWork(workName(transfer))
    }

    suspend fun execute(
        transfer: AndroidDownloadTransfer,
        network: Network? = null,
        onStarted: suspend () -> Unit = {},
        onProgress: (AndroidDownloadTransfer) -> Unit,
    ): Boolean {
        val generation = transfer.generation
        var admitted = false
        ready.update { it + (generation to ((it[generation] ?: 0) + 1)) }
        try {
            combine(store.transfers, running, ready, DownloadParallelism.limit) { _, _, _, _ -> Unit }
                .first {
                    admission.withLock {
                        if (!isActive(transfer)) return@withLock true
                        val active = running.value
                        if (generation in active || active.size >= DownloadParallelism.limit.value) {
                            return@withLock false
                        }
                        val next = store.transfers.value.values
                            .filter { it.item.status == DownloadStatus.Downloading && it.generation !in active }
                            .filter { (it.retryCount == 0 && !it.item.smartDownload) || it.generation in ready.value }
                            .minByOrNull(AndroidDownloadTransfer::queuePosition)
                        if (next?.generation != generation) return@withLock false
                        admitted = true
                        running.update { it + generation }
                        true
                    }
                }
            if (!admitted || !isActive(transfer)) return false
            onStarted()
            return executeTransfer(transfer, network, onProgress)
        } finally {
            ready.update {
                val count = it.getValue(generation)
                if (count == 1) it - generation else it + (generation to (count - 1))
            }
            if (admitted) {
                running.update { it - generation }
                DownloadsLiveStatusPlatform.refreshNotification()
            }
        }
    }

    private suspend fun executeTransfer(
        transfer: AndroidDownloadTransfer,
        network: Network? = null,
        onProgress: (AndroidDownloadTransfer) -> Unit,
    ): Boolean = lock(transfer.item.fileName).withLock {
        val fileName = transfer.item.fileName
        if (!isActive(transfer)) return@withLock false
        val destination = File(directory, fileName)
        val transferNetwork = if (transfer.item.smartDownload) {
            context.downloadWifiNetwork() ?: return@withLock true
        } else network
        val client = if (transferNetwork != null) {
            downloadHttpClient.newBuilder()
                .socketFactory(transferNetwork.socketFactory)
                .dns { transferNetwork.getAllByName(it).toList() }
                .connectionPool(ConnectionPool())
                .build()
        } else downloadHttpClient
        try {
            if (transfer.item.isCaliumDownload()) {
                DownloadCaliumBootstrap.ensureReady(context, transfer.item)
                currentCoroutineContext().ensureActive()
                if (!isActive(transfer)) return@withLock false
            }
            val activeItem = if (destination.isFile) {
                transfer.item
            } else {
                DownloadSourceRefresher.refresh(transfer.item)
            }
            currentCoroutineContext().ensureActive()
            if (!isActive(transfer)) return@withLock false
            if (activeItem != transfer.item) {
                updateActive(transfer) { current ->
                    current.copy(item = current.item.copy(
                        sourceUrl = activeItem.sourceUrl,
                        sourceStreamType = activeItem.sourceStreamType,
                        sourceSubtitles = activeItem.sourceSubtitles,
                        sourceHeaders = activeItem.sourceHeaders,
                    ))
                }
            }
            if (!destination.isFile) {
                check(directory.isDirectory || directory.mkdirs()) { "Cannot create downloads directory" }
                requireAndroidDownloadSpace(directory, activeItem.remainingEstimatedBytes())
            }
            DownloadSubtitles.prepare(activeItem, destination.toURI().toString())
            currentCoroutineContext().ensureActive()
            if (!isActive(transfer)) return@withLock false
            var lastProgressAt = 0L
            val partial = if (destination.isFile) destination else if (
                DownloadSources.isHlsSource(activeItem.sourceUrl, activeItem.sourceStreamType)
            ) {
                transferAndroidHlsDownload(
                    item = activeItem,
                    directory = directory,
                    client = client,
                    onProgress = { bytes, total ->
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastProgressAt >= 1_000L) {
                            lastProgressAt = now
                            updateActive(transfer) {
                                it.copy(item = it.item.copy(downloadedBytes = bytes, totalBytes = total))
                            }?.let(onProgress)
                        }
                    },
                )
            } else transferAndroidDownload(
                item = activeItem,
                directory = directory,
                validator = transfer.validator,
                client = client,
                onHeaders = { total, validator ->
                    updateActive(transfer) { it.copy(validator = validator, item = it.item.copy(totalBytes = total)) }
                },
                onProgress = { bytes, total ->
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastProgressAt >= 1_000L || bytes == total) {
                        lastProgressAt = now
                        updateActive(transfer) {
                            it.copy(item = it.item.copy(downloadedBytes = bytes, totalBytes = total))
                        }?.let(onProgress)
                    }
                },
            )
            currentCoroutineContext().ensureActive()
            updateActive(transfer) { current ->
                if (partial != destination && !partial.renameTo(destination)) {
                    throw IOException("Could not finalize the downloaded file")
                }
                val bytes = destination.length()
                current.copy(item = current.item.copy(
                    status = DownloadStatus.Completed,
                    localFileUri = destination.toURI().toString(),
                    downloadedBytes = bytes,
                    totalBytes = bytes,
                    errorMessage = null,
                ))
            }
            File(directory, "${fileName}.part.json").delete()
            false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            if (!isActive(transfer)) return@withLock false
            if (transfer.item.smartDownload && context.downloadWifiNetwork() != transferNetwork) {
                return@withLock true
            }
            val retry = shouldRetryAndroidDownload(error, transfer.retryCount)
            if (retry) updateActive(transfer) { it.copy(retryCount = it.retryCount + 1) }
            else fail(transfer, error)
            retry
        } finally {
            if (transferNetwork != null) withContext(NonCancellable + Dispatchers.IO) { client.connectionPool.evictAll() }
        }
    }

    fun isActive(transfer: AndroidDownloadTransfer): Boolean = store.get(transfer.item.fileName)?.let {
        it.generation == transfer.generation && it.item.status == DownloadStatus.Downloading
    } == true

    fun fail(transfer: AndroidDownloadTransfer, error: Exception) {
        updateActive(transfer) {
            it.copy(item = it.item.copy(status = DownloadStatus.Failed, errorMessage = error.message ?: "Download failed"))
        }
    }


    private fun updateActive(
        transfer: AndroidDownloadTransfer,
        update: (AndroidDownloadTransfer) -> AndroidDownloadTransfer,
    ): AndroidDownloadTransfer? = store.update(transfer.item.fileName, transfer.generation) {
        if (it.item.status == DownloadStatus.Downloading) {
            update(it).let { changed -> changed.copy(item = changed.item.copy(updatedAtEpochMs = System.currentTimeMillis())) }
        } else it
    }

    private fun lock(fileName: String): Mutex = locks.getOrPut(fileName) { Mutex() }
    private fun workName(transfer: AndroidDownloadTransfer) = "nuvio-download-${transfer.jobId}"

    companion object {
        const val FILE_NAME = "download_file_name"
        const val GENERATION = "download_generation"
        const val JOB_NAMESPACE = "nuvio-downloads"
    }
}

internal fun shouldRetryAndroidDownload(error: Exception, retries: Int): Boolean =
    retries < 4 && when (error) {
        is DownloadHttpException -> error.statusCode == 408 || error.statusCode == 429 || error.statusCode in 500..599
        is IOException -> true
        else -> false
    }
