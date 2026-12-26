<div align="center">

<img src="docs/icon.svg" alt="Pixel Status Icons app icon" width="128">

# Pixel Status Icons Lab

**A Pixel-style status bar for Samsung One UI 9.**<br>
Signal, Wi-Fi, network badges, battery and charging chip: one look, one app.

[![Build](https://github.com/SaanMye/PixelStatusIcons/actions/workflows/build.yml/badge.svg)](https://github.com/SaanMye/PixelStatusIcons/actions/workflows/build.yml)
[![Download](https://img.shields.io/badge/Download-latest-7c3aed?style=for-the-badge&logo=github)](https://github.com/SaanMye/PixelStatusIcons/releases/latest)
![LSPosed](https://img.shields.io/badge/LSPosed-module-2b2b33?style=for-the-badge)
![One UI 9](https://img.shields.io/badge/One_UI-9-1428a0?style=for-the-badge&logo=samsung&logoColor=white)

[Screenshots](#screenshots) · [Features](#features) · [Requirements](#requirements) · [Install](#install) · [FAQ](#faq) · [Building](#building) · [Changelog](CHANGELOG.md)

</div>

Pixel Status Icons redraws the icons you look at all day. It runs as an LSPosed module scoped to System UI: nothing on the system partition is changed, and disabling the module brings stock One UI back.

## Screenshots

<div align="center">
<table>
<tr><th>Appearance</th><th>Settings</th><th>Credits</th></tr>
<tr>
<td><img src="docs/screenshots/appearance.png" alt="Appearance tab with live preview" width="260"></td>
<td><img src="docs/screenshots/settings.png" alt="Battery and charging chip settings" width="260"></td>
<td><img src="docs/screenshots/credits.png" alt="Credits sheet" width="260"></td>
</tr>
</table>

<img src="docs/screenshots/charging-chip.png" alt="Pixel charging chip" width="220"><br>
<sub>Charging chip on the status bar. Screenshots from version 4.0.0.</sub>
</div>

## New in 4.8

- Choose how icons look on **light backgrounds**
- Share diagnostics straight from the app
- Fluid **dock dragging** with a liquid glass marker and haptic feedback
- **Liquid glass** refraction and a draggable floating dock
- Three settings **profiles**
- Optional **floating dock**, glass intensity and animation style
- Swipeable restart capsule
- Settings **grouped by subject**, with a one-tap restart when a change needs it
- A touch of **liquid glass** on tabs, cards and buttons
- Choices open as an **inline Material 3 list** instead of Android dialogs
- Battery percentage inside or outside the icon, and an icon size slider

## Features

### Signal and Wi-Fi

- One or two SIMs, with automatic stacked signal
- Network badges from G to 5G+, Wi-Fi connection animation, error and captive portal states
- Signal-first or Wi-Fi-first order

### Battery and charging chip

- Pixel capsule with charging, power saving and protection glyphs
- Percentage: hidden, inside or outside, in three text sizes
- State colors or monochrome, and adjustable icon size
- Charging chip with selectable speed and color, or the stock One UI chip

### The app

- Live preview for the status bar, notifications and expanded Quick Settings
- System, light, dark and AMOLED themes; Monet, Lab Red or a custom accent
- Turn the Pixel network icons or the Pixel battery off independently
- Back up settings to the clipboard or a file, or restore the defaults
- Diagnostics, a list of hooks that failed on your firmware and a System UI restart button

### When changes apply

| Setting | Applies |
|---|---|
| Order, SIM mode, percentage visibility, text size, colors | Instantly |
| Charging chip style, speed and color | Next time you plug in |
| Icon size, percentage position, turning icons on or off | After restarting System UI |

## Requirements

| | |
|---|---|
| **System** | Samsung One UI 9 (Android 17) |
| **Tested on** | Galaxy S25 FE (SM-S731B), Galaxy S23 Ultra (SM-S918B) |
| **Root** | Needed for LSPosed, restart and diagnostics |
| **Framework** | LSPosed with libxposed API 102 |
| **Scope** | System UI |
| **Languages** | English, Português, Español |
| **Network** | Internet access, used only to check for a newer release on launch |

## Install

1. Download the APK from the [latest release](https://github.com/SaanMye/PixelStatusIcons/releases/latest).
2. In LSPosed, enable **Pixel Status Icons Lab** for **System UI**.
3. Open the app and tap **Restart System UI**.

To update, install the new APK over the old one and restart System UI. A build signed with a different key requires uninstalling the old one first, which removes its settings.

## FAQ

**Nothing changed after installing**<br>
Check the System UI scope, restart System UI and read the status in the app.

**The charging chip looks wrong**<br>
Turn on **One UI charging chip** in the app. When reporting it, include the diagnostics (the `chip=` field) and the LSPosed log filtered by `PixelStatusLab`.

**The battery icon is clipped or crowds its neighbors**<br>
Lower the icon size, or move the percentage back inside, then restart System UI.

**System UI keeps crashing**<br>
Disable the module in LSPosed and open an issue with the log.

## Building

GitHub Actions runs the layout test, builds the APK and runs the interface test on pushes to `main`. Commits that only change documentation are skipped.

1. Add a repository secret named `SIGNING_PEM` with your private key and certificate in PEM format. Never commit that file.
2. Raise `versionName` and `versionCode` in `src/main/AndroidManifest.xml`.
3. Push. If that version has no release yet, CI publishes one with the APK and its SHA-256.

For local builds, set the variables listed at the top of `build.sh` and run it. `bash tests/run.sh` runs the layout test without an Android SDK.

## License

Source code is under the [MIT License](LICENSE). Icon artwork and vector data derived from third-party firmware are not covered by it.

## Credits

Inspired by **Pixel Status Icons** by **Flexy**. Built on [libxposed](https://github.com/libxposed).

Not affiliated with Google or Samsung.

<div align="center">Made by <a href="https://github.com/SaanMye"><b>SaanMye</b></a></div>
