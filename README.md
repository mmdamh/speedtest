# SpeedTest

A standalone Android Speed Test UI prototype based on the **Glass** Speed Test
experience from ZedSecure. Only the Speed Test screen is in scope; VPN, tunnel,
DNS, security-dashboard, and unrelated ZedSecure features are intentionally
excluded.

## UI scope

- Translucent glass surfaces over a dark atmospheric gradient.
- 232 dp animated circular gauge with a 270-degree sweep.
- Ping, Download, and Upload phase indicators.
- Live sample bars, result tiles, latency metrics, quality indicators, server
  details, data-saver control, and start/stop/retest interaction.
- Blue Download, green Upload, and orange Ping accents.

## Current implementation status

This is the first UI implementation. The test progression and displayed values
are simulated so the screen can be reviewed without a network engine. Server
metadata is explicitly marked as sample/demo data. A real measurement engine,
server discovery, and verified result calculation are not implemented yet.

## Build

Open the project in Android Studio with JDK 17 and allow Gradle sync. The project
uses Android Gradle Plugin 8.7.3, Kotlin 2.0.21, and Compose BOM 2024.12.01.
Minimum Android version: Android 8.0 (API 26).

## Attribution and license

The Glass UI design is adapted from ZedSecure's Glass Speed Test screen.
Copyright (C) 2026 CluvexStudio. See [NOTICE](NOTICE) and [LICENSE](LICENSE).
This project is licensed under AGPL-3.0-or-later.
