package com.nuvio.app.features.caliumsocial

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaliumRoomRepositoryTest {

    private val detailJson =
        """{"success":true,"isHost":false,"access":"member","room":{""" +
            """"id":"r1","code":"ABC123","hostId":"host","animeId":"calium:1",""" +
            """"animeName":"Anime","episodeId":"e1","episodeName":"Ep 1","isPublic":false,""" +
            """"host":{"id":"host","username":"alice","displayName":"Alice"},"members":[""" +
            """{"userId":"host","role":"host","user":{"id":"host","username":"alice","displayName":"Alice"}},""" +
            """{"userId":"guest","role":"guest","user":{"id":"guest","username":"bob","displayName":"Bob"}}]}}"""

    @Test
    fun refreshRoomsHandlesSuccessEmptyAndFailure() = runBlocking {
        val gateway = FakeGateway { method, path, _ ->
            assertEquals(CaliumRoomHttpMethod.Get, method)
            assertEquals(CaliumRoomPaths.ROOMS, path)
            FakeGateway.json("""{"success":true,"rooms":[]}""")
        }
        val repository = repository(gateway)
        repository.refreshRooms()
        assertTrue(repository.state.value.rooms.isEmpty())
        assertFalse(repository.state.value.loadingRooms)
        assertNull(repository.state.value.error)

        val failing = FakeGateway { _, _, _ -> throw IllegalStateException("offline") }
        val offline = repository(failing)
        offline.refreshRooms()
        assertEquals(CaliumRoomError.Network, offline.lobbyState.value.roomsError)
        assertNull(offline.state.value.error)
        assertFalse(offline.state.value.loadingRooms)
    }

    @Test
    fun joinByCodeOpensTheRoomAndNormalizesTheCode() = runBlocking {
        var joinBody: String? = null
        val gateway = FakeGateway { method, path, body ->
            when {
                method == CaliumRoomHttpMethod.Post && path == CaliumRoomPaths.JOIN_BY_CODE -> {
                    joinBody = body
                    FakeGateway.json("""{"success":true,"room":{"id":"r1","code":"ABC123","inviteUrl":"/oda/r1"}}""")
                }
                method == CaliumRoomHttpMethod.Post && path == CaliumRoomPaths.join("r1") ->
                    FakeGateway.json("""{"success":true}""")
                method == CaliumRoomHttpMethod.Get && path == CaliumRoomPaths.room("r1") ->
                    FakeGateway.json(detailJson)
                else -> error("unexpected $method $path")
            }
        }
        val repository = repository(gateway, autoConnect = false)
        assertTrue(repository.joinByCode("abc-123"))

        val state = repository.state.value
        assertEquals("r1", state.room?.id)
        assertEquals(CaliumRoomAccess.Member, state.access)
        assertEquals("Alice", state.room?.host?.displayName)
        assertEquals(2, state.room?.members?.size)
        assertFalse(state.busy)
        assertTrue(joinBody!!.contains("\"code\":\"ABC123\""))
        repository.leave()
    }

    @Test
    fun joinFailureIsTypedForTheUi() = runBlocking {
        val gateway = FakeGateway { _, _, _ ->
            FakeGateway.json("""{"success":false,"error":"Oda bulunamadı."}""", status = 404)
        }
        val repository = repository(gateway, autoConnect = false)
        assertFalse(repository.joinByCode("ZZZZZZ"))
        assertEquals(CaliumRoomError.NotFound, repository.state.value.error)
        assertFalse(repository.state.value.busy)
    }

    @Test
    fun websocketFramesDriveMembersChatPlaybackAndEpisodeReset() = runBlocking {
        val player = FakePlayer(positionSeconds = 10.0, paused = true, rate = 1.0)
        val gateway = FakeGateway { _, path, _ ->
            when (path) {
                CaliumRoomPaths.join("r1") -> FakeGateway.json("""{"success":true}""")
                CaliumRoomPaths.room("r1") -> FakeGateway.json(detailJson)
                else -> error("unexpected $path")
            }
        }
        val repository = repository(gateway, autoConnect = false, now = 1_000L)
        repository.bindPlayer(player)
        assertTrue(repository.openRoom("r1"))

        repository.handleFrame(CaliumRoomFrame.Joined("r1"))
        assertEquals(CaliumRoomConnection.Connected, repository.state.value.connection)

        repository.handleFrame(
            CaliumRoomFrame.Chat("r1", "host", "hello", 2_000L),
        )
        assertEquals(1, repository.state.value.messages.size)
        assertEquals("hello", repository.state.value.messages.first().text)

        repository.handleFrame(
            CaliumRoomFrame.Playback(
                roomId = "r1",
                action = CaliumRoomAction.Sync,
                data = CaliumRoomPlaybackData(
                    timeSeconds = 10.0,
                    rate = 1.5,
                    paused = false,
                    sentAtMs = 1_000L,
                    episodeId = "e1",
                    episodeName = "Ep 1",
                ),
                from = "host",
            ),
        )
        assertEquals(1.5, player.rate)
        assertFalse(player.paused)

        repository.handleFrame(
            CaliumRoomFrame.Updated("r1", "e2", "Ep 2", 3_000L),
        )
        assertEquals("e2", repository.state.value.room?.episodeId)
        assertEquals("Ep 2", repository.state.value.room?.episodeName)
        repository.leave()
    }

    @Test
    fun playbackFromNonHostIsIgnored() = runBlocking {
        val player = FakePlayer(positionSeconds = 0.0, paused = true, rate = 1.0)
        val gateway = FakeGateway { _, path, _ ->
            when (path) {
                CaliumRoomPaths.join("r1") -> FakeGateway.json("""{"success":true}""")
                CaliumRoomPaths.room("r1") -> FakeGateway.json(detailJson)
                else -> error("unexpected $path")
            }
        }
        val repository = repository(gateway, autoConnect = false)
        repository.bindPlayer(player)
        assertTrue(repository.openRoom("r1"))
        repository.handleFrame(
            CaliumRoomFrame.Playback(
                roomId = "r1",
                action = CaliumRoomAction.Play,
                data = CaliumRoomPlaybackData(timeSeconds = 0.0, paused = false, sentAtMs = 1_000L),
                from = "mallory",
            ),
        )
        assertTrue(player.paused)
        assertTrue(player.seeks.isEmpty())
        repository.leave()
    }

    @Test
    fun leaveAndInviteUseTheRestRoutes() = runBlocking {
        var leaveCalled = false
        val gateway = FakeGateway { method, path, _ ->
            when {
                path == CaliumRoomPaths.join("r1") -> FakeGateway.json("""{"success":true}""")
                path == CaliumRoomPaths.room("r1") -> FakeGateway.json(detailJson)
                method == CaliumRoomHttpMethod.Post && path == CaliumRoomPaths.leave("r1") -> {
                    leaveCalled = true
                    FakeGateway.json("""{"success":true}""")
                }
                method == CaliumRoomHttpMethod.Post && path == CaliumRoomPaths.invite("r1") ->
                    FakeGateway.json(
                        """{"success":true,"invite":{"roomId":"r1","roomCode":"ABC123","inviteUrl":"/oda/r1?code=ABC123"}}""",
                    )
                else -> error("unexpected $method $path")
            }
        }
        val repository = repository(gateway, autoConnect = false)
        assertTrue(repository.openRoom("r1"))

        val invite = repository.invite(username = "bob")
        assertEquals("/oda/r1?code=ABC123", invite?.inviteUrl)
        assertEquals("/oda/r1?code=ABC123", repository.state.value.inviteUrl)
        assertTrue(
            gateway.requests.contains(
                Triple(
                    CaliumRoomHttpMethod.Post,
                    CaliumRoomPaths.invite("r1"),
                    """{"username":"bob"}""",
                ),
            ),
        )

        repository.leave()
        assertTrue(leaveCalled)
        assertNull(repository.state.value.room)
    }

    @Test
    fun chatWithoutASocketReportsSendFailureWithoutOptimisticMessage() = runBlocking {
        val gateway = FakeGateway { _, path, _ ->
            when (path) {
                CaliumRoomPaths.join("r1") -> FakeGateway.json("""{"success":true}""")
                CaliumRoomPaths.room("r1") -> FakeGateway.json(detailJson)
                else -> error("unexpected $path")
            }
        }
        val repository = repository(gateway, autoConnect = false)
        assertTrue(repository.openRoom("r1"))
        assertFalse(repository.sendChat("hello"))
        assertTrue(repository.state.value.chatSendFailed)
        assertTrue(repository.state.value.messages.isEmpty())
        repository.leave()
    }

    @Test
    fun publicRoomsUseTheSeparatePatchQuery() = runBlocking {
        val mine = """{"id":"mine","code":"AAAAAA","animeId":"a","animeName":"Mine","episodeId":"e","isPublic":false}"""
        val pub = """{"id":"pub","code":"BBBBBB","animeId":"b","animeName":"Public","episodeId":"e",""" +
            """"host":{"id":"host","username":"alice"},"_count":{"members":2}}"""
        val gateway = FakeGateway { _, path, _ ->
            check(path == CaliumRoomPaths.ROOMS)
            FakeGateway.json("""{"success":true,"rooms":[$mine]}""")
        }
        var queryCall: Triple<CaliumRoomHttpMethod, String, Map<String, String>>? = null
        val query = FakeQuery { method, path, params ->
            queryCall = Triple(method, path, params)
            FakeGateway.json("""{"success":true,"rooms":[$pub]}""")
        }
        val repository = CaliumRoomRepository(
            api = CaliumRoomApi(CaliumHttp(gateway), query),
            gateway = gateway,
            nowMs = { 1_000L },
            connectSockets = false,
        )
        repository.refreshRooms()
        repository.refreshPublicRooms()

        assertEquals(listOf("mine"), repository.state.value.rooms.map { it.id })
        assertEquals(listOf("pub"), repository.state.value.publicRooms.map { it.id })
        assertEquals(2, repository.state.value.publicRooms.first().memberCount)
        assertEquals("alice", repository.state.value.publicRooms.first().host?.username)
        assertEquals(CaliumRoomHttpMethod.Patch, queryCall?.first)
        assertEquals(CaliumRoomPaths.ROOMS, queryCall?.second)
        assertEquals(mapOf("mode" to "public"), queryCall?.third)
        assertFalse(repository.state.value.loadingPublicRooms)
    }

    @Test
    fun publicRoomsWithoutQuerySeamAreUnsupportedNotSilent() = runBlocking {
        val gateway = FakeGateway { _, _, _ -> FakeGateway.json("""{"success":true,"rooms":[]}""") }
        val repository = CaliumRoomRepository(
            api = CaliumRoomApi(CaliumHttp(gateway)),
            gateway = gateway,
            nowMs = { 1_000L },
            connectSockets = false,
        )
        repository.refreshPublicRooms()
        assertEquals(CaliumRoomError.Unsupported, repository.state.value.publicRoomsError)
    }

    @Test
    fun inviteTargetsBecomeAbsoluteOnlyWithAConfiguredOrigin() {
        assertEquals(
            CaliumInviteTarget.Url("https://calium.fun/oda/r1?code=ABC123"),
            caliumInviteTarget("https://calium.fun", "/oda/r1?code=ABC123", "ABC123"),
        )
        assertEquals(
            CaliumInviteTarget.Code("ABC123"),
            caliumInviteTarget(null, "/oda/r1?code=ABC123", "ABC123"),
        )
        assertEquals(
            CaliumInviteTarget.Code("ABC123"),
            caliumInviteTarget("calium.fun", "/oda/r1?code=ABC123", "ABC123"),
        )
        assertEquals(
            CaliumInviteTarget.Url("https://calium.fun/oda/r1"),
            caliumInviteTarget("https://calium.fun", "https://calium.fun/oda/r1", "ABC123"),
        )
    }

    @Test
    fun roomCodesAndPathSegmentsMatchTheServerRules() {
        assertEquals("ABC123", normalizeCaliumRoomCode(" ab-c 123 "))
        assertEquals("ABC123", normalizeCaliumRoomCode("abc-123"))
        assertEquals("a%2Fb%20%C3%A7", caliumPathSegment("a/b ç"))
    }

    @Test
    fun lobbyRefreshFailureWhileConnectedKeepsTheRoomAndItsErrorClean() = runBlocking {
        val gateway = FakeGateway { _, path, _ ->
            when (path) {
                CaliumRoomPaths.join("r1") -> FakeGateway.json("""{"success":true}""")
                CaliumRoomPaths.room("r1") -> FakeGateway.json(detailJson)
                CaliumRoomPaths.ROOMS -> throw IllegalStateException("offline")
                else -> error("unexpected $path")
            }
        }
        val repository = repository(gateway, autoConnect = false)
        assertTrue(repository.openRoom("r1"))

        repository.refreshRooms()

        assertEquals(CaliumRoomError.Network, repository.lobbyState.value.roomsError)
        assertNull(repository.state.value.error)
        assertEquals("r1", repository.state.value.room?.id)
        repository.leave()
    }

    @Test
    fun inFlightLobbyRefreshFailureDoesNotOverwriteAnOpenRoom() = runBlocking {
        val roomsStarted = CompletableDeferred<Unit>()
        val roomsGate = CompletableDeferred<Unit>()
        val gateway = FakeGateway { method, path, _ ->
            when {
                path == CaliumRoomPaths.ROOMS -> {
                    roomsStarted.complete(Unit)
                    roomsGate.await()
                    throw IllegalStateException("offline")
                }
                method == CaliumRoomHttpMethod.Post && path == CaliumRoomPaths.JOIN_BY_CODE ->
                    FakeGateway.json("""{"success":true,"room":{"id":"r1","code":"ABC123"}}""")
                method == CaliumRoomHttpMethod.Post && path == CaliumRoomPaths.join("r1") ->
                    FakeGateway.json("""{"success":true}""")
                method == CaliumRoomHttpMethod.Get && path == CaliumRoomPaths.room("r1") ->
                    FakeGateway.json(detailJson)
                method == CaliumRoomHttpMethod.Post && path == CaliumRoomPaths.leave("r1") ->
                    FakeGateway.json("""{"success":true}""")
                else -> error("unexpected $method $path")
            }
        }
        val repository = repository(gateway, autoConnect = false)
        val refresh = launch { repository.refreshRooms() }
        roomsStarted.await()
        assertTrue(repository.joinByCode("ABC123"))
        assertEquals("r1", repository.state.value.room?.id)
        assertNull(repository.state.value.error)

        roomsGate.complete(Unit)
        refresh.join()

        assertEquals(CaliumRoomError.Network, repository.lobbyState.value.roomsError)
        assertEquals("r1", repository.state.value.room?.id)
        assertNull(repository.state.value.error)
        repository.leave()
    }

    @Test
    fun lobbyRefreshCancellationLeavesNoErrorAndClearsLoading() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val gateway = FakeGateway { _, path, _ ->
            if (path == CaliumRoomPaths.ROOMS) {
                started.complete(Unit)
                gate.await()
                FakeGateway.json("""{"success":true,"rooms":[]}""")
            } else {
                error("unexpected $path")
            }
        }
        val repository = repository(gateway, autoConnect = false)
        val job = launch { repository.refreshRooms() }
        started.await()
        job.cancel()
        job.join()

        assertNull(repository.lobbyState.value.roomsError)
        assertFalse(repository.state.value.loadingRooms)
    }

    @Test
    fun lobbyRefreshRetryClearsTheDiscoveryErrorAndLoadsRooms() = runBlocking {
        var attempt = 0
        val gateway = FakeGateway { _, path, _ ->
            if (path == CaliumRoomPaths.ROOMS) {
                attempt++
                if (attempt == 1) throw IllegalStateException("offline")
                FakeGateway.json(
                    """{"success":true,"rooms":[{""" +
                        """"id":"r1","code":"ABC123","animeId":"a","animeName":"Anime","episodeId":"e"}]}""",
                )
            } else {
                error("unexpected $path")
            }
        }
        val repository = repository(gateway, autoConnect = false)
        repository.refreshRooms()
        assertEquals(CaliumRoomError.Network, repository.lobbyState.value.roomsError)

        repository.refreshRooms()

        assertNull(repository.lobbyState.value.roomsError)
        assertEquals(listOf("r1"), repository.state.value.rooms.map { it.id })
        assertFalse(repository.state.value.loadingRooms)
    }

    @Test
    fun lobbyRefreshDoesNotClearAGenuineJoinFailure() = runBlocking {
        val gateway = FakeGateway { method, path, _ ->
            when {
                path == CaliumRoomPaths.ROOMS ->
                    FakeGateway.json("""{"success":true,"rooms":[]}""")
                method == CaliumRoomHttpMethod.Post && path == CaliumRoomPaths.JOIN_BY_CODE ->
                    FakeGateway.json("""{"success":false,"error":"Oda bulunamadı."}""", status = 404)
                else -> error("unexpected $method $path")
            }
        }
        val repository = repository(gateway, autoConnect = false)
        assertFalse(repository.joinByCode("ZZZZZZ"))
        assertEquals(CaliumRoomError.NotFound, repository.state.value.error)

        repository.refreshRooms()

        assertEquals(CaliumRoomError.NotFound, repository.state.value.error)
        assertNull(repository.lobbyState.value.roomsError)
    }

    @Test
    fun transientSocketNetworkErrorClearsOnAJoinedReconnect() = runBlocking {
        val socket = FakeSocket()
        val firstAttempt = CompletableDeferred<Unit>()
        val reconnectGate = CompletableDeferred<Unit>()
        val gateway = FakeGateway(
            connector = {
                if (!firstAttempt.isCompleted) {
                    firstAttempt.complete(Unit)
                    throw IllegalStateException("offline")
                }
                reconnectGate.await()
                socket
            },
            handler = { _, path, _ ->
                when (path) {
                    CaliumRoomPaths.join("r1") -> FakeGateway.json("""{"success":true}""")
                    CaliumRoomPaths.room("r1") -> FakeGateway.json(detailJson)
                    else -> error("unexpected $path")
                }
            },
        )
        val repository = repository(gateway, autoConnect = true)
        assertTrue(repository.openRoom("r1"))
        awaitUntil { repository.state.value.error == CaliumRoomError.Network }

        reconnectGate.complete(Unit)
        socket.joinSent.await()
        socket.awaitSubscriber()
        socket.emit("""{"t":"room.joined","roomId":"r1"}""")

        awaitUntil {
            repository.state.value.error == null &&
                repository.state.value.connection == CaliumRoomConnection.Connected
        }
        repository.leave()
    }

    @Test
    fun joinedReconnectDoesNotClearAServerOperationError() = runBlocking {
        val gateway = FakeGateway { _, path, _ ->
            when (path) {
                CaliumRoomPaths.join("r1") -> FakeGateway.json("""{"success":true}""")
                CaliumRoomPaths.room("r1") -> FakeGateway.json(detailJson)
                else -> error("unexpected $path")
            }
        }
        val repository = repository(gateway, autoConnect = false)
        assertTrue(repository.openRoom("r1"))
        repository.handleFrame(CaliumRoomFrame.Error("server_error", "boom"))
        assertEquals(CaliumRoomError.Unknown, repository.state.value.error)
        assertEquals("boom", repository.state.value.errorDetail)

        repository.handleFrame(CaliumRoomFrame.Joined("r1"))

        assertEquals(CaliumRoomError.Unknown, repository.state.value.error)
        assertEquals("boom", repository.state.value.errorDetail)
        repository.leave()
    }

    private suspend fun awaitUntil(condition: () -> Boolean) {
        repeat(600) {
            if (condition()) return
            delay(5)
        }
        error("condition did not settle")
    }

    private fun repository(
        gateway: FakeGateway,
        autoConnect: Boolean = true,
        now: Long = 1_000L,
    ): CaliumRoomRepository = CaliumRoomRepository(
        api = CaliumRoomApi(CaliumHttp(gateway)),
        gateway = gateway,
        nowMs = { now },
        connectSockets = autoConnect,
        reconnectDelayMs = { 1L },
        // The repository confines player calls to the main lane; tests run them inline.
        playerDispatcher = Dispatchers.Unconfined,
    )
}

private class FakeGateway(
    private val connector: (suspend () -> CaliumRoomSocket)? = null,
    private val handler: suspend (CaliumRoomHttpMethod, String, String?) -> CaliumRoomHttpResponse,
) : CaliumRoomGateway {
    val requests = mutableListOf<Triple<CaliumRoomHttpMethod, String, String?>>()

    override suspend fun request(
        method: CaliumRoomHttpMethod,
        path: String,
        body: String?,
    ): CaliumRoomHttpResponse {
        requests += Triple(method, path, body)
        return handler(method, path, body)
    }

    override suspend fun connect(): CaliumRoomSocket = connector?.invoke() ?: FakeSocket()

    companion object {
        fun json(body: String, status: Int = 200) = CaliumRoomHttpResponse(status, body)
    }
}

private class FakeSocket : CaliumRoomSocket {
    private val incoming = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val sent = mutableListOf<String>()
    val joinSent = CompletableDeferred<Unit>()
    private var closed = false

    override val frames: Flow<String>
        get() = incoming

    suspend fun awaitSubscriber() {
        incoming.subscriptionCount.first { it > 0 }
    }

    fun emit(raw: String) {
        incoming.tryEmit(raw)
    }

    override suspend fun send(raw: String): Boolean {
        if (closed) return false
        sent += raw
        if (raw.contains("room.join")) joinSent.complete(Unit)
        return true
    }

    override suspend fun close() {
        closed = true
    }
}

private class FakePlayer(
    override var positionSeconds: Double,
    override var paused: Boolean,
    rate: Double,
) : CaliumRoomPlayer {
    private var currentRate = rate
    override val rate: Double
        get() = currentRate
    val seeks = mutableListOf<Double>()

    override fun seekTo(positionSeconds: Double) {
        this.positionSeconds = positionSeconds
        seeks += positionSeconds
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

private class FakeQuery(
    private val handler: suspend (CaliumRoomHttpMethod, String, Map<String, String>) -> CaliumRoomHttpResponse,
) : CaliumRoomQuery {
    override suspend fun request(
        method: CaliumRoomHttpMethod,
        path: String,
        query: Map<String, String>,
        body: String?,
    ): CaliumRoomHttpResponse = handler(method, path, query)
}
