package com.nuvio.app.features.caliumaccount

import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaliumAccountSyncContractTest {

    private fun history(
        id: String,
        updatedAt: Long,
        progress: Double = 0.25,
        name: String = "Anime $id",
    ) = CaliumHistoryWire(
        animeId = id,
        animeName = name,
        poster = "https://example.invalid/$id.jpg",
        episodeId = "$id-ep1",
        episodeName = "Bölüm 1",
        episodeNumber = 1,
        seasonNumber = 1,
        progress = progress,
        duration = 1440.0,
        updatedAt = updatedAt,
    )

    private fun favorite(id: String, addedAt: Long) = CaliumFavoriteWire(
        id = id,
        name = "Favourite $id",
        poster = null,
        addedAt = addedAt,
    )

    private fun ledger(
        vararg records: CaliumHistoryWire,
        accountId: String = "acct-a",
    ) = CaliumSyncLedger(
        accountId = accountId,
        entity = CaliumSyncEntity.History,
        items = records.associateBy(CaliumHistoryWire::animeId),
    )

    /** Issues a pull ticket now and applies the response with it, like a fresh request. */
    private fun <R : CaliumSyncRecord> CaliumSyncLedger<R>.pull(
        remote: List<R>,
        maxItems: Int? = null,
    ): CaliumSyncLedger<R> = applyRemoteSnapshot(remote, snapshotTicket(), maxItems)

    private fun historyResponse(vararg records: CaliumHistoryWire) =
        CaliumHistoryResponse(success = true, history = records.toList())

    private fun favoritesResponse(vararg favorites: CaliumFavoriteWire) =
        CaliumFavoritesResponse(success = true, favorites = favorites.toList())

    private fun storeWithFavorites(
        favorites: List<CaliumFavoriteWire>,
        accountId: String = "acct-a",
    ): CaliumAccountSyncStore {
        val store = CaliumAccountSyncStore(accountId)
        return store.withFavoritesResponse(
            CaliumFavoritesResponse(success = true, favorites = favorites),
            store.favoritesSnapshotTicket(),
        )
    }

    // ---- wire contract ----

    @Test
    fun `history snapshot decodes the exact server row`() {
        val json = """
            {"success":true,"history":[{"animeId":"qa-anime","animeName":"QA Anime",
            "poster":"https://example.invalid/poster.jpg","episodeId":"qa-ep",
            "episodeName":"Bölüm 1","episodeNumber":1,"seasonNumber":1,"progress":0.25,
            "duration":1440,"completedEpisodes":null,"totalEpisodes":null,
            "pendingNext":false,"updatedAt":1795794645527}]}
        """.trimIndent()

        val response = caliumSyncJson.decodeFromString<CaliumHistoryResponse>(json)

        assertTrue(response.success)
        val row = response.history.single()
        assertEquals("qa-anime", row.animeId)
        assertEquals("qa-ep", row.episodeId)
        assertEquals(0.25, row.progress)
        assertEquals(1440.0, row.duration)
        assertEquals(1795794645527L, row.updatedAt)
        assertEquals(1, row.episodeNumber)
        assertNull(row.completedEpisodes)
        assertFalse(row.pendingNext)
    }

    @Test
    fun `history push row encodes only the keys the server needs`() {
        val element = caliumSyncJson.encodeToJsonElement(
            CaliumHistoryPushRequest.serializer(),
            CaliumHistoryPushRequest(listOf(history("a1", 1000L, progress = 0.5).copy(pendingNext = true))),
        )

        val row = element.jsonObject.getValue("history").jsonArray.single().jsonObject
        assertTrue(
            row.keys.containsAll(
                setOf("animeId", "animeName", "episodeId", "episodeName", "progress", "duration", "updatedAt"),
            ),
        )
        assertEquals(0.5, row.getValue("progress").jsonPrimitive.double)
        assertEquals(1000L, row.getValue("updatedAt").jsonPrimitive.long)
        assertTrue(row.getValue("pendingNext").jsonPrimitive.boolean)
        // Explicitly supplied nullable fields travel as-is.
        assertEquals(
            "https://example.invalid/a1.jpg",
            row.getValue("poster").jsonPrimitive.content,
        )
    }

    @Test
    fun `history push row round trips unchanged`() {
        val request = CaliumHistoryPushRequest(listOf(history("a1", 1000L), history("a2", 2000L)))

        val decoded = caliumSyncJson.decodeFromString<CaliumHistoryPushRequest>(
            caliumSyncJson.encodeToString(CaliumHistoryPushRequest.serializer(), request),
        )

        assertEquals(request, decoded)
    }

    @Test
    fun `delete request carries all flag on its own`() {
        val all = caliumSyncJson.encodeToJsonElement(
            CaliumSyncDeleteRequest.serializer(),
            CaliumSyncDeleteRequest(animeIds = listOf("ignored"), all = true),
        ).jsonObject
        assertTrue(all.getValue("all").jsonPrimitive.boolean)

        val ids = caliumSyncJson.encodeToJsonElement(
            CaliumSyncDeleteRequest.serializer(),
            CaliumSyncDeleteRequest(animeIds = listOf("a1", "a2")),
        ).jsonObject
        assertEquals(listOf("a1", "a2"), ids.getValue("animeIds").jsonArray.map { it.jsonPrimitive.content })
        assertNull(ids["all"])
    }

    @Test
    fun `favorites snapshot decodes id key and null poster`() {
        val json = """
            {"success":true,"favorites":[{"id":"qa-fav","name":"QA Favourite","poster":null,
            "addedAt":1795794657193}]}
        """.trimIndent()

        val row = caliumSyncJson.decodeFromString<CaliumFavoritesResponse>(json).favorites.single()

        assertEquals("qa-fav", row.id)
        assertEquals("QA Favourite", row.name)
        assertNull(row.poster)
        assertEquals(1795794657193L, row.addedAt)
    }

    @Test
    fun `failure envelope decodes without a payload`() {
        val response = caliumSyncJson.decodeFromString<CaliumHistoryResponse>(
            """{"success":false,"error":"Email veya şifre hatalı."}""",
        )

        assertFalse(response.success)
        assertEquals("Email veya şifre hatalı.", response.error)
        assertTrue(response.history.isEmpty())
    }

    @Test
    fun `unknown server keys are ignored`() {
        val response = caliumSyncJson.decodeFromString<CaliumSyncAckResponse>(
            """{"success":true,"futureField":1}""",
        )

        assertTrue(response.success)
        assertNull(response.error)
    }

    // ---- progress units ----

    @Test
    fun `web seconds of 60 in a 180 second episode read back as 60 seconds`() {
        assertEquals(
            60_000L,
            caliumHistoryPositionMs(rawProgress = 60.0, durationSeconds = 180.0, episodeId = "raw-ep-1"),
        )
    }

    @Test
    fun `former Nuvio fraction is preserved for its composite episode id`() {
        assertEquals(
            72_000L,
            caliumHistoryPositionMs(
                rawProgress = 0.4,
                durationSeconds = 180.0,
                episodeId = "calium:anime-1:1:2",
            ),
        )
    }

    @Test
    fun `unmarked raw episode id below one is read as seconds, never as a fraction`() {
        // Ambiguous provenance: the old Flutter client wrote fractions here, the web player
        // writes sub-second seconds. Seconds can only under-seek, a fraction reading would
        // jump the user up to a whole episode forward.
        assertEquals(
            400L,
            caliumHistoryPositionMs(rawProgress = 0.4, durationSeconds = 180.0, episodeId = "raw-ep-1"),
        )
        assertEquals(
            1_000L,
            caliumHistoryPositionMs(rawProgress = 1.0, durationSeconds = 180.0, episodeId = "raw-ep-1"),
        )
    }

    @Test
    fun `seconds above one ignore the episode id`() {
        assertEquals(
            600_000L,
            caliumHistoryPositionMs(rawProgress = 600.0, durationSeconds = 1440.0, episodeId = "raw-ep-1"),
        )
        assertEquals(
            600_000L,
            caliumHistoryPositionMs(rawProgress = 600.0, durationSeconds = 1440.0, episodeId = "calium:a:1:1"),
        )
    }

    @Test
    fun `position beyond the duration is clamped and unusable values are rejected`() {
        assertEquals(
            1_440_000L,
            caliumHistoryPositionMs(rawProgress = 2000.0, durationSeconds = 1440.0, episodeId = "raw-ep-1"),
        )
        assertNull(caliumHistoryPositionMs(Double.NaN, 1440.0, "raw-ep-1"))
        assertNull(caliumHistoryPositionMs(Double.POSITIVE_INFINITY, 1440.0, "raw-ep-1"))
        assertEquals(0L, caliumHistoryPositionMs(-0.5, 1440.0, "raw-ep-1"))
        // A composite fraction without a duration cannot be converted; it does not invent one.
        assertEquals(0L, caliumHistoryPositionMs(0.4, 0.0, "calium:a:1:1"))
        // Seconds stay seconds when the duration is unknown.
        assertEquals(600_000L, caliumHistoryPositionMs(600.0, 0.0, "raw-ep-1"))
    }

    @Test
    fun `raw subsecond seconds survive an unknown duration`() {
        assertEquals(400L, caliumHistoryPositionMs(0.4, 0.0, "raw-ep-1"))
        assertEquals(1L, caliumHistoryPositionMs(0.001, 0.0, "raw-ep-1"))
    }

    @Test
    fun `composite id above one is still seconds with an unknown duration`() {
        assertEquals(600_000L, caliumHistoryPositionMs(600.0, 0.0, "calium:a:1:1"))
    }

    @Test
    fun `explicit position wins over every unit interpretation`() {
        assertEquals(
            1_234L,
            caliumHistoryPositionMs(0.4, 0.0, "calium:a:1:1", explicitPositionMs = 1_234L),
        )
        assertEquals(
            42L,
            caliumHistoryPositionMs(Double.NaN, 0.0, "raw-ep-1", explicitPositionMs = 42L),
        )
        // An explicit position still obeys the known duration bound.
        assertEquals(
            180_000L,
            caliumHistoryPositionMs(600.0, 180.0, "raw-ep-1", explicitPositionMs = 500_000L),
        )
        assertEquals(
            0L,
            caliumHistoryPositionMs(0.4, 0.0, "calium:a:1:1", explicitPositionMs = -5L),
        )
    }

    // ---- last-write-wins ----

    @Test
    fun `newer remote row replaces the local row`() {
        val merged = ledger(history("a1", 1000L)).pull(listOf(history("a1", 2000L, progress = 0.9)))

        assertEquals(0.9, merged.items.getValue("a1").progress)
        assertEquals(2000L, merged.items.getValue("a1").updatedAt)
    }

    @Test
    fun `older remote row never replaces the local row`() {
        val merged = ledger(history("a1", 2000L, progress = 0.7)).pull(
            listOf(history("a1", 1000L, progress = 0.1)),
        )

        assertEquals(0.7, merged.items.getValue("a1").progress)
    }

    @Test
    fun `equal timestamps keep the local row because the server skips equal writes`() {
        val merged = ledger(history("a1", 2000L, progress = 0.7, name = "local")).pull(
            listOf(history("a1", 2000L, progress = 0.1, name = "remote")),
        )

        assertEquals("local", merged.items.getValue("a1").animeName)
    }

    @Test
    fun `unacknowledged local write survives a newer snapshot and converges after its ack`() {
        val local = ledger().upsertLocal(history("a1", 1000L, progress = 0.4))
        val ticket = local.pushTicket()

        val pulled = local.pull(listOf(history("a1", 5000L, progress = 0.8)))
        assertEquals(0.4, pulled.items.getValue("a1").progress)

        val acked = pulled.acknowledge(ticket)
        assertTrue(acked.pendingUpsertIds.isEmpty())

        val converged = acked.pull(listOf(history("a1", 5000L, progress = 0.8)))
        assertEquals(0.8, converged.items.getValue("a1").progress)
    }

    @Test
    fun `stale ack does not clear a newer local edit`() {
        val v1 = ledger().upsertLocal(history("a1", 1000L))
        val ticket = v1.pushTicket()
        val v2 = v1.upsertLocal(history("a1", 2000L, progress = 0.9))

        val acked = v2.acknowledge(ticket)

        assertEquals(setOf("a1"), acked.pendingUpsertIds)
        assertEquals(2000L, acked.pushTicket().upserts.getValue("a1"))
    }

    @Test
    fun `ack from another account is ignored`() {
        val local = ledger(accountId = "acct-a").upsertLocal(history("a1", 1000L))
        val foreign = local.copy(accountId = "acct-b").pushTicket()

        assertEquals(local, local.acknowledge(foreign))
    }

    @Test
    fun `ack from another entity is ignored`() {
        val local = ledger().upsertLocal(history("a1", 1000L))
        val foreign = local.pushTicket().copy(entity = CaliumSyncEntity.Favorites)

        assertEquals(setOf("a1"), local.acknowledge(foreign).pendingUpsertIds)
    }

    // ---- delete intent ----

    @Test
    fun `delete queues the id and pushes nothing for it`() {
        val deleted = ledger().upsertLocal(history("a1", 1000L)).deleteLocal("a1", deletedAt = 1500L)

        assertTrue(deleted.items.isEmpty())
        assertTrue(deleted.pendingPushRecords().isEmpty())
        assertEquals(CaliumSyncDeleteIntent(animeIds = listOf("a1"), all = false), deleted.pendingDeleteIntent())
    }

    @Test
    fun `acknowledged delete still blocks a stale snapshot until the server confirms`() {
        val deleted = ledger()
            .upsertLocal(history("a1", 1000L))
            .deleteLocal("a1", deletedAt = 1500L)
        val acked = deleted.acknowledge(deleted.pushTicket())

        assertTrue(acked.pendingDeleteIntent().animeIds.isEmpty())
        assertEquals(setOf("a1"), acked.tombstones.keys)

        // A snapshot taken before the server applied the delete must not resurrect the row.
        val stale = acked.pull(listOf(history("a1", 1400L)))
        assertTrue(stale.items.isEmpty())
        assertEquals(setOf("a1"), stale.tombstones.keys)
        assertEquals(1500L, stale.tombstones.getValue("a1").deletedAt)

        // A snapshot without the row proves the delete and drops the guard.
        val confirmed = stale.pull(emptyList())
        assertTrue(confirmed.tombstones.isEmpty())

        // A later re-add is an ordinary row again.
        val readd = confirmed.pull(listOf(history("a1", 1600L)))
        assertEquals(1600L, readd.items.getValue("a1").updatedAt)
    }

    @Test
    fun `snapshot cannot resurrect a row deleted locally`() {
        val deleted = ledger(history("a1", 900L)).deleteLocal("a1", deletedAt = 1000L)

        val stale = deleted.pull(listOf(history("a1", 900L)))
        assertTrue(stale.items.isEmpty())
        assertEquals(setOf("a1"), stale.tombstones.keys)
        assertEquals(1000L, stale.tombstones.getValue("a1").deletedAt)

        val newer = deleted.pull(listOf(history("a1", 1001L)))
        assertEquals(1001L, newer.items.getValue("a1").updatedAt)
        assertTrue(newer.tombstones.isEmpty())
    }

    @Test
    fun `pending delete all ignores every snapshot`() {
        val cleared = ledger(history("a1", 900L)).clearLocal(clearedAt = 1200L)

        val stale = cleared.pull(listOf(history("a1", 900L), history("a2", 1100L)))

        assertTrue(stale.items.isEmpty())
        assertEquals(1200L, stale.pendingClearAt)
    }

    @Test
    fun `delete all is sent alone and acknowledged by version`() {
        val cleared = ledger(history("a1", 900L))
            .upsertLocal(history("a2", 950L))
            .clearLocal(clearedAt = 1200L)

        assertEquals(CaliumSyncDeleteIntent(animeIds = emptyList(), all = true), cleared.pendingDeleteIntent())
        assertTrue(cleared.pendingPushRecords().isEmpty())

        val ticket = cleared.pushTicket()
        assertEquals(1200L, ticket.clearAt)
        assertTrue(ticket.upserts.isEmpty())

        val acked = cleared.acknowledge(ticket)
        assertNull(acked.pendingClearAt)
        assertFalse(acked.pendingDeleteIntent().all)

        // A clear marker created after the ticket must survive the late ack.
        val twiceCleared = acked.clearLocal(clearedAt = 1300L)
        assertEquals(1300L, twiceCleared.acknowledge(ticket).pendingClearAt)
    }

    @Test
    fun `delete intent is capped at the server push limit and sorted`() {
        var ledger = ledger()
        for (index in 1..600) {
            ledger = ledger.deleteLocal("a" + index.toString().padStart(3, '0'), deletedAt = index.toLong())
        }

        val intent = ledger.pendingDeleteIntent()

        assertEquals(CALIUM_SYNC_PUSH_LIMIT, intent.animeIds.size)
        assertEquals(intent.animeIds.sorted(), intent.animeIds)
        assertEquals("a001", intent.animeIds.first())
    }

    // ---- 100-row window ----

    @Test
    fun `history snapshot keeps the 100 newest rows`() {
        val remote = (1..120).map { history("a" + it.toString().padStart(3, '0'), it.toLong()) }

        val mirrored = ledger().pull(remote, CALIUM_HISTORY_CAP)

        assertEquals(CALIUM_HISTORY_CAP, mirrored.items.size)
        assertFalse("a020" in mirrored.items)
        assertTrue("a021" in mirrored.items)
        assertTrue("a120" in mirrored.items)
    }

    @Test
    fun `unacknowledged rows survive the window until their ack`() {
        val pending = ledger().upsertLocal(history("old", 0L))
        val remote = (1..120).map { history("a" + it.toString().padStart(3, '0'), it.toLong()) }

        val mirrored = pending.pull(remote, CALIUM_HISTORY_CAP)
        assertTrue("old" in mirrored.items)
        assertEquals(CALIUM_HISTORY_CAP + 1, mirrored.items.size)

        val acked = mirrored.acknowledge(pending.pushTicket())
        assertTrue(acked.pendingUpsertIds.isEmpty())
        assertFalse("old" in acked.pull(remote, CALIUM_HISTORY_CAP).items)
    }

    // ---- remote deletion convergence ----

    @Test
    fun `favorites membership follows the current server snapshot`() {
        val synced = storeWithFavorites(listOf(favorite("f1", 100L), favorite("f2", 200L)))
        assertEquals(setOf("f1", "f2"), synced.favorites.items.keys)

        // Device B removed f2 on the server; device A's next current pull drops it locally.
        val pulled = synced.withFavoritesResponse(
            favoritesResponse(favorite("f1", 100L)),
            synced.favoritesSnapshotTicket(),
        )

        assertEquals(setOf("f1"), pulled.favorites.items.keys)
    }

    @Test
    fun `pending favorite is not removed by membership reconciliation`() {
        val synced = storeWithFavorites(listOf(favorite("f1", 100L), favorite("f2", 200L)))
        val pending = synced.copy(favorites = synced.favorites.upsertLocal(favorite("f3", 300L)))

        val pulled = pending.withFavoritesResponse(
            favoritesResponse(favorite("f1", 100L)),
            pending.favoritesSnapshotTicket(),
        )

        assertEquals(setOf("f1", "f3"), pulled.favorites.items.keys)
    }

    @Test
    fun `favorites tombstone blocks a row the server still returns`() {
        val synced = storeWithFavorites(listOf(favorite("f1", 100L)))
        val deleted = synced.copy(favorites = synced.favorites.deleteLocal("f1", deletedAt = 900L))

        val pulled = deleted.withFavoritesResponse(
            favoritesResponse(favorite("f1", 100L)),
            deleted.favoritesSnapshotTicket(),
        )

        assertTrue(pulled.favorites.items.isEmpty())
        assertEquals(setOf("f1"), pulled.favorites.tombstones.keys)
    }

    @Test
    fun `failed favorites envelope cannot wipe local membership`() {
        val synced = storeWithFavorites(listOf(favorite("f1", 100L), favorite("f2", 200L)))

        val failed = synced.withFavoritesResponse(
            CaliumFavoritesResponse(success = false, error = "Oturum gerekli."),
            synced.favoritesSnapshotTicket(),
        )

        assertEquals(synced, failed)
        assertEquals(setOf("f1", "f2"), failed.favorites.items.keys)
    }

    @Test
    fun `failed history envelope cannot reconcile rows away`() {
        val base = CaliumAccountSyncStore("acct-a")
        val synced = base.withHistoryResponse(
            historyResponse(history("a1", 10L), history("a2", 20L)),
            base.historySnapshotTicket(),
        )

        val failed = synced.withHistoryResponse(
            CaliumHistoryResponse(success = false, error = "Geçersiz istek."),
            synced.historySnapshotTicket(),
        )

        assertEquals(synced, failed)
        assertEquals(setOf("a1", "a2"), failed.history.items.keys)
    }

    @Test
    fun `history window removes deletions newer than the oldest visible row only`() {
        val remote = (1..CALIUM_HISTORY_CAP).map {
            history("r" + it.toString().padStart(3, '0'), it.toLong())
        }
        val local = ledger(
            history("gone", 50L),
            history("belowWindow", 0L),
            history("tieWithOldest", 1L),
        )

        val pulled = local.pull(remote)

        assertFalse("gone" in pulled.items)
        // A row older than the oldest returned row may simply sit beyond the 100-row window,
        // so a remote delete cannot be distinguished and the row is kept.
        assertTrue("belowWindow" in pulled.items)
        // Ties at the cutoff are kept because the server does not define the tie order.
        assertTrue("tieWithOldest" in pulled.items)
        assertEquals(CALIUM_HISTORY_CAP, pulled.items.count { it.key.startsWith("r") })
    }

    @Test
    fun `complete history window removes every absent clean row`() {
        val local = ledger(history("gone", 50L), history("a1", 10L))

        val pulled = local.pull(listOf(history("a1", 10L)))
        assertEquals(setOf("a1"), pulled.items.keys)

        // An empty current would say the server history is empty; only pending rows survive.
        val emptied = pulled.pull(emptyList())
        assertTrue(emptied.items.isEmpty())
    }

    @Test
    fun `pending history row survives an empty snapshot`() {
        val local = ledger(history("synced", 10L)).upsertLocal(history("pending", 500L))

        val pulled = local.pull(emptyList())

        assertEquals(setOf("pending"), pulled.items.keys)
        assertEquals(setOf("pending"), pulled.pendingUpsertIds)
    }

    // ---- freshness, ordering and account isolation ----

    @Test
    fun `out of order snapshot responses are dropped`() {
        val local = ledger()
        val firstTicket = local.snapshotTicket()
        val secondTicket = local.snapshotTicket()

        val newer = local.applyRemoteSnapshot(listOf(history("a1", 200L)), secondTicket)
        val older = newer.applyRemoteSnapshot(
            listOf(history("a1", 100L), history("a2", 300L)),
            firstTicket,
        )

        assertEquals(newer, older)
        assertEquals(200L, older.items.getValue("a1").updatedAt)
        assertFalse("a2" in older.items)
    }

    @Test
    fun `snapshot issued before a local write is dropped`() {
        val local = ledger(history("a1", 1000L))
        val ticket = local.snapshotTicket()
        val written = local.upsertLocal(history("a2", 2000L))

        val applied = written.applyRemoteSnapshot(listOf(history("a1", 9000L)), ticket)

        assertEquals(written, applied)
    }

    @Test
    fun `out of order response is dropped even when the first response changed nothing`() {
        val local = ledger(history("a1", 200L))
        val firstTicket = local.snapshotTicket()
        val secondTicket = local.snapshotTicket()

        // The newer response repeats known state, so a content-based check would not bump.
        val afterNewer = local.applyRemoteSnapshot(listOf(history("a1", 200L)), secondTicket)
        val afterOlder = afterNewer.applyRemoteSnapshot(emptyList(), firstTicket)

        assertEquals(afterNewer, afterOlder)
        assertTrue("a1" in afterOlder.items)
    }

    @Test
    fun `stale snapshot cannot clear an acknowledged tombstone`() {
        val deleted = ledger().deleteLocal("a1", deletedAt = 1500L)
        val staleTicket = deleted.snapshotTicket()
        val acked = deleted.acknowledge(deleted.pushTicket())
        assertEquals(setOf("a1"), acked.tombstones.keys)

        val afterStale = acked.applyRemoteSnapshot(emptyList(), staleTicket)
        assertEquals(acked, afterStale)
        assertTrue(afterStale.tombstones.getValue("a1").acknowledged)

        val confirmed = afterStale.applyRemoteSnapshot(emptyList(), afterStale.snapshotTicket())
        assertTrue(confirmed.tombstones.isEmpty())
    }

    @Test
    fun `snapshot ticket from another account is ignored`() {
        val storeA = CaliumAccountSyncStore("acct-a")
        val storeB = CaliumAccountSyncStore("acct-b")

        val applied = storeB.withFavoritesResponse(
            favoritesResponse(favorite("f1", 100L)),
            storeA.favoritesSnapshotTicket(),
        )

        assertEquals(storeB, applied)
        assertTrue(applied.favorites.items.isEmpty())
    }

    @Test
    fun `late snapshot after sign in is ignored`() {
        val registry = CaliumAccountSyncRegistry()
        val firstSession = registry.activate("acct-a")
        val inFlight = firstSession.favoritesSnapshotTicket()
        registry.signOut()
        val secondSession = registry.activate("acct-a")

        val applied = secondSession.withFavoritesResponse(
            favoritesResponse(favorite("f1", 100L)),
            inFlight,
        )

        assertEquals(secondSession, applied)
        assertTrue(applied.favorites.items.isEmpty())
    }

    @Test
    fun `registry never serves one account another account's rows`() {
        val registry = CaliumAccountSyncRegistry()
        val accountA = registry.activate("acct-a")
        registry.save(accountA.copy(history = accountA.history.upsertLocal(history("a1", 1000L))))

        val accountB = registry.activate("acct-b")

        assertTrue(accountB.history.items.isEmpty())
        assertEquals(setOf("a1"), registry.storeFor("acct-a")!!.history.pendingUpsertIds)
        assertEquals("acct-b", registry.current()!!.accountId)

        registry.signOut()
        assertNull(registry.current())
        assertNull(registry.activeAccount)

        assertEquals(setOf("a1"), registry.activate("acct-a").history.pendingUpsertIds)
    }

    @Test
    fun `store builds push and delete requests only for pending work`() {
        val store = CaliumAccountSyncStore("acct-a")
        assertNull(store.historyPushRequest())
        assertNull(store.historyDeleteRequest())

        val changed = store.copy(history = store.history.upsertLocal(history("a1", 1000L)))
        assertEquals(listOf("a1"), changed.historyPushRequest()!!.history.map { it.animeId })

        val cleared = changed.copy(favorites = changed.favorites.clearLocal(2000L))
        assertEquals(CaliumSyncDeleteRequest(all = true), cleared.favoritesDeleteRequest())
    }
}
