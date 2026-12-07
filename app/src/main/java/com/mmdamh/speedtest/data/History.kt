package com.mmdamh.speedtest.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One finished test. Only real measurements are ever stored. */
data class HistoryEntry(
    val at: Long,
    val downMbps: Float,
    val upMbps: Float?,
    val pingMs: Float,
    val jitterMs: Float,
    val server: String,
    val bytes: Long
)

class HistoryRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("speedtest_history", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<List<HistoryEntry>> = _state.asStateFlow()

    fun add(entry: HistoryEntry) {
        val next = (listOf(entry) + _state.value).take(MAX_ENTRIES)
        _state.value = next
        save(next)
    }

    fun clear() {
        _state.value = emptyList()
        save(emptyList())
    }

    private fun load(): List<HistoryEntry> = runCatching {
        val array = JSONArray(prefs.getString(KEY, "[]"))
        List(array.length()) { i ->
            val o = array.getJSONObject(i)
            HistoryEntry(
                at = o.getLong("at"),
                downMbps = o.getDouble("down").toFloat(),
                upMbps = if (o.has("up")) o.getDouble("up").toFloat() else null,
                pingMs = o.getDouble("ping").toFloat(),
                jitterMs = o.getDouble("jitter").toFloat(),
                server = o.optString("server"),
                bytes = o.optLong("bytes")
            )
        }
    }.getOrDefault(emptyList())

    private fun save(items: List<HistoryEntry>) {
        val array = JSONArray()
        items.forEach { e ->
            array.put(
                JSONObject().apply {
                    put("at", e.at)
                    put("down", e.downMbps.toDouble())
                    e.upMbps?.let { put("up", it.toDouble()) }
                    put("ping", e.pingMs.toDouble())
                    put("jitter", e.jitterMs.toDouble())
                    put("server", e.server)
                    put("bytes", e.bytes)
                }
            )
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    private companion object {
        const val KEY = "history_v1"
        const val MAX_ENTRIES = 50
    }
}
