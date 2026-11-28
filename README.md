# Calium

Calium is an independent, GPL-3.0 fork of [Nuvio Mobile](https://github.com/NuvioMedia/NuvioMobile)
for Android and iOS, built with Kotlin Multiplatform and Compose Multiplatform. It is developed by
Quirx.

## Status

- **Pre-release and source-only.** Calium has no release channel: no Play Store, App Store, APK,
  IPA, AltStore/SideStore feed, or published CI artifact.
- **Fresh root.** This repository does not import upstream Git history. The upstream base is
  pinned to `NuvioMedia/NuvioMobile` `cmp-rewrite` at
  `6d2fdab63d5eeb4e2daaed3f0adedc0c61f100cf`; see [NOTICE](NOTICE).
- No Nuvio download, store, or support link applies to Calium. Upstream links install upstream
  Nuvio, not this fork.
- Verification path: host tests plus a fixture debug build in CI. No CI run exists yet for this
  fresh repository. Runtime verification is emulator-only; no physical device is part of the
  acceptance path.
- iOS is not built by CI and currently requires macOS, Xcode 27, and local dependency setup.

Do not point AltStore/SideStore at a feed in this repository. The upstream feed files
(`store.json`, `store-beta.json`, bundle id `com.nuvio.media`) are not part of this repository:
they have no Calium runtime or release channel behind them.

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

Calium is based on Nuvio Mobile. This repository uses a fresh root and does not import upstream
Git history; the upstream base is pinned to `NuvioMedia/NuvioMobile` `cmp-rewrite` at
`6d2fdab63d5eeb4e2daaed3f0adedc0c61f100cf`. Nuvio Mobile and its contributors retain copyright in
the unmodified portions of the work, which remain under GPL-3.0. Calium source modifications are
by Quirx, the sole Calium developer.

The Nuvio name, logo, and other upstream marks belong to Nuvio Media. Calium is not affiliated
with, sponsored by, or endorsed by Nuvio Media. No trademark rights are claimed in the Calium
name.

See [NOTICE](NOTICE) for the copyright split, third-party component attribution, and the current
source-availability limits for prebuilt native components.

## License

[GNU General Public License v3.0](LICENSE). See also [NOTICE](NOTICE).
