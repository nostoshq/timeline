# Troubleshooting

**A game doesn't start, or comes straight back.** Timeline reads RetroArch's log and usually says why. The usual
reasons, in order:

- The console's core isn't downloaded yet. **Settings, Emulators** shows each console's core by name (for example
  RetroArch · Snes9x); download it in RetroArch's Core Downloader.
- A console file is missing. **Settings, Emulators, First-time setup, Console files** shows which.
- The file isn't a game Timeline can read for that console. Check the [file types](folders.md).

**The screen stays black after a game starts.** Close RetroArch (Android will offer to after a few seconds) and try
again. If it happens with every PlayStation or Dreamcast game, switch **Settings, Picture, PlayStation and Dreamcast:
drawn with** to Compatible.

**Android asks which home app to use every time Home is pressed.** Choose Timeline and **Always**. If it keeps asking
after an update, **Settings, Make this the home screen**.

**GameCube or Wii games don't answer the buttons.** Do setup's Dolphin's settings step, which lets Timeline map the
controls inside Dolphin.

**PlayStation 2 games say there is no BIOS.** ARMSX2 needs to be pointed at `ROMs/bios/ps2` once, from its own
setup. Setup's ARMSX2 step opens it.

**Android or Google warns about Timeline when you install it.** That is expected for an app from outside the Play Store.
[What each question means](setup.md#installing-timeline).

**Check for updates can't reach GitHub.** Check the Wi-Fi first. GitHub also limits how often one network may ask in an
hour, so on a shared network try again later, or get the update from
[the releases page](https://github.com/nostoshq/timeline/releases/latest).

**No cover art.** **Settings, Scraper, Scrape now.** Games named with the No-Intro and Redump naming conventions are
found best. Until then a game has a plain box with its name on it.

**A console shows boxes instead of its picture.** Timeline has no photograph of that one. [You can add
one](folders.md#pictures-of-consoles).

**The home screen shows plain lists.** The boxes and consoles are drawn with OpenGL ES 3. If a device can't do that, the
lists take over, and **Settings, Display, Menus** says so.

**The menus are slow.** **Settings, Display, Menus** to Classic list asks much less of the device.

**A console's folder doesn't show up.** **Settings, Library, Other folders** names the folders Timeline has no console
for. If yours is there, check its name against the [folder guide](folders.md).

**An emulator download is refused.** Timeline only installs a download signed by the emulator's own developers. If
one is refused, the download was damaged or wasn't the real thing. Try again on another network, or install it
yourself from the developers' site; setup moves on once it is installed.

**A game stutters, or its sound crackles.** If the top of Timeline's screen says **Battery saver on**, that is the
reason: Android's battery saver holds the processor back. Switch it off in Android's quick settings. Otherwise, close
other apps in the background: **Settings, Close everything in the background**. A game whose last sitting had more
than 5% of its pictures late says so on its Details page, in the game's options (Retroid devices), and X there runs it
lighter. For every 3D game at once, step down in **Settings, Picture, 3D consoles: how much detail**. If the top of the
screen says **Wi-Fi scan stuck**, see [the last section](#wi-fi-scan-stuck).

**A PlayStation, Saturn, Sega CD or TurboGrafx-CD game opens the Console files page instead of starting.** That
console can't start without a file from the console itself, and Timeline didn't find one. The page says which file
and where it goes.

**Pressing A goes back, and B confirms.** Your handheld sends its face buttons the other way around. **Settings,
Controls, Swap confirm and back.** (On the very first screen, pressing the other button twice does the same.)

**Saves from before Timeline don't show up.** Timeline gives RetroArch a settings file of its own, with saves in
RetroArch's `saves` folder, sorted by core. Move older saves there, into the folder named for the game's core.

**The battery stops charging at 80%.** That is Retroid's own charge limit, which **Settings, Battery, Smart
charging** can switch on. Switch it off, or choose **Charge to 100% this time** for a single full charge. If Timeline
has been uninstalled, switch the limit off in Retroid's own battery settings.

## Wi-Fi scan stuck

This is a fault in Android 13, not in Timeline or in a game. Android reads a list of details from every network in range,
whichever one you use. Android 13 doesn't check for a detail with a length of zero, which some Wi-Fi 7 routers lead it to,
and then it reads the same spot forever. Android 14 fixed it.

**What you notice.** One processor core runs at full speed until the device restarts. On a Retroid Pocket Nova, a thread
that never rests is given the fastest core, the one the hardest games need. Games can stutter, the device is warm while
it does nothing, and the battery runs down sooner. Android's list of Wi-Fi networks often stays empty as well.

**What to do.** Restart the device. Switching Wi-Fi off and on doesn't clear it. To keep it from coming back, leave Wi-Fi
off while you play, and check that **Wi-Fi scanning** is off in Android's Location settings, since that lets Android scan
with Wi-Fi off. If the router is yours, switching off its multi-link setting (MLO) also helps.

**What Timeline does.** On Android 13 handhelds with Retroid's service, it looks at how hard the scan has been working
when you come back to Timeline, at most once every ten minutes. If the scan is stuck, the top of the screen says so and
**Settings, Device** offers a restart. It doesn't change Android's own files. Without Retroid's service Android doesn't let
an app see this, so check from a computer:

```
adb shell 'top -H -b -n 1 -m 5 -p $(pidof system_server)'
```

`WifiScanningSer` near 100% means the scan is stuck.

**Which devices.** It was traced on an AYN Thor by [MrWarzo](https://github.com/MrWarzo/ayn-thor-wifi7-scan-fix), whose
page has the full explanation and a fix for that device's firmware only. The same code is in the Retroid Pocket Nova's
firmware 1.0.0.436. Timeline hasn't met a stuck scan on a real device: its check was tried with a stand-in.

Timeline is offered as is, and this repository isn't watched for questions. Everything it does is in these pages and
in the source, which you are free to read, change and build.
