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
- **Look**: provisional until the style guide is approved. Colors, glass and type live in `ui/Theme.kt`, the room in `ui/Room.kt`, texts and the name in `strings.xml`, pictures in `drawable-nodpi`. Font licenses are in `third_party/fonts`.
