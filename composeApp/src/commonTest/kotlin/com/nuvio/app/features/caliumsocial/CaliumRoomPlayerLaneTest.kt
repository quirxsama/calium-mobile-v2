package com.nuvio.app.features.caliumsocial

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Player-thread confinement for the Calium room repository.
 *
 * Checkpoint 08 crashed the Android guest on the 1.5 s room ticker:
 * `startTickers` ran on `Dispatchers.Default` and applied a host pause/seek straight onto
 * ExoPlayer ("Player is accessed on the wrong thread"). These tests pin that every player
 * read and command comes from the repository's player lane, and that an effect queued before
 * an unbind cannot reach the detached player.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CaliumRoomPlayerLaneTest {

    private val guestDetail =
        """{"success":true,"isHost":false,"access":"member","room":{""" +
            """"id":"r1","code":"ABC123","hostId":"host","animeId":"calium:1",""" +
            """"animeName":"Anime","episodeId":"e1","episodeName":"Ep 1","isPublic":false,""" +
            """"host":{"id":"host","username":"alice","displayName":"Alice"},"members":[""" +
            """{"userId":"host","role":"host","user":{"id":"host","username":"alice"}}]}}"""

    @Test
    fun guestRemoteFrameAndTickerReachThePlayerOnlyOnThePlayerLane() = runTest {
        val lane = TrackingPlayerDispatcher()
        val gateway = LaneGateway(guestDetail) { lane.inPlayerLane }
        val player = LanePlayer(isOnPlayerLane = { lane.inPlayerLane })
        var nowMs = 1_000L
        val repository = repository(gateway, lane, backgroundScope, now = { nowMs })

        assertTrue(repository.openRoom("r1"))
        repository.bindPlayer(player)
        // bindPlayer is a main-thread player callback, not a room-driven effect.
        player.offLaneCalls.clear()

        repository.handleFrame(remoteSync(timeSeconds = 40.0, sentAtMs = 1_000L))

        assertEquals(listOf(40.0), player.seeks)
        assertFalse(player.paused, "a remote play must reach the player")

        nowMs = 11_000L
        advanceTimeBy(CaliumRoomTimings.GUEST_TICK_MS + 100)
        runCurrent()

        assertEquals(
            listOf(40.0, 50.0),
            player.seeks,
            "the 1.5 s ticker must pull the guest to the extrapolated host clock",
        )
        assertTrue(lane.hops > 0, "the repository must use the player lane")
        assertEquals(emptyList<String>(), player.offLaneCalls, "no player call may bypass the lane")
        assertTrue(
            gateway.laneDuringRequest.none { it },
            "REST must stay off the player (main) lane",
        )

        repository.leave()
    }

    @Test
    fun guestEffectQueuedBeforeUnbindCannotReachTheDetachedPlayer() = runTest {
        // The player sample runs inline; the host effect waits for the player lane.
        val lane = QueueAfterFirstDispatcher()
        val gateway = LaneGateway(guestDetail)
        val player = LanePlayer(isOnPlayerLane = { true })
        val repository = repository(gateway, lane, backgroundScope)

        assertTrue(repository.openRoom("r1"))
        repository.bindPlayer(player)
        lane.allowNextInline()

        val handling = launch {
            repository.handleFrame(remoteSync(timeSeconds = 40.0, sentAtMs = 1_000L))
        }
        runCurrent()
        assertFalse(handling.isCompleted, "the host effect must be queued, not applied inline")
        assertEquals(1, lane.pendingCount, "only the host effect is still queued")

        // The player screen is disposed while the effect waits for the lane.
        repository.bindPlayer(null)

        var guard = 0
        while (!handling.isCompleted && guard++ < 10) {
            lane.runPending()
            runCurrent()
        }

        assertTrue(handling.isCompleted)
        assertTrue(player.seeks.isEmpty(), "a stale effect must not seek a detached player")
        assertEquals(emptyList<String>(), player.offLaneCalls)

        repository.leave()
    }

    private fun repository(
        gateway: LaneGateway,
        lane: CoroutineDispatcher,
        scope: CoroutineScope,
        now: () -> Long = { 1_000L },
    ): CaliumRoomRepository = CaliumRoomRepository(
        api = CaliumRoomApi(CaliumHttp(gateway)),
        gateway = gateway,
        scope = scope,
        nowMs = now,
        connectSockets = false,
        reconnectDelayMs = { 1L },
        // Confined like the main thread on Android; the test lane records the hop.
        playerDispatcher = lane,
    )

    private fun remoteSync(timeSeconds: Double, sentAtMs: Long) = CaliumRoomFrame.Playback(
        roomId = "r1",
        action = CaliumRoomAction.Sync,
        data = CaliumRoomPlaybackData(
            timeSeconds = timeSeconds,
            rate = 1.0,
            paused = false,
            sentAtMs = sentAtMs,
            episodeId = "e1",
            episodeName = "Ep 1",
        ),
        from = "host",
    )
}

/** Runs dispatched blocks inline and records whether the current block is the player lane. */
private class TrackingPlayerDispatcher : CoroutineDispatcher() {
    var inPlayerLane = false
        private set

    var hops = 0
        private set

    override fun isDispatchNeeded(context: CoroutineContext): Boolean = true

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        hops++
        // Test-only lane: execute in place and mark the block as confined. The room repository
        // only enters the lane from a coroutine on another dispatcher, so this never recurses.
        val previous = inPlayerLane
        inPlayerLane = true
        try {
            block.run()
        } finally {
            inPlayerLane = previous
        }
    }
}

/** Runs explicitly allowed blocks inline, queues the rest until [runPending]. */
private class QueueAfterFirstDispatcher : CoroutineDispatcher() {
    // openRoom samples the (not yet bound) player once, and that hop must not block setup.
    private var inlineRemaining = 1
    private val pending = ArrayDeque<Runnable>()

    val pendingCount: Int
        get() = pending.size

    fun allowNextInline() {
        inlineRemaining = 1
    }

    override fun isDispatchNeeded(context: CoroutineContext): Boolean = true

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        if (inlineRemaining > 0) {
            inlineRemaining--
            block.run()
        } else {
            pending.addLast(block)
        }
    }

    fun runPending() {
        while (pending.isNotEmpty()) pending.removeFirst().run()
    }
}

private class LanePlayer(
    private val isOnPlayerLane: () -> Boolean,
    override var positionSeconds: Double = 10.0,
    override var paused: Boolean = true,
    private var currentRate: Double = 1.0,
) : CaliumRoomPlayer {
    val offLaneCalls = mutableListOf<String>()
    val seeks = mutableListOf<Double>()

    override val rate: Double
        get() {
            observe("rate")
            return currentRate
        }

    override fun seekTo(positionSeconds: Double) {
        observe("seekTo")
        this.positionSeconds = positionSeconds
        seeks += positionSeconds
    }

    override fun play() {
        observe("play")
        paused = false
    }

    override fun pause() {
        observe("pause")
        paused = true
    }

    override fun setRate(rate: Double) {
        observe("setRate")
        currentRate = rate
    }

    private fun observe(operation: String) {
        if (!isOnPlayerLane()) offLaneCalls += operation
    }
}

private class LaneGateway(
    private val detailJson: String,
    private val laneDuringRequestProbe: (() -> Boolean)? = null,
) : CaliumRoomGateway {
    val laneDuringRequest = mutableListOf<Boolean>()

    override suspend fun request(
        method: CaliumRoomHttpMethod,
        path: String,
        body: String?,
    ): CaliumRoomHttpResponse {
        laneDuringRequest += laneDuringRequestProbe?.invoke() ?: false
        return when (path) {
            CaliumRoomPaths.join("r1") -> CaliumRoomHttpResponse(200, """{"success":true}""")
            CaliumRoomPaths.room("r1") -> CaliumRoomHttpResponse(200, detailJson)
            CaliumRoomPaths.leave("r1") -> CaliumRoomHttpResponse(200, """{"success":true}""")
            else -> CaliumRoomHttpResponse(404, """{"success":false,"error":"unexpected"}""")
        }
    }

    override suspend fun connect(): CaliumRoomSocket =
        error("this test never opens the room socket")
}
