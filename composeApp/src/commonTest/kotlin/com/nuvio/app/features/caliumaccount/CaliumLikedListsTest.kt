package com.nuvio.app.features.caliumaccount

import com.nuvio.app.features.caliumtracking.CaliumOAuthSession
import com.nuvio.app.features.caliumtracking.CaliumOAuthUser
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Focused contract tests for `GET /api/lists/liked` and the Library liked-section actions.
 *
 * The fake executor returns the exact field shape the route selects (id, name, description,
 * user display fields, `_count`). No network, Gradle or Calium deployment is involved.
 */
class CaliumLikedListsTest {

    @Test
    fun `liked feed maps owner and counts and drops a viewer-owned row defensively`() = runBlocking {
        val server = FakeServer()
        val repository = repository(server)

        repository.refreshLiked(force = true)

        val loaded = assertIs<CaliumLikedListsState.Loaded>(repository.likedState.value)
        assertEquals(listOf("liked-1"), loaded.lists.map { it.id })
        val list = loaded.lists.single()
        assertEquals("Liked one", list.name)
        assertEquals("desc", list.description)
        assertEquals(3, list.itemCount)
        assertEquals(5, list.likeCount)
        assertEquals("ada", list.ownerUsername)
        assertEquals("Ada", list.ownerDisplayName)
        assertEquals("Ada", list.ownerName)
        assertNull(loaded.busyListId)
    }

    @Test
    fun `missing liked route is unavailable instead of empty`() = runBlocking<Unit> {
        val server = FakeServer().apply { likedStatus = 404 }
        val repository = repository(server)

        repository.refreshLiked(force = true)

        assertIs<CaliumLikedListsState.Unavailable>(repository.likedState.value)
    }

    @Test
    fun `unlike removes only the liked row and leaves my lists untouched`() = runBlocking {
        val server = FakeServer()
        val repository = repository(server)

        repository.refresh(force = true)
        repository.refreshLiked(force = true)
        val result = repository.unlikeLikedList("liked-1")

        assertTrue(result.isSuccess)
        val owned = assertIs<CaliumListsState.Loaded>(repository.state.value)
        assertEquals(listOf("mine-1"), owned.lists.map { it.id })
        val liked = assertIs<CaliumLikedListsState.Loaded>(repository.likedState.value)
        assertTrue(liked.lists.isEmpty())
        assertNull(liked.busyListId)
        val delete = server.requests.last { it.method == CaliumHttpMethod.Delete }
        assertEquals("/api/lists/liked-1/like", delete.path)
        assertEquals("token-account-a", delete.bearerToken)
        // No owned-list refresh was triggered by the unlike.
        assertEquals(
            1,
            server.requests.count { it.path == CaliumPaths.LISTS && it.method == CaliumHttpMethod.Get },
        )
    }

    @Test
    fun `failed unlike keeps the row and clears busy without touching my lists`() = runBlocking {
        val server = FakeServer().apply { unlikeStatus = 500 }
        val repository = repository(server)

        repository.refresh(force = true)
        repository.refreshLiked(force = true)
        val result = repository.unlikeLikedList("liked-1")

        assertTrue(result.isFailure)
        val owned = assertIs<CaliumListsState.Loaded>(repository.state.value)
        assertEquals(listOf("mine-1"), owned.lists.map { it.id })
        val liked = assertIs<CaliumLikedListsState.Loaded>(repository.likedState.value)
        assertEquals(listOf("liked-1"), liked.lists.map { it.id })
        assertNull(liked.busyListId)
    }

    private suspend fun repository(server: FakeServer): CaliumListsRepository =
        CaliumListsRepository(
            auth = signedInAuth("account-a"),
            api = CaliumListsApi(server),
        )

    private suspend fun signedInAuth(accountId: String): CaliumAuthRepository {
        val auth = CaliumAuthRepository(
            api = CaliumAuthApi(CaliumRequestExecutor { error("unexpected auth request") }),
            storage = FakeStorage(),
        )
        val attempt = auth.beginOAuthAttempt()
        val accepted = auth.acceptOAuthSession(
            session = CaliumOAuthSession(
                token = "token-$accountId",
                user = CaliumOAuthUser(id = accountId, username = "user-$accountId"),
            ),
            attemptGeneration = attempt,
        )
        check(accepted.isSuccess) { "could not seed the Calium session" }
        return auth
    }

    private class FakeServer : CaliumRequestExecutor {
        val requests = mutableListOf<CaliumRequest>()
        var likedStatus = 200
        var unlikeStatus = 200

        override suspend fun execute(request: CaliumRequest): CaliumResponse {
            requests += request
            return when {
                request.path == CaliumPaths.LISTS && request.method == CaliumHttpMethod.Get ->
                    CaliumResponse(200, MY_LISTS)

                request.path == CaliumPaths.LIKED_LISTS && request.method == CaliumHttpMethod.Get ->
                    CaliumResponse(
                        likedStatus,
                        if (likedStatus == 200) LIKED_LISTS else "<html>not found</html>",
                    )

                request.path.endsWith("/like") && request.method == CaliumHttpMethod.Delete ->
                    CaliumResponse(
                        unlikeStatus,
                        if (unlikeStatus == 200) {
                            """{"success":true,"liked":false}"""
                        } else {
                            """{"success":false,"error":"unlike failed"}"""
                        },
                    )

                else -> error("unexpected Calium request ${request.method} ${request.path}")
            }
        }
    }

    private class FakeStorage : CaliumAccountStorage {
        private var secureToken: String? = null
        private val values = mutableMapOf<String, String>()

        override fun loadSecureToken(): String? = secureToken

        override fun saveSecureToken(token: String) {
            secureToken = token
        }

        override fun clearSecureToken() {
            secureToken = null
        }

        override fun loadValue(key: String): String? = values[key]

        override fun saveValue(key: String, value: String) {
            values[key] = value
        }

        override fun removeValue(key: String) {
            values.remove(key)
        }
    }

    private companion object {
        const val MY_LISTS =
            """{"success":true,"lists":[{"id":"mine-1","name":"Mine","description":null,"isPublic":false,"_count":{"items":2,"likes":0}}]}"""

        const val LIKED_LISTS =
            """{"success":true,"lists":[
              {"id":"liked-1","name":"Liked one","description":"desc","user":{"username":"ada","displayName":"Ada","avatarUrl":null},"_count":{"items":3,"likes":5}},
              {"id":"liked-own","name":"Own list","description":null,"user":{"username":"user-account-a","displayName":null,"avatarUrl":null},"_count":{"items":1,"likes":1}}
            ]}"""
    }
}
