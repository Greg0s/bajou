# Architecture

The project is written mostly by AI, so the structure favours two things: a mistake fails within seconds, and a wrong dependency does not compile.

## Modules

| Module | Contains | May use |
| --- | --- | --- |
| `core` | Every rule: lots, decisions, undo, sorted months, JPEG surgery, quality scores, compression settings and estimates. Pure Kotlin. | nothing |
| `data` | MediaStore, the Room database, the system trash, pictures, permissions, the compression engine. | `core` |
| `app` | Screens, view models, navigation, texts. | `core`, `data` |
| `trial` | Runs the engine of `data` on the test folders of a plugged phone and writes measurements. | `core`, `data` |

`core` declares the interfaces (`MediaLibrary`, `DecisionStore`), `data` implements them, `app` receives them through `Services`. The fakes live in `core/src/testFixtures`.

## How sorting works

1. `MediaLibrary.items` lists the files, `DecisionStore.history` lists the decisions.
2. `overview()` combines both into the `Overview` that every screen shows. It is recomputed, never saved, so it cannot disagree with the phone.
3. `Triage.decide()` only saves a decision. Files leave in one place, the review screen, through a system request that Android itself asks the person to confirm.
4. After the answer, the library is read again. Only files that really left are counted.

A sorted month is saved, because it must stay sorted when a photo is added to it later.

## The room

`RoomState` (`core`) says what the room shows, from the same files as everything else:

| In the room | Means |
| --- | --- |
| Books | sorted months |
| Boxes | lots still to sort |
| Photos on the floor | files that arrived after the last sorted month |
| Lamp and string lights | everything older is sorted |
| Bajou's cheeks | how much is left |
| Frames | photos the person hung (`Wall`) |

New files only add boxes and floor photos: they never take a book or a frame away (`RoomStateTest`).

`ui/Room.kt` draws the empty room, by day or in the evening, then one picture per thing, each with its own shadow. `ui/RoomArt.kt` and the `room_*` pictures are generated: do not edit them by hand. The Blender sources are kept with the design files, outside the repository. The shelf holds 14 books and the floor 7 boxes; beyond that the room is full and the texts carry the exact counts.

## Adding a feature

A feature is a tile on the home screen and the screens behind it. Several are built at the same time, so each one stays in its own files:

1. Rules in `core/<feature>`, access to files in `data`, screens in `app/ui/<feature>`, texts in `strings_<feature>.xml`.
2. A function `fun myFeature(services: Services) = Feature(...)`, and one line in `features()` (`Features.kt`). The tile, the navigation and the extra pieces of the sorting screen follow from it.
3. Changing files the app did not create needs the person's agreement: `services.requests.edit(items)` shown by `rememberSystemQuestion`. At most `MediaRequests.MAX_ITEMS` files at once.
4. Rewrite a file in place, so that its `MediaKey` and the decisions about it stay valid. Then call `library.refresh()`.
5. Something to remember goes in the feature's own database, never in `DecisionDatabase`: two branches must not fight over one schema version.

`SelectableTile`, `MediaPicture`, `ScreenHeader`, `MainButton`, `BlurredRoom` and `Modifier.glass` cover most screens.

## How near-identical photos are compared

1. `SimilarPhotos.found` groups the photos still to sort: first by time (`sittings`), then by look (`Thumbprint`, 16 × 16 colors, saved in `PrintDatabase`). Only photos taken within a minute of each other are ever read.
2. `FaceDetector` finds the faces with YuNet, a model of 212 KB run by `YuNet.kt` in plain Kotlin.
3. `people()` follows each person from photo to photo by place and look, and marks the faces that change. Nobody is recognized.
4. The person chooses, and `Triage.decide()` saves the verdicts like any other.

The thresholds lean the same way: when in doubt, a face is shown.

## How compression works

1. `CompressionSettings` says what the person wants: one goal (quality, weight or raw setting) and limits. `estimate()` guesses the result from the index alone.
2. `CompressionEngine.compress()` writes a lighter version into a separate file, reads it back and compares it with what was expected. It only reads the original.
3. Anything unusual ends in a `SkippedException` with a reason. A file left alone is always better than a damaged one.

Photos: the main picture is encoded again, every other byte is copied (`JpegContainer`). What the person asks to remove is blanked in place, so that no offset inside the file moves. Videos: Media3 with the phone's hardware encoder; the sound is copied unless asked otherwise. The thresholds of `QualityLevel` come from measurements on a Pixel 9, do not change them without new ones.

## Dates and places

- `core/details` reads and edits the date and place inside JPEG, PNG, HEIC and MP4 files. `DetailsFile.edit` returns the few bytes to write, after checking the result as if it were written. Any doubt gives a `SkipReason`, and the file is left alone.
- `SafeWriter` saves the bytes about to be replaced before it touches a file. After a power cut, the feature offers to put the file back before anything else.
- Android does not list places, so `DeviceDetails` opens each camera photo once and remembers the result in its own `PlaceDatabase`.
- `placeGaps` groups photos without a place and suggests the one of photos taken around the same time.
- `core/map` holds a map of the world and 235,000 towns, bundled in the app (about 9 MB in the APK), so that choosing a place needs no internet access. It shows towns and main roads, not streets: for more precision the person taps one of their own photos or pastes coordinates. `tools/map/build.py` rebuilds both files.

## Tests

| What | Where | Runs |
| --- | --- | --- |
| Rules | `core/src/test` | locally, seconds |
| Database, permissions | `data/src/test` (Robolectric) | locally |
| Whole flow on fakes, privacy | `app/src/test` (Robolectric) | locally |
| Look of each screen | `app/src/test/screenshots` (Roborazzi) | locally, compared with the reference pictures |
| Real MediaStore, trash and encoders | `app/src/androidTest`, `data/src/androidTest`, `trial/src/androidTest`. Shared files in `data/src/deviceFixtures` | GitHub Actions emulator |

- Fakes, not mocks. A fake of a `data` class goes through the same steps as the real one in a `data` test.
- `PrivacyTest` fails if a library adds a permission, internet included.

## Choices

- **Navigation 3**: the back stack is a plain list the app owns.
- **Room 3** with the system's SQLite. Schemas are committed in `data/schemas`; any change needs a migration and its test.
- **No dependency injection library**: `Services` is one small class. Reconsider Hilt when workers or many scopes appear.
- **No image library**: thumbnails come from Android, and `MediaImages` is easy to replace.
- **Faces without a library**: ML Kit sends usage data to Google and ONNX Runtime asks for internet access, both against the privacy rule. The network is small enough for plain Kotlin, tested against the original's answers. `third_party/yunet` holds its license and the conversion script.
- **Haze** blurs the room behind the glass panes.
- **Look**: colors, glass and type live in `ui/Theme.kt`, the room in `ui/Room.kt`, texts and the name in `strings.xml`, pictures in `drawable-nodpi`. Font licenses are in `third_party/fonts`.
