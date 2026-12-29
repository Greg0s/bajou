# Magicwand

Android app to sort, organise and lighten photos and videos without losing their date or location.

- `core`: rules without any Android dependency.
- `trial`: trial app. It compresses copies, never touches the originals, and measures size, fidelity, duration and kept metadata.

```bash
./gradlew :core:test                    # fast tests
./gradlew :trial:assembleRelease        # optimised APK, the one to use when measuring durations
./gradlew :trial:pixelDebugAndroidTest  # emulator tests, also run by GitHub Actions on every push
```

`trial/trial.keystore` only signs test builds. The Play Store key must never be added to the repository.
