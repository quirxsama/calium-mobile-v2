# Building and testing Calium

This repository is the Calium fork of [Nuvio Mobile](https://github.com/NuvioMedia/NuvioMobile).
It builds the same Kotlin Multiplatform application, with the Calium application identity and
feature set. Upstream build documentation still applies unless this file overrides it.

## Toolchain

The Android build is pinned by the Gradle wrapper and version catalog:

| Component | Version |
|---|---|
| JDK | 21 |
| Gradle | 9.4.1 (wrapper) |
| Android Gradle Plugin | 9.2.0 |
| compileSdk | 37.1 |
| build-tools | 37.0.0 |
| minSdk | 24 |

A local `local.properties` is optional. Put only `sdk.dir=...` in it when `ANDROID_HOME` is not
set, and never commit it. No API keys, keystores, service URLs or other secrets are required for
debug builds or the host test suite.

## Host tests

The shared and Android host tests run on the JVM and do not need a device, emulator or backend:

```bash
./gradlew :composeApp:testAndroidHostTest -Pnuvio.android.distribution=full
```

The suite is locale-sensitive; CI sets `JAVA_TOOL_OPTIONS=-Duser.language=en -Duser.country=US`.
It is also expected to pass offline once dependencies are cached.

## Fixture debug build

Debug builds use the Calium fixture runtime by default and never contact the production origin:

```bash
./gradlew :androidApp:assembleFullDebug \
  -Pnuvio.android.distribution=full \
  -PCALIUM_BACKEND_ORIGIN=fixture
```

Output: `androidApp/build/outputs/apk/full/debug/androidApp-full-debug.apk`
(application id `com.calium.nuvio.debug`, debug key, fixture origin `10.0.2.2:3131`/`:8123`).

Set `-PCALIUM_BACKEND_ORIGIN=live` only when a build must install the production `https://calium.fun`
origin. Release builds ignore the fixture default.

`local.properties` entries or environment variables with the same names override the generated
runtime config. Do not put production values in the repository.

## CI

`.github/workflows/ci.yml` is the verification workflow. One `verify` job runs on
`ubuntu-latest`:

1. Installs `platforms;android-37.1` and `build-tools;37.0.0` explicitly.
2. Runs `:composeApp:testAndroidHostTest` and prints an aggregate result.
3. Builds the fixture APK and verifies its package id with `aapt2`.

The job uploads nothing, signs nothing, creates no tag or release, and calls no Calium/Nuvio
service. It is a single standard runner job with a 90-minute cap and cancel-in-progress
concurrency, so it does not use larger runners, matrices, or paid add-ons.

Daemon memory is bounded through `GRADLE_OPTS` carrying the `org.gradle.jvmargs` system property.
`GRADLE_OPTS` alone only configures the Gradle client; Gradle 9 runs `--no-daemon` builds in a
single-use daemon sized by `org.gradle.jvmargs`, and the checked-in `gradle.properties` targets a
64 GB workstation. The workflow rejects the run early if the wrapper fails to keep that override
as one argument.

The SDK license prompt is fed a fixed set of `y` lines instead of `yes | sdkmanager`, because
GitHub's `bash -o pipefail` turns the expected SIGPIPE exit of `yes` into a step failure.

The inherited Nuvio release, store-feed, iOS, PR-build and issue-triage workflows were removed
because they depend on Nuvio releases, Nuvio repository secrets, or GitHub runners this fork does
not have (`xcode-27`). A Calium-owned `release.yml` replaces the inherited release workflow: on
each non-documentation push to `main` it builds the signed `full` release, verifies the APK
identity and signature, and publishes a GitHub Release with the ABI APKs and
`release-sha256.txt`. It uses a Calium release keystore stored in repository secrets.

Not covered by CI:

- Device testing. Calium is verified on emulators only; no physical device is part of the
  acceptance path.
- iOS builds require macOS, Xcode 27 and the MPVKit submodule plus the pinned Nuvio Engine Apple
  XCFramework; no hosted runner is available.
- iOS signing and IPA distribution.
- Play Store / TestFlight publication and sideload feeds. The upstream AltStore feed files were
  removed from this repository.

## Reproducibility

The build is pinned by the wrapper (`gradle-9.4.1-bin`), the version catalog, and the committed
wrapper JAR. No dependency uses a dynamic version (`+`, `latest.release`). Android host tests also
need these network inputs on a cold machine:

- Google Maven and Maven Central for the pinned Android/Kotlin/Compose dependencies.
- Robolectric's `android-all` artifact, selected by Robolectric 4.16.
- sherpa-onnx 1.13.8, downloaded by the build with a pinned SHA-256.

There is no committed dependency lockfile. CI starts from an empty Gradle cache, so a green run is
the clean-room check; `gradle/actions/setup-gradle` only accelerates later runs.

## Repository size

The checked-out tree is about 91 MiB. Keep it that way:

- Do not commit `build/`, `.gradle/`, `.kotlin/`, APKs, IPAs, caches, screenshots or QA output.
- Do not add prebuilt binaries when the dependency can be pinned and downloaded with a checksum.
- `.gitignore` blocks the common local secret and release-output files; it is not a substitute for
  checking `git status` before committing.

The imported upstream history is about 500 MiB, mostly superseded `libtorrserver.so` revisions that
are no longer in the tree. Rewriting that history is a separate, explicit decision.

## Licensing

The application is GPL-3.0. See `LICENSE` and `NOTICE`. The complete corresponding source of any
distributed Calium binary is this tree plus the pinned upstream tags, submodule commits and
checksum-verified build inputs listed in `NOTICE`. Distribution is blocked until the Calium artwork
provenance is documented and the exact build inputs for the prebuilt native components are
published.

## TV and desktop previews

The independent android-mobile, android-tv, windows-x64 and linux-x86_64 workflows verify previews on calium/tv-pc. They upload unsigned desktop or debug-signed Android artifacts with SHA256SUMS. They do not tag or publish releases. The existing main release workflow remains separate. Run Android Mobile and TV in separate Gradle invocations because the shared runtime configuration is generated per invocation. See [TV](docs/tv.md), [Windows](docs/windows.md) and [Linux](docs/linux.md).

### Linux development profile

From the repository root use `scripts/linux-build.sh info` to see the effective CPU and memory limits. The script uses the smaller of host and cgroup limits. It keeps a single Gradle JVM for Kotlin and Java compilation, uses the existing build and configuration caches, and shares the Cargo target directory between the desktop and RPC manifests. Debug and test artifacts retain line numbers. Release debug and optimization settings are unchanged.

| Available RAM limit | Cargo jobs and test threads | Gradle workers | Gradle heap limit |
| --- | ---: | ---: | ---: |
| Below 12000 MiB | 2 | 2 | 4 GiB |
| 12000–23999 MiB | 4 | 3 | 5 GiB |
| 24000 MiB and above | 8 | 6 | 8 GiB |

Worker counts are capped by the available logical CPUs. These are upper bounds. Machines with very little RAM may still need more memory to compile Android. Override with `CARGO_BUILD_JOBS`, `RUST_TEST_THREADS`, `CALIUM_GRADLE_WORKERS` or `CALIUM_GRADLE_HEAP_GIB`. Set `CARGO_PROFILE_DEV_DEBUG=2 CARGO_PROFILE_TEST_DEBUG=2` for full debugger information.

```sh
scripts/linux-build.sh rust-test
scripts/linux-build.sh cargo clippy --locked --all-targets -- -D warnings
scripts/linux-build.sh android-test --tests '*CaliumTvTest*'
scripts/linux-build.sh mobile :composeApp:testAndroidHostTest
scripts/linux-build.sh tv
```

The mobile shortcut uses the fixture origin. TV uses the live origin. Pass `-PCALIUM_BACKEND_ORIGIN=fixture` for an isolated TV build. The `test` shortcut runs both Rust suites followed by the Android host suite sequentially. Standard Gradle and Cargo invocations, user configuration and automatic release settings remain independent.

The Android preview workflows preload Robolectric 4.16 instrumented Android runtimes for SDK 26, 28, 34 and 36 through `.github/ci/robolectric.sh`. The SHA-256 manifest covers the JAR and POM files. The same command verifies the local Maven cache before offline tests. When adding an SDK or updating Robolectric, verify the new artifact versions before changing the manifest.
