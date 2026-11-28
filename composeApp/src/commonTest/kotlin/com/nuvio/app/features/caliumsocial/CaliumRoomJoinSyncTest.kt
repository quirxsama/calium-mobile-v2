package com.nuvio.app.features.caliumsocial

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.concurrent.Volatile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Isolated host join/rejoin fence for [CaliumRoomRepository].
 *
 * The room server silently drops `room.playback` until the socket has joined
 * (`handlers.mjs`: `if (!meta.rooms.has(roomId)) return`), and a socket joined to a
 * different room drops the frame too. These tests pin what the repository must do on its
 * own: hold host frames until `room.joined`, send one authoritative snapshot per joined
 * connection, and never let a delayed burst from an old room/account land on a later one.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CaliumRoomJoinSyncTest {

    @Test
    fun hostFramesWaitForJoinedThenOneAuthoritativeSnapshotArrives() = runTest {
        val socket = JoinSyncSocket()
        val repository = repository(JoinSyncGateway(listOf(socket)))
        val player = JoinSyncPlayer(positionSeconds = 42.5, paused = false, rate = 1.25)

        assertTrue(repository.openRoom("r1"))
        socket.awaitJoin()
        repository.bindPlayer(player)
        repository.onPlayerReady()
        repository.onLocalPlay()

        assertEquals(
            emptyList<JsonObject>(),
            socket.playback(),
            "host must not publish playback before room.joined",
        )

        socket.emitJoined("r1")
        awaitUntil { socket.playback().size == 1 }

        val frame = socket.playback().single()
        assertEquals("r1", frame.string("roomId"))
        assertEquals("sync", frame.string("action"))
        val data = frame.obj("data")!!
        assertEquals(42.5, data.double("time"))
        assertFalse(data.boolean("paused")!!, "an already-playing host must not report paused")
        assertEquals(1.25, data.double("rate"))
        assertEquals("e1", data.string("episodeId"))

        // A duplicate room.joined on the same connection is one more authoritative snapshot,
        // never a replay of the earlier incremental frames.
        socket.emitJoined("r1")
        awaitUntil { socket.playback().size == 2 }
        delay(80)
        assertEquals(2, socket.playback().size)
        assertTrue(socket.playback().all { it.string("action") == "sync" })

        repository.leave()
    }

    @Test
    fun reconnectSendsTheLiveStateOnTheNewJoinedSocket() = runTest {
        val first = JoinSyncSocket()
        val second = JoinSyncSocket()
        val repository = repository(JoinSyncGateway(listOf(first, second)))
        val player = JoinSyncPlayer(positionSeconds = 12.0, paused = false, rate = 1.0)

        assertTrue(repository.openRoom("r1"))
        first.awaitJoin()
        repository.bindPlayer(player)
        val beforeJoin = first.playback().size
        first.emitJoined("r1")
        awaitUntil { first.playback().size == beforeJoin + 1 }

        player.positionSeconds = 91.0
        player.paused = true
        first.disconnect()

        second.awaitJoin()
        val beforeReconnectJoin = second.playback().size
        assertEquals(0, beforeReconnectJoin, "the new socket is not joined yet")

        second.emitJoined("r1")
        awaitUntil { second.playback().size == beforeReconnectJoin + 1 }

        val data = second.playback().single().obj("data")!!
        assertEquals(91.0, data.double("time"))
        assertTrue(data.boolean("paused")!!)
        assertEquals(1.0, data.double("rate") ?: 1.0)

        repository.leave()
    }

    @Test
    fun roomReplacementDropsTheOldRoomsDelayedMemberBurst() = runTest {
        val first = JoinSyncSocket()
        val second = JoinSyncSocket()
        val repository = repository(JoinSyncGateway(listOf(first, second)))

        assertTrue(repository.openRoom("r1"))
        first.awaitJoin()
        repository.bindPlayer(JoinSyncPlayer(positionSeconds = 30.0, paused = false, rate = 1.0))
        val beforeFirstJoin = first.playback().size
        first.emitJoined("r1")
        awaitUntil { first.playback().size == beforeFirstJoin + 1 }

        // A guest joins r1 and the host schedules the 900/1150 ms prime burst.
        repository.handleFrame(CaliumRoomFrame.Member("r1", "guest", CaliumRoomMemberEvent.Join))

        repository.leave()
        assertTrue(repository.openRoom("r2"))
        second.awaitJoin()
        val beforeSecondJoin = second.playback().size
        second.emitJoined("r2")
        awaitUntil { second.playback().size == beforeSecondJoin + 1 }

        delay(1_400)

        val stale = second.playback().filter { it.string("roomId") == "r1" }
        assertEquals(emptyList<JsonObject>(), stale, "r1 prime burst must not land on the r2 socket")
        assertTrue(second.playback().all { it.string("roomId") == "r2" })
        assertEquals(1, second.playback().size, "only r2's joined snapshot is allowed")

        repository.leave()
    }

    @Test
    fun reconnectWhileMemberPrimePendingDoesNotReplayItOnTheNewSocket() = runTest {
        val first = JoinSyncSocket()
        val second = JoinSyncSocket()
        val repository = repository(JoinSyncGateway(listOf(first, second)))

        assertTrue(repository.openRoom("r1"))
        first.awaitJoin()
        repository.bindPlayer(JoinSyncPlayer(positionSeconds = 40.0, paused = false, rate = 1.0))
        val beforeJoin = first.playback().size
        first.emitJoined("r1")
        awaitUntil { first.playback().size == beforeJoin + 1 }

        // The member prime is pending when the transport drops and a new physical
        // connection joins. The old burst must not ride the new joined attempt.
        repository.handleFrame(CaliumRoomFrame.Member("r1", "guest", CaliumRoomMemberEvent.Join))
        first.disconnect()
        second.awaitJoin()
        val beforeReconnectJoin = second.playback().size
        second.emitJoined("r1")
        awaitUntil { second.playback().size == beforeReconnectJoin + 1 }

        delay(1_400)

        assertEquals(
            emptyList<JsonObject>(),
            second.playback().filter { it.string("action") == "episode-change" },
        )
        assertEquals(
            emptyList<JsonObject>(),
            second.playback().filter { it.obj("data")?.long("sentAt") == 2_150L },
            "the 1150 ms pause/play from the old attempt must not be replayed",
        )
        assertEquals(1, second.playback().size, "only the new attempt's join snapshot")

        repository.leave()
    }

    @Test
    fun explicitControlCancelsThePendingMemberPrime() = runTest {
        val socket = JoinSyncSocket()
        val repository = repository(JoinSyncGateway(listOf(socket)))
        val player = JoinSyncPlayer(positionSeconds = 20.0, paused = false, rate = 1.0)

        assertTrue(repository.openRoom("r1"))
        socket.awaitJoin()
        repository.bindPlayer(player)
        val beforeJoin = socket.playback().size
        socket.emitJoined("r1")
        awaitUntil { socket.playback().size == beforeJoin + 1 }

        repository.handleFrame(CaliumRoomFrame.Member("r1", "guest", CaliumRoomMemberEvent.Join))
        player.paused = true
        repository.onLocalPause()
        awaitUntil { socket.playback().any { it.string("action") == "pause" } }

        delay(1_300)

        assertEquals(
            emptyList<JsonObject>(),
            socket.playback().filter { it.string("action") == "episode-change" },
            "the 900 ms prime is older than the explicit pause",
        )
        assertEquals(
            emptyList<JsonObject>(),
            socket.playback().filter { it.obj("data")?.long("sentAt") == 2_150L },
            "the 1150 ms pause/play from the burst must not override the explicit pause",
        )

        repository.leave()
    }

    @Test
    fun leavingDiscardsPendingHostFrames() = runTest {
        val socket = JoinSyncSocket()
        val repository = repository(JoinSyncGateway(listOf(socket)))

        assertTrue(repository.openRoom("r1"))
        socket.awaitJoin()
        repository.bindPlayer(JoinSyncPlayer(positionSeconds = 5.0, paused = false, rate = 1.0))
        val beforeJoin = socket.playback().size
        socket.emitJoined("r1")
        awaitUntil { socket.playback().size == beforeJoin + 1 }

        repository.handleFrame(CaliumRoomFrame.Member("r1", "guest", CaliumRoomMemberEvent.Join))
        repository.leave()

        val afterLeave = socket.playback().size
        delay(1_400)
        assertEquals(afterLeave, socket.playback().size, "no playback after leave")

        repository.leave()
    }

    @Test
    fun aNewAccountRepositoryNeverInheritsTheOldRoomsFrames() = runTest {
        val oldSocket = JoinSyncSocket()
        val oldRepository = repository(JoinSyncGateway(listOf(oldSocket)))

        assertTrue(oldRepository.openRoom("r1"))
        oldSocket.awaitJoin()
        oldRepository.bindPlayer(JoinSyncPlayer(positionSeconds = 7.0, paused = false, rate = 1.0))
        val beforeOldJoin = oldSocket.playback().size
        oldSocket.emitJoined("r1")
        awaitUntil { oldSocket.playback().size == beforeOldJoin + 1 }
        oldRepository.handleFrame(CaliumRoomFrame.Member("r1", "guest", CaliumRoomMemberEvent.Join))

        // Account switch closes the old session and builds a repository for the new account.
        oldRepository.leave()
        oldSocket.disconnect()
        val newSocket = JoinSyncSocket()
        val newRepository = repository(JoinSyncGateway(listOf(newSocket)))
        assertTrue(newRepository.openRoom("r2"))
        newSocket.awaitJoin()
        newRepository.bindPlayer(JoinSyncPlayer(positionSeconds = 3.0, paused = true, rate = 1.0))
        val beforeNewJoin = newSocket.playback().size
        newSocket.emitJoined("r2")
        awaitUntil { newSocket.playback().size == beforeNewJoin + 1 }

        delay(1_400)
        assertTrue(
            newSocket.playback().all { it.string("roomId") == "r2" },
            "new account must never see the old room's frames",
        )
        assertTrue(
            oldSocket.playback().all { it.string("roomId") == "r1" },
            "old socket keeps only its own room's frames",
        )

        newRepository.leave()
    }

    @Test
    fun aFailedSocketSendDoesNotClearTheJoinedState() = runTest {
        val socket = JoinSyncSocket()
        val repository = repository(JoinSyncGateway(listOf(socket)))

        assertTrue(repository.openRoom("r1"))
        socket.awaitJoin()
        repository.bindPlayer(JoinSyncPlayer(positionSeconds = 8.0, paused = false, rate = 1.0))
        val beforeJoin = socket.playback().size
        socket.emitJoined("r1")
        awaitUntil { socket.playback().size == beforeJoin + 1 }

        val joinedCount = socket.playback().size
        socket.failSends = true
        repository.onLocalPause()
        delay(80)

        assertEquals(CaliumRoomConnection.Connected, repository.state.value.connection)
        assertEquals(joinedCount, socket.playback().size)

        repository.leave()
    }

    private suspend fun awaitUntil(condition: () -> Boolean) {
        repeat(800) {
            if (condition()) return
            delay(5)
        }
        error("condition did not settle")
    }

    private fun TestScope.repository(gateway: JoinSyncGateway): CaliumRoomRepository = CaliumRoomRepository(
        api = CaliumRoomApi(CaliumHttp(gateway)),
        gateway = gateway,
        scope = backgroundScope,
        nowMs = { 1_000L },
        connectSockets = true,
        reconnectDelayMs = { 1L },
        // The repository confines player calls to the main lane; tests run them inline.
        playerDispatcher = Dispatchers.Unconfined,
    )
}

private class JoinSyncGateway(
    private val sockets: List<JoinSyncSocket>,
) : CaliumRoomGateway {
    private var nextSocket = 0

    override suspend fun request(
        method: CaliumRoomHttpMethod,
        path: String,
        body: String?,
    ): CaliumRoomHttpResponse = when {
        method == CaliumRoomHttpMethod.Post && path.endsWith("/leave") ->
            CaliumRoomHttpResponse(200, """{"success":true}""")
        method == CaliumRoomHttpMethod.Post && path.endsWith("/join") ->
            CaliumRoomHttpResponse(200, """{"success":true}""")
        method == CaliumRoomHttpMethod.Get && path.startsWith("/api/rooms/") -> {
            val roomId = path.removePrefix("/api/rooms/")
            CaliumRoomHttpResponse(200, hostDetail(roomId))
        }
        else -> error("unexpected $method $path")
    }

    override suspend fun connect(): CaliumRoomSocket {
        val socket = sockets[nextSocket]
        nextSocket++
        return socket
    }

    private fun hostDetail(roomId: String): String =
        """{"success":true,"isHost":true,"access":"host","room":{""" +
            """"id":"$roomId","code":"ABC123","hostId":"host","animeId":"calium:1",""" +
            """"animeName":"Anime","episodeId":"e1","episodeName":"Ep 1","isPublic":false,""" +
            """"host":{"id":"host","username":"alice","displayName":"Alice"},"members":[""" +
            """{"userId":"host","role":"host","user":{"id":"host","username":"alice","displayName":"Alice"}}]}}"""
}

private class JoinSyncSocket : CaliumRoomSocket {
    private val incoming = Channel<String>(Channel.BUFFERED)
    private val sentFrames = MutableStateFlow<List<String>>(emptyList())
    private val joinSent = CompletableDeferred<Unit>()

    @Volatile
    var failSends = false
    @Volatile
    private var closed = false

    override val frames: Flow<String> = incoming.receiveAsFlow()

    val sent: List<String>
        get() = sentFrames.value

    override suspend fun send(raw: String): Boolean {
        if (closed || failSends) return false
        sentFrames.update { it + raw }
        if (raw.contains("\"room.join\"") && !joinSent.isCompleted) joinSent.complete(Unit)
        return true
    }

    override suspend fun close() {
        closed = true
        incoming.close()
    }

    suspend fun awaitJoin() {
        withTimeout(3_000) { joinSent.await() }
    }

    fun emitJoined(roomId: String) {
        incoming.trySend("""{"t":"room.joined","roomId":"$roomId"}""")
    }

    fun disconnect() {
        closed = true
        incoming.close()
    }

    fun playback(): List<JsonObject> = sent
        .filter { it.contains("\"t\":\"room.playback\"") }
        .map { Json.parseToJsonElement(it).jsonObject }
}

private class JoinSyncPlayer(
    override var positionSeconds: Double,
    override var paused: Boolean,
    rate: Double,
) : CaliumRoomPlayer {
    private var currentRate = rate

    override val rate: Double
        get() = currentRate

    override fun seekTo(positionSeconds: Double) {
        this.positionSeconds = positionSeconds
    }

    override fun play() {
        paused = false
    }

    override fun pause() {
        paused = true
    }

    override fun setRate(rate: Double) {
        currentRate = rate
    }
}

private fun JsonObject.string(key: String): String? =
    (this[key] ?: return null).jsonPrimitive.content

private fun JsonObject.obj(key: String): JsonObject? =
    (this[key] as? JsonObject)

private fun JsonObject.double(key: String): Double? =
    (this[key] ?: return null).jsonPrimitive.content.toDoubleOrNull()

private fun JsonObject.long(key: String): Long? =
    (this[key] ?: return null).jsonPrimitive.content.toLongOrNull()

private fun JsonObject.boolean(key: String): Boolean? =
    (this[key] ?: return null).jsonPrimitive.content.toBooleanStrictOrNull()
