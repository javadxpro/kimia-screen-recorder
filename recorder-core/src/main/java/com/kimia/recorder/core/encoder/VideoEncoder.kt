package com.kimia.recorder.core.encoder

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.view.Surface
import com.kimia.recorder.core.model.VideoCodec
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Hardware video encoder fed by a [Surface] directly from VirtualDisplay.
 *
 * The Surface path is the whole performance story: frames travel
 * SurfaceFlinger -> BufferQueue -> encoder hardware block with no CPU-side
 * copies and no image processing. This class adds exactly one thread that
 * drains encoded output buffers to the muxer.
 *
 * Bitrate and frame-rate changes are applied live via MediaCodec.setParameters
 * (supported by Codec2 vendor encoders, including Qualcomm's). Resolution
 * cannot change on a live Surface encoder; the caller restarts the segment
 * for that (see SegmentRecorder).
 */
class VideoEncoder(
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    private val bitrateBps: Int,
    private val codecType: VideoCodec,
    private val encoderName: String?,
    private val listener: Listener,
) {
    interface Listener {
        /** Output format known; the muxer must add the video track now. */
        fun onFormatChanged(format: MediaFormat)

        /** One encoded sample. [flags] are MediaCodec BUFFER_FLAG_* values. */
        fun onOutput(data: ByteArray, presentationTimeUs: Long, flags: Int)
        fun onError(error: Throwable)
    }

    private val running = AtomicBoolean(false)
    private val eosRequested = AtomicBoolean(false)

    /** True between [pause] and [resume]; media samples are dropped meanwhile. */
    private val paused = AtomicBoolean(false)
    private var codec: MediaCodec? = null
    private var drainThread: Thread? = null

    /** Input surface handed to VirtualDisplay. Valid after [start]. */
    var surface: Surface? = null
        private set

    /**
     * EMA of dequeueOutputBuffer wait time (ms). This measures encoder
     * back-pressure, NOT capture-to-encode latency (unmeasurable with
     * Surface input). Exposed under that honest name everywhere.
     */
    @Volatile
    var dequeueLatencyEmaMs: Double = -1.0
        private set

    fun start() {
        val mime = codecType.mimeType
        val created: MediaCodec = if (encoderName != null) {
            try {
                MediaCodec.createByCodecName(encoderName)
            } catch (e: Exception) {
                MediaCodec.createEncoderByType(mime)
            }
        } else {
            MediaCodec.createEncoderByType(mime)
        }
        codec = created

        val format = MediaFormat.createVideoFormat(mime, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
            )
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(
                MediaFormat.KEY_BITRATE_MODE,
                MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR,
            )
            // Prefer low-latency operation where the platform supports the key.
            // KEY_LATENCY exists since API 30; values are encoder-dependent and
            // some encoders ignore it - harmless.
            if (Build.VERSION.SDK_INT >= 30) {
                setInteger(MediaFormat.KEY_LATENCY, 0)
            }
            // NOTE: profile/level are intentionally not forced. Forcing a
            // profile the specific OEM encoder build rejects makes configure()
            // fail; encoders pick a sane default for the requested size/fps.
            // Capabilities (incl. available profiles) are shown in Diagnostics.
        }
        created.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        surface = created.createInputSurface()
        created.start()

        running.set(true)
        eosRequested.set(false)
        drainThread = thread(start = true, isDaemon = true, name = "kimia-video-drain") {
            drainLoop(created)
        }
    }

    private fun drainLoop(codec: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        var eosDeadlineNs = -1L
        while (running.get()) {
            val dequeueStartNs = System.nanoTime()
            val index = try {
                codec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
            } catch (e: IllegalStateException) {
                if (running.get()) listener.onError(e)
                return
            }
            val waitMs = (System.nanoTime() - dequeueStartNs) / 1_000_000.0

            when (index) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (eosRequested.get()) {
                        if (eosDeadlineNs < 0L) {
                            eosDeadlineNs = System.nanoTime() + EOS_GRACE_NS
                        } else if (System.nanoTime() > eosDeadlineNs) {
                            return // Encoder never flushed EOS; stop() proceeds.
                        }
                    }
                }
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    try {
                        listener.onFormatChanged(codec.outputFormat)
                    } catch (e: Exception) {
                        listener.onError(e)
                        return
                    }
                }
                else -> {
                    if (index >= 0) {
                        updateLatencyEma(waitMs)
                        val outBuffer = codec.getOutputBuffer(index)
                        // While paused, media samples are dropped (pause()
                        // flush()es the codec, so the first sample after
                        // resume is a fresh keyframe and the file's reference
                        // chain stays valid). Codec-config samples are always
                        // forwarded: they carry no timeline position.
                        val dropForPause = paused.get() &&
                            (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        if (outBuffer != null && info.size > 0 && !dropForPause) {
                            val data = ByteArray(info.size)
                            outBuffer.position(info.offset)
                            outBuffer.limit(info.offset + info.size)
                            outBuffer.get(data)
                            try {
                                listener.onOutput(data, info.presentationTimeUs, info.flags)
                            } catch (e: Exception) {
                                listener.onError(e)
                            }
                        }
                        try {
                            codec.releaseOutputBuffer(index, false)
                        } catch (e: Exception) {
                            // Codec is going away; nothing useful to do.
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            return
                        }
                    }
                }
            }
        }
    }

    private fun updateLatencyEma(waitMs: Double) {
        val prev = dequeueLatencyEmaMs
        dequeueLatencyEmaMs = if (prev < 0.0) waitMs else prev + 0.2 * (waitMs - prev)
    }

    /** Live bitrate change (no segment restart). No-op if the codec rejects it. */
    fun setBitRate(bitrateBps: Int) {
        try {
            // The format key is KEY_BIT_RATE (there is no KEY_VIDEO_BIT_RATE
            // in the platform); setParameters with that key is the documented
            // way to retarget encoder bitrate live.
            val params = Bundle().apply { putInt(MediaFormat.KEY_BIT_RATE, bitrateBps) }
            codec?.setParameters(params)
        } catch (e: Exception) {
            // Some encoders accept only a subset of dynamic parameters.
            // The adaptive controller does not depend on this succeeding.
        }
    }

    /** Live frame-rate change attempt; harmlessly ignored by encoders that refuse. */
    fun setFrameRate(fps: Int) {
        try {
            val params = Bundle().apply { putInt(MediaFormat.KEY_FRAME_RATE, fps) }
            codec?.setParameters(params)
        } catch (e: Exception) {
            // See setBitRate.
        }
    }

    /**
     * Pauses output. MediaCodec has no pause()/resume(): [pause] flush()es
     * the codec (documented reset to initial state - pending input/output
     * discarded, next output is a fresh config + keyframe) and samples
     * emitted while paused are dropped by the drain loop. The caller also
     * detaches the VirtualDisplay surface while paused so no new frames
     * are encoded at all. Timestamps after resume are reconciled by
     * TimestampSync's pause offset.
     */
    fun pause() {
        paused.set(true)
        try {
            codec?.flush()
        } catch (e: Exception) {
            // Some OEM encoders reject flush() with Surface input. The drop
            // gate in the drain loop still keeps paused samples out of the
            // file; worst case is a glitch until the next IDR (the format
            // uses a 1s I-frame interval).
        }
    }

    /** Resumes output; the encoder produces a fresh keyframe first. */
    fun resume() {
        paused.set(false)
    }

    /**
     * Flushes remaining frames (bounded), then releases everything.
     * Safe to call exactly once; subsequent calls are no-ops.
     */
    fun stopAndRelease() {
        if (!running.getAndSet(false)) {
            releaseCodecOnly()
            return
        }
        eosRequested.set(true)
        try {
            codec?.signalEndOfInputStream()
        } catch (e: Exception) {
            // Not all Surface encoders accept EOS signalling; the drain loop
            // exits via its EOS grace deadline instead.
        }
        try {
            drainThread?.join(2_500)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        drainThread = null
        releaseCodecOnly()
    }

    private fun releaseCodecOnly() {
        try {
            codec?.stop()
        } catch (e: Exception) {
            // stop() after a failed start throws; release() below still runs.
        }
        try {
            codec?.release()
        } catch (e: Exception) {
            // Already released.
        }
        codec = null
        try {
            surface?.release()
        } catch (e: Exception) {
            // Already released.
        }
        surface = null
    }

    companion object {
        private const val DEQUEUE_TIMEOUT_US = 10_000L
        private const val EOS_GRACE_NS = 1_500_000_000L
    }
}
