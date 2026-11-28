package com.nuvio.app.features.caliumsocial

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class CaliumRoomContractTest {

    // --- codec: server -> client -------------------------------------------------------

    @Test
    fun decodesHelloPongAndJoined() {
        assertEquals(
            CaliumRoomFrame.Hello("u1"),
            decodedFrame("""{"t":"hello","userId":"u1"}"""),
        )
        assertEquals(CaliumRoomFrame.Pong, decodedFrame("""{"t":"pong"}"""))
        assertEquals(
            CaliumRoomFrame.Joined("r1"),
            decodedFrame("""{"t":"room.joined","roomId":"r1"}"""),
        )
    }

    @Test
    fun decodesPlaybackPauseWithSeconds() {
        val frame = decodedFrame(
            """{"t":"room.playback","roomId":"r1","action":"pause",""" +
                """"data":{"time":12.5,"paused":true,"sentAt":1700000000000,""" +
                """"episodeId":"e1","episodeName":"Bölüm 1"},"from":"host"}""",
        ) as CaliumRoomFrame.Playback

        assertEquals("r1", frame.roomId)
        assertEquals(CaliumRoomAction.Pause, frame.action)
        assertEquals("host", frame.from)
        assertEquals(12.5, frame.data.timeSeconds)
        assertEquals(12_500L, frame.data.timeMs)
        assertEquals(true, frame.data.paused)
        assertEquals(1_700_000_000_000L, frame.data.sentAtMs)
        assertEquals("e1", frame.data.episodeId)
        assertEquals("Bölüm 1", frame.data.episodeName)
    }

    @Test
    fun decodesEpisodeChangeAction() {
        val frame = decodedFrame(
            """{"t":"room.playback","roomId":"r1","action":"episode-change",""" +
                """"data":{"time":0,"paused":false,"episodeId":"e2","episodeName":null},"from":"host"}""",
        ) as CaliumRoomFrame.Playback
        assertEquals(CaliumRoomAction.EpisodeChange, frame.action)
        assertNull(frame.data.episodeName)
        assertEquals(0.0, frame.data.timeSeconds)
    }

    @Test
    fun decodesRoomUpdateWithNullName() {
        assertEquals(
            CaliumRoomFrame.Updated("r1", "e2", null, 1700000000000L),
            decodedFrame(
                """{"t":"room.update","roomId":"r1","episodeId":"e2","episodeName":null,"sentAt":1700000000000}""",
            ),
        )
    }

    @Test
    fun decodesChatMemberKickedClosedAndError() {
        assertEquals(
            CaliumRoomFrame.Chat("r1", "u2", "hello", 42L),
            decodedFrame("""{"t":"room.chat","roomId":"r1","userId":"u2","text":"hello","ts":42}"""),
        )
        assertEquals(
            CaliumRoomFrame.Member("r1", "u2", CaliumRoomMemberEvent.Leave),
            decodedFrame("""{"t":"room.member","roomId":"r1","userId":"u2","event":"leave"}"""),
        )
        assertEquals(
            CaliumRoomFrame.Kicked("r1", true),
            decodedFrame("""{"t":"room.kicked","roomId":"r1","banned":true}"""),
        )
        assertEquals(
            CaliumRoomFrame.Closed("r1"),
            decodedFrame("""{"t":"room.closed","roomId":"r1"}"""),
        )
        assertEquals(
            CaliumRoomFrame.Error("not_host", "Only host controls playback"),
            decodedFrame("""{"t":"error","code":"not_host","message":"Only host controls playback"}"""),
        )
    }

    @Test
    fun chatWithoutTimestampDefaultsToZero() {
        val frame = decodedFrame("""{"t":"room.chat","roomId":"r1","userId":"u2","text":"hi"}""")
            as CaliumRoomFrame.Chat
        assertEquals(0L, frame.tsMs)
    }

    @Test
    fun unknownTypeIsPreservedNotRejected() {
        assertEquals(
            CaliumRoomFrame.Unknown("presence.event"),
            decodedFrame("""{"t":"presence.event","userId":"u1"}"""),
        )
    }

    @Test
    fun invalidFramesAreMalformed() {
        assertEquals(CaliumRoomDecodeResult.Malformed("invalid_json"), CaliumRoomCodec.decode("{"))
        assertEquals(CaliumRoomDecodeResult.Malformed("not_an_object"), CaliumRoomCodec.decode("[]"))
        assertEquals(CaliumRoomDecodeResult.Malformed("missing_type"), CaliumRoomCodec.decode("""{"roomId":"r1"}"""))
        assertEquals(
            CaliumRoomDecodeResult.Malformed("missing_room_id"),
            CaliumRoomCodec.decode("""{"t":"room.joined"}"""),
        )
        assertEquals(
            CaliumRoomDecodeResult.Malformed("bad_member_event"),
            CaliumRoomCodec.decode("""{"t":"room.member","roomId":"r1","userId":"u2","event":"kick"}"""),
        )
        assertEquals(
            CaliumRoomDecodeResult.Malformed("missing_episode_id"),
            CaliumRoomCodec.decode("""{"t":"room.update","roomId":"r1"}"""),
        )
    }

    @Test
    fun frameLargerThanServerLimitIsRejected() {
        val oversized = "{\"t\":\"pong\",\"pad\":\"" + "x".repeat(CaliumRoomLimits.MAX_FRAME_BYTES) + "\"}"
        assertEquals(
            CaliumRoomDecodeResult.Malformed("frame_too_large"),
            CaliumRoomCodec.decode(oversized),
        )
    }

    @Test
    fun stringEncodedNumbersAreIgnoredLikeTheWebTypeofChecks() {
        val frame = decodedFrame(
            """{"t":"room.playback","roomId":"r1","action":"sync",""" +
                """"data":{"time":"12.5","sentAt":"1700000000000","paused":"true","rate":"1.5"},"from":"host"}""",
        ) as CaliumRoomFrame.Playback
        assertNull(frame.data.timeSeconds)
        assertNull(frame.data.sentAtMs)
        assertNull(frame.data.paused)
        assertNull(frame.data.rate)
    }

    @Test
    fun integralJsonDecimalsAreAcceptedForSentAt() {
        val frame = decodedFrame(
            """{"t":"room.playback","roomId":"r1","action":"sync","data":{"sentAt":1000.0},"from":"host"}""",
        ) as CaliumRoomFrame.Playback
        assertEquals(1000L, frame.data.sentAtMs)
    }

    @Test
    fun missingOrNullDataDecodesAsEmptyIntent() {
        val absent = decodedFrame("""{"t":"room.playback","roomId":"r1","action":"sync","from":"host"}""")
            as CaliumRoomFrame.Playback
        val nulled = decodedFrame("""{"t":"room.playback","roomId":"r1","action":"sync","data":null,"from":"host"}""")
            as CaliumRoomFrame.Playback
        assertEquals(CaliumRoomPlaybackData(), absent.data)
        assertEquals(CaliumRoomPlaybackData(), nulled.data)
    }

    @Test
    fun unknownActionDecodesToNullAction() {
        val frame = decodedFrame(
            """{"t":"room.playback","roomId":"r1","action":"buffer","data":{"time":5},"from":"host"}""",
        ) as CaliumRoomFrame.Playback
        assertNull(frame.action)
    }

    // --- codec: client -> server ------------------------------------------------------

    @Test
    fun encodesJoinLeavePing() {
        assertEquals("""{"t":"room.join","roomId":"r1"}""", CaliumRoomCodec.encodeJoin("r1"))
        assertEquals("""{"t":"room.leave","roomId":"r1"}""", CaliumRoomCodec.encodeLeave("r1"))
        assertEquals("""{"t":"ping"}""", CaliumRoomCodec.encodePing())
    }

    @Test
    fun encodesPlaybackWithExactWebKeysAndTypes() {
        val encoded = CaliumRoomCodec.encodePlayback(
            roomId = "r1",
            action = CaliumRoomAction.Play,
            data = CaliumRoomPlaybackData(
                timeSeconds = 12.5,
                paused = false,
                sentAtMs = 1_700_000_000_000L,
                episodeId = "e1",
                episodeName = "Bölüm 1",
            ),
        )
        assertEquals(
            """{"t":"room.playback","roomId":"r1","action":"play","data":""" +
                """{"time":12.5,"paused":false,"sentAt":1700000000000,""" +
                """"episodeId":"e1","episodeName":"Bölüm 1"}}""",
            encoded,
        )
    }

    @Test
    fun playbackRoundTripsHostPlayIntent() {
        val intent = CaliumRoomHost.play(
            roomId = "r1",
            state = CaliumRoomPlaybackState("e1", "Ep 1", 12.5, paused = false),
            nowMs = 5_000L,
        )
        val frame = decodedFrame(intent.encode()!!) as CaliumRoomFrame.Playback
        assertEquals("r1", frame.roomId)
        assertEquals(CaliumRoomAction.Play, frame.action)
        assertNull(frame.from)
        assertEquals(intent.data, frame.data)
        assertEquals(intent, frame.toPlaybackIntent())
    }

    @Test
    fun playbackEncodingCannotCarryStreamOrAuthFields() {
        val frame = decodedFrame(
            """{"t":"room.playback","roomId":"r1","action":"sync",""" +
                """"data":{"time":10,"url":"https://cdn.example/secret.m3u8","token":"t0ken",""" +
                """"headers":{"Cookie":"calium_session=x"},"sentAt":1},"from":"host"}""",
        ) as CaliumRoomFrame.Playback
        assertEquals(10.0, frame.data.timeSeconds)
        assertEquals(1L, frame.data.sentAtMs)

        val reencoded = CaliumRoomCodec.encodePlayback(
            roomId = frame.roomId,
            action = CaliumRoomAction.Sync,
            data = frame.data,
        )
        assertFalse(reencoded.contains("url"))
        assertFalse(reencoded.contains("token"))
        assertFalse(reencoded.contains("Cookie"))
        assertFalse(reencoded.contains("m3u8"))
    }

    @Test
    fun encodesChatCappedAndTrimmedLikeServer() {
        val encoded = CaliumRoomCodec.encodeChat("r1", "  " + "a".repeat(600))!!
        val obj = Json.parseToJsonElement(encoded).jsonObject
        assertEquals("room.chat", obj["t"]?.jsonPrimitive?.content)
        assertEquals("r1", obj["roomId"]?.jsonPrimitive?.content)
        val text = obj["text"]?.jsonPrimitive?.content.orEmpty()
        assertEquals(CaliumRoomLimits.MAX_CHAT_CHARS - 2, text.length)
        assertEquals("a".repeat(CaliumRoomLimits.MAX_CHAT_CHARS - 2), text)
    }

    @Test
    fun emptyChatIsNotSent() {
        assertNull(CaliumRoomCodec.encodeChat("r1", ""))
        assertNull(CaliumRoomCodec.encodeChat("r1", "   \n\t "))
    }

    // --- host intents ----------------------------------------------------------------

    @Test
    fun hostPlayPauseCarrySecondsAndEpisodeAndExplicitRate() {
        val state = CaliumRoomPlaybackState("e1", "Ep 1", 42.25, paused = false, rate = 1.5)
        val play = CaliumRoomHost.play("r1", state, 7_000L)
        assertEquals(CaliumRoomAction.Play, play.action)
        assertEquals(42.25, play.data.timeSeconds)
        assertEquals(false, play.data.paused)
        assertEquals(7_000L, play.data.sentAtMs)
        assertEquals("e1", play.data.episodeId)
        assertEquals("Ep 1", play.data.episodeName)
        assertEquals(1.5, play.data.rate)

        val pause = CaliumRoomHost.pause("r1", state.copy(paused = true), 7_100L)
        assertEquals(CaliumRoomAction.Pause, pause.action)
        assertEquals(true, pause.data.paused)
        assertEquals(1.5, pause.data.rate)

        val normal = CaliumRoomHost.play("r1", state.copy(rate = 1.0), 7_200L)
        assertNull(normal.data.rate)
    }

    @Test
    fun guestClockUsesSuppliedRateAndDefaultsLegacyFramesToOne() {
        val fast = CaliumRoomClock(timeSeconds = 10.0, sentAtMs = 1_000L, rate = 1.5)
        assertEquals(13.0, CaliumRoomGuest.expectedPositionSeconds(fast, nowMs = 3_000L))
        val legacy = CaliumRoomClock(timeSeconds = 10.0, sentAtMs = 1_000L)
        assertEquals(12.0, CaliumRoomGuest.expectedPositionSeconds(legacy, nowMs = 3_000L))
    }

    @Test
    fun guestExplicitRateEmitsSetRateAndProjectsAtThatRate() {
        val result = CaliumRoomGuest.apply(
            state = CaliumRoomGuestState(episodeId = "e1", paused = false, rate = 1.0),
            intent = CaliumRoomPlaybackIntent(
                roomId = "r1",
                action = CaliumRoomAction.Sync,
                data = CaliumRoomPlaybackData(
                    timeSeconds = 10.0,
                    rate = 1.5,
                    paused = false,
                    sentAtMs = 1_000L,
                    episodeId = "e1",
                ),
                from = "host",
            ),
            nowMs = 1_000L,
            localPositionSeconds = 10.0,
            roomId = "r1",
            hostId = "host",
            localRate = 1.0,
        )
        assertEquals(1.5, result.state.rate)
        assertEquals(CaliumRoomClock(10.0, 1_000L, 1.5), result.state.clock)
        assertEquals(listOf(CaliumRoomEffect.SetRate(1.5)), result.effects)
        assertEquals(
            13.0,
            CaliumRoomGuest.expectedPositionSeconds(result.state.clock!!, nowMs = 3_000L),
        )
    }

    @Test
    fun playerReadyRestoresPendingRate() {
        val state = CaliumRoomGuestState(
            rate = 1.0,
            pendingResume = CaliumRoomPendingResume(30.0, paused = false, rate = 1.25),
        )
        val result = CaliumRoomGuest.onPlayerReady(state, nowMs = 5_000L)
        assertEquals(1.25, result.state.rate)
        assertEquals(CaliumRoomClock(30.0, 5_000L, 1.25), result.state.clock)
        assertEquals(
            listOf(
                CaliumRoomEffect.SetRate(1.25),
                CaliumRoomEffect.SeekTo(30.0),
                CaliumRoomEffect.Play,
            ),
            result.effects,
        )
    }

    @Test
    fun hostSeekMirrorsPausedFlagAndHostSyncCarriesIt() {
        val state = CaliumRoomPlaybackState("e1", "Ep 1", 9.0, paused = true)
        val seek = CaliumRoomHost.seek("r1", state, 100L)
        assertEquals(CaliumRoomAction.Seek, seek.action)
        assertEquals(true, seek.data.paused)
        assertEquals(9.0, seek.data.timeSeconds)

        val sync = CaliumRoomHost.sync("r1", state.copy(paused = false), 200L)
        assertEquals(CaliumRoomAction.Sync, sync.action)
        assertEquals(false, sync.data.paused)
    }

    @Test
    fun hostRateActionCarriesRateWhenFiniteAndPositive() {
        val state = CaliumRoomPlaybackState("e1", "Ep 1", 0.0, paused = false, rate = 1.25)
        val rate = CaliumRoomHost.rate("r1", state, 100L)
        assertEquals(CaliumRoomAction.Rate, rate.action)
        assertEquals(1.25, rate.data.rate)
        assertNull(CaliumRoomHost.rate("r1", state.copy(rate = Double.NaN), 100L).data.rate)
        assertNull(CaliumRoomHost.rate("r1", state.copy(rate = 0.0), 100L).data.rate)
    }

    @Test
    fun episodeChangeBurstSendsChangeThenSync() {
        val state = CaliumRoomPlaybackState("e2", "Ep 2", 0.0, paused = false)
        val burst = CaliumRoomHost.episodeChangeBurst("r1", state, 1_000L)
        assertEquals(listOf(CaliumRoomAction.EpisodeChange, CaliumRoomAction.Sync), burst.map { it.action })
       assertEquals(listOf(0.0, 0.0), burst.map { it.data.timeSeconds })
        assertEquals(listOf(false, false), burst.map { it.data.paused })
    }

    @Test
    fun memberJoinBurstUsesCapturedStampThenFreshPauseOrPlay() {
        val playing = CaliumRoomPlaybackState("e1", "Ep 1", 12.5, paused = false)
        val burst = CaliumRoomHost.memberJoinBurst("r1", playing, 1_000L)
        assertEquals(listOf(900L, 900L, 1_150L), burst.map { it.delayMs })
        assertEquals(
            listOf(CaliumRoomAction.EpisodeChange, CaliumRoomAction.Sync, CaliumRoomAction.Play),
            burst.map { it.intent.action },
        )
        assertEquals(1_000L, burst[0].intent.data.sentAtMs)
        assertEquals(1_000L, burst[1].intent.data.sentAtMs)
        assertEquals(2_150L, burst[2].intent.data.sentAtMs)
        assertEquals(12.5, burst[0].intent.data.timeSeconds)

        val paused = CaliumRoomHost.memberJoinBurst("r1", playing.copy(paused = true), 1_000L)
        assertEquals(CaliumRoomAction.Pause, paused[2].intent.action)
    }

    @Test
    fun hostSyncIsDueEveryTenSeconds() {
        assertTrue(CaliumRoomHost.syncDue(null, 0L))
        assertFalse(CaliumRoomHost.syncDue(1_000L, 10_999L))
        assertTrue(CaliumRoomHost.syncDue(1_000L, 11_000L))
    }

    // --- guest reconciliation ---------------------------------------------------------

    @Test
    fun guestPlaySeeksAndPlays() {
        val result = CaliumRoomGuest.apply(
            state = CaliumRoomGuestState(episodeId = "e1", paused = true),
            intent = CaliumRoomGuestIntent.play("r1", "host", time = 12.5, sentAt = 1_000L),
            nowMs = 1_200L,
            localPositionSeconds = 0.0,
            roomId = "r1",
            hostId = "host",
        )
        assertEquals(false, result.state.paused)
        assertEquals(CaliumRoomClock(12.5, 1_000L), result.state.clock)
        assertEquals(1_000L, result.state.watermarkMs)
        assertEquals(
            listOf(CaliumRoomEffect.SeekTo(12.5), CaliumRoomEffect.Play),
            result.effects,
        )
        assertNull(result.ignored)
    }

    @Test
    fun guestPauseSeeksAndPauses() {
        val result = CaliumRoomGuest.apply(
            state = CaliumRoomGuestState(episodeId = "e1", paused = false),
            intent = CaliumRoomGuestIntent.pause("r1", "host", time = 30.0, sentAt = 2_000L),
            nowMs = 2_100L,
            localPositionSeconds = 30.2,
            roomId = "r1",
            hostId = "host",
        )
        assertEquals(true, result.state.paused)
        assertEquals(
            listOf(CaliumRoomEffect.SeekTo(30.0), CaliumRoomEffect.Pause),
            result.effects,
        )
    }

    @Test
    fun guestSeekUsesPointNineSecondTolerance() {
        val inside = applySeek(drift = 0.5)
        assertTrue(inside.effects.isEmpty())
        assertEquals(CaliumRoomClock(10.5, 1_000L), inside.state.clock)

        val outside = applySeek(drift = 0.91)
        assertEquals(listOf(CaliumRoomEffect.SeekTo(10.91)), outside.effects)
    }

    @Test
    fun guestSyncUsesThreeSecondToleranceAndAppliesPause() {
        val state = CaliumRoomGuestState(episodeId = "e1", paused = false)
        val inside = CaliumRoomGuest.apply(
            state = state,
            intent = CaliumRoomGuestIntent.sync("r1", "host", time = 10.0, paused = false, sentAt = 1_000L),
            nowMs = 1_000L,
            localPositionSeconds = 13.0,
            roomId = "r1",
            hostId = "host",
        )
        assertTrue(inside.effects.isEmpty())

        val outside = CaliumRoomGuest.apply(
            state = state,
            intent = CaliumRoomGuestIntent.sync("r1", "host", time = 10.0, paused = true, sentAt = 1_001L),
            nowMs = 1_001L,
            localPositionSeconds = 13.01,
            roomId = "r1",
            hostId = "host",
        )
        assertEquals(
            listOf(CaliumRoomEffect.SeekTo(10.0), CaliumRoomEffect.Pause),
            outside.effects,
        )
        assertEquals(true, outside.state.paused)
    }

    @Test
    fun guestRejectsFramesFromAnyoneButTheHost() {
        val state = CaliumRoomGuestState(watermarkMs = 5_000L)
        val forged = CaliumRoomGuest.apply(
            state = state,
            intent = CaliumRoomGuestIntent.play("r1", "guest", time = 0.0, sentAt = 9_000L),
            nowMs = 9_000L,
            localPositionSeconds = 0.0,
            roomId = "r1",
            hostId = "host",
        )
        assertEquals(CaliumRoomIgnore.NotHost, forged.ignored)
        assertEquals(state, forged.state)
        assertTrue(forged.effects.isEmpty())

        val unauthenticated = CaliumRoomGuest.apply(
            state = state,
            intent = CaliumRoomGuestIntent.play("r1", null, time = 0.0, sentAt = 9_000L),
            nowMs = 9_000L,
            localPositionSeconds = 0.0,
            roomId = "r1",
            hostId = "host",
        )
        assertEquals(CaliumRoomIgnore.NotHost, unauthenticated.ignored)

        val unknownHost = CaliumRoomGuest.apply(
            state = state,
            intent = CaliumRoomGuestIntent.play("r1", "host", time = 0.0, sentAt = 9_000L),
            nowMs = 9_000L,
            localPositionSeconds = 0.0,
            roomId = "r1",
            hostId = null,
        )
        assertEquals(CaliumRoomIgnore.NotHost, unknownHost.ignored)
    }

    @Test
    fun guestRejectsOtherRoomsAndStaleStamps() {
        val state = CaliumRoomGuestState(watermarkMs = 2_000L)
        val otherRoom = CaliumRoomGuest.apply(
            state = state,
            intent = CaliumRoomGuestIntent.sync("r2", "host", time = 5.0, sentAt = 9_000L),
            nowMs = 9_000L,
            localPositionSeconds = 5.0,
            roomId = "r1",
            hostId = "host",
        )
        assertEquals(CaliumRoomIgnore.RoomMismatch, otherRoom.ignored)

        val stale = CaliumRoomGuest.apply(
            state = state,
            intent = CaliumRoomGuestIntent.sync("r1", "host", time = 5.0, sentAt = 1_999L),
            nowMs = 9_000L,
            localPositionSeconds = 5.0,
            roomId = "r1",
            hostId = "host",
        )
        assertEquals(CaliumRoomIgnore.Stale, stale.ignored)
        assertEquals(2_000L, stale.state.watermarkMs)

        val equal = CaliumRoomGuest.apply(
            state = state,
            intent = CaliumRoomGuestIntent.sync("r1", "host", time = 5.0, sentAt = 2_000L),
            nowMs = 9_000L,
            localPositionSeconds = 5.0,
            roomId = "r1",
            hostId = "host",
        )
        assertNull(equal.ignored)
        assertEquals(2_000L, equal.state.watermarkMs)
    }

    @Test
    fun guestUnknownActionAdvancesWatermarkButChangesNothingElse() {
        val state = CaliumRoomGuestState(watermarkMs = 1_000L, paused = true)
        val unknown = CaliumRoomGuest.apply(
            state = state,
            intent = CaliumRoomPlaybackIntent(
                roomId = "r1",
                action = null,
                data = CaliumRoomPlaybackData(sentAtMs = 2_000L),
                from = "host",
            ),
            nowMs = 2_000L,
            localPositionSeconds = 0.0,
            roomId = "r1",
            hostId = "host",
        )
        assertEquals(CaliumRoomIgnore.UnknownAction, unknown.ignored)
        assertEquals(2_000L, unknown.state.watermarkMs)
        assertEquals(true, unknown.state.paused)
    }

    @Test
    fun guestEpisodeSwitchSetsPendingResumeAndKeepsClock() {
        val state = CaliumRoomGuestState(
            clock = CaliumRoomClock(10.0, 1_000L),
            paused = true,
            episodeId = "e1",
            episodeName = "Ep 1",
        )
        val result = CaliumRoomGuest.apply(
            state = state,
            intent = CaliumRoomGuestIntent.episodeChange(
                roomId = "r1",
                from = "host",
                episodeId = "e2",
                episodeName = null,
                time = 0.0,
                paused = false,
                sentAt = 2_000L,
            ),
            nowMs = 2_000L,
            localPositionSeconds = 10.0,
            roomId = "r1",
            hostId = "host",
        )
        assertEquals("e2", result.state.episodeId)
        assertNull(result.state.episodeName)
        assertEquals(CaliumRoomPendingResume(0.0, false), result.state.pendingResume)
        assertEquals(CaliumRoomClock(10.0, 1_000L), result.state.clock)
        assertEquals(listOf(CaliumRoomEffect.SwitchEpisode("e2", null)), result.effects)
    }

    @Test
    fun guestSameEpisodeDoesNotSwitch() {
        val state = CaliumRoomGuestState(episodeId = "e1", episodeName = "Ep 1", paused = false)
        val result = CaliumRoomGuest.apply(
            state = state,
            intent = CaliumRoomPlaybackIntent(
                roomId = "r1",
                action = CaliumRoomAction.Sync,
                data = CaliumRoomPlaybackData(
                    timeSeconds = 11.0,
                    sentAtMs = 1_000L,
                    episodeId = "e1",
                    episodeName = "Ep 1",
                ),
                from = "host",
            ),
            nowMs = 1_000L,
            localPositionSeconds = 11.0,
            roomId = "r1",
            hostId = "host",
        )
        assertEquals("e1", result.state.episodeId)
        assertNull(result.state.pendingResume)
        assertEquals(emptyList(), result.effects)
    }

    @Test
    fun guestRateEffectOnlyWhenFinitePositiveRatePresent() {
        val base = CaliumRoomGuestState(episodeId = "e1")
        fun applyRate(rate: Double?): CaliumRoomApplyResult = CaliumRoomGuest.apply(
            state = base,
            intent = CaliumRoomPlaybackIntent(
                roomId = "r1",
                action = CaliumRoomAction.Rate,
                data = CaliumRoomPlaybackData(rate = rate, sentAtMs = 1_000L),
                from = "host",
            ),
            nowMs = 1_000L,
            localPositionSeconds = 0.0,
            roomId = "r1",
            hostId = "host",
        )
        assertEquals(listOf(CaliumRoomEffect.SetRate(1.5)), applyRate(1.5).effects)
        assertTrue(applyRate(null).effects.isEmpty())
        assertTrue(applyRate(0.0).effects.isEmpty())
        assertTrue(applyRate(-1.0).effects.isEmpty())
        assertTrue(applyRate(Double.NaN).effects.isEmpty())
    }

    @Test
    fun guestTickPausesThenPlaysThenCorrects() {
        val paused = CaliumRoomGuestState(paused = true, clock = CaliumRoomClock(10.0, 1_000L))
        assertEquals(
            listOf(CaliumRoomEffect.Pause),
            CaliumRoomGuest.tick(paused, nowMs = 5_000L, localPositionSeconds = 12.0, localPaused = false),
        )
        assertTrue(
            CaliumRoomGuest.tick(paused, nowMs = 5_000L, localPositionSeconds = 10.0, localPaused = true).isEmpty(),
        )

        val playing = CaliumRoomGuestState(paused = false, clock = CaliumRoomClock(10.0, 1_000L))
        assertEquals(
            listOf(CaliumRoomEffect.Play),
            CaliumRoomGuest.tick(playing, nowMs = 1_000L, localPositionSeconds = 10.0, localPaused = true),
        )

        assertEquals(
            listOf(CaliumRoomEffect.SeekTo(14.0)),
            CaliumRoomGuest.tick(playing, nowMs = 5_000L, localPositionSeconds = 17.01, localPaused = false),
        )
        assertTrue(
            CaliumRoomGuest.tick(playing, nowMs = 5_000L, localPositionSeconds = 17.0, localPaused = false).isEmpty(),
        )
    }

    @Test
    fun expectedPositionExtrapolatesAndClamps() {
        assertEquals(
            44.75,
            CaliumRoomGuest.expectedPositionSeconds(CaliumRoomClock(42.25, 1_000L), nowMs = 3_500L),
        )
        assertEquals(
            10.0,
            CaliumRoomGuest.expectedPositionSeconds(CaliumRoomClock(10.0, 5_000L), nowMs = 4_000L),
        )
        assertEquals(
            0.0,
            CaliumRoomGuest.expectedPositionSeconds(CaliumRoomClock(-5.0, 1_000L), nowMs = 1_000L),
        )
    }

    @Test
    fun playerReadyUsesPendingResumeAndRebasesClock() {
        val state = CaliumRoomGuestState(
            clock = CaliumRoomClock(10.0, 1_000L),
            paused = false,
            pendingResume = CaliumRoomPendingResume(30.0, paused = true),
        )
        val result = CaliumRoomGuest.onPlayerReady(state, nowMs = 5_000L)
        assertEquals(CaliumRoomClock(30.0, 5_000L), result.state.clock)
        assertEquals(true, result.state.paused)
        assertNull(result.state.pendingResume)
        assertEquals(
            listOf(CaliumRoomEffect.SeekTo(30.0), CaliumRoomEffect.Pause),
            result.effects,
        )
    }

    @Test
    fun playerReadyWithoutPendingSeeksExtrapolatedClock() {
        val state = CaliumRoomGuestState(
            clock = CaliumRoomClock(10.0, 1_000L),
            paused = false,
        )
        val result = CaliumRoomGuest.onPlayerReady(state, nowMs = 6_000L)
        assertEquals(
            listOf(CaliumRoomEffect.SeekTo(15.0), CaliumRoomEffect.Play),
            result.effects,
        )
        // The clock stamp is not rebased; later ticks keep projecting from the host's stamp.
        assertEquals(1_000L, result.state.clock?.sentAtMs)
        assertEquals(10.0, result.state.clock?.timeSeconds)
    }

    @Test
    fun playerReadyWithoutClockHasNoEffects() {
        val result = CaliumRoomGuest.onPlayerReady(CaliumRoomGuestState(), nowMs = 6_000L)
        assertTrue(result.effects.isEmpty())
        assertEquals(CaliumRoomGuestState(), result.state)
    }

    @Test
    fun reconnectRecordsLastKnownLivePosition() {
        val state = CaliumRoomGuestState(
            clock = CaliumRoomClock(10.0, 1_000L),
            paused = false,
            episodeId = "e1",
        )
        val reconnecting = CaliumRoomGuest.onReconnect(state, nowMs = 4_000L)
        assertEquals(CaliumRoomPendingResume(13.0, false), reconnecting.pendingResume)
        assertEquals("e1", reconnecting.episodeId)
        assertEquals(CaliumRoomGuestState(), CaliumRoomGuest.onReconnect(CaliumRoomGuestState(), nowMs = 4_000L))
    }

    @Test
    fun reconnectKeepsAnExplicitPendingResume() {
        val state = CaliumRoomGuestState(
            clock = CaliumRoomClock(10.0, 1_000L),
            pendingResume = CaliumRoomPendingResume(30.0, true),
        )
        assertEquals(state, CaliumRoomGuest.onReconnect(state, nowMs = 4_000L))
    }

    @Test
    fun roomSnapshotKeepsClockOnlyForTheSameEpisode() {
        val state = CaliumRoomGuestState(
            clock = CaliumRoomClock(10.0, 1_000L),
            episodeId = "e1",
            episodeName = "Ep 1",
            pendingResume = CaliumRoomPendingResume(10.0, true),
        )
        assertEquals(state, CaliumRoomGuest.onRoomSnapshot(state, "e1", "Ep 1"))

        val switched = CaliumRoomGuest.onRoomSnapshot(state, "e2", "Ep 2")
        assertEquals("e2", switched.episodeId)
        assertEquals("Ep 2", switched.episodeName)
        assertNull(switched.clock)
        assertNull(switched.pendingResume)
    }

    @Test
    fun roomUpdateIsStaleGuardedAndResetsTheEpisode() {
        val state = CaliumRoomGuestState(
            watermarkMs = 3_000L,
            clock = CaliumRoomClock(10.0, 1_000L),
            episodeId = "e1",
            episodeName = "Ep 1",
            lastUpdateSentAtMs = 2_000L,
            pendingResume = CaliumRoomPendingResume(10.0, false),
        )
        val stale = CaliumRoomGuest.applyUpdate(
            state = state,
            update = CaliumRoomFrame.Updated("r1", "e2", "Ep 2", 1_999L),
            nowMs = 9_000L,
            roomId = "r1",
        )
        assertEquals(CaliumRoomIgnore.Stale, stale.ignored)
        assertEquals(state, stale.state)

        val same = CaliumRoomGuest.applyUpdate(
            state = state,
            update = CaliumRoomFrame.Updated("r1", "e1", "Ep 1", 2_500L),
            nowMs = 9_000L,
            roomId = "r1",
        )
        assertEquals(listOf(CaliumRoomEffect.PrepareForPlayerReload), same.effects)
        assertEquals(CaliumRoomClock(10.0, 1_000L), same.state.clock)

        val switched = CaliumRoomGuest.applyUpdate(
            state = state,
            update = CaliumRoomFrame.Updated("r1", "e2", "Ep 2", 2_500L),
            nowMs = 9_000L,
            roomId = "r1",
        )
        assertEquals(
            listOf(CaliumRoomEffect.PrepareForPlayerReload, CaliumRoomEffect.SwitchEpisode("e2", "Ep 2")),
            switched.effects,
        )
        assertNull(switched.state.clock)
        assertNull(switched.state.pendingResume)
        assertEquals(2_500L, switched.state.lastUpdateSentAtMs)
    }

    @Test
    fun roomUpdateWithoutStampUsesReceiveTime() {
        val state = CaliumRoomGuestState(lastUpdateSentAtMs = 2_000L)
        val result = CaliumRoomGuest.applyUpdate(
            state = state,
            update = CaliumRoomFrame.Updated("r1", "e1", "Ep 1", null),
            nowMs = 2_000L,
            roomId = "r1",
        )
        assertNull(result.ignored)
        assertEquals(2_000L, result.state.lastUpdateSentAtMs)
    }

    @Test
    fun suppressionWindowsMatchTheWebTimeouts() {
        assertEquals(1_300L, CaliumRoomSuppression.suppressUntilMs(1_000L))
        assertEquals(1_120L, CaliumRoomSuppression.resyncUntilMs(1_000L))
        assertTrue(CaliumRoomSuppression.isSuppressed(1_300L, 1_299L))
        assertFalse(CaliumRoomSuppression.isSuppressed(1_300L, 1_300L))
        assertFalse(CaliumRoomSuppression.isSuppressed(null, 1_000L))
    }

    @Test
    fun secondsToMsRoundsAndGuardsNonFinite() {
        assertEquals(12_500L, caliumSecondsToMs(12.5))
        assertEquals(0L, caliumSecondsToMs(-1.0))
        assertEquals(0L, caliumSecondsToMs(Double.NaN))
        assertEquals(0L, caliumSecondsToMs(Double.POSITIVE_INFINITY))
        assertEquals(1_235L, caliumSecondsToMs(1.2345))
    }

    // --- helpers ---------------------------------------------------------------------

    private fun decodedFrame(raw: String): CaliumRoomFrame = when (val result = CaliumRoomCodec.decode(raw)) {
        is CaliumRoomDecodeResult.Frame -> result.frame
        is CaliumRoomDecodeResult.Malformed -> throw AssertionError(
            "decode failed: ${result.reason} raw=${raw.take(200)}",
        )
    }

    private fun applySeek(drift: Double): CaliumRoomApplyResult = CaliumRoomGuest.apply(
        state = CaliumRoomGuestState(episodeId = "e1", paused = false),
        intent = CaliumRoomGuestIntent.seek("r1", "host", time = 10.0 + drift, sentAt = 1_000L),
        nowMs = 1_000L,
        localPositionSeconds = 10.0,
        roomId = "r1",
        hostId = "host",
    )

    private object CaliumRoomGuestIntent {
        fun play(roomId: String, from: String?, time: Double, sentAt: Long) = intent(
            roomId = roomId,
            action = CaliumRoomAction.Play,
            from = from,
            time = time,
            sentAt = sentAt,
            paused = false,
            episodeId = "e1",
        )

        fun pause(roomId: String, from: String?, time: Double, sentAt: Long) = intent(
            roomId = roomId,
            action = CaliumRoomAction.Pause,
            from = from,
            time = time,
            sentAt = sentAt,
            paused = true,
            episodeId = "e1",
        )

        fun seek(roomId: String, from: String?, time: Double, sentAt: Long) = intent(
            roomId = roomId,
            action = CaliumRoomAction.Seek,
            from = from,
            time = time,
            sentAt = sentAt,
            paused = false,
            episodeId = "e1",
        )

        fun sync(
            roomId: String,
            from: String?,
            time: Double,
            sentAt: Long,
            paused: Boolean? = null,
        ) = intent(
            roomId = roomId,
            action = CaliumRoomAction.Sync,
            from = from,
            time = time,
            sentAt = sentAt,
            paused = paused,
            episodeId = "e1",
        )

        fun episodeChange(
            roomId: String,
            from: String?,
            episodeId: String,
            episodeName: String?,
            time: Double,
            paused: Boolean,
            sentAt: Long,
        ) = intent(
            roomId = roomId,
            action = CaliumRoomAction.EpisodeChange,
            from = from,
            time = time,
            sentAt = sentAt,
            paused = paused,
            episodeId = episodeId,
            episodeName = episodeName,
        )

        private fun intent(
            roomId: String,
            action: CaliumRoomAction,
            from: String?,
            time: Double,
            sentAt: Long,
            paused: Boolean?,
            episodeId: String?,
            episodeName: String? = null,
        ): CaliumRoomPlaybackIntent = CaliumRoomPlaybackIntent(
            roomId = roomId,
            action = action,
            data = CaliumRoomPlaybackData(
                timeSeconds = time,
                paused = paused,
                sentAtMs = sentAt,
                episodeId = episodeId,
                episodeName = episodeName,
            ),
            from = from,
        )
    }
}
