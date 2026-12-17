<p align="center">
  <img src="composeApp/src/commonMain/composeResources/drawable/app_icon_original.png" alt="Calium" width="128" height="128">
</p>

<h1 align="center">Calium</h1>

<p align="center">
  A media companion for Android and iOS, with previews for Android TV and Windows PC.
</p>

Calium is an independent, GPL-3.0 fork of [Nuvio Mobile](https://github.com/NuvioMedia/NuvioMobile).
It keeps the upstream application foundation and adds a Calium identity, its own account and social
surfaces, and a Calium-specific release pipeline. Calium is developed and maintained by Quirx.

Calium does not host, bundle, or sell media. It is a client: you connect it to the addons, media
servers, and accounts you already have, and you are responsible for how you use those sources.

## TV and PC previews

The Android TV layout shares the mobile player, accounts, and catalog. Calium PC uses a Rust host and the system WebView2 runtime on Windows x64, with optional Discord Rich Presence. These are early previews. See the [TV build guide](docs/tv.md), [PC guide](desktop/README.md), [feature verification matrix](docs/platform-parity.md), [design guide](DESIGN.md), and [contributor instructions](AGENTS.md).

## Status

- **Android release builds are published through GitHub Releases.** Every push to `main` builds a
  signed, ABI-split APK set and publishes it with checksums and release notes on this repository's
  Releases page.
- **There is no Play Store or App Store listing.** Calium is not distributed through a store, and
  it has no AltStore/SideStore feed.
- **iOS is source-buildable, not CI-built.** An iOS build requires macOS, Xcode 27, the MPVKit
  submodule, and local dependency preparation. See [BUILDING.md](BUILDING.md).
- **Verification is host tests plus a fixture debug build in CI.** Runtime acceptance is emulator
  based; no physical device is part of the acceptance path.
- **Calium is not Nuvio.** Nuvio download, store, and support links install upstream Nuvio, not
  this fork. Calium is not affiliated with, sponsored by, or endorsed by Nuvio Media.

The inherited upstream AltStore feed files (`store.json`, `store-beta.json`, bundle id
`com.nuvio.media`) were removed because there is no Calium feed behind them. Do not point a
sideload tool at a feed in this repository.

## Features

Calium is a full client application rather than a thin wrapper. The main surfaces are:

### Discovery

- **Home** with a featured hero, addon-backed rows, and quick shortcuts into catalog feeds.
- **Top 10** and **TR Dub** catalog shortcuts, plus a release calendar.
- **Random pick** from the currently loaded home catalog.
- **Search** across connected addons, with search history.
- **Discover** browsing with type, catalog, and genre filters.
- **Details** pages with metadata, cast and crew, trailers, external IDs, and rating badges where
  the metadata source provides them.

### Library and lists

- **Library tabs** for Saved, Lists, History, and Tracking.
- **Custom lists** that can be created, renamed, given a description, and marked public or
  private, with add/remove title actions and likes on other users' public lists.
- **Collections** with a dedicated management and editing surface.
- **History and progress** stored locally per account, with server sync for signed-in Calium
  accounts.
- **Library display controls** for filtering and sorting saved titles.
- **Tracking library tab** for titles connected through a tracking provider.

### Playback

- **Two playback engines** on Android: AndroidX Media3/ExoPlayer and libmpv, with engine switching
  where a source or track layout needs it.
- **Audio and subtitle track selection**, including preferred-language and quality intents.
- **Subtitle appearance controls** with font, size, color, weight, and background settings, and a
  reset to the Calium default.
- **Subtitle sources** include built-in tracks and OpenSubtitles. Anime details show the available
  languages for the selected episode. OpenSubtitles is enabled by default and can be disabled in
  playback settings. The details lookup shares only the IMDb ID, media type and episode coordinates.
- **Automatic subtitle sync** driven by local audio analysis, with voice-activity detection and an
  mpv fallback path.
- **Audio sync** controls for sources whose audio drifts from the video.
- **Chapter-aware skipping** for openings, endings, recaps, and known intro/outro intervals, with
  per-category precedence between chapters and provider data.
- **Up-next and next-episode** handling, including autoplay preferences.
- **External player handoff** that forwards the stream, headers, subtitles, and known skip
  intervals to a player installed on the device.
- **Trailer playback** inside the app.

### Sources and integrations

- **Stremio-compatible addons** for catalogs, metadata, and streams.
- **JavaScript plugin runtime** (QuickJS) for addon-side logic.
- **P2P/torrent streaming** with an explicit consent flow and torrent profile controls.
- **Debrid providers**: TorBox, Premiumize, and Real-Debrid, with device-code or API-key sign-in
  depending on the provider.
- **Cloud libraries** for TorBox and Premiumize.
- **Media servers**: Jellyfin, Emby, Plex, and Silo, including direct play, direct stream, and
  transcode paths plus playback progress reporting.
- **Tracking integrations**: Trakt, Simkl, MDBList, and TMDB.
- **Episode release notifications** for followed shows.
- **Offline downloads** with a download queue, per-episode selection, quality and audio choices,
  and in-app management of completed downloads.

### Social

- **Calium account** with sign-in, registration, session restore, and account-scoped local data.
- **Friends and following**, with search, follow/unfollow, and follow requests.
- **Activity** with notifications grouped by day, per-row read state, mark-all-read, and invite
  joins.
- **Public profiles and public lists** for other Calium users.
- **Watch rooms** with room codes, synced playback, participant state, and chat, plus a
  `calium://room/<code>` deep link for joining.
- **Together** section for the active room, public rooms you belong to, and room creation from a
  title.

### Personalization

- Multiple built-in themes, a custom theme editor, and navigation-bar style and glow options.
- Poster customization and layout controls.
- In-app language selection.
- Playback, buffer, subtitle, and integration settings grouped under a single settings surface.

## Architecture

Calium is a Kotlin Multiplatform project with a shared Compose UI and platform entry points.

| Module | Responsibility |
|---|---|
| `composeApp` | Shared application: UI, feature modules, networking, storage, playback bridges, and platform source sets for Android and iOS. |
| `androidApp` | Android application module: manifest, application ID, signing configuration, flavors, and packaging. |
| `baselineprofile` | Baseline profile generation for Android startup and runtime performance. |
| `iosApp` | SwiftUI host application, Xcode project, and iOS resources. |

The shared code is organized by feature under
`composeApp/src/commonMain/kotlin/com/nuvio/app/features/`, with platform-specific implementations
in `androidMain`, `iosMain`, and the flavor source sets. Playback, storage, downloads, and
notifications use `expect`/`actual` boundaries so the feature code stays shared.

Prebuilt native and media components live in `composeApp/libs/` as AARs (Nuvio Engine, Media3
modules, FFmpeg/AV1/MPEG-H decoders, libass, QuickJS). Their licenses and upstream projects are
listed in [NOTICE](NOTICE).

## Requirements

The Android build is pinned by the Gradle wrapper and the version catalog:

| Component | Version |
|---|---|
| JDK | 21 |
| Gradle | 9.4.1 (wrapper) |
| Android Gradle Plugin | 9.2.0 |
| Kotlin | see `gradle/libs.versions.toml` |
| compileSdk | 37.1 |
| targetSdk | 36 |
| build-tools | 37.0.0 |
| minSdk | 24 |

You need the Android SDK with `platforms;android-37.1` and `build-tools;37.0.0`. A local
`local.properties` is optional; add only `sdk.dir=...` when `ANDROID_HOME` is not set, and never
commit it.

No API keys, keystores, or service URLs are required for debug builds or the host test suite.

## Building

All commands run from the repository root. The examples use the `full` distribution flavor, which
is the Calium feature set.

### Host tests

The shared and Android host tests run on the JVM and need no device, emulator, or backend:

```bash
./gradlew :composeApp:testAndroidHostTest -Pnuvio.android.distribution=full
```

The suite is locale-sensitive; set `JAVA_TOOL_OPTIONS=-Duser.language=en -Duser.country=US` if your
environment uses another locale.

### Fixture debug build

Debug builds use the Calium fixture runtime by default and do not contact a production origin:

```bash
./gradlew :androidApp:assembleFullDebug \
  -Pnuvio.android.distribution=full \
  -PCALIUM_BACKEND_ORIGIN=fixture
```

Output: `androidApp/build/outputs/apk/full/debug/androidApp-full-debug.apk`

The debug application ID is `com.calium.nuvio.debug`, signed with the debug key, so it can be
installed next to a release build.

### Release build

A release build needs a Calium keystore and signing properties. The expected property names are:

```properties
NUVIO_RELEASE_STORE_FILE=/path/to/calium-release.jks
NUVIO_RELEASE_STORE_PASSWORD=...
NUVIO_RELEASE_KEY_ALIAS=...
NUVIO_RELEASE_KEY_PASSWORD=...
```

Put them in the ignored `local.properties`, then run:

```bash
./gradlew :androidApp:assembleFullRelease \
  -Pnuvio.android.distribution=full \
  -PCALIUM_BACKEND_ORIGIN=live
```

Output: `androidApp/build/outputs/apk/full/release/` with one APK per ABI
(`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`).

Never commit a keystore, `local.properties`, or signing values. The release workflow restores the
key from repository secrets into the runner's temporary directory.

### iOS

iOS is not built by CI. A local build requires macOS, Xcode 27, the MPVKit submodule, and the
pinned Nuvio Engine Apple XCFramework. `scripts/prepare-ios-dependencies.sh` and
`scripts/build-ios-ipa.sh` document the expected setup; see [BUILDING.md](BUILDING.md) for the
current limitations.

## CI and releases

Two GitHub Actions workflows are active.

### `ci.yml`

Runs on pushes and pull requests that touch code, with markdown and docs changes ignored:

1. Installs the pinned Android platform and build-tools.
2. Writes `sdk.dir` into `local.properties`.
3. Runs the Android host test suite.
4. Builds the fixture debug APK and verifies its package identity with `aapt2`.

The job uploads no artifacts and signs nothing.

### `release.yml`

Runs on every push to `main` that is not documentation-only, or on manual dispatch:

1. Restores the release keystore from repository secrets.
2. Builds `:androidApp:assembleFullRelease` with the live backend origin.
3. Verifies every APK's package ID and signature with `aapt2` and `apksigner`.
4. Writes `release-sha256.txt`.
5. Generates release notes from commit subjects since the previous `v*` tag.
6. Publishes a GitHub Release tagged `v<version>-<run_number>` with the four ABI APKs and the
   checksum file.

Releases are signed with a maintainer-held Calium release key, not a debug key. The signing key
is not in this repository. Because Android requires the same signing identity for updates, losing
that key would prevent in-place updates of installed builds; the maintainer keeps an offline
backup.

## Project structure

```text
.
├── androidApp/                  Android application module
│   └── src/                     Manifest, resources, flavors
├── composeApp/                  Shared Kotlin Multiplatform application
│   ├── libs/                    Prebuilt native and media AARs
│   └── src/
│       ├── commonMain/          Shared UI, features, networking, storage
│       ├── commonTest/          Shared unit tests
│       ├── androidMain/         Android implementations
│       ├── androidHostTest/     JVM host tests for Android code
│       ├── iosMain/             iOS implementations
│       └── ...                  Flavor-specific source sets
├── baselineprofile/             Baseline profile generator
├── iosApp/                      SwiftUI host and Xcode project
├── scripts/                     Local build and device helper scripts
├── gradle/                      Version catalog and wrapper
├── BUILDING.md                  Detailed build and test notes
├── CONTRIBUTING.md              Contribution scope and rules
├── NOTICE                       Copyright split and third-party attribution
└── LICENSE                      GNU GPL v3.0
```

## Data, accounts, and privacy

Calium stores library, history, and playback progress locally per account or guest scope. When you
sign in to a Calium account, history and favorites can be synced to that account's backend, and
lists are stored server-side. Addons, media servers, debrid providers, and tracking services are
third-party endpoints that receive the requests you configure them to make.

Calium does not provide media content and does not include credentials for any service. Do not
commit personal media URLs, tokens, or account data to issues or pull requests.

## Troubleshooting

**The build cannot find the Android SDK.** Create a `local.properties` with `sdk.dir=...`, or set
`ANDROID_HOME`, and make sure `platforms;android-37.1` and `build-tools;37.0.0` are installed.

**The debug build cannot reach my backend.** Debug builds default to the fixture origin. Pass
`-PCALIUM_BACKEND_ORIGIN=live` only when you intentionally want the production origin.

**Gradle runs out of memory.** The checked-in `gradle.properties` targets a large workstation. For
CI-sized machines, override the daemon heap, for example
`-Dorg.gradle.jvmargs="-Xmx5g -XX:MaxMetaspaceSize=1g"`.

**The host suite fails on locale-sensitive assertions.** Set
`JAVA_TOOL_OPTIONS=-Duser.language=en -Duser.country=US`, matching CI.

**Where do I download the app?** From this repository's Releases page. There is no Play Store,
App Store, or AltStore/SideStore feed.

**Is this Nuvio?** No. Calium is a fork with its own identity, account surface, and release
pipeline. Upstream Nuvio links and support channels do not apply here.

## Contributing

Calium is a personal fork maintained solely by Quirx. It is not an upstream project and has no
roadmap.

Accepted:

- Reproducible bug reports against a build from this repository.
- Small, focused pull requests that fix a reported bug and include a host test.

Not accepted:

- Feature requests, redesigns, cosmetic UI work, dependency additions, or broad refactors.
- Release, signing, store-feed, or publishing changes.
- Issues about Nuvio releases, Play Store builds, TestFlight, or AltStore feeds.

Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening an issue or pull request. Do not include
secrets, private media links, or personal data. Report vulnerabilities through the repository's
private vulnerability reporting feature, not a public issue.

## License and attribution

Calium is licensed under the [GNU General Public License v3.0](LICENSE).

Calium is a fork of [Nuvio Mobile](https://github.com/NuvioMedia/NuvioMobile) and keeps its upstream
Git history. Nuvio Mobile and its contributors retain copyright in the unmodified portions of the
work, which remain under GPL-3.0. Calium source modifications are by Quirx.

The Nuvio name, logo, and other upstream marks belong to Nuvio Media. Calium is not affiliated
with, sponsored by, or endorsed by Nuvio Media. No trademark rights are claimed in the Calium name.

Third-party libraries and native components remain under their own licenses. See [NOTICE](NOTICE)
for the full attribution list, the copyright split, the asset provenance note for the Calium
launcher and splash artwork, and the source-availability details for prebuilt components.

## Disclaimer

Calium is provided without warranty, to the extent permitted by applicable law. It is a client for
services and sources that you configure. You are responsible for the addons, servers, accounts, and
media you use with it, and for complying with the laws and terms that apply to you. Calium does not
host or distribute media content.
