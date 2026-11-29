# Calium

Calium is an independent, GPL-3.0 fork of [Nuvio Mobile](https://github.com/NuvioMedia/NuvioMobile)
for Android and iOS, built with Kotlin Multiplatform and Compose Multiplatform. It is developed by
Quirx.

## Status

- **Private pre-release.** The repository is not public yet. Every push to `main` runs the
  release workflow, builds a signed Android APK split by ABI, and publishes it on the GitHub
  Releases page with notes taken from the commit messages. There is no Play Store or App Store
  listing.
- No Nuvio download, store, or support link applies to Calium. Upstream links install upstream
  Nuvio, not this fork.
- Verification is host tests plus a fixture debug build in CI. Runtime verification is
  emulator-only; no physical device is part of the acceptance path.
- iOS is not built by CI and currently requires macOS, Xcode 27, and local dependency setup.

Do not point AltStore/SideStore at a feed in this repository. The inherited upstream feed files
(`store.json`, `store-beta.json`, bundle id `com.nuvio.media`) were removed because they have no
Calium runtime or release channel behind them.

## Build from source

Requirements and verified commands are in [BUILDING.md](BUILDING.md).

```bash
# JVM host tests
./gradlew :composeApp:testAndroidHostTest -Pnuvio.android.distribution=full

# Fixture debug APK (no backend or release secrets required)
./gradlew :androidApp:assembleFullDebug \
  -Pnuvio.android.distribution=full \
  -PCALIUM_BACKEND_ORIGIN=fixture
```

## History and credits

Calium is a fork of Nuvio Mobile and keeps its upstream Git history. Nuvio Mobile and its
contributors retain copyright in the unmodified portions of the work, which remain under
GPL-3.0. Calium source modifications are by Quirx, the sole Calium developer.

The Nuvio name, logo, and other upstream marks belong to Nuvio Media. Calium is not affiliated
with, sponsored by, or endorsed by Nuvio Media. No trademark rights are claimed in the Calium
name.

See [NOTICE](NOTICE) for the copyright split, third-party component attribution, and the current
source-availability limits for prebuilt native components.

## License

[GNU General Public License v3.0](LICENSE). See also [NOTICE](NOTICE).
