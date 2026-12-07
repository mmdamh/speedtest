package com.mmdamh.speedtest.ui

import com.mmdamh.speedtest.data.SpeedUnit
import java.util.Locale

/** Mbps -> value in the unit the user chose. */
fun toUnit(mbps: Float, unit: SpeedUnit): Float = if (unit == SpeedUnit.MBYTES) mbps / 8f else mbps

fun fmtNumber(value: Float, decimals: Int): String = String.format(Locale.getDefault(), "%.${decimals}f", value)

/** Fewer decimals as the number grows, so the width stays steady. */
fun fmtSpeed(mbps: Float?, unit: SpeedUnit): String {
    if (mbps == null) return "—"
    val v = toUnit(mbps, unit)
    return fmtNumber(v, if (v >= 100f) 0 else if (v >= 10f) 1 else 2)
}

fun fmtMs(ms: Float?): String = if (ms == null) "—" else fmtNumber(ms, if (ms >= 100f) 0 else 1)

/** Decimal megabytes, matching how the data limit is entered. */
fun fmtMb(bytes: Long): String {
    val mb = bytes / 1_000_000f
    return fmtNumber(mb, if (mb >= 100f) 0 else 1)
}
