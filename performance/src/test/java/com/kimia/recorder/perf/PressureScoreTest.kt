package com.kimia.recorder.perf

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Expected values are computed by hand from the documented formula in
 * [PressureScoreCalculator] and pinned identically in the C++ host test
 * (tests/native/host_test.cpp) so the Kotlin mirror and the native engine
 * cannot silently diverge.
 */
class PressureScoreTest {

    private fun sample(
        cpu: Double = 0.0,
        rssMb: Double = 0.0,
        totalMemMb: Double = 0.0,
        thermal: ThermalLevel = ThermalLevel.NONE,
        latencyMs: Double = -1.0,
        recordingFps: Double = 60.0,
        targetFps: Int = 60,
    ) = PerfSample(
        elapsedUs = 0,
        cpuPercentTotal = cpu,
        rssMb = rssMb,
        totalMemMb = totalMemMb,
        thermal = thermal,
        encoderLatencyMs = latencyMs,
        recordingFps = recordingFps,
        targetFps = targetFps,
        bitrateBps = 8_000_000,
        bytesWritten = 0,
        droppedFramesEstimate = 0,
    )

    @Test
    fun idleDeviceScoresZero() {
        // thermal 0 + cpu 0 + gap 0 + latency unknown(0) + mem 0 = 0
        assertEquals(0.0, PressureScoreCalculator.score(sample()), 1e-9)
    }

    @Test
    fun thermalOnly() {
        // SEVERE = 3/6 * 35 = 17.5
        assertEquals(17.5, PressureScoreCalculator.score(sample(thermal = ThermalLevel.SEVERE)), 1e-9)
    }

    @Test
    fun cpuOnly() {
        // 40% total CPU -> 0.40 * 25 = 10
        assertEquals(10.0, PressureScoreCalculator.score(sample(cpu = 40.0)), 1e-9)
    }

    @Test
    fun fpsGapOnly() {
        // target 60, actual 30 -> gap 0.5 * 25 = 12.5
        assertEquals(12.5, PressureScoreCalculator.score(sample(recordingFps = 30.0)), 1e-9)
    }

    @Test
    fun latencyOnly() {
        // 50ms of the 100ms scale -> 0.5 * 10 = 5
        assertEquals(5.0, PressureScoreCalculator.score(sample(latencyMs = 50.0)), 1e-9)
    }

    @Test
    fun memoryOnly() {
        // rss/total = 1024/8192 = 0.125 ; /0.5 = 0.25 ; *5 = 1.25
        assertEquals(
            1.25,
            PressureScoreCalculator.score(sample(rssMb = 1024.0, totalMemMb = 8192.0)),
            1e-9,
        )
    }

    @Test
    fun combinedVectorMatchesNativeHostTest() {
        // SHARED VECTOR with tests/native/host_test.cpp - do not edit one side only.
        // thermal MODERATE 2/6*35 = 11.666..., cpu 20% -> 5, gap (60-48)/60=0.2 -> 5,
        // latency 25ms -> 2.5, mem 512/8192=0.0625 -> /0.5=0.125 -> 0.625
        // total = 11.666... + 5 + 5 + 2.5 + 0.625 = 24.791666...
        val s = PressureScoreCalculator.score(
            sample(
                cpu = 20.0,
                rssMb = 512.0,
                totalMemMb = 8192.0,
                thermal = ThermalLevel.MODERATE,
                latencyMs = 25.0,
                recordingFps = 48.0,
            ),
        )
        assertEquals(24.7916666667, s, 1e-6)
    }

    @Test
    fun saturatedDeviceScores100() {
        val s = PressureScoreCalculator.score(
            sample(
                cpu = 100.0,
                rssMb = 4096.0,
                totalMemMb = 8192.0,
                thermal = ThermalLevel.FATAL,
                latencyMs = 500.0,
                recordingFps = 0.0,
            ),
        )
        assertEquals(100.0, s, 1e-9)
    }
}
