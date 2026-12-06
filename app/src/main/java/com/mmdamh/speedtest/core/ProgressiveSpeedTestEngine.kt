package com.mmdamh.speedtest.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

enum class TestProvider { LIBRESPEED, CLOUDFLARE }
enum class TestProfile { LITE, BALANCED, MAXIMUM }

data class SpeedTestConfig(
    val provider: TestProvider = TestProvider.LIBRESPEED,
    val uploadEnabled: Boolean = true,
    val dataSaver: Boolean = false,
    val profile: TestProfile = TestProfile.BALANCED,
    val cloudflareTokenBrokerUrl: String = "",
    val cloudflareBrokerAccessKey: String = ""
)

data class ProgressiveTestProgress(
    val phase: String,
    val speedMbps: Float = 0f,
    val pingMs: Float? = null,
    val jitterMs: Float? = null,
    val bytesTransferred: Long = 0L,
    val serverName: String? = null,
    val stageBytes: Long = 0L,
    val stageIndex: Int = 0,
    val stageCount: Int = 0,
    val bytesUsed: Long = 0L
)

data class ProgressiveTestResult(
    val serverName: String,
    val provider: TestProvider,
    val pingMs: Float,
    val jitterMs: Float,
    val downloadMbps: Float,
    val uploadMbps: Float?,
    val loadedDownloadMs: Float?,
    val loadedUploadMs: Float?,
    val bytesUsed: Long,
    val elapsedMs: Long,
    val clientIp: String? = null,
    val network: String? = null,
    val colo: String? = null,
    val country: String? = null,
    val downloadSamples: List<Float> = emptyList(),
    val uploadSamples: List<Float> = emptyList()
)

private data class ProgressiveServer(val name: String, val base: String, val dl: String, val ul: String, val ping: String)
private data class Stage(val bytes: Int, val count: Int)

class ProgressiveSpeedTestEngine(
    private val config: SpeedTestConfig,
    private val onProgress: (ProgressiveTestProgress) -> Unit
) {
    @Volatile private var stopped = false
    private val random = SecureRandom()
    private val cloudflareHostIndex = AtomicInteger(0)
    private val cloudflareHosts = listOf("https://t0.speed.cloudflare.com", "https://t1.speed.cloudflare.com", "https://t2.speed.cloudflare.com", "https://t3.speed.cloudflare.com")
    private var token: String? = null
    private var bytesUsed = 0L
    private val totalBudget = when {
        config.dataSaver -> 20_000_000L
        config.profile == TestProfile.LITE -> 35_000_000L
        config.profile == TestProfile.MAXIMUM -> 300_000_000L
        else -> 140_000_000L
    }

    fun cancel() { stopped = true }

    suspend fun run(): ProgressiveTestResult {
        stopped = false
        bytesUsed = 0L
        val start = System.nanoTime()
        token = if (config.provider == TestProvider.CLOUDFLARE) getToken() else null
        val server = if (config.provider == TestProvider.CLOUDFLARE) {
            ProgressiveServer("Cloudflare Anycast", "https://speed.cloudflare.com", "__down", "__up", "__down")
        } else chooseLibreSpeedServer()
        val meta = if (config.provider == TestProvider.CLOUDFLARE) getMeta() else emptyMap()

        val pings = mutableListOf<Float>()
        onProgress(ProgressiveTestProgress("PING", serverName = server.name))
        repeat(20) { i ->
            ensureRunning()
            runCatching { probe(server) }.getOrNull()?.let { pings += it }
            onProgress(ProgressiveTestProgress("PING", pingMs = pings.takeIf { it.isNotEmpty() }?.let(::median),
                jitterMs = jitter(pings), serverName = server.name, stageIndex = i + 1, stageCount = 20, bytesUsed = bytesUsed))
        }
        if (pings.size < 3) throw IOException("Not enough latency samples from the selected server.")
        val ping = median(pings)
        val jitter = jitter(pings)

        val down = measure(server, false, ping, jitter)
        val up = if (config.uploadEnabled) measure(server, true, ping, jitter) else null
        return ProgressiveTestResult(
            serverName = server.name,
            provider = config.provider,
            pingMs = ping,
            jitterMs = jitter,
            downloadMbps = down.first,
            uploadMbps = up?.first,
            loadedDownloadMs = down.second,
            loadedUploadMs = up?.second,
            bytesUsed = bytesUsed,
            elapsedMs = (System.nanoTime() - start) / 1_000_000L,
            clientIp = meta["clientIp"],
            network = meta["asOrganization"],
            colo = listOfNotNull(meta["colo"], meta["coloCity"]).joinToString(" · ").ifBlank { null },
            country = meta["country"],
            downloadSamples = down.third,
            uploadSamples = up?.third.orEmpty()
        )
    }

    private fun stages(): List<Stage> {
        val cloudflare = config.provider == TestProvider.CLOUDFLARE
        val tiny = if (cloudflare) 100_000 else 1_000_000
        val base = when (config.profile) {
            TestProfile.LITE -> listOf(Stage(tiny, 3), Stage(1_000_000, 3), Stage(5_000_000, 2))
            TestProfile.BALANCED -> if (cloudflare) {
                listOf(Stage(tiny, 5), Stage(1_000_000, 4), Stage(10_000_000, 3), Stage(25_000_000, 1))
            } else {
                listOf(Stage(tiny, 5), Stage(1_000_000, 4), Stage(10_000_000, 3), Stage(20_000_000, 1))
            }
            TestProfile.MAXIMUM -> if (cloudflare) {
                listOf(Stage(tiny, 8), Stage(1_000_000, 6), Stage(10_000_000, 5), Stage(25_000_000, 4), Stage(50_000_000, 2))
            } else {
                listOf(Stage(tiny, 8), Stage(1_000_000, 6), Stage(10_000_000, 5), Stage(20_000_000, 6))
            }
        }
        return if (config.dataSaver) listOf(Stage(tiny, 3), Stage(1_000_000, 3), Stage(5_000_000, 1)) else base
    }

    private suspend fun chooseLibreSpeedServer(): ProgressiveServer = withContext(Dispatchers.IO) {
        val candidates = loadServerList()
        if (candidates.isEmpty()) throw IOException("No HTTPS LibreSpeed servers found.")
        val ranked = coroutineScope {
            candidates.map { server -> async { runCatching { server to probe(server) }.getOrNull() } }
                .awaitAll().filterNotNull()
        }
        ranked.minByOrNull { it.second }?.first
            ?: throw IOException("No LibreSpeed server is reachable from this network.")
    }

    private fun loadServerList(): List<ProgressiveServer> {
        val text = runCatching {
            val c = open(SERVER_LIST_URL, 5_000, 5_000)
            try { c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
        }.getOrNull()
        if (text != null) runCatching {
            val array = JSONArray(text)
            val list = buildList {
                for (i in 0 until array.length()) {
                    val o = array.getJSONObject(i)
                    var base = o.optString("server").trim()
                    if (base.startsWith("//")) base = "https:$base"
                    if (base.startsWith("https://")) add(ProgressiveServer(
                        o.optString("name", "LibreSpeed"), base.trimEnd('/'),
                        o.optString("dlURL", "garbage.php"), o.optString("ulURL", "empty.php"),
                        o.optString("pingURL", "empty.php")
                    ))
                }
            }
            if (list.isNotEmpty()) return list
        }
        return FALLBACK
    }

    private suspend fun getToken(): String = withContext(Dispatchers.IO) {
        val endpoint = config.cloudflareTokenBrokerUrl.trim()
        if (!endpoint.startsWith("https://")) throw IOException("Cloudflare requires an HTTPS token-broker URL in Advanced settings.")
        val budget = when {
            config.dataSaver -> 20_000_000L
            config.profile == TestProfile.LITE -> 35_000_000L
            config.profile == TestProfile.MAXIMUM -> 300_000_000L
            else -> 140_000_000L
        }
        val separator = if (endpoint.contains("?")) "&" else "?"
        val brokerUrl = endpoint + separator + "bytes=" + budget
        val c = open(brokerUrl, 6_000, 8_000)
        if (config.cloudflareBrokerAccessKey.isNotBlank()) {
            c.setRequestProperty("X-App-Key", config.cloudflareBrokerAccessKey)
        }
        try {
            if (c.responseCode !in 200..299) throw IOException("Cloudflare token broker returned HTTP ${c.responseCode}.")
            JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optString("token")
                .takeIf { it.isNotBlank() } ?: throw IOException("Token broker JSON must contain a non-empty 'token' field.")
        } finally { c.disconnect() }
    }

    private suspend fun getMeta(): Map<String, String> = withContext(Dispatchers.IO) {
        runCatching {
            val c = open("https://speed.cloudflare.com/meta", 4_000, 4_000)
            try {
                if (c.responseCode !in 200..299) return@runCatching emptyMap()
                val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                buildMap {
                    listOf("clientIp", "asOrganization", "country").forEach { key ->
                        o.optString(key).takeIf { it.isNotBlank() && it != "null" }?.let { put(key, it) }
                    }
                    o.optJSONObject("colo")?.let { colo ->
                        colo.optString("iata").takeIf { it.isNotBlank() }?.let { put("colo", it) }
                        colo.optString("city").takeIf { it.isNotBlank() }?.let { put("coloCity", it) }
                    }
                }
            } finally { c.disconnect() }
        }.getOrDefault(emptyMap())
    }

    private suspend fun measure(
        server: ProgressiveServer,
        upload: Boolean,
        idlePing: Float,
        idleJitter: Float
    ): Triple<Float, Float?, List<Float>> = coroutineScope {
        val phase = if (upload) "UPLOAD" else "DOWNLOAD"
        val plan = stages()
        val total = plan.sumOf { it.count }
        val samples = Collections.synchronizedList(mutableListOf<Float>())
        val loaded = Collections.synchronizedList(mutableListOf<Float>())
        val side = launch(Dispatchers.IO) {
            while (!stopped) {
                delay(400)
                if (!stopped) runCatching { probe(server) }.getOrNull()?.let { loaded += it }
            }
        }
        var index = 0
        try {
            stageLoop@ for (stage in plan) {
                for (requestIndex in 0 until stage.count) {
                    ensureRunning()
                    currentCoroutineContext().ensureActive()
                    if (bytesUsed + stage.bytes > totalBudget) break@stageLoop
                    onProgress(ProgressiveTestProgress(phase, pingMs = idlePing, jitterMs = idleJitter,
                        serverName = server.name, stageBytes = stage.bytes.toLong(), stageIndex = index + 1,
                        stageCount = total, bytesUsed = bytesUsed))
                    val result = transfer(server, upload, stage.bytes)
                    bytesUsed += result.second
                    samples += result.first
                    index++
                    onProgress(ProgressiveTestProgress(phase, result.first, idlePing, idleJitter, result.second,
                        server.name, stage.bytes.toLong(), index, total, bytesUsed))
                }
            }
        } finally { side.cancel() }
        if (samples.isEmpty()) throw IOException("The $phase test transferred no data.")
        Triple(percentile90(samples.toList()), loaded.toList().takeIf { it.isNotEmpty() }?.let(::median), samples.toList())
    }

    private suspend fun transfer(server: ProgressiveServer, upload: Boolean, bytes: Int): Pair<Float, Long> =
        withContext(Dispatchers.IO) {
            ensureRunning()
            val url = if (config.provider == TestProvider.CLOUDFLARE) {
                val host = cloudflareHosts[Math.floorMod(cloudflareHostIndex.getAndIncrement(), cloudflareHosts.size)]
                "$host/${if (upload) "__up" else "__down"}?bytes=$bytes&nocache=${System.nanoTime()}"
            } else {
                val path = if (upload) server.ul else server.dl
                val query = if (upload) "r=${System.nanoTime()}" else "ckSize=${ceil(bytes / 1_048_576.0).toInt()}&r=${System.nanoTime()}"
                "${server.base}/${path.trimStart('/')}?$query"
            }
            val c = open(url, 8_000, 25_000)
            token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            val start = System.nanoTime()
            try {
                var transferred = 0L
                if (upload) {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setFixedLengthStreamingMode(bytes)
                    c.setRequestProperty("Content-Type", "application/octet-stream")
                    val buffer = ByteArray(minOf(64 * 1024, bytes))
                    random.nextBytes(buffer)
                    c.outputStream.use { out ->
                        var remaining = bytes
                        while (remaining > 0) {
                            ensureRunning()
                            val n = minOf(buffer.size, remaining)
                            out.write(buffer, 0, n)
                            remaining -= n
                        }
                        out.flush()
                    }
                }
                val status = c.responseCode
                if (status !in 200..299) {
                    val message = when (status) {
                        401 -> "Cloudflare token is invalid or expired. Retry to request a new token."
                        403 -> "Cloudflare rejected the token for this source IP."
                        413 -> "Upload payload exceeds the endpoint limit."
                        429 -> "Cloudflare token byte budget is exhausted."
                        else -> "Test server returned HTTP $status."
                    }
                    throw IOException(message)
                }
                if (upload) {
                    c.inputStream.use { it.readBytes() }
                    transferred = bytes.toLong()
                } else {
                    val buffer = ByteArray(64 * 1024)
                    c.inputStream.use { input ->
                        while (true) {
                            ensureRunning()
                            val n = input.read(buffer)
                            if (n < 0) break
                            transferred += n
                        }
                    }
                }
                val elapsed = ((System.nanoTime() - start) / 1_000_000_000.0).coerceAtLeast(.001)
                val effectiveBytes = if (!upload && config.provider == TestProvider.LIBRESPEED) max(transferred, bytes.toLong()) else bytes.toLong()
                val speed = (effectiveBytes * 8.0 / elapsed / 1_000_000.0).toFloat()
                speed to (if (upload) bytes.toLong() else transferred)
            } finally { c.disconnect() }
        }

    private suspend fun probe(server: ProgressiveServer): Float = withContext(Dispatchers.IO) {
        ensureRunning()
        val url = if (config.provider == TestProvider.CLOUDFLARE) {
            "${server.base}/__down?bytes=0&nonce=${System.nanoTime()}"
        } else "${server.base}/${server.ping.trimStart('/')}?r=${System.nanoTime()}"
        val c = open(url, 3_000, 3_000)
        token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        val start = System.nanoTime()
        try {
            if (c.responseCode !in 200..299) throw IOException("Latency endpoint failed.")
            c.inputStream.use { it.readBytes() }
            val rtt = (System.nanoTime() - start) / 1_000_000.0
            if (config.provider == TestProvider.CLOUDFLARE) {
                val serverMs = Regex("cfReqDur;dur=([0-9.]+)").find(c.getHeaderField("Server-Timing").orEmpty())
                    ?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 0.0
                max(.1f, (rtt - serverMs).toFloat())
            } else max(.1f, rtt.toFloat())
        } finally { c.disconnect() }
    }

    private fun ensureRunning() {
        if (stopped || Thread.currentThread().isInterrupted) throw CancellationException("Speed test stopped.")
    }

    private fun open(url: String, connect: Int, read: Int): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connect
            readTimeout = read
            useCaches = false
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "SpeedTest-Android/2.0")
            setRequestProperty("Cache-Control", "no-cache, no-store")
            setRequestProperty("Accept-Encoding", "identity")
        }

    private fun median(v: List<Float>): Float {
        val s = v.sorted(); val m = s.size / 2
        return if (s.size % 2 == 0) (s[m - 1] + s[m]) / 2f else s[m]
    }
    private fun jitter(v: List<Float>): Float =
        if (v.size < 2) 0f else v.zipWithNext { a, b -> abs(a - b) }.average().toFloat()
    private fun percentile90(v: List<Float>): Float {
        val s = v.sorted()
        return s[(ceil(s.size * .9).toInt() - 1).coerceIn(0, s.lastIndex)]
    }

    companion object {
        private const val SERVER_LIST_URL = "https://raw.githubusercontent.com/librespeed/speedtest/master/server-list.json"
        private val FALLBACK = listOf(
            ProgressiveServer("Atlanta, United States", "https://atl.speedtest.clouvider.net/backend", "garbage.php", "empty.php", "empty.php"),
            ProgressiveServer("Chicago, United States", "https://chispeed.sharktech.net", "backend/garbage.php", "backend/empty.php", "backend/empty.php"),
            ProgressiveServer("Denver, United States", "https://denspeed.sharktech.net", "backend/garbage.php", "backend/empty.php", "backend/empty.php"),
            ProgressiveServer("New York, United States", "https://nyc.speedtest.clouvider.net/backend", "garbage.php", "empty.php", "empty.php"),
            ProgressiveServer("Virginia, United States", "https://speed.riverside.rocks", "garbage.php", "empty.php", "empty.php")
        )
    }
}
