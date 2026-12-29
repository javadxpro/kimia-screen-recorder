package com.kimia.recorder.perf

import kotlin.math.roundToLong

/**
 * Measurement of the recording pipeline itself. Everything here is derived from
 * actual encoder output timestamps delivered to the muxer — never invented.
 *
 * Distinction enforced by naming: [recordingFps] is how many frames per second
 * the RECORDER produced. It is not the game's FPS. Game FPS is not measured by
 * this app (see docs/PERFORMANCE.md) and the UI labels it "unavailable".
 */
class RecordingStatsCollector(private val targetFps: Int) {

    data class Snapshot(
        /** Measured recording output FPS over the last completed window. */
        val recordingFps: Double,
        val totalFrames: Long,
        /** Frames estimated missing from PTS gaps (delta > 2.5x the expected interval). */
        val droppedFramesEstimate: Long,
        val nonMonotonicFrames: Long,
        /** Largest PTS gap seen, microseconds (diagnostic for hitches). */
        val maxGapUs: Long,
        /** EMA of encoder dequeue latency samples, ms (-1 if no sample yet). */
        val encoderLatencyEmaMs: Double,
    )

    private var windowStartUs: Long = -1L
    private var framesInWindow: Long = 0
    private var lastWindowFps: Double = 0.0

    private var lastPtsUs: Long = -1L
    private var totalFrames: Long = 0
    private var droppedEstimate: Long = 0
    private var nonMonotonic: Long = 0
    private var maxGapUs: Long = 0

    private var latencyEmaMs: Double = -1.0

    /**
     * Record one encoded video frame by its muxer presentation timestamp.
     * Thread-safe: called from the encoder drain thread, read from the stats thread.
     */
    @Synchronized
    fun onVideoFrame(ptsUs: Long) {
        totalFrames++

        if (lastPtsUs >= 0) {
            val delta = ptsUs - lastPtsUs
            when {
                delta <= 0 -> nonMonotonic++
                targetFps > 0 -> {
                    if (delta > maxGapUs) maxGapUs = delta
                    val expectedUs = 1_000_000.0 / targetFps
                    if (delta > expectedUs * 2.5) {
                        val missing = (delta / expectedUs).roundToLong() - 1
                        // One pathological gap must not produce an absurd count.
                        droppedEstimate += missing.coerceIn(1, 1_000)
                    }
                }
            }
        }
        lastPtsUs = ptsUs

        if (windowStartUs < 0) {
            windowStartUs = ptsUs
            framesInWindow = 1
        } else {
            framesInWindow++
            val elapsed = ptsUs - windowStartUs
            if (elapsed >= WINDOW_US) {
                lastWindowFps = framesInWindow * 1_000_000.0 / elapsed.toDouble()
                windowStartUs = ptsUs
                framesInWindow = 0
            }
        }
    }

    /** Feed one encoder dequeue-latency measurement (milliseconds). EMA, alpha = 0.2. */
    @Synchronized
    fun onEncoderLatencySample(latencyMs: Double) {
        if (latencyMs < 0.0) return
        latencyEmaMs = if (latencyEmaMs < 0.0) {
            latencyMs
        } else {
            latencyEmaMs + LATENCY_ALPHA * (latencyMs - latencyEmaMs)
        }
    }

    @Synchronized
    fun snapshot(): Snapshot = Snapshot(
        recordingFps = lastWindowFps,
        totalFrames = totalFrames,
        droppedFramesEstimate = droppedEstimate,
        nonMonotonicFrames = nonMonotonic,
        maxGapUs = maxGapUs,
        encoderLatencyEmaMs = latencyEmaMs,
    )

    companion object {
        const val WINDOW_US = 2_000_000L
        const val LATENCY_ALPHA = 0.2
    }
}
