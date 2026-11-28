# Contributing

Calium is a personal GPL-3.0 fork of Nuvio Mobile, maintained solely by Quirx. It is not an
upstream project and it has no release channel.

## Scope

Accepted:

- Reproducible bug reports against a build from this repository.
- Small, focused pull requests that fix a reported bug and include a host test.

Not accepted:

- Feature requests, product-direction changes, redesigns, or cosmetic UI work.
- Dependency additions, architecture changes, migrations, or broad refactors.
- Release, signing, store-feed, or publishing changes.
- Pull requests that bundle unrelated changes.
- Issues about Nuvio releases, Play Store builds, TestFlight, or AltStore feeds. Those belong to
  [Nuvio Mobile](https://github.com/NuvioMedia/NuvioMobile).

There is no roadmap and no promise to review feature proposals.

## Before opening an issue

- Confirm the behaviour comes from a build of this repository, not an upstream Nuvio build.
- Search existing issues first.
- One problem per issue. Do not paste private media links, credentials, tokens, or personal data.
- Crash reports need logs. Android emulator logs are fine; Calium is verified on emulators only.

## Pull requests

- Keep the change limited to one bug and one area.
- Run `./gradlew :composeApp:testAndroidHostTest -Pnuvio.android.distribution=full` and describe
  the result. A CI run is not a substitute for stating what you ran.
- Do not change product or UI behaviour beyond the reported bug.
- Do not add secrets, keystores, production endpoints, or environment files.
- Do not modify release, store, or publishing configuration.
- Do not test or request testing on physical devices; emulator verification is the project rule.

## Licensing of contributions

By submitting a pull request you confirm that you wrote the change or have the right to submit it,
and you agree that it is provided under GPL-3.0, the license of this repository. Do not submit
third-party code or assets whose license is incompatible with GPL-3.0.

## Security

Do not open a public issue for a vulnerability. Use the repository's private vulnerability
reporting feature instead. Never include credentials or user data in a report.
