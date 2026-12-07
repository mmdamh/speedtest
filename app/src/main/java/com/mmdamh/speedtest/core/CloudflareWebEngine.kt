package com.mmdamh.speedtest.core

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream

/**
 * Runs Cloudflare's official, open-source `@cloudflare/speedtest` library (MIT, bundled in
 * assets/cloudflare) inside a hidden WebView and turns its events into [ProgressiveTestProgress].
 *
 * No token, account or Authorization header is involved: the library talks to the public
 * `speed.cloudflare.com` endpoints, exactly as the website does. Hardening:
 *  - the page and the library are served from the app's assets, never from the network;
 *  - only `speed.cloudflare.com` and its subdomains may be reached, everything else is refused;
 *  - navigation is blocked and a Content-Security-Policy repeats the same allowlist;
 *  - the library's own result logging (`logAimApiUrl`) is switched off in engine.js.
 */
class CloudflareWebEngine(
    context: Context,
    private val config: SpeedTestConfig,
    private val onProgress: (ProgressiveTestProgress) -> Unit
) : TestRunner {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val budget = Ladder.effectiveBudget(config.budgetBytes)
    private val plannedDown: List<Stage>
    private val plannedUp: List<Stage>

    // Everything below is touched only on the main thread.
    private var webView: WebView? = null
    private var outcome: CompletableDeferred<ProgressiveTestResult>? = null
    private var ready = false
    private var finished = false
    @Volatile private var lastEventAt = System.nanoTime()
    private var startedAt = System.nanoTime()
    private var phase = EnginePhase.SERVER
    private var pingMs: Float? = null
    private var jitterMs: Float? = null
    private var downBytes = 0L
    private var upBytes = 0L
    private var downSamples = 0
    private var upSamples = 0
    private var downMbps: Float? = null
    private var upMbps: Float? = null
    private var downLoaded: Float? = null
    private var upLoaded: Float? = null
    private var lastWarning: String? = null
    private var lastWarningStatus: Int? = null

    init {
        val (downBudget, upBudget) = Ladder.split(budget, config.uploadEnabled)
        plannedDown = Ladder.plan(TestProvider.CLOUDFLARE, downBudget)
        plannedUp = if (config.uploadEnabled) Ladder.plan(TestProvider.CLOUDFLARE, upBudget) else emptyList()
    }

    override suspend fun run(): ProgressiveTestResult = coroutineScope {
        val result = CompletableDeferred<ProgressiveTestResult>()
        withContext(Dispatchers.Main) {
            outcome = result
            ready = false
            finished = false
            startedAt = System.nanoTime()
            lastEventAt = startedAt
            onProgress(ProgressiveTestProgress(EnginePhase.SERVER, serverName = SERVER_NAME))
            create()
        }
        val watchdog = launch {
            while (true) {
                delay(1_000L)
                val idleMs = (System.nanoTime() - lastEventAt) / 1_000_000L
                val limit = if (ready) IDLE_TIMEOUT_MS else READY_TIMEOUT_MS
                if (idleMs > limit) {
                    val code = if (ready) ErrorCode.NETWORK else ErrorCode.ENGINE_UNAVAILABLE
                    result.completeExceptionally(SpeedTestException(code, "No answer for ${idleMs / 1000}s"))
                    break
                }
            }
        }
        try {
            result.await()
        } finally {
            watchdog.cancel()
            withContext(NonCancellable + Dispatchers.Main) { destroy() }
        }
    }

    override fun cancel() {
        main.post { outcome?.cancel() }
    }

    // ---- WebView lifecycle ------------------------------------------------------------

    @SuppressLint("SetJavaScriptEnabled")
    private fun create() {
        val view = try {
            WebView(appContext)
        } catch (e: Exception) {
            outcome?.completeExceptionally(SpeedTestException(ErrorCode.ENGINE_UNAVAILABLE, e.message, e))
            return
        }
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_NO_CACHE
            setGeolocationEnabled(false)
        }
        view.addJavascriptInterface(Bridge(), BRIDGE_NAME)
        view.webViewClient = Client()
        webView = view
        view.loadUrl(START_URL)
    }

    private fun destroy() {
        val view = webView ?: return
        webView = null
        runCatching {
            view.removeJavascriptInterface(BRIDGE_NAME)
            view.stopLoading()
            view.loadUrl("about:blank")
            view.destroy()
        }
    }

    private inner class Bridge {
        @JavascriptInterface
        fun post(json: String) {
            main.post { handle(json) }
        }
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url
            val host = url.host.orEmpty()
            if (url.scheme == "https" && host == ASSET_HOST) return asset(url.path.orEmpty().trimStart('/'))
            if (url.scheme == "https" && (host == API_HOST || host.endsWith(".$API_HOST"))) return null
            return blocked()
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                outcome?.completeExceptionally(SpeedTestException(ErrorCode.ENGINE_UNAVAILABLE, error.description?.toString()))
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            outcome?.completeExceptionally(SpeedTestException(ErrorCode.ENGINE_UNAVAILABLE, "The web engine stopped"))
            return true
        }

        private fun asset(name: String): WebResourceResponse {
            val mime = when {
                name == "engine.html" -> "text/html"
                name == "engine.js" || name == "speedtest.js" -> "text/javascript"
                else -> return blocked()
            }
            return try {
                WebResourceResponse(
                    mime, "utf-8", 200, "OK",
                    mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff"),
                    appContext.assets.open("cloudflare/$name")
                )
            } catch (e: Exception) {
                blocked()
            }
        }

        private fun blocked() = WebResourceResponse(
            "text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0))
        )
    }

    // ---- messages from engine.js ------------------------------------------------------

    private fun handle(json: String) {
        val done = outcome ?: return
        if (done.isCompleted || finished) return
        lastEventAt = System.nanoTime()
        val m = runCatching { JSONObject(json) }.getOrNull() ?: return
        when (m.optString("t")) {
            "ready" -> {
                ready = true
                val payload = JSONObject().put("measurements", measurements()).toString()
                // JSONObject.quote produces a valid JavaScript string literal.
                webView?.evaluateJavascript("startTest(${JSONObject.quote(payload)})", null)
                phase = EnginePhase.PING
                emit(fraction = 0f)
            }
            "phase" -> onPhase(m.optString("type"))
            "latency" -> {
                phase = EnginePhase.PING
                pingMs = m.floatOrNull("ping") ?: pingMs
                jitterMs = m.floatOrNull("jitter") ?: jitterMs
                emit(fraction = (m.optInt("n") / LATENCY_PACKETS.toFloat()).coerceIn(0f, 1f), probeIndex = m.optInt("n"))
            }
            "bw" -> onBandwidth(m)
            "warn" -> {
                lastWarning = m.optString("message")
                lastWarningStatus = if (m.isNull("status")) null else m.optInt("status")
            }
            "done" -> onDone(m, done)
        }
    }

    private fun onPhase(type: String) {
        val next = when (type) {
            "latency" -> EnginePhase.PING
            "download" -> EnginePhase.DOWNLOAD
            "upload" -> EnginePhase.UPLOAD
            else -> return
        }
        if (next == phase) return
        // Leaving a transfer phase: publish its final number before the next one starts.
        if (phase == EnginePhase.DOWNLOAD) emit(fraction = 1f, result = downMbps)
        phase = next
        emit(fraction = 0f)
    }

    private fun onBandwidth(m: JSONObject) {
        val isDown = m.optString("dir") == "down"
        val phaseNow = if (isDown) EnginePhase.DOWNLOAD else EnginePhase.UPLOAD
        phase = phaseNow
        val n = m.optInt("n")
        val last = m.floatOrNull("last")
        val mbps = m.floatOrNull("mbps")
        val bytes = m.optLong("bytes")
        val plannedBytes = Ladder.plannedBytes(if (isDown) plannedDown else plannedUp).coerceAtLeast(1L)
        val newSample = n > (if (isDown) downSamples else upSamples)
        if (isDown) {
            downBytes = bytes; downSamples = n; downMbps = mbps ?: downMbps
            downLoaded = m.floatOrNull("loaded") ?: downLoaded
        } else {
            upBytes = bytes; upSamples = n; upMbps = mbps ?: upMbps
            upLoaded = m.floatOrNull("loaded") ?: upLoaded
        }
        emit(
            fraction = (bytes.toFloat() / plannedBytes).coerceIn(0f, 1f),
            live = last ?: 0f,
            sample = if (newSample) last else null
        )
    }

    private fun onDone(m: JSONObject, done: CompletableDeferred<ProgressiveTestResult>) {
        finished = true
        val ping = m.floatOrNull("ping")
        val down = m.floatOrNull("down")?.div(1e6f)
        val up = m.floatOrNull("up")?.div(1e6f)
        if (ping == null) {
            done.completeExceptionally(SpeedTestException(ErrorCode.NOT_ENOUGH_LATENCY, lastWarning))
            return
        }
        if (down == null) {
            done.completeExceptionally(failure())
            return
        }
        downMbps = down
        upMbps = up
        phase = if (config.uploadEnabled) EnginePhase.UPLOAD else EnginePhase.DOWNLOAD
        emit(fraction = 1f, result = if (config.uploadEnabled) up else down)
        val meta = m.optJSONObject("meta")
        done.complete(
            ProgressiveTestResult(
                serverName = SERVER_NAME,
                provider = TestProvider.CLOUDFLARE,
                pingMs = ping,
                jitterMs = m.floatOrNull("jitter") ?: jitterMs ?: 0f,
                downloadMbps = down,
                uploadMbps = if (config.uploadEnabled) up else null,
                loadedDownloadMs = m.floatOrNull("loadedDown"),
                loadedUploadMs = m.floatOrNull("loadedUp"),
                bytesUsed = downBytes + upBytes,
                elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L,
                clientIp = meta?.stringOrNull("ip"),
                network = meta?.stringOrNull("network"),
                colo = meta?.stringOrNull("colo"),
                country = meta?.stringOrNull("country"),
                downloadSamples = m.floatList("downSamples"),
                uploadSamples = m.floatList("upSamples")
            )
        )
    }

    private fun failure(): SpeedTestException {
        val status = lastWarningStatus
        return when {
            status == 413 -> SpeedTestException(ErrorCode.UPLOAD_TOO_LARGE, status.toString())
            status != null -> SpeedTestException(ErrorCode.HTTP, status.toString())
            lastWarning != null -> SpeedTestException(ErrorCode.NETWORK, lastWarning)
            else -> SpeedTestException(ErrorCode.NO_DATA)
        }
    }

    private fun emit(
        fraction: Float,
        live: Float = 0f,
        sample: Float? = null,
        result: Float? = null,
        probeIndex: Int = 0
    ) {
        val loaded = if (phase == EnginePhase.UPLOAD) upLoaded else downLoaded
        onProgress(
            ProgressiveTestProgress(
                phase = phase,
                phaseFraction = fraction,
                liveMbps = live,
                sampleMbps = sample,
                phaseResultMbps = result,
                pingMs = pingMs,
                jitterMs = jitterMs,
                loadedMs = loaded,
                bytesUsed = downBytes + upBytes,
                serverName = SERVER_NAME,
                expectedSamples = when (phase) {
                    EnginePhase.DOWNLOAD -> plannedDown.sumOf { it.count }
                    EnginePhase.UPLOAD -> plannedUp.sumOf { it.count }
                    else -> 0
                },
                probeIndex = probeIndex,
                probeCount = if (phase == EnginePhase.PING) LATENCY_PACKETS else 0
            )
        )
    }

    /**
     * The library's own stepped list, cut to the user's data budget by [Ladder]: latency first,
     * then the download rungs, then the upload rungs. The library still stops climbing by itself
     * as soon as requests take longer than a second, so slow links use less than the budget.
     */
    private fun measurements(): JSONArray {
        val array = JSONArray()
        array.put(JSONObject().put("type", "latency").put("numPackets", LATENCY_PACKETS))
        fun add(type: String, plan: List<Stage>) = plan.forEachIndexed { i, stage ->
            val step = JSONObject().put("type", type).put("bytes", stage.bytes).put("count", stage.count)
            if (i == 0) step.put("bypassMinDuration", true)
            array.put(step)
        }
        add("download", plannedDown)
        add("upload", plannedUp)
        return array
    }

    private companion object {
        const val SERVER_NAME = "Cloudflare Anycast"
        const val BRIDGE_NAME = "SpeedBridge"
        const val ASSET_HOST = "appassets.androidplatform.net"
        const val API_HOST = "speed.cloudflare.com"
        const val START_URL = "https://$ASSET_HOST/engine.html"
        const val LATENCY_PACKETS = 21
        const val READY_TIMEOUT_MS = 12_000L
        const val IDLE_TIMEOUT_MS = 45_000L
    }
}

private fun JSONObject.floatOrNull(key: String): Float? =
    if (isNull(key) || !has(key)) null else optDouble(key).takeIf { !it.isNaN() }?.toFloat()

private fun JSONObject.stringOrNull(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

private fun JSONObject.floatList(key: String): List<Float> {
    val array = optJSONArray(key) ?: return emptyList()
    return List(array.length()) { array.optDouble(it).toFloat() }
}
