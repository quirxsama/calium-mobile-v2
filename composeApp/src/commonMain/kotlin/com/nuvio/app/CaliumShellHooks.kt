package com.nuvio.app

import androidx.compose.runtime.Composable
import com.nuvio.app.core.calium.CaliumRuntime
import com.nuvio.app.core.calium.CaliumRuntimeHolder
import com.nuvio.app.features.caliumcontent.CaliumAnimeDetail
import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumcontent.CaliumEpisode
import com.nuvio.app.features.caliumsocial.CaliumDataRoomQuery
import com.nuvio.app.features.caliumsocial.CaliumHttp
import com.nuvio.app.features.caliumsocial.CaliumRoomApi
import com.nuvio.app.features.caliumsocial.CaliumRoomEvent
import com.nuvio.app.features.caliumsocial.CaliumRoomPlayer
import com.nuvio.app.features.caliumsocial.CaliumRoomRepository
import com.nuvio.app.features.caliumsocial.CaliumSocialApi
import com.nuvio.app.features.caliumsocial.CaliumSocialRepository
import com.nuvio.app.features.player.PlayerRoomControl
import com.nuvio.app.features.player.PlayerRoomEvent
import com.nuvio.app.features.player.PlayerRoomSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Seams for the Calium shell.
 *
 * `sessionGate` is only rendered when [CaliumShellPolicy.guestBrowsingEnabled] is turned off;
 * with guest browsing on, the Calium account surface lives in Settings. Social and room
 * navigation use explicit callbacks through `AppShellComponents`/`SettingsScreen` and direct
 * `NuvioNavigator` routes instead of mutable hooks; the player room session is owned by
 * [CaliumSocialSessionHolder].
 *
 * Wiring points are documented in `docs/calium-shell-handoff.md`.
 */
internal object CaliumShellHooks {
    /** Calium session gate rendered instead of the upstream auth screen. Null renders the account screen. */
    var sessionGate: (@Composable () -> Unit)? = null
}

/**
 * A validated `calium://room/<code>` invite retained for the current navigation/session.
 *
 * A guest that cold-starts from an invite stores the code here, is sent to the existing Account
 * settings surface to sign in, and the shell opens the room once the Calium session is ready.
 * Nothing is persisted; the value dies with the process, an explicit clear, or the guest leaving
 * the account surface without signing in.
 */
internal object CaliumRoomInviteStore {
    private var pendingCode: String? = null

    fun remember(code: String) {
        pendingCode = code.trim().takeIf { it.isNotEmpty() }
    }

    fun peek(): String? = pendingCode

    fun clear() {
        pendingCode = null
    }
}

/**
 * A guest tapped the Social tab's sign-in affordance.
 *
 * The guest is sent to the existing Account settings surface. If they sign in, the shell returns
 * to the Social tab once the session is ready; leaving the account surface without a session is an
 * explicit dismissal. Process-wide and in-memory only, because the account surface is hosted by a
 * different composition on iOS (one Compose host per native tab).
 */
internal object CaliumSocialSignInStore {
    private val state = kotlinx.coroutines.flow.MutableStateFlow(false)
    val pending: kotlinx.coroutines.flow.StateFlow<Boolean> = state

    fun request() {
        state.value = true
    }

    fun clear() {
        state.value = false
    }
}

/**
 * Cross-host Social hub request: reselect and a signed-in `calium://social` both mean "Activity
 * segment, list at the top". The Social hub is composed by its own native tab host on iOS, so a
 * local counter in the runtime-owning host could never reach it.
 */
internal object CaliumSocialHubRequests {
    private val state = kotlinx.coroutines.flow.MutableStateFlow(0)
    val scrollToTopRequests: kotlinx.coroutines.flow.StateFlow<Int> = state

    fun requestScrollToTop() {
        state.value = state.value + 1
    }
}

/** Room and social repositories that share one Calium session and transport. */
internal class CaliumSocialSession internal constructor(
    val rooms: CaliumRoomRepository,
    val social: CaliumSocialRepository,
)

/**
 * Authority to attach one room player session to one stream launch.
 *
 * The room's Watch action creates a `StreamLaunch`, so its id is the only thing an ordinary
 * playback of the same episode can never share. The grant also pins the signed-in account and the
 * room, which makes it die with a room end, a re-join into another room, or an account change.
 */
internal data class CaliumRoomPlaybackGrant(
    val launchId: Long,
    val roomId: String,
    val accountKey: String,
    val videoId: String,
)

/** Pure grant store so the route/account/room rules stay testable away from the runtime holder. */
internal class CaliumRoomPlaybackGrants {
    @Volatile
    private var grant: CaliumRoomPlaybackGrant? = null

    /** Records the grant only for a launch that belongs to the currently joined room. */
    fun prepare(
        launchId: Long,
        roomId: String?,
        accountKey: String?,
        videoId: String?,
        currentRoomId: String?,
    ): Boolean {
        val room = roomId.normalizedKey() ?: return false
        val account = accountKey.normalizedKey() ?: return false
        val video = videoId.normalizedKey() ?: return false
        if (currentRoomId.normalizedKey() != room) return false
        grant = CaliumRoomPlaybackGrant(
            launchId = launchId,
            roomId = room,
            accountKey = account,
            videoId = video,
        )
        return true
    }

    /** Returns the grant only for its own launch, video, account and still-joined room. */
    fun validGrant(
        launchId: Long,
        videoId: String?,
        accountKey: String?,
        currentRoomId: String?,
    ): CaliumRoomPlaybackGrant? {
        val current = grant ?: return null
        if (current.launchId != launchId) return null
        if (current.videoId != videoId.normalizedKey()) return null
        if (current.accountKey != accountKey.normalizedKey()) return null
        if (current.roomId != currentRoomId.normalizedKey()) return null
        return current
    }

    fun clear() {
        grant = null
    }

    private fun String?.normalizedKey(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * Process-wide owner of the Calium room/social session.
 *
 * One session is shared by every composition that can show a room or the social surface:
 * Android's single `MainAppContent` and iOS' per-route `MainAppContent` hosts. It is created for
 * the signed-in account generation and replaced when that identity changes, leaving the previous
 * room first. Guests never get a session, and losing the account clears it.
 */
internal object CaliumSocialSessionHolder {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var accountKey: String? = null
    private var runtime: CaliumRuntime? = null
    private var session: CaliumSocialSession? = null
    private val playbackGrants = CaliumRoomPlaybackGrants()
    private var roomLifetimeJob: Job? = null

    /**
     * Launch id last armed by the room's Watch action. It outlives the grant on purpose: the shell
     * still has to recognise a chooser/player started from the room after the room has ended.
     */
    @Volatile
    private var armedLaunchId: Long? = null

    /** Returns the session for [accountKey], creating it once and reusing it across routes. */
    fun sessionFor(accountKey: String): CaliumSocialSession? {
        val key = accountKey.trim().takeIf { it.isNotEmpty() } ?: return null
        val currentRuntime = CaliumRuntimeHolder.current ?: return null
        if (this.accountKey == key && this.runtime === currentRuntime && session != null) {
            return session
        }
        leaveCurrent()
        val gateway = currentRuntime.createSocialGateway()
        val http = CaliumHttp(gateway)
        val roomQuery = CaliumDataRoomQuery(currentRuntime.data)
        val rooms = CaliumRoomRepository(
            api = CaliumRoomApi(http, roomQuery),
            gateway = gateway,
            scope = scope,
        )
        return CaliumSocialSession(
            rooms = rooms,
            social = CaliumSocialRepository(CaliumSocialApi(http, roomQuery)),
        ).also { created ->
            this.accountKey = key
            this.runtime = currentRuntime
            session = created
            observeRoomLifetime(created)
        }
    }

    /**
     * Grants room authority to the stream launch the room's Watch action just created.
     *
     * Returns false when there is no signed-in session or the room is no longer the joined one;
     * the caller then launches ordinary playback without room control.
     */
    fun preparePlayback(launchId: Long, roomId: String?, videoId: String): Boolean {
        val current = session ?: return false
        val prepared = playbackGrants.prepare(
            launchId = launchId,
            roomId = roomId,
            accountKey = accountKey,
            videoId = videoId,
            currentRoomId = current.rooms.currentRoomId(),
        )
        if (prepared) armedLaunchId = launchId
        return prepared
    }

    /** Whether [launchId] is the stream launch the room armed, regardless of the room's lifetime. */
    fun isRoomPlaybackLaunch(launchId: Long): Boolean = armedLaunchId == launchId

    /**
     * Returns the room player session only for the exact launch [preparePlayback] armed, while the
     * same account is still in the same room. Nothing is consumed here: the chooser, a cached
     * stream retry and a player reload all read the same launch, which is what lets one room
     * playback survive those steps without leaking into any other playback.
     *
     * Each call mints a session bound to the granted room id. A retained player therefore keeps a
     * fixed room identity and can never re-acquire authority in a room joined later.
     */
    fun playerSessionFor(launchId: Long, videoId: String?): PlayerRoomSession? {
        val current = session ?: return null
        val grant = playbackGrants.validGrant(
            launchId = launchId,
            videoId = videoId,
            accountKey = accountKey,
            currentRoomId = current.rooms.currentRoomId(),
        ) ?: return null
        return CaliumRoomPlayerSession(
            rooms = current.rooms,
            scope = scope,
            roomId = grant.roomId,
        )
    }

    /** Leaves and drops the current room; a no-op for guests with no session. */
    fun leaveCurrent() {
        playbackGrants.clear()
        armedLaunchId = null
        roomLifetimeJob?.cancel()
        roomLifetimeJob = null
        CaliumEpisodeIds.clear()
        val current = session ?: return
        session = null
        accountKey = null
        runtime = null
        scope.launch { runCatching { current.rooms.leave() } }
    }

    /**
     * Drops the playback grant as soon as the repository has no room left (closed, kicked or
     * locally left). The session itself survives for the room lobby.
     */
    private fun observeRoomLifetime(created: CaliumSocialSession) {
        roomLifetimeJob?.cancel()
        roomLifetimeJob = scope.launch {
            created.rooms.state.collect { state ->
                if (state.room == null) playbackGrants.clear()
            }
        }
    }
}

/**
 * Playback authority while a room is joined.
 *
 * @param owningRoomId room this session was granted for. The player may only publish while the
 *   repository still holds exactly this room; a room joined later belongs to a different session.
 */
internal fun canControlRoomPlayback(
    owningRoomId: String,
    currentRoomId: String?,
    isHost: Boolean,
): Boolean = if (currentRoomId == owningRoomId) isHost else true

/**
 * Whether repository events still belong to the [owningRoomId] session lane.
 *
 * A null room is the terminal lane (closed/kicked/left) and must reach the attached player; any
 * other room id is a different room and must never drive this player.
 */
internal fun isRoomSessionLane(
    owningRoomId: String,
    currentRoomId: String?,
): Boolean = currentRoomId == null || currentRoomId == owningRoomId

/**
 * Adapts the shared [CaliumRoomRepository] to the player's [PlayerRoomSession] carrier.
 *
 * The repository speaks raw Calium episode ids; the player speaks canonical
 * `calium:<anime>:<season>:<episode>` ids. Both directions resolve through the same Calium content
 * detail, and host episode changes are sent back to the room with the raw id the Calium web client
 * uses, falling back to the canonical id only when the detail cannot be resolved.
 *
 * The instance is bound to one room id. Once that room is gone, [canControlPlayback] releases
 * transport to local controls and every publish path becomes a no-op, so a retained session can
 * never send play/pause/seek/episode changes into a room the member joined later.
 */
internal class CaliumRoomPlayerSession(
    private val rooms: CaliumRoomRepository,
    private val scope: CoroutineScope,
    private val roomId: String,
) : PlayerRoomSession {
    private val currentRoomId: String?
        get() = rooms.currentRoomId()

    /** True only while the repository still holds the room this session was granted for. */
    private val ownsRoom: Boolean
        get() = currentRoomId == roomId

    private var bound = false

    /**
     * Host-only while this same room is joined. Once the room is gone (closed, kicked, left) or
     * the repository moved to another room, authority is gone and the player falls back to
     * ordinary local controls instead of freezing them.
     */
    override val canControlPlayback: Boolean
        get() = canControlRoomPlayback(
            owningRoomId = roomId,
            currentRoomId = currentRoomId,
            isHost = rooms.state.value.isHost,
        )

    override fun bind(control: PlayerRoomControl) {
        // A dead or replaced room must not take a player binding from this session.
        if (!ownsRoom) return
        bound = true
        rooms.bindPlayer(CaliumRoomControlPlayer(control))
    }

    override fun unbind() {
        if (!bound) return
        bound = false
        // Drop our stale binding only while no other room owns the repository; never clear the
        // binding of a room this session does not own.
        if (isRoomSessionLane(roomId, currentRoomId)) {
            rooms.bindPlayer(null)
        }
    }

    override val events: Flow<PlayerRoomEvent> = rooms.events
        .filter { isRoomSessionLane(roomId, rooms.currentRoomId()) }
        .map { event ->
            when (event) {
                is CaliumRoomEvent.SwitchEpisode -> PlayerRoomEvent.SwitchEpisode(
                    episodeId = CaliumEpisodeIds.canonicalVideoId(
                        roomAnimeId = rooms.state.value.room?.animeId,
                        rawEpisodeId = event.episodeId,
                    ) ?: event.episodeId,
                    episodeName = event.episodeName,
                )

                CaliumRoomEvent.PrepareForPlayerReload -> PlayerRoomEvent.PrepareForPlayerReload
                CaliumRoomEvent.Kicked -> PlayerRoomEvent.Kicked
                CaliumRoomEvent.Closed -> PlayerRoomEvent.Closed
                CaliumRoomEvent.HostLeft -> PlayerRoomEvent.HostLeft
            }
        }

    override fun onLocalPlay() {
        if (ownsRoom) rooms.onLocalPlay()
    }

    override fun onLocalPause() {
        if (ownsRoom) rooms.onLocalPause()
    }

    override fun onLocalSeeked() {
        if (ownsRoom) rooms.onLocalSeeked()
    }

    override fun onLocalRateChanged() {
        if (ownsRoom) rooms.onLocalRateChanged()
    }

    override fun onEpisodeChanged(episodeId: String, episodeName: String?) {
        if (!ownsRoom) return
        scope.launch {
            // Re-check after suspension: the room may have ended or changed while resolving.
            if (!ownsRoom) return@launch
            val animeId = rooms.state.value.room?.animeId ?: return@launch
            val rawEpisodeId = CaliumEpisodeIds.rawEpisodeId(
                roomAnimeId = animeId,
                canonicalVideoId = episodeId,
            ) ?: episodeId
            if (!ownsRoom) return@launch
            rooms.onEpisodeChanged(rawEpisodeId, episodeName)
        }
    }

    override fun onPlayerReady() {
        if (ownsRoom) rooms.onPlayerReady()
    }

    override fun onPlayerReconnect() {
        if (ownsRoom) rooms.onPlayerReconnect()
    }
}

private class CaliumRoomControlPlayer(
    private val control: PlayerRoomControl,
) : CaliumRoomPlayer {
    override val positionSeconds: Double
        get() = control.positionSeconds

    override val paused: Boolean
        get() = control.paused

    override val rate: Double
        get() = control.rate

    override fun seekTo(positionSeconds: Double) = control.seekTo(positionSeconds)

    override fun play() = control.play()

    override fun pause() = control.pause()

    override fun setRate(rate: Double) = control.setRate(rate)
}

/**
 * Raw Calium (Anizium) episode id ⇄ canonical `calium:<anime>:<season>:<episode>` video id.
 *
 * Room payloads and `/ws` `episode-change` frames carry the raw backend episode id, because that
 * is what the Calium web client stores and sends. The player's stable identity is the canonical
 * id built by [CaliumContentIds]. Detail responses are cached per content id and cleared whenever
 * the room session is dropped.
 */
internal object CaliumEpisodeIds {
    @Volatile
    private var details: Map<String, CaliumAnimeDetail> = emptyMap()

    suspend fun canonicalVideoId(roomAnimeId: String?, rawEpisodeId: String): String? {
        val raw = rawEpisodeId.trim().takeIf { it.isNotEmpty() } ?: return null
        if (CaliumContentIds.isCaliumId(raw)) return raw
        val contentId = contentIdFor(roomAnimeId) ?: return null
        val detail = detailFor(contentId) ?: return null
        val (season, episode) = findEpisode(detail, raw) ?: return null
        return CaliumContentIds.episodeVideoId(contentId, season, episode)
    }

    suspend fun rawEpisodeId(roomAnimeId: String?, canonicalVideoId: String): String? {
        val contentId = contentIdFor(roomAnimeId) ?: return null
        val ref = CaliumContentIds.resolvePlayback(
            videoId = canonicalVideoId,
            parentMetaId = contentId,
            season = null,
            episode = null,
        ) ?: return null
        val detail = detailFor(ref.contentId) ?: return null
        return findEpisodeByNumber(detail, ref.season, ref.episode)?.id
    }

    fun clear() {
        details = emptyMap()
    }

    private fun contentIdFor(rawRoomAnimeId: String?): String? {
        val value = rawRoomAnimeId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val animeId = CaliumContentIds.animeId(value) ?: value
        return CaliumContentIds.contentId(animeId)
    }

    private suspend fun detailFor(contentId: String): CaliumAnimeDetail? {
        details[contentId]?.let { return it }
        val detail = runCatching {
            CaliumContentProvider.source?.details(contentId)
        }.getOrNull() ?: return null
        details = details + (contentId to detail)
        return detail
    }

    private fun findEpisode(detail: CaliumAnimeDetail, rawEpisodeId: String): Pair<Int, Int>? {
        detail.seasons.forEachIndexed { seasonIndex, season ->
            val seasonNumber = season.number?.takeIf { it > 0 } ?: (seasonIndex + 1)
            season.episodes.forEachIndexed { episodeIndex, episode ->
                if (episode.id == rawEpisodeId) {
                    val episodeNumber = episode.number?.takeIf { it > 0 } ?: (episodeIndex + 1)
                    return seasonNumber to episodeNumber
                }
            }
        }
        return null
    }

    private fun findEpisodeByNumber(
        detail: CaliumAnimeDetail,
        seasonNumber: Int,
        episodeNumber: Int,
    ): CaliumEpisode? {
        detail.seasons.forEachIndexed { seasonIndex, season ->
            val number = season.number?.takeIf { it > 0 } ?: (seasonIndex + 1)
            if (number != seasonNumber) return@forEachIndexed
            season.episodes.forEachIndexed { episodeIndex, episode ->
                val episodeNo = episode.number?.takeIf { it > 0 } ?: (episodeIndex + 1)
                if (episodeNo == episodeNumber) return episode
            }
        }
        return null
    }
}
