package com.kimia.recorder.core.capture

import android.app.ActivityManager
import android.content.Context
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import com.kimia.recorder.core.audio.AudioCapture
import com.kimia.recorder.core.audio.AudioCaptureFactory
import com.kimia.recorder.core.encoder.AudioEncoder
import com.kimia.recorder.core.encoder.VideoEncoder
import com.kimia.recorder.core.model.EffectiveRecordingConfig
import com.kimia.recorder.core.model.LiveStats
import com.kimia.recorder.core.muxer.MuxerWriter
import com.kimia.recorder.core.storage.RecordingStorage
import com.kimia.recorder.core.sync.TimestampSync
import com.kimia.recorder.nativeengine.NativePerfBridge
import com.kimia.recorder.perf.AdaptiveBitrateController
import com.kimia.recorder.perf.AdaptationAction
import com.kimia.recorder.perf.PerfSample
import com.kimia.recorder.perf.ProcFileParsers
import com.kimia.recorder.perf.RecordingStatsCollector
import com.kimia.recorder.perf.ThermalLevel
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One recording segment: VirtualDisplay -> hardware encoder -> MediaMuxer,
 * plus the audio pipeline(s) feeding the same muxer, plus the 1 Hz
 * performance-monitoring loop that drives adaptive degradation.
 *
 * A segment is immutable once started (encoder size/fps are fixed at
 * configure time). Anything that must change the encode format - rotation,
 * resolution-ladder step - ends this segment (finalizing a playable MP4)
 * and the service starts a new one. Bitrate (and usually FPS) changes are
 * applied live inside the segment via MediaCodec.setParameters.
 *
 * Threading: start()/stop()/pause()/resume() are called from the service
 * main thread. Internally: one drain thread per encoder, one read thread
 * per audio source, one stats thread. All are daemons; stop() joins them
 * with bounded waits.
 */
class SegmentRecorder(
    private val context: Context,
    private val projection: MediaProjection,
    private val config: EffectiveRecordingConfig,
    private val segmentIndex: Int,
    private val adaptiveEnabled: Boolean,
    private val listener: Listener,
) {
    interface Listener {
        fun onStats(stats: LiveStats)
        fun onLog(message: String)
        fun onError(message: String)

        /** Rotation/size change detected; service should restart the segment. */
        fun onResizeDetected(displayWidth: Int, displayHeight: Int)

        /** Adaptive ladder requested a resolution change at [scale]. */
        fun onRestartAtScale(scale: Double)

        /**
         * Segment finalized. [success] false means the output was discarded
         * (e.g. zero frames) and [outputUri]/[outputPath] are null.
         */
        fun onFinished(
            success: Boolean,
            outputUri: String?,
            outputPath: String?,
            outputName: String,
            elapsedUs: Long,
        )
    }

    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val stoppedOnce = AtomicBoolean(false)

    private var sync: TimestampSync? = null
    private var muxer: MuxerWriter? = null
    private var videoEncoder: VideoEncoder? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var vdCallbackThread: HandlerThread? = null

    private var statsCollector: RecordingStatsCollector? = null
    private var controller: AdaptiveBitrateController? = null

    // Audio slots: 0 = primary (mic in MIC mode, internal in INTERNAL mode,
    // mic in MIC_AND_INTERNAL mode), 1 = internal in MIC_AND_INTERNAL mode.
    private val audioEncoders = mutableMapOf<Int, AudioEncoder>()
    private val audioCaptures = mutableMapOf<Int, AudioCapture>()
    private var audioSlotCount = 0
    private var audioStatusLabel = "Off"

    private var outputSession: RecordingStorage.Session? = null
    private var statsThread: Thread? = null
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null
    private val powerManager: PowerManager? =
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager

    @Volatile
    private var thermalStatus: Int = ThermalLevel.NONE.androidStatus

    // CPU sampling state (previous reading + timestamp), stats thread only.
    private var prevCpuTicks: ProcFileParsers.CpuTicks? = null
    private var prevSampleUptimeNs: Long = 0L
    private var totalMemMbCached: Double = 0.0

    fun isPaused(): Boolean = paused.get()
    fun isRunning(): Boolean = running.get()

    /**
     * Starts the pipeline. Returns false (after reporting via onError) if any
     * essential stage failed; audio stages degrade individually instead.
     */
    fun start(): Boolean {
        if (!running.compareAndSet(false, true)) return true
        return try {
            startLocked()
            true
        } catch (t: Throwable) {
            listener.onError("Failed to start recording: ${t.message ?: t.javaClass.simpleName}")
            stopInternal()
            false
        }
    }

    private fun startLocked() {
        val startUptimeNs = SystemClock.elapsedRealtimeNanos()
        val timestampSync = TimestampSync(startUptimeNs)
        sync = timestampSync

        val session = RecordingStorage.newSession(
            context,
            RecordingStorage.displayName(segmentIndex),
        )
        outputSession = session
        listener.onLog("Segment $segmentIndex -> ${session.displayName} (${config.summary})")

        statsCollector = RecordingStatsCollector(targetFps = config.fps)
        if (adaptiveEnabled) {
            controller = AdaptiveBitrateController(
                initialBitrateBps = config.bitrateBps,
                initialFps = config.fps,
                profileBitrateBps = config.bitrateBps,
                profileFps = config.fps,
            )
        }

        // --- Audio slot plan (must be fixed before the muxer can start) ---
        val slots: List<Pair<Int, String>> = when (config.audioMode) {
            com.kimia.recorder.core.model.AudioMode.OFF -> emptyList()
            com.kimia.recorder.core.model.AudioMode.MICROPHONE -> listOf(0 to "mic")
            com.kimia.recorder.core.model.AudioMode.INTERNAL -> listOf(0 to "internal")
            com.kimia.recorder.core.model.AudioMode.MIC_AND_INTERNAL ->
                listOf(0 to "mic", 1 to "internal")
        }
        audioSlotCount = slots.size
        val activeMuxer = MuxerWriter(session.fileDescriptor, slots.size)
        muxer = activeMuxer

        val createdCaptures = mutableListOf<Pair<Int, AudioCapture>>()
        for ((slot, kind) in slots) {
            val record: AudioRecord? = if (kind == "mic") {
                AudioCaptureFactory.createMicrophone()
            } else {
                AudioCaptureFactory.createInternalAudio(projection)
            }
            if (record == null) {
                listener.onLog(
                    "Audio source '$kind' unavailable; continuing without it",
                )
                activeMuxer.markAudioFailed(slot)
                continue
            }
            val encoder = AudioEncoder(
                sampleRateHz = AudioCaptureFactory.SAMPLE_RATE_HZ,
                channelCount = AudioCaptureFactory.CHANNELS,
                bitRateBps = AudioCaptureFactory.AAC_BITRATE_BPS,
                listener = object : AudioEncoder.Listener {
                    // Last emitted PTS for this slot: final monotonic clamp so
                    // the muxer never sees a backwards step even if the
                    // encoder's PTS queue and output stream ever disagree.
                    private var lastAudioPtsUs: Long = -1L

                    override fun onFormatChanged(format: MediaFormat) {
                        activeMuxer.setAudioFormat(slot, format)
                    }

                    override fun onOutput(data: ByteArray, presentationTimeUs: Long, flags: Int) {
                        var pts = presentationTimeUs
                        if (pts < 0L) pts = 0L
                        if (pts <= lastAudioPtsUs) pts = lastAudioPtsUs + 1L
                        lastAudioPtsUs = pts
                        activeMuxer.writeAudio(slot, data, pts, flags)
                    }

                    override fun onError(error: Throwable) {
                        // Unblock the muxer: an audio encoder that died
                        // before producing a format must resolve its slot,
                        // or the muxer would never start and the whole
                        // recording would be discarded.
                        activeMuxer.markAudioFailed(slot)
                        listener.onLog("Audio encoder error (slot $slot): ${error.message}")
                    }
                },
            )
            audioEncoders[slot] = encoder
            encoder.start()
            val capture = AudioCapture(
                tag = kind,
                record = record,
                encoder = encoder,
                sync = timestampSync,
                trackSlot = slot,
                isPaused = { paused.get() },
            )
            audioCaptures[slot] = capture
            createdCaptures += slot to capture
        }
        audioStatusLabel = when {
            slots.isEmpty() -> "Off"
            createdCaptures.isEmpty() -> "Unavailable"
            createdCaptures.size == slots.size && slots.size > 1 -> "Mic + Internal"
            else -> createdCaptures.joinToString(" + ") { (_, c) ->
                if (c.tag == "mic") "Microphone" else "Internal"
            }
        }

        // --- Video encoder (Surface input) ---
        val video = VideoEncoder(
            width = config.width,
            height = config.height,
            fps = config.fps,
            bitrateBps = config.bitrateBps,
            codecType = config.codec,
            encoderName = config.encoderName,
            listener = object : VideoEncoder.Listener {
                override fun onFormatChanged(format: MediaFormat) {
                    activeMuxer.setVideoFormat(format)
                }

                override fun onOutput(data: ByteArray, presentationTimeUs: Long, flags: Int) {
                    if (flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        // Forward codec-config only (the muxer harvests
                        // SPS/PPS from it for the track format). Never anchor
                        // the timeline or stats on it: its PTS is meaningless
                        // (usually 0), and anchoring there would shift the
                        // whole video track by the surface clock's uptime -
                        // producing an edit list strict players reject.
                        activeMuxer.writeVideo(data, 0L, flags)
                        return
                    }
                    val pts = timestampSync.videoPtsUs(
                        presentationTimeUs,
                        SystemClock.elapsedRealtimeNanos(),
                        ((videoEncoder?.dequeueLatencyEmaMs ?: 0.0).coerceAtLeast(0.0) * 1000).toLong(),
                    )
                    statsCollector?.onVideoFrame(pts)
                    activeMuxer.writeVideo(data, pts, flags)
                }

                override fun onError(error: Throwable) {
                    listener.onError("Video encoder error: ${error.message}")
                }
            },
        )
        videoEncoder = video
        video.start()
        val surface = video.surface
            ?: throw IllegalStateException("Video encoder did not provide an input surface")

        // --- Audio capture starts just before frames flow ---
        for ((_, capture) in createdCaptures) {
            capture.start()
        }

        // --- VirtualDisplay last: frames start arriving only now ---
        val densityDpi = context.resources.displayMetrics.densityDpi
        val callbackThread = HandlerThread("kimia-vd-callback").apply { start() }
        vdCallbackThread = callbackThread
        // NOTE on VirtualDisplay.Callback: in AOSP the Callback class has
        // only onPaused/onResumed/onStopped - there is no onResized anywhere
        // in the platform. Rotation/resize of the mirrored display cannot be
        // observed via VirtualDisplay. We therefore poll the default display
        // size from the stats thread (see pollDisplaySizeForRotation) and
        // restart the segment when orientation flips, which is equivalent
        // for this app's purposes.
        val vdCallback = object : VirtualDisplay.Callback() {
            override fun onStopped() {
                listener.onLog("VirtualDisplay stopped by system")
            }
        }
        virtualDisplay = projection.createVirtualDisplay(
            "KIMIA-Capture",
            config.width,
            config.height,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            surface,
            vdCallback,
            Handler(callbackThread.looper),
        )

        registerThermalListener()
        startStatsThread()
        listener.onLog("Recording (segment $segmentIndex): ${config.summary}")
    }

    fun pause() {
        if (!running.get() || !paused.compareAndSet(false, true)) return
        sync?.beginPause(SystemClock.elapsedRealtimeNanos())
        // Stop frames at the source, then flush/reset the encoder.
        virtualDisplay?.setSurface(null)
        videoEncoder?.pause()
        listener.onLog("Paused")
    }

    fun resume() {
        if (!running.get() || !paused.compareAndSet(true, false)) return
        // Clear the encoder's drop gate BEFORE re-attaching the surface, so
        // the first post-resume keyframe is written, not dropped.
        videoEncoder?.resume()
        virtualDisplay?.setSurface(videoEncoder?.surface)
        sync?.endPause(SystemClock.elapsedRealtimeNanos())
        listener.onLog("Resumed")
    }

    /** Finalizes (or discards) this segment's file. Idempotent. */
    fun stop() {
        if (!stoppedOnce.compareAndSet(false, true)) return
        try {
            stopInternal()
        } catch (t: Throwable) {
            listener.onLog("Cleanup error while stopping segment: ${t.message}")
        }
    }

    private fun stopInternal() {
        running.set(false)
        val wasPaused = paused.getAndSet(false)

        try {
            statsThread?.interrupt()
            statsThread?.join(1_500)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        statsThread = null

        unregisterThermalListener()

        for (capture in audioCaptures.values) {
            try {
                capture.stop()
            } catch (e: Exception) {
                // Continue cleanup regardless.
            }
        }
        audioCaptures.clear()

        for (encoder in audioEncoders.values) {
            try {
                encoder.stopAndRelease()
            } catch (e: Exception) {
                // Continue cleanup regardless.
            }
        }
        audioEncoders.clear()

        try {
            virtualDisplay?.release()
        } catch (e: Exception) {
            // Already released.
        }
        virtualDisplay = null
        vdCallbackThread?.quitSafely()
        vdCallbackThread = null

        try {
            videoEncoder?.stopAndRelease()
        } catch (e: Exception) {
            // Continue cleanup regardless.
        }
        videoEncoder = null

        val elapsedUs = sync?.recordingElapsedUs(SystemClock.elapsedRealtimeNanos()) ?: 0L
        val valid = muxer?.stop() == true
        val session = outputSession
        if (session != null) {
            if (valid) {
                session.publish()
                listener.onFinished(
                    success = true,
                    outputUri = session.uriString,
                    outputPath = session.filePath,
                    outputName = session.displayName,
                    elapsedUs = elapsedUs,
                )
            } else {
                session.discard()
                listener.onFinished(
                    success = false,
                    outputUri = null,
                    outputPath = null,
                    outputName = session.displayName,
                    elapsedUs = elapsedUs,
                )
            }
            session.closeStream()
        }
        outputSession = null
        muxer = null
        if (wasPaused) {
            // Nothing to do: paused state ends with the segment.
        }
    }

    // ------------------------------------------------------------- stats --

    private fun startStatsThread() {
        statsThread = kotlin.concurrent.thread(
            start = true,
            isDaemon = true,
            name = "kimia-perf-stats",
        ) {
            while (running.get()) {
                try {
                    pollDisplaySizeForRotation()
                } catch (t: Throwable) {
                    // Rotation polling is best-effort.
                }
                try {
                    sampleAndAdapt()
                } catch (t: Throwable) {
                    listener.onLog("Stats sample failed: ${t.message}")
                }
                try {
                    Thread.sleep(SAMPLE_INTERVAL_MS)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return@thread
                }
            }
        }
    }

    private fun sampleAndAdapt() {
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val collector = statsCollector ?: return
        val snapshot = collector.snapshot()
        videoEncoder?.dequeueLatencyEmaMs?.let { collector.onEncoderLatencySample(it) }

        // CPU% (process, % of total capacity).
        val ticks = readCpuTicks()
        val cpuPercentTotal: Double = if (ticks != null && prevCpuTicks != null && prevSampleUptimeNs > 0L) {
            val elapsedSec = (nowNs - prevSampleUptimeNs) / 1_000_000_000.0
            val coreCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val ticksPerSec = NativePerfBridge.clockTicksPerSecond().toDouble()
            ProcFileParsers.cpuPercentOfOneCore(
                prev = prevCpuTicks!!,
                curr = ticks,
                elapsedSeconds = elapsedSec,
                ticksPerSecond = ticksPerSec,
            ) / coreCount
        } else {
            0.0
        }
        if (ticks != null) prevCpuTicks = ticks
        prevSampleUptimeNs = nowNs

        val rssMb = readRssMb()
        if (totalMemMbCached <= 0.0) {
            totalMemMbCached = readTotalMemMb()
        }

        val activeMuxer = muxer
        val sample = PerfSample(
            elapsedUs = sync?.recordingElapsedUs(nowNs) ?: 0L,
            cpuPercentTotal = cpuPercentTotal,
            rssMb = rssMb,
            totalMemMb = totalMemMbCached,
            thermal = ThermalLevel.fromAndroidStatus(thermalStatus),
            encoderLatencyMs = snapshot.encoderLatencyEmaMs,
            recordingFps = snapshot.recordingFps,
            targetFps = config.fps,
            bitrateBps = controller?.currentBitrateBps ?: config.bitrateBps,
            bytesWritten = activeMuxer?.bytesWritten ?: 0L,
            droppedFramesEstimate = snapshot.droppedFramesEstimate,
            nativePressureScore = NativePerfBridge.pressureScore(
                cpuPercentTotal = cpuPercentTotal,
                rssMb = rssMb,
                totalMemMb = totalMemMbCached,
                thermalStatus = thermalStatus,
                encoderLatencyMs = snapshot.encoderLatencyEmaMs,
                recordingFps = snapshot.recordingFps,
                targetFps = config.fps,
            ).takeIf { !it.isNaN() },
        )

        val ctrl = controller
        if (ctrl != null) {
            when (val action = ctrl.onSample(sample)) {
                is AdaptationAction.SetBitrate -> {
                    videoEncoder?.setBitRate(action.bitrateBps)
                    listener.onLog(
                        "Performance First: bitrate -> ${action.bitrateBps / 1_000_000} Mbps " +
                            "(pressure ${ctrl.lastScore.toInt()})",
                    )
                }
                is AdaptationAction.SetFrameRate -> {
                    videoEncoder?.setFrameRate(action.fps)
                    listener.onLog(
                        "Performance First: recording FPS -> ${action.fps} " +
                            "(pressure ${ctrl.lastScore.toInt()})",
                    )
                }
                is AdaptationAction.RestartAtScale -> {
                    listener.onLog(
                        "Performance First: resolution scale -> ${action.scale} " +
                            "(pressure ${ctrl.lastScore.toInt()}); restarting segment",
                    )
                    listener.onRestartAtScale(action.scale)
                }
                AdaptationAction.DisableOptionalFeatures -> {
                    // Drop the internal-audio capture first (it shares the
                    // projection audio path); its muxer track simply ends.
                    val internal = audioCaptures.entries.firstOrNull { it.value.tag == "internal" }
                    if (internal != null) {
                        try {
                            internal.value.stop()
                        } catch (e: Exception) {
                            // Already stopped.
                        }
                        audioCaptures.remove(internal.key)
                        audioStatusLabel = "Microphone"
                    }
                    listener.onLog(
                        "Performance First: optional features disabled " +
                            "(pressure ${ctrl.lastScore.toInt()})",
                    )
                }
                AdaptationAction.None -> Unit
            }
        }

        listener.onStats(
            LiveStats(
                elapsedUs = sample.elapsedUs,
                width = config.width,
                height = config.height,
                codecLabel = config.codec.label,
                recordingFps = snapshot.recordingFps,
                targetFps = config.fps,
                currentBitrateBps = ctrl?.currentBitrateBps ?: config.bitrateBps,
                targetBitrateBps = config.bitrateBps,
                encoderLatencyMs = snapshot.encoderLatencyEmaMs,
                cpuPercentTotal = cpuPercentTotal,
                rssMb = rssMb,
                thermalStatus = thermalStatus,
                droppedFramesEstimate = snapshot.droppedFramesEstimate,
                bytesWritten = sample.bytesWritten,
                freeStorageMb = RecordingStorage.freeSpaceMb(context),
                pressureScore = ctrl?.lastScore ?: PressureScoreFallback.score(sample),
                degradationLevel = ctrl?.level ?: com.kimia.recorder.perf.DegradationLevel.NONE,
                audioStatus = audioStatusLabel,
            ),
        )
    }

    private object PressureScoreFallback {
        fun score(sample: PerfSample): Double =
            com.kimia.recorder.perf.PressureScoreCalculator.score(sample)
    }

    private fun readCpuTicks(): ProcFileParsers.CpuTicks? {
        val native = NativePerfBridge.cpuTicks()
        if (native.size == 2) {
            return ProcFileParsers.CpuTicks(utime = native[0], stime = native[1])
        }
        return try {
            ProcFileParsers.parseSelfStat(File("/proc/self/stat").readText())
        } catch (e: Exception) {
            null
        }
    }

    private fun readRssMb(): Double {
        val nativeKb = NativePerfBridge.rssKb()
        if (nativeKb >= 0) return nativeKb / 1024.0
        return try {
            ProcFileParsers.parseVmRssKb(File("/proc/self/status").readText())
                ?.let { it / 1024.0 } ?: 0.0
        } catch (e: Exception) {
            0.0
        }
    }

    private fun readTotalMemMb(): Double {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memInfo)
        return memInfo.totalMem / (1024.0 * 1024.0)
    }

    /**
     * Polls the default display size; if it no longer matches this segment's
     * encode size (rotation), notifies the service so it can restart the
     * segment with the corrected geometry. Called from the stats thread -
     * cheap, once per stats tick.
     */
    private fun pollDisplaySizeForRotation() {
        val segConfig = config
        val displayManager =
            context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return
        val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY) ?: return
        val bounds = Rect()
        @Suppress("DEPRECATION")
        display.getRectSize(bounds)
        val w = bounds.width()
        val h = bounds.height()
        if (w <= 0 || h <= 0) return
        if (w != segConfig.width || h != segConfig.height) {
            listener.onResizeDetected(w, h)
        }
    }

    private fun registerThermalListener() {
        val pm = powerManager ?: return
        val listenerObj = PowerManager.OnThermalStatusChangedListener { status ->
            thermalStatus = status
        }
        thermalListener = listenerObj
        try {
            // API: PowerManager.addThermalStatusListener(Executor, listener)
            // - executor first. (The single-arg overload dispatches on the
            // main looper; passing mainExecutor explicitly is equivalent.)
            pm.addThermalStatusListener(context.mainExecutor, listenerObj)
            thermalStatus = pm.currentThermalStatus
        } catch (e: Exception) {
            // Thermal status is a nice-to-have; recording does not depend on it.
        }
    }

    private fun unregisterThermalListener() {
        val pm = powerManager ?: return
        val listenerObj = thermalListener ?: return
        try {
            pm.removeThermalStatusListener(listenerObj)
        } catch (e: Exception) {
            // Already removed.
        }
        thermalListener = null
    }

    companion object {
        private const val SAMPLE_INTERVAL_MS = 1_000L

        /** Current physical display size in the current orientation. */
        fun currentDisplaySize(context: Context): Pair<Int, Int> {
            val displayManager =
                context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
            val point = android.graphics.Point()
            @Suppress("DEPRECATION")
            display?.getRealSize(point)
            return if (point.x > 0 && point.y > 0) {
                point.x to point.y
            } else {
                val metrics = context.resources.displayMetrics
                metrics.widthPixels to metrics.heightPixels
            }
        }
    }
}
