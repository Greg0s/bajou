# Magicwand

Android app (Kotlin, Jetpack Compose, Media3) that sorts and compresses a person's photos and videos. The UI and docs are in French. The repo currently holds a trial app that only writes copies.

## Rules that must never break
- Never modify or delete an original before its replacement has been re-read and checked.
- Date, location, orientation, HDR gain map and motion video survive compression by default. When unsure, skip the file and say why.
- Everything runs on the device. No account, no analytics, no "all files access" permission.

## Layout
- `core`: pure Kotlin, no Android imports. Put every rule that can be tested without a phone here.
- `app`: Android code and screens. `app/src/androidTest` runs against the real MediaStore.

## Checks
- `./gradlew :core:test` after any change in `core` (seconds).
- `./gradlew :app:lintDebug :app:assembleRelease` before pushing.
- `./gradlew :app:pixelDebugAndroidTest` needs KVM. GitHub Actions runs it on every push and prints the results in the job log.
- Fix a bug by first adding a test that fails because of it.
- Video encoder speed and quality can only be judged on a real phone, from the app's shared report on a release build.
