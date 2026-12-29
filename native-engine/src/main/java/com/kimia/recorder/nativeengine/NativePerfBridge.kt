package com.kimia.recorder.nativeengine

/**
 * Kotlin facade for the C++17 performance engine (libkimia_native.so).
 *
 * The library is loaded lazily and ALL calls are guarded by [isAvailable]:
 * on architectures the .so was not built for (or if loading fails for any
 * reason) the Kotlin fallbacks in the :performance module are used instead.
 * The recorder must never depend on this library being present.
 *
 * JNI exports live in native-engine/src/main/cpp/src/jni_bridge.cpp. The
 * external function names below must match those exports exactly; this is
 * verified by tests/host/validate_static.py.
 */
object NativePerfBridge {

    private val loadOk: Boolean = try {
        System.loadLibrary("kimia_native")
        true
    } catch (t: Throwable) {
        false
    }

    /** True when libkimia_native.so loaded successfully. */
    val isAvailable: Boolean get() = loadOk

    /** Native engine version string, or "unavailable" when the library is absent. */
    fun version(): String = if (loadOk) nativeVersion() else "unavailable"

    /** [utimeTicks, stimeTicks] from /proc/self/stat, or an empty array on failure. */
    fun cpuTicks(): LongArray {
        if (!loadOk) return LongArray(0)
        return try {
            nativeGetCpuTicks()
        } catch (t: Throwable) {
            LongArray(0)
        }
    }

    /** sysconf(_SC_CLK_TCK) via native code (typically 100). Falls back to 100. */
    fun clockTicksPerSecond(): Long {
        if (!loadOk) return 100L
        return try {
            nativeClockTicksPerSecond()
        } catch (t: Throwable) {
            100L
        }
    }

    /** Process RSS in KiB from /proc/self/status, or -1 on failure. */
    fun rssKb(): Long {
        if (!loadOk) return -1L
        return try {
            nativeGetRssKb()
        } catch (t: Throwable) {
            -1L
        }
    }

    /**
     * Thermal zones as "type=tempCelsius" strings (e.g. "cpu-thermal=42.500").
     * Empty when the kernel does not expose zones to apps (common on
     * production Android 13 builds) - callers must handle that gracefully.
     */
    fun thermalZones(): List<String> {
        if (!loadOk) return emptyList()
        return try {
            nativeGetThermalZones().toList()
        } catch (t: Throwable) {
            emptyList()
        }
    }

    /**
     * Native pressure score (0..100), or NaN when the native library is
     * unavailable (callers then use the Kotlin mirror in :performance).
     */
    fun pressureScore(
        cpuPercentTotal: Double,
        rssMb: Double,
        totalMemMb: Double,
        thermalStatus: Int,
        encoderLatencyMs: Double,
        recordingFps: Double,
        targetFps: Int,
    ): Double {
        if (!loadOk) return Double.NaN
        return try {
            nativeComputePressureScore(
                cpuPercentTotal, rssMb, totalMemMb, thermalStatus,
                encoderLatencyMs, recordingFps, targetFps,
            )
        } catch (t: Throwable) {
            Double.NaN
        }
    }

    // --- JNI declarations. Names must match jni_bridge.cpp exports. ---

    private external fun nativeVersion(): String
    private external fun nativeGetCpuTicks(): LongArray
    private external fun nativeGetRssKb(): Long
    private external fun nativeGetThermalZones(): Array<String>
    private external fun nativeComputePressureScore(
        cpuPercentTotal: Double,
        rssMb: Double,
        totalMemMb: Double,
        thermalStatus: Int,
        encoderLatencyMs: Double,
        recordingFps: Double,
        targetFps: Int,
    ): Double

    private external fun nativeClockTicksPerSecond(): Long
}
