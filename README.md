# SpeedTest

A standalone Android internet speed test with a Glass-style Compose interface adapted from the ZedSecure Glass Speed Test screen. VPN, tunnel, DNS, and unrelated security features are intentionally excluded.

## Features

- Real HTTP download and upload measurements using LibreSpeed-compatible public test servers.
- Automatic server discovery from the LibreSpeed community server list and selection by lowest measured latency.
- Ten idle latency probes, median ping, and mean absolute successive latency variation (jitter).
- Concurrent download/upload streams with a six-second measurement window and transfer-size caps.
- Loaded-latency sampling during download and upload.
- Data saver mode caps the combined download and upload transfer payload at approximately 50 MB; standard mode caps it at approximately 200 MB.
- Live gauge and sample bars, results, server metadata, and explicit network errors when a test cannot complete.
- No fabricated fallback measurements. A failed or unreachable server never produces a successful-looking result.

## Measurement protocol

The app uses the public server list published by LibreSpeed:
`https://raw.githubusercontent.com/librespeed/speedtest/master/server-list.json`

For each server, the app sends an HTTPS request to its configured empty/ping endpoint, then selects the lowest-latency reachable server. Download requests use the configured garbage endpoint with `ckSize=4` (4 MiB). Upload requests POST 4 MiB of pseudo-random payload to the configured empty/upload endpoint. The app does not send results to a telemetry service.

Test results depend on the selected volunteer server, routing, VPN/proxy state, server capacity, and network conditions. The app measures HTTP round-trip latency, not ICMP ping. Jitter is the mean absolute difference between adjacent latency samples.

## Build

- JDK 17
- Android Gradle Plugin 8.7.3
- Kotlin 2.0.21
- Compose BOM 2024.12.01
- Minimum Android: 8.0 (API 26)

Run `./gradlew --no-daemon assembleDebug`. GitHub Actions also builds the debug APK on pushes to `main` and on manual dispatch, then publishes the APK as a workflow artifact.

## Attribution and license

The Glass UI design is adapted from ZedSecure's Glass Speed Test screen.
Copyright (C) 2026 CluvexStudio. See [NOTICE](NOTICE) and [LICENSE](LICENSE).
This project is licensed under AGPL-3.0-or-later.
