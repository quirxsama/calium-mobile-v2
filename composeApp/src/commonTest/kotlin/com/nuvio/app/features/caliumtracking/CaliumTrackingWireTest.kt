package com.nuvio.app.features.caliumtracking

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaliumTrackingWireTest {
    @Test
    fun `integrations response maps connections entries and conflicts`() {
        val wire = caliumTrackingJson.decodeFromString<CaliumTrackingIntegrationsWire>(
            INTEGRATIONS_JSON,
        )
        val snapshot = wire.toDomain()

        assertEquals(2, snapshot.connections.size)
        val anilist = assertNotNull(snapshot.connection(CaliumTrackingProvider.ANILIST))
        assertTrue(anilist.connected)
        assertTrue(anilist.isUsable)
        assertEquals("kirito", anilist.username)
        assertEquals(CaliumTrackingConnectionStatus.CONNECTED, anilist.status)
        assertTrue(anilist.configured)
        assertEquals(1, anilist.capabilities.scoreStep)

        val mal = assertNotNull(snapshot.connection(CaliumTrackingProvider.MAL))
        assertFalse(mal.connected)
        assertEquals(10, mal.capabilities.scoreStep)
        assertFalse(mal.capabilities.datesWrite)

        val entry = snapshot.entries.single()
        assertEquals("e1", entry.id)
        assertEquals("anime-1", entry.sourceId)
        assertEquals(21, entry.malId)
        assertEquals("One Piece", entry.title)
        assertEquals(7, entry.version)
        assertEquals(1000, entry.totalEpisodes)
        assertTrue(entry.mappingConfirmed)
        assertEquals(CaliumTrackingStatus.WATCHING, entry.value.status)
        assertEquals(12, entry.value.progress)
        assertEquals(85, entry.value.score)
        assertEquals("2026-11-01", entry.value.startedAt)
        assertEquals("https://cdn.example/poster.jpg", entry.value.poster)

        val conflict = snapshot.conflicts.single()
        assertEquals("e1", conflict.entryId)
        assertEquals(CaliumTrackingProvider.ANILIST, conflict.provider)
        assertEquals(3, conflict.version)
        assertEquals(listOf("status", "progress"), conflict.fields)
        assertEquals(CaliumTrackingStatus.WATCHING, conflict.base?.status)
        assertEquals(CaliumTrackingStatus.COMPLETED, conflict.remote?.status)
    }

    @Test
    fun `unknown provider and status are preserved without crashing`() {
        val snapshot = caliumTrackingJson.decodeFromString<CaliumTrackingIntegrationsWire>(
            """
            {"connections":[{"provider":"kitsu","connected":true,"status":"connected"}],
             "entries":[{"id":"e2","title":"Unknown","value":{"status":"rewatching_forever"},"version":2}],
             "conflicts":[]}
            """.trimIndent(),
        ).toDomain()

        assertNull(snapshot.connections.single().provider)
        assertEquals("kitsu", snapshot.connections.single().providerWireValue)
        assertNull(snapshot.entries.single().value.status)
    }

    @Test
    fun `score capability rounds to the provider step`() {
        assertEquals(90, CaliumTrackingCapabilities(scoreStep = 10).normalizeScore(85))
        assertEquals(100, CaliumTrackingCapabilities(scoreStep = 10).normalizeScore(99))
        assertEquals(80, CaliumTrackingCapabilities(scoreStep = 10).normalizeScore(84))
        assertEquals(85, CaliumTrackingCapabilities(scoreStep = 1).normalizeScore(85))
    }

    @Test
    fun `tracking dates accept year month and day precision`() {
        assertTrue(isValidCaliumTrackingDate(null))
        assertTrue(isValidCaliumTrackingDate("2026"))
        assertTrue(isValidCaliumTrackingDate("2026-11"))
        assertTrue(isValidCaliumTrackingDate("2026-11-27"))
        assertFalse(isValidCaliumTrackingDate("2026-13"))
        assertFalse(isValidCaliumTrackingDate("2026-11-32"))
        assertFalse(isValidCaliumTrackingDate("27.11.2026"))
    }


    @Test
    fun `deleted rows stay in the mirror but are hidden from lookups`() {
        val entry = CaliumTrackingEntry(
            id = "gone",
            sourceId = "anime-gone",
            title = "Gone",
            deleted = true,
        )
        val state = CaliumTrackingState(entries = listOf(entry))

        assertNull(state.entryById("gone"))
        assertNull(state.entryFor("anime-gone", "Gone"))
        assertEquals(1, state.entries.size)
    }

    @Test
    fun `entry version is never decoded below one`() {
        val entry = caliumTrackingJson.decodeFromString<CaliumTrackingEntryWire>(
            """{"id":"e3","title":"Zero","version":0}""",
        ).toDomain()
        assertEquals(1, entry.version)
    }

    @Test
    fun `value patch omits absent fields and clears with explicit null`() {
        val patch = CaliumTrackingValuePatch(clearStartedAt = true, progress = 4)
        val json = patch.toJson()

        assertEquals(2, json.size)
        assertEquals("4", json["progress"].toString())
        assertEquals("null", json["startedAt"].toString())
        assertNull(json["score"])
    }

    @Test
    fun `value patch rejects out of range values before a request`() {
        val progress = try {
            CaliumTrackingValuePatch(progress = 100_001).validate()
            false
        } catch (_: CaliumTrackingException) {
            true
        }
        val score = try {
            CaliumTrackingValuePatch(score = 101).validate()
            false
        } catch (_: CaliumTrackingException) {
            true
        }
        assertTrue(progress)
        assertTrue(score)
    }

    @Test
    fun `http error codes map to typed tracking codes`() {
        val transport = RecordingTransport { _, _, _ ->
            CaliumTrackingHttpResponse(409, """{"error":"version_conflict"}""")
        }
        val result = try {
            kotlinx.coroutines.runBlocking {
                CaliumTrackingApi(transport).updateProgress("e1", 2, 3)
            }
            null
        } catch (error: CaliumTrackingException) {
            error
        }
        assertEquals(CaliumTrackingErrorCode.VERSION_CONFLICT, result?.code)
        assertEquals(409, result?.status)
    }

    private companion object {
        val INTEGRATIONS_JSON = """
            {
              "connections": [
                {
                  "provider": "anilist",
                  "connected": true,
                  "username": "kirito",
                  "status": "connected",
                  "lastSyncedAt": "2026-11-27T10:00:00.000Z",
                  "error": null,
                  "configured": true,
                  "capabilities": {"datesWrite": true, "scoreStep": 1}
                },
                {
                  "provider": "mal",
                  "connected": false,
                  "username": null,
                  "status": "disconnected",
                  "lastSyncedAt": null,
                  "error": null,
                  "configured": true,
                  "capabilities": {"datesWrite": false, "scoreStep": 10}
                }
              ],
              "entries": [
                {
                  "id": "e1",
                  "userId": "u1",
                  "sourceId": "anime-1",
                  "malId": 21,
                  "anilistId": null,
                  "title": "One Piece",
                  "totalEpisodes": 1000,
                  "mapping": "confirmed",
                  "value": {
                    "status": "watching",
                    "progress": 12,
                    "score": 85,
                    "repeat": 0,
                    "rewatching": false,
                    "startedAt": "2026-11-01",
                    "completedAt": null,
                    "poster": "https://cdn.example/poster.jpg"
                  },
                  "version": 7,
                  "deleted": false,
                  "updatedAt": "2026-11-27T09:59:00.000Z"
                }
              ],
              "conflicts": [
                {
                  "entryId": "e1",
                  "provider": "anilist",
                  "version": 3,
                  "fields": ["status", "progress"],
                  "base": {"status": "watching", "progress": 12},
                  "remote": {"status": "completed", "progress": 1000}
                }
              ]
            }
        """.trimIndent()
    }
}
