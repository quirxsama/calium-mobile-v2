package com.nuvio.app.features.caliumtracking

import com.nuvio.app.core.calium.CaliumDataMethod
import com.nuvio.app.core.calium.CaliumDataRequest
import com.nuvio.app.core.calium.CaliumHttpException
import com.nuvio.app.core.calium.CaliumRuntimeHolder
import com.nuvio.app.features.caliumaccount.CaliumAccountRuntime
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.delay

/**
 * Default transport over the installed Gate 0 [CaliumRuntimeHolder] data client.
 *
 * The client already owns the API origin, `Origin`/`Referer`, `calium_session` cookie/bearer,
 * bounded retries and 401 session invalidation. This adapter only maps method/body and turns a
 * transport failure into a typed tracking error.
 */
internal object CaliumRuntimeTrackingTransport : CaliumTrackingTransport {
    override suspend fun execute(
        method: CaliumTrackingHttpMethod,
        path: String,
        body: String?,
    ): CaliumTrackingHttpResponse = executeInternal(method, path, body, fence = null)

    override suspend fun executeFenced(
        method: CaliumTrackingHttpMethod,
        path: String,
        body: String?,
        fence: CaliumTrackingSessionFence?,
    ): CaliumTrackingHttpResponse {
        if (fence != null && !fence.isCurrent()) {
            throw CaliumTrackingException(
                code = CaliumTrackingErrorCode.CANCELLED,
                message = "Calium session changed before the tracking request.",
            )
        }
        return executeInternal(method, path, body, fence)
    }

    private suspend fun executeInternal(
        method: CaliumTrackingHttpMethod,
        path: String,
        body: String?,
        fence: CaliumTrackingSessionFence?,
    ): CaliumTrackingHttpResponse {
        val client = CaliumRuntimeHolder.current?.data
            ?: throw CaliumTrackingException(
                code = CaliumTrackingErrorCode.NETWORK,
                message = "Calium transport is not installed.",
            )
        val response = try {
            client.execute(
                CaliumDataRequest(
                    method = method.toDataMethod(),
                    path = path,
                    body = body,
                    // Capture the exact account token: even a switch immediately after the
                    // fence check must not let this request adopt the new account.
                    bearerToken = fence?.token,
                ),
            )
        } catch (error: CaliumHttpException) {
            throw CaliumTrackingException(
                code = CaliumTrackingErrorCode.NETWORK,
                status = error.status ?: 0,
                message = error.message ?: "Calium tracking request failed.",
                cause = error,
            )
        }
        return CaliumTrackingHttpResponse(status = response.status, body = response.body)
    }
}

private fun CaliumTrackingSessionFence.isCurrent(): Boolean {
    val session = CaliumAccountRuntime.components?.auth?.currentSession() ?: return false
    return session.token == token && session.user.id == accountId
}

/** Composition root for the tracking feature; reads the already-installed Calium transport. */
internal object CaliumTrackingRuntime {
    fun create(
        pollPolicy: CaliumOAuthPollPolicy = CaliumOAuthPollPolicy(),
        delayForPoll: suspend (Long) -> Unit = { delay(it) },
        pkce: () -> CaliumPkceMaterial = ::generateCaliumPkceMaterial,
    ): CaliumTrackingRepository {
        val sessionSource = CaliumTrackingSessionSource {
            val session = CaliumAccountRuntime.components?.auth?.currentSession()
                ?: return@CaliumTrackingSessionSource null
            CaliumTrackingSessionFence(
                accountId = session.user.id,
                token = session.token,
            )
        }
        return CaliumTrackingRepository(
            api = CaliumTrackingApi(CaliumRuntimeTrackingTransport, sessionSource),
            oauth = CaliumOAuthFlow(
                api = CaliumOAuthApi(CaliumRuntimeTrackingTransport),
                pollPolicy = pollPolicy,
                delayForPoll = delayForPoll,
                pkce = pkce,
            ),
            sessionSource = sessionSource,
        )
    }
}

/**
 * One tracking repository per installed Calium runtime, shared by the account surface, the
 * library callbacks and the player scrobble callback. [ensureInstalled] returns null until
 * Gate 0 has installed the Calium transport, so callers never fall back to a hosted provider.
 */
internal object CaliumTrackingRuntimeHolder {
    private val lock = SynchronizedObject()
    private var installed: CaliumTrackingRepository? = null

    val current: CaliumTrackingRepository? get() = synchronized(lock) { installed }

    fun install(repository: CaliumTrackingRepository) = synchronized(lock) {
        installed = repository
    }

    fun ensureInstalled(): CaliumTrackingRepository? {
        synchronized(lock) { if (installed != null) return installed }
        if (CaliumRuntimeHolder.current == null) return null
        return synchronized(lock) {
            installed ?: CaliumTrackingRuntime.create().also { installed = it }
        }
    }

    fun uninstall(repository: CaliumTrackingRepository? = null) = synchronized(lock) {
        if (repository == null || installed === repository) installed = null
    }
}

private fun CaliumTrackingHttpMethod.toDataMethod(): CaliumDataMethod = when (this) {
    CaliumTrackingHttpMethod.Get -> CaliumDataMethod.Get
    CaliumTrackingHttpMethod.Post -> CaliumDataMethod.Post
    CaliumTrackingHttpMethod.Patch -> CaliumDataMethod.Patch
    CaliumTrackingHttpMethod.Delete -> CaliumDataMethod.Delete
}
