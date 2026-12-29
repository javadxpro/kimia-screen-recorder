package com.kimia.recorder.core.muxer

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the MP4 [MediaMuxer] for one segment.
 *
 * MediaMuxer rules handled here:
 *  - tracks can only be added before start(), so the muxer starts only when
 *    the video format is known AND every expected audio slot has either
 *    produced a format or been marked failed;
 *  - samples produced before that moment (the encoder emits its config
 *    sample immediately) are buffered in bounded per-track queues and flushed
 *    in order on start - dropping them would corrupt the file;
 *  - writeSampleData is called under one lock (MediaMuxer is not thread-safe)
 *    with a ByteBuffer per sample;
 *  - stop() is called at most once and only if start() happened with at
 *    least one video sample - otherwise the file is (correctly) declared
 *    invalid by the caller.
 *
 * Buffering is bounded: if the muxer cannot start within the queue capacity
 * (a broken encoder that never reports a format), oldest non-config samples
 * are dropped rather than growing memory without limit.
 */
class MuxerWriter(
    fileDescriptor: FileDescriptor,
    private val expectedAudioSlots: Int,
) {
    private val muxer = MediaMuxer(fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val lock = Any()

    private var videoFormat: MediaFormat? = null

    /**
     * True when the video format arrived without usable csd (SPS/PPS missing
     * or empty - happens with Codec2 encoders that only deliver them in the
     * codec-config sample). While true, the muxer must not add the track yet:
     * an avcC-less MP4 is rejected by strict players. The config sample
     * fixes the format via [applyConfigCsdLocked] before start.
     */
    private var videoFormatAwaitingConfig = false
    private val audioFormats = arrayOfNulls<MediaFormat>(maxOf(expectedAudioSlots, 0))
    private val audioResolved = BooleanArray(maxOf(expectedAudioSlots, 0))

    private var videoTrackIndex = -1
    private val audioTrackIndices = IntArray(maxOf(expectedAudioSlots, 0)) { -1 }

    @Volatile
    private var started = false
    private val stopped = AtomicBoolean(false)

    @Volatile
    var videoSamplesWritten: Long = 0
        private set

    @Volatile
    var audioSamplesWritten: Long = 0
        private set

    @Volatile
    var bytesWritten: Long = 0
        private set

    @Volatile
    var droppedSamples: Long = 0
        private set

    private data class PendingSample(val data: ByteArray, val ptsUs: Long, val flags: Int)

    private val pendingVideo = ArrayDeque<PendingSample>()
    private val pendingAudio = Array(expectedAudioSlots.coerceAtLeast(0)) { ArrayDeque<PendingSample>() }

    fun setVideoFormat(format: MediaFormat) {
        synchronized(lock) {
            if (videoFormat == null) {
                videoFormat = format
                videoFormatAwaitingConfig = !hasUsableCsd(format)
                tryStartLocked()
            }
        }
    }

    private fun hasUsableCsd(format: MediaFormat): Boolean {
        fun buf(key: String): ByteBuffer? = try {
            format.getByteBuffer(key)
        } catch (e: Exception) {
            null
        }
        val csd0 = buf(KEY_CSD_0) ?: return false
        if (csd0.remaining() <= 0) return false
        if (format.getString(MediaFormat.KEY_MIME) == "video/avc") {
            val csd1 = buf(KEY_CSD_1) ?: return false
            if (csd1.remaining() <= 0) return false
        }
        return true
    }

    /**
     * Applies SPS/PPS from a codec-config sample into the track format.
     * Called under [lock] from [writeVideo] before the track is added.
     */
    private fun applyConfigCsdLocked(configData: ByteArray) {
        val format = videoFormat ?: return
        if (format.getString(MediaFormat.KEY_MIME) != "video/avc") return
        val spsPps = AnnexBConfig.extractAvcSpsPps(configData) ?: return
        val built = MediaFormat(format)
        built.setByteBuffer(KEY_CSD_0, ByteBuffer.wrap(spsPps.first))
        built.setByteBuffer(KEY_CSD_1, ByteBuffer.wrap(spsPps.second))
        videoFormat = built
        videoFormatAwaitingConfig = false
        tryStartLocked()
    }

    fun setAudioFormat(slot: Int, format: MediaFormat) {
        if (slot !in audioFormats.indices) return
        synchronized(lock) {
            if (audioFormats[slot] == null) {
                audioFormats[slot] = format
                audioResolved[slot] = true
                tryStartLocked()
            }
        }
    }

    /** Audio slot will never produce a format (source unavailable/failed). */
    fun markAudioFailed(slot: Int) {
        if (slot !in audioFormats.indices) return
        synchronized(lock) {
            audioResolved[slot] = true
            tryStartLocked()
        }
    }

    private fun tryStartLocked(force: Boolean = false) {
        if (started || stopped.get()) return
        val video = videoFormat ?: return
        // force=true is the stop-time salvage path: start with whatever
        // tracks resolved instead of losing the recording to a stuck slot.
        if (!force && audioResolved.any { !it }) return
        // Never add the video track before its csd is complete (unless
        // salvaging at stop, where a csd-less file still beats no file).
        if (!force && videoFormatAwaitingConfig) return

        videoTrackIndex = muxer.addTrack(video)
        for (slot in audioFormats.indices) {
            val format = audioFormats[slot]
            if (format != null) {
                audioTrackIndices[slot] = muxer.addTrack(format)
            }
        }
        muxer.start()
        started = true

        // Flush buffered samples in arrival order.
        for (pending in pendingVideo.toList()) writeSampleLocked(videoTrackIndex, pending, isVideo = true)
        pendingVideo.clear()
        for (slot in pendingAudio.indices) {
            val track = audioTrackIndices[slot]
            if (track >= 0) {
                for (pending in pendingAudio[slot].toList()) writeSampleLocked(track, pending, isVideo = false)
            }
            pendingAudio[slot].clear()
        }
    }

    fun writeVideo(data: ByteArray, ptsUs: Long, flags: Int) {
        synchronized(lock) {
            if (stopped.get()) return
            // Codec-config sample: harvest SPS/PPS for the track format if
            // the encoder did not put them there (see applyConfigCsdLocked).
            // The sample itself is never forwarded to the muxer (the track
            // format's csd carries the same data).
            if (!started && videoFormatAwaitingConfig &&
                flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
            ) {
                applyConfigCsdLocked(data)
            }
            val pending = PendingSample(data, ptsUs, flags)
            if (!started) {
                enqueueBounded(pendingVideo, pending)
                return
            }
            writeSampleLocked(videoTrackIndex, pending, isVideo = true)
        }
    }

    fun writeAudio(slot: Int, data: ByteArray, ptsUs: Long, flags: Int) {
        if (slot !in audioFormats.indices) return
        synchronized(lock) {
            if (stopped.get()) return
            val pending = PendingSample(data, ptsUs, flags)
            if (!started) {
                enqueueBounded(pendingAudio[slot], pending)
                return
            }
            val track = audioTrackIndices[slot]
            if (track < 0) {
                droppedSamples++
                return
            }
            writeSampleLocked(track, pending, isVideo = false)
        }
    }

    private fun enqueueBounded(queue: ArrayDeque<PendingSample>, sample: PendingSample) {
        if (queue.size >= MAX_PENDING_PER_TRACK) {
            // Drop the oldest droppable (non-config) sample.
            val iterator = queue.iterator()
            var removed = false
            while (iterator.hasNext()) {
                val candidate = iterator.next()
                if (candidate.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    queue.remove(candidate)
                    removed = true
                    break
                }
            }
            if (!removed) queue.removeFirstOrNull()
            droppedSamples++
        }
        queue.addLast(sample)
    }

    private fun writeSampleLocked(trackIndex: Int, sample: PendingSample, isVideo: Boolean) {
        if (trackIndex < 0) {
            droppedSamples++
            return
        }
        // Codec-config samples describe the stream (SPS/PPS); the track
        // MediaFormat already carries them (csd keys from the encoder's
        // output format). Forwarding them to writeSampleData is rejected
        // or ignored depending on the OEM muxer, so never forward them.
        if (sample.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) return
        try {
            // MediaMuxer.writeSampleData takes MediaCodec.BufferInfo (there
            // is no MediaMuxer.BufferInfo class in the platform).
            val bufferInfo = MediaCodec.BufferInfo().apply {
                offset = 0
                size = sample.data.size
                presentationTimeUs = sample.ptsUs
                flags = sample.flags
            }
            muxer.writeSampleData(trackIndex, ByteBuffer.wrap(sample.data), bufferInfo)
            if (isVideo) {
                if (sample.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) videoSamplesWritten++
            } else {
                if (sample.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) audioSamplesWritten++
            }
            bytesWritten += sample.data.size
        } catch (e: Exception) {
            // IllegalStateException (track not started) and friends: count and
            // move on. One bad sample must not kill a 30-minute recording.
            droppedSamples++
        }
    }

    val isStarted: Boolean get() = started

    /**
     * Finalizes the file. Returns true only when a muxer was started and at
     * least one real video sample was written - the caller's publish/discard
     * decision. Idempotent.
     */
    fun stop(): Boolean {
        if (!stopped.compareAndSet(false, true)) return started && videoSamplesWritten > 0
        synchronized(lock) {
            if (!started) {
                // Salvage: an audio slot that never resolved (encoder died
                // before producing a format, source vanished mid-start,
                // ...) must not destroy an otherwise good video recording.
                // Start with whatever tracks we have and flush the buffers.
                tryStartLocked(force = true)
            }
            if (!started) return false
            val wroteVideo = videoSamplesWritten > 0
            try {
                muxer.stop()
            } catch (e: Exception) {
                // stop() throws when nothing was written (guarded by
                // wroteVideo) or on fd errors. If video WAS written,
                // prefer publishing a possibly imperfect file over
                // deleting the user's recording.
            }
            return wroteVideo
        }
    }

    companion object {
        const val MAX_PENDING_PER_TRACK = 900

        // No public MediaFormat.KEY_CSD_* constants exist; the csd entries
        // use these literal keys (documented in MediaCodec: encoder output
        // formats carry "csd-0", "csd-1", ... ByteBuffer entries).
        const val KEY_CSD_0 = "csd-0"
        const val KEY_CSD_1 = "csd-1"
    }
}
