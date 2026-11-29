package com.nuvio.app.core.calium

import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.features.caliumaccount.CaliumAccountRuntime
import com.nuvio.app.features.caliumaccount.CaliumAccountStorage
import com.nuvio.app.features.caliumaccount.CaliumAuthRepository
import com.nuvio.app.features.caliumaccount.createCaliumAccountComponents
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumcontent.CaliumEpisodeSources
import com.nuvio.app.features.caliumcontent.toStreamItems
import com.nuvio.app.features.caliumsocial.CaliumRoomGateway
import com.nuvio.app.features.player.PlayerProvidedSources
import com.nuvio.app.features.player.PlayerSourceStreamsProvider
import com.nuvio.app.features.player.PlayerSourceTiming
import kotlinx.coroutines.CoroutineScope

/**
 * Pool expiry for the **direct** Calium origin (debug fixture / loopback scratch Node).
 *
 * That server closes idle sockets after roughly 6 s, and a pooled socket selected afterwards
 * fails fast with `IOException`/`EOFException` before any response byte. Checkpoint 12 reproduced
 * it on three cold entries and the 4 s expiry is the fix checkpoint 13 proved with a 9 s idle.
 * Keep this value for the direct-origin path; it is not a latency trade-off there, it is the
 * fix for a reproduced failure.
 */
internal const val CALIUM_API_CONNECTION_POOL_KEEP_ALIVE_SECONDS = 4L

/**
 * Pool expiry for the **release** Calium origin, which is the Cloudflare edge over HTTP/2.
 *
 * Measured against the deployed origin: one connection still answered after 6 s, 12 s and 30 s
 * idle (114 ms reused vs 325 ms cold for the same request), so the 4 s expiry was the only reason
 * a post-pause action paid a fresh TCP+TLS+HTTP/2 setup. Nothing on the client path closes the
 * socket at 6 s; that behaviour belongs to the Node origin behind the edge.
 */
internal const val CALIUM_EDGE_CONNECTION_POOL_KEEP_ALIVE_SECONDS = 30L

/**
 * Selects the pool expiry from the origin the transport actually talks to.
 *
 * [CaliumEnvironment.Release] is constrained by [CaliumEnvironment.release] to an explicit
 * `https://calium.fun` origin, so only that branch can reach the edge; every other configured
 * origin is the direct fixture server.
 */
internal fun caliumConnectionPoolKeepAliveSeconds(environment: CaliumEnvironment): Long =
    when (environment.mode) {
        CaliumEnvironment.Mode.DEBUG_FIXTURE -> CALIUM_API_CONNECTION_POOL_KEEP_ALIVE_SECONDS
        CaliumEnvironment.Mode.RELEASE -> CALIUM_EDGE_CONNECTION_POOL_KEEP_ALIVE_SECONDS
    }

/**
 * Verified production endpoint from the original Calium integration
 * (`Calium-mobile/lib/core/constants/api_constants.dart`).
 */
object CaliumProductionEndpoint {
    const val API_ORIGIN: String = "https://calium.fun"
}

/**
 * Installed Calium transport graph. Account, content and social lanes share the
 * same data boundary and session owner; none of them owns a second HTTP client.
 */
class CaliumRuntime internal constructor(
    val environment: CaliumEnvironment,
    val data: CaliumDataClient,
    private val session: CaliumSessionProvider,
) {
    private val realtimeClientDelegate = lazy { createCaliumRealtimeHttpClient() }
    private val realtimeClient by realtimeClientDelegate

    fun createRealtime(
        scope: CoroutineScope,
        onText: suspend (String) -> Unit,
        onState: (CaliumRealtimeState) -> Unit = {},
        reconnectPolicy: CaliumReconnectPolicy = CaliumReconnectPolicy(),
    ): CaliumRealtimeTransport = CaliumRealtimeTransport(
        environment = environment,
        session = session,
        client = realtimeClient,
        scope = scope,
        onText = onText,
        onState = onState,
        reconnectPolicy = reconnectPolicy,
    )

    /** Social lane composition seam: one adapter over the shared HTTP/WS transport. */
    internal fun createSocialGateway(): CaliumRoomGateway = CaliumSocialGatewayAdapter(
        data = data,
        realtime = CaliumRealtimeClient(environment, session, realtimeClient),
    )

    /** Removes the installed feature providers; used by app teardown/tests. */
    fun shutdown() {
        CaliumContentProvider.clear()
        PlayerSourceStreamsProvider.clear()
        CaliumAccountRuntime.uninstall()
        CaliumRuntimeHolder.uninstall(this)
        if (realtimeClientDelegate.isInitialized()) realtimeClientDelegate.value.close()
    }
}

object CaliumRuntimeHolder {
    @Volatile
    var current: CaliumRuntime? = null
        private set

    internal fun install(runtime: CaliumRuntime) {
        current = runtime
    }

    internal fun uninstall(runtime: CaliumRuntime) {
        if (current === runtime) current = null
    }
}

/**
 * App-level composition root. The shell calls one of the install entries after
 * platform storage initialization; there is no implicit live-provider install.
 */
internal object CaliumAppSetup {
    fun installRelease(
        apiOrigin: String,
        storage: CaliumAccountStorage,
        scope: CoroutineScope,
        nowEpochMs: () -> Long,
    ): CaliumRuntime = install(
        environment = CaliumEnvironment.release(apiOrigin),
        storage = storage,
        scope = scope,
        nowEpochMs = nowEpochMs,
    )

    /**
     * Debug-only fixture install. Never called from release code; backend 3131 and media 8123
     * stay separate and the API origin is the emulator host.
     */
    fun installDebugFixture(
        storage: CaliumAccountStorage,
        scope: CoroutineScope,
        nowEpochMs: () -> Long,
    ): CaliumRuntime = install(
        environment = CaliumEnvironment.debugFixtureForEmulator(),
        storage = storage,
        scope = scope,
        nowEpochMs = nowEpochMs,
    )

    private fun install(
        environment: CaliumEnvironment,
        storage: CaliumAccountStorage,
        scope: CoroutineScope,
        nowEpochMs: () -> Long,
    ): CaliumRuntime {
        var auth: CaliumAuthRepository? = null
        val session = object : CaliumSessionProvider {
            override suspend fun currentToken(): String? = auth?.currentToken()

            override suspend fun onUnauthorized(dispatchToken: String?) {
                auth?.onTransportUnauthorized(dispatchToken)
            }
        }

        val http = CaliumHttpClient(
            client = createApiHttpClient(
                connectionPoolKeepAliveSeconds = caliumConnectionPoolKeepAliveSeconds(environment),
            ),
            environment = environment,
            session = session,
        )
        val data = CaliumDataClient(http)
        val components = createCaliumAccountComponents(
            executor = data.asAccountRequestExecutor(),
            storage = storage,
            scope = scope,
            nowEpochMs = nowEpochMs,
        )
        auth = components.auth
        CaliumAccountRuntime.install(components)

        val mediaResolver = CaliumMediaUrlResolver(environment)
        CaliumContentProvider.install(
            transport = data.asContentTransport(),
            resolveMediaUrl = mediaResolver::resolve,
        )
        PlayerSourceStreamsProvider.installWithTiming { request ->
            val source = CaliumContentProvider.source
            val season = request.season
            val episode = request.episode
            if (source == null || season == null || episode == null) {
                PlayerProvidedSources()
            } else {
                val sources = source.episodeSources(
                    contentId = request.parentMetaId,
                    season = season,
                    episode = episode,
                )
                sources.toPlayerProvidedSources(mediaResolver::resolve)
            }
        }
        return CaliumRuntime(
            environment = environment,
            data = data,
            session = session,
        ).also { runtime ->
            CaliumRuntimeHolder.install(runtime)
        }
    }
}

/**
 * One fetch to player handoff: the same [CaliumEpisodeSources] supplies both stream variants
 * and the intro/next-episode timing. No second content fetch is made here.
 */
internal fun CaliumEpisodeSources.toPlayerProvidedSources(
    resolveMedia: (String) -> String,
): PlayerProvidedSources = PlayerProvidedSources(
    streams = toStreamItems(resolveMedia),
    timing = PlayerSourceTiming.fromClockStrings(
        introStart = content?.opening?.start,
        introEnd = content?.opening?.end,
        nextEpisodePrompt = content?.nextEpisode,
        provider = "calium",
    ),
)
