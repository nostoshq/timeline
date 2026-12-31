# Devices

Timeline runs on Android 11 or newer with a 64-bit ARM processor, on devices with one screen. It is controller-first: every page works with a
d-pad and four face buttons, and touch works too.

## Tested

| Device | Android | Screen | What was tried |
|---|---|---|---|
| Retroid Pocket Nova | 13 | 1280 x 960, 120 Hz, 4:3 | Everything: every console, setup, the Retroid extras, docked to a television |
| Android emulator, 1920 x 1080 | 13 | 16:9 | Every page of the interface |
| Android emulator, 640 x 480, 720 x 720, 1240 x 1080 and 2400 x 1080 | 13 | 4:3, square and 20:9 | Home, a console's games, a box turned over and setup |

Android 11, 12, 14 and later have not been run. Nothing in Timeline is known to depend on Android 13.

## Which settings to start with

Timeline sets most of this by itself, so there is little to do. If something feels wrong, these are the settings to change:

| Your device | What Timeline does | What you can change |
|---|---|---|
| Strong graphics chip (Adreno 725 and up, Immortalis) | Draws the 3D consoles at Full detail | Nothing, unless a game stutters |
| Middle chip (Adreno 630 to 720, Mali-G77, G610 and similar) | Draws them at Middle detail | **Settings, Picture, 3D consoles: how much detail**, up or down |
| Light chip (Adreno 6xx below 630, Mali-G52, G57) | Draws them at Light, the consoles' own detail | **Settings, Picture, Television picture** to a lighter tube if a 2D console stutters |
| 60 Hz screen | Leaves the beam simulator and black frames off, as they need 120 Hz | Nothing |
| The menus feel slow | Draws them at fewer lines once it sees late pictures | **Settings, Display, Menus** to Classic list |

These levels were worked out from how much of its strength a Retroid Pocket Nova used and how the other chips compare
with it. They were not measured on those chips.

## What works where

| | Any Android handheld | Retroid devices | Retroid Pocket Nova |
|---|---|---|---|
| The consoles, boxes, shelves and search | yes | yes | yes |
| Setup, emulator installs, RetroArch and Dolphin set up | yes | yes | yes |
| CRT looks, signals, lag reduction | yes | yes | yes |
| Beam simulator | 120 Hz screens | 120 Hz screens | yes |
| Saves copied to the SD card | yes | yes | yes |
| PS2 memory cards and Xbox hard disk copied too | | yes | yes |
| PS2 autosave and 480-line look set up for you (switch on) | | yes | yes |
| Fan and power by console, heat guard (switch on) | | yes | yes |
| Stick lights, battery held at 80% on the charger (switch on) | | yes | yes |
| Sleep when untouched, power off after a long sleep, clock kept after a flat battery (switch on) | | yes | yes |
| Notice when Android 13's Wi-Fi scan is stuck | | yes | yes |
| Buttons by system | yes | yes | yes |
| Controllers taught their buttons once | | yes | yes |
| Measured color calibration (offered on the firmware it was measured on) | | | yes |
| Measured speaker correction | | | yes |

The Retroid extras use the maker's own settings service, which Retroid devices ship with. Timeline looks for it and
uses it only when it is there; it never asks you to root anything. Each extra marked "switch on" stays off until you
choose it in **Settings, Device** or **Settings, Battery**, and was measured on a Retroid Pocket Nova. On other Retroid models, try one at a
time. Switching power and fan off puts back the modes that were set before.
