# Architecture

The project is written mostly by AI, so the structure favours two things: a mistake fails within seconds, and a wrong dependency does not compile.

## Modules

| Module | Contains | May use |
| --- | --- | --- |
| `core` | Every rule: lots, decisions, undo, sorted months, JPEG surgery, quality scores. Pure Kotlin. | nothing |
| `data` | MediaStore, the Room database, the system trash, pictures, permissions. | `core` |
| `app` | Screens, view models, navigation, texts. | `core`, `data` |
| `trial` | Measures compression on copies. Goes away once the engine has moved to the real app. | `core` |

`core` declares the interfaces (`MediaLibrary`, `DecisionStore`), `data` implements them, `app` receives them through `Services`. The fakes live in `core/src/testFixtures`.

## How sorting works

1. `MediaLibrary.items` lists the files, `DecisionStore.history` lists the decisions.
2. `overview()` combines both into the `Overview` that every screen shows. It is recomputed, never saved, so it cannot disagree with the phone.
3. `Triage.decide()` only saves a decision. Files leave in one place, the review screen, through a system request that Android itself asks the person to confirm.
4. After the answer, the library is read again. Only files that really left are counted.

A sorted month is saved, because it must stay sorted when a photo is added to it later. `Overview.room` picks one of three pictures of the room. A room built from parts can use `sortedMonths` for the books and `lots` for the boxes.

## How folders work

1. `folders()` in `core/folders` places every file: the person's folders, what is left to put in order, and the rest. Like the overview, it is computed and never saved.
2. While sorting, a folder is only a plan, saved in `FolderStore`. It counts once the file is kept, so undoing or discarding needs nothing more.
3. `Filing.move()` moves files after Android has asked the person. `MediaMover` renames them through MediaStore: the id, the content and the dates stay, and a name already taken gets a number. Android refuses to rename files out of `Android/media/<app>`, where WhatsApp keeps its photos: those are copied, compared with the original, and only then is the original deleted. Each file is read again before its plan is dropped.

New folders go in `Pictures/`, the only place besides `DCIM/` where Android accepts both photos and videos.

## Adding a feature

A feature is a tile on the home screen and the screens behind it. Several are built at the same time, so each one stays in its own files:

1. Rules in `core/<feature>`, access to files in `data`, screens in `app/ui/<feature>`, texts in `strings_<feature>.xml`.
2. A function `fun myFeature(services: Services) = Feature(...)`, and one line in `features()` (`Features.kt`). The tile, the navigation and the extra pieces of the sorting screen follow from it.
3. Changing files the app did not create needs the person's agreement: `services.requests.edit(items)` shown by `rememberSystemQuestion`. At most `MediaRequests.MAX_ITEMS` files at once.
4. Rewrite a file in place, so that its `MediaKey` and the decisions about it stay valid. Then call `library.refresh()`.
5. Something to remember goes in the feature's own database, never in `DecisionDatabase`: two branches must not fight over one schema version.

`SelectableTile`, `MediaPicture`, `ScreenHeader`, `MainButton`, `BlurredRoom` and `Modifier.glass` cover most screens.

## Tests

| What | Where | Runs |
| --- | --- | --- |
| Rules | `core/src/test` | locally, seconds |
| Database, permissions | `data/src/test` (Robolectric) | locally |
| Whole flow on fakes, privacy | `app/src/test` (Robolectric) | locally |
| Look of each screen | `app/src/test/screenshots` (Roborazzi) | locally, compared with the reference pictures |
| Real MediaStore and trash | `app/src/androidTest`, `trial/src/androidTest` | GitHub Actions emulator |

- Fakes, not mocks. A fake of a `data` class goes through the same steps as the real one in a `data` test.
- `PrivacyTest` fails if a library adds a permission, internet included.

## Choices

- **Navigation 3**: the back stack is a plain list the app owns.
- **Room 3** with the system's SQLite. Schemas are committed in `data/schemas`; any change needs a migration and its test.
- **No dependency injection library**: `Services` is one small class. Reconsider Hilt when workers or many scopes appear.
- **No image library**: thumbnails come from Android, and `MediaImages` is easy to replace.
- **Haze** blurs the room behind the glass panes.
- **Look**: colors, glass and type live in `ui/Theme.kt`, the room in `ui/Room.kt`, texts and the name in `strings.xml`, pictures in `drawable-nodpi`. Font licenses are in `third_party/fonts`.
