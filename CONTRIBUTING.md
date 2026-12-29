# Building and changing Timeline

Timeline is finished software, offered as is. This repository isn't watched for issues or pull requests, but the
source is yours to read, build, change and share under the GPL. If you make something better from it, that is
exactly what it is for.

## Building

You need JDK 17 and the Android SDK (or Android Studio).

```
./gradlew testDebugUnitTest      # the tests
./gradlew lintDebug              # finds any call that is newer than Android 11, the oldest version Timeline runs on
./gradlew assembleDebug          # a debug APK in app/build/outputs/apk/debug
./gradlew assembleRelease        # an unsigned release APK, or a signed one if keystore.properties is present
```

To sign release builds, put a `keystore.properties` in the project's root folder (it is ignored by git):

```
storeFile=timeline-release.jks
storePassword=...
keyAlias=timeline
keyPassword=...
```

Android won't install a build signed with a different key over the one already there. Uninstall that one first,
which also clears Timeline's settings (your games and everything in `ROMs/_timeline` stay).

## How the code is laid out

| File | What it holds |
|---|---|
| `Core.kt` | The consoles, emulators and how each is launched; RetroArch, Dolphin and ARMSX2 settings; setup steps; pure logic with no Android in it, so it can be tested |
| `Store.kt` | The app's state: the library, play history, saves, starting and returning from games |
| `MainActivity.kt` | The one screen, the buttons, and the stage that scales the interface to 4:3 and 16:9 |
| `Screens.kt`, `Ui.kt`, `Nostos.kt` | Every page, and the pieces they are built from |
| `MenuPages.kt` | Home and a console's games as boxes: the state, the buttons and the hints. `Showcase.on` decides between these and the plain lists in `Screens.kt` |
| `MenuScene.kt`, `MenuGl.kt`, `assets/menus` | The drawing under those pages, on its own thread in OpenGL ES 3: consoles, boxes, lights and text |
| `MenuSorts.kt`, `MenuFind.kt` | The orders a list can stand in, with the lights under it; search |
| `MenuBack.kt`, `MenuPictures.kt` | The back of a box, and the box of a game with no cover; the outline and line drawing for a console picture |
| `Sticks.kt` | Stick lights that follow the menus, on Retroid devices |
| `Shaders.kt` | Timeline's own shaders: the 3D CRT, the signal pass, the television looks and the steady beam |
| `Sources.kt` | Where emulators come from, how downloads are checked, and the console files |
| `Device.kt` | Android and device services: storage, the Retroid service, sound, display |
| `Scraper.kt`, `SaveFiles.kt` | Cover art; save copies and their versions |
| `Feel.kt` | Interface sounds and vibration |
| `tools/make_sounds.py` | The interface sounds, made from scratch |
| `tools/make_media.py` | The wordmark and the pictures in `docs/media` |

## Adding a console

For a console that RetroArch has a core for, all of this is in `Core.kt` unless it says otherwise. Only the first two are
needed for its games to start. The Vectrex is a small one to copy from.

1. **`Catalog.systems`**: a row with the folder name, the name shown, the American launch year, the file types and the
   core (`ra:` and the core's file name without `_libretro_android.so`). Rows stand in order of year.
2. **`coreNames`**: the core's name as RetroArch's Core Downloader lists it. Setup and Settings use it to say what to get.
3. **`RetroPack`**: how its picture is set up. A console that was played on a television goes in the `tv` map, which gives
   it the tube and a signal. A handheld goes in the `plain` map, which leaves its picture alone.
4. **`Library.aliases`**: other folder names people use for it.
5. **`ConsoleColor`**: its color, and the same color as a stick light shows it. A test checks that every console has both.
6. **`Thumbnails.folders`** in `Scraper.kt`: its folder in the libretro-thumbnails collection, for covers.
7. **`MenuGl.kt`**, the table of packages: the size of the box its games came in, in millimeters. Without a row it gets a
   plain box shaped like the cover.
8. **`Showcase.until`** in `MenuPages.kt`: the last year it was sold, for the line under its name.
9. **A picture**, if you have one you may share: `app/src/main/assets/menus/consoles/<folder name>.png` with a transparent
   background, about 1000 pixels on its long side. The outline and line drawing are made from it on the device. Without one,
   the console stands on the home screen as three of its own game boxes. Add where it came from to `NOTICE.md`.

For a console with an emulator of its own, add the emulator to `Emulators` as well: its package, its activity and how it is
handed a game.

Then add it to the tables in `README.md` and `docs/folders.md`, and try it on a device.

## Writing code here

- Explain why, briefly, where the reason isn't obvious. Measurements and the device they were taken on are worth
  keeping in a comment; history isn't.
- Everything that can be tested without a device has a test: `CoreTest.kt`, `ScraperTest.kt`, `GbLooksTest.kt` and
  `MenusTest.kt`.
- On-screen text is calm and specific: no exclamation points, short sentences, and it says what will happen.
- Nothing that talks to the internet runs unless the player started it.
- Anything that changes a device's own settings or hardware modes (fan, power, charging, lights, display) is off until
  the player switches it on.
- Nothing that bundles, downloads or links to games, BIOS files, firmware or keys.
