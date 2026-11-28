package com.nuvio.app.features.downloads

import android.content.Context
import com.nuvio.app.NuvioApplication
import com.nuvio.app.features.caliumaccount.CaliumAccountRuntime
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Installs the process-owned Calium transport when a download starts in a
 * detached process (JobScheduler / WorkManager / notification receiver), where
 * `MainActivity.onCreate` never ran.
 *
 * The install is the same process-owned entry point the app uses:
 * [NuvioApplication.ensureCaliumTransport] is synchronized and returns when a
 * runtime is already installed. It installs the account components, whose
 * bootstrap restores the stored session and starts the single sync loop.
 * [CaliumAccountRuntime.initialize] is the current idempotent entry used to
 * await that restore before the refresher asks the content transport for a
 * URL; it does not create a second transport or loop.
 *
 * The install runs on an IO dispatcher so a worker never blocks its main
 * thread; the account restore is a suspending call.
 */
internal object DownloadCaliumBootstrap {
    /** Test seam: replaces the application-level install in host tests. */
    internal var installTransportOverride: ((Context) -> Unit)? = null

    suspend fun ensureReady(context: Context, item: DownloadItem) {
        if (!item.isCaliumDownload()) return
        if (CaliumContentProvider.isActive) return

        val appContext = context.applicationContext
        try {
            withContext(Dispatchers.IO) {
                val install = installTransportOverride
                if (install != null) {
                    install(appContext)
                } else {
                    (appContext as? NuvioApplication)?.ensureCaliumTransport()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A bootstrap failure must not fail the download attempt; the
            // transfer keeps its persisted URL and the normal retry policy.
            return
        }

        if (!CaliumContentProvider.isActive) return
        try {
            // Existing API (CaliumRuntime.initializeAccount was removed with the
            // process-owned install): idempotent session restore + sync start.
            if (CaliumAccountRuntime.isInstalled()) {
                CaliumAccountRuntime.initialize()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Offline/auth failure: the refresher will simply skip and the
            // transfer falls back to its persisted URL.
        }
    }
}
