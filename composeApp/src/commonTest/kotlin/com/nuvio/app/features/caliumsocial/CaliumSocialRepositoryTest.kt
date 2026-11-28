package com.nuvio.app.features.caliumsocial

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaliumSocialRepositoryTest {

    @Test
    fun refreshLoadsFriendsRequestsAndNotifications() = runBlocking {
        val gateway = FakeSocialGateway()
        gateway.route(CaliumSocialPaths.FRIENDS, """{"success":true,"items":[{"id":"u2","username":"bob","displayName":"Bob"}]}""")
        gateway.route(
            CaliumSocialPaths.FOLLOW_REQUESTS,
            """{"success":true,"requests":[{"id":"r1","requester":{"id":"u3","username":"cara","displayName":"Cara"}}]}""",
        )
        gateway.route(
            CaliumSocialPaths.NOTIFICATIONS,
            """{"success":true,"unreadCount":2,"items":[{"id":"n1","type":"invite","payload":{"displayName":"Bob"}}]}""",
        )
        val repository = CaliumSocialRepository(CaliumSocialApi(CaliumHttp(gateway)))
        repository.refresh()

        val state = repository.state.value
        assertEquals(1, state.friends.size)
        assertEquals("Bob", state.friends.first().displayName)
        assertEquals(1, state.requests.size)
        assertEquals("Cara", state.requests.first().requester.displayName)
        assertEquals(1, state.notifications.size)
        assertEquals(2, state.unreadCount)
        assertEquals("Bob", state.notifications.first().payloadDisplayName())
        assertTrue(state.hasContent)
        assertFalse(state.loading)
        assertNull(state.error)
    }

    @Test
    fun emptyResponsesProduceAnEmptyButSuccessfulState() = runBlocking {
        val gateway = FakeSocialGateway()
        gateway.route(CaliumSocialPaths.FRIENDS, """{"success":true,"items":[]}""")
        gateway.route(CaliumSocialPaths.FOLLOW_REQUESTS, """{"success":true,"requests":[]}""")
        gateway.route(CaliumSocialPaths.NOTIFICATIONS, """{"success":true,"unreadCount":0,"items":[]}""")
        val repository = CaliumSocialRepository(CaliumSocialApi(CaliumHttp(gateway)))
        repository.refresh()
        val state = repository.state.value
        assertFalse(state.hasContent)
        assertFalse(state.loading)
        assertNull(state.error)
    }

    @Test
    fun oneFailingEndpointKeepsTheOtherLists() = runBlocking {
        val gateway = FakeSocialGateway()
        gateway.route(CaliumSocialPaths.FRIENDS, """{"success":true,"items":[{"id":"u2","username":"bob"}]}""")
        gateway.fail(CaliumSocialPaths.FOLLOW_REQUESTS, status = 500)
        gateway.route(CaliumSocialPaths.NOTIFICATIONS, """{"success":true,"unreadCount":1,"items":[]}""")
        val repository = CaliumSocialRepository(CaliumSocialApi(CaliumHttp(gateway)))
        repository.refresh()
        val state = repository.state.value
        assertEquals(1, state.friends.size)
        assertEquals(1, state.unreadCount)
        assertEquals(CaliumRoomError.Unknown, state.error)
    }

    @Test
    fun shortSearchDoesNotHitTheNetwork() = runBlocking {
        val gateway = FakeSocialGateway()
        val repository = CaliumSocialRepository(CaliumSocialApi(CaliumHttp(gateway)))
        repository.search("a")
        assertTrue(repository.state.value.searchResults.isEmpty())
        assertTrue(gateway.requests.isEmpty())
    }

    @Test
    fun searchAndFollowUpdateTheResultRow() = runBlocking {
        val gateway = FakeSocialGateway()
        gateway.route(
            CaliumSocialPaths.USER_SEARCH,
            """{"success":true,"items":[{"id":"u2","username":"bob","followStatus":"none"}]}""",
        )
        gateway.route(CaliumSocialPaths.follow("bob"), """{"success":true,"status":"following"}""", method = CaliumRoomHttpMethod.Post)
        val repository = CaliumSocialRepository(CaliumSocialApi(CaliumHttp(gateway), gateway))
        repository.search("bob")
        assertEquals("bob", repository.state.value.searchResults.first().username)
        assertEquals("bob", repository.state.value.completedSearchQuery)
        assertEquals(mapOf("q" to "bob"), gateway.queries.single().second)
        assertTrue(gateway.requests.none { it.second.contains("?") })

        assertTrue(repository.follow(repository.state.value.searchResults.first()))
        assertEquals("following", repository.state.value.searchResults.first().followStatus)
    }

    @Test
    fun acceptingARequestMovesTheFriendAndClearsTheRow() = runBlocking {
        val gateway = FakeSocialGateway()
        gateway.route(CaliumSocialPaths.FOLLOW_REQUESTS, """{"success":true,"requests":[{"id":"r1","requester":{"id":"u3","username":"cara"}}]}""")
        gateway.route(CaliumSocialPaths.FRIENDS, """{"success":true,"items":[]}""")
        gateway.route(CaliumSocialPaths.NOTIFICATIONS, """{"success":true,"unreadCount":0,"items":[]}""")
        gateway.route(CaliumSocialPaths.followRequest("cara"), """{"success":true,"status":"accepted"}""", method = CaliumRoomHttpMethod.Patch)
        val repository = CaliumSocialRepository(CaliumSocialApi(CaliumHttp(gateway)))
        repository.refresh()
        val request = repository.state.value.requests.single()

        assertTrue(repository.respondToRequest(request, accept = true))
        assertTrue(repository.state.value.requests.isEmpty())
        assertEquals("cara", repository.state.value.friends.single().username)
        assertTrue(gateway.requests.any { it.first == CaliumRoomHttpMethod.Patch && it.second == CaliumSocialPaths.followRequest("cara") })
    }

    @Test
    fun markingNotificationsReadClearsTheUnreadBadge() = runBlocking {
        val gateway = FakeSocialGateway()
        gateway.route(CaliumSocialPaths.FRIENDS, """{"success":true,"items":[]}""")
        gateway.route(CaliumSocialPaths.FOLLOW_REQUESTS, """{"success":true,"requests":[]}""")
        gateway.route(
            CaliumSocialPaths.NOTIFICATIONS,
            """{"success":true,"unreadCount":1,"items":[{"id":"n1","type":"invite","payload":{}}]}""",
        )
        gateway.route(CaliumSocialPaths.NOTIFICATIONS, """{"success":true}""", method = CaliumRoomHttpMethod.Patch)
        val repository = CaliumSocialRepository(CaliumSocialApi(CaliumHttp(gateway)))
        repository.refresh()
        assertEquals(1, repository.state.value.unreadCount)

        assertTrue(repository.markAllNotificationsRead())
        assertEquals(0, repository.state.value.unreadCount)
        assertFalse(repository.state.value.notifications.first().unread)
    }

    @Test
    fun markingOneNotificationReadUpdatesTheBadgeAndBody() = runBlocking {
        val gateway = FakeSocialGateway()
        gateway.route(CaliumSocialPaths.FRIENDS, """{"success":true,"items":[]}""")
        gateway.route(CaliumSocialPaths.FOLLOW_REQUESTS, """{"success":true,"requests":[]}""")
        gateway.route(
            CaliumSocialPaths.NOTIFICATIONS,
            """{"success":true,"unreadCount":2,"items":[""" +
                """{"id":"n1","type":"follow","payload":{}},""" +
                """{"id":"n2","type":"invite","payload":{}}]}""",
        )
        gateway.route(CaliumSocialPaths.NOTIFICATIONS, """{"success":true}""", method = CaliumRoomHttpMethod.Patch)
        val repository = CaliumSocialRepository(CaliumSocialApi(CaliumHttp(gateway)))
        repository.refresh()
        assertEquals(2, repository.state.value.unreadCount)

        assertTrue(repository.markNotificationRead(repository.state.value.notifications.first()))
        assertEquals(1, repository.state.value.unreadCount)
        assertEquals("read", repository.state.value.notifications.first().readAt)
        val patch = gateway.requests.last { it.first == CaliumRoomHttpMethod.Patch }
        assertTrue(patch.third!!.contains("\"n1\""))
    }

    private class FakeSocialGateway : CaliumRoomGateway, CaliumRoomQuery {
        val requests = mutableListOf<Triple<CaliumRoomHttpMethod, String, String?>>()
        val queries = mutableListOf<Pair<String, Map<String, String>>>()
        private val routes = mutableMapOf<Pair<CaliumRoomHttpMethod, String>, CaliumRoomHttpResponse>()

        fun route(
            path: String,
            body: String,
            method: CaliumRoomHttpMethod = CaliumRoomHttpMethod.Get,
            status: Int = 200,
        ) {
            routes[method to path] = CaliumRoomHttpResponse(status, body)
        }

        fun fail(path: String, status: Int, method: CaliumRoomHttpMethod = CaliumRoomHttpMethod.Get) {
            routes[method to path] = CaliumRoomHttpResponse(status, """{"success":false,"error":"boom"}""")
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
            if (query.isNotEmpty()) queries += path to query
            return routes[method to path] ?: CaliumRoomHttpResponse(404, """{"success":false,"error":"missing"}""")
        }

        override suspend fun connect(): CaliumRoomSocket = error("social does not open sockets")
    }
}
