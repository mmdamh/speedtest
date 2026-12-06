const JSON_HEADERS = {
  "content-type": "application/json; charset=utf-8",
  "cache-control": "no-store, no-cache, must-revalidate",
  "pragma": "no-cache"
};

function json(body, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: JSON_HEADERS });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    if (request.method === "GET" && url.pathname === "/health") {
      return json({ ok: true, service: "speedtest-cloudflare-token-broker" });
    }
    if (request.method !== "GET" || url.pathname !== "/token") {
      return json({ error: "not_found" }, 404);
    }

    if (!env.CF_ACCOUNT_ID || !env.CF_API_TOKEN || !env.APP_ACCESS_KEY) {
      return json({ error: "broker_not_configured" }, 503);
    }

    const suppliedKey = request.headers.get("X-App-Key") || "";
    if (!constantTimeEqual(suppliedKey, env.APP_ACCESS_KEY)) {
      return json({ error: "unauthorized" }, 401);
    }

    const bytes = Number(url.searchParams.get("bytes") || "140000000");
    if (!Number.isSafeInteger(bytes) || bytes < 1 || bytes > 300000000) {
      return json({ error: "invalid_byte_budget", allowed: "1..300000000" }, 400);
    }

    const eyeballId = crypto.randomUUID().replaceAll("-", "");
    const apiUrl = `https://api.cloudflare.com/client/v4/accounts/${env.CF_ACCOUNT_ID}/networkquality/token`;

    let upstream;
    try {
      upstream = await fetch(apiUrl, {
        method: "POST",
        headers: {
          "authorization": `Bearer ${env.CF_API_TOKEN}`,
          "content-type": "application/json"
        },
        body: JSON.stringify({ bytes, eyeball_id: eyeballId })
      });
    } catch {
      return json({ error: "cloudflare_unreachable" }, 502);
    }

    const payload = await upstream.json().catch(() => null);
    if (!upstream.ok || payload?.success !== true || !payload?.result?.token) {
      return json({
        error: "cloudflare_token_request_failed",
        status: upstream.status,
        messages: payload?.errors || []
      }, 502);
    }

    // The Cloudflare token is returned unchanged and is never logged or persisted.
    return json({ token: payload.result.token, expiresInSeconds: 600 });
  }
};

function constantTimeEqual(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}
