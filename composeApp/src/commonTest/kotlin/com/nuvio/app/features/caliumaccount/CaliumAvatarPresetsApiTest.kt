package com.nuvio.app.features.caliumaccount

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CaliumAvatarPresetsApiTest {

    @Test
    fun `loads the original gallery and drops unusable entries`() = runBlocking {
        val executor = CaliumRequestExecutor { request ->
            assertEquals(CaliumPaths.AVATAR_PRESETS, request.path)
            assertEquals(CaliumHttpMethod.Get, request.method)
            CaliumResponse(
                200,
                """
                {"success":true,"avatars":[
                  {"ID":"1","name":"Eren","link":"/api/anizium/asset?url=x"},
                  {"ID":"2","name":"No link","link":null},
                  {"ID":"","name":"No id","link":"https://example.invalid/a.png"}
                ],"source":"Attack on Titan"}
                """.trimIndent(),
            )
        }

        val catalog = CaliumAvatarPresetsApi(executor).presets()

        assertEquals(listOf("1"), catalog.presets.map { it.id })
        assertEquals("Attack on Titan", catalog.source)
    }

    @Test
    fun `reports an unsuccessful gallery response`() = runBlocking {
        val executor = CaliumRequestExecutor {
            CaliumResponse(502, """{"success":false,"error":"upstream unavailable"}""")
        }

        val result = CaliumAvatarRepository(CaliumAvatarPresetsApi(executor)).presets()

        assertTrue(result.isFailure)
        assertEquals("upstream unavailable", result.exceptionOrNull()?.message)
    }
}
