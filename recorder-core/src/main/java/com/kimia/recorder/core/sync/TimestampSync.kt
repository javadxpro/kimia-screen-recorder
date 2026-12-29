package com.kimia.recorder.core.sync

/**
 * Single timeline for one recording segment.
 *
 * Audio PTS comes from AudioRecord.getTimestamp (hardware capture instant on
 * the elapsed-realtime (CLOCK_MONOTONIC) clock), so audio maps onto the
 * segment timeline directly: `pts = captureTime - segmentStart - pausedTime`.
 *
 * Video PTS comes from MediaCodec with Surface input. The encoder stamps
 * frames from the BufferQueue timestamp (capture time) but delivers them
 * after encoding latency, and its clock origin differs from ours. So video
 * is anchored at the first delivered frame: that frame's timeline position
 * is estimated as `arrivalTime - segmentStart - encoderLatencyAtFirstFrame`,
 * and later frames keep their relative spacing from the encoder timestamps.
 *
 * Residual A/V offset is therefore bounded by how much the first-frame
 * latency estimate differs from the true first-frame latency (typically a
 * few tens of milliseconds) plus audio buffer delay on devices whose
 * AudioRecord timestamps lag. This class does not hide that: see
 * docs/PERFORMANCE.md ("Audio/video synchronization").
 *
 * Guarantees given to MediaMuxer: per-track PTS are strictly increasing and
 * never negative, including across pause/resume.
 */
class TimestampSync(private val baseUptimeNs: Long) {

    private val lock = Any()

    // Pause accounting (in the elapsed-realtime timeline).
    private var pausedOffsetUs: Long = 0
    private var pauseStartedNs: Long = -1L

    // Video anchoring state.
    private var videoOriginCodecPtsUs: Long = Long.MIN_VALUE
    private var videoOriginTimelineUs: Long = 0
    private var lastVideoPtsUs: Long = -1L

    // Per-audio-track monotonic enforcement (slot -> last emitted PTS).
    private val lastAudioPtsUs = HashMap<Int, Long>()

    fun beginPause(nowUptimeNs: Long) {
        synchronized(lock) {
            if (pauseStartedNs < 0L) pauseStartedNs = nowUptimeNs
        }
    }

    fun endPause(nowUptimeNs: Long) {
        synchronized(lock) {
            if (pauseStartedNs >= 0L) {
                pausedOffsetUs += (nowUptimeNs - pauseStartedNs) / 1_000L
                pauseStartedNs = -1L
            }
        }
    }

    fun isPaused(): Boolean = synchronized(lock) { pauseStartedNs >= 0L }

    fun pausedOffsetUs(): Long = synchronized(lock) { pausedOffsetUs }

    /** Elapsed recording time (excluding pauses) at [nowUptimeNs], microseconds. */
    fun recordingElapsedUs(nowUptimeNs: Long): Long = synchronized(lock) {
        var offset = pausedOffsetUs
        if (pauseStartedNs >= 0L) offset += (nowUptimeNs - pauseStartedNs) / 1_000L
        maxOf(0L, (nowUptimeNs - baseUptimeNs) / 1_000L - offset)
    }

    /**
     * Audio PTS for a capture instant [timestampNs] (elapsed-realtime ns)
     * on track [slot]. Strictly increasing per slot.
     */
    fun audioPtsUs(timestampNs: Long, slot: Int): Long = synchronized(lock) {
        var pts = (timestampNs - baseUptimeNs) / 1_000L - pausedOffsetUs
        if (pts < 0L) pts = 0L
        val last = lastAudioPtsUs[slot] ?: Long.MIN_VALUE
        if (pts <= last) pts = last + 1L
        lastAudioPtsUs[slot] = pts
        pts
    }

    /**
     * Video PTS for an encoder output buffer.
     *
     * [codecPtsUs] is MediaCodec's presentationTimeUs. [outputUptimeNs] is
     * when the buffer was delivered to us. [encoderLatencyUs] is the current
     * dequeue-latency estimate; only the value observed at the first frame
     * is used (changing it mid-stream would warp relative spacing).
     *
     * If an encoder resets its PTS clock (observed on some devices after
     * pause/resume), the origin is rebased so output stays continuous and
     * monotonic instead of emitting garbage timestamps.
     */
    fun videoPtsUs(codecPtsUs: Long, outputUptimeNs: Long, encoderLatencyUs: Long): Long {
        synchronized(lock) {
            if (videoOriginCodecPtsUs == Long.MIN_VALUE) {
                val delayUs = ((outputUptimeNs - baseUptimeNs) / 1_000L)
                    .coerceIn(0L, 500_000L)
                val latencyUs = encoderLatencyUs.coerceIn(0L, 250_000L)
                videoOriginTimelineUs = maxOf(0L, delayUs - latencyUs)
                videoOriginCodecPtsUs = codecPtsUs
            } else if (codecPtsUs < videoOriginCodecPtsUs) {
                // PTS clock reset detected: re-anchor here.
                videoOriginCodecPtsUs = codecPtsUs
                videoOriginTimelineUs = maxOf(lastVideoPtsUs + 1L, 0L)
            }
            var pts = videoOriginTimelineUs + (codecPtsUs - videoOriginCodecPtsUs) - pausedOffsetUs
            if (pts < 0L) pts = 0L
            if (pts <= lastVideoPtsUs) pts = lastVideoPtsUs + 1L
            lastVideoPtsUs = pts
            return pts
        }
    }
}
