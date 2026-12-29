# Notices

Timeline is Copyright (C) 2026 NOSTOS, LLC. It is free software, released under the GNU General Public License,
version 3 or (at your option) any later version. See [LICENSE](LICENSE).

It includes work by others, used under their licenses. The full license texts are in [LICENSE](LICENSE) and
[LICENSES](LICENSES), and travel inside the app (`assets/licenses`); Settings, About Timeline lists them.

| What | By | License | Where it is used |
|---|---|---|---|
| Space Grotesk (Regular, Medium, Bold), cut to fixed weights from the variable font | Florian Karsten and the Space Grotesk Project Authors | SIL Open Font License 1.1 ([text](LICENSES/OFL-1.1-SpaceGrotesk.txt)) | `app/src/main/res/font`: every word on screen |
| CRT beam simulator, adapted as Dreamcast's steady beam | Mark Rejhon (Blur Busters) and Timothy Lottes | MIT ([text](LICENSES/MIT-crt-beam-simulator.txt)) | `SteadyBeam` in `Shaders.kt` |
| GDV Mini Ultra (`CRT - Guest - Nomask w. Curvature`), ported to GLSL and modified | guest(r), with work by DariusG | GPL-2.0-or-later ([text](LICENSES/GPL-2.0.txt)) | `Crt3d` in `Shaders.kt` |
| Game Boy Color boot palettes (the palette tables and how the Color chose one for a Game Boy cartridge), from SameBoy's boot ROM | Lior Halphon | MIT, as the Expat License ([text](LICENSES/MIT-SameBoy.txt)) | `GbLooks.kt`: a Game Boy game's Game Boy Color screen |
| Retroid Pocket Nova display calibration (`gamma22.npatch`) | pippopapera | MIT ([text](LICENSES/MIT-nova-display-calibration.txt)) | `app/src/main/assets/display`, offered on that device only |
| Emulator launch details (package and activity names, how each emulator is handed a game), following ES-DE's Android rules | Northwestern Software AB, Leon Styhre, Alec Lofquist | MIT ([text](LICENSES/MIT-ES-DE.txt)) | `Emulators` in `Core.kt` |
| Photographs of 22 consoles, cut out, straightened and recolored to match one another | Evan Amos ([Vanamo Online Game Museum](https://commons.wikimedia.org/wiki/User:Evan-Amos)) | Public domain, listed below | `app/src/main/assets/menus/consoles`: the consoles on the home screen |
| Kotlin standard library, Jetpack Compose and AndroidX | The Kotlin and Android Open Source Project authors | Apache-2.0 ([text](LICENSES/Apache-2.0.txt)) | the app's code |
| Coil | Coil Contributors | Apache-2.0 ([text](LICENSES/Apache-2.0.txt)) | loading cover art |
| OkHttp and Okio | Square, Inc. | Apache-2.0 ([text](LICENSES/Apache-2.0.txt)) | inside Coil |
| kotlinx.coroutines | JetBrains s.r.o. and contributors | Apache-2.0 ([text](LICENSES/Apache-2.0.txt)) | the app's code |
| Public Suffix List | Mozilla Foundation and contributors | MPL-2.0 ([text](LICENSES/MPL-2.0.txt)); source at [publicsuffix.org](https://publicsuffix.org) | inside OkHttp, unchanged |

The Game Boy Color screen follows Pokefan531's model of that console's colors, the one Gambatte's accurate color
correction uses; Timeline works the same numbers itself.

## The console photographs

Each was released into the public domain by its photographer, Evan Amos. The line drawings beside them were made from
them. The names and logos on the consoles belong to the companies that made them.

| Console | Original on Wikimedia Commons |
|---|---|
| Atari 2600 | [Atari-2600-Woody-FL.jpg](https://commons.wikimedia.org/wiki/File:Atari-2600-Woody-FL.jpg) |
| Arcade | [PlayChoice-10_Superdeluxe_arcade_cabinet.jpg](https://commons.wikimedia.org/wiki/File:PlayChoice-10_Superdeluxe_arcade_cabinet.jpg) |
| NES | [Nintendo-Entertainment-System-NES-Console-FL.jpg](https://commons.wikimedia.org/wiki/File:Nintendo-Entertainment-System-NES-Console-FL.jpg) |
| Master System | [Sega-Master-System-Console-FL.jpg](https://commons.wikimedia.org/wiki/File:Sega-Master-System-Console-FL.jpg) |
| TurboGrafx-16 | [NEC-TurboGrafx-16-Console-FL-Cover.jpg](https://commons.wikimedia.org/wiki/File:NEC-TurboGrafx-16-Console-FL-Cover.jpg) |
| Genesis | [Sega-Genesis-Mod1-Bare.jpg](https://commons.wikimedia.org/wiki/File:Sega-Genesis-Mod1-Bare.jpg) |
| Game Boy | [Game-Boy-FL.jpg](https://commons.wikimedia.org/wiki/File:Game-Boy-FL.jpg) |
| TurboGrafx-CD | [NEC-TurboGrafx-16-CD-FL.jpg](https://commons.wikimedia.org/wiki/File:NEC-TurboGrafx-16-CD-FL.jpg) |
| Super Nintendo | [Nintendo-Super-NES-Console-FL.jpg](https://commons.wikimedia.org/wiki/File:Nintendo-Super-NES-Console-FL.jpg) |
| Game Gear | [Sega-Game-Gear-Handheld-01.jpg](https://commons.wikimedia.org/wiki/File:Sega-Game-Gear-Handheld-01.jpg) |
| Sega CD | [Sega-CD-Base-Mk2-Bare-Front.jpg](https://commons.wikimedia.org/wiki/File:Sega-CD-Base-Mk2-Bare-Front.jpg) |
| PlayStation | [Sony-PlayStation-5501-Console-FL.jpg](https://commons.wikimedia.org/wiki/File:Sony-PlayStation-5501-Console-FL.jpg) |
| Saturn | [Sega-Saturn-Console-NA-Mk-I-FL.jpg](https://commons.wikimedia.org/wiki/File:Sega-Saturn-Console-NA-Mk-I-FL.jpg) |
| Nintendo 64 | [Nintendo-64-Console-FL.jpg](https://commons.wikimedia.org/wiki/File:Nintendo-64-Console-FL.jpg) |
| Game Boy Color | [Nintendo-Game-Boy-Color-FL.jpg](https://commons.wikimedia.org/wiki/File:Nintendo-Game-Boy-Color-FL.jpg) |
| Dreamcast | [Sega-Dreamcast-Console-FL.jpg](https://commons.wikimedia.org/wiki/File:Sega-Dreamcast-Console-FL.jpg) |
| PlayStation 2 | [Sony-PlayStation-2-30001-Console-FL.jpg](https://commons.wikimedia.org/wiki/File:Sony-PlayStation-2-30001-Console-FL.jpg) |
| Game Boy Advance | [Nintendo-Game-Boy-Advance-Milky-Blue-FL.jpg](https://commons.wikimedia.org/wiki/File:Nintendo-Game-Boy-Advance-Milky-Blue-FL.jpg) |
| GameCube | [Nintendo-GameCube-Console-FL.jpg](https://commons.wikimedia.org/wiki/File:Nintendo-GameCube-Console-FL.jpg) |
| Xbox | [Xbox-Console-FL.jpg](https://commons.wikimedia.org/wiki/File:Xbox-Console-FL.jpg) |
| Nintendo DS | [Nintendo-DS-Lite-Black-Open.jpg](https://commons.wikimedia.org/wiki/File:Nintendo-DS-Lite-Black-Open.jpg) |
| Wii | [Wii-Console.png](https://commons.wikimedia.org/wiki/File:Wii-Console.png) |

## Not included

Timeline includes no emulator, core, shader collection, game, BIOS or firmware. When you ask it to, setup downloads:

- **RetroArch** (GPL-3.0) from libretro's build server, **Dolphin** (GPL-2.0-or-later) from dl.dolphin-emu.org,
  **ARMSX2** (GPL-3.0) and **melonDS** (GPL-3.0) from their GitHub releases. Each keeps its own license and is checked
  against its developers' signing certificate before it is installed.
- **RetroArch's shader collection** from libretro's build server. Each shader in it carries its own license.
- **RetroArch's cores**, which RetroArch downloads itself, each under its own license. Some (Snes9x, Genesis Plus GX,
  FinalBurn Neo, MAME 2003-Plus) are licensed for non-commercial use only.
- **Cover art**, on request: pictures from the [libretro-thumbnails](https://github.com/libretro-thumbnails) collection,
  and for arcade games their details, scraping using Arcade Database by motoschifo
  ([adb.arcadeitalia.net](http://adb.arcadeitalia.net)). What is fetched stays on your device.

## Trademarks

All product names, game titles, company names and trademarks belong to their owners, and are used only to say which
games run where. That includes Nintendo, Sony, Sega, Atari, NEC, SNK, Microsoft, id Software, Retroid and the names of
their consoles and devices, MAME, and the RetroArch, libretro, Dolphin, ARMSX2 and melonDS projects. Timeline is not
affiliated with, endorsed by or supported by any of them.

## Pictures in this repository

Every game in the screenshots and recordings is made up: titles, studios, covers and in-game pictures were all drawn
for them. The consoles are photographs of the real ones, listed above. No real game, character or box art appears.
