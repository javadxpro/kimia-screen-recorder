package com.kimia.recorder.perf

import kotlin.math.max
import kotlin.math.min

/**
 * Weighted resource-pressure score in the range 0..100. Higher means the device
 * is under more pressure and recording quality should be degraded (game
 * performance first).
 *
 * Formula (MUST stay in sync with native-engine/src/main/cpp/src/pressure_score.cpp;
 * the host tests in tests/native/host_test.cpp and PressureScoreTest pin the same
 * vectors):
 *
 *   thermal : (androidStatus / 6)              * 35
 *   cpu     : clamp(cpuPercentTotal, 0, 100)/100 * 25
 *   fpsGap  : clamp((targetFps - recordingFps) / targetFps, 0, 1) * 25   (0 if targetFps <= 0)
 *   latency : clamp(encoderLatencyMs / 100, 0, 1) * 10                  (0 if latency < 0)
 *   memory  : clamp((rssMb / totalMemMb) / 0.5, 0, 1) * 5               (0 if totalMemMb <= 0)
 *   score   = sum of components (max 100)
 *
 * Thermal status dominates by design: sustained heat is the failure mode that
 * causes *the game* to throttle minutes later, long after a single sample.
 */
object PressureScoreCalculator {

    const val WEIGHT_THERMAL = 35.0
    const val WEIGHT_CPU = 25.0
    const val WEIGHT_FPS_GAP = 25.0
    const val WEIGHT_LATENCY = 10.0
    const val WEIGHT_MEMORY = 5.0

    fun score(sample: PerfSample): Double {
        val thermal = (sample.thermal.androidStatus.coerceIn(0, 6) / 6.0) * WEIGHT_THERMAL
        val cpu = (clamp01(sample.cpuPercentTotal / 100.0)) * WEIGHT_CPU
        val fpsGapComponent = if (sample.targetFps > 0) {
            val gap = (sample.targetFps - sample.recordingFps) / sample.targetFps.toDouble()
            clamp01(gap) * WEIGHT_FPS_GAP
        } else {
            0.0
        }
        val latency = if (sample.encoderLatencyMs >= 0.0) {
            clamp01(sample.encoderLatencyMs / 100.0) * WEIGHT_LATENCY
        } else {
            0.0
        }
        val memory = if (sample.totalMemMb > 0.0) {
            clamp01((sample.rssMb / sample.totalMemMb) / 0.5) * WEIGHT_MEMORY
        } else {
            0.0
        }
        return min(100.0, max(0.0, thermal + cpu + fpsGapComponent + latency + memory))
    }

    private fun clamp01(v: Double): Double = v.coerceIn(0.0, 1.0)
}
