package com.mmdamh.speedtest.core

import java.io.IOException

enum class EnginePhase { SERVER, PING, DOWNLOAD, UPLOAD }

/** Machine-readable failure reasons. The UI maps each one to a localized message. */
enum class ErrorCode {
    NO_SERVERS, NO_SERVER_REACHABLE, NOT_ENOUGH_LATENCY,
    UPLOAD_TOO_LARGE, NO_DATA, HTTP, NETWORK, ENGINE_UNAVAILABLE
}

class SpeedTestException(
    val code: ErrorCode,
    val detail: String? = null,
    cause: Throwable? = null
) : IOException(detail ?: code.name, cause)

data class SpeedTestConfig(
    val provider: TestProvider = TestProvider.LIBRESPEED,
    val uploadEnabled: Boolean = true,
    /** Maximum bytes the whole test may transfer. */
    val budgetBytes: Long = 140_000_000L
)

data class ProgressiveTestProgress(
    val phase: EnginePhase,
    /** 0..1 inside the current phase. */
    val phaseFraction: Float = 0f,
    /** Instantaneous speed while a request is in flight (or the last finished one). */
    val liveMbps: Float = 0f,
    /** Set exactly once per finished request. */
    val sampleMbps: Float? = null,
    /** Set once when a transfer phase has produced its final number. */
    val phaseResultMbps: Float? = null,
    val pingMs: Float? = null,
    val jitterMs: Float? = null,
    val loadedMs: Float? = null,
    val bytesUsed: Long = 0L,
    val serverName: String? = null,
    val candidates: Int = 0,
    val expectedSamples: Int = 0,
    val probeIndex: Int = 0,
    val probeCount: Int = 0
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

/** A speed test engine. [run] suspends until the test ends; [cancel] may be called from any thread. */
interface TestRunner {
    suspend fun run(): ProgressiveTestResult
    fun cancel()
}
