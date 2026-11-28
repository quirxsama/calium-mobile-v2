# Calium watch rooms — integration handoff

Lane scope: `features/party/**`, `features/caliumsocial/**`, targeted social tests. No app
shell, settings, auth, `core/calium`, player or catalog edits; no Gradle run, commit, push,
delegation or metered call in this pass.

## What is integrated

| Area | Files |
|---|---|
| `/ws` codec, limits, host/guest reconciliation | `CaliumRoomCodec.kt`, `CaliumRoomPlaybackSync.kt` |
| Room/social wire models | `CaliumRoomModels.kt` |
| Single transport seam | `CaliumRoomGateway.kt` (HTTP + WS) |
| REST client | `CaliumRoomApi.kt`, `CaliumHttp.kt`, `CaliumSocialApi.kt` |
| State/session | `CaliumRoomRepository.kt`, `CaliumSocialRepository.kt` |
| Player boundary | `CaliumRoomPlayer.kt` |
| Party UI reuse | `features/party/CaliumRoomScreen.kt`, `features/party/CaliumSocialScreen.kt`, `features/party/CaliumSocialEntry.kt`; `MessageRow` gained an optional retry callback |
| Localization | `composeResources/values/calium_social.xml`, `values-tr/calium_social.xml` |

Tests: `CaliumRoomContractTest` (50), `CaliumRoomRepositoryTest` (11),
`CaliumSocialRepositoryTest` (8).

## 1. Transport seam (already implemented by the transport lane)

Gate 0 landed `core/calium` while this lane was in flight, including
`CaliumSocialGatewayAdapter` — the single implementation of this seam over the shared
`CaliumDataClient` and cookie-only `/ws` client. Do **not** add another HTTP client or
token path.

```kotlin
internal interface CaliumRoomGateway {
    suspend fun request(
        method: CaliumRoomHttpMethod,   // Get, Post, Patch, Delete
        path: String,                   // starts with /api/...; gateway prefixes the origin
        body: String? = null,
    ): CaliumRoomHttpResponse           // status + body for every HTTP response

    suspend fun connect(): CaliumRoomSocket
}

internal interface CaliumRoomSocket {
    val frames: Flow<String>            // raw text frames until close/failure
    suspend fun send(raw: String): Boolean
    suspend fun close()
}
```

The transport guarantees origin, bearer, cookie, `Origin`/`Referer`, bounded bodies and
the `/ws` handshake. The repository still owns room-level re-join/reconnect, because a
reconnect must send `room.join` again.

Composition (same module):

```kotlin
val runtime = CaliumRuntimeHolder.current ?: return   // shell already calls install*
val gateway = runtime.createSocialGateway()            // CaliumSocialGatewayAdapter
val http = CaliumHttp(gateway)
val roomQuery = CaliumDataRoomQuery(runtime.data)      // same CaliumDataClient; query-capable
val rooms = CaliumRoomRepository(CaliumRoomApi(http, roomQuery), gateway)
val social = CaliumSocialRepository(CaliumSocialApi(http))
```

`CaliumRuntime.createSocialGateway()` is internal; the shell composition root is in the
same Gradle module. It reuses the account token source and the shared Ktor client.
`CaliumDataRoomQuery` wraps `CaliumRuntime.data` because the base gateway has no query
parameter; it does not create a client and keeps auth, cookie, `Origin`/`Referer` and the
credential-query refusal.

## 2. Shell entry (exact)

```kotlin
@Composable
internal fun CaliumRoomScreen(
    repository: CaliumRoomRepository,
    initialCode: String,
    createRequest: CaliumRoomCreateRequest?,
    onBack: () -> Unit,
    onWatch: (CaliumRoomDetail) -> Unit,
    caliumOrigin: String? = null,
)
```

- `initialCode` joins by code on first composition.
- `createRequest` carries the selected episode from detail/player
  (`animeId`, `animeName`, `episodeId`, `episodeName?`, `poster?`, `isPublic`).
- `onWatch` receives the room detail; the player resolves the per-member stream, then binds
  the player and calls `onPlayerReady`.
- Deep link `calium://room/{code}` maps to `initialCode`.
- `caliumOrigin` should be `runtime.environment.apiOrigin`
  (`CaliumRuntimeHolder.current?.environment?.apiOrigin`). With it, the relative server
  `inviteUrl` becomes a copyable absolute link; without it (or with a malformed origin) the
  screen copies and shows the room code instead. A relative path is never presented as an
  openable invite.
- The lobby lists `Your rooms` (`GET /api/rooms`) and `Public rooms you belong to`
  (`PATCH /api/rooms?mode=public`) separately, with independent loading/error/empty states.
- The screen reuses `PartyPage`, `PartyTabs`, `PartyAvatar`, `AvatarStack`, chat rows,
  `MessageRow` and the 220 ms fade/Party motion. It has real busy, error, empty-room and
  reconnect states.

## 3. Player integration (exact)

```kotlin
internal interface CaliumRoomPlayer {
    val positionSeconds: Double   // player.currentTime, seconds
    val paused: Boolean
    val rate: Double
    fun seekTo(positionSeconds: Double)
    fun play()
    fun pause()
    fun setRate(rate: Double)
}
```

Lifecycle:

1. `repository.bindPlayer(player)` once the player instance exists.
2. If the player is being torn down for a transport drop, call
   `repository.onPlayerReconnect()` first; it records the projected live position as the
   pending resume.
3. After the first stream load, an episode switch, or a per-member re-resolve:
   `repository.onPlayerReady()`.
4. Forward local user changes only:
   `onLocalPlay()`, `onLocalPause()`, `onLocalSeeked()`, `onLocalRateChanged()`.
   Do not forward events caused by repository effects; the repository applies guest effects
   directly. (The host never receives its own frames, so no echo guard is needed there.)
5. Host episode switch: `repository.onEpisodeChanged(episodeId, episodeName)` after the new
   episode is selected; the repository sends `episode-change` + `sync` and updates the room.
6. Collect `repository.events`:
   - `SwitchEpisode(episodeId, episodeName)` → re-resolve the member's stream and call
     `onPlayerReady` when ready;
   - `PrepareForPlayerReload` → reload the current episode;
   - `Kicked` / `Closed` / `HostLeft` → close the room UI.
7. `repository.leave()` on user leave; `repository.rejoin()` on app foreground if the
   socket is closed.

A plain socket reconnect does not need `onPlayerReconnect`: the guest's re-join emits a
member event, the host primes, and the 1.5 s ticker corrects against the last clock.

No URL, header, cookie or token crosses this boundary. `CaliumRoomPlayer` is intentionally
independent of the Nuvio player types so the player lane can adapt it.

## 4. Social screen and entry

Data and UI are implemented:

```kotlin
internal class CaliumSocialRepository(api: CaliumSocialApi) {
    val state: StateFlow<CaliumSocialUiState>   // friends, requests, notifications,
                                               // unreadCount, searchResults, loading, busy, error
    suspend fun refresh()
    suspend fun search(query: String)
    suspend fun follow(user: CaliumSocialUser): Boolean
    suspend fun unfollow(user: CaliumSocialUser): Boolean
    suspend fun respondToRequest(request: CaliumFollowRequest, accept: Boolean): Boolean
    suspend fun markAllNotificationsRead(): Boolean
    suspend fun markNotificationRead(notification: CaliumNotification): Boolean
}
```

```kotlin
@Composable
internal fun CaliumSocialScreen(
    repository: CaliumSocialRepository,
    onBack: () -> Unit,
    onOpenRooms: () -> Unit,
    onJoinRoom: (String) -> Unit,
)
```

- Search with `follow` / `unfollow` / `cancel request` actions.
- Friends list with unfollow.
- Follow requests with accept/decline.
- Notifications with per-row read, mark-all-read, and an invite row that calls
  `onJoinRoom(roomCode)` (the payload code, never the relative URL).
- Room entry card calls `onOpenRooms` (route to `CaliumRoomScreen` with an empty code);
  invite rows call `onJoinRoom(roomCode)` (route to `CaliumRoomScreen` with
  `initialCode = code`).
- Loading, typed error, busy and empty states are rendered; no hardcoded labels.
- The social screen uses its own Nuvio-style page chrome with the single localised title
  `Social` / `Sosyal`; the watch-room screen keeps its existing `Watch party` title.
- Labels live only in `composeResources/values/calium_social.xml` and
  `values-tr/calium_social.xml`; no existing resource file was edited.

Compact entry row for Profile/Home/Settings:

```kotlin
@Composable
internal fun CaliumSocialEntry(
    friendCount: Int,
    requestCount: Int,
    unreadCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
)
```

Wire it to `social.state`: `friends.size`, `requests.size`, `unreadCount`.

REST covered: friends, follow requests, notifications, user search, follow/unfollow,
request accept/decline, mark-all-read, per-notification read. (`PATCH` is why the gateway
has `Patch` and the query adapter exists.)

## 5. Room REST and `/ws` coverage

- `GET /api/rooms` — active rooms.
- `POST /api/rooms` — create with episode metadata.
- `POST /api/rooms/invite` — join by code.
- `POST /api/rooms/{id}/join` — membership (host is a no-op).
- `GET /api/rooms/{id}` — detail, host, members, access.
- `POST /api/rooms/{id}/invite` — invite by `friendId` or `username`.
- `POST /api/rooms/{id}/leave` — leave (host gets `grace: true`).
- `PATCH /api/rooms?mode=public` — public rooms **the caller hosts or actively belongs
  to** (not a global directory). Verified response: `200 {success:true, rooms:[...]}`;
  room keys are `_count, animeId, animeName, code, episodeId, episodeName, host, hostId,
  id, lastActiveAt, poster` — **`isPublic` is not returned**, so its default `false` is
  not a membership signal. `host` (`id, username, displayName, avatarUrl`) and
  `_count.members` are present.
- `/ws` — `hello`, `room.join`, `room.joined`, `room.member`, `room.chat`,
  `room.playback`, `room.update`, `room.kicked`, `room.closed`, `error`; chat is trimmed to
  500; frames above 64 KB are dropped.

`room.update` is identity-only; the host also sends `episode-change` + `sync`, and guests
reload/seek from the pending resume. No server playback snapshot exists, so reconnect
relies on the host join prime and the 10 s sync, exactly like the web client.

## 6. Speed (rate) compatibility

- A frame that supplies `rate` projects `time + elapsed × rate`.
- A legacy web frame has no `rate` and projects at 1×; the web reader ignores `rate`, so
  sending it only for non-1 speeds keeps default frames byte-identical to Calium web.
- Host play/pause/seek/sync/episode-change include `rate` only when valid and ≠ 1.
  `rate` action always carries the explicit value.
- Guest emits `SetRate` when the frame rate differs from the local rate; pending resume
  restores rate on player-ready/reconnect.
- Map to Nuvio Party: `time` seconds → `PartyPlayback.positionMs`, `sentAt` → `at`,
  `rate` → `Playback.rate`, `paused` → `paused`; `PartySync` also multiplies by rate, so the
  projections agree.

## 7. Verification performed

Offline JVM (cached Kotlin 2.4.10 + kotlinx-serialization 1.10.0 + coroutines 1.10.2):

```
50/50  CaliumRoomContractTest
11/11  CaliumRoomRepositoryTest
 8/8   CaliumSocialRepositoryTest
```

`core/calium/CaliumSocialGatewayAdapter.kt` also compiles against the gateway seam
(checked with the shared transport stubs), confirming the single-transport wiring.

Real loopback relay against the isolated scratch backend `127.0.0.1:3131` (two existing
chmod-600 synthetic passwords, never printed; public scratch rooms; deleted afterwards):

```
PASS relay time=12.5 rate=1.5 hostOnly=true staleRelay=true
PASS e2e create=ok join=ok publicRooms=ok hostPlay=seek/play/rate chat=ok leave=ok
```

The first check logs in via `/api/auth/login`, creates a room as A, joins as B, relays the
web-shaped `time` frame, and asserts the guest decodes `time`, `rate`, `episodeId`,
`episodeName`, `sentAt`, and `from == host`; it also projects 15.5 s at `sentAt + 2000 ms`
through the rate-aware guest clock.

The second check drives the integrated stack end to end: `CaliumRoomRepository.create`
(host), `joinByCode` (guest), real `/ws` join, `refreshPublicRooms` through the query seam
(host and member see the room, host object and `_count.members` present), host
`onLocalPlay` → guest player receives seek 12.5 s / play / rate 1.5, guest chat reaches the
host, both leave. It runs from
`/tmp/opencode/calium-nuvio-qa/staging/room-contract/verify-relay/run-e2e.sh` (scratch, not
repo).

The exact public response was also inspected against the scratch server: `200`,
`success:true`, `rooms[]`, with keys `_count, animeId, animeName, code, episodeId,
episodeName, host, hostId, id, lastActiveAt, poster`; `isPublic` is absent.

Not run: Gradle compilation (coordinated separately), app composition of the existing
transport adapter, Compose UI compile, Android runtime/AVD, iOS.

## 8. Public profile + restored social data (this pass)

Lane scope: only `features/caliumsocial/**` and `composeResources/values*/calium_social.xml`.
No shell, navigation, settings, party screen, Gradle, AVD or production credential was edited.

### Exact shell/profile contract

```kotlin
CaliumPublicProfileScreen(
    repository = CaliumSocialSession.social,   // same shared CaliumSocialRepository
    username = route.username,                 // blank / "me" resolves /api/auth/me
    onBack = onBack,
    openProfile = { openUser(it) },            // comment-author rows; ignore for self
    openList = { openList(it) },               // profile list card
    openAnime = { openAnime(it) },             // history row / comment footer
)
```

`CaliumPublicProfileScreen` lives in
`composeApp/src/commonMain/kotlin/com/nuvio/app/features/caliumsocial/CaliumPublicProfileScreen.kt`
and is `internal` (same Gradle module as the shell). Profile state is
`CaliumSocialRepository.profileState`; the shell does not construct a second repository or
transport.

### Profile backend contracts (verified from Calium source)

| Call | Path | Notes |
|---|---|---|
| Profile | `GET /api/users/{username}` | `user._count.{favorites,lists,followers,following,friends}`, `lists[]`, `recentHistory[]`, `historyVisible`, `restricted`, `isOwner`, `followStatus` |
| Comments | `GET /api/users/{username}/comments?limit=10&cursor=` | `data.{comments,nextCursor,visible}`; limit clamped to 1..50 |
| List detail (like state) | `GET /api/lists/{id}` | `list`, `isOwner`, top-level `liked` |
| List like | `POST /api/lists/{id}/like` / `DELETE ...` | response `liked` |
| Follow | `POST|DELETE /api/users/{username}/follow` | `status`: `following`, `requested`, `not_following` |
| Friends | `GET /api/users/me/friends` | mutual follows |
| Following | `GET /api/users/me/following` | one-way follows, cursor page (first page merged) |
| Clear notifications | `DELETE /api/notifications` | permanent; the dialog gates it |

`friendsAndFollowing()` merges the two feeds by id → username, exactly like the original
mobile client: the friend row keeps identity/privacy flags, while the following row fills a
missing `isOnline` or `activity` (`animeId`, `animeTitle`, `episodeId`, `roomId`). A failure of
one feed keeps the other; only both failing is surfaced as an error.

### Social screen wiring (this pass)

`features/party/CaliumSocialScreen.kt` now owns the UI wiring. Exact signature:

```kotlin
@Composable
internal fun CaliumSocialScreen(
    repository: CaliumSocialRepository,
    onBack: () -> Unit,
    onOpenRooms: () -> Unit,
    onJoinRoom: (String) -> Unit,
    openProfile: ((String) -> Unit)? = null,
)
```

- `state.friends` is the merged friends/following feed. Both that section and the search
  results render `CaliumSocialPersonRow`, which shows `@username` plus `isOnline` /
  `activityTitle` only when the backend supplied them. The trailing `Follow` /
  `Unfollow` / `Cancel request` action is a child click target, so navigating the identity
  area never intercepts the follow action.
- A null `openProfile` keeps existing call sites compiling; rows remain readable but are not
  clickable. Passing it makes every identity area navigate without any disabled styling.
- Notifications gain a `Clear all` action. It opens `CaliumClearNotificationsDialog`, the
  confirm path disables while `state.busy`, and a failure keeps the dialog open with the
  mapped `errorDetail` (the generic lane error is suppressed while the dialog is visible).
- The section title is now `Friends and following`; `calium_social_friends` remains for the
  compact `CaliumSocialEntry` row.

The shell still routes the callback:
`openProfile = { username -> navigate(CaliumPublicProfileRoute(username)) }`.

### Public list detail (social-owned)

Exact contract (shell owner routes it; no navigation file was edited):

```kotlin
@Composable
internal fun CaliumPublicListScreen(
    repository: CaliumSocialRepository,
    listId: String,
    onBack: () -> Unit,
    openAnime: (String) -> Unit,
    modifier: Modifier = Modifier,
)
```

- Real `GET /api/lists/{id}` through the same shared transport; parses `list.items[]`,
  `list.user`, `_count.likes`, `isOwner`, `liked`.
- Uses `NuvioScreenHeader`, `NuvioSurfaceCard`, `NuvioPosterCard` (adaptive poster grid) and
  `NuvioLoadingIndicator`, so the route keeps the Nuvio list/shelf chrome.
- States: loading, empty, initial error + retry, inline like error, localized private/not-found/
  sign-in mapping from the typed `CaliumRoomError`.
- Privacy: non-owner private list arrives as `403` and renders only the private state; the owner
  can still load a private list and sees the private badge with items.
- Likes: real `POST|DELETE /api/lists/{id}/like`; hidden for the owner (server accepts it, but it
  is not a meaningful action). Item click is only attached when `animeId` is non-blank.
- Stale fence: list request generation + `listId`; a slow list A response cannot populate a
  route that already moved to list B. The repository instance is per account, so an account
  switch replaces the state rather than leaking another account's list.

Existing seam: `com.nuvio.app.CaliumPublicListDestination` is the current shell route. It is a
narrower read-only account-bound detail (no likes, no owner, no poster grid, no list fence), so
the shell owner can switch that route to `CaliumPublicListScreen` rather than duplicating it.

### Tests

Offline JVM (cached Kotlin 2.4.10 / serialization 1.10.0 / coroutines 1.10.2):
`CaliumProfileRepositoryTest` adds 12 focused cases (profile mapping, restricted profile,
comment pagination/dedup/cursor, stale-page fence when the profile key changes, inline comment
failure, follow/unfollow counts, pending request, proactive and on-demand list-like
resolution, clear-all, friends+following merge/activity, partial and total feed failure).
`CaliumPublicListRepositoryTest` adds 8 cases (detail owner/items/like state, non-owner private
403, owner private list, not found, like POST/DELETE count, owner no-request, instance-scoped
account state, stale list fence). The existing room/social tests still pass: **94/94**.

Not run: Gradle/Compose compilation, Android AVD, live backend, iOS.

## 9. Known limitations

1. **Composition is still shell work.** The transport adapter exists, but the shell must
   construct the repositories from `CaliumRuntimeHolder.current` (including
   `CaliumDataRoomQuery(runtime.data)` for public discovery) and route both screens. Until
   that wiring lands, the UI is not reachable from the app.
2. **Public discovery is membership-scoped.** `PATCH /api/rooms?mode=public` returns public
   rooms the caller hosts or actively belongs to, not a global directory. Its response also
   omits `isPublic`; the UI uses the separate section as the signal, not the default field.
3. **Invite links need an origin.** The server's `inviteUrl` is relative
   (`/oda/{id}?code=...`). Pass `runtime.environment.apiOrigin` as `caliumOrigin` to copy an
   absolute link; otherwise the UI copies and shows the code, never a fake relative URL.
4. **UI uncompiled** in this pass (Gradle deferred). Data sources compile and tests pass;
   Compose code follows existing Party patterns and both localization files are complete,
   but needs the coordinated build.
5. **`room.update`-only episode changes clear the guest clock**; the host must send the
   `episode-change`/`sync` pair (the repository does) for a known start position.
6. The `CaliumRoomSuppression` helper remains available for the player lane if it forwards
   programmatic seek/play events; the repository does not require it for guests and the host
   never receives its own frames.
7. **No Gradle/AVD/commit** was run; no production or paid service was touched. Other
   lanes' in-flight changes are present in the worktree and were not edited.
