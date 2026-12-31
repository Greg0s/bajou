# Bajou

Android app (Kotlin, Jetpack Compose, Media3) that sorts and compresses a person's photos and videos. The UI is in French. Everything else in the repo is in English: code, comments, docs, branches, commits, pull requests. Translate older French comments and docs when you touch them. `docs/architecture.md` explains the structure: read it before adding a module, a dependency or a screen.

## Rules that must never break
- Never modify or delete an original before its replacement has been re-read and checked.
- Date, location, orientation, HDR gain map and motion video survive compression by default. When unsure, skip the file and say why.
- Everything runs on the device. No account, no analytics, no "all files access" permission.

## Layout
- `core`: pure Kotlin, no Android imports. Put every rule that can be tested without a phone here. Shared fakes are in `core/src/testFixtures`.
- `data`: MediaStore, database, system trash. Implements the interfaces of `core`.
- `app`: the real app. Screens take a state and callbacks; view models only call `core` interfaces. Texts go in `strings.xml`, colors in `ui/Theme.kt`.
- `shrunk`: emulator test of the release build of `app`, whose unused code is removed. Add a step there for anything only reached by name (JNI, bundled files, saved classes).
- `trial`: trial app that measures compression on copies. It has no screen of its own and keeps its former name `fr.magicwand.essai` and the `magicwand-test` folders, already on the test phone.

## Checks
- `./gradlew :core:test` after any change in `core` (seconds).
- `./gradlew :data:testDebugUnitTest :app:verifyRoborazziDebug` after any change in `data` or `app`. The second one runs every `app` test and compares screens with `app/src/test/screenshots`.
- While working on one screen, `./gradlew :app:verifyRoborazziDebug --tests '*Folders*'` runs only its tests. Run everything before pushing.
- After a wanted visual change: `./gradlew :app:recordRoborazziDebug`, look at every changed picture, commit them.
- `./gradlew lintDebug assembleRelease` before pushing.
- `./gradlew pixelDebugAndroidTest` needs KVM. GitHub Actions runs it on every push and prints the results in the job log.
- Fix a bug by first adding a test that fails because of it.
- On a phone plugged in by USB, `adb shell am start -n fr.magicwand.essai/.BenchActivity` measures every setting on the phone's `magicwand-test` folders. Results land in `Android/data/fr.magicwand.essai/files/bench`; `report.txt` ends with `DONE`.
- `SafetyActivity` does the same for what rewrites files: it replaces copies placed in `Pictures/bajou-check` and edits their date and place. Its comment gives the commands. `trial/compare.py` then compares each file with its original on the computer.
- Video encoder speed and quality can only be judged on a real phone, from the app's shared report on a release build.

## Git
- Commits: `<gitmoji> <type>(<scope>): <description>`, imperative. ✨ feat, 🐛 fix, ♻ refactor, ✅ test, 📝 docs, 🔧 chore, ⚡ perf, 👷 ci, 💄 style, 🔥 remove.
- One logical change per commit. The body says why.
- One branch per task from `main`, named after the subject (`feat/...`, `fix/...`), one pull request per task. Merge it yourself once every check has passed, never before. Never push to `main` directly.
- Never mention Claude or link to it in commits, pull requests or branch names: no co-author, session link or "Generated with" line.
- A new version: raise `versionCode` and `versionName`, and describe it at the top of `CHANGELOG.md` for the people who use the app. Once merged, GitHub Actions publishes the release with its APK.
- Never commit secrets or personal media.
