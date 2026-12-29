package com.kimia.recorder.perf

/**
 * Pure parsers for Linux /proc files. The production sampler normally takes
 * these numbers from the native engine (which reads the same files), but the
 * Kotlin implementations serve as (a) fallback when the native library cannot
 * be loaded and (b) host-testable reference implementations pinned by tests
 * that share fixtures with the C++ host test (tests/native/host_test.cpp).
 */
object ProcFileParsers {

    data class CpuTicks(val utime: Long, val stime: Long)

    /**
     * Parse /proc/self/stat. The comm field (field 2) is wrapped in parentheses
     * and may itself contain spaces or parentheses, so fields are located from
     * the LAST ')' in the line: the following token is field 3 (state), which
     * makes utime (field 14) token index 11 and stime (field 15) index 12 of
     * the remainder.
     */
    fun parseSelfStat(content: String): CpuTicks? {
        val close = content.lastIndexOf(')')
        if (close < 0 || close + 1 >= content.length) return null
        val tokens = content.substring(close + 1).trim().split(Regex("\\s+"))
        if (tokens.size < 13) return null
        val utime = tokens[11].toLongOrNull() ?: return null
        val stime = tokens[12].toLongOrNull() ?: return null
        return CpuTicks(utime, stime)
    }

    /** Parse VmRSS (KiB) from /proc/self/status content. Null if absent. */
    fun parseVmRssKb(statusContent: String): Long? {
        for (line in statusContent.lineSequence()) {
            if (line.startsWith("VmRSS:")) {
                val parts = line.substringAfter(':').trim().split(Regex("\\s+"))
                return parts.firstOrNull()?.toLongOrNull()
            }
        }
        return null
    }

    /**
     * CPU percent of ONE core between two tick readings:
     *   100 * (deltaTicks / ticksPerSec) / elapsedSeconds
     * Divide by the core count to get percent of total capacity, which is what
     * [PerfSample.cpuPercentTotal] expects.
     */
    fun cpuPercentOfOneCore(
        prev: CpuTicks,
        curr: CpuTicks,
        elapsedSeconds: Double,
        ticksPerSecond: Double,
    ): Double {
        if (elapsedSeconds <= 0.0 || ticksPerSecond <= 0.0) return 0.0
        val deltaTicks = (curr.utime + curr.stime) - (prev.utime + prev.stime)
        if (deltaTicks < 0) return 0.0
        return 100.0 * (deltaTicks.toDouble() / ticksPerSecond) / elapsedSeconds
    }

    /** Thermal zone temp files expose millidegrees Celsius. */
    fun parseThermalMillidegrees(raw: String): Double? =
        raw.trim().toDoubleOrNull()?.div(1000.0)

    data class ThermalZone(val type: String, val tempCelsius: Double)

    /**
     * Parse "type=tempCelsius" lines, the format the native bridge returns
     * (and a convenient format for host fixtures). Malformed lines are skipped.
     */
    fun parseThermalZoneLines(lines: Iterable<String>): List<ThermalZone> =
        lines.mapNotNull { line ->
            val eq = line.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val type = line.substring(0, eq).trim()
            val temp = line.substring(eq + 1).trim().toDoubleOrNull() ?: return@mapNotNull null
            if (type.isEmpty()) null else ThermalZone(type, temp)
        }
}
