package com.kimia.recorder.root

import com.kimia.recorder.perf.ProcFileParsers

/**
 * Read-only device diagnostics used by the optional root-extension screen.
 *
 * Every function only *reads*: /proc/cpuinfo, /proc/meminfo, thermal zone
 * files forwarded from the native sampler, and Android Build fields supplied
 * by the caller. Parsers are pure and pinned by host tests.
 *
 * The app is fully functional without root; on a stock device some values
 * (notably thermal zones) may simply be unavailable, which is reported as
 * "unavailable" rather than estimated.
 */
object RootDiagnostics {

    data class CpuInfoSummary(
        val model: String?,
        val hardware: String?,
        val processorCount: Int?,
    )

    /** Parse the human-readable fields of /proc/cpuinfo. */
    fun parseCpuInfo(content: String): CpuInfoSummary {
        var model: String? = null
        var hardware: String? = null
        var processors = 0
        for (line in content.lineSequence()) {
            val key = line.substringBefore(':').trim().lowercase()
            val value = line.substringAfter(':', "").trim()
            when (key) {
                "model name", "cpu model", "hardware" -> {
                    if (key == "hardware") {
                        if (hardware == null && value.isNotEmpty()) hardware = value
                    } else if (model == null && value.isNotEmpty()) {
                        model = value
                    }
                }
                "processor" -> processors++
            }
        }
        return CpuInfoSummary(
            model = model,
            hardware = hardware,
            processorCount = if (processors > 0) processors else null,
        )
    }

    data class MemInfoSummary(
        val totalKb: Long?,
        val availableKb: Long?,
    )

    fun parseMemInfo(content: String): MemInfoSummary {
        var total: Long? = null
        var available: Long? = null
        for (line in content.lineSequence()) {
            val parts = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (parts.size < 2) continue
            val value = parts[1].toLongOrNull() ?: continue
            when (parts[0]) {
                "MemTotal:" -> total = value
                "MemAvailable:" -> available = value
            }
        }
        return MemInfoSummary(totalKb = total, availableKb = available)
    }

    /**
     * Hottest thermal zone ("type=tempC") from native sampler lines, used only
     * for display. Returns null when no zone data exists (typical on stock
     * Android 13 builds for unprivileged apps) - "unavailable", not a guess.
     */
    fun hottestZone(lines: List<String>): ProcFileParsers.ThermalZone? =
        ProcFileParsers.parseThermalZoneLines(lines).maxByOrNull { it.tempCelsius }

    /** Format a millidegree thermal-zone reading for display, or "unavailable". */
    fun formatCelsius(millidegreesRaw: String?): String {
        val celsius = millidegreesRaw?.let { ProcFileParsers.parseThermalMillidegrees(it) }
            ?: return "unavailable"
        return "%.1f °C".format(celsius)
    }
}
