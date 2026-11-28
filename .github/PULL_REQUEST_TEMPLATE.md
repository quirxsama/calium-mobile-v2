## Summary

<!-- One bug, one change. What does this fix? -->

## Linked issue

<!-- Required for behaviour changes. Write "No linked issue: <reason>" otherwise. -->

## Scope check

- [ ] This fixes one reported bug in one area.
- [ ] It does not add a feature, redesign UI, or change product direction.
- [ ] It does not add dependencies, secrets, keystores, production endpoints, or env files.
- [ ] It does not touch release, signing, store-feed, or publishing configuration.
- [ ] It was verified on an emulator, not a physical device.

## Tests run

```text
./gradlew :composeApp:testAndroidHostTest -Pnuvio.android.distribution=full
```

<!-- Paste the result summary. Add the fixture build if the change touches packaging. -->

## Licensing

- [ ] I wrote this change or have the right to submit it, and I license it under GPL-3.0.
