package com.nuvio.app.features.caliumsocial

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.time.Clock

/**
 * Calium watch-room session: REST discovery/create/invite/detail/leave, the real `/ws`
 * join/leave/chat/playback subscriber, and host/guest playback reconciliation.
 *
 * The gateway owns origin, token and cookie; this class never sees or logs them. Room
 * frames carry playback intent only, and every member resolves its own stream. A missing
 * player simply leaves the room in a browsable state (members, chat, invite).
 */
/** Lobby discovery state, kept apart from the active-room/operation error. */
internal data class CaliumRoomLobbyState(
    val roomsError: CaliumRoomError? = null,
    val roomsErrorDetail: String? = null,
)

/** Player binding and room-session generation captured with one sample. */
private data class CaliumPlayerFence(
    val binding: Int,
    val session: Int,
)

/** One main-confined read of the bound player, used to build host frames and guest effects. */
private data class CaliumPlayerSample(
    val fence: CaliumPlayerFence,
    val positionSeconds: Double,
    val paused: Boolean,
    val rate: Double,
)

internal class CaliumRoomRepository(
    private val api: CaliumRoomApi,
    private val gateway: CaliumRoomGateway,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val connectSockets: Boolean = true,
    private val reconnectDelayMs: (Int) -> Long = { attempt ->
        (1_000L shl (attempt - 1).coerceIn(0, 5)).coerceAtMost(30_000L)
    },
    /**
     * Every player read and command is confined here. Media3 requires the main thread on
     * Android, while the room socket and REST traffic stay on [scope] ([Dispatchers.Default]),
     * so a 1.5 s room tick can never reach the engine off-main. Tests inject a same-thread
     * dispatcher.
     */
    private val playerDispatcher: CoroutineDispatcher = Dispatchers.Main,
) {
    private val _state = MutableStateFlow(CaliumRoomUiState())
    val state: StateFlow<CaliumRoomUiState> = _state.asStateFlow()

    private val _lobbyState = MutableStateFlow(CaliumRoomLobbyState())
    val lobbyState: StateFlow<CaliumRoomLobbyState> = _lobbyState.asStateFlow()

    private val _events = MutableSharedFlow<CaliumRoomEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<CaliumRoomEvent> = _events.asSharedFlow()

    private val mutex = Mutex()
    @Volatile
    private var player: CaliumRoomPlayer? = null

    /**
     * Binding fence: bumped on every [bindPlayer]. An effect is built from a player sample and
     * applied after a hop to [playerDispatcher]; if the binding changed in between, the queued
     * command is dropped instead of touching a detached player or a later room's engine.
     */
    @Volatile
    private var playerBinding = 0
    @Volatile
    private var socket: CaliumRoomSocket? = null
    private var socketJob: Job? = null
    private var tickerJob: Job? = null
    private var hostSyncJob: Job? = null
    @Volatile
    private var socketGeneration = 0
    private var guestState = CaliumRoomGuestState()
    private var hostState = CaliumRoomPlaybackState()
    private var selfUserId: String? = null

    /**
     * Monotonic session fence: bumped whenever the room session is torn down (leave, kick,
     * close, or a replacement room). Every host frame captures it so a coroutine that
     * resumes after that point cannot publish into a later session.
     */
    @Volatile
    private var sessionEpoch = 0

    /**
     * Physical connection identity. [socketGeneration] identifies one socket loop, but a
     * loop reconnects without bumping it; [connectionAttempt] changes for every real
     * `gateway.connect()`, so a delayed frame from an earlier connection can never pass a
     * later connection's `room.joined` check.
     */
    @Volatile
    private var connectionAttempt = 0

    @Volatile
    private var currentAttempt = -1

    /** Attempt and socket that delivered the current `room.joined`; -1/null means not joined. */
    @Volatile
    private var joinedAttempt = -1

    @Volatile
    private var joinedSocket: CaliumRoomSocket? = null

    @Volatile
    private var joinedRoomId: String? = null

    /** The delayed member-join burst, cancelled on leave/replacement like any other job. */
    @Volatile
    private var primeJob: Job? = null

    /** Bumped by every explicit host control so a pending member prime cannot override it. */
    @Volatile
    private var hostControlSequence = 0

    /**
     * True only for a socket/transport error that a successful `room.joined` can resolve.
     * Auth, create, join, invite and server-frame errors never set it, so a reconnect cannot
     * silently clear a genuine failure.
     */
    @Volatile
    private var transientTransportError = false

    fun currentRoomId(): String? = _state.value.room?.id

    fun clearError() {
        transientTransportError = false
        _state.update { it.copy(error = null, errorDetail = null) }
    }

    fun clearNotice() {
        _state.update { it.copy(notice = null) }
    }

    /**
     * Loads the caller's rooms for the lobby only.
     *
     * A discovery failure is a lobby-list failure, never an active-room or operation failure:
     * it must not paint the connected room's error banner and must not clear a genuine
     * create/join/auth error. Only [refreshPublicRooms] and this method touch lobby errors.
     */
    suspend fun refreshRooms() {
        _state.update { it.copy(loadingRooms = true) }
        _lobbyState.update { it.copy(roomsError = null, roomsErrorDetail = null) }
        try {
            val rooms = api.rooms()
            _state.update { it.copy(rooms = rooms, loadingRooms = false) }
        } catch (cancellation: CancellationException) {
            _state.update { it.copy(loadingRooms = false) }
            throw cancellation
        } catch (error: Throwable) {
            _state.update { it.copy(loadingRooms = false) }
            _lobbyState.update {
                it.copy(
                    roomsError = error.toCaliumRoomError(),
                    roomsErrorDetail = error.toCaliumRoomDetail("Odalar yüklenemedi."),
                )
            }
        }
    }

    /** `PATCH /api/rooms?mode=public`, kept separate from [refreshRooms]. */
    suspend fun refreshPublicRooms() {
        _state.update {
            it.copy(
                loadingPublicRooms = true,
                publicRoomsError = null,
                publicRoomsErrorDetail = null,
            )
        }
        try {
            val rooms = api.publicRooms()
            _state.update { it.copy(publicRooms = rooms, loadingPublicRooms = false) }
        } catch (cancellation: CancellationException) {
            _state.update { it.copy(loadingPublicRooms = false) }
            throw cancellation
        } catch (error: Throwable) {
            _state.update {
                it.copy(
                    loadingPublicRooms = false,
                    publicRoomsError = error.toCaliumRoomError(),
                    publicRoomsErrorDetail = error.toCaliumRoomDetail("Herkese açık odalar yüklenemedi."),
                )
            }
        }
    }

    suspend fun create(request: CaliumRoomCreateRequest): Boolean = mutex.withLock {
        beginBusy()
        try {
            val created = api.create(request)
            openRoomLocked(created.id, inviteCode = null)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            fail(error, "Oda oluşturulamadı.")
            false
        }
    }

    suspend fun joinByCode(code: String): Boolean = mutex.withLock {
        beginBusy()
        try {
            val joined = api.joinByCode(code)
            val roomId = joined.id.takeIf { it.isNotBlank() }
                ?: throw CaliumRoomException.InvalidResponse("Oda kimliği boş.")
            openRoomLocked(roomId, inviteCode = code)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            fail(error, "Odaya katılınamadı.")
            false
        }
    }

    suspend fun openRoom(roomId: String, inviteCode: String? = null): Boolean = mutex.withLock {
        beginBusy()
        try {
            openRoomLocked(roomId, inviteCode)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            fail(error, "Oda açılamadı.")
            false
        }
    }

    private suspend fun openRoomLocked(roomId: String, inviteCode: String?): Boolean {
        val previousId = _state.value.room?.id
        stopSessionJobs()
        if (previousId != roomId) {
            guestState = CaliumRoomGuestState()
            hostState = CaliumRoomPlaybackState()
            _state.update { it.copy(messages = emptyList()) }
        }
        api.join(roomId, inviteCode)
        val detail = api.detail(roomId)
        val room = detail.room ?: throw CaliumRoomException.InvalidResponse("Oda bulunamadı.")
        val access = CaliumRoomAccess.fromWire(detail.access)
        if (access == CaliumRoomAccess.Ended || access == CaliumRoomAccess.NotFound) {
            throw CaliumRoomException.Http(410, "Oda kapandı.")
        }
        guestState = CaliumRoomGuest.onRoomSnapshot(guestState, room.episodeId, room.episodeName)
        val sample = samplePlayer()
        hostState = hostState.copy(
            episodeId = room.episodeId,
            episodeName = room.episodeName,
            positionSeconds = sample?.positionSeconds ?: hostState.positionSeconds,
            paused = sample?.paused ?: hostState.paused,
            rate = sample?.rate ?: hostState.rate,
        )
        _state.update {
            it.copy(
                room = room,
                isHost = detail.isHost,
                access = access,
                busy = false,
                error = null,
                errorDetail = null,
                connection = CaliumRoomConnection.Connecting,
                inviteUrl = null,
                chatSendFailed = false,
            )
        }
        startSocket()
        startTickers()
        return true
    }

    suspend fun leave() = mutex.withLock {
        val room = _state.value.room ?: return@withLock
        stopSessionJobs()
        runCatching { api.leave(room.id) }
        clearSession(removedRoomId = room.id)
    }

    suspend fun invite(friendId: String? = null, username: String? = null): CaliumRoomInvite? {
        val room = _state.value.room ?: return null
        _state.update { it.copy(busy = true, error = null, errorDetail = null) }
        return try {
            val invite = api.invite(room.id, friendId, username)
            _state.update {
                it.copy(
                    busy = false,
                    inviteUrl = invite?.inviteUrl,
                    notice = invite?.inviteUrl ?: invite?.username,
                )
            }
            invite
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            fail(error, "Davet gönderilemedi.")
            null
        }
    }

    /**
     * Sends one chat frame. The Calium server echoes the sender's own chat (chat has no
     * `exceptUserId`), so there is no optimistic bubble: the echo is the single message.
     * `chatSendFailed` carries a real local socket-send failure to the composer.
     */
    suspend fun sendChat(text: String): Boolean {
        val room = _state.value.room ?: return false
        val encoded = CaliumRoomCodec.encodeChat(room.id, text) ?: return false
        _state.update { it.copy(chatSendFailed = false) }
        val sent = runCatching { socket?.send(encoded) == true }.getOrDefault(false)
        if (!sent) _state.update { it.copy(chatSendFailed = true) }
        return sent
    }

    /**
     * Binds the player. Called from the player's own lifecycle (main thread on Android); a null
     * value detaches it and fences every effect that was still queued for it.
     */
    fun bindPlayer(player: CaliumRoomPlayer?) {
        this.player = player
        playerBinding++
        if (player != null) {
            hostState = hostState.copy(
                positionSeconds = player.positionSeconds,
                paused = player.paused,
                rate = player.rate,
            )
            if (_state.value.isHost) sendHostSyncNow()
        }
        startTickers()
    }

    /**
     * Call before tearing down and recreating the player after a transport drop. It records
     * the projected live position as the pending resume; the following [onPlayerReady]
     * consumes it. A plain socket reconnect does not need this: the host re-primes on the
     * join event and the 1.5 s guest ticker corrects against the last clock.
     */
    fun onPlayerReconnect() {
        if (_state.value.isHost) return
        guestState = CaliumRoomGuest.onReconnect(guestState, nowMs())
    }

    fun onPlayerReady() {
        val current = _state.value
        val room = current.room ?: return
        if (current.isHost) {
            // Main-thread player callback: sample synchronously so the snapshot keeps its order.
            val sample = sampleBoundPlayer()
            if (sample != null) {
                sendHostSync(sample)
            } else {
                hostState = hostState.copy(
                    episodeId = room.episodeId,
                    episodeName = room.episodeName,
                )
            }
            return
        }
        val ready = CaliumRoomGuest.onPlayerReady(guestState, nowMs())
        guestState = ready.state
        val fence = playerFence()
        scope.launch { applyEffects(ready.effects, fence) }
    }

    fun onLocalPlay() {
        publishHost(CaliumRoomAction.Play)
    }

    fun onLocalPause() {
        publishHost(CaliumRoomAction.Pause)
    }

    fun onLocalSeeked() {
        publishHost(CaliumRoomAction.Seek)
    }

    fun onLocalRateChanged() {
        publishHost(CaliumRoomAction.Rate)
    }

    fun onEpisodeChanged(episodeId: String, episodeName: String?) {
        val current = _state.value
        val room = current.room ?: return
        if (!current.isHost) return
        val control = ++hostControlSequence
        _state.update {
            it.copy(room = room.copy(episodeId = episodeId, episodeName = episodeName))
        }
        val epoch = sessionEpoch
        val attempt = currentAttempt
        val active = socket
        scope.launch {
            val sample = samplePlayer()
            // The room may have ended or been replaced while the player sample was in flight.
            if (epoch != sessionEpoch || control != hostControlSequence) return@launch
            hostState = hostState.copy(
                episodeId = episodeId,
                episodeName = episodeName,
                positionSeconds = 0.0,
                paused = sample?.paused ?: false,
                rate = sample?.rate ?: hostState.rate,
            )
            if (active == null) return@launch
            val snapshot = hostState
            for (intent in CaliumRoomHost.episodeChangeBurst(room.id, snapshot, nowMs())) {
                if (control != hostControlSequence) return@launch
                if (!sendHostIntent(intent, epoch, attempt, active)) return@launch
            }
        }
    }

    fun rejoin() {
        if (_state.value.room == null) return
        if (socketJob?.isActive == true) return
        _state.update { it.copy(connection = CaliumRoomConnection.Reconnecting) }
        startSocket()
    }

    internal suspend fun handleRaw(raw: String) =
        handleRaw(raw, socketGeneration, currentAttempt)

    internal suspend fun handleRaw(raw: String, generation: Int, attempt: Int) {
        when (val decoded = CaliumRoomCodec.decode(raw)) {
            is CaliumRoomDecodeResult.Frame -> handleFrame(decoded.frame, generation, attempt)
            is CaliumRoomDecodeResult.Malformed -> Unit
        }
    }

    internal suspend fun handleFrame(
        frame: CaliumRoomFrame,
        generation: Int = socketGeneration,
        attempt: Int = currentAttempt,
    ) {
        // A frame queued on an old socket or an earlier physical attempt must never drive
        // the current room or account, even when a reconnect reused the same loop.
        if (generation != socketGeneration || attempt != currentAttempt) return
        // Exact server field is `userId` (handlers.mjs sendHello); `Hello` arrives before
        // room.joined and must be captured even if the room state is not ready yet.
        if (frame is CaliumRoomFrame.Hello) {
            selfUserId = frame.userId
            return
        }
        val current = _state.value
        val room = current.room ?: return
        when (frame) {
            is CaliumRoomFrame.Joined -> {
                if (frame.roomId != room.id) return
                joinedAttempt = attempt
                joinedSocket = socket
                joinedRoomId = room.id
                val clearTransient = transientTransportError
                transientTransportError = false
                _state.update {
                    if (clearTransient) {
                        it.copy(
                            connection = CaliumRoomConnection.Connected,
                            error = null,
                            errorDetail = null,
                        )
                    } else {
                        it.copy(connection = CaliumRoomConnection.Connected)
                    }
                }
                // One authoritative snapshot for this joined connection; incremental
                // frames sent before this point are deliberately never replayed.
                if (current.isHost) sendHostSync()
                refreshMembers()
            }

            is CaliumRoomFrame.Member -> {
                if (frame.roomId != room.id) return
                val isJoin = frame.event == CaliumRoomMemberEvent.Join
                refreshMembers()
                if (isJoin && current.isHost) primeMember()
                if (!isJoin && frame.userId == room.hostId && !current.isHost) {
                    _events.emit(CaliumRoomEvent.HostLeft)
                }
            }

            is CaliumRoomFrame.Chat -> appendRemoteChat(frame)

            is CaliumRoomFrame.Playback -> if (!current.isHost) handleGuestPlayback(frame)

            is CaliumRoomFrame.Updated -> if (!current.isHost) handleRoomUpdate(frame)

            is CaliumRoomFrame.Kicked -> {
                if (frame.roomId != room.id) return
                stopSessionJobs()
                clearSession(removedRoomId = room.id)
                _events.emit(CaliumRoomEvent.Kicked)
            }

            is CaliumRoomFrame.Closed -> {
                if (frame.roomId != room.id) return
                stopSessionJobs()
                clearSession(removedRoomId = room.id)
                _events.emit(CaliumRoomEvent.Closed)
            }

            is CaliumRoomFrame.Error -> {
                if (frame.code != "not_host") {
                    transientTransportError = false
                    _state.update {
                        it.copy(
                            error = CaliumRoomError.Unknown,
                            errorDetail = frame.message.takeIf { message -> message.isNotBlank() },
                        )
                    }
                }
            }

            else -> Unit
        }
    }

    private suspend fun handleGuestPlayback(frame: CaliumRoomFrame.Playback) {
        val room = _state.value.room ?: return
        // This runs on the socket dispatcher; the player is sampled on its own (main) lane.
        val sample = samplePlayer()
        val localPosition = sample?.positionSeconds
            ?: guestState.clock?.let { CaliumRoomGuest.expectedPositionSeconds(it, nowMs()) }
            ?: 0.0
        val result = CaliumRoomGuest.apply(
            state = guestState,
            intent = frame.toPlaybackIntent(),
            nowMs = nowMs(),
            localPositionSeconds = localPosition,
            roomId = room.id,
            hostId = room.hostId,
            localPaused = sample?.paused ?: guestState.paused,
            localRate = sample?.rate ?: guestState.rate,
        )
        guestState = result.state
        applyEffects(result.effects, sample?.fence ?: playerFence())
    }

    private suspend fun handleRoomUpdate(frame: CaliumRoomFrame.Updated) {
        val room = _state.value.room ?: return
        val result = CaliumRoomGuest.applyUpdate(guestState, frame, nowMs(), room.id)
        guestState = result.state
        if (result.ignored != null) return
        _state.update {
            it.copy(
                room = room.copy(
                    episodeId = frame.episodeId,
                    episodeName = frame.episodeName,
                ),
            )
        }
        applyEffects(result.effects, playerFence())
    }

    private suspend fun refreshMembers() {
        val room = _state.value.room ?: return
        runCatching { api.detail(room.id) }.onSuccess { detail ->
            val updated = detail.room ?: return@onSuccess
            _state.update {
                it.copy(
                    room = updated,
                    isHost = detail.isHost,
                    access = CaliumRoomAccess.fromWire(detail.access),
                )
            }
        }
    }

    private suspend fun appendRemoteChat(frame: CaliumRoomFrame.Chat) {
        if (frame.roomId != _state.value.room?.id) return
        val id = "${frame.tsMs}:${frame.userId}:${frame.text}"
        if (_state.value.messages.any { it.id == id }) return
        _state.update {
            it.copy(
                messages = it.messages + CaliumRoomChat(
                    id = id,
                    userId = frame.userId,
                    text = frame.text,
                    sentAtMs = frame.tsMs,
                    mine = frame.userId == selfUserId,
                ),
            )
        }
    }

    /** Host transport callback (main thread); samples synchronously so frames keep their order. */
    private fun publishHost(action: CaliumRoomAction) {
        val current = _state.value
        val room = current.room ?: return
        if (!current.isHost) return
        val sample = sampleBoundPlayer() ?: return
        val control = ++hostControlSequence
        val epoch = sessionEpoch
        val attempt = currentAttempt
        val active = socket ?: return
        if (!canPublishHost(epoch, room.id, attempt, active)) return
        val snapshot = hostState.copy(
            episodeId = room.episodeId,
            episodeName = room.episodeName,
            positionSeconds = sample.positionSeconds,
            paused = sample.paused,
            rate = sample.rate,
        )
        hostState = snapshot
        val intent = when (action) {
            CaliumRoomAction.Play -> CaliumRoomHost.play(room.id, snapshot, nowMs())
            CaliumRoomAction.Pause -> CaliumRoomHost.pause(room.id, snapshot, nowMs())
            CaliumRoomAction.Seek -> CaliumRoomHost.seek(room.id, snapshot, nowMs())
            CaliumRoomAction.Sync -> CaliumRoomHost.sync(room.id, snapshot, nowMs())
            CaliumRoomAction.Rate -> CaliumRoomHost.rate(room.id, snapshot, nowMs())
            CaliumRoomAction.EpisodeChange -> CaliumRoomHost.episodeChange(room.id, snapshot, nowMs())
        }
        scope.launch {
            if (control != hostControlSequence) return@launch
            sendHostIntent(intent, epoch, attempt, active)
        }
    }

    /** Socket/ticker path: sample the host player on its own lane, then send off-main. */
    private suspend fun sendHostSync() {
        val sample = samplePlayer() ?: return
        sendHostSync(sample)
    }

    /** Main-thread player callback path: read inline so the frame order is unchanged. */
    private fun sendHostSyncNow() {
        val sample = sampleBoundPlayer() ?: return
        sendHostSync(sample)
    }

    private fun sendHostSync(sample: CaliumPlayerSample) {
        val room = _state.value.room ?: return
        if (sample.fence != playerFence()) return
        val epoch = sessionEpoch
        val attempt = currentAttempt
        val active = socket ?: return
        if (!canPublishHost(epoch, room.id, attempt, active)) return
        val snapshot = hostState.copy(
            episodeId = room.episodeId,
            episodeName = room.episodeName,
            positionSeconds = sample.positionSeconds,
            paused = sample.paused,
            rate = sample.rate,
        )
        hostState = snapshot
        // Build the stamp with the sampled position, so a late coroutine cannot send an
        // old position with a fresh sentAt.
        val intent = CaliumRoomHost.sync(room.id, snapshot, nowMs())
        scope.launch { sendHostIntent(intent, epoch, attempt, active) }
    }

    private suspend fun primeMember() {
        val room = _state.value.room ?: return
        val epoch = sessionEpoch
        val attempt = currentAttempt
        val active = socket ?: return
        if (!canPublishHost(epoch, room.id, attempt, active)) return
        val sample = samplePlayer() ?: return
        if (sample.fence != playerFence()) return
        val control = hostControlSequence
        val snapshot = hostState.copy(
            episodeId = room.episodeId,
            episodeName = room.episodeName,
            positionSeconds = sample.positionSeconds,
            paused = sample.paused,
            rate = sample.rate,
        )
        hostState = snapshot
        val burst = CaliumRoomHost.memberJoinBurst(room.id, snapshot, nowMs())
        primeJob?.cancel()
        primeJob = scope.launch {
            for (scheduled in burst) {
                delay(scheduled.delayMs)
                // An explicit control after the member join is newer authority; the burst
                // must not replay its older pause/play or episode state over it.
                if (control != hostControlSequence) return@launch
                if (!sendHostIntent(scheduled.intent, epoch, attempt, active)) return@launch
            }
        }
    }

    /**
     * True only while this session, room and exact physical connection may publish host
     * playback.
     *
     * The server silently drops `room.playback` until the socket has joined, so a frame
     * built before `room.joined` is not just early, it is lost. The joined connection plus
     * the player sample are therefore prerequisites, not an optimisation.
     */
    private fun canPublishHost(
        epoch: Int,
        roomId: String,
        attempt: Int,
        expectedSocket: CaliumRoomSocket,
    ): Boolean {
        if (epoch != sessionEpoch) return false
        val current = _state.value
        return current.isHost &&
            current.room?.id == roomId &&
            player != null &&
            joinedRoomId == roomId &&
            joinedAttempt == attempt &&
            attempt == currentAttempt &&
            joinedSocket === expectedSocket &&
            socket === expectedSocket
    }

    /**
     * Host-only playback send. The caller's exact socket is captured at build time and
     * used for the write; a replacement connection can therefore be the target of a
     * *later* frame, never of this one.
     */
    private suspend fun sendHostIntent(
        intent: CaliumRoomPlaybackIntent,
        epoch: Int,
        attempt: Int,
        expectedSocket: CaliumRoomSocket,
    ): Boolean {
        if (!canPublishHost(epoch, intent.roomId, attempt, expectedSocket)) return false
        val raw = intent.encode() ?: return false
        return try {
            expectedSocket.send(raw)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            // The socket loop owns transport error state and reconnect; one failed host
            // frame must not be reported as a room/operation error or fake a success.
            false
        }
    }

    private fun playerFence(): CaliumPlayerFence =
        CaliumPlayerFence(binding = playerBinding, session = sessionEpoch)

    /**
     * Reads the bound player on [playerDispatcher]. The guest ticker and socket frames run on
     * [scope]'s Default dispatcher, so even a read has to hop: Media3 exposes its state from the
     * main thread and holds its own lock. Returns null when no player is bound.
     */
    private suspend fun samplePlayer(): CaliumPlayerSample? = withContext(playerDispatcher) {
        val bound = player ?: return@withContext null
        CaliumPlayerSample(
            fence = playerFence(),
            positionSeconds = bound.positionSeconds,
            paused = bound.paused,
            rate = bound.rate,
        )
    }

    /**
     * Inline sample for the player's own callbacks ([bindPlayer], [publishHost],
     * [onPlayerReady]): those already run on [playerDispatcher], and keeping the read synchronous
     * preserves the frame order the room host expects.
     */
    private fun sampleBoundPlayer(): CaliumPlayerSample? {
        val bound = player ?: return null
        return CaliumPlayerSample(
            fence = playerFence(),
            positionSeconds = bound.positionSeconds,
            paused = bound.paused,
            rate = bound.rate,
        )
    }

    /**
     * Applies guest/host effects on [playerDispatcher]. [fence] was captured with the sample that
     * built these effects, so a seek/play/pause queued before an unbind or a room/account swap is
     * dropped instead of reaching a detached player. Room state and event effects only need the
     * session fence: they belong to the room, not to one player binding.
     */
    private suspend fun applyEffects(effects: List<CaliumRoomEffect>, fence: CaliumPlayerFence) {
        if (effects.isEmpty()) return
        withContext(playerDispatcher) {
            if (fence.session != sessionEpoch) return@withContext
            val bound = player.takeIf { fence.binding == playerBinding }
            for (effect in effects) {
                when (effect) {
                    is CaliumRoomEffect.SeekTo -> bound?.seekTo(effect.positionSeconds)
                    CaliumRoomEffect.Play -> bound?.play()
                    CaliumRoomEffect.Pause -> bound?.pause()
                    is CaliumRoomEffect.SetRate -> bound?.setRate(effect.rate)
                    is CaliumRoomEffect.SwitchEpisode -> {
                        _state.update {
                            it.copy(
                                room = it.room?.copy(
                                    episodeId = effect.episodeId,
                                    episodeName = effect.episodeName,
                                ),
                            )
                        }
                        _events.tryEmit(
                            CaliumRoomEvent.SwitchEpisode(effect.episodeId, effect.episodeName),
                        )
                    }

                    CaliumRoomEffect.PrepareForPlayerReload -> {
                        _events.tryEmit(CaliumRoomEvent.PrepareForPlayerReload)
                    }
                }
            }
        }
    }

    private fun startSocket() {
        socketJob?.cancel()
        if (!connectSockets) return
        val generation = ++socketGeneration
        socketJob = scope.launch {
            var retry = 0
            while (isActive && socketGeneration == generation) {
                val room = _state.value.room ?: break
                var physicalAttempt = -1
                var next: CaliumRoomSocket? = null
                try {
                    physicalAttempt = ++connectionAttempt
                    currentAttempt = physicalAttempt
                    joinedAttempt = -1
                    joinedSocket = null
                    joinedRoomId = null
                    val connected = gateway.connect()
                    next = connected
                    socket = connected
                    _state.update {
                        it.copy(
                            connection = if (retry == 0) {
                                CaliumRoomConnection.Connecting
                            } else {
                                CaliumRoomConnection.Reconnecting
                            },
                        )
                    }
                    if (!connected.send(CaliumRoomCodec.encodeJoin(room.id))) {
                        throw CaliumRoomException.Network("Oda soketi kapalı.")
                    }
                    connected.frames.collect { raw ->
                        if (socketGeneration == generation &&
                            currentAttempt == physicalAttempt &&
                            socket === connected
                        ) {
                            handleRaw(raw, generation, physicalAttempt)
                        }
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Throwable) {
                    if (socketGeneration != generation) break
                    if (error.isUnauthenticatedTransport()) {
                        transientTransportError = false
                        _state.update {
                            it.copy(
                                connection = CaliumRoomConnection.Idle,
                                error = CaliumRoomError.Unauthorized,
                                errorDetail = error.message,
                            )
                        }
                        break
                    }
                    val current = _state.value
                    if (current.room != null &&
                        (current.error == null || transientTransportError)
                    ) {
                        // A resolved reconnect (`room.joined`) clears this; genuine auth,
                        // operation and server-frame errors never set the flag and are not
                        // replaced by a later transport drop.
                        transientTransportError = true
                        _state.update {
                            it.copy(
                                error = CaliumRoomError.Network,
                                errorDetail = error.message?.takeIf { message -> message.isNotBlank() },
                            )
                        }
                    }
                } finally {
                    if (joinedAttempt == physicalAttempt) {
                        joinedAttempt = -1
                        joinedSocket = null
                        joinedRoomId = null
                    }
                    if (currentAttempt == physicalAttempt) currentAttempt = -1
                    if (socket === next) socket = null
                }
                if (socketGeneration != generation || _state.value.room == null) break
                _state.update { it.copy(connection = CaliumRoomConnection.Reconnecting) }
                retry++
                delay(reconnectDelayMs(retry))
            }
        }
    }

    private fun startTickers() {
        tickerJob?.cancel()
        hostSyncJob?.cancel()
        val room = _state.value.room ?: return
        if (_state.value.isHost) {
            hostSyncJob = scope.launch {
                while (isActive && _state.value.room?.id == room.id && _state.value.isHost) {
                    delay(CaliumRoomTimings.HOST_SYNC_INTERVAL_MS)
                    sendHostSync()
                }
            }
        } else {
            tickerJob = scope.launch {
                while (isActive && _state.value.room?.id == room.id && !_state.value.isHost) {
                    delay(CaliumRoomTimings.GUEST_TICK_MS)
                    val sample = samplePlayer() ?: continue
                    applyEffects(
                        CaliumRoomGuest.tick(
                            state = guestState,
                            nowMs = nowMs(),
                            localPositionSeconds = sample.positionSeconds,
                            localPaused = sample.paused,
                        ),
                        sample.fence,
                    )
                }
            }
        }
    }

    private fun stopSessionJobs() {
        sessionEpoch++
        currentAttempt = -1
        joinedAttempt = -1
        joinedSocket = null
        joinedRoomId = null
        socketGeneration++
        socketJob?.cancel()
        socketJob = null
        val current = socket
        socket = null
        if (current != null) scope.launch { runCatching { current.close() } }
        tickerJob?.cancel()
        tickerJob = null
        hostSyncJob?.cancel()
        hostSyncJob = null
        primeJob?.cancel()
        primeJob = null
    }

    private fun clearSession(removedRoomId: String? = null) {
        _state.update {
            CaliumRoomUiState(
                rooms = if (removedRoomId == null) {
                    it.rooms
                } else {
                    it.rooms.filterNot { room -> room.id == removedRoomId }
                },
                publicRooms = if (removedRoomId == null) {
                    it.publicRooms
                } else {
                    it.publicRooms.filterNot { room -> room.id == removedRoomId }
                },
            )
        }
        guestState = CaliumRoomGuestState()
        hostState = CaliumRoomPlaybackState()
        selfUserId = null
        transientTransportError = false
    }

    private fun beginBusy() {
        transientTransportError = false
        _state.update { it.copy(busy = true, error = null, errorDetail = null, notice = null) }
    }

    private fun fail(error: Throwable, fallback: String) {
        transientTransportError = false
        _state.update {
            it.copy(
                busy = false,
                error = error.toCaliumRoomError(),
                errorDetail = error.toCaliumRoomDetail(fallback),
            )
        }
    }
}

/**
 * The transport lane signals a missing/rejected WS session with an
 * `*Unauthenticated*` exception. The gateway seam deliberately does not depend on
 * `core/calium`, so identify it by type name and stop the reconnect loop instead of
 * retrying forever.
 */
private fun Throwable.isUnauthenticatedTransport(): Boolean =
    this::class.simpleName?.contains("Unauthenticated", ignoreCase = true) == true
