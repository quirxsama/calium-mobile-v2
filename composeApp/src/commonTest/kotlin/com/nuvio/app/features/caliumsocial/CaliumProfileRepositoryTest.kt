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

class CaliumProfileRepositoryTest {

    @Test
    fun profileLoadsStatsSectionsAndFirstCommentsPage() = runBlocking {
        val gateway = ProfileGateway().apply {
            route(CaliumSocialPaths.user("bob"), PROFILE_JSON)
            route(CaliumSocialPaths.userComments("bob"), COMMENTS_FIRST_PAGE)
        }
        val repository = repository(gateway)

        repository.loadProfile("bob")

        val state = repository.profileState.value
        val profile = assertNotNull(state.profile)
        assertEquals("bob", profile.username)
        assertEquals("Bob", profile.displayName)
        assertEquals(5, profile.favoritesCount)
        assertEquals(3, profile.listsCount)
        assertEquals(12, profile.followersCount)
        assertEquals(7, profile.followingCount)
        assertEquals(4, profile.friendsCount)
        assertEquals(CaliumFollowState.Following, profile.followStatus)
        assertTrue(profile.canFollow)
        assertFalse(profile.restricted)
        assertTrue(profile.historyVisible)
        assertEquals(1, profile.lists.size)
        val list = profile.lists.single()
        assertEquals("Listem", list.name)
        assertEquals(8, list.itemCount)
        assertEquals(2, list.likeCount)
        assertNull(list.liked)
        assertEquals(1, profile.recentHistory.size)
        assertEquals("One Piece", profile.recentHistory.single().animeName)
        assertEquals(1, state.comments.size)
        assertEquals("Harika bölüm.", state.comments.single().body)
        assertTrue(state.commentsVisible)
        assertEquals("c1", state.nextCursor)
        assertFalse(state.loading)
        assertNull(state.error)
        assertNull(state.commentsError)

        assertEquals("10", gateway.queries.single().second["limit"])
        assertFalse(gateway.queries.single().second.containsKey("cursor"))
    }

    @Test
    fun restrictedProfileKeepsTheBaseUserAndPrivateSections() = runBlocking {
        val gateway = ProfileGateway().apply {
            route(
                CaliumSocialPaths.user("gizli"),
                """
                {"success":true,
                 "user":{"id":"u9","username":"gizli","displayName":"Gizli","isPrivate":true,
                         "profilePublic":false,"listsPublic":false,"historyPublic":false,
                         "commentsPublic":false,"_count":{"followers":2,"friends":1}},
                 "isOwner":false,"followStatus":"not_following","lists":[],
                 "recentHistory":[],"historyVisible":false,"restricted":true}
                """.trimIndent(),
            )
            route(CaliumSocialPaths.userComments("gizli"), """{"success":true,"data":{"comments":[],"nextCursor":null,"visible":false}}""")
        }
        val repository = repository(gateway)

        repository.loadProfile("gizli")

        val profile = assertNotNull(repository.profileState.value.profile)
        assertTrue(profile.restricted)
        assertTrue(profile.isPrivate)
        assertFalse(profile.historyVisible)
        assertTrue(profile.lists.isEmpty())
        assertFalse(repository.profileState.value.commentsVisible)
    }

    @Test
    fun commentPaginationAppendsOnlyNewRowsAndForwardsTheCursor() = runBlocking {
        val gateway = ProfileGateway().apply {
            route(CaliumSocialPaths.user("bob"), PROFILE_JSON)
            route(CaliumSocialPaths.userComments("bob"), COMMENTS_FIRST_PAGE)
            route(
                CaliumSocialPaths.userComments("bob"),
                """
                {"success":true,"data":{"comments":[
                  {"id":"c2","animeId":"a1","body":"iki","user":{"id":"u1","username":"bob"}},
                  {"id":"c3","animeId":"a1","body":"üç","user":{"id":"u1","username":"bob"}}
                ],"nextCursor":null,"visible":true}}
                """.trimIndent(),
            )
        }
        val repository = repository(gateway)
        repository.loadProfile("bob")

        repository.loadMoreProfileComments()

        val state = repository.profileState.value
        assertEquals(listOf("c1", "c2", "c3"), state.comments.map { it.id })
        assertNull(state.nextCursor)
        assertFalse(state.loadingMoreComments)
        val second = gateway.queries.last()
        assertEquals("c1", second.second["cursor"])
        assertEquals("10", second.second["limit"])
    }

    @Test
    fun commentFailureKeepsTheProfileAndSurfacesAnInlineError() = runBlocking {
        val gateway = ProfileGateway().apply {
            route(CaliumSocialPaths.user("bob"), PROFILE_JSON)
            fail(CaliumSocialPaths.userComments("bob"), status = 500)
        }
        val repository = repository(gateway)

        repository.loadProfile("bob")

        val state = repository.profileState.value
        assertNotNull(state.profile)
        assertTrue(state.comments.isEmpty())
        assertNull(state.error)
        assertNotNull(state.commentsError)
        assertFalse(state.loading)
    }

    @Test
    fun followThenUnfollowAdjustsTheFollowerCount() = runBlocking {
        val gateway = ProfileGateway().apply {
            route(CaliumSocialPaths.user("bob"), PROFILE_JSON_NOT_FOLLOWING)
            route(CaliumSocialPaths.userComments("bob"), EMPTY_COMMENTS)
            route(
                CaliumSocialPaths.follow("bob"),
                """{"success":true,"status":"following"}""",
                method = CaliumRoomHttpMethod.Post,
            )
            route(
                CaliumSocialPaths.follow("bob"),
                """{"success":true,"status":"not_following"}""",
                method = CaliumRoomHttpMethod.Delete,
            )
        }
        val repository = repository(gateway)
        repository.loadProfile("bob")
        assertEquals(CaliumFollowState.None, repository.profileState.value.profile?.followStatus)
        assertEquals(12, repository.profileState.value.profile?.followersCount)

        assertTrue(repository.toggleProfileFollow())
        assertEquals(CaliumFollowState.Following, repository.profileState.value.profile?.followStatus)
        assertEquals(13, repository.profileState.value.profile?.followersCount)

        assertTrue(repository.toggleProfileFollow())
        assertEquals(CaliumFollowState.None, repository.profileState.value.profile?.followStatus)
        assertEquals(12, repository.profileState.value.profile?.followersCount)
        assertTrue(gateway.requests.any { it.first == CaliumRoomHttpMethod.Post })
        assertTrue(gateway.requests.any { it.first == CaliumRoomHttpMethod.Delete })
    }

    @Test
    fun pendingRequestDoesNotChangeTheFollowerCountAndCancelClearsIt() = runBlocking {
        val gateway = ProfileGateway().apply {
            route(CaliumSocialPaths.user("bob"), PROFILE_JSON_NOT_FOLLOWING)
            route(CaliumSocialPaths.userComments("bob"), EMPTY_COMMENTS)
            route(
                CaliumSocialPaths.follow("bob"),
                """{"success":true,"status":"requested"}""",
                method = CaliumRoomHttpMethod.Post,
            )
            route(
                CaliumSocialPaths.follow("bob"),
                """{"success":true,"status":"not_following"}""",
                method = CaliumRoomHttpMethod.Delete,
            )
        }
        val repository = repository(gateway)
        repository.loadProfile("bob")

        assertTrue(repository.toggleProfileFollow())
        assertEquals(CaliumFollowState.Requested, repository.profileState.value.profile?.followStatus)
        assertEquals(12, repository.profileState.value.profile?.followersCount)

        assertTrue(repository.toggleProfileFollow())
        assertEquals(CaliumFollowState.None, repository.profileState.value.profile?.followStatus)
        assertEquals(12, repository.profileState.value.profile?.followersCount)
    }

    @Test
    fun profileLoadResolvesTheListLikeStateWhenTheProbeSucceeds() = runBlocking {
        val gateway = ProfileGateway().apply {
            route(CaliumSocialPaths.user("bob"), PROFILE_JSON)
            route(CaliumSocialPaths.userComments("bob"), EMPTY_COMMENTS)
            route(
                CaliumSocialPaths.list("l1"),
                """{"success":true,"list":{"id":"l1","name":"Listem","_count":{"likes":5}},"isOwner":false,"liked":true}""",
            )
        }
        val repository = repository(gateway)

        repository.loadProfile("bob")

        val list = repository.profileState.value.profile?.lists?.single()
        assertEquals(true, list?.liked)
        assertEquals(5, list?.likeCount)
        assertEquals(8, list?.itemCount)
    }

    @Test
    fun unknownListLikeFallsBackToDetailBeforeTogglingAndTheCountFollows() = runBlocking {
        val gateway = ProfileGateway().apply {
            route(CaliumSocialPaths.user("bob"), PROFILE_JSON)
            route(CaliumSocialPaths.userComments("bob"), EMPTY_COMMENTS)
            route(CaliumSocialPaths.listLike("l1"), """{"success":true,"liked":true}""", method = CaliumRoomHttpMethod.Post)
            route(CaliumSocialPaths.listLike("l1"), """{"success":true,"liked":false}""", method = CaliumRoomHttpMethod.Delete)
        }
        val repository = repository(gateway)
        repository.loadProfile("bob")
        assertNull(repository.profileState.value.profile?.lists?.single()?.liked)

        // The proactive probe failed; the on-demand toggle resolves the real state first.
        gateway.route(
            CaliumSocialPaths.list("l1"),
            """{"success":true,"list":{"id":"l1","name":"Listem","_count":{"likes":2}},"isOwner":false,"liked":false}""",
        )
        assertTrue(repository.toggleProfileListLike("l1"))
        var list = repository.profileState.value.profile?.lists?.single()
        assertEquals(true, list?.liked)
        assertEquals(3, list?.likeCount)
        assertEquals(
            2,
            gateway.requests.count { it.first == CaliumRoomHttpMethod.Get && it.second == CaliumSocialPaths.list("l1") },
        )

        assertTrue(repository.toggleProfileListLike("l1"))
        list = repository.profileState.value.profile?.lists?.single()
        assertEquals(false, list?.liked)
        assertEquals(2, list?.likeCount)
        assertTrue(gateway.requests.any { it.first == CaliumRoomHttpMethod.Delete })
    }

    @Test
    fun clearAllNotificationsDeletesTheHistoryAndClearsTheBadge() = runBlocking {
        val gateway = ProfileGateway().apply {
            route(CaliumSocialPaths.FRIENDS, """{"success":true,"items":[]}""")
            route(CaliumSocialPaths.FOLLOWING, """{"success":true,"items":[]}""")
            route(CaliumSocialPaths.FOLLOW_REQUESTS, """{"success":true,"requests":[]}""")
            route(
                CaliumSocialPaths.NOTIFICATIONS,
                """{"success":true,"unreadCount":2,"items":[{"id":"n1","type":"follow","payload":{}}]}""",
            )
            route(
                CaliumSocialPaths.NOTIFICATIONS,
                """{"success":true}""",
                method = CaliumRoomHttpMethod.Delete,
            )
        }
        val repository = repository(gateway)
        repository.refresh()
        assertEquals(1, repository.state.value.notifications.size)

        assertTrue(repository.clearAllNotifications())

        assertTrue(repository.state.value.notifications.isEmpty())
        assertEquals(0, repository.state.value.unreadCount)
        assertTrue(gateway.requests.any { it.first == CaliumRoomHttpMethod.Delete && it.second == CaliumSocialPaths.NOTIFICATIONS })
    }

    @Test
    fun friendsAndFollowingAreMergedAndOptionalActivityIsPreserved() = runBlocking {
        val gateway = ProfileGateway().apply {
            route(
                CaliumSocialPaths.FRIENDS,
                """{"success":true,"items":[{"id":"u2","username":"bob","displayName":"Bob","allowOfflineInvites":true}]}""",
            )
            route(
                CaliumSocialPaths.FOLLOWING,
                """{"success":true,"items":[
                  {"id":"u2","username":"bob","isOnline":true,"activity":{"animeId":"a1","animeTitle":"One Piece"}},
                  {"id":"u4","username":"cara","displayName":"Cara"}
                ]}""",
            )
            route(CaliumSocialPaths.FOLLOW_REQUESTS, """{"success":true,"requests":[]}""")
            route(CaliumSocialPaths.NOTIFICATIONS, """{"success":true,"unreadCount":0,"items":[]}""")
        }
        val repository = repository(gateway)

        repository.refresh()

        val friends = repository.state.value.friends
        assertEquals(listOf("bob", "cara"), friends.map { it.username })
        val bob = friends.first()
        assertEquals("Bob", bob.displayName)
        assertEquals(true, bob.isOnline)
        assertNull(friends.last().isOnline)
        assertTrue(bob.allowOfflineInvites)
        assertEquals("One Piece", bob.activityTitle)
        assertTrue(gateway.requests.any { it.second == CaliumSocialPaths.FOLLOWING })
    }

    @Test
    fun followingFailureStillShowsFriendsAndOnlyATotalFailureIsReported() = runBlocking {
        val gateway = ProfileGateway().apply {
            route(CaliumSocialPaths.FRIENDS, """{"success":true,"items":[{"id":"u2","username":"bob"}]}""")
            fail(CaliumSocialPaths.FOLLOWING, status = 500)
            route(CaliumSocialPaths.FOLLOW_REQUESTS, """{"success":true,"requests":[]}""")
            route(CaliumSocialPaths.NOTIFICATIONS, """{"success":true,"unreadCount":0,"items":[]}""")
        }
        val repository = repository(gateway)

        repository.refresh()

        assertEquals(1, repository.state.value.friends.size)
        assertNull(repository.state.value.error)

        val failing = ProfileGateway().apply {
            fail(CaliumSocialPaths.FRIENDS, status = 500)
            fail(CaliumSocialPaths.FOLLOWING, status = 500)
            route(CaliumSocialPaths.FOLLOW_REQUESTS, """{"success":true,"requests":[]}""")
            route(CaliumSocialPaths.NOTIFICATIONS, """{"success":true,"unreadCount":0,"items":[]}""")
        }
        val failingRepository = repository(failing)
        failingRepository.refresh()
        assertEquals(CaliumRoomError.Unknown, failingRepository.state.value.error)
    }

    @Test
    fun aCommentPageForThePreviousProfileIsDiscardedWhenTheProfileKeyChanges() = runBlocking {
        val gateway = ProfileGateway().apply {
            route(CaliumSocialPaths.user("bob"), PROFILE_JSON)
            route(CaliumSocialPaths.userComments("bob"), COMMENTS_FIRST_PAGE)
            route(CaliumSocialPaths.userComments("bob"), COMMENTS_SECOND_PAGE)
            route(CaliumSocialPaths.user("cara"), PROFILE_JSON_CARA)
            route(CaliumSocialPaths.userComments("cara"), CARA_COMMENTS)
        }
        val repository = repository(gateway)
        repository.loadProfile("bob")
        assertEquals(listOf("c1"), repository.profileState.value.comments.map { it.id })

        gateway.blockCursor("c1")
        val loadMore = launch { repository.loadMoreProfileComments() }
        gateway.awaitBlockedCommentRequest()

        // The user opens another profile while Bob's next comments page is in flight.
        repository.loadProfile("cara")
        assertEquals("cara", repository.profileState.value.profile?.username)
        assertEquals(listOf("cara-1"), repository.profileState.value.comments.map { it.id })

        gateway.releaseBlockedCommentRequest()
        loadMore.join()

        assertEquals("cara", repository.profileState.value.profile?.username)
        assertEquals(listOf("cara-1"), repository.profileState.value.comments.map { it.id })
        assertEquals("cara", repository.profileState.value.username)
    }

    private fun repository(gateway: ProfileGateway) =
        CaliumSocialRepository(CaliumSocialApi(CaliumHttp(gateway), gateway))

    private class ProfileGateway : CaliumRoomGateway, CaliumRoomQuery {
        val requests = mutableListOf<Triple<CaliumRoomHttpMethod, String, String?>>()
        val queries = mutableListOf<Pair<String, Map<String, String>>>()
        private val routes = mutableMapOf<Pair<CaliumRoomHttpMethod, String>, ArrayDeque<CaliumRoomHttpResponse>>()
        private var blockedCursor: String? = null
        private var blockedGate: CompletableDeferred<Unit>? = null
        private var blockedStarted: CompletableDeferred<Unit>? = null

        fun blockCursor(cursor: String) {
            blockedCursor = cursor
            blockedGate = CompletableDeferred()
            blockedStarted = CompletableDeferred()
        }

        suspend fun awaitBlockedCommentRequest() {
            blockedStarted?.await()
        }

        fun releaseBlockedCommentRequest() {
            blockedGate?.complete(Unit)
        }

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
            if (blockedCursor != null && query["cursor"] == blockedCursor) {
                blockedStarted?.complete(Unit)
                blockedGate?.await()
                blockedCursor = null
            }
            return routes[method to path]?.removeFirstOrNull()
                ?: CaliumRoomHttpResponse(404, """{"success":false,"error":"missing"}""")
        }

        override suspend fun connect(): CaliumRoomSocket = error("social does not open sockets")
    }

    private companion object {
        val PROFILE_JSON = """
            {"success":true,
             "user":{"id":"u1","username":"bob","displayName":"Bob","bio":"Merhaba",
                     "profilePublic":true,"listsPublic":true,"historyPublic":true,
                     "commentsPublic":true,"isPrivate":false,"createdAt":"2024-05-06T10:00:00.000Z",
                     "_count":{"favorites":5,"lists":3,"followers":12,"following":7,"friends":4}},
             "isOwner":false,"followStatus":"following",
             "lists":[{"id":"l1","name":"Listem","description":"Koleksiyon","isPublic":true,
                       "_count":{"items":8,"likes":2}}],
             "recentHistory":[{"animeId":"a1","animeName":"One Piece","poster":null,
                               "episodeId":"e1","episodeName":"Bölüm 1","episodeNumber":1,
                               "seasonNumber":1,"progress":600.0,"duration":1200.0,"updatedAt":1715000000000}],
             "historyVisible":true,"restricted":false}
        """.trimIndent()

        val PROFILE_JSON_NOT_FOLLOWING = PROFILE_JSON
            .replace("\"followStatus\":\"following\"", "\"followStatus\":\"not_following\"")

        val COMMENTS_FIRST_PAGE = """
            {"success":true,"data":{"comments":[
              {"id":"c1","animeId":"a1","episodeId":"e1","body":"Harika bölüm.",
               "createdAt":"2024-05-06T10:00:00.000Z","canDelete":false,
               "user":{"id":"u1","username":"bob","displayName":"Bob"}}
            ],"nextCursor":"c1","visible":true}}
        """.trimIndent()

        val COMMENTS_SECOND_PAGE = """
            {"success":true,"data":{"comments":[
              {"id":"c2","animeId":"a1","body":"Bob devam.",
               "user":{"id":"u1","username":"bob","displayName":"Bob"}}
            ],"nextCursor":null,"visible":true}}
        """.trimIndent()

        val PROFILE_JSON_CARA = """
            {"success":true,
             "user":{"id":"u5","username":"cara","displayName":"Cara","profilePublic":true,
                     "listsPublic":true,"historyPublic":true,"commentsPublic":true,
                     "isPrivate":false,"_count":{"followers":1,"friends":0}},
             "isOwner":false,"followStatus":"not_following","lists":[],
             "recentHistory":[],"historyVisible":true,"restricted":false}
        """.trimIndent()

        val CARA_COMMENTS = """
            {"success":true,"data":{"comments":[
              {"id":"cara-1","animeId":"a2","body":"Cara yorumu.",
               "user":{"id":"u5","username":"cara","displayName":"Cara"}}
            ],"nextCursor":null,"visible":true}}
        """.trimIndent()

        val EMPTY_COMMENTS = """{"success":true,"data":{"comments":[],"nextCursor":null,"visible":true}}"""
    }
}
