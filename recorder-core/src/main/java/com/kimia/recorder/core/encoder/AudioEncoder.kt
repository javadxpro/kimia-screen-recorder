package com.kimia.recorder.core.encoder

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * AAC-LC encoder for one audio track. PCM (16-bit little-endian interleaved)
 * is pushed in by the capture thread; encoded samples are delivered to the
 * muxer from a dedicated drain thread.
 *
 * If the encoder input queue is momentarily full, [queuePcm] drops the chunk
 * and returns false instead of blocking the capture thread - a dropped
 * 23 ms audio chunk is preferable to stalling AudioRecord and losing the
 * *game's* audio thread real-time budget.
 */
class AudioEncoder(
    private val sampleRateHz: Int,
    private val channelCount: Int,
    private val bitRateBps: Int,
    private val listener: Listener,
) {
    interface Listener {
        fun onFormatChanged(format: MediaFormat)
        fun onOutput(data: ByteArray, presentationTimeUs: Long, flags: Int)
        fun onError(error: Throwable)
    }

    private val running = AtomicBoolean(false)
    private var codec: MediaCodec? = null
    private var drainThread: Thread? = null

    /**
     * Capture-aligned PTS of successfully queued chunks, in order. The drain
     * thread pairs each real output sample with the next queued PTS, so the
     * muxer timeline matches the AudioRecord capture instants (computed by
     * TimestampSync at capture time) rather than the encoder's own clock,
     * which shifts by AAC priming. If the queues ever disagree (encoder
     * dropped a chunk internally), the drain falls back to the encoder PTS.
     */
    private val queuedPtsUs = ConcurrentLinkedQueue<Long>()

    /** Chunks dropped because the encoder input queue was full. */
    @Volatile
    var droppedChunks: Long = 0
        private set

    fun start() {
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC, // LC profile, raw blocks (no LATM framing)
            sampleRateHz,
            channelCount,
        ).apply {
            setInteger(
                MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AACObjectLC,
            )
            setInteger(MediaFormat.KEY_BIT_RATE, bitRateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 8192)
        }
        val created = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec = created
        created.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        created.start()

        running.set(true)
        drainThread = thread(start = true, isDaemon = true, name = "kimia-audio-drain") {
            drainLoop(created)
        }
    }

    private fun drainLoop(codec: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        while (running.get()) {
            val index = try {
                codec.dequeueOutputBuffer(info, 10_000)
            } catch (e: IllegalStateException) {
                if (running.get()) listener.onError(e)
                return
            }
            when (index) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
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
                        val outBuffer = codec.getOutputBuffer(index)
                        if (outBuffer != null && info.size > 0) {
                            val data = ByteArray(info.size)
                            outBuffer.position(info.offset)
                            outBuffer.limit(info.offset + info.size)
                            outBuffer.get(data)
                            val isConfig =
                                info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                            val ptsUs = if (!isConfig) {
                                queuedPtsUs.poll() ?: info.presentationTimeUs
                            } else {
                                info.presentationTimeUs
                            }
                            try {
                                listener.onOutput(data, ptsUs, info.flags)
                            } catch (e: Exception) {
                                listener.onError(e)
                            }
                        }
                        try {
                            codec.releaseOutputBuffer(index, false)
                        } catch (e: Exception) {
                            // Codec going away.
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        }
    }

    /**
     * Queue one PCM chunk. Returns false (and counts a drop) when no input
     * buffer becomes available quickly.
     */
    fun queuePcm(pcm: ByteArray, length: Int, presentationTimeUs: Long): Boolean {
        val active = codec ?: return false
        if (!running.get()) return false
        val index = try {
            active.dequeueInputBuffer(5_000)
        } catch (e: Exception) {
            droppedChunks++
            return false
        }
        if (index < 0) {
            droppedChunks++
            return false
        }
        val input = active.getInputBuffer(index)
        if (input == null || length > input.capacity()) {
            // Chunk larger than the encoder buffer (should not happen with our
            // fixed 2 KiB chunks). Drop it; the un-queued input buffer simply
            // returns to the pool on the next dequeue cycle on tolerant
            // implementations, and at worst one pool slot is idled.
            droppedChunks++
            return false
        }
        input.clear()
        input.put(pcm, 0, length)
        return try {
            active.queueInputBuffer(index, 0, length, presentationTimeUs, 0)
            queuedPtsUs.add(presentationTimeUs)
            true
        } catch (e: Exception) {
            droppedChunks++
            false
        }
    }

    fun stopAndRelease() {
        if (!running.getAndSet(false)) {
            releaseCodecOnly()
            return
        }
        // Ask for EOS so the tail of the recording flushes instead of truncating.
        try {
            val active = codec
            if (active != null) {
                val index = active.dequeueInputBuffer(100_000)
                if (index >= 0) {
                    active.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                }
            }
        } catch (e: Exception) {
            // Proceed to release regardless.
        }
        try {
            drainThread?.join(1_500)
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
            // See VideoEncoder.
        }
        try {
            codec?.release()
        } catch (e: Exception) {
            // Already released.
        }
        codec = null
    }
}
