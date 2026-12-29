package com.kimia.recorder.perf

import kotlin.math.roundToInt

/** How far the controller has degraded quality to protect game performance. */
enum class DegradationLevel {
    NONE,
    BITRATE,
    FPS,
    RESOLUTION,
    MINIMAL,
}

/** Action emitted by [AdaptiveBitrateController.onSample]. */
sealed interface AdaptationAction {
    data object None : AdaptationAction
    data class SetBitrate(val bitrateBps: Int) : AdaptationAction
    data class SetFrameRate(val fps: Int) : AdaptationAction

    /** Resolution can only change by restarting the encode segment at a new size. */
    data class RestartAtScale(val scale: Double) : AdaptationAction

    /** Last resort: drop optional work (e.g. the second audio track) in this segment. */
    data object DisableOptionalFeatures : AdaptationAction
}

/**
 * Performance-First adaptation state machine.
 *
 * Degradation priority (per project brief):
 *   1. reduce bitrate  2. reduce recording FPS  3. reduce resolution (segment restart)
 *   4. disable optional features  — recording stability is preserved throughout.
 *
 * Hysteresis: quality is stepped down only after [Config.downgradeWindows]
 * consecutive high-pressure samples and stepped back up only after
 * [Config.upgradeWindows] consecutive low-pressure samples, with a cooldown
 * after every change. This prevents oscillation (quality pumping) which would
 * itself waste encoder resources.
 *
 * All decisions are based on the pressure score of a [PerfSample]; the native
 * engine score is preferred when present so production has one scoring path.
 */
class AdaptiveBitrateController(
    initialBitrateBps: Int,
    initialFps: Int,
    private val profileBitrateBps: Int,
    private val profileFps: Int,
    private val config: Config = Config(),
) {
    data class Config(
        val highThreshold: Double = 65.0,
        val lowThreshold: Double = 35.0,
        val downgradeWindows: Int = 3,
        val upgradeWindows: Int = 8,
        val cooldownWindows: Int = 2,
        val minBitrateBps: Int = 1_000_000,
        val bitrateDownFactor: Double = 0.8,
        /** Ordered largest-first; filtered to steps <= the profile FPS at init. */
        val fpsLadder: List<Int> = listOf(120, 60, 48, 30, 24, 15),
        /** Resolution scale factors in degradation order (index 0 = 1.0 = profile). */
        val scaleLadder: List<Double> = listOf(1.0, 0.75, 0.5),
    )

    var currentBitrateBps: Int = initialBitrateBps
        private set
    var currentFps: Int = initialFps
        private set
    var scaleStep: Int = 0
        private set
    var level: DegradationLevel = DegradationLevel.NONE
        private set
    var lastScore: Double = 0.0
        private set

    private val fpsSteps: List<Int> = buildFpsSteps(initialFps, config.fpsLadder)

    private var consecutiveHigh: Int = 0
    private var consecutiveLow: Int = 0
    private var cooldownLeft: Int = 0

    val currentScale: Double get() = config.scaleLadder.getOrElse(scaleStep) { config.scaleLadder.last() }

    fun onSample(sample: PerfSample): AdaptationAction {
        val score = sample.nativePressureScore ?: PressureScoreCalculator.score(sample)
        lastScore = score

        if (cooldownLeft > 0) {
            cooldownLeft--
            return AdaptationAction.None
        }

        when {
            score >= config.highThreshold -> {
                consecutiveHigh++
                consecutiveLow = 0
            }
            score <= config.lowThreshold -> {
                consecutiveLow++
                consecutiveHigh = 0
            }
            else -> {
                consecutiveHigh = 0
                consecutiveLow = 0
            }
        }

        if (consecutiveHigh >= config.downgradeWindows) {
            consecutiveHigh = 0
            return downgrade()
        }
        if (consecutiveLow >= config.upgradeWindows) {
            consecutiveLow = 0
            return upgrade()
        }
        return AdaptationAction.None
    }

    private fun downgrade(): AdaptationAction {
        cooldownLeft = config.cooldownWindows
        return when {
            currentBitrateBps > config.minBitrateBps -> {
                val next = maxOf(config.minBitrateBps, (currentBitrateBps * config.bitrateDownFactor).toInt())
                currentBitrateBps = next
                level = DegradationLevel.BITRATE
                AdaptationAction.SetBitrate(next)
            }
            currentFps > fpsSteps.last() -> {
                val next = nextFpsStepDown()
                currentFps = next
                level = DegradationLevel.FPS
                AdaptationAction.SetFrameRate(next)
            }
            scaleStep < config.scaleLadder.lastIndex -> {
                scaleStep++
                level = DegradationLevel.RESOLUTION
                AdaptationAction.RestartAtScale(currentScale)
            }
            else -> {
                level = DegradationLevel.MINIMAL
                AdaptationAction.DisableOptionalFeatures
            }
        }
    }

    private fun upgrade(): AdaptationAction {
        cooldownLeft = config.cooldownWindows
        return when {
            scaleStep > 0 -> {
                scaleStep--
                level = when {
                    scaleStep > 0 -> DegradationLevel.RESOLUTION
                    currentFps < profileFps -> DegradationLevel.FPS
                    currentBitrateBps < profileBitrateBps -> DegradationLevel.BITRATE
                    else -> DegradationLevel.NONE
                }
                AdaptationAction.RestartAtScale(currentScale)
            }
            currentFps < profileFps -> {
                val next = nextFpsStepUp()
                currentFps = next
                level = if (currentBitrateBps < profileBitrateBps) DegradationLevel.BITRATE else DegradationLevel.NONE
                AdaptationAction.SetFrameRate(next)
            }
            currentBitrateBps < profileBitrateBps -> {
                val next = minOf(
                    profileBitrateBps,
                    (currentBitrateBps / config.bitrateDownFactor).roundToInt(),
                )
                currentBitrateBps = next
                level = if (next < profileBitrateBps) DegradationLevel.BITRATE else DegradationLevel.NONE
                AdaptationAction.SetBitrate(next)
            }
            else -> {
                level = DegradationLevel.NONE
                AdaptationAction.None
            }
        }
    }

    private fun nextFpsStepDown(): Int {
        val idx = fpsSteps.indexOf(currentFps)
        return if (idx >= 0 && idx < fpsSteps.lastIndex) fpsSteps[idx + 1] else fpsSteps.last()
    }

    private fun nextFpsStepUp(): Int {
        val idx = fpsSteps.indexOf(currentFps)
        return if (idx > 0) fpsSteps[idx - 1] else fpsSteps.first()
    }

    companion object {
        /** Ladder ending at [profileFps]: e.g. 60 -> [60, 48, 30, 24, 15]; 30 -> [30, 24, 15]. */
        fun buildFpsSteps(profileFps: Int, ladder: List<Int>): List<Int> {
            val below = ladder.filter { it < profileFps }.distinct().sortedDescending()
            return listOf(profileFps) + below
        }
    }
}
