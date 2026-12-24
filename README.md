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

## Screenshots

<div align="center">
<table>
<tr><th>Appearance</th><th>Theme</th><th>System</th></tr>
<tr>
<td><img src="docs/screenshots/appearance.png" alt="Appearance tab with live preview" width="260"></td>
<td><img src="docs/screenshots/theme.png" alt="Theme tab" width="260"></td>
<td><img src="docs/screenshots/system.png" alt="System tab with module status" width="260"></td>
</tr>
</table>

<img src="docs/screenshots/charging-chip.png" alt="Pixel charging chip" width="220"><br>
<sub>Charging chip on the status bar</sub>
</div>

## New in 3.4

- Order, SIM mode and battery percentage apply instantly
- Copy, import and restore settings
- Notice when a newer release is available (the app asks GitHub on launch)
- Automatic releases, with layout and interface tests in CI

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
- Copy and import your settings, and jump to the latest releases
- Diagnostics you can copy, and a System UI restart button

## Requirements

| | |
|---|---|
| **System** | Samsung One UI 9 (Android 17) |
| **Tested on** | Galaxy S25 FE (SM-S731B), Galaxy S23 Ultra (SM-S918B) |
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

## License

Source code is under the [MIT License](LICENSE). Icon artwork and vector data derived from third-party firmware are not covered by it.

## Credits

Inspired by **Pixel Status Icons** by **Flexy**. Built on [libxposed](https://github.com/libxposed).

Not affiliated with Google or Samsung.

<div align="center">Made by <a href="https://github.com/SaanMye"><b>SaanMye</b></a></div>
