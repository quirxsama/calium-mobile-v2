package com.nuvio.app.features.caliumsocial

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaliumPublicListRepositoryTest {

    @Test
    fun publicListLoadsOwnerItemsAndLikeState() = runBlocking {
        val gateway = ListGateway().apply {
            route(CaliumSocialPaths.list("l1"), DETAIL_JSON)
        }
        val repository = repository(gateway)

        repository.loadPublicList("l1")

        val state = repository.publicListState.value
        val detail = assertNotNull(state.detail)
        assertEquals("l1", state.listId)
        assertEquals("Koleksiyon", detail.list.name)
        assertEquals("bob", detail.ownerUsername)
        assertEquals("Bob", detail.ownerName)
        assertEquals(2, detail.itemCount)
        assertEquals(4, detail.likeCount)
        assertTrue(detail.liked)
        assertFalse(state.isOwner)
        assertTrue(state.canLike)
        assertFalse(state.isPrivate)
        assertEquals(listOf("One Piece", "Naruto"), detail.list.items.map { it.name })
        assertFalse(state.loading)
        assertFalse(state.busy)
        assertNull(state.error)
        assertNull(state.errorDetail)
    }

    @Test
    fun privateListForANonOwnerSurfacesForbiddenWithoutItems() = runBlocking {
        val gateway = ListGateway().apply {
            fail(CaliumSocialPaths.list("l2"), status = 403)
        }
        val repository = repository(gateway)

        repository.loadPublicList("l2")

        val state = repository.publicListState.value
        assertNull(state.detail)
        assertEquals("l2", state.listId)
        assertEquals(CaliumRoomError.Forbidden, state.error)
        assertFalse(state.loading)
    }

    @Test
    fun privateListOwnedByTheViewerLoadsWithThePrivacyBadgeState() = runBlocking {
        val gateway = ListGateway().apply {
            route(CaliumSocialPaths.list("own-private"), OWNER_PRIVATE_JSON)
        }
        val repository = repository(gateway)

        repository.loadPublicList("own-private")

        val state = repository.publicListState.value
        val detail = assertNotNull(state.detail)
        assertTrue(state.isOwner)
        assertTrue(state.isPrivate)
        assertFalse(state.canLike)
        assertEquals(1, detail.itemCount)
        assertEquals(1, detail.list.items.size)
    }

    @Test
    fun missingListSurfacesNotFound() = runBlocking {
        val gateway = ListGateway().apply {
            fail(CaliumSocialPaths.list("missing"), status = 404)
        }
        val repository = repository(gateway)

        repository.loadPublicList("missing")

        val state = repository.publicListState.value
        assertNull(state.detail)
        assertEquals(CaliumRoomError.NotFound, state.error)
    }

    @Test
    fun likeTogglesPostThenDeleteAndUpdatesTheCount() = runBlocking {
        val gateway = ListGateway().apply {
            route(CaliumSocialPaths.list("l1"), DETAIL_JSON_UNLIKED)
            route(
                CaliumSocialPaths.listLike("l1"),
                """{"success":true,"liked":true}""",
                method = CaliumRoomHttpMethod.Post,
            )
            route(
                CaliumSocialPaths.listLike("l1"),
                """{"success":true,"liked":false}""",
                method = CaliumRoomHttpMethod.Delete,
            )
        }
        val repository = repository(gateway)
        repository.loadPublicList("l1")
        assertEquals(4, repository.publicListState.value.detail?.likeCount)
        assertFalse(repository.publicListState.value.detail!!.liked)

        assertTrue(repository.togglePublicListLike())
        assertEquals(true, repository.publicListState.value.detail?.liked)
        assertEquals(5, repository.publicListState.value.detail?.likeCount)

        assertTrue(repository.togglePublicListLike())
        assertEquals(false, repository.publicListState.value.detail?.liked)
        assertEquals(4, repository.publicListState.value.detail?.likeCount)
        assertTrue(gateway.requests.any { it.first == CaliumRoomHttpMethod.Post })
        assertTrue(gateway.requests.any { it.first == CaliumRoomHttpMethod.Delete })
    }

    @Test
    fun ownerListDoesNotSendALikeRequest() = runBlocking {
        val gateway = ListGateway().apply {
            route(CaliumSocialPaths.list("mine"), OWNER_PUBLIC_JSON)
        }
        val repository = repository(gateway)
        repository.loadPublicList("mine")

        assertFalse(repository.togglePublicListLike())
        assertTrue(
            gateway.requests.none {
                it.first == CaliumRoomHttpMethod.Post || it.first == CaliumRoomHttpMethod.Delete
            },
        )
    }

    @Test
    fun publicListStateIsInstanceScopedSoANewAccountStartsWithNoList() = runBlocking {
        val gateway = ListGateway().apply {
            route(CaliumSocialPaths.list("l1"), DETAIL_JSON)
        }
        val first = repository(gateway)
        first.loadPublicList("l1")
        assertEquals("l1", first.publicListState.value.listId)

        // CaliumSocialSessionHolder creates a new repository for a new account generation.
        val second = repository(gateway)
        assertEquals("", second.publicListState.value.listId)
        assertNull(second.publicListState.value.detail)
        assertNull(second.publicListState.value.error)
    }

    @Test
    fun staleListResponseIsDiscardedWhenTheListIdChanges() = runBlocking {
        val gateway = ListGateway().apply {
            route(CaliumSocialPaths.list("l1"), DETAIL_JSON)
            route(CaliumSocialPaths.list("l2"), OTHER_LIST_JSON)
        }
        val repository = repository(gateway)

        gateway.blockPath(CaliumSocialPaths.list("l1"))
        val first = launch { repository.loadPublicList("l1") }
        gateway.awaitBlockedRequest()

        repository.loadPublicList("l2")
        assertEquals("l2", repository.publicListState.value.listId)
        assertEquals("l2", repository.publicListState.value.list?.id)

        gateway.releaseBlockedRequest()
        first.join()

        assertEquals("l2", repository.publicListState.value.listId)
        assertEquals("l2", repository.publicListState.value.list?.id)
        assertEquals("Diğer", repository.publicListState.value.list?.name)
    }

    private fun repository(gateway: ListGateway) =
        CaliumSocialRepository(CaliumSocialApi(CaliumHttp(gateway), gateway))

    private class ListGateway : CaliumRoomGateway, CaliumRoomQuery {
        val requests = mutableListOf<Triple<CaliumRoomHttpMethod, String, String?>>()
        private val routes = mutableMapOf<Pair<CaliumRoomHttpMethod, String>, ArrayDeque<CaliumRoomHttpResponse>>()
        private var blockedPath: String? = null
        private var blockedGate: CompletableDeferred<Unit>? = null
        private var blockedStarted: CompletableDeferred<Unit>? = null

        fun route(
            path: String,
            body: String,
            method: CaliumRoomHttpMethod = CaliumRoomHttpMethod.Get,
            status: Int = 200,
        ) {
            routes.getOrPut(method to path) { ArrayDeque() }
                .addLast(CaliumRoomHttpResponse(status, body))
        }

        fun fail(path: String, status: Int, method: CaliumRoomHttpMethod = CaliumRoomHttpMethod.Get) {
            route(path, """{"success":false,"error":"boom"}""", method = method, status = status)
        }

        fun blockPath(path: String) {
            blockedPath = path
            blockedGate = CompletableDeferred()
            blockedStarted = CompletableDeferred()
        }

        suspend fun awaitBlockedRequest() {
            blockedStarted?.await()
        }

        fun releaseBlockedRequest() {
            blockedGate?.complete(Unit)
        }

        override suspend fun request(
            method: CaliumRoomHttpMethod,
            path: String,
            body: String?,
        ): CaliumRoomHttpResponse = request(method, path, emptyMap(), body)

        override suspend fun request(
            method: CaliumRoomHttpMethod,
            path: String,
            query: Map<String, String>,
            body: String?,
        ): CaliumRoomHttpResponse {
            requests += Triple(method, path, body)
            if (blockedPath == path) {
                blockedStarted?.complete(Unit)
                blockedGate?.await()
                blockedPath = null
            }
            return routes[method to path]?.removeFirstOrNull()
                ?: CaliumRoomHttpResponse(404, """{"success":false,"error":"missing"}""")
        }

        override suspend fun connect(): CaliumRoomSocket = error("lists do not open sockets")
    }

    private companion object {
        val DETAIL_JSON = """
            {"success":true,
             "list":{"id":"l1","userId":"u1","name":"Koleksiyon","description":"Seçkiler",
                     "isPublic":true,"_count":{"likes":4},
                     "items":[
                       {"id":"i1","listId":"l1","animeId":"a1","name":"One Piece","poster":"https://x/p1.jpg"},
                       {"id":"i2","listId":"l1","animeId":"a2","name":"Naruto","poster":null}
                     ],
                     "user":{"username":"bob","displayName":"Bob","avatarUrl":null}},
             "isOwner":false,"liked":true}
        """.trimIndent()

        val DETAIL_JSON_UNLIKED = DETAIL_JSON.replace("\"liked\":true", "\"liked\":false")

        val OWNER_PRIVATE_JSON = """
            {"success":true,
             "list":{"id":"own-private","name":"Gizli Seçki","isPublic":false,
                     "_count":{"likes":0},
                     "items":[{"id":"i3","listId":"own-private","animeId":"a3","name":"Berserk"}],
                     "user":{"username":"bob","displayName":"Bob"}},
             "isOwner":true,"liked":false}
        """.trimIndent()

        val OWNER_PUBLIC_JSON = """
            {"success":true,
             "list":{"id":"mine","name":"Benim Listem","isPublic":true,
                     "_count":{"likes":2},
                     "items":[{"id":"i4","listId":"mine","animeId":"a4","name":"Monster"}],
                     "user":{"username":"bob","displayName":"Bob"}},
             "isOwner":true,"liked":false}
        """.trimIndent()

        val OTHER_LIST_JSON = """
            {"success":true,
             "list":{"id":"l2","name":"Diğer","isPublic":true,"_count":{"likes":0},
                     "items":[],"user":{"username":"cara","displayName":"Cara"}},
             "isOwner":false,"liked":false}
        """.trimIndent()
    }
}
