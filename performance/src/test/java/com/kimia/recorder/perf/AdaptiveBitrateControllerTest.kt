package com.kimia.recorder.perf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveBitrateControllerTest {

    private fun hotSample() = PerfSample(
        elapsedUs = 0,
        cpuPercentTotal = 95.0,
        rssMb = 2000.0,
        totalMemMb = 8192.0,
        thermal = ThermalLevel.CRITICAL,
        encoderLatencyMs = 90.0,
        recordingFps = 12.0,
        targetFps = 60,
        bitrateBps = 8_000_000,
        bytesWritten = 0,
        droppedFramesEstimate = 0,
    )

    private fun coolSample() = PerfSample(
        elapsedUs = 0,
        cpuPercentTotal = 2.0,
        rssMb = 200.0,
        totalMemMb = 8192.0,
        thermal = ThermalLevel.NONE,
        encoderLatencyMs = 1.0,
        recordingFps = 60.0,
        targetFps = 60,
        bitrateBps = 8_000_000,
        bytesWritten = 0,
        droppedFramesEstimate = 0,
    )

    private fun controller() = AdaptiveBitrateController(
        initialBitrateBps = 8_000_000,
        initialFps = 60,
        profileBitrateBps = 8_000_000,
        profileFps = 60,
    )

    /** Feed [n] identical samples; return the last action. */
    private fun feed(c: AdaptiveBitrateController, sample: PerfSample, n: Int): AdaptationAction {
        var last: AdaptationAction = AdaptationAction.None
        repeat(n) { last = c.onSample(sample) }
        return last
    }

    @Test
    fun highPressureStepsBitrateDownFirst() {
        val c = controller()
        val action = feed(c, hotSample(), 3) // downgradeWindows = 3
        assertTrue(action is AdaptationAction.SetBitrate)
        assertEquals(6_400_000, (action as AdaptationAction.SetBitrate).bitrateBps) // 8M * 0.8
        assertEquals(DegradationLevel.BITRATE, c.level)
    }

    @Test
    fun cooldownDelaysSecondStepByTwoWindows() {
        val c = controller()
        feed(c, hotSample(), 3) // first downgrade here; cooldown = 2 windows
        // 2 cooldown samples + 2 rebuilt streak samples: still no step.
        val action = feed(c, hotSample(), 4)
        assertEquals(AdaptationAction.None, action)
        assertEquals(6_400_000, c.currentBitrateBps)
        // The 5th hot sample after the step completes the streak: step two.
        val second = c.onSample(hotSample())
        assertTrue(second is AdaptationAction.SetBitrate)
        assertEquals(5_120_000, (second as AdaptationAction.SetBitrate).bitrateBps)
    }

    /** Feed hot samples until [wanted] non-None actions have been emitted. */
    private fun collectActions(
        c: AdaptiveBitrateController,
        wanted: Int,
    ): List<AdaptationAction> {
        val out = mutableListOf<AdaptationAction>()
        var guard = 0
        while (out.size < wanted && guard++ < 1_000) {
            val action = c.onSample(hotSample())
            if (action != AdaptationAction.None) out += action
        }
        return out
    }

    @Test
    fun degradationOrderBitrateThenFpsThenResolutionThenMinimal() {
        val c = controller()
        // 8M * 0.8 steps down to the 1 Mbps floor (10 steps), then the FPS
        // ladder 60 -> 48 -> 30 -> 24 -> 15, then resolution scales
        // 0.75 -> 0.5, then optional-features-off. Recording itself is
        // never stopped by the controller.
        val actions = collectActions(c, wanted = 17)
        assertEquals(17, actions.size)

        val bitrates = actions.take(10).map { (it as AdaptationAction.SetBitrate).bitrateBps }
        assertEquals(
            listOf(
                6_400_000, 5_120_000, 4_096_000, 3_276_800, 2_621_440,
                2_097_152, 1_677_721, 1_342_176, 1_073_740, 1_000_000,
            ),
            bitrates,
        )

        val fpsValues = actions.drop(10).take(4).map { (it as AdaptationAction.SetFrameRate).fps }
        assertEquals(listOf(48, 30, 24, 15), fpsValues)

        val scales = actions.drop(14).take(2).map { (it as AdaptationAction.RestartAtScale).scale }
        assertEquals(listOf(0.75, 0.5), scales)

        assertTrue(actions.last() is AdaptationAction.DisableOptionalFeatures)
        assertEquals(DegradationLevel.MINIMAL, c.level)
        assertEquals(1_000_000, c.currentBitrateBps)
        assertEquals(15, c.currentFps)
    }

    @Test
    fun coolDeviceUpgradesSlowly() {
        val c = controller()
        feed(c, hotSample(), 3) // -> 6.4 Mbps
        assertEquals(6_400_000, c.currentBitrateBps)

        // upgradeWindows = 8 consecutive cool samples (after 2 cooldown samples).
        val action = feed(c, coolSample(), 10)
        assertTrue(action is AdaptationAction.SetBitrate)
        assertEquals(8_000_000, (action as AdaptationAction.SetBitrate).bitrateBps) // capped at profile
        assertEquals(DegradationLevel.NONE, c.level)
    }

    @Test
    fun midPressureDoesNothing() {
        val c = controller()
        // Score ~50: between thresholds (35..65). thermal LIGHT=5.83, cpu 60%->15,
        // gap 30/60 -> 12.5, latency 100ms -> 10 ... use native score directly for determinism.
        val mid = coolSample().copy(nativePressureScore = 50.0)
        repeat(20) { assertEquals(AdaptationAction.None, c.onSample(mid)) }
        assertEquals(DegradationLevel.NONE, c.level)
        assertEquals(8_000_000, c.currentBitrateBps)
    }

    @Test
    fun fpsLadderConstruction() {
        assertEquals(listOf(60, 48, 30, 24, 15), AdaptiveBitrateController.buildFpsSteps(60, listOf(120, 60, 48, 30, 24, 15)))
        assertEquals(listOf(30, 24, 15), AdaptiveBitrateController.buildFpsSteps(30, listOf(120, 60, 48, 30, 24, 15)))
        assertEquals(listOf(25, 24, 15), AdaptiveBitrateController.buildFpsSteps(25, listOf(120, 60, 48, 30, 24, 15)))
    }
}
