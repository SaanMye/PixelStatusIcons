<div align="center">

<img src="docs/icon.svg" alt="Pixel Status Icons app icon" width="128">

# Pixel Status Icons Lab

**A Pixel-style status bar for Samsung One UI 9.**<br>
Signal, Wi-Fi, network badges, battery and charging chip: one look, one app.

[![Build](https://github.com/SaanMye/PixelStatusIcons/actions/workflows/build.yml/badge.svg)](https://github.com/SaanMye/PixelStatusIcons/actions/workflows/build.yml)
[![Download](https://img.shields.io/badge/Download-latest-7c3aed?style=for-the-badge&logo=github)](https://github.com/SaanMye/PixelStatusIcons/releases/latest)
![LSPosed](https://img.shields.io/badge/LSPosed-module-2b2b33?style=for-the-badge)
![One UI 9](https://img.shields.io/badge/One_UI-9-1428a0?style=for-the-badge&logo=samsung&logoColor=white)

</div>

Pixel Status Icons redraws the icons you look at all day. It runs as an LSPosed module scoped to System UI: nothing on the system partition is changed, and disabling the module brings stock One UI back.

## New in 3.2

- One UI drives the charging chip’s entry and exit; the Pixel expansion runs alongside it
- Optional switch to keep the stock One UI charging chip
- Chip background follows your Material You colour
- Bolt shown only while charging or full
- Chip respects power saving and battery protection

## Highlights

### Signal and Wi-Fi

- One or two SIMs, with automatic stacked signal
- Network badges from G to 5G+, Wi-Fi connection animation, error and captive portal states
- Choose whether signal or Wi-Fi comes first

### Battery

- Pixel capsule with charging, power saving and protection glyphs
- Percentage can be hidden

### The app

- Live preview for the status bar, notifications and expanded Quick Settings
- System, light, dark and AMOLED themes; Lab Red, Monet or custom accent
- Order, SIM mode and battery percentage apply instantly, no System UI restart
- Restore defaults in one tap
- Diagnostics you can copy, and a System UI restart button

## Requirements

| | |
|---|---|
| **System** | Samsung One UI 9 (Android 17) |
| **Root** | Needed for LSPosed, restart and diagnostics |
| **Framework** | LSPosed with libxposed API 102 |
| **Scope** | System UI |
| **Languages** | English, Português, Español |

## Install

1. Download the APK from the [latest release](https://github.com/SaanMye/PixelStatusIcons/releases/latest).
2. In LSPosed, enable **Pixel Status Icons Lab** for **System UI**.
3. Open the app and tap **Restart System UI**.

A build signed with a different key requires uninstalling the old one first, which removes its settings.

## FAQ

**Nothing changed after installing**<br>
Check the System UI scope, restart System UI and read the status in the app.

**The charging chip looks wrong**<br>
Turn on **One UI charging chip** in the app. When reporting it, include the diagnostics (the `chip=` field) and the LSPosed log filtered by `PixelStatusLab`.

**System UI keeps crashing**<br>
Disable the module in LSPosed and open an issue with the log.

## Building

GitHub Actions builds every push. Add a repository secret `SIGNING_PEM` containing your private key and certificate in PEM format. Push a `v*` tag to publish a release with the APK and its SHA-256. For local builds, set the variables listed at the top of `build.sh`.

## Credits

Inspired by **Pixel Status Icons** by **Flexy**. Built on [libxposed](https://github.com/libxposed).

Not affiliated with Google or Samsung.

<div align="center">Made by <a href="https://github.com/SaanMye"><b>SaanMye</b></a></div>
