package com.nuvio.app.features.caliumsocial

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CaliumRoomEchoTest {

    private val detailJson =
        """{"success":true,"isHost":false,"access":"member","room":{""" +
            """"id":"r1","code":"ABC123","hostId":"host","animeId":"calium:1",""" +
            """"animeName":"Anime","episodeId":"e1","episodeName":"Ep 1","isPublic":false,""" +
            """"members":[{"userId":"host","role":"host","user":{"id":"host","username":"alice"}}]}}"""

    @Test
    fun ownEchoIsTheSingleMessageAndSameTextSendsStaySeparate() = runBlocking {
        val socket = FakeSocket()
        val gateway = FakeGateway(socket)
        val repository = repository(gateway)

        assertTrue(repository.openRoom("r1"))
        socket.awaitJoin()
        repository.handleFrame(CaliumRoomFrame.Hello("alice"))
        assertTrue(repository.sendChat("oracle-app-1"))
        assertTrue(repository.state.value.messages.isEmpty(), "no optimistic bubble")
        assertFalse(repository.state.value.chatSendFailed)

        repository.handleFrame(CaliumRoomFrame.Chat("r1", "alice", "oracle-app-1", 2_000L))
        assertEquals(1, repository.state.value.messages.size)
        assertTrue(repository.state.value.messages.single().mine)
        assertEquals("alice", repository.state.value.messages.single().userId)

        repository.handleFrame(CaliumRoomFrame.Chat("r1", "alice", "oracle-app-1", 3_000L))
        assertEquals(2, repository.state.value.messages.size)

        repository.handleFrame(CaliumRoomFrame.Chat("r1", "bob", "oracle-app-1", 4_000L))
        assertEquals(3, repository.state.value.messages.size)
        assertFalse(repository.state.value.messages.last().mine)
        repository.leave()
    }

    @Test
    fun failedSocketSendSetsARealComposerErrorAndAddsNoMessage() = runBlocking {
        val socket = FakeSocket().apply { failSend = true }
        val gateway = FakeGateway(socket)
        val repository = repository(gateway)

        assertTrue(repository.openRoom("r1"))
        socket.awaitJoin()
        repository.handleFrame(CaliumRoomFrame.Hello("alice"))
        assertFalse(repository.sendChat("hello"))
        assertTrue(repository.state.value.chatSendFailed)
        assertTrue(repository.state.value.messages.isEmpty())
        repository.leave()
    }

    private fun repository(gateway: FakeGateway): CaliumRoomRepository = CaliumRoomRepository(
        api = CaliumRoomApi(CaliumHttp(gateway)),
        gateway = gateway,
        nowMs = { 1_000L },
        connectSockets = true,
        playerDispatcher = Dispatchers.Unconfined,
    )

    private inner class FakeGateway(
        private val socket: FakeSocket,
    ) : CaliumRoomGateway {
        override suspend fun request(
            method: CaliumRoomHttpMethod,
            path: String,
            body: String?,
        ): CaliumRoomHttpResponse = when {
            path == CaliumRoomPaths.join("r1") -> CaliumRoomHttpResponse(200, """{"success":true}""")
            path == CaliumRoomPaths.room("r1") -> CaliumRoomHttpResponse(200, detailJson)
            path == CaliumRoomPaths.leave("r1") -> CaliumRoomHttpResponse(200, """{"success":true}""")
            else -> CaliumRoomHttpResponse(404, """{"success":false,"error":"missing"}""")
        }

        override suspend fun connect(): CaliumRoomSocket = socket
    }

    private class FakeSocket : CaliumRoomSocket {
        private val incoming = MutableSharedFlow<String>(extraBufferCapacity = 8)
        private val joinSent = CompletableDeferred<Unit>()
        var failSend: Boolean = false

        override val frames: Flow<String> get() = incoming

        suspend fun awaitJoin() = joinSent.await()

        override suspend fun send(raw: String): Boolean {
            if (raw.contains("room.join")) joinSent.complete(Unit)
            return !failSend
        }

        override suspend fun close() = Unit
    }
}
