package com.kimia.recorder.core.audio

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.os.SystemClock
import com.kimia.recorder.core.encoder.AudioEncoder
import com.kimia.recorder.core.sync.TimestampSync
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Reads PCM from one [AudioRecord] (microphone or internal playback capture)
 * and feeds an [AudioEncoder], timestamping every chunk from
 * AudioRecord.getTimestamp (the hardware capture instant) onto the segment
 * timeline via [TimestampSync].
 *
 * While paused the thread keeps draining the record (so its internal buffers
 * never overrun and timing stays honest) but discards the samples; the sync
 * layer subtracts the paused interval from later timestamps.
 */
class AudioCapture(
    val tag: String,
    private val record: AudioRecord,
    private val encoder: AudioEncoder,
    private val sync: TimestampSync,
    private val trackSlot: Int,
    private val isPaused: () -> Boolean,
) {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null

    @Volatile
    var droppedChunks: Long = 0
        private set

    fun start() {
        record.startRecording()
        running.set(true)
        thread = thread(start = true, isDaemon = true, name = "kimia-audio-$tag") {
            readLoop()
        }
    }

    private fun readLoop() {
        val channels = maxOf(1, record.format.channelCount)
        val shorts = ShortArray(CHUNK_FRAMES * channels)
        val bytes = ByteArray(CHUNK_FRAMES * channels * 2)
        val byteBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val timestamp = AudioTimestamp()
        var fallbackFramesRead = 0L

        while (running.get()) {
            val read = try {
                record.read(shorts, 0, shorts.size)
            } catch (e: Exception) {
                -1
            }
            if (read <= 0) {
                if (read < 0) {
                    // ERROR codes: brief backoff instead of a hot spin.
                    try {
                        Thread.sleep(5)
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return
                    }
                }
                continue
            }

            if (isPaused()) continue

            // Presentation timestamp of this chunk. Timebase 0 is the
            // frame-count base (AOSP AudioRecord TIMESTAMP_TYPE_FRAME_COUNT
            // value); the literal is used because the named constant is not
            // present on all SDK levels' AudioRecord stubs. nanoTime is
            // CLOCK_MONOTONIC in both bases; a false return falls through to
            // the estimate below.
            // getTimestamp returns 0 (SUCCESS) on success, negative on error.
            val ptsUs = if (record.getTimestamp(timestamp, TIMEBASE_FRAME_COUNT) == 0) {
                sync.audioPtsUs(timestamp.nanoTime, trackSlot)
            } else {
                // Fallback: frame-position estimate + current monotonic clock.
                // Slightly late (by up to one buffer) but only used on devices
                // where getTimestamp is unavailable.
                val framePosition = timestamp.framePosition
                val position = if (framePosition > 0) framePosition else fallbackFramesRead
                fallbackFramesRead = position + read / channels
                val sampleRate = record.format.sampleRate.coerceAtLeast(1)
                val captureNs = SystemClock.elapsedRealtimeNanos() -
                    (read / channels) * 1_000_000_000L / sampleRate
                sync.audioPtsUs(captureNs, trackSlot)
            }

            byteBuffer.clear()
            for (i in 0 until read) {
                byteBuffer.putShort(shorts[i])
            }
            if (!encoder.queuePcm(bytes, read * 2, ptsUs)) {
                droppedChunks++
            }
        }
    }

    fun stop() {
        running.set(false)
        try {
            record.stop()
        } catch (e: Exception) {
            // Already stopped.
        }
        try {
            thread?.join(1_000)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        thread = null
        try {
            record.release()
        } catch (e: Exception) {
            // Already released.
        }
    }

    companion object {
        const val CHUNK_FRAMES = 1024

        /** AudioRecord.getTimestamp timebase: frame-count base (value 0). */
        const val TIMEBASE_FRAME_COUNT = 0
    }
}
