package com.mmdamh.speedtest.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

data class SpeedTestServer(
    val name: String,
    val baseUrl: String,
    val downloadPath: String,
    val uploadPath: String,
    val pingPath: String
)

data class SpeedTestProgress(
    val phase: String,
    val speedMbps: Float = 0f,
    val pingMs: Float? = null,
    val jitterMs: Float? = null,
    val bytesTransferred: Long = 0L,
    val serverName: String? = null
)

data class SpeedTestResult(
    val server: SpeedTestServer,
    val pingMs: Float,
    val jitterMs: Float,
    val downloadMbps: Float,
    val uploadMbps: Float,
    val loadedDownloadMs: Float?,
    val loadedUploadMs: Float?
)

class SpeedTestEngine(
    private val dataSaver: Boolean,
    private val onProgress: (SpeedTestProgress) -> Unit
) {
    // The cap is per direction: 25 MiB down + 25 MiB up in data-saver mode.
    private val maxBytesPerDirection = if (dataSaver) 25L * 1024 * 1024 else 100L * 1024 * 1024
    private val transferWindowMs = 6_000L
    private val requestBytes = 4 * 1024 * 1024
    private val random = SecureRandom()

    suspend fun run(): SpeedTestResult {
        val server = selectServer()
        onProgress(SpeedTestProgress("PING", serverName = server.name))
        val pings = measureLatency(server, 10) { value ->
            onProgress(SpeedTestProgress("PING", pingMs = value, serverName = server.name))
        }
        if (pings.isEmpty()) throw IOException("The selected test server did not respond.")
        val ping = median(pings)
        val jitter = meanJitter(pings)

        onProgress(SpeedTestProgress("DOWNLOAD", pingMs = ping, jitterMs = jitter, serverName = server.name))
        val download = measureTransfer(server, upload = false) { speed, bytes ->
            onProgress(SpeedTestProgress("DOWNLOAD", speed, ping, jitter, bytes, server.name))
        }

        onProgress(SpeedTestProgress("UPLOAD", pingMs = ping, jitterMs = jitter, serverName = server.name))
        val upload = measureTransfer(server, upload = true) { speed, bytes ->
            onProgress(SpeedTestProgress("UPLOAD", speed, ping, jitter, bytes, server.name))
        }

        return SpeedTestResult(
            server, ping, jitter, download.first, upload.first, download.second, upload.second
        )
    }

    private suspend fun selectServer(): SpeedTestServer = withContext(Dispatchers.IO) {
        val candidates = loadServers()
        if (candidates.isEmpty()) throw IOException("No compatible HTTPS test servers were found.")
        val semaphore = Semaphore(8)
        val results = coroutineScope {
            candidates.map { server ->
                async {
                    semaphore.withPermit {
                        runCatching { server to probe(server) }.getOrNull()
                    }
                }
            }.awaitAll().filterNotNull()
        }
        results.minByOrNull { it.second }?.first
            ?: throw IOException("No test server is reachable from this network.")
    }

    private fun loadServers(): List<SpeedTestServer> {
        val json = runCatching {
            val connection = (URL(SERVER_LIST_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 5_000
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
            }
            try {
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()

        if (json != null) {
            val parsed = runCatching {
                val array = JSONArray(json)
                buildList {
                    for (index in 0 until array.length()) {
                        val item = array.getJSONObject(index)
                        var base = item.optString("server").trim()
                        if (base.startsWith("//")) base = "https:$base"
                        if (base.startsWith("https://")) {
                            add(
                                SpeedTestServer(
                                    item.optString("name", "LibreSpeed server"),
                                    base.trimEnd('/'),
                                    item.optString("dlURL", "garbage.php"),
                                    item.optString("ulURL", "empty.php"),
                                    item.optString("pingURL", "empty.php")
                                )
                            )
                        }
                    }
                }
            }.getOrNull()
            if (!parsed.isNullOrEmpty()) return parsed
        }
        return FALLBACK_SERVERS
    }

    private suspend fun measureLatency(
        server: SpeedTestServer,
        count: Int,
        onSample: (Float) -> Unit
    ): List<Float> = withContext(Dispatchers.IO) {
        val values = ArrayList<Float>(count)
        repeat(count) {
            currentCoroutineContext().ensureActive()
            runCatching { probe(server) }.getOrNull()?.let {
                values += it
                onSample(it)
            }
        }
        values
    }

    private fun probe(server: SpeedTestServer): Float {
        val url = endpoint(server, server.pingPath, "r=${System.nanoTime()}")
        val started = System.nanoTime()
        val connection = open(url, 2_500, 2_500)
        return try {
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("Ping endpoint returned HTTP $status")
            connection.inputStream.use { it.readBytes() }
            ((System.nanoTime() - started) / 1_000_000f).coerceAtLeast(0.1f)
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun measureTransfer(
        server: SpeedTestServer,
        upload: Boolean,
        onSample: (Float, Long) -> Unit
    ): Pair<Float, Float?> = coroutineScope {
        val started = System.nanoTime()
        val deadline = started + transferWindowMs * 1_000_000L
        val reserved = AtomicLong(0L)
        val transferred = AtomicLong(0L)
        val failures = AtomicLong(0L)
        val loadedPings = Collections.synchronizedList(mutableListOf<Float>())

        val latencyJob = launch(Dispatchers.IO) {
            while (System.nanoTime() < deadline) {
                currentCoroutineContext().ensureActive()
                delay(450L)
                runCatching { probe(server) }.getOrNull()?.let { loadedPings.add(it) }
            }
        }

        val workerCount = if (upload) 2 else 3
        val workers = (0 until workerCount).map {
            async(Dispatchers.IO) {
                var consecutiveFailures = 0
                while (System.nanoTime() < deadline) {
                    currentCoroutineContext().ensureActive()
                    var reservedSlot = false
                    while (!reservedSlot) {
                        val current = reserved.get()
                        if (current + requestBytes > maxBytesPerDirection) break
                        reservedSlot = reserved.compareAndSet(current, current + requestBytes)
                    }
                    if (!reservedSlot) break

                    try {
                        val bytes = if (upload) uploadOnce(server) else downloadOnce(server)
                        if (bytes <= 0L) throw IOException("The test endpoint returned no data.")
                        val total = transferred.addAndGet(bytes)
                        val seconds = ((System.nanoTime() - started) / 1_000_000_000.0).coerceAtLeast(0.001)
                        onSample((total * 8.0 / seconds / 1_000_000.0).toFloat(), total)
                        consecutiveFailures = 0
                    } catch (error: Exception) {
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        failures.incrementAndGet()
                        consecutiveFailures++
                        if (consecutiveFailures >= 2) break
                    }
                }
            }
        }

        try {
            workers.awaitAll()
        } finally {
            latencyJob.cancel()
        }

        val seconds = ((System.nanoTime() - started) / 1_000_000_000.0).coerceAtLeast(0.001)
        val totalBytes = transferred.get()
        if (totalBytes == 0L) {
            val direction = if (upload) "upload" else "download"
            throw IOException("The $direction test failed. The selected server may be unavailable.")
        }
        val average = (totalBytes * 8.0 / seconds / 1_000_000.0).toFloat()
        val loaded = loadedPings.toList().takeIf { it.isNotEmpty() }?.let(::median)
        average to loaded
    }

    private fun downloadOnce(server: SpeedTestServer): Long {
        val connection = open(
            endpoint(server, server.downloadPath, "ckSize=4&r=${System.nanoTime()}"),
            5_000,
            5_000
        )
        return try {
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("Download endpoint returned HTTP $status")
            var total = 0L
            val buffer = ByteArray(64 * 1024)
            connection.inputStream.use { input ->
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                }
            }
            total
        } finally {
            connection.disconnect()
        }
    }

    private fun uploadOnce(server: SpeedTestServer): Long {
        val connection = open(
            endpoint(server, server.uploadPath, "r=${System.nanoTime()}"),
            5_000,
            5_000
        ).apply {
            requestMethod = "POST"
            doOutput = true
            setFixedLengthStreamingMode(requestBytes)
            setRequestProperty("Content-Type", "application/octet-stream")
        }
        val buffer = ByteArray(64 * 1024)
        random.nextBytes(buffer)
        return try {
            connection.outputStream.use { output ->
                var remaining = requestBytes
                while (remaining > 0) {
                    val count = minOf(buffer.size, remaining)
                    output.write(buffer, 0, count)
                    remaining -= count
                }
                output.flush()
            }
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("Upload endpoint returned HTTP $status")
            connection.inputStream.use { it.readBytes() }
            requestBytes.toLong()
        } finally {
            connection.disconnect()
        }
    }

    private fun endpoint(server: SpeedTestServer, path: String, query: String): String {
        val cleanPath = path.trimStart('/')
        val separator = if (cleanPath.contains('?')) "&" else "?"
        return "${server.baseUrl}/$cleanPath$separator$query"
    }

    private fun open(url: String, connectTimeout: Int, readTimeout: Int): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            this.connectTimeout = connectTimeout
            this.readTimeout = readTimeout
            useCaches = false
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "SpeedTest-Android/1.0")
            setRequestProperty("Cache-Control", "no-cache, no-store")
            setRequestProperty("Accept-Encoding", "identity")
        }

    private fun median(values: List<Float>): Float {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2f else sorted[middle]
    }

    private fun meanJitter(values: List<Float>): Float {
        if (values.size < 2) return 0f
        return values.zipWithNext { first, second -> abs(second - first) }.average().toFloat()
    }

    companion object {
        private const val SERVER_LIST_URL =
            "https://raw.githubusercontent.com/librespeed/speedtest/master/server-list.json"

        private val FALLBACK_SERVERS = listOf(
            SpeedTestServer("Atlanta, United States", "https://atl.speedtest.clouvider.net/backend", "garbage.php", "empty.php", "empty.php"),
            SpeedTestServer("Chicago, United States", "https://chispeed.sharktech.net", "backend/garbage.php", "backend/empty.php", "backend/empty.php"),
            SpeedTestServer("Denver, United States", "https://denspeed.sharktech.net", "backend/garbage.php", "backend/empty.php", "backend/empty.php"),
            SpeedTestServer("New York, United States", "https://nyc.speedtest.clouvider.net/backend", "garbage.php", "empty.php", "empty.php"),
            SpeedTestServer("Virginia, United States", "https://speed.riverside.rocks", "garbage.php", "empty.php", "empty.php")
        )
    }
}
