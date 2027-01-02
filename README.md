<div align="center">

<img src="app/src/main/res/drawable-nodpi/hamster_light.webp" width="160" alt="Bajou, an orange hamster">

# Bajou

**Sort, lighten and organise your photos and videos. Everything stays on your phone.**

[![Checks](https://github.com/Greg0s/bajou/actions/workflows/checks.yml/badge.svg?branch=main)](https://github.com/Greg0s/bajou/actions/workflows/checks.yml)
[![Release](https://img.shields.io/github/v/release/Greg0s/bajou?label=release)](https://github.com/Greg0s/bajou/releases/latest)
![Android 12+](https://img.shields.io/badge/Android-12%2B-5B5FA8)

[Download](https://github.com/Greg0s/bajou/releases/latest) · [What changed](CHANGELOG.md) · [Architecture](docs/architecture.md)

</div>

Bajou is an Android app that makes room on a phone without losing what matters. Its hamster lives in a room that follows the real state of the phone: boxes leave as photos get sorted, books and frames come in. The interface is in French and English.

> [!NOTE]
> Bajou is in development and not on the Play Store yet. Keep a backup of your photos while you try it.

| | | | |
| :---: | :---: | :---: | :---: |
| <img src="app/src/test/screenshots/home-halfway.png" width="200" alt="Home screen: Bajou in its room, with boxes left to sort"> | <img src="app/src/test/screenshots/compress.png" width="200" alt="Compression presets, with the space each one frees"> | <img src="app/src/test/screenshots/choose-family.png" width="200" alt="Close-ups of each face across four near-identical photos"> | <img src="app/src/test/screenshots/result.png" width="200" alt="Result of a compression: 7.4 GB freed"> |
| Home | Lighten | Near-identical photos | Result |
| <img src="app/src/test/screenshots/sort-with-folders.png" width="200" alt="A photo to keep, discard or put in a folder"> | <img src="app/src/test/screenshots/folders.png" width="200" alt="Folders, and what is left to put in order"> | <img src="app/src/test/screenshots/dates-picker-france.png" width="200" alt="Choosing the place of a photo on a map"> | <img src="app/src/test/screenshots/routines.png" width="200" alt="Night, weekly and right after routines"> |
| Sort | Folders | Dates and places | Routines |

## What it does

- **Sort.** Keep or discard month by month, undo at any time, and check everything before it goes to the trash.
- **Lighten.** Presets for photos and videos, a before and after view, and a pro mode to set the quality, weight or bitrate. Date, place, orientation, HDR and motion photos are kept by default.
- **Choose among near-identical photos.** Faces that change from one photo to the next are shown side by side, in close-up.
- **Organise.** Put photos and videos into folders, while sorting or afterwards.
- **Fix dates and places.** Pick a place on a map that works offline, or take the one of another photo.
- **Let it run.** Compress at night while the phone charges, get a weekly reminder to sort, or lighten new photos in one tap.

At the recommended setting, ten photos lost 54 % of their weight and two videos 67 % and 71 %, with no difference seen at full size (measured on a Pixel 9).

## What it promises

- An original is only replaced once its lighter version has been read back and checked. It then stays in the system trash for 30 days, unless you empty it sooner. You can also keep the originals and get light copies next to them.
- When a file cannot be compressed without losing something, it is left alone and the app says why.
- No account, no analytics. The app does not even ask for internet access, and [a test](app/src/test/kotlin/fr/bajou/app/PrivacyTest.kt) fails if a library adds it.

## Install

Bajou needs Android 12 or later.

1. On the phone, download the `.apk` file of the [latest release](https://github.com/Greg0s/bajou/releases/latest).
2. Open it, and allow your browser to install apps if Android asks.

A new version installs over the previous one and keeps your decisions.

> [!WARNING]
> These builds are signed with a test key that is public in this repository, so anyone could sign a build that Android accepts as an update. Only install APKs from the releases of this page. The Play Store version will have its own private key: moving to it will mean uninstalling the test version.

### Known limits

- Photos stay in their format, JPEG, PNG or HEIC, and videos become MP4. HEIC photos with more than 8 bits per color are left alone, and so are iPhone videos with a depth map or spatial sound.
- Android only lets the night routine rewrite files once the app has been opened since the last restart.

## Development

The project needs JDK 21 and the Android SDK. Kotlin, Jetpack Compose and Media3, in four modules:

| Module | Contains |
| --- | --- |
| [`core`](core) | The rules, in pure Kotlin, tested without a phone |
| [`data`](data) | Access to the photos of the phone, the database and the compression engine |
| [`app`](app) | The app |
| [`trial`](trial) | A trial app that measures compression on copies |

```bash
./gradlew :core:test                                            # rules, in seconds
./gradlew :data:testDebugUnitTest :app:verifyRoborazziDebug     # database, flows and screenshots, without a phone
./gradlew lintDebug assembleRelease                             # lint, and the APKs of the app and of the trial app
./gradlew pixelDebugAndroidTest                                 # emulator tests, need KVM
```

GitHub Actions runs all of them on every push. [docs/architecture.md](docs/architecture.md) explains the structure and its reasons, and [CLAUDE.md](CLAUDE.md) the conventions.

### Release

1. Raise `versionCode` and `versionName` in [`app/build.gradle.kts`](app/build.gradle.kts).
2. Describe the version at the top of [CHANGELOG.md](CHANGELOG.md).
3. Merge into `main`. Once every check has passed, GitHub Actions publishes the release with its APK.

The Play Store key must never be added to the repository.

## Credits

- [mozjpeg](third_party/mozjpeg) and [kvazaar](third_party/kvazaar) encode photos, [YuNet](third_party/yunet) finds faces.
- The map uses [Natural Earth](https://www.naturalearthdata.com) and [GeoNames](https://www.geonames.org) ([details](third_party/licenses/map.txt)).
- Fonts: Bricolage Grotesque and Figtree ([licenses](third_party/licenses)).

## License

No license has been chosen for Bajou yet: its code can be read here, but not reused. Third-party parts keep their own licenses, in [`third_party/licenses`](third_party/licenses).
