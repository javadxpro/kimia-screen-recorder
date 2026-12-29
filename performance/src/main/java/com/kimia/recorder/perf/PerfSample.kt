package com.kimia.recorder.perf

/**
 * Thermal severity, mirroring android.os.PowerManager thermal status constants
 * (API 29+): NONE=0, LIGHT=1, MODERATE=2, SEVERE=3, CRITICAL=4, EMERGENCY=5, FATAL=6.
 * Kept as plain ints so this module stays Android-free and host-testable.
 */
enum class ThermalLevel(val androidStatus: Int) {
    NONE(0),
    LIGHT(1),
    MODERATE(2),
    SEVERE(3),
    CRITICAL(4),
    EMERGENCY(5),
    FATAL(6);

    companion object {
        fun fromAndroidStatus(status: Int): ThermalLevel =
            values().firstOrNull { it.androidStatus == status } ?: NONE
    }
}

/**
 * One periodic measurement bundle produced by the recording service (Android side)
 * and consumed by the adaptive controller (this module).
 *
 * Units are explicit in the field names. Every value must come from a real
 * measurement; use -1 / unknowns where a measurement does not exist instead of
 * inventing numbers.
 */
data class PerfSample(
    /** Monotonic timestamp of this sample (microseconds, arbitrary epoch). */
    val elapsedUs: Long,
    /**
     * Process CPU usage as a percentage of TOTAL device CPU capacity
     * (0..100 across all cores). The Android sampler converts the single-core
     * percentage (from /proc/self/stat ticks) by dividing by the core count.
     */
    val cpuPercentTotal: Double,
    /** Resident set size of the recorder process, MiB. */
    val rssMb: Double,
    /** Total device RAM, MiB (0 if unknown). */
    val totalMemMb: Double,
    val thermal: ThermalLevel,
    /**
     * Encoder output latency proxy: exponential moving average of the time
     * MediaCodec.dequeueOutputBuffer spent waiting before returning a frame,
     * in milliseconds. -1 when unknown. This is NOT a per-frame capture-to-encode
     * latency (unmeasurable with Surface input); it measures encoder back-pressure.
     */
    val encoderLatencyMs: Double,
    /** Measured recording output FPS (frames presented to the muxer per second). */
    val recordingFps: Double,
    /** FPS the current segment is configured for. */
    val targetFps: Int,
    /** Bitrate currently configured on the encoder, bits/second. */
    val bitrateBps: Int,
    /** Total bytes handed to the muxer so far in this segment. */
    val bytesWritten: Long,
    /** Estimated dropped frames so far in this segment (from PTS gaps). */
    val droppedFramesEstimate: Long,
    /**
     * Pressure score computed by the native C++ engine, if available.
     * When non-null the adaptive controller uses it instead of the Kotlin
     * mirror ([PressureScoreCalculator]) so there is a single scoring path
     * in production.
     */
    val nativePressureScore: Double? = null,
)
