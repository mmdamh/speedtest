package com.mmdamh.speedtest.data

import android.content.Context
import com.mmdamh.speedtest.core.TestProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SpeedUnit(val prefName: String) { MBPS("Mbps"), MBYTES("MB/s") }

enum class AccentColor(val prefName: String) {
    BLUE("Blue"), PURPLE("Purple"), GREEN("Green"), CYAN("Cyan"), AMBER("Amber")
}

enum class BackgroundTheme(val prefName: String) {
    MIDNIGHT("Midnight"), AMOLED("AMOLED"), GRAPHITE("Graphite")
}

data class AppSettings(
    val provider: TestProvider = TestProvider.LIBRESPEED,
    val uploadEnabled: Boolean = true,
    /** Maximum data the whole test may use, in MB (1 MB = 1,000,000 bytes). */
    val dataBudgetMb: Int = DEFAULT_BUDGET_MB,
    val unit: SpeedUnit = SpeedUnit.MBPS,
    val accent: AccentColor = AccentColor.BLUE,
    val background: BackgroundTheme = BackgroundTheme.MIDNIGHT,
    val haptics: Boolean = true
) {
    companion object {
        const val DEFAULT_BUDGET_MB = 140
        const val MIN_BUDGET_MB = 10
        const val MAX_BUDGET_MB = 500
    }
}

class SettingsRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    init {
        removeLegacyCloudflareSettings()
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_state.value)
        _state.value = next
        save(next)
    }

    private fun load(): AppSettings = AppSettings(
        provider = prefs.getString(K_PROVIDER, null).toEnum(TestProvider.LIBRESPEED),
        uploadEnabled = prefs.getBoolean(K_UPLOAD, true),
        dataBudgetMb = (if (prefs.contains(K_BUDGET)) prefs.getInt(K_BUDGET, AppSettings.DEFAULT_BUDGET_MB) else legacyBudgetMb())
            .coerceIn(AppSettings.MIN_BUDGET_MB, AppSettings.MAX_BUDGET_MB),
        unit = SpeedUnit.entries.firstOrNull { it.prefName == prefs.getString(K_UNIT, null) } ?: SpeedUnit.MBPS,
        accent = AccentColor.entries.firstOrNull { it.prefName == prefs.getString(K_ACCENT, null) } ?: AccentColor.BLUE,
        background = BackgroundTheme.entries.firstOrNull { it.prefName == prefs.getString(K_THEME, null) } ?: BackgroundTheme.MIDNIGHT,
        haptics = prefs.getBoolean(K_HAPTICS, true)
    )

    private fun save(s: AppSettings) {
        prefs.edit()
            .putString(K_PROVIDER, s.provider.name)
            .putBoolean(K_UPLOAD, s.uploadEnabled)
            .putInt(K_BUDGET, s.dataBudgetMb)
            .putString(K_UNIT, s.unit.prefName)
            .putString(K_ACCENT, s.accent.prefName)
            .putString(K_THEME, s.background.prefName)
            .putBoolean(K_HAPTICS, s.haptics)
            .apply()
    }

    /** Older versions stored a profile and a data-saver switch instead of a number. */
    private fun legacyBudgetMb(): Int = when {
        prefs.getBoolean("data_saver", false) -> 20
        prefs.getString("profile", null) == "LITE" -> 35
        prefs.getString("profile", null) == "MAXIMUM" -> 300
        else -> AppSettings.DEFAULT_BUDGET_MB
    }

    /**
     * Versions before 2.0 could store a token-broker address and access key. Both are gone:
     * the app no longer asks for tokens, so any leftover value is wiped.
     */
    private fun removeLegacyCloudflareSettings() {
        if (LEGACY_KEYS.any(prefs::contains)) {
            prefs.edit().apply { LEGACY_KEYS.forEach(::remove) }.apply()
        }
    }

    private companion object {
        const val PREFS = "speedtest_preferences"
        const val K_PROVIDER = "provider"
        const val K_UPLOAD = "upload_enabled"
        const val K_BUDGET = "data_budget_mb"
        const val K_UNIT = "unit"
        const val K_ACCENT = "accent"
        const val K_THEME = "theme"
        const val K_HAPTICS = "haptics"
        val LEGACY_KEYS = listOf("cloudflare_broker", "cloudflare_broker_key", "cloudflare_broker_key_enc")
    }
}

private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T =
    enumValues<T>().firstOrNull { it.name == this } ?: default
