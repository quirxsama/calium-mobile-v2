package com.nuvio.app.features.caliumaccount

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

/**
 * Regression for checkpoint-12 B1: `PATCH /api/lists/{id}` runs `description.trim()` whenever
 * the key exists, so a JSON `null` is a server 500. The client must send `""` to clear and a
 * string to set, never `null`.
 */
class CaliumListPatchDescriptionTest {

    private class Recorder {
        val paths = mutableListOf<String>()
        val bodies = mutableListOf<String>()
        val tokens = mutableListOf<String>()
    }

    private val listResponse =
        """{"success":true,"list":{"id":"list-1","name":"QA 12 renamed","description":null,"isPublic":true}}"""

    private fun api(recorder: Recorder): CaliumListsApi = CaliumListsApi(
        executor = CaliumRequestExecutor { throw AssertionError("unexpected request: ${it.path}") },
        patchExecutor = CaliumPatchExecutor { path, body, token ->
            recorder.paths += path
            recorder.bodies += body
            recorder.tokens += token
            CaliumResponse(200, listResponse)
        },
    )

    private fun bodyField(body: String, key: String): JsonElement? =
        kotlinx.serialization.json.Json.parseToJsonElement(body).jsonObject[key]

    @Test
    fun `rename on a list without description sends an empty string instead of null`() = runBlocking {
        val recorder = Recorder()

        api(recorder).updateList(
            token = "token",
            listId = "list-1",
            name = "  QA 12 renamed  ",
            description = null,
            isPublic = true,
        )

        val body = recorder.bodies.single()
        assertEquals("/api/lists/list-1", recorder.paths.single())
        assertEquals("token", recorder.tokens.single())
        assertFalse(bodyField(body, "description") is JsonNull)
        assertEquals("", assertIs<JsonPrimitive>(bodyField(body, "description")).content)
        assertEquals("QA 12 renamed", assertIs<JsonPrimitive>(bodyField(body, "name")).content)
        assertEquals("true", assertIs<JsonPrimitive>(bodyField(body, "isPublic")).content)
        assertFalse(body.contains("\"description\":null"))
    }

    @Test
    fun `whitespace-only description sends an empty string to clear`() = runBlocking {
        val recorder = Recorder()

        api(recorder).updateList("token", "list-1", "Renamed", "   ", false)

        val body = recorder.bodies.single()
        assertFalse(bodyField(body, "description") is JsonNull)
        assertEquals("", assertIs<JsonPrimitive>(bodyField(body, "description")).content)
        assertEquals("false", assertIs<JsonPrimitive>(bodyField(body, "isPublic")).content)
    }

    @Test
    fun `explicit description is sent unchanged`() = runBlocking {
        val recorder = Recorder()

        api(recorder).updateList("token", "list-1", "Renamed", "About the list", true)

        val body = recorder.bodies.single()
        assertEquals(
            "About the list",
            assertIs<JsonPrimitive>(bodyField(body, "description")).content,
        )
    }
}
