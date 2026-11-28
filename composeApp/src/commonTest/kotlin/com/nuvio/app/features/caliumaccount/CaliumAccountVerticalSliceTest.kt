package com.nuvio.app.features.caliumaccount

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.sync.LibrarySyncKey
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Runnable vertical slice: login → durable session → push → pull → remote deletion → sign-out,
 * executed against a fake Calium server and storage. No Gradle target or device is required to
 * follow the flow; the same entry points are used by [CaliumAccountScreen].
 */
class CaliumAccountVerticalSliceTest {

    private class FakeStorage : CaliumAccountStorage {
        var secureToken: String? = null
        val values = mutableMapOf<String, String>()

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

    private class FakeServer : CaliumRequestExecutor {
        var offline = false
        private var tokenCounter = 0
        private val passwords = mutableMapOf<String, String>()
        private val usersByEmail = mutableMapOf<String, CaliumAccountUser>()
        private val usersById = mutableMapOf<String, CaliumAccountUser>()
        private val tokens = mutableMapOf<String, String>()
        private val history = mutableMapOf<String, MutableMap<String, CaliumHistoryWire>>()
        private val favorites = mutableMapOf<String, MutableMap<String, CaliumFavoriteWire>>()
        private val lists = mutableMapOf<String, FakeList>()
        private var listCounter = 0
        val requests = mutableListOf<CaliumRequest>()

        private data class FakeList(
            val id: String,
            val userId: String,
            val name: String,
            val description: String?,
            val isPublic: Boolean,
            val items: MutableList<CaliumListItemWire> = mutableListOf(),
        )

        fun listNames(userId: String): List<String> =
            lists.values.filter { it.userId == userId }.map { it.name }
        var historyGetGate: CompletableDeferred<Unit>? = null
        val historyGetStarted = CompletableDeferred<Unit>()

        fun registerUser(email: String, username: String, password: String) {
            val user = CaliumAccountUser(id = "user-$username", username = username, email = email)
            usersByEmail[email] = user
            usersById[user.id] = user
            passwords[email] = password
            history.getOrPut(user.id) { mutableMapOf() }
            favorites.getOrPut(user.id) { mutableMapOf() }
        }

        fun invalidateAllTokens() {
            tokens.clear()
        }

        fun historyRows(userId: String): Map<String, CaliumHistoryWire> = history[userId].orEmpty()

        fun favoriteRows(userId: String): Map<String, CaliumFavoriteWire> = favorites[userId].orEmpty()

        fun removeFavorite(userId: String, animeId: String) {
            favorites[userId]?.remove(animeId)
        }

        fun removeHistory(userId: String, animeId: String) {
            history[userId]?.remove(animeId)
        }

        override suspend fun execute(request: CaliumRequest): CaliumResponse {
            if (offline) throw IllegalStateException("offline")
            requests += request
            return when {
                request.path == CaliumPaths.LOGIN -> login(request)
                request.path == CaliumPaths.REGISTER -> register(request)
                request.path == CaliumPaths.ME -> me(request)
                request.path == CaliumPaths.LOGOUT -> logout(request)
                request.path == CaliumPaths.ACCOUNT_DELETE -> deleteAccount(request)
                request.path == CaliumPaths.LISTS -> listsRoot(request)
                request.path.startsWith("${CaliumPaths.LISTS}/") -> listsSub(request)
                request.path == CaliumPaths.HISTORY -> history(request)
                request.path == CaliumPaths.FAVORITES -> favorites(request)
                else -> CaliumResponse(404, """{"success":false,"error":"not found"}""")
            }
        }

        private fun login(request: CaliumRequest): CaliumResponse {
            val body = caliumSyncJson.parseToJsonElement(request.body.orEmpty()).jsonObject
            val email = body.getValue("email").jsonPrimitive.content
            val password = body.getValue("password").jsonPrimitive.content
            val user = usersByEmail[email]
            if (user == null || passwords[email] != password) {
                return CaliumResponse(401, """{"success":false,"error":"Email veya şifre hatalı."}""")
            }
            return authSuccess(user)
        }

        private fun register(request: CaliumRequest): CaliumResponse {
            val body = caliumSyncJson.parseToJsonElement(request.body.orEmpty()).jsonObject
            val email = body.getValue("email").jsonPrimitive.content
            val username = body.getValue("username").jsonPrimitive.content
            val password = body.getValue("password").jsonPrimitive.content
            if (email in usersByEmail) {
                return CaliumResponse(409, """{"success":false,"error":"Bu e-posta kullanılıyor."}""")
            }
            registerUser(email, username, password)
            return authSuccess(usersByEmail.getValue(email))
        }

        private fun authSuccess(user: CaliumAccountUser): CaliumResponse {
            val token = "token-${++tokenCounter}"
            tokens[token] = user.id
            val wire = user.toWire()
            return CaliumResponse(
                200,
                caliumSyncJson.encodeToString(
                    CaliumAuthResponse.serializer(),
                    CaliumAuthResponse(success = true, token = token, user = wire),
                ),
            )
        }

        private fun me(request: CaliumRequest): CaliumResponse {
            val userId = userIdFor(request.bearerToken)
                ?: return CaliumResponse(200, """{"success":false,"user":null}""")
            val user = usersById.getValue(userId)
            return CaliumResponse(
                200,
                caliumSyncJson.encodeToString(
                    CaliumAuthEnvelope.serializer(),
                    CaliumAuthEnvelope(success = true, user = user.toWire()),
                ),
            )
        }

        private fun logout(request: CaliumRequest): CaliumResponse {
            request.bearerToken?.let(tokens::remove)
            return CaliumResponse(200, """{"success":true}""")
        }

        private fun deleteAccount(request: CaliumRequest): CaliumResponse {
            val userId = userIdFor(request.bearerToken)
                ?: return CaliumResponse(401, """{"success":false,"error":"Oturum gerekli."}""")
            val body = caliumSyncJson.parseToJsonElement(request.body.orEmpty()).jsonObject
            val password = body.getValue("password").jsonPrimitive.content
            val email = usersById[userId]?.email
            if (email == null || passwords[email] != password) {
                return CaliumResponse(403, """{"success":false,"error":"Şifre hatalı."}""")
            }
            usersById.remove(userId)
            usersByEmail.remove(email)
            passwords.remove(email)
            tokens.entries.filter { it.value == userId }.map { it.key }.forEach(tokens::remove)
            history.remove(userId)
            favorites.remove(userId)
            return CaliumResponse(200, """{"success":true}""")
        }

        fun executePatch(path: String, body: String?, token: String?): CaliumResponse {
            if (offline) throw IllegalStateException("offline")
            val request = CaliumRequest(
                method = CaliumHttpMethod.Post,
                path = path,
                body = body,
                bearerToken = token,
            )
            requests += request
            return when {
                path == CaliumPaths.ACCOUNT -> updateProfile(request)
                path == CaliumPaths.ACCOUNT_PASSWORD -> changePassword(request)
                path.startsWith("${CaliumPaths.LISTS}/") -> updateList(request)
                else -> CaliumResponse(404, """{"success":false,"error":"not found"}""")
            }
        }

        private fun updateProfile(request: CaliumRequest): CaliumResponse {
            val userId = userIdFor(request.bearerToken)
                ?: return CaliumResponse(401, """{"success":false,"error":"Oturum gerekli."}""")
            val body = caliumSyncJson.parseToJsonElement(request.body.orEmpty()).jsonObject
            fun nullableText(key: String): String? =
                if (body[key] == null || body[key] is JsonNull) null
                else body[key]?.jsonPrimitive?.contentOrNull
            val current = usersById.getValue(userId)
            val avatarUrl = when {
                !body.containsKey("avatarUrl") -> current.avatarUrl
                body["avatarUrl"] is JsonNull -> null
                else -> body["avatarUrl"]?.jsonPrimitive?.contentOrNull
            }
            val user = current.copy(
                displayName = nullableText("displayName"),
                bio = nullableText("bio"),
                avatarUrl = avatarUrl,
                profilePublic = body.getValue("profilePublic").jsonPrimitive.boolean,
                listsPublic = body.getValue("listsPublic").jsonPrimitive.boolean,
                historyPublic = body.getValue("historyPublic").jsonPrimitive.boolean,
                commentsPublic = body.getValue("commentsPublic").jsonPrimitive.boolean,
                isPrivate = body.getValue("isPrivate").jsonPrimitive.boolean,
            )
            usersById[userId] = user
            user.email?.let { usersByEmail[it] = user }
            return CaliumResponse(
                200,
                caliumSyncJson.encodeToString(
                    CaliumAuthEnvelope.serializer(),
                    CaliumAuthEnvelope(success = true, user = user.toWire()),
                ),
            )
        }

        private fun changePassword(request: CaliumRequest): CaliumResponse {
            val userId = userIdFor(request.bearerToken)
                ?: return CaliumResponse(401, """{"success":false,"error":"Oturum gerekli."}""")
            val body = caliumSyncJson.parseToJsonElement(request.body.orEmpty()).jsonObject
            val current = body.getValue("currentPassword").jsonPrimitive.content
            val next = body.getValue("newPassword").jsonPrimitive.content
            val email = usersById.getValue(userId).email
                ?: return CaliumResponse(400, """{"success":false,"error":"E-posta yok."}""")
            if (passwords[email] != current) {
                return CaliumResponse(403, """{"success":false,"error":"Mevcut şifre hatalı."}""")
            }
            if (next.length < 6) {
                return CaliumResponse(400, """{"success":false,"error":"Yeni şifre en az 6 karakter olmalı."}""")
            }
            passwords[email] = next
            return CaliumResponse(200, """{"success":true}""")
        }

        private fun listsRoot(request: CaliumRequest): CaliumResponse {
            val userId = userIdFor(request.bearerToken)
                ?: return CaliumResponse(401, """{"success":false,"error":"Oturum gerekli."}""")
            return when (request.method) {
                CaliumHttpMethod.Get -> listsEnvelope(
                    CaliumListsEnvelope(
                        success = true,
                        lists = lists.values.filter { it.userId == userId }.map { it.toWire() },
                    ),
                )
                CaliumHttpMethod.Post -> {
                    val body = caliumSyncJson.parseToJsonElement(request.body.orEmpty()).jsonObject
                    val name = body["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (name.isEmpty()) {
                        return CaliumResponse(400, """{"success":false,"error":"Liste adı boş olamaz."}""")
                    }
                    if (name.length > 100) {
                        return CaliumResponse(400, """{"success":false,"error":"Liste adı çok uzun."}""")
                    }
                    val description = body["description"]?.let { element ->
                        if (element is JsonNull) null else element.jsonPrimitive.contentOrNull
                    }
                    val isPublic = body["isPublic"]?.jsonPrimitive?.boolean ?: true
                    val list = FakeList(
                        id = "list-${++listCounter}",
                        userId = userId,
                        name = name,
                        description = description?.takeIf { it.isNotBlank() },
                        isPublic = isPublic,
                    )
                    lists[list.id] = list
                    listsEnvelope(
                        CaliumListsEnvelope(success = true, list = list.toWire()),
                        status = 201,
                    )
                }
                CaliumHttpMethod.Delete -> CaliumResponse(405, """{"success":false,"error":"method not allowed"}""")
            }
        }

        private fun listsSub(request: CaliumRequest): CaliumResponse {
            val userId = userIdFor(request.bearerToken)
                ?: return CaliumResponse(401, """{"success":false,"error":"Oturum gerekli."}""")
            val rest = request.path.removePrefix("${CaliumPaths.LISTS}/")
            val parts = rest.split('/')
            val list = lists[parts.first()]
                ?: return CaliumResponse(404, """{"success":false,"error":"Liste bulunamadı."}""")
            if (list.userId != userId) {
                return CaliumResponse(403, """{"success":false,"error":"Bu liste gizli."}""")
            }
            return when (parts.getOrNull(1)) {
                null -> when (request.method) {
                    CaliumHttpMethod.Get -> listsEnvelope(
                        CaliumListsEnvelope(
                            success = true,
                            list = list.toWire(includeItems = true),
                            isOwner = true,
                            liked = false,
                        ),
                    )
                    CaliumHttpMethod.Delete -> {
                        lists.remove(list.id)
                        CaliumResponse(200, """{"success":true}""")
                    }
                    else -> CaliumResponse(405, """{"success":false,"error":"method not allowed"}""")
                }
                "items" -> when (request.method) {
                    CaliumHttpMethod.Post -> {
                        val body = caliumSyncJson.parseToJsonElement(request.body.orEmpty()).jsonObject
                        val animeId = body.getValue("animeId").jsonPrimitive.content
                        val name = body.getValue("name").jsonPrimitive.content
                        val poster = body["poster"]?.let { element ->
                            if (element is JsonNull) null else element.jsonPrimitive.contentOrNull
                        }
                        val existing = list.items.indexOfFirst { it.animeId == animeId }
                        val item = CaliumListItemWire(
                            id = "item-${list.items.size + 1}",
                            listId = list.id,
                            animeId = animeId,
                            name = name,
                            poster = poster,
                        )
                        if (existing >= 0) list.items[existing] = item else list.items.add(item)
                        listsEnvelope(
                            CaliumListsEnvelope(success = true, item = item),
                            status = 201,
                        )
                    }
                    CaliumHttpMethod.Delete -> {
                        val body = caliumSyncJson.parseToJsonElement(request.body.orEmpty()).jsonObject
                        val animeId = body.getValue("animeId").jsonPrimitive.content
                        list.items.removeAll { it.animeId == animeId }
                        CaliumResponse(200, """{"success":true}""")
                    }
                    else -> CaliumResponse(405, """{"success":false,"error":"method not allowed"}""")
                }
                else -> CaliumResponse(404, """{"success":false,"error":"not found"}""")
            }
        }

        private fun FakeList.toWire(includeItems: Boolean = false): CaliumUserListWire =
            CaliumUserListWire(
                id = id,
                userId = userId,
                name = name,
                description = description,
                isPublic = isPublic,
                counts = CaliumListCounts(items = items.size, likes = 0),
                items = if (includeItems) items.toList() else emptyList(),
            )

        private fun listsEnvelope(
            envelope: CaliumListsEnvelope,
            status: Int = 200,
        ): CaliumResponse = CaliumResponse(
            status,
            caliumSyncJson.encodeToString(CaliumListsEnvelope.serializer(), envelope),
        )

        private fun updateList(request: CaliumRequest): CaliumResponse {
            val userId = userIdFor(request.bearerToken)
                ?: return CaliumResponse(401, """{"success":false,"error":"Oturum gerekli."}""")
            val rest = request.path.removePrefix("${CaliumPaths.LISTS}/")
            if (rest.contains('/')) {
                return CaliumResponse(404, """{"success":false,"error":"not found"}""")
            }
            val list = lists[rest]
                ?: return CaliumResponse(404, """{"success":false,"error":"Liste bulunamadı."}""")
            if (list.userId != userId) {
                return CaliumResponse(403, """{"success":false,"error":"Liste bulunamadı."}""")
            }
            val body = caliumSyncJson.parseToJsonElement(request.body.orEmpty()).jsonObject
            val name = body["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                ?: list.name
            val descriptionElement = body["description"]
            if (descriptionElement is JsonNull) {
                // Mirrors /api/lists/[id]: description.trim() on null throws and the route 500s.
                return CaliumResponse(500, """{"success":false,"error":"Internal Server Error"}""")
            }
            val description = when {
                descriptionElement == null -> list.description
                else -> descriptionElement.jsonPrimitive.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            }
            val isPublic = body["isPublic"]?.jsonPrimitive?.boolean ?: list.isPublic
            val updated = list.copy(name = name, description = description, isPublic = isPublic)
            lists[updated.id] = updated
            return listsEnvelope(
                CaliumListsEnvelope(success = true, list = updated.toWire(includeItems = true)),
            )
        }

        private suspend fun history(request: CaliumRequest): CaliumResponse {
            val userId = userIdFor(request.bearerToken)
                ?: return CaliumResponse(401, """{"success":false,"error":"Oturum gerekli."}""")
            val rows = history.getOrPut(userId) { mutableMapOf() }
            return when (request.method) {
                CaliumHttpMethod.Get -> {
                    historyGetGate?.let { gate ->
                        historyGetStarted.complete(Unit)
                        gate.await()
                    }
                    CaliumResponse(
                        200,
                        caliumSyncJson.encodeToString(
                            CaliumHistoryResponse.serializer(),
                            CaliumHistoryResponse(
                                success = true,
                                history = rows.values.sortedByDescending { it.updatedAt },
                            ),
                        ),
                    )
                }
                CaliumHttpMethod.Post -> {
                    val body = caliumSyncJson.decodeFromString<CaliumHistoryPushRequest>(request.body.orEmpty())
                    body.history.forEach { incoming ->
                        val existing = rows[incoming.animeId]
                        if (existing == null || existing.updatedAt < incoming.updatedAt) {
                            rows[incoming.animeId] = incoming
                        }
                    }
                    CaliumResponse(200, """{"success":true}""")
                }
                CaliumHttpMethod.Delete -> {
                    val body = caliumSyncJson.decodeFromString<CaliumSyncDeleteRequest>(request.body.orEmpty())
                    if (body.all) rows.clear() else body.animeIds.forEach(rows::remove)
                    CaliumResponse(200, """{"success":true}""")
                }
            }
        }

        private fun favorites(request: CaliumRequest): CaliumResponse {
            val userId = userIdFor(request.bearerToken)
                ?: return CaliumResponse(401, """{"success":false,"error":"Oturum gerekli."}""")
            val rows = favorites.getOrPut(userId) { mutableMapOf() }
            return when (request.method) {
                CaliumHttpMethod.Get -> CaliumResponse(
                    200,
                    caliumSyncJson.encodeToString(
                        CaliumFavoritesResponse.serializer(),
                        CaliumFavoritesResponse(success = true, favorites = rows.values.sortedByDescending { it.addedAt }),
                    ),
                )
                CaliumHttpMethod.Post -> {
                    val body = caliumSyncJson.decodeFromString<CaliumFavoritesPushRequest>(request.body.orEmpty())
                    body.favorites.forEach { incoming ->
                        val existing = rows[incoming.id]
                        rows[incoming.id] = incoming.copy(addedAt = existing?.addedAt ?: incoming.addedAt)
                    }
                    CaliumResponse(200, """{"success":true}""")
                }
                CaliumHttpMethod.Delete -> {
                    val body = caliumSyncJson.decodeFromString<CaliumSyncDeleteRequest>(request.body.orEmpty())
                    if (body.all) rows.clear() else body.animeIds.forEach(rows::remove)
                    CaliumResponse(200, """{"success":true}""")
                }
            }
        }

        private fun userIdFor(token: String?): String? = token?.let(tokens::get)
    }

    private fun history(id: String, updatedAt: Long) = CaliumHistoryWire(
        animeId = id,
        animeName = "Anime $id",
        poster = "https://example.invalid/$id.jpg",
        episodeId = "$id-ep1",
        episodeName = "Bölüm 1",
        episodeNumber = 1,
        seasonNumber = 1,
        progress = 0.25,
        duration = 1440.0,
        updatedAt = updatedAt,
    )

    private fun favorite(id: String, addedAt: Long) = CaliumFavoriteWire(
        id = id,
        name = "Favourite $id",
        poster = null,
        addedAt = addedAt,
    )

    private data class Slice(
        val storage: FakeStorage,
        val server: FakeServer,
        val auth: CaliumAuthRepository,
        val sync: CaliumAccountSyncCoordinator,
        val components: CaliumAccountComponents,
        val scope: CoroutineScope,
    )

    private fun slice(
        now: () -> Long = { 1_000_000L },
        patchGate: CompletableDeferred<Unit>? = null,
        patchStarted: CompletableDeferred<Unit>? = null,
    ): Slice {
        val storage = FakeStorage()
        val server = FakeServer()
        server.registerUser("alice@example.invalid", "alice", "secret123")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val components = createCaliumAccountComponents(
            executor = server,
            storage = storage,
            scope = scope,
            nowEpochMs = now,
            patchExecutor = CaliumPatchExecutor { path, body, token ->
                if (path == CaliumPaths.ACCOUNT && patchGate != null) {
                    patchStarted?.complete(Unit)
                    patchGate.await()
                }
                server.executePatch(path, body, token)
            },
        )
        return Slice(storage, server, components.auth, components.sync, components, scope)
    }

    @Test
    fun `login keeps the token out of plain storage and exposes the account`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            val result = slice.auth.signIn("alice@example.invalid", "secret123")

            assertTrue(result.isSuccess)
            val state = slice.auth.state.value
            assertEquals(CaliumSessionStatus.SignedIn, state.status)
            assertEquals("alice", state.user?.username)
            assertNotNull(slice.storage.secureToken)
            assertTrue(slice.storage.values.values.none { it.contains(slice.storage.secureToken!!) })
            assertEquals(
                slice.storage.secureToken,
                slice.auth.currentSession()?.token,
            )
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `register sends the username and opens a session`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            val result = slice.auth.register("bob@example.invalid", "bob", "secret123")

            assertTrue(result.isSuccess)
            assertEquals("bob", slice.auth.state.value.user?.username)
            val registerRequest = slice.server.requests.first { it.path == CaliumPaths.REGISTER }
            assertTrue(registerRequest.body.orEmpty().contains("\"username\":\"bob\""))
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `session restores from durable storage and validates with me`() = runBlocking {
        val first = slice()
        try {
            first.auth.initialize()
            first.auth.signIn("alice@example.invalid", "secret123")
        } finally {
            first.scope.cancel()
        }

        val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val components = createCaliumAccountComponents(
                executor = first.server,
                storage = first.storage,
                scope = secondScope,
                nowEpochMs = { 1_000_000L },
            )
            val state = components.auth.initialize()

            assertEquals(CaliumSessionStatus.SignedIn, state.status)
            assertEquals(false, state.offline)
            assertEquals("alice", state.user?.username)
            assertTrue(first.server.requests.any { it.path == CaliumPaths.ME })
        } finally {
            secondScope.cancel()
        }
    }

    @Test
    fun `offline restore keeps the cached account context`() = runBlocking {
        val first = slice()
        try {
            first.auth.initialize()
            first.auth.signIn("alice@example.invalid", "secret123")
        } finally {
            first.scope.cancel()
        }

        first.server.offline = true
        val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val components = createCaliumAccountComponents(
                executor = first.server,
                storage = first.storage,
                scope = secondScope,
                nowEpochMs = { 1_000_000L },
            )
            val state = components.auth.initialize()

            assertEquals(CaliumSessionStatus.SignedIn, state.status)
            assertTrue(state.offline)
            assertEquals("alice", state.user?.username)
            assertEquals(first.storage.secureToken, components.auth.currentSession()?.token)
        } finally {
            secondScope.cancel()
        }
    }

    @Test
    fun `rejected token expires the session but keeps the cached account`() = runBlocking {
        val first = slice()
        try {
            first.auth.initialize()
            first.auth.signIn("alice@example.invalid", "secret123")
        } finally {
            first.scope.cancel()
        }

        first.server.invalidateAllTokens()
        val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val components = createCaliumAccountComponents(
                executor = first.server,
                storage = first.storage,
                scope = secondScope,
                nowEpochMs = { 1_000_000L },
            )
            val state = components.auth.initialize()

            assertEquals(CaliumSessionStatus.Expired, state.status)
            assertEquals("alice", state.user?.username)
            assertNull(first.storage.secureToken)
        } finally {
            secondScope.cancel()
        }
    }

    @Test
    fun `sync pushes local rows, then applies a remote deletion`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            val userId = slice.auth.currentUser()!!.id

            slice.sync.upsertHistory(history("anime-1", 10L))
            slice.sync.upsertFavorite(favorite("fav-1", 20L))
            slice.sync.upsertFavorite(favorite("fav-2", 30L))
            assertTrue(slice.sync.syncNow().isSuccess)

            assertEquals(setOf("anime-1"), slice.server.historyRows(userId).keys)
            assertEquals(setOf("fav-1", "fav-2"), slice.server.favoriteRows(userId).keys)
            assertEquals(setOf("fav-1", "fav-2"), slice.sync.favoriteSnapshot().map { it.id }.toSet())

            // Device B deletes one favorite and the history row.
            slice.server.removeFavorite(userId, "fav-2")
            slice.server.removeHistory(userId, "anime-1")
            assertTrue(slice.sync.syncNow().isSuccess)

            assertEquals(setOf("fav-1"), slice.sync.favoriteSnapshot().map { it.id }.toSet())
            assertTrue(slice.sync.historySnapshot().isEmpty())
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `queued local delete reaches the server`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            val userId = slice.auth.currentUser()!!.id

            slice.sync.upsertFavorite(favorite("fav-1", 20L))
            assertTrue(slice.sync.syncNow().isSuccess)

            slice.sync.removeFavorite("fav-1", deletedAtEpochMs = 50L)
            assertTrue(slice.sync.syncNow().isSuccess)

            assertTrue(slice.server.favoriteRows(userId).isEmpty())
            assertTrue(slice.sync.favoriteSnapshot().isEmpty())
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `sync rejection expires the session and keeps local data`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            val userId = slice.auth.currentUser()!!.id

            slice.sync.upsertHistory(history("anime-1", 10L))
            slice.server.invalidateAllTokens()

            assertTrue(slice.sync.syncNow().isFailure)
            assertEquals(CaliumSessionStatus.Expired, slice.auth.state.value.status)
            assertNull(slice.storage.secureToken)

            val stored = CaliumAccountSyncPersistence.load(slice.storage, userId)
            assertEquals(setOf("anime-1"), stored?.history?.items?.map { it.animeId }?.toSet())
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `sign out clears the token, cached account and sync state`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            val userId = slice.auth.currentUser()!!.id
            slice.sync.upsertHistory(history("anime-1", 10L))

            assertTrue(slice.auth.signOut().isSuccess)

            assertEquals(CaliumSessionStatus.SignedOut, slice.auth.state.value.status)
            assertNull(slice.storage.secureToken)
            assertNull(slice.storage.values[CaliumAccountStorageKeys.user(userId)])
            assertNull(slice.storage.values[CaliumAccountStorageKeys.sync(userId)])
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `library adapter round-trips real library items through the mirror`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            val adapter = CaliumLibrarySyncAdapter(slice.sync)
            assertFalse(adapter.supportsDelta)

            adapter.pushItems(
                profileId = 1,
                items = listOf(
                    LibraryItem(
                        id = "calium:anime-9",
                        type = "series",
                        name = "Anime 9",
                        poster = null,
                        savedAtEpochMs = 30L,
                    ),
                ),
            )

            assertEquals(setOf("anime-9"), slice.sync.favoriteSnapshot().map { it.id }.toSet())
            val item = adapter.pullSnapshot(profileId = 1, pageSize = 100).single()
            assertEquals("calium:anime-9", item.id)
            assertEquals("Anime 9", item.name)
            assertEquals(30L, item.savedAtEpochMs)

            adapter.deleteItems(
                profileId = 1,
                keys = listOf(LibrarySyncKey(contentId = "calium:anime-9", contentType = "series")),
            )
            assertTrue(slice.sync.favoriteSnapshot().isEmpty())
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `progress adapter writes seconds with the raw episode id and returns milliseconds`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            val adapter = CaliumProgressSyncAdapter(
                sink = object : CaliumHistorySyncSink {
                    override suspend fun historySnapshot(): List<CaliumHistoryWire> =
                        slice.sync.historySnapshot()

                    override suspend fun upsertHistory(entry: CaliumHistoryWire) =
                        slice.sync.upsertHistory(entry)

                    override suspend fun deleteHistory(animeId: String) =
                        slice.sync.deleteHistory(animeId)

                    override fun activeAccountId(): String? = slice.auth.currentUser()?.id
                },
                episodeIds = CaliumHistoryEpisodeIds { _, _, _ -> "55929678139" },
            )

            adapter.push(
                profileId = 1,
                entries = listOf(
                    WatchProgressEntry(
                        contentType = "series",
                        parentMetaId = "calium:anime-1",
                        parentMetaType = "series",
                        videoId = "calium:anime-1:1:1",
                        title = "Anime 1",
                        seasonNumber = 1,
                        episodeNumber = 1,
                        lastPositionMs = 360_000L,
                        durationMs = 1_440_000L,
                        lastUpdatedEpochMs = 10L,
                    ),
                ),
            )

            val wire = slice.sync.historySnapshot().single()
            assertEquals("anime-1", wire.animeId)
            assertEquals("55929678139", wire.episodeId)
            assertEquals(360.0, wire.progress)
            assertEquals(1440.0, wire.duration)

            val record = adapter.pull(profileId = 1).single()
            assertEquals("calium:anime-1", record.contentId)
            assertEquals("calium:anime-1:1:1", record.videoId)
            assertEquals(360_000L, record.position)
            assertEquals(1_440_000L, record.duration)
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `account deletion removes the session, cached account and sync state`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            val userId = slice.auth.currentUser()!!.id
            slice.sync.upsertHistory(history("anime-1", 10L))
            assertTrue(slice.sync.syncNow().isSuccess)

            val result = slice.auth.deleteAccount("secret123")

            assertTrue(result.isSuccess)
            assertEquals(CaliumSessionStatus.SignedOut, slice.auth.state.value.status)
            assertNull(slice.storage.secureToken)
            assertNull(slice.storage.values[CaliumAccountStorageKeys.user(userId)])
            assertNull(CaliumAccountSyncPersistence.load(slice.storage, userId))
            assertTrue(slice.server.requests.any { it.path == CaliumPaths.ACCOUNT_DELETE })
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `wrong delete password keeps the session`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")

            val result = slice.auth.deleteAccount("wrong-password")

            assertTrue(result.isFailure)
            assertEquals(CaliumSessionStatus.SignedIn, slice.auth.state.value.status)
            assertNotNull(slice.storage.secureToken)
        } finally {
            slice.scope.cancel()
        }
        Unit
    }

    @Test
    fun `local write during a pull is not blocked and the pull retries`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            val gate = CompletableDeferred<Unit>()
            slice.server.historyGetGate = gate

            val job = launch(Dispatchers.Default) { slice.sync.syncNow() }
            slice.server.historyGetStarted.await()

            // A pause/resume write must complete while the network pull is still in flight.
            withTimeout(2_000) {
                slice.sync.upsertHistory(history("anime-1", 500L))
            }
            assertEquals(setOf("anime-1"), slice.sync.historySnapshot().map { it.animeId }.toSet())

            slice.server.historyGetGate = null
            gate.complete(Unit)
            job.join()

            val pulls = slice.server.requests.count {
                it.path == CaliumPaths.HISTORY && it.method == CaliumHttpMethod.Get
            }
            assertTrue(pulls >= 2)

            assertTrue(slice.sync.syncNow().isSuccess)
            assertEquals(
                setOf("anime-1"),
                slice.server.historyRows(slice.auth.currentUser()!!.id).keys,
            )
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `profile update patches the server and the cached account`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")

            val result = slice.auth.updateProfile(
                CaliumProfileUpdate(
                    displayName = "Alice A.",
                    bio = "Bio",
                    profilePublic = false,
                    listsPublic = false,
                    historyPublic = true,
                    commentsPublic = false,
                    isPrivate = true,
                ),
            )

            assertTrue(result.isSuccess)
            val user = slice.auth.state.value.user!!
            assertEquals("Alice A.", user.displayName)
            assertEquals("Bio", user.bio)
            assertFalse(user.profilePublic)
            assertFalse(user.listsPublic)
            assertTrue(user.historyPublic)
            assertFalse(user.commentsPublic)
            assertTrue(user.isPrivate)
            assertEquals("Alice A.", CaliumAccountCache.loadUser(slice.storage, user.id)?.displayName)
            assertTrue(slice.server.requests.any { it.path == CaliumPaths.ACCOUNT })
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `profile avatar update sends the data url and caches it`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            val png = byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D,
            )
            val dataUrl = assertNotNull(CaliumAvatarRules.dataUrl(png))

            val result = slice.auth.updateProfile(
                CaliumProfileUpdate(
                    displayName = null,
                    bio = null,
                    profilePublic = true,
                    listsPublic = true,
                    historyPublic = true,
                    commentsPublic = true,
                    isPrivate = false,
                    avatar = CaliumAvatarUpdate.Value(dataUrl),
                ),
            )

            assertTrue(result.isSuccess)
            assertEquals(dataUrl, slice.auth.state.value.user?.avatarUrl)
            assertEquals(
                dataUrl,
                CaliumAccountCache.loadUser(slice.storage, slice.auth.currentUser()!!.id)?.avatarUrl,
            )
            assertTrue(slice.server.requests.last { it.path == CaliumPaths.ACCOUNT }.body.orEmpty().contains("avatarUrl"))

            val omitted = slice.auth.updateProfile(
                CaliumProfileUpdate(
                    displayName = "Alice",
                    bio = null,
                    profilePublic = true,
                    listsPublic = true,
                    historyPublic = true,
                    commentsPublic = true,
                    isPrivate = false,
                ),
            )
            assertTrue(omitted.isSuccess)
            assertEquals(dataUrl, omitted.getOrThrow().avatarUrl)
            assertFalse(
                slice.server.requests.last { it.path == CaliumPaths.ACCOUNT }.body.orEmpty().contains("avatarUrl"),
            )

            val cleared = slice.auth.updateProfile(
                CaliumProfileUpdate(
                    displayName = null,
                    bio = null,
                    profilePublic = true,
                    listsPublic = true,
                    historyPublic = true,
                    commentsPublic = true,
                    isPrivate = false,
                    avatar = CaliumAvatarUpdate.Clear,
                ),
            )
            assertTrue(cleared.isSuccess)
            assertNull(cleared.getOrThrow().avatarUrl)
            assertTrue(
                slice.server.requests.last { it.path == CaliumPaths.ACCOUNT }.body.orEmpty()
                    .contains("\"avatarUrl\":null"),
            )
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `profile update is fenced when the account generation changes`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val slice = slice(patchGate = gate, patchStarted = started)
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            var result: Result<CaliumAccountUser>? = null
            val job = launch(Dispatchers.Default) {
                result = slice.auth.updateProfile(
                    CaliumProfileUpdate(
                        displayName = "Stale",
                        bio = null,
                        profilePublic = true,
                        listsPublic = true,
                        historyPublic = true,
                        commentsPublic = true,
                        isPrivate = false,
                        avatar = CaliumAvatarUpdate.Value("https://example.invalid/avatar.png"),
                    ),
                )
            }
            withTimeout(5_000) { started.await() }
            slice.auth.beginOAuthAttempt()
            gate.complete(Unit)
            job.join()

            val failure = assertNotNull(result).exceptionOrNull()
            assertTrue(failure is CaliumAccountException.StaleAuth)
            assertEquals("alice", slice.auth.state.value.user?.username)
            assertNull(slice.auth.state.value.user?.avatarUrl)
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `profile update with a rejected token expires the session`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            slice.server.invalidateAllTokens()

            val result = slice.auth.updateProfile(
                CaliumProfileUpdate(
                    displayName = "Nope",
                    bio = null,
                    profilePublic = true,
                    listsPublic = true,
                    historyPublic = true,
                    commentsPublic = true,
                    isPrivate = false,
                ),
            )

            assertTrue(result.isFailure)
            assertEquals(CaliumSessionStatus.Expired, slice.auth.state.value.status)
            assertNull(slice.storage.secureToken)
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `password change uses the current password and keeps the session`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")

            assertTrue(slice.auth.changePassword("secret123", "newsecret").isSuccess)
            assertEquals(CaliumSessionStatus.SignedIn, slice.auth.state.value.status)
            assertTrue(slice.server.requests.any { it.path == CaliumPaths.ACCOUNT_PASSWORD })

            assertTrue(slice.auth.signOut().isSuccess)
            assertTrue(slice.auth.signIn("alice@example.invalid", "newsecret").isSuccess)
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `wrong current password keeps the session and reports the server message`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")

            val result = slice.auth.changePassword("wrong-password", "newsecret")

            assertTrue(result.isFailure)
            assertEquals(CaliumSessionStatus.SignedIn, slice.auth.state.value.status)
            assertTrue(slice.auth.error.value?.contains("Mevcut şifre hatalı") == true)
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `expired session sign out clears the cached account context`() = runBlocking {
        val first = slice()
        try {
            first.auth.initialize()
            first.auth.signIn("alice@example.invalid", "secret123")
        } finally {
            first.scope.cancel()
        }
        val userId = "user-alice"
        first.server.invalidateAllTokens()
        val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val components = createCaliumAccountComponents(
                executor = first.server,
                storage = first.storage,
                scope = secondScope,
                nowEpochMs = { 1_000_000L },
                patchExecutor = CaliumPatchExecutor { path, body, token ->
                    first.server.executePatch(path, body, token)
                },
            )
            val state = components.auth.initialize()
            assertEquals(CaliumSessionStatus.Expired, state.status)

            assertTrue(components.auth.signOut().isSuccess)

            assertEquals(CaliumSessionStatus.SignedOut, components.auth.state.value.status)
            assertNull(first.storage.values[CaliumAccountStorageKeys.user(userId)])
            assertNull(first.storage.secureToken)
        } finally {
            secondScope.cancel()
        }
    }

    @Test
    fun `lists round trip create add remove delete`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            slice.components.lists.refresh()
            assertEquals(CaliumListsState.Loaded(emptyList()), slice.components.lists.state.value)

            val created = slice.components.lists.createList("Favourites", "desc", true).getOrThrow()
            assertEquals("Favourites", created.name)
            assertEquals(
                1,
                (slice.components.lists.state.value as CaliumListsState.Loaded).lists.size,
            )

            val updated = slice.components.lists.updateList(
                listId = created.id,
                name = "Favourites renamed",
                description = "new description",
                isPublic = false,
            ).getOrThrow()
            assertEquals("Favourites renamed", updated.name)
            assertFalse(updated.isPublic)
            val updatedDetail = slice.components.lists.detail(created.id).getOrThrow()
            assertEquals("new description", updatedDetail.summary.description)
            assertFalse(updatedDetail.summary.isPublic)

            slice.components.lists.addItem(created.id, "anime-1", "Anime 1", null).getOrThrow()
            val detail = slice.components.lists.detail(created.id).getOrThrow()
            assertEquals(listOf("anime-1"), detail.entries.map { it.animeId })
            assertEquals(1, detail.summary.itemCount)
            assertTrue(detail.isOwner)

            slice.components.lists.removeItem(created.id, "anime-1").getOrThrow()
            assertTrue(slice.components.lists.detail(created.id).getOrThrow().entries.isEmpty())

            slice.components.lists.deleteList(created.id).getOrThrow()
            assertTrue((slice.components.lists.state.value as CaliumListsState.Loaded).lists.isEmpty())
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `rename with a blank description keeps the name and clears the description`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")

            val created = slice.components.lists.createList("QA 12 scratch", null, true).getOrThrow()
            assertNull(created.description)

            val renamed = slice.components.lists.updateList(
                listId = created.id,
                name = "QA 12 renamed",
                description = null,
                isPublic = true,
            ).getOrThrow()

            assertEquals("QA 12 renamed", renamed.name)
            assertNull(renamed.description)
            assertEquals("QA 12 renamed", slice.components.lists.detail(created.id).getOrThrow().summary.name)
            val patch = slice.server.requests.last { it.path == "${CaliumPaths.LISTS}/${created.id}" }
            assertFalse(patch.body.orEmpty().contains("\"description\":null"))
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `blank description clears an existing description`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")

            val created = slice.components.lists.createList("QA 12 scratch", "old description", true)
                .getOrThrow()
            assertEquals("old description", created.description)

            val cleared = slice.components.lists.updateList(
                listId = created.id,
                name = "QA 12 scratch",
                description = null,
                isPublic = true,
            ).getOrThrow()

            assertEquals("QA 12 scratch", cleared.name)
            assertNull(cleared.description)
            assertNull(slice.components.lists.detail(created.id).getOrThrow().summary.description)
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `lists require a Calium session`() = runBlocking {
        val slice = slice()
        try {
            slice.components.lists.refresh(force = true)
            assertEquals(CaliumListsState.SignedOut, slice.components.lists.state.value)
            assertTrue(slice.components.lists.detail("list-1").isFailure)
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `lists expire with the Calium session`() = runBlocking {
        val slice = slice()
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            slice.components.lists.refresh(force = true)
            slice.server.invalidateAllTokens()

            slice.components.lists.refresh(force = true)

            assertEquals(CaliumSessionStatus.Expired, slice.auth.state.value.status)
            assertEquals(CaliumListsState.SignedOut, slice.components.lists.state.value)
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `lists stay bound to the active account`() = runBlocking {
        val slice = slice()
        slice.server.registerUser("bob@example.invalid", "bob", "secret123")
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            val aliceId = slice.auth.currentUser()!!.id
            slice.components.lists.createList("Alice list", null, false).getOrThrow()

            assertTrue(slice.auth.signIn("bob@example.invalid", "secret123").isSuccess)
            slice.components.lists.refresh(force = true)

            assertTrue((slice.components.lists.state.value as CaliumListsState.Loaded).lists.isEmpty())
            assertEquals(listOf("Alice list"), slice.server.listNames(aliceId))
        } finally {
            slice.scope.cancel()
        }
    }

    @Test
    fun `second account starts empty while the first account keeps its mirror`() = runBlocking {
        val slice = slice()
        slice.server.registerUser("bob@example.invalid", "bob", "secret123")
        try {
            slice.auth.initialize()
            slice.auth.signIn("alice@example.invalid", "secret123")
            val aliceId = slice.auth.currentUser()!!.id
            slice.sync.upsertHistory(history("anime-1", 10L))
            assertTrue(slice.sync.syncNow().isSuccess)
            assertEquals(setOf("anime-1"), slice.sync.historySnapshot().map { it.animeId }.toSet())

            assertTrue(slice.auth.signIn("bob@example.invalid", "secret123").isSuccess)

            assertTrue(slice.sync.historySnapshot().isEmpty())
            val aliceStored = CaliumAccountSyncPersistence.load(slice.storage, aliceId)
            assertEquals(
                setOf("anime-1"),
                aliceStored?.history?.items?.map { it.animeId }?.toSet(),
            )
        } finally {
            slice.scope.cancel()
        }
    }
}

private fun CaliumAccountUser.toWire(): CaliumUserWire = CaliumUserWire(
    id = id,
    email = email,
    username = username,
    displayName = displayName,
    avatarUrl = avatarUrl,
    role = role,
    bio = bio,
    profilePublic = profilePublic,
    listsPublic = listsPublic,
    historyPublic = historyPublic,
    commentsPublic = commentsPublic,
    isPrivate = isPrivate,
)
