package com.nuvio.app.features.caliumaccount

import com.nuvio.app.features.caliumtracking.CaliumOAuthSession
import com.nuvio.app.features.caliumtracking.CaliumOAuthUser
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The sheet's inline "new list" flow is create + add as two independent server calls. These tests
 * pin the real calls and the partial-success state: a created list must stay usable, and retrying
 * the add must not create a second list.
 *
 * Everything runs against [FakeListsServer]; no network, session cookie or Calium deployment.
 */
class CaliumAddToListCreateFlowTest {

    @Test
    fun `inline new list creates once and adds the selected title`() = runBlocking {
        val server = FakeListsServer()
        val controller = controller(signedInAuth("account-a"), server)

        val outcome = controller.createListAndAdd(
            state = CaliumAddToListController.OpenState("account-a"),
            name = "Watchlist",
            description = null,
            isPublic = true,
            animeId = "anime-1",
            animeName = "Title One",
            poster = "https://example.invalid/poster.jpg",
        )

        val added = assertIs<CaliumCreateAddOutcome.Added>(outcome)
        assertEquals("Watchlist", added.list.name)
        assertEquals(1, server.createCount)
        assertEquals(1, server.itemAddCount)
        assertEquals(setOf("anime-1"), server.itemsOf(added.list.id))
        assertEquals(listOf("Watchlist"), server.listNames())
    }

    @Test
    fun `created list survives a failed add and retry does not create a duplicate`() = runBlocking {
        val server = FakeListsServer()
        val controller = controller(signedInAuth("account-a"), server)
        server.failAdd = true

        val outcome = controller.createListAndAdd(
            state = CaliumAddToListController.OpenState("account-a"),
            name = "Watchlist",
            description = "Kept",
            isPublic = false,
            animeId = "anime-1",
            animeName = "Title One",
            poster = null,
        )

        val partial = assertIs<CaliumCreateAddOutcome.CreatedNotAdded>(outcome)
        assertEquals("add failed", partial.error)
        assertEquals(1, server.createCount)
        assertTrue(server.itemsOf(partial.list.id).isEmpty())
        // The list exists on the server already, so the sheet can show it right away.
        assertEquals(listOf("Watchlist"), server.listNames())

        server.failAdd = false
        val retry = controller.add(
            state = CaliumAddToListController.OpenState("account-a"),
            listId = partial.list.id,
            animeId = "anime-1",
            animeName = "Title One",
            poster = null,
        )

        assertTrue(retry.isSuccess)
        assertEquals(1, server.createCount)
        assertEquals(2, server.itemAddCount)
        assertEquals(setOf("anime-1"), server.itemsOf(partial.list.id))
    }

    @Test
    fun `failed create writes nothing`() = runBlocking {
        val server = FakeListsServer()
        val controller = controller(signedInAuth("account-a"), server)
        server.failCreate = true

        val outcome = controller.createListAndAdd(
            state = CaliumAddToListController.OpenState("account-a"),
            name = "Watchlist",
            description = null,
            isPublic = true,
            animeId = "anime-1",
            animeName = "Title One",
            poster = null,
        )

        val failed = assertIs<CaliumCreateAddOutcome.CreateFailed>(outcome)
        assertEquals("create failed", failed.error)
        assertEquals(0, server.itemAddCount)
        assertTrue(server.listNames().isEmpty())
    }

    @Test
    fun `sheet fenced to another account never creates`() = runBlocking {
        val server = FakeListsServer()
        val controller = controller(signedInAuth("account-b"), server)

        val outcome = controller.createListAndAdd(
            state = CaliumAddToListController.OpenState("account-a"),
            name = "Watchlist",
            description = null,
            isPublic = true,
            animeId = "anime-1",
            animeName = "Title One",
            poster = null,
        )

        assertEquals(CaliumCreateAddOutcome.AccountChanged, outcome)
        assertTrue(server.requests.isEmpty())
    }

    private fun controller(
        auth: CaliumAuthRepository,
        server: FakeListsServer,
    ): CaliumAddToListController =
        CaliumAddToListController(CaliumListsRepository(auth, CaliumListsApi(server))) {
            auth.currentUser()?.id
        }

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

    private class FakeListsServer : CaliumRequestExecutor {
        private class FakeList(
            val id: String,
            val name: String,
            val description: String?,
            val isPublic: Boolean,
            val items: MutableList<Pair<String, String>> = mutableListOf(),
        )

        val requests = mutableListOf<CaliumRequest>()
        var failCreate = false
        var failAdd = false
        private var created = 0
        private val lists = LinkedHashMap<String, FakeList>()

        val createCount: Int
            get() = requests.count {
                it.path == CaliumPaths.LISTS && it.method == CaliumHttpMethod.Post
            }

        val itemAddCount: Int
            get() = requests.count {
                it.path.endsWith("/items") && it.method == CaliumHttpMethod.Post
            }

        fun listNames(): List<String> = lists.values.map { it.name }

        fun itemsOf(listId: String): Set<String> =
            lists[listId]?.items.orEmpty().map { it.first }.toSet()

        override suspend fun execute(request: CaliumRequest): CaliumResponse {
            requests += request
            return when {
                request.path == CaliumPaths.LISTS && request.method == CaliumHttpMethod.Get ->
                    CaliumResponse(200, """{"success":true,"lists":[${wireList(lists.values)}]}""")

                request.path == CaliumPaths.LISTS && request.method == CaliumHttpMethod.Post -> {
                    if (failCreate) {
                        CaliumResponse(500, """{"success":false,"error":"create failed"}""")
                    } else {
                        created += 1
                        val payload = Json.parseToJsonElement(request.body.orEmpty()).jsonObject
                        val list = FakeList(
                            id = "list-$created",
                            name = payload["name"]?.jsonPrimitive?.content.orEmpty(),
                            description = payload["description"]
                                ?.takeUnless { it is JsonNull }
                                ?.jsonPrimitive
                                ?.content,
                            isPublic = payload["isPublic"]?.jsonPrimitive?.content == "true",
                        )
                        lists[list.id] = list
                        CaliumResponse(
                            201,
                            """{"success":true,"list":${wireList(listOf(list))}}""",
                        )
                    }
                }

                request.path.endsWith("/items") && request.method == CaliumHttpMethod.Post -> {
                    if (failAdd) {
                        CaliumResponse(500, """{"success":false,"error":"add failed"}""")
                    } else {
                        val listId = request.path
                            .removePrefix("${CaliumPaths.LISTS}/")
                            .removeSuffix("/items")
                        val payload = Json.parseToJsonElement(request.body.orEmpty()).jsonObject
                        lists[listId]?.items?.add(
                            payload["animeId"]?.jsonPrimitive?.content.orEmpty() to
                                payload["name"]?.jsonPrimitive?.content.orEmpty(),
                        )
                        CaliumResponse(200, """{"success":true}""")
                    }
                }

                else -> error("unexpected Calium request ${request.method} ${request.path}")
            }
        }

        private fun wireList(source: Collection<FakeList>): String =
            source.joinToString(separator = ",") { list ->
                val items = list.items.joinToString(separator = ",") { (animeId, name) ->
                    """{"animeId":${quote(animeId)},"name":${quote(name)}}"""
                }
                buildString {
                    append("{")
                    append("\"id\":").append(quote(list.id)).append(",")
                    append("\"name\":").append(quote(list.name)).append(",")
                    append("\"description\":").append(list.description?.let(::quote) ?: "null")
                    append(",")
                    append("\"isPublic\":").append(list.isPublic).append(",")
                    append("\"items\":[").append(items).append("]")
                    append("}")
                }
            }

        private fun quote(value: String): String =
            "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }
}
