package com.mmdamh.speedtest.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

private data class ProgressiveServer(val name: String, val base: String, val dl: String, val ul: String, val ping: String)
private data class Sample(val mbps: Float, val bytes: Long)
private data class TransferResult(val mbps: Float, val bytes: Long, val durationMs: Long)
private data class PhaseResult(val mbps: Float, val loadedMs: Float?, val samples: List<Float>)

/**
 * Stepped speed test against public LibreSpeed servers: small requests first, then larger ones.
 *
 * - The total transfer never exceeds the configured budget (see [Ladder]).
 * - It stops climbing as soon as requests get slow, which saves data on slow links.
 * - The reported speed is the 90th percentile of the finished requests.
 * - Latency is measured on a reused connection, so it is a round trip and not a TLS handshake.
 */
class LibreSpeedEngine(
    private val config: SpeedTestConfig,
    private val onProgress: (ProgressiveTestProgress) -> Unit
) : TestRunner {
    @Volatile private var stopped = false
    private val random = SecureRandom()
    private val active: MutableSet<HttpURLConnection> = ConcurrentHashMap.newKeySet()
    private val bytesUsed = AtomicLong(0L)
    private val budget = Ladder.effectiveBudget(config.budgetBytes)

    /** Stops immediately: blocked reads and writes are aborted by closing their sockets. */
    override fun cancel() {
        stopped = true
        active.forEach { runCatching { it.disconnect() } }
    }

    override suspend fun run(): ProgressiveTestResult {
        stopped = false
        bytesUsed.set(0L)
        val started = System.nanoTime()
        onProgress(ProgressiveTestProgress(EnginePhase.SERVER))

        val server = chooseLibreSpeedServer()

        // Warm-up: opens the connection so the samples below are round trips only.
        attempt { probe(server) }
        val pings = ArrayList<Float>()
        for (i in 1..PING_PROBES) {
            ensureRunning()
            attempt { probe(server) }?.let { pings += it }
            onProgress(
                ProgressiveTestProgress(
                    EnginePhase.PING,
                    phaseFraction = i / PING_PROBES.toFloat(),
                    pingMs = pings.takeIf { it.isNotEmpty() }?.let(::median),
                    jitterMs = jitter(pings),
                    serverName = server.name,
                    bytesUsed = bytesUsed.get(),
                    probeIndex = i,
                    probeCount = PING_PROBES
                )
            )
        }
        if (pings.size < MIN_SAMPLES) throw SpeedTestException(ErrorCode.NOT_ENOUGH_LATENCY)
        val pingMs = median(pings)
        val jitterMs = jitter(pings)

        val (downloadBudget, uploadBudget) = Ladder.split(budget, config.uploadEnabled)
        val down = measure(server, false, Ladder.plan(TestProvider.LIBRESPEED, downloadBudget), downloadBudget, pingMs, jitterMs)
        val up = if (config.uploadEnabled) {
            measure(server, true, Ladder.plan(TestProvider.LIBRESPEED, uploadBudget), uploadBudget, pingMs, jitterMs)
        } else null

        return ProgressiveTestResult(
            serverName = server.name,
            provider = TestProvider.LIBRESPEED,
            pingMs = pingMs,
            jitterMs = jitterMs,
            downloadMbps = down.mbps,
            uploadMbps = up?.mbps,
            loadedDownloadMs = down.loadedMs,
            loadedUploadMs = up?.loadedMs,
            bytesUsed = bytesUsed.get(),
            elapsedMs = (System.nanoTime() - started) / 1_000_000L,
            downloadSamples = down.samples,
            uploadSamples = up?.samples.orEmpty()
        )
    }

    // ---- server selection -------------------------------------------------------------

    private suspend fun chooseLibreSpeedServer(): ProgressiveServer = withContext(Dispatchers.IO) {
        val candidates = loadServerList()
        if (candidates.isEmpty()) throw SpeedTestException(ErrorCode.NO_SERVERS)
        val total = candidates.size
        onProgress(ProgressiveTestProgress(EnginePhase.SERVER, candidates = total))
        val gate = Semaphore(SELECTION_CONCURRENCY)
        val probed = AtomicInteger(0)
        val ranked = coroutineScope {
            candidates.map { candidate ->
                async {
                    gate.withPermit {
                        val result = attempt { candidate to probe(candidate, SELECTION_TIMEOUT_MS) }
                        onProgress(
                            ProgressiveTestProgress(
                                EnginePhase.SERVER,
                                phaseFraction = probed.incrementAndGet().toFloat() / total,
                                candidates = total
                            )
                        )
                        result
                    }
                }
            }.awaitAll().filterNotNull()
        }
        ensureRunning()
        ranked.minByOrNull { it.second }?.first ?: throw SpeedTestException(ErrorCode.NO_SERVER_REACHABLE)
    }

    private fun loadServerList(): List<ProgressiveServer> {
        val text = runCatching {
            val c = open(SERVER_LIST_URL, 5_000, 5_000)
            try {
                c.inputStream.bufferedReader().use { it.readText() }
            } finally {
                c.disconnect()
            }
        }.getOrNull()
        if (text != null) {
            val parsed = runCatching {
                val array = JSONArray(text)
                buildList {
                    for (i in 0 until array.length()) {
                        val o = array.getJSONObject(i)
                        var base = o.optString("server").trim()
                        if (base.startsWith("//")) base = "https:$base"
                        if (base.startsWith("https://")) {
                            add(
                                ProgressiveServer(
                                    o.optString("name", "LibreSpeed"), base.trimEnd('/'),
                                    o.optString("dlURL", "garbage.php"), o.optString("ulURL", "empty.php"),
                                    o.optString("pingURL", "empty.php")
                                )
                            )
                        }
                    }
                }
            }.getOrNull()
            if (!parsed.isNullOrEmpty()) return parsed
        }
        return FALLBACK
    }

    // ---- measurement ------------------------------------------------------------------

    private suspend fun measure(
        server: ProgressiveServer,
        upload: Boolean,
        plan: List<Stage>,
        phaseBudget: Long,
        idlePing: Float,
        idleJitter: Float
    ): PhaseResult {
        val phase = if (upload) EnginePhase.UPLOAD else EnginePhase.DOWNLOAD
        val planned = Ladder.plannedBytes(plan).coerceAtLeast(1L)
        val expected = plan.sumOf { it.count }
        val samples = ArrayList<Sample>()
        val loaded = Collections.synchronizedList(ArrayList<Float>())
        var phaseBytes = 0L
        var failures = 0
        var lastError: SpeedTestException? = null
        val phaseStart = System.nanoTime()

        fun report(live: Float, sample: Float?, inFlight: Long, result: Float? = null) {
            val fraction = if (result != null) 1f else ((phaseBytes + inFlight).toFloat() / planned).coerceIn(0f, 1f)
            onProgress(
                ProgressiveTestProgress(
                    phase,
                    phaseFraction = fraction,
                    liveMbps = live,
                    sampleMbps = sample,
                    phaseResultMbps = result,
                    pingMs = idlePing,
                    jitterMs = idleJitter,
                    loadedMs = loaded.toList().takeIf { it.isNotEmpty() }?.let(::median),
                    bytesUsed = bytesUsed.get() + inFlight,
                    serverName = server.name,
                    expectedSamples = expected
                )
            )
        }
        report(0f, null, 0L)

        coroutineScope {
            val side = launch(Dispatchers.IO) {
                while (isActive && !stopped) {
                    delay(LOADED_PROBE_INTERVAL_MS)
                    if (!stopped) attempt { probe(server) }?.let { loaded += it }
                }
            }
            try {
                stageLoop@ for (stage in plan) {
                    val durations = ArrayList<Long>()
                    for (k in 0 until stage.count) {
                        ensureRunning()
                        currentCoroutineContext().ensureActive()
                        if (phaseBytes + stage.bytes > phaseBudget) break@stageLoop
                        if (samples.size >= MIN_SAMPLES && elapsedMs(phaseStart) > PHASE_TIME_CAP_MS) break@stageLoop
                        try {
                            val r = transfer(server, upload, stage.bytes) { live, inFlight -> report(live, null, inFlight) }
                            phaseBytes += r.bytes
                            bytesUsed.addAndGet(r.bytes)
                            samples += Sample(r.mbps, r.bytes)
                            durations += r.durationMs
                            report(r.mbps, r.mbps, 0L)
                            if (r.durationMs > SLOW_REQUEST_MS && samples.size >= MIN_SAMPLES) break@stageLoop
                            if (r.durationMs >= ESCALATE_CUTOFF_MS && k + 1 >= REQUESTS_WHEN_SLOW) break
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: IOException) {
                            if (stopped) throw CancellationException("Speed test stopped.")
                            failures++
                            lastError = e as? SpeedTestException ?: SpeedTestException(ErrorCode.NETWORK, e.message, e)
                            if (samples.size >= MIN_SAMPLES || failures >= 2) break@stageLoop
                        }
                    }
                    // Requests at this size are already slow: bigger ones would only burn data.
                    if (durations.isNotEmpty() && medianLong(durations) >= ESCALATE_CUTOFF_MS) break@stageLoop
                }
            } finally {
                side.cancel()
            }
        }

        if (samples.isEmpty() || (samples.size < MIN_SAMPLES && lastError != null)) {
            throw lastError ?: SpeedTestException(ErrorCode.NO_DATA)
        }
        // Tiny requests are dominated by latency, so they are left out when larger ones exist.
        val pool = samples.filter { it.bytes >= 1_000_000L }.ifEmpty { samples }
        val speed = percentile90(pool.map { it.mbps })
        report(speed, null, 0L, result = speed)
        return PhaseResult(
            speed,
            loaded.toList().takeIf { it.isNotEmpty() }?.let(::median),
            samples.map { it.mbps }
        )
    }

    private suspend fun transfer(
        server: ProgressiveServer,
        upload: Boolean,
        bytes: Int,
        onLive: (Float, Long) -> Unit
    ): TransferResult = withContext(Dispatchers.IO) {
        ensureRunning()
        val path = if (upload) server.ul else server.dl
        val query = if (upload) "r=${System.nanoTime()}" else "ckSize=${bytes / Ladder.MIB}&r=${System.nanoTime()}"
        val url = "${server.base}/${path.trimStart('/')}?$query"
        val c = open(url, 8_000, 25_000)
        active += c
        val start = System.nanoTime()
        var lastLive = start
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
                        transferred += n
                        val now = System.nanoTime()
                        if (now - lastLive >= LIVE_INTERVAL_NS && now - start >= LIVE_WARMUP_NS) {
                            lastLive = now
                            onLive(mbps(transferred, now - start), transferred)
                        }
                    }
                    out.flush()
                }
            }
            val status = c.responseCode
            if (status !in 200..299) throw httpError(status)
            if (upload) {
                c.inputStream.use { it.readBytes() }
                transferred = bytes.toLong()
            } else {
                val buffer = ByteArray(64 * 1024)
                transferred = 0L
                c.inputStream.use { input ->
                    while (true) {
                        ensureRunning()
                        val n = input.read(buffer)
                        if (n < 0) break
                        transferred += n
                        val now = System.nanoTime()
                        if (now - lastLive >= LIVE_INTERVAL_NS && now - start >= LIVE_WARMUP_NS) {
                            lastLive = now
                            onLive(mbps(transferred, now - start), transferred)
                        }
                    }
                }
            }
            if (transferred <= 0L) throw SpeedTestException(ErrorCode.NO_DATA)
            val end = System.nanoTime()
            TransferResult(mbps(transferred, end - start), transferred, (end - start) / 1_000_000L)
        } finally {
            active.remove(c)
            c.disconnect()
        }
    }

    /**
     * One latency sample in milliseconds. The body is read to the end and the stream is closed
     * without disconnecting, so the connection returns to the pool and the next probe reuses it.
     */
    private suspend fun probe(server: ProgressiveServer, timeoutMs: Int = 3_000): Float = withContext(Dispatchers.IO) {
        ensureRunning()
        val url = "${server.base}/${server.ping.trimStart('/')}?r=${System.nanoTime()}"
        val c = open(url, timeoutMs, timeoutMs)
        active += c
        val start = System.nanoTime()
        var clean = false
        try {
            val status = c.responseCode
            if (status !in 200..299) throw SpeedTestException(ErrorCode.HTTP, status.toString())
            c.inputStream.use { it.readBytes() }
            val rtt = (System.nanoTime() - start) / 1_000_000.0
            clean = true
            max(.1f, rtt.toFloat())
        } finally {
            active.remove(c)
            if (!clean) c.disconnect()
        }
    }

    private fun httpError(status: Int): SpeedTestException = when {
        status == 413 -> SpeedTestException(ErrorCode.UPLOAD_TOO_LARGE, status.toString())
        else -> SpeedTestException(ErrorCode.HTTP, status.toString())
    }

    private fun ensureRunning() {
        if (stopped || Thread.currentThread().isInterrupted) throw CancellationException("Speed test stopped.")
    }

    private fun open(url: String, connect: Int, read: Int): HttpURLConnection {
        if (!url.startsWith("https://")) throw SpeedTestException(ErrorCode.NETWORK, "Refusing a non-HTTPS URL")
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connect
            readTimeout = read
            useCaches = false
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "SpeedTest-Android/2.0")
            setRequestProperty("Cache-Control", "no-cache, no-store")
            setRequestProperty("Accept-Encoding", "identity")
        }
    }

    private companion object {
        const val PING_PROBES = 20
        const val MIN_SAMPLES = 3
        const val ESCALATE_CUTOFF_MS = 1_000L
        const val SLOW_REQUEST_MS = 3_000L
        const val REQUESTS_WHEN_SLOW = 4
        const val PHASE_TIME_CAP_MS = 20_000L
        const val LOADED_PROBE_INTERVAL_MS = 400L
        const val LIVE_INTERVAL_NS = 100_000_000L
        const val LIVE_WARMUP_NS = 250_000_000L
        const val SELECTION_CONCURRENCY = 12
        const val SELECTION_TIMEOUT_MS = 2_500
        const val SERVER_LIST_URL = "https://raw.githubusercontent.com/librespeed/speedtest/master/server-list.json"

        val FALLBACK = listOf(
            ProgressiveServer("Atlanta, United States", "https://atl.speedtest.clouvider.net/backend", "garbage.php", "empty.php", "empty.php"),
            ProgressiveServer("Chicago, United States", "https://chispeed.sharktech.net", "backend/garbage.php", "backend/empty.php", "backend/empty.php"),
            ProgressiveServer("Denver, United States", "https://denspeed.sharktech.net", "backend/garbage.php", "backend/empty.php", "backend/empty.php"),
            ProgressiveServer("New York, United States", "https://nyc.speedtest.clouvider.net/backend", "garbage.php", "empty.php", "empty.php"),
            ProgressiveServer("Virginia, United States", "https://speed.riverside.rocks", "garbage.php", "empty.php", "empty.php")
        )
    }
}

/** Runs [block]; returns null on any failure except cancellation, which must propagate. */
private inline fun <T> attempt(block: () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}

private fun elapsedMs(sinceNanos: Long): Long = (System.nanoTime() - sinceNanos) / 1_000_000L

private fun mbps(bytes: Long, nanos: Long): Float =
    (bytes * 8.0 / (nanos / 1e9).coerceAtLeast(0.001) / 1e6).toFloat()

private fun median(v: List<Float>): Float {
    val s = v.sorted()
    val m = s.size / 2
    return if (s.size % 2 == 0) (s[m - 1] + s[m]) / 2f else s[m]
}

private fun medianLong(v: List<Long>): Long {
    val s = v.sorted()
    val m = s.size / 2
    return if (s.size % 2 == 0) (s[m - 1] + s[m]) / 2 else s[m]
}

private fun jitter(v: List<Float>): Float =
    if (v.size < 2) 0f else v.zipWithNext { a, b -> abs(a - b) }.average().toFloat()

private fun percentile90(v: List<Float>): Float {
    val s = v.sorted()
    return s[(ceil(s.size * .9).toInt() - 1).coerceIn(0, s.lastIndex)]
}
