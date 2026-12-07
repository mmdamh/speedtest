# SpeedTest

A standalone Android internet speed test with a Liquid Glass Compose interface, based on the ZedSecure Glass Speed Test screen. VPN, tunnel, DNS, and unrelated security features are intentionally excluded.

## Features

- **Stepped test.** Requests start small and grow (like Cloudflare's test) and stop climbing as soon as they take about a second, so fast links are measured with big requests and slow links waste nothing.
- **Your data limit.** You pick one number, 10 to 500 MB. A test never transfers more than that (60% download, 40% upload, 2% kept for latency probes). Slow connections use less.
- Two engines you can switch between in Settings:
  - **Cloudflare**: Cloudflare's official open-source library, [`@cloudflare/speedtest`](https://github.com/cloudflare/speedtest) 1.17.0 (MIT), bundled in the app and run in a hidden WebView against the public `speed.cloudflare.com` endpoints.
  - **LibreSpeed**: community servers, with the lowest-latency one chosen automatically.
- Ping, jitter and loaded latency; live gauge and chart; a plain-language verdict; history kept on the device; share.
- English and Persian (RTL), haptics, reduced-motion support, and Midnight / AMOLED / Graphite backgrounds with five accents.
- No fabricated measurements: a failed test shows an error, never a result-looking number.

## How the Cloudflare engine connects

There is no account, no token and no `Authorization` header. The app does not call a broker or a Worker of its own.

- The page and the library are served from the app's own assets. Nothing is downloaded as code.
- The WebView may only reach `speed.cloudflare.com` and its subdomains. Every other request is refused, navigation is blocked, and a Content-Security-Policy repeats the same allowlist.
- The library's own result logging (`logAimApiUrl`) and measurement logging are switched off, so results are never sent to Cloudflare for statistics.
- The library asks `speed.cloudflare.com/meta` once to show your network and the nearest Cloudflare location. Cloudflare sees your IP address during any test anyway.
- The library reports one speed value per finished request, so the live needle on this engine moves once per request, not continuously. The LibreSpeed engine updates every 100 ms.

## How the LibreSpeed engine connects

It reads the public server list `https://raw.githubusercontent.com/librespeed/speedtest/master/server-list.json` (with a built-in fallback), probes up to twelve servers at a time, and picks the lowest-latency one. Only HTTPS servers are used. Nothing is sent to any telemetry service.

Results depend on the server, routing, VPN or proxy state and your network. Ping is HTTP round-trip time on a reused connection, not ICMP. Jitter is the mean absolute difference between adjacent latency samples.

## Build

- JDK 17
- Android Gradle Plugin 8.7.3
- Kotlin 2.0.21
- Compose BOM 2024.12.01
- Minimum Android: 8.0 (API 26)

Run `./gradlew --no-daemon assembleDebug`. Run `./gradlew testDebugUnitTest` for the unit tests. GitHub Actions validates the Gradle wrapper, runs the tests and builds the debug APK on pushes to `main` and `redesign/**` and on manual dispatch, then publishes the APK as a workflow artifact.

## Attribution and license

The Glass UI design is adapted from ZedSecure's Glass Speed Test screen.
Copyright (C) 2026 CluvexStudio. See [NOTICE](NOTICE) and [LICENSE](LICENSE).
This project is licensed under AGPL-3.0-or-later.
