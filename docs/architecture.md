# Architecture

The project is written mostly by AI, so the structure favours two things: a mistake fails within seconds, and a wrong dependency does not compile.

## Modules

| Module | Contains | May use |
| --- | --- | --- |
| `core` | Every rule: lots, decisions, undo, sorted months, JPEG surgery, quality scores, compression settings and estimates. Pure Kotlin. | nothing |
| `data` | MediaStore, the Room database, the system trash, pictures, permissions, the compression engine. | `core` |
| `app` | Screens, view models, navigation, texts. | `core`, `data` |
| `trial` | Runs the engine of `data` on the test folders of a plugged phone and writes measurements. | `core`, `data` |
| `shrunk` | One emulator test that uses the release build of `app` from outside, like a person. | nothing of `app` |

`core` declares the interfaces (`MediaLibrary`, `DecisionStore`), `data` implements them, `app` receives them through `Services`. The fakes live in `core/src/testFixtures`.

## How sorting works

1. `MediaLibrary.items` lists the files, `DecisionStore.history` lists the decisions.
2. `overview()` combines both into the `Overview` that every screen shows. It is recomputed, never saved, so it cannot disagree with the phone.
3. `Triage.decide()` only saves a decision. Files leave in one place, the review screen, through a system request that Android itself asks the person to confirm, unless they turned on "manage media" for the routines.
4. After the answer, the library is read again. Only files that really left are counted.

The same lot can be sorted in two ways, `SortMode`: a grid (`GridScreen`), where what is touched is discarded, or one by one (`SortPile`). Both read and write the same decisions, so a person can go from one to the other at any time, and `SortModeStore` remembers the last one used. In the grid, the rest is kept in one go (`SortActions.keepRest`), and only once the person has seen the end: nothing is decided about a photo that never showed.

`ZoomablePicture` looks closer at a photo and `VideoPicture` plays a video in place, for any screen. `LargeView` puts a list of files in full screen with both, and the button of the screen behind. Both read nothing large before the person asks: the sharp picture (`MediaImages.sharpest`) stays out of the shared memory, and the player exists only while its video is on screen. Sound is off until asked, and the music of another app goes on until then.

A sorted month is saved, because it must stay sorted when a photo is added to it later.

A library can hold 20,000 files, so what is computed from all of them follows two rules, checked by `MainThreadTest` and `TriageTest`:

- Never on the main thread. A flow collected by a screen runs there unless it ends with `flowOn(Dispatchers.Default)`.
- Once for everyone. `Triage.overview` and `Filing.folders` are shared between the screens. The shared state can be a moment late: code that decides from it reads the store again.

Saving a decision makes all of this run again: save many decisions with one `Triage.decide(items, verdict)`, never in a loop.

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

New files only add boxes and floor photos: they never take a book or a frame away (`RoomStateTest`). Every screen that shows the room passes this state unchanged, light included: a different room elsewhere looks like a mistake.

`ui/Room.kt` draws the empty room, by day or in the evening, then one picture per thing. A thing is whole, even where something hides it, and carries no shadow: its shadow (`_shade`) and the piece of the room it is sunk into (`_front`) are pictures of their own that stay in place when it moves (`RoomThingsTest`). `ui/RoomArt.kt` and the `room_*` pictures are generated: do not edit them by hand. The Blender sources (`layersW.py` renders, `things.py` separates a thing from its shadow, `packW.py` writes the pictures and `RoomArt.kt`) are kept with the design files, outside the repository. The shelf holds 14 books and the floor 7 boxes; beyond that the room is full and the texts carry the exact counts.

The room is alive, within limits. `ui/RoomLife.kt` holds the slow movements (Bajou breathing and blinking, leaves, light) as plain functions of time, `ui/RoomTouch.kt` the short answer of each thing that is touched. Touches add up, softly limited: a new one never restarts the movement of the one before. A finger that slides on Bajou strokes it, and the page only scrolls when the finger started elsewhere (`StrokesTest`). They only move pictures at drawing time: 30 times a second for the slow movements, every frame for an answer. And nothing is drawn any more after 30 seconds without a touch. `SmoothnessTest` measures this on the emulator.

## Languages

Bajou speaks French and English, and follows the phone until the person picks one in the settings (`Language.kt`). A phone in any other language gets English.

- Since Android 13 the system keeps the choice and restarts the screens. On Android 12, `LanguageChoice` keeps it and `MainActivity` applies it. It stays out of the backup: a new phone has its own language.
- A text that exists in one language only fails `lintDebug`.
- Dates, sizes and numbers go through `Format.kt` and `DatesFormat.kt`, which follow the same language as the texts. Never format one with the phone's own locale: a phone in Spanish would mix both.
- Outside of a screen, such as in a notification, read texts from `inAppLanguage()` and format with its `locale`: with every screen closed, the app may be back in the language of the phone.
- `places.bin` holds the French names of towns and regions, `english.txt` what reads differently in English. A search finds both.
- Names already given by the person, such as folders and presets, are never translated.

## Motion and rewards

The app has to feel like a tidy room: soothing first.

- Durations, curves, page changes and the press of a button live in `ui/Motion.kt`. Use them instead of new values.
- A tap gets a soft press, nothing more. Falling confetti (`Celebrate` with `big`) are kept for big successes: everything older is sorted, or 1 GB freed at once.
- Emptying the trash has its own scene, `FreedScreen`: Bajou lets go of the prints it kept in its cheeks and the space comes back on the bar. It counts the bytes Android really freed, and a touch goes straight to its end.
- Bajou only wears its scarf in the evening room, once everything older is sorted.
- What comes next is already there before the current thing leaves: the old page stays under the new one, the next photo under the one being sorted.
- Opening: Android shows Bajou on the color of the wall (`Theme.App`), then `Curtain.kt` takes over at the same place and Bajou goes to its spot in the room. It leaves as soon as the photos are known, and only speaks after 600 ms.
- Home fits a phone screen without scrolling, system bars included (`homeFitsBetweenTheSystemBars`): keep the details on tiles to one line. Where it cannot fit, `RoomPage` moves the panel over the room.
- The photos on the wall are a detail: no button leads to them. Touching a frame on the home screen offers to change it for a few seconds (`WallFrames.kt`), and one empty frame waits while a kept photo can still hang. Screen readers get the same through invisible buttons over the frames.
- Nothing reacts to the tilt of the phone.
- Final actions of a panel must not all look the same: one main button, then tiles with icons (`NextStep.icon`).

## How folders work

1. `folders()` in `core/folders` places every file: the person's folders, what is left to put in order, and the rest. Like the overview, it is computed and never saved.
2. While sorting, a folder is only a plan, saved in `FolderStore`. It counts once the file is kept, so undoing or discarding needs nothing more.
3. `Filing.move()` moves files after Android has asked the person. `MediaMover` renames them through MediaStore: the id, the content and the dates stay, and a name already taken gets a number. Android refuses to rename files out of `Android/media/<app>`, where WhatsApp keeps its photos: those are copied, compared with the original, and only then is the original deleted. Each file is read again before its plan is dropped.
4. Deleting a folder means sending its photos and videos to the system trash, after a dialog that says what stays: the app cannot see other files, nor remove the directory. `TrashRunner` asks Android as many times as its limit requires, and the folder leaves the list only once it is empty. The camera's folder cannot be deleted whole.

New folders go in `Pictures/`, the only place besides `DCIM/` where Android accepts both photos and videos.

## How the backup works

1. `Memory.gather()` reads every store into a `Backup`: decisions, sorted months, compressed files, folders, presets, routines, frames, files left without a place or left alone by compression. No photo, and no place where one was taken. `BackupFile` turns it into a small compressed text file, whose name and place the person picks in Android's own screen.
2. `BackupPlace` reads the file again before calling it saved, and refuses a file cut short or damaged as a whole.
3. `Memory.restore()` finds the files again by their key after a reinstall, and by name, size and date on another phone. In doubt a file is left to sort. What was decided here since wins, and doing it twice changes nothing.
4. `Meeting` offers it once, on the very first opening.

Something new to remember goes in `Backup`, `Memory` and `BackupFile`, on a line of its own: older versions skip the lines they do not know. Android's own backup stays off: it would go through an account.

## Adding a feature

A feature is a tile on the home screen and the screens behind it. Several are built at the same time, so each one stays in its own files:

1. Rules in `core/<feature>`, access to files in `data`, screens in `app/ui/<feature>`, texts in `strings_<feature>.xml`, once in `values` (English) and once in `values-fr`.
2. A function `fun myFeature(services: Services) = Feature(...)`, and one line in `features()` (`Features.kt`). The tile, the navigation and the extra pieces of the sorting screen follow from it.
3. Changing files the app did not create needs the person's agreement: `services.requests.edit(items)` shown by `rememberSystemQuestion`. At most `MediaRequests.MAX_ITEMS` files at once.
4. Rewrite a file in place, so that its `MediaKey` and the decisions about it stay valid. Then call `library.refresh()`.
5. Something to remember goes in the feature's own database, never in `DecisionDatabase`: two branches must not fight over one schema version.

`SelectableTile`, `MediaPicture`, `ScreenHeader`, `MainButton`, `BlurredRoom` and `Modifier.glass` cover most screens.

## How copies are found

A copy is a file with exactly the same bytes as another, anywhere in the library, sorted or not. A photo that a messaging app compressed again is not one.

1. `Copies.found` groups the files by weight, which the index already gives. Only files that weigh the same are opened.
2. `fingerprint()` reads at most 192 KB of each: both ends and four parts in between. `CopyDatabase` keeps the result until the file changes.
3. Files that still look alike are read whole (`wholePrint`) before they show, and the result is kept in the same way: a group on screen is certain.
4. `keepFirst` proposes the copy to keep. The person can keep another one, or several: that group is then left alone until a new copy arrives.
5. `Copies.settle()` compares each copy once more with one that stays, as a file may have changed meanwhile, then marks it to discard. Files only leave through the review screen, like any other.

## How near-identical photos are compared

1. `SimilarPhotos.found` groups the photos still to sort: first by time (`sittings`), then by look (`Thumbprint`, 16 × 16 colors, saved in `PrintDatabase`). Only photos taken within a minute of each other are ever read.
2. `FaceDetector` finds the faces with YuNet, a model of 212 KB run by `YuNet.kt` in plain Kotlin.
3. `people()` follows each person from photo to photo by place and look, and marks the faces that change. Nobody is recognized.
4. `app/ui/choose` shows the whole photos, to slide through without choosing, above the close-ups, with a face that was not found cut out where it should be. The person chooses, and `Triage.decide()` saves the verdicts like any other.

The thresholds lean the same way: when in doubt, a face is shown.

## How compression works

1. `CompressionSettings` says what the person wants: one goal (quality, weight or raw setting) and limits. `estimate()` guesses the result from the index alone. The person takes every file, or picks some in `PickScreen`, where `pickGroups()` puts thousands of files in months or folders.
2. `CompressionEngine.compress()` writes a lighter version into a separate file, reads it back and compares it with what was expected. It only reads the original.
3. Anything unusual ends in a `SkippedException` with a reason. A file left alone is always better than a damaged one.

4. `CompressionJob` runs a plan file after file in the application's scope, and `CompressionService` keeps the app alive meanwhile. Anything that compresses on its own, routines included, must go through this job: two runs at once could touch the same file.
5. `MediaReplacer` first copies the original into the system trash and reads the copy back, then rewrites the file in place and reads it back too. A note on disk covers the rewriting: after a crash, the original is put back at the next start. The repair reads the original whole before it opens the photo, as opening it to write empties it, and leaves a finished replacement alone (`MediaReplacerCrashTest` stops the app at every step). Once the app was stopped by force or the phone restarted, Android refuses the repair until the person agrees again: the original leaves the trash at once, and `RepairCutReplacement` asks when the app opens. With `Originals.Keep`, `addCopy()` adds the lighter version next to the original instead, as `name-bajou.jpg`: Android has nothing to ask, and neither file is offered again. The choice applies to everything: nights stay paused meanwhile, as they are there to free space, and the notification about new photos offers copies.
6. `CompressionStore` remembers the files already handled, which are never offered again, the person's presets, and how long the phone may work on a photo (`PhotoEffort`), which applies to every preset. It also keeps the files the person left alone (`leftAlone`, a `SetAsideStore`): unlike the handled ones, they can be brought back. Everything that offers or runs a compression must read `settled`, which joins both.
7. `Outputs` says where lighter files go: the folder of the original, or one folder for photos and one for videos. `CompressionJob` reads it itself, so nights and notifications follow it too. A replaced file is moved only once it is finished and marked as handled, with the same `MediaMover` as everywhere else, so a move that fails leaves a good file in its old folder. Android reads a rewritten file again a moment later: `settle()` waits for it, as moving the file meanwhile could make it lose its id.

Photos: the main picture is encoded again, every other byte is copied (`JpegContainer`). What the person asks to remove is blanked in place, so that no offset inside the file moves. Videos: Media3 with the phone's hardware encoder; the sound is copied unless asked otherwise. A `.mov` file keeps its name, but its content becomes MP4, which every player reads the same way. What iPhones write about the place, the time zone and the camera (`VideoLabel`) is copied and checked, as Android itself does not read it. Media3 only writes the picture and the sound: `ExtraTracks` then copies the other tracks byte for byte, such as the movements of the phone in videos of a Pixel. A video whose extra tracks are unusual is left alone. The thresholds of `QualityLevel` come from measurements on a Pixel 9, do not change them without new ones.

PNG pictures, mostly screenshots, stay PNG (`PngPhoto`, plain Kotlin). JPEG would blur text, and a palette of 256 colors shows bands in photos. Instead, each color may move by a few steps out of 255 (`QualityLevel.tolerance`) where that makes the description of the picture repeat itself. Plain areas do not move at all, and the result is compared with the original pixel by pixel. The limit on the picture size does not apply to them.

Two encoders write JPEG pictures, and the person chooses: the phone's own (`PhotoEffort.Fast`), or mozjpeg (`Thorough`), lighter and slower for the same quality. Each one has its own quality scale and its own thresholds (`JpegEncoder.fidelity`).

HEIC photos, the format of iPhones, stay HEIC (`HeicPhoto`): only the tiles of the main picture change, and the table of the file is written again around them. Exif data, HDR gain map, depth map and rotation are copied. kvazaar encodes the tiles, with a fixed step per `QualityLevel`: for H.265, the same step gives the same quality on every photo. The limit on the picture size does not apply to them, and their gain map always stays. Anything unusual, such as 10 bits per color, is refused.

## Dates and places

- `core/details` reads and edits the date and place inside JPEG, PNG, HEIC and MP4 files. `DetailsFile.edit` returns the few bytes to write, after checking the result as if it were written. Any doubt gives a `SkipReason`, and the file is left alone.
- `SafeWriter` saves the bytes about to be replaced before it touches a file. After a power cut, the feature offers to put the file back before anything else.
- Android does not list places, so `DeviceDetails` opens each camera photo once and remembers the result in its own `PlaceDatabase`.
- `placeGaps` groups photos without a place and suggests the one of photos taken around the same time. `SetAsideStore` remembers the files the person wants to leave without a place: they are never suggested again, unless the person asks for them back.
- `core/map` holds a map of the world and 235,000 towns, bundled in the app (about 9 MB in the APK), so that choosing a place needs no internet access. It shows towns and main roads, not streets: for more precision the person taps one of their own photos or pastes coordinates. `tools/map/build.py` rebuilds these files.
- `FilesInUse` keeps an edit and a compression away from the same file, and compression away from a file whose edit was cut short.

## How routines work

`Routines` (`core`) says what each one does, `RoutineScheduler` (`app`) tells Android when to wake it up. No routine ever throws a file away.

| Routine | Woken up by | Does |
| --- | --- | --- |
| `Night` | a daily job, phone charging and unused | compresses files older than 30 days with the chosen preset |
| `Weekly` | an alarm, around the chosen day and time (Sunday 21:00 at first) | a notification, only if something is left to sort |
| `RightAfter` | a job that watches MediaStore | a notification; one tap compresses (`LightenActivity`) |

What Android allows shapes the rest. Checked on Android 14:

- A file of another app can only be rewritten after a request made from a screen, even with the "manage media" access (`MANAGE_MEDIA`). That access only removes the question. This is why `RightAfter` needs a tap.
- Once accepted, a file stays writable until the phone restarts, even with the app closed. So `UnlockForNights` asks for the files of the coming nights each time the app is shown, 1,000 at most, and only when no question would appear.
- After a restart, nights find nothing writable. They say so in a notification, once a week at most, until the app is opened.
- A job can be stopped after ten minutes: videos over five minutes are left to the person. The limit is a guess, to be measured on a phone.
- Nights always leave a tenth of the phone free, as originals stay 30 days in the trash.

With `MANAGE_MEDIA` on, Android also stops confirming the other requests of the app, the trash included. The review screen is then the only confirmation: never send anything to the trash without one.

## Tests

| What | Where | Runs |
| --- | --- | --- |
| Rules | `core/src/test` | locally, seconds |
| Database, permissions | `data/src/test` (Robolectric) | locally |
| Whole flow on fakes, privacy | `app/src/test` (Robolectric) | locally |
| Look of each screen | `app/src/test/screenshots` (Roborazzi) | locally, compared with the reference pictures |
| Real MediaStore, trash and encoders | `app/src/androidTest`, `data/src/androidTest`, `trial/src/androidTest`. Shared files in `data/src/deviceFixtures` | GitHub Actions emulator |

- On GitHub, fast tests, builds and emulators run side by side. A run on `main` saves the result of every task, and a branch only redoes what it changed. A test whose inputs did not change is not run again.
- A test never waits a fixed time in `app/src/test`: it waits for what it expects, with `PATIENCE` as the limit.
- An emulator test removes the files it added: the next one may count them. `SharedStorage` has what it takes.
- The release build leaves out the code that nothing seems to use. What is only reached by name can be lost this way: a native call, a bundled file, a saved class. Anything new of that kind gets a step in `ReleaseTest`. Files bundled in `core` are read by their full path, as classes can change package.
- Fakes, not mocks. A fake of a `data` class goes through the same steps as the real one in a `data` test.
- `PrivacyTest` fails if a library adds a permission, internet included.

## Choices

- **Navigation 3**: the back stack is a plain list the app owns.
- **Room 3** with the system's SQLite. Schemas are committed in `data/schemas`; any change needs a migration and its test.
- **No dependency injection library**: `Services` is one small class. Reconsider Hilt when many scopes appear.
- **No image library**: thumbnails come from Android, and `MediaImages` is easy to replace.
- **Faces without a library**: ML Kit sends usage data to Google and ONNX Runtime asks for internet access, both against the privacy rule. The network is small enough for plain Kotlin, tested against the original's answers. `third_party/yunet` holds the conversion script.
- **mozjpeg already built**: its compiled files are in `data/src/main/jniLibs`, so that nobody needs the NDK. `third_party/mozjpeg` holds its only C file and the script that rebuilds everything from the published sources. It was preferred to jpegli, measured on the same photos with less gain. AVIF gained no more than mozjpeg, and opens in fewer places.
- **kvazaar rather than the phone's H.265 encoder**: phones differ, and the one that Android ships everywhere (libhevc) damaged fine details in our tests, whatever the quality asked. kvazaar is as light as x265 on the same photos, and its license allows it here. H.265 is covered by patents: check what they ask for before the Play Store.
- **No WorkManager**: routines use Android's `JobScheduler` and `AlarmManager` directly. WorkManager adds the network state permission, which the privacy rule refuses.
- **Haze** blurs the room behind the glass panes.
- **Look**: colors, glass and type live in `ui/Theme.kt`, the room in `ui/Room.kt`, texts and the name in `strings.xml`, pictures in `drawable-nodpi`.
- **Licenses shown in the app**: `third_party/licenses` is bundled as it is, and the page "Licences" (`ui/about`) opens each text, as most of them ask. Something new from others needs its file there and its line in `Work`: `AboutFlowTest` fails when one is missing.
