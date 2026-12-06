# Cloudflare Network Quality token broker

The Android app must never contain a Cloudflare API token. Cloudflare's current Network Quality API requires a short-lived authorization token for each measurement session. This Worker keeps the account API token server-side and returns only the short-lived measurement token.

## 1. Cloudflare prerequisites

1. Enable Network Quality for your Cloudflare account.
2. Create an API token with **Account > Network Quality > Edit**.
3. Copy the Account ID from the Cloudflare dashboard.

## 2. Deploy

From this directory:

```sh
npm install -g wrangler
wrangler login
wrangler secret put CF_ACCOUNT_ID
wrangler secret put CF_API_TOKEN
wrangler secret put APP_ACCESS_KEY
wrangler deploy
```

Set the values when prompted. Generate a long random value for `APP_ACCESS_KEY`; do not reuse your Cloudflare API token as this key.

## 3. Configure the Android app

In SpeedTest > Advanced settings:

- Engine: Cloudflare Network Quality
- HTTPS token broker URL: `https://YOUR-WORKER.workers.dev/token`
- Worker access key: the value stored as `APP_ACCESS_KEY`

The app asks the Worker for a byte budget matching the selected test profile and data-saver setting. The Worker requests a Cloudflare token for that budget and returns `{"token":"..."}`.

## Security notes

- Never put `CF_API_TOKEN` or `CF_ACCOUNT_ID` into Android source, resources, Gradle properties, or APK assets.
- The app access key is a client-side credential and can be extracted from a device configured with it. Treat this Worker as a personal/private integration, not a public anonymous service. For a public release, add a stronger user/device authorization layer and abuse controls before enabling token issuance.
- Do not log or persist returned Cloudflare measurement tokens.
- Cloudflare measurement tokens expire after 10 minutes and have a fixed byte budget. A 401 requires a new on-demand test; do not silently retry the old token.
- Do not set `source_ips` unless you can guarantee that the source IP seen by the Worker matches the address used for the measurement requests. Mobile IPv4/IPv6 and carrier routing can differ.

See the official Cloudflare Network Quality documentation:
https://developers.cloudflare.com/network-quality/guides/authorization-tokens/
https://developers.cloudflare.com/network-quality/reference/measurement-endpoints/
