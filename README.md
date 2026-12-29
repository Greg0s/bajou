# Magicwand

Android app to sort, organise and lighten photos and videos without losing their date or location.

- `app`: the app.
- `core`: rules without any Android dependency.
- `data`: access to the photos of the phone, and the memory of decisions.
- `trial`: trial app. It compresses copies, never touches the originals, and measures size, fidelity, duration and kept metadata.

```bash
./gradlew :core:test                                            # rules, in seconds
./gradlew :data:testDebugUnitTest :app:verifyRoborazziDebug     # database, flows and screenshots, without a phone
./gradlew assembleRelease                                       # APKs of the app and of the trial app
./gradlew pixelDebugAndroidTest                                 # emulator tests, also run by GitHub Actions on every push
```

The structure and its reasons are in [docs/architecture.md](docs/architecture.md).

`trial/trial.keystore` only signs test builds. The Play Store key must never be added to the repository.
