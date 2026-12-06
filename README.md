# SpeedTest

A standalone Android internet speed test with a Glass-style Compose interface adapted from the ZedSecure Glass Speed Test screen. VPN, tunnel, DNS, and unrelated security features are intentionally excluded.

## Features

- Progressive HTTP download and optional upload measurements using LibreSpeed-compatible public servers or Cloudflare Network Quality.
- Automatic server discovery from the LibreSpeed community server list and selection by lowest measured latency.
- Twenty idle latency probes, median ping, and mean absolute successive latency variation (jitter).
- Small-to-large transfer stages with live per-stage progress, configurable test profiles, and a bounded byte budget.
- Loaded-latency sampling during download and upload.
- Lite, Balanced, and Maximum profiles use approximate total transfer budgets of 35 MB, 140 MB, and 300 MB. Data saver caps the combined transfer budget at 20 MB.
- Live gauge and sample bars, results, server metadata, and explicit network errors when a test cannot complete.
- No fabricated fallback measurements. A failed or unreachable server never produces a successful-looking result.

## Measurement protocol

The LibreSpeed engine uses the public server list published by LibreSpeed:
`https://raw.githubusercontent.com/librespeed/speedtest/master/server-list.json`

For LibreSpeed, the app probes compatible HTTPS servers and selects the lowest-latency reachable server. It runs transfer stages from small payloads to larger ones. Upload is optional. The app does not send results to a telemetry service.

Cloudflare mode uses the official `speed.cloudflare.com` measurement endpoints (`/__down`, `/__up`, and `/meta`), spreads bandwidth requests across `t0`–`t3`, and uses Anycast routing. Current Cloudflare Network Quality endpoints require short-lived authorization tokens. Configure the separate Worker token broker in `cloudflare-token-broker/`; the Cloudflare API token must remain server-side and must never be embedded in the APK. The app supports a broker URL and a separate broker access key. Advanced settings also include download-only mode, Mbps/MB/s units, four accent colors, and Midnight/AMOLED/Graphite backgrounds.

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
