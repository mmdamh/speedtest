package com.mmdamh.speedtest

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mmdamh.speedtest.core.CloudflareWebEngine
import com.mmdamh.speedtest.core.EnginePhase
import com.mmdamh.speedtest.core.ErrorCode
import com.mmdamh.speedtest.core.LibreSpeedEngine
import com.mmdamh.speedtest.core.ProgressiveTestProgress
import com.mmdamh.speedtest.core.ProgressiveTestResult
import com.mmdamh.speedtest.core.SpeedTestConfig
import com.mmdamh.speedtest.core.SpeedTestException
import com.mmdamh.speedtest.core.TestProvider
import com.mmdamh.speedtest.core.TestRunner
import com.mmdamh.speedtest.data.AppSettings
import com.mmdamh.speedtest.data.HistoryEntry
import com.mmdamh.speedtest.data.HistoryRepository
import com.mmdamh.speedtest.data.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TestPhase { IDLE, SERVER, PING, DOWNLOAD, UPLOAD, DONE, ERROR }

data class TestUiState(
    val phase: TestPhase = TestPhase.IDLE,
    /** 0..1 across the whole test. */
    val overall: Float = 0f,
    /** 0..1 inside the current phase. */
    val phaseProgress: Float = 0f,
    val liveMbps: Float = 0f,
    /** Finished requests of the current transfer phase, for the live chart. */
    val samples: List<Float> = emptyList(),
    val expectedSamples: Int = 0,
    val pingMs: Float? = null,
    val jitterMs: Float? = null,
    val loadedMs: Float? = null,
    val downMbps: Float? = null,
    val upMbps: Float? = null,
    val bytesUsed: Long = 0L,
    val budgetBytes: Long = 0L,
    val server: String? = null,
    val candidates: Int = 0,
    val probes: Int = 0,
    val probeCount: Int = 0,
    val provider: TestProvider = TestProvider.LIBRESPEED,
    val uploadEnabled: Boolean = true,
    val result: ProgressiveTestResult? = null,
    val error: ErrorCode? = null,
    val errorDetail: String? = null
) {
    val running: Boolean
        get() = phase == TestPhase.SERVER || phase == TestPhase.PING ||
            phase == TestPhase.DOWNLOAD || phase == TestPhase.UPLOAD
}

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val settingsRepo = SettingsRepository(application)
    private val historyRepo = HistoryRepository(application)

    val settings: StateFlow<AppSettings> = settingsRepo.state
    val history: StateFlow<List<HistoryEntry>> = historyRepo.state

    private val _state = MutableStateFlow(TestUiState())
    val state: StateFlow<TestUiState> = _state.asStateFlow()

    private var runner: TestRunner? = null
    private var job: Job? = null

    fun updateSettings(transform: (AppSettings) -> AppSettings) = settingsRepo.update(transform)

    fun clearHistory() = historyRepo.clear()

    fun start() {
        if (_state.value.running) return
        val s = settingsRepo.state.value
        val config = SpeedTestConfig(
            provider = s.provider,
            uploadEnabled = s.uploadEnabled,
            budgetBytes = s.dataBudgetMb * 1_000_000L
        )
        val engine: TestRunner = when (s.provider) {
            TestProvider.LIBRESPEED -> LibreSpeedEngine(config, ::onProgress)
            TestProvider.CLOUDFLARE -> CloudflareWebEngine(getApplication(), config, ::onProgress)
        }
        runner = engine
        _state.value = TestUiState(
            phase = TestPhase.SERVER,
            budgetBytes = config.budgetBytes,
            provider = s.provider,
            uploadEnabled = s.uploadEnabled
        )
        job = viewModelScope.launch {
            try {
                finish(engine.run())
            } catch (e: CancellationException) {
                _state.update { it.copy(phase = TestPhase.IDLE) }
                throw e
            } catch (e: SpeedTestException) {
                fail(e.code, e.detail)
            } catch (e: Exception) {
                fail(ErrorCode.NETWORK, e.message)
            }
        }
    }

    fun stop() {
        runner?.cancel()
        job?.cancel()
        _state.update { TestUiState(budgetBytes = it.budgetBytes) }
    }

    fun dismissResult() {
        if (!_state.value.running) _state.value = TestUiState()
    }

    private fun onProgress(p: ProgressiveTestProgress) {
        _state.update { cur ->
            if (!cur.running) return@update cur
            val phase = when (p.phase) {
                EnginePhase.SERVER -> TestPhase.SERVER
                EnginePhase.PING -> TestPhase.PING
                EnginePhase.DOWNLOAD -> TestPhase.DOWNLOAD
                EnginePhase.UPLOAD -> TestPhase.UPLOAD
            }
            val changed = phase != cur.phase
            val transfer = phase == TestPhase.DOWNLOAD || phase == TestPhase.UPLOAD
            val samples = when {
                changed -> emptyList()
                p.sampleMbps != null -> cur.samples + p.sampleMbps
                else -> cur.samples
            }
            cur.copy(
                phase = phase,
                phaseProgress = p.phaseFraction,
                overall = overall(phase, p.phaseFraction, cur.uploadEnabled),
                liveMbps = if (transfer) (p.phaseResultMbps ?: p.liveMbps) else 0f,
                samples = samples,
                expectedSamples = if (changed) p.expectedSamples else maxOf(cur.expectedSamples, p.expectedSamples),
                pingMs = p.pingMs ?: cur.pingMs,
                jitterMs = p.jitterMs ?: cur.jitterMs,
                loadedMs = p.loadedMs ?: cur.loadedMs,
                downMbps = if (phase == TestPhase.DOWNLOAD && p.phaseResultMbps != null) p.phaseResultMbps else cur.downMbps,
                upMbps = if (phase == TestPhase.UPLOAD && p.phaseResultMbps != null) p.phaseResultMbps else cur.upMbps,
                bytesUsed = maxOf(cur.bytesUsed, p.bytesUsed),
                server = p.serverName ?: cur.server,
                candidates = maxOf(cur.candidates, p.candidates),
                probes = if (phase == TestPhase.PING) p.probeIndex else cur.probes,
                probeCount = if (p.probeCount > 0) p.probeCount else cur.probeCount
            )
        }
    }

    private fun finish(r: ProgressiveTestResult) {
        historyRepo.add(
            HistoryEntry(
                at = System.currentTimeMillis(),
                downMbps = r.downloadMbps,
                upMbps = r.uploadMbps,
                pingMs = r.pingMs,
                jitterMs = r.jitterMs,
                server = r.serverName,
                bytes = r.bytesUsed
            )
        )
        _state.update {
            it.copy(
                phase = TestPhase.DONE,
                overall = 1f,
                phaseProgress = 1f,
                liveMbps = 0f,
                pingMs = r.pingMs,
                jitterMs = r.jitterMs,
                loadedMs = r.loadedDownloadMs ?: it.loadedMs,
                downMbps = r.downloadMbps,
                upMbps = r.uploadMbps,
                bytesUsed = r.bytesUsed,
                server = r.serverName,
                result = r
            )
        }
    }

    private fun fail(code: ErrorCode, detail: String?) {
        _state.update { it.copy(phase = TestPhase.ERROR, error = code, errorDetail = detail, liveMbps = 0f) }
    }

    override fun onCleared() {
        runner?.cancel()
        job?.cancel()
    }

    private fun overall(phase: TestPhase, fraction: Float, upload: Boolean): Float {
        val weights = if (upload) floatArrayOf(.05f, .10f, .45f, .40f) else floatArrayOf(.05f, .15f, .80f, 0f)
        val index = when (phase) {
            TestPhase.SERVER -> 0
            TestPhase.PING -> 1
            TestPhase.DOWNLOAD -> 2
            TestPhase.UPLOAD -> 3
            else -> return if (phase == TestPhase.DONE) 1f else 0f
        }
        var done = 0f
        for (i in 0 until index) done += weights[i]
        return (done + weights[index] * fraction.coerceIn(0f, 1f)).coerceIn(0f, 1f)
    }
}
