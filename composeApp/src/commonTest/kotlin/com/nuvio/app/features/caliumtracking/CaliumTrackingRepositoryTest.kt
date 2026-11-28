package com.nuvio.app.features.caliumtracking

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CaliumTrackingRepositoryTest {
    @Test
    fun `link refreshes connections and requests a sync`() = runBlocking<Unit> {
        var exchanges = 0
        val transport = RecordingTransport { _, path, _ ->
            when (path) {
                "/api/auth/oauth/anilist/start" -> oauthStartResponse()
                "/api/auth/oauth/exchange" -> {
                    exchanges += 1
                    if (exchanges == 1) {
                        CaliumTrackingHttpResponse(200, """{"pending":true}""")
                    } else {
                        CaliumTrackingHttpResponse(200, """{"linked":true}""")
                    }
                }
                "/api/integrations" -> CaliumTrackingHttpResponse(200, snapshotJson(connected = true))
                "/api/integrations/sync" -> CaliumTrackingHttpResponse(202, """{"queued":true}""")
                else -> error("unexpected $path")
            }
        }
        val repository = testRepository(transport)
        val opened = mutableListOf<String>()

        val result = repository.link(CaliumTrackingProvider.ANILIST) { url ->
            opened += url
            true
        }

        assertIs<CaliumTrackingResult.Success<Unit>>(result)
        assertEquals(1, opened.size)
        assertTrue(repository.state.value.isConnected(CaliumTrackingProvider.ANILIST))
        assertTrue(repository.state.value.loaded)
        assertEquals(
            2,
            transport.requests.count { it.path == "/api/integrations" },
            "link refresh + sync refresh",
        )
        assertTrue(transport.requests.any { it.path == "/api/integrations/sync" })
        val start = transport.requests.first { it.path == "/api/auth/oauth/anilist/start" }
        assertFalse(deterministicPkce.verifier in (start.body ?: ""))
        assertTrue(deterministicPkce.verifier in (transport.requests.first { it.path == "/api/auth/oauth/exchange" }.body ?: ""))
    }

    @Test
    fun `stale local version maps a 409 and refreshes the entry`() = runBlocking<Unit> {
        var snapshots = 0
        val transport = RecordingTransport { _, path, _ ->
            when (path) {
                "/api/integrations" -> {
                    snapshots += 1
                    CaliumTrackingHttpResponse(
                        200,
                        if (snapshots == 1) snapshotJson(entryVersion = 3) else snapshotJson(entryVersion = 4),
                    )
                }
                "/api/tracking/progress" ->
                    CaliumTrackingHttpResponse(409, """{"error":"version_conflict"}""")
                else -> error("unexpected $path")
            }
        }
        val repository = testRepository(transport)
        repository.refresh()

        val result = repository.setProgress("e1", completedEpisodes = 13)

        val failure = assertIs<CaliumTrackingResult.Failure>(result)
        assertEquals(CaliumTrackingErrorCode.VERSION_CONFLICT, failure.error.code)
        assertEquals(4, repository.state.value.entryById("e1")?.version)
        assertEquals(2, snapshots)
        assertEquals(CaliumTrackingErrorCode.VERSION_CONFLICT, repository.state.value.lastFailure?.code)
    }

    @Test
    fun `reportProgress creates an entry through the versioned PATCH`() = runBlocking<Unit> {
        var snapshotCalls = 0
        val transport = RecordingTransport { _, path, _ ->
            when (path) {
                "/api/integrations" -> {
                    snapshotCalls += 1
                    CaliumTrackingHttpResponse(200, snapshotJson(empty = snapshotCalls == 1))
                }
                "/api/tracking/entries" -> CaliumTrackingHttpResponse(200, createdEntryResponse())
                else -> error("unexpected $path")
            }
        }
        val repository = testRepository(transport)
        repository.refresh()

        val result = repository.reportProgress(
            sourceId = "anime-2",
            title = "Frieren",
            completedEpisodes = 3,
            totalEpisodes = 28,
        )

        val entry = assertIs<CaliumTrackingResult.Success<CaliumTrackingEntry>>(result).value
        assertEquals("anime-2", entry.sourceId)
        assertEquals(CaliumTrackingStatus.WATCHING, entry.value.status)
        assertEquals(3, entry.value.progress)
        assertEquals("anime-2", repository.state.value.entryFor("anime-2", "Frieren")?.sourceId)

        val patch = transport.requests.single { it.path == "/api/tracking/entries" }
        assertEquals(CaliumTrackingHttpMethod.Patch, patch.method)
        assertEquals("anime-2", patch.json["sourceId"]?.jsonPrimitive?.content)
        assertEquals("Frieren", patch.json["title"]?.jsonPrimitive?.content)
        assertEquals(28, patch.json["totalEpisodes"]?.jsonPrimitive?.int)
        val value = patch.json["value"]?.jsonObject
        assertEquals(3, value?.get("progress")?.jsonPrimitive?.int)
        assertEquals("watching", value?.get("status")?.jsonPrimitive?.content)
        assertFalse("confirmMapping" in patch.json)
    }


    @Test
    fun `reportProgress loads the mirror before deciding to create`() = runBlocking<Unit> {
        val calls = mutableListOf<String>()
        val transport = RecordingTransport { method, path, _ ->
            calls += "${method.name} $path"
            when (path) {
                "/api/integrations" -> CaliumTrackingHttpResponse(200, snapshotJson(empty = true))
                "/api/tracking/entries" -> CaliumTrackingHttpResponse(200, createdEntryResponse())
                else -> error("unexpected $path")
            }
        }
        val repository = testRepository(transport)

        val result = repository.reportProgress("anime-2", "Frieren", 3, 28)

        assertIs<CaliumTrackingResult.Success<CaliumTrackingEntry>>(result)
        assertEquals(
            listOf("Get /api/integrations", "Patch /api/tracking/entries"),
            calls,
        )
    }

    @Test
    fun `reportProgress completes an entry at the total episode count`() = runBlocking<Unit> {
        val transport = RecordingTransport { _, path, _ ->
            when (path) {
                "/api/integrations" -> CaliumTrackingHttpResponse(200, snapshotJson(empty = true))
                "/api/tracking/entries" -> CaliumTrackingHttpResponse(200, createdCompletedResponse())
                else -> error("unexpected $path")
            }
        }
        val repository = testRepository(transport)
        repository.refresh()

        val result = repository.reportProgress("anime-2", "Frieren", 28, 28)

        assertIs<CaliumTrackingResult.Success<CaliumTrackingEntry>>(result)
        val patch = transport.requests.single { it.path == "/api/tracking/entries" }
        assertEquals("completed", patch.json["value"]?.jsonObject?.get("status")?.jsonPrimitive?.content)
    }

    @Test
    fun `mapping confirmation is enforced by the repository`() = runBlocking<Unit> {
        val transport = RecordingTransport { _, _, _ -> error("no request expected") }
        val repository = testRepository(transport)

        val result = repository.addEntry(
            CaliumTrackingEntryCreate(
                title = "One Piece",
                sourceId = "anime-1",
                malId = 21,
            ),
        )

        val failure = assertIs<CaliumTrackingResult.Failure>(result)
        assertEquals(CaliumTrackingErrorCode.MAPPING_CONFIRMATION_REQUIRED, failure.error.code)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `remote deletion requires confirmation before resolve`() = runBlocking<Unit> {
        val transport = RecordingTransport { _, path, _ ->
            when (path) {
                "/api/integrations" -> CaliumTrackingHttpResponse(200, snapshotJson(withDeletionConflict = true))
                "/api/tracking/conflicts/resolve" -> CaliumTrackingHttpResponse(200, """{"resolved":true}""")
                else -> error("unexpected $path")
            }
        }
        val repository = testRepository(transport)
        repository.refresh()

        val rejected = repository.resolveConflict(
            entryId = "e1",
            provider = CaliumTrackingProvider.ANILIST,
            choice = CaliumTrackingChoice.REMOTE,
        )

        assertEquals(
            CaliumTrackingErrorCode.DELETION_CONFIRMATION_REQUIRED,
            assertIs<CaliumTrackingResult.Failure>(rejected).error.code,
        )
        assertTrue(transport.requests.none { it.path == "/api/tracking/conflicts/resolve" })

        val resolved = repository.resolveConflict(
            entryId = "e1",
            provider = CaliumTrackingProvider.ANILIST,
            choice = CaliumTrackingChoice.REMOTE,
            confirmDeletion = true,
        )

        assertIs<CaliumTrackingResult.Success<Unit>>(resolved)
        val resolve = transport.requests.single { it.path == "/api/tracking/conflicts/resolve" }
        assertEquals("e1", resolve.json["entryId"]?.jsonPrimitive?.content)
        assertEquals("anilist", resolve.json["provider"]?.jsonPrimitive?.content)
        assertEquals(2, resolve.json["version"]?.jsonPrimitive?.int)
        assertEquals(5, resolve.json["entryVersion"]?.jsonPrimitive?.int)
        assertEquals("remote", resolve.json["choice"]?.jsonPrimitive?.content)
        assertEquals(true, resolve.json["confirmDeletion"]?.jsonPrimitive?.boolean)
    }

    @Test
    fun `reauth proof is used for disconnect and never enters state`() = runBlocking<Unit> {
        var deletes = 0
        val transport = RecordingTransport { method, path, _ ->
            when {
                method == CaliumTrackingHttpMethod.Get && path == "/api/integrations" ->
                    CaliumTrackingHttpResponse(200, snapshotJson(connected = true))
                method == CaliumTrackingHttpMethod.Delete && path == "/api/integrations/anilist" -> {
                    deletes += 1
                    if (deletes == 1) {
                        CaliumTrackingHttpResponse(409, """{"error":"reauth_required"}""")
                    } else {
                        CaliumTrackingHttpResponse(200, """{"disconnected":true}""")
                    }
                }
                path == "/api/auth/oauth/anilist/start" -> oauthStartResponse()
                path == "/api/auth/oauth/exchange" ->
                    CaliumTrackingHttpResponse(200, """{"reauthenticated":true,"reauthToken":"proof-token"}""")
                else -> error("unexpected $method $path")
            }
        }
        val repository = testRepository(transport)
        repository.refresh()

        val first = repository.disconnect(CaliumTrackingProvider.ANILIST)
        assertEquals(CaliumTrackingErrorCode.REAUTH_REQUIRED, assertIs<CaliumTrackingResult.Failure>(first).error.code)

        val reauthenticated = repository.reauthenticateAndDisconnect(CaliumTrackingProvider.ANILIST) { true }

        assertIs<CaliumTrackingResult.Success<Unit>>(reauthenticated)
        val deleteBodies = transport.requests
            .filter { it.method == CaliumTrackingHttpMethod.Delete }
            .mapNotNull { it.body }
        assertEquals(2, deleteBodies.size)
        assertTrue(deleteBodies[0].contains("{}"))
        assertTrue(deleteBodies[1].contains("proof-token"))
        assertFalse("proof-token" in repository.state.toString())
    }

    @Test
    fun `session change drops an in-flight snapshot`() = runBlocking<Unit> {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val transport = RecordingTransport { _, _, _ ->
            calls += 1
            if (calls == 1) {
                started.complete(Unit)
                release.await()
            }
            CaliumTrackingHttpResponse(200, snapshotJson(connected = true))
        }
        val repository = testRepository(transport)

        val job = launch { repository.refresh() }
        started.await()
        repository.sessionChanged()
        release.complete(Unit)
        job.join()

        assertTrue(repository.state.value.entries.isEmpty())
        assertTrue(repository.state.value.connections.isEmpty())
        assertFalse(repository.state.value.loaded)
        assertTrue(repository.state.value.loading.not())
    }

    @Test
    fun `unknown entry ids fail locally without a write`() = runBlocking<Unit> {
        val transport = RecordingTransport { _, path, _ ->
            if (path == "/api/integrations") {
                CaliumTrackingHttpResponse(200, snapshotJson(empty = true))
            } else {
                error("no write expected")
            }
        }
        val repository = testRepository(transport)
        repository.refresh()

        val result = repository.setStatus("missing", CaliumTrackingStatus.COMPLETED)

        assertEquals(CaliumTrackingErrorCode.NOT_FOUND, assertIs<CaliumTrackingResult.Failure>(result).error.code)
        assertTrue(transport.requests.none { it.path == "/api/tracking/entries" })
        assertNotNull(repository.state.value.lastFailure)
    }

    private fun oauthStartResponse(): CaliumTrackingHttpResponse = CaliumTrackingHttpResponse(
        200,
        """{"authorizationUrl":"https://anilist.co/api/v2/oauth/authorize?state=abc","transactionId":"t1","expiresAt":"2026-11-27T12:00:00.000Z"}""",
    )

    private fun snapshotJson(
        connected: Boolean = false,
        empty: Boolean = false,
        entryVersion: Int = 5,
        withDeletionConflict: Boolean = false,
    ): String {
        val connection = """
            {"provider":"anilist","connected":$connected,"username":"kirito","status":"${if (connected) "connected" else "disconnected"}","lastSyncedAt":null,"error":null,"configured":true,"capabilities":{"datesWrite":true,"scoreStep":1}}
        """.trimIndent()
        if (empty) {
            return """{"connections":[$connection],"entries":[],"conflicts":[]}"""
        }
        val entry = """
            {"id":"e1","sourceId":"anime-1","malId":21,"anilistId":null,"title":"One Piece","totalEpisodes":1000,"mapping":"confirmed","value":{"status":"watching","progress":12,"score":85,"repeat":0,"rewatching":false,"startedAt":null,"completedAt":null,"poster":null},"version":$entryVersion,"updatedAt":"2026-11-27T09:59:00.000Z"}
        """.trimIndent()
        val conflict = if (withDeletionConflict) {
            """{"entryId":"e1","provider":"anilist","version":2,"fields":["deletion"],"base":{"status":"watching","progress":12},"remote":null}"""
        } else {
            ""
        }
        val conflicts = if (withDeletionConflict) "[$conflict]" else "[]"
        return """{"connections":[$connection],"entries":[$entry],"conflicts":$conflicts}"""
    }

    private fun createdEntryResponse(): String =
        """{"entry":{"id":"e2","sourceId":"anime-2","malId":null,"anilistId":null,"title":"Frieren","totalEpisodes":28,"mapping":"unmapped","value":{"status":"watching","progress":3,"score":0,"repeat":0,"rewatching":false,"startedAt":null,"completedAt":null,"poster":null},"version":1,"updatedAt":"2026-11-27T10:00:00.000Z"}}"""

    private fun createdCompletedResponse(): String =
        """{"entry":{"id":"e2","sourceId":"anime-2","malId":null,"anilistId":null,"title":"Frieren","totalEpisodes":28,"mapping":"unmapped","value":{"status":"completed","progress":28,"score":0,"repeat":0,"rewatching":false,"startedAt":null,"completedAt":null,"poster":null},"version":1,"updatedAt":"2026-11-27T10:00:00.000Z"}}"""
}
