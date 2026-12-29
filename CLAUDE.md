# Magicwand

Android app (Kotlin, Jetpack Compose, Media3) that sorts and compresses a person's photos and videos. The UI is in French. Everything else in the repo is in English: code, comments, docs, branches, commits, pull requests. Translate older French comments and docs when you touch them. The repo currently holds a trial app that only writes copies.

## Rules that must never break
- Never modify or delete an original before its replacement has been re-read and checked.
- Date, location, orientation, HDR gain map and motion video survive compression by default. When unsure, skip the file and say why.
- Everything runs on the device. No account, no analytics, no "all files access" permission.

## Layout
- `core`: pure Kotlin, no Android imports. Put every rule that can be tested without a phone here.
- `trial`: trial app that measures compression on copies (package `fr.magicwand.essai`). `trial/src/androidTest` runs against the real MediaStore.

## Checks
- `./gradlew :core:test` after any change in `core` (seconds).
- `./gradlew :trial:lintDebug :trial:assembleRelease` before pushing.
- `./gradlew :trial:pixelDebugAndroidTest` needs KVM. GitHub Actions runs it on every push and prints the results in the job log.
- Fix a bug by first adding a test that fails because of it.
- On a phone plugged in by USB, `adb shell am start -n fr.magicwand.essai/.BenchActivity` measures every setting on the phone's `magicwand-test` folders. Results land in `Android/data/fr.magicwand.essai/files/bench`; `report.txt` ends with `DONE`.
- Video encoder speed and quality can only be judged on a real phone, from the app's shared report on a release build.

## Git
- Commits: `<gitmoji> <type>(<scope>): <description>`, imperative. ✨ feat, 🐛 fix, ♻ refactor, ✅ test, 📝 docs, 🔧 chore, ⚡ perf, 👷 ci, 💄 style, 🔥 remove.
- One logical change per commit. The body says why.
- One branch per task from `main`, named after the subject (`feat/...`, `fix/...`), one pull request per task. Merge it yourself once every check has passed, never before. Never push to `main` directly.
- Never mention Claude or link to it in commits, pull requests or branch names: no co-author, session link or "Generated with" line.
- Never commit secrets or personal media.
