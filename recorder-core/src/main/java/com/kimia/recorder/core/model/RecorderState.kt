package com.kimia.recorder.core.model

import com.kimia.recorder.perf.DegradationLevel

enum class RecorderPhase {
    IDLE,
    STARTING,
    COUNTDOWN,
    RECORDING,
    PAUSED,
    STOPPING,
    ERROR,
}

/**
 * Live, measured statistics for display. Every field is a real measurement
 * from the running pipeline (see docs/PERFORMANCE.md for definitions).
 * Game FPS is deliberately absent: the app does not measure it and will not
 * pretend recording FPS is game FPS.
 */
data class LiveStats(
    val elapsedUs: Long = 0,
    /** Encode width of the current segment (0 before the first segment). */
    val width: Int = 0,
    val height: Int = 0,
    /** "H.264" / "H.265" of the current segment ("" before the first segment). */
    val codecLabel: String = "",
    /** Measured recording output FPS. */
    val recordingFps: Double = 0.0,
    val targetFps: Int = 0,
    /** Bitrate currently configured on the encoder. */
    val currentBitrateBps: Int = 0,
    /** Bitrate the user asked for (before adaptive reduction). */
    val targetBitrateBps: Int = 0,
    /** Encoder dequeue-latency EMA in ms; -1 when unknown. */
    val encoderLatencyMs: Double = -1.0,
    /** Recorder process CPU, % of total device capacity. */
    val cpuPercentTotal: Double = 0.0,
    val rssMb: Double = 0.0,
    /** Android PowerManager thermal status 0..6. */
    val thermalStatus: Int = 0,
    val droppedFramesEstimate: Long = 0,
    val bytesWritten: Long = 0,
    val freeStorageMb: Long = 0,
    val pressureScore: Double = 0.0,
    val degradationLevel: DegradationLevel = DegradationLevel.NONE,
    /** e.g. "Microphone", "Internal", "Mic + Internal", "Off". */
    val audioStatus: String = "Off",
) {
    val elapsedSeconds: Double get() = elapsedUs / 1_000_000.0
    val currentBitrateMbps: Double get() = currentBitrateBps / 1_000_000.0
    val targetBitrateMbps: Double get() = targetBitrateBps / 1_000_000.0
    val bytesWrittenMb: Double get() = bytesWritten / 1_048_576.0
}

data class RecorderUiState(
    val phase: RecorderPhase = RecorderPhase.IDLE,
    /** e.g. "1280×720 @ 60fps • 8 Mbps • H.264" while a segment is configured. */
    val configSummary: String? = null,
    val encoderName: String? = null,
    /** 1-based index of the current file segment (increments on rotation/ladder restarts). */
    val segmentIndex: Int = 0,
    val stats: LiveStats = LiveStats(),
    val lastOutputUri: String? = null,
    val lastOutputName: String? = null,
    val errorMessage: String? = null,
    /** Seconds left when [RecorderPhase.COUNTDOWN] is active, else 0. */
    val countdownRemaining: Int = 0,
    /** Total countdown length (progress-ring denominator), else 0. */
    val countdownTotal: Int = 0,
    /** Bounded diagnostic log (most recent last). */
    val logs: List<String> = emptyList(),
) {
    val isRecording: Boolean get() = phase == RecorderPhase.RECORDING || phase == RecorderPhase.PAUSED
}
