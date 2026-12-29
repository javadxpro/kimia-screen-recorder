package com.kimia.recorder.core.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.PowerManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.kimia.recorder.core.R
import com.kimia.recorder.core.capture.SegmentRecorder
import com.kimia.recorder.core.encoder.EncoderCandidate
import com.kimia.recorder.core.encoder.EncoderDiscovery
import com.kimia.recorder.core.model.AudioMode
import com.kimia.recorder.core.model.CaptureSizing
import com.kimia.recorder.core.model.EffectiveRecordingConfig
import com.kimia.recorder.core.model.LiveStats
import com.kimia.recorder.core.model.RecorderPhase
import com.kimia.recorder.core.model.RecorderUiState
import com.kimia.recorder.core.model.VideoCodec
import com.kimia.recorder.core.settings.RecorderSettings
import com.kimia.recorder.core.settings.RecorderSettingsData
import java.util.Locale

/**
 * Foreground recording service.
 *
 * Android 14 rules honoured here:
 *  - manifest declares foregroundServiceType="mediaProjection" and the
 *    FOREGROUND_SERVICE_MEDIA_PROJECTION permission;
 *  - the service calls startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
 *    BEFORE it creates the VirtualDisplay from the MediaProjection token;
 *  - the MediaProjection token is used by this service instance only and is
 *    stopped (never cached/reused) on teardown.
 *
 * Segment restarts (rotation, adaptive resolution ladder) stop the current
 * [SegmentRecorder] - finalizing a playable MP4 - and start a new one with
 * the same user consent token. The user sees segment 2, 3, ... in the UI and
 * file names (KIMIA_..._seg2.mp4) so nothing is silently lost.
 */
class RecordingService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())

    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var segment: SegmentRecorder? = null
    private var currentConfig: EffectiveRecordingConfig? = null
    private var segmentIndex: Int = 0
    private var currentScale: Double = 1.0
    private var accumulatedElapsedUs: Long = 0L
    private var stopping: Boolean = false
    private var encoderCache: MutableMap<VideoCodec, EncoderCandidate?> = mutableMapOf()

    /** Monotonic timestamp (ms) of the last segment restart; rate-limits resize restarts. */
    private var lastSegmentRestartUptimeMs: Long = 0L

    private var overlayView: View? = null
    private var overlayCollapsed: Boolean = false
    private var overlayParams: WindowManager.LayoutParams? = null

    private var screenOffReceiver: BroadcastReceiver? = null
    private var pendingResizeRestart: Runnable? = null
    private var countdownRunnable: Runnable? = null
    private var autoStopRunnable: Runnable? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        registerScreenOffReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (segment != null || countdownRunnable != null) {
                    log("Start requested while already recording; ignored")
                    return START_STICKY
                }
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Intent>(EXTRA_DATA)
                }
                if (data == null) {
                    failStart("Missing screen-capture consent data")
                    return START_NOT_STICKY
                }
                beginRecording(resultCode, data)
            }
            ACTION_STOP -> stopRecording(userRequested = true)
            ACTION_PAUSE_TOGGLE -> togglePause()
            else -> {
                // Started without an action (e.g. system restart): nothing safe
                // to do without a fresh consent token.
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        pendingResizeRestart?.let { mainHandler.removeCallbacks(it) }
        cancelPendingTimers()
        releaseWakeLock()
        hideOverlay()
        unregisterScreenOffReceiver()
        try {
            segment?.stop()
        } catch (e: Exception) {
            // Cleanup is best-effort during destroy.
        }
        segment = null
        try {
            projection?.stop()
        } catch (e: Exception) {
            // Already stopped.
        }
        projection = null
        super.onDestroy()
    }

    // ------------------------------------------------------------- start --

    private fun beginRecording(resultCode: Int, data: Intent) {
        stopping = false
        accumulatedElapsedUs = 0L
        currentScale = 1.0
        encoderCache = mutableMapOf()

        RecordingStateBus.setState(
            RecorderUiState(phase = RecorderPhase.STARTING),
        )
        log("Starting recording (KIMIA Performance-First engine)")

        // Android 14: go foreground with the mediaProjection type BEFORE
        // touching the projection token or creating a VirtualDisplay.
        startForegroundCompat(buildNotification(LiveStats()))

        val projectionManager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mediaProjection = try {
            projectionManager.getMediaProjection(resultCode, data)
        } catch (e: Exception) {
            failStart("Could not obtain MediaProjection: ${e.message}")
            return
        }
        projection = mediaProjection

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                mainHandler.post {
                    if (!stopping) {
                        log("Screen-capture permission revoked by the system/user")
                        stopRecording(
                            userRequested = false,
                            error = "Screen-capture permission was revoked; recording stopped safely.",
                        )
                    }
                }
            }
        }
        projectionCallback = callback
        try {
            mediaProjection.registerCallback(callback, mainHandler)
        } catch (e: Exception) {
            log("registerCallback failed: ${e.message}")
        }

        segmentIndex = 0
        maybeAcquireWakeLock()
        val countdownSeconds = RecorderSettings.load(this).countdownSeconds
        if (countdownSeconds > 0) {
            beginCountdown(countdownSeconds)
            return
        }
        proceedStartSegment()
    }

    /** Countdown elapsed (or disabled): actually start segment 1. */
    private fun proceedStartSegment() {
        if (!startSegment(scale = 1.0)) {
            failStart("Could not start the recording pipeline")
            return
        }
        RecordingStateBus.update {
            it.copy(
                phase = RecorderPhase.RECORDING,
                countdownRemaining = 0,
                countdownTotal = 0,
                segmentIndex = segmentIndex,
                configSummary = currentConfig?.summary,
                encoderName = currentConfig?.encoderName,
                errorMessage = null,
            )
        }
        logRecordingConfig(currentConfig)
        maybeShowOverlay()
        scheduleAutoStop()
    }

    /** 1s-tick countdown in [RecorderPhase.COUNTDOWN]; stop cancels it. */
    private fun beginCountdown(totalSeconds: Int) {
        RecordingStateBus.update {
            it.copy(phase = RecorderPhase.COUNTDOWN, countdownRemaining = totalSeconds, countdownTotal = totalSeconds)
        }
        log("Recording starts in ${totalSeconds}s")
        var remaining = totalSeconds
        val tick = object : Runnable {
            override fun run() {
                remaining--
                if (remaining <= 0) {
                    countdownRunnable = null
                    proceedStartSegment()
                } else {
                    RecordingStateBus.update { it.copy(countdownRemaining = remaining) }
                    mainHandler.postDelayed(this, 1000L)
                }
            }
        }
        countdownRunnable = tick
        mainHandler.postDelayed(tick, 1000L)
    }

    /** Auto-stop after the configured minutes of actual recording. */
    private fun scheduleAutoStop() {
        val minutes = RecorderSettings.load(this).autoStopMinutes
        if (minutes <= 0) return
        val stop = Runnable {
            autoStopRunnable = null
            log("Auto-stop limit reached (${minutes} min)")
            stopRecording(userRequested = true)
        }
        autoStopRunnable = stop
        mainHandler.postDelayed(stop, minutes * 60_000L)
    }

    /** Holds a partial wake lock while recording if the user opted in. */
    private fun maybeAcquireWakeLock() {
        if (!RecorderSettings.load(this).keepScreenOn) return
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KIMIA:recording").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (e: Exception) {
            // Already released.
        }
        wakeLock = null
    }

    private fun cancelPendingTimers() {
        countdownRunnable?.let { mainHandler.removeCallbacks(it) }
        countdownRunnable = null
        autoStopRunnable?.let { mainHandler.removeCallbacks(it) }
        autoStopRunnable = null
    }

    private fun failStart(message: String) {
        cancelPendingTimers()
        releaseWakeLock()
        log(message)
        RecordingStateBus.update {
            it.copy(phase = RecorderPhase.ERROR, errorMessage = message)
        }
        try {
            projection?.stop()
        } catch (e: Exception) {
            // Already stopped.
        }
        projection = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun logRecordingConfig(config: EffectiveRecordingConfig?) {
        if (config == null) return
        log("Encoder: ${config.encoderName ?: "default"} (${config.codec.label})")
        log("Capture: ${config.summary}  audio=${config.audioMode}")
        config.adjustments.forEach { log("Adjustment: $it") }
    }

    // ----------------------------------------------------------- segment --

    private fun buildEffectiveConfig(
        settings: RecorderSettingsData,
        scale: Double,
    ): EffectiveRecordingConfig? {
        val profile = settings.toProfile()
        val (displayW, displayH) = SegmentRecorder.currentDisplaySize(this)
        val (requestedW, requestedH) = CaptureSizing.computeCaptureSize(
            displayW, displayH, profile.maxWidth, profile.maxHeight, scale,
        )

        val candidate = encoderCache.getOrPut(settings.codec) {
            EncoderDiscovery.select(settings.codec)
        }
        if (candidate == null) {
            log("No ${settings.codec.label} encoder found on this device")
            return null
        }
        val validation = EncoderDiscovery.validate(
            candidate = candidate,
            requestedWidth = requestedW,
            requestedHeight = requestedH,
            requestedFps = profile.fps,
            requestedBitrateBps = profile.bitrateBps,
        )
        return EffectiveRecordingConfig(
            width = validation.width,
            height = validation.height,
            fps = validation.fps,
            bitrateBps = validation.bitrateBps,
            codec = settings.codec,
            audioMode = settings.audioMode,
            encoderName = candidate.name,
            adjustments = validation.adjustments,
            profile = profile,
        )
    }

    private fun startSegment(scale: Double): Boolean {
        val mediaProjection = projection ?: return false
        val settings = RecorderSettings.load(this)
        val config = buildEffectiveConfig(settings, scale) ?: return false
        currentConfig = config
        currentScale = scale
        segmentIndex += 1

        val newSegment = SegmentRecorder(
            context = this,
            projection = mediaProjection,
            config = config,
            segmentIndex = segmentIndex,
            adaptiveEnabled = settings.adaptiveEnabled,
            listener = segmentListener,
        )
        segment = newSegment
        val started = newSegment.start()
        if (!started) {
            segment = null
            return false
        }
        RecordingStateBus.update {
            it.copy(segmentIndex = segmentIndex, configSummary = config.summary,
                encoderName = config.encoderName)
        }
        return true
    }

    private val segmentListener = object : SegmentRecorder.Listener {
        override fun onStats(stats: LiveStats) {
            val totalElapsed = accumulatedElapsedUs + stats.elapsedUs
            RecordingStateBus.update {
                it.copy(
                    phase = if (segment?.isPaused() == true) RecorderPhase.PAUSED else RecorderPhase.RECORDING,
                    stats = stats.copy(elapsedUs = totalElapsed),
                )
            }
            updateNotification(stats.copy(elapsedUs = totalElapsed))
            updateOverlayTimer(totalElapsed)
        }

        override fun onLog(message: String) = log(message)

        override fun onError(message: String) {
            log(message)
            RecordingStateBus.update { it.copy(errorMessage = message) }
        }

        override fun onResizeDetected(displayWidth: Int, displayHeight: Int) {
            // The display rotated. VirtualDisplay with FLAG_AUTO_MIRROR
            // reports the *display* size here (e.g. 2400x1080), which is
            // legitimately larger than our encoded size (e.g. 1920x864) in
            // the same orientation - that alone must NOT restart, or we
            // would loop forever. Restart only when the orientation flips
            // relative to the encode size, rate-limited against bursts.
            val config = currentConfig ?: return
            val displayLandscape = displayWidth >= displayHeight
            val configLandscape = config.width >= config.height
            if (displayLandscape == configLandscape) return
            val nowMs = android.os.SystemClock.uptimeMillis()
            if (nowMs - lastSegmentRestartUptimeMs < MIN_RESTART_INTERVAL_MS) {
                log("Display orientation changed; ignoring rapid repeat resize event")
                return
            }
            pendingResizeRestart?.let { mainHandler.removeCallbacks(it) }
            val restart = Runnable {
                if (!stopping && segment != null) {
                    log("Display rotated (${displayWidth}x$displayHeight); restarting segment")
                    restartSegment(currentScale, "display rotation")
                }
            }
            pendingResizeRestart = restart
            mainHandler.postDelayed(restart, RESIZE_DEBOUNCE_MS)
        }

        override fun onRestartAtScale(scale: Double) {
            mainHandler.post {
                if (!stopping && segment != null) {
                    restartSegment(scale, "performance ladder")
                }
            }
        }

        override fun onFinished(
            success: Boolean,
            outputUri: String?,
            outputPath: String?,
            outputName: String,
            elapsedUs: Long,
        ) {
            accumulatedElapsedUs += elapsedUs
            if (success) {
                log("Saved $outputName")
                RecordingStateBus.update {
                    it.copy(
                        lastOutputUri = outputUri,
                        lastOutputName = outputName,
                    )
                }
            } else {
                log("Segment discarded (no valid video): $outputName")
                // Never lose a recording silently: put a visible error on
                // the Home screen instead of just a log line.
                RecordingStateBus.update {
                    it.copy(errorMessage = getString(R.string.error_recording_not_saved))
                }
            }
            // mainHandler-driven restarts update accumulatedElapsedUs here;
            // if this was a user stop, stopRecording() reads it afterwards.
        }
    }

    private fun restartSegment(scale: Double, reason: String) {
        val old = segment ?: return
        segment = null
        lastSegmentRestartUptimeMs = android.os.SystemClock.uptimeMillis()
        log("Restarting segment ($reason)")
        old.stop() // finalizes the previous MP4; onFinished updates accumulated time
        if (stopping) return
        if (!startSegment(scale)) {
            stopRecording(
                userRequested = false,
                error = "Recording could not restart after $reason; saved segments are preserved.",
            )
        } else {
            RecordingStateBus.update { it.copy(phase = RecorderPhase.RECORDING, errorMessage = null) }
        }
    }

    // -------------------------------------------------------------- stop --

    fun togglePause() {
        val active = segment ?: return
        if (active.isPaused()) {
            active.resume()
            RecordingStateBus.update { it.copy(phase = RecorderPhase.RECORDING) }
            log("Recording resumed")
        } else {
            active.pause()
            RecordingStateBus.update { it.copy(phase = RecorderPhase.PAUSED) }
            log("Recording paused")
        }
        updateNotification(RecordingStateBus.state.value.stats)
        updateOverlayPauseIcon()
    }

    private fun stopRecording(userRequested: Boolean, error: String? = null) {
        if (stopping) return
        stopping = true
        pendingResizeRestart?.let { mainHandler.removeCallbacks(it) }
        pendingResizeRestart = null
        cancelPendingTimers()
        releaseWakeLock()

        RecordingStateBus.update {
            it.copy(phase = RecorderPhase.STOPPING, errorMessage = error)
        }
        hideOverlay()

        val active = segment
        segment = null
        try {
            active?.stop()
        } catch (e: Exception) {
            log("Error while finalizing recording: ${e.message}")
        }

        try {
            projectionCallback?.let { projection?.unregisterCallback(it) }
        } catch (e: Exception) {
            // Already unregistered.
        }
        projectionCallback = null
        try {
            projection?.stop()
        } catch (e: Exception) {
            // Already stopped.
        }
        projection = null

        RecordingStateBus.update {
            it.copy(
                phase = when {
                    error != null -> RecorderPhase.ERROR
                    else -> RecorderPhase.IDLE
                },
                errorMessage = error,
                segmentIndex = 0,
                countdownRemaining = 0,
                countdownTotal = 0,
            )
        }
        log(if (userRequested) "Recording stopped" else "Recording stopped ($error)")

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        stopping = false
    }

    // ---------------------------------------------------------- overlay --

    private fun maybeShowOverlay() {
        val settings = RecorderSettings.load(this)
        if (!settings.floatingControls) return
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            log("Floating controls enabled but overlay permission is not granted; skipping overlay")
            return
        }
        if (overlayView != null) return

        val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = LayoutInflater.from(this).inflate(R.layout.kimia_overlay, null, false)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 16
            y = 120
        }

        view.findViewById<ImageButton>(R.id.overlayPauseBtn).setOnClickListener { button ->
            button.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            togglePause()
        }
        view.findViewById<ImageButton>(R.id.overlayStopBtn).setOnClickListener { button ->
            button.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            stopRecording(userRequested = true)
        }
        view.findViewById<ImageButton>(R.id.overlayCollapseBtn).setOnClickListener {
            toggleOverlayCollapsed(view)
        }
        installOverlayDrag(view, params, windowManager)

        try {
            windowManager.addView(view, params)
            overlayView = view
            overlayParams = params
            updateOverlayPauseIcon()
        } catch (e: Exception) {
            log("Could not show floating controls: ${e.message}")
        }
    }

    private fun installOverlayDrag(
        view: View,
        params: WindowManager.LayoutParams,
        windowManager: WindowManager,
    ) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (event.rawX - touchX).toInt()
                    params.y = startY + (event.rawY - touchY).toInt()
                    try {
                        windowManager.updateViewLayout(view, params)
                    } catch (e: Exception) {
                        // Window gone; ignore.
                    }
                    true
                }
                else -> false
            }
        }
    }

    /**
     * Collapse to a compact pill (timer + chevron only) or expand back to the
     * full controls. Visibility toggles + one 150ms chevron rotation: zero
     * per-frame cost while recording.
     */
    private fun toggleOverlayCollapsed(root: View) {
        overlayCollapsed = !overlayCollapsed
        root.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        val visibility = if (overlayCollapsed) View.GONE else View.VISIBLE
        root.findViewById<ImageButton>(R.id.overlayPauseBtn)?.visibility = visibility
        root.findViewById<ImageButton>(R.id.overlayStopBtn)?.visibility = visibility
        root.findViewById<ImageButton>(R.id.overlayCollapseBtn)
            ?.animate()
            ?.rotation(if (overlayCollapsed) 180f else 0f)
            ?.setDuration(150L)
            ?.start()
    }

    private fun hideOverlay() {
        val view = overlayView ?: return
        overlayView = null
        overlayParams = null
        try {
            val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
            windowManager.removeView(view)
        } catch (e: Exception) {
            // Already removed.
        }
    }

    private fun updateOverlayTimer(elapsedUs: Long) {
        val view = overlayView ?: return
        view.findViewById<TextView>(R.id.overlayTimer)?.text = formatElapsed(elapsedUs)
    }

    private fun updateOverlayPauseIcon() {
        val view = overlayView ?: return
        val pausedNow = segment?.isPaused() == true
        view.findViewById<ImageButton>(R.id.overlayPauseBtn)
            ?.setImageResource(
                if (pausedNow) R.drawable.ic_overlay_play else R.drawable.ic_overlay_pause,
            )
    }

    // ------------------------------------------------------- notification --

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Recording",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows while KIMIA is recording your screen"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(stats: LiveStats): Notification {
        val pausedNow = segment?.isPaused() == true
        val config = currentConfig
        val title = if (pausedNow) "KIMIA recording paused" else "KIMIA Recording"
        val text = buildString {
            append(formatElapsed(stats.elapsedUs))
            if (config != null) append("  •  ${config.resolutionLabel} @ ${stats.targetFps.takeIf { it > 0 } ?: config.fps}fps")
            append("  •  ${(stats.currentBitrateBps.takeIf { it > 0 } ?: config?.bitrateBps ?: 0) / 1_000_000} Mbps")
        }

        // Resolve the host app's launcher activity dynamically: recorder-core
        // must not depend on the app module's MainActivity class.
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val contentIntent = launchIntent?.let {
            PendingIntent.getActivity(
                this,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RecordingService::class.java).setAction(ACTION_PAUSE_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, RecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .apply { if (contentIntent != null) setContentIntent(contentIntent) }
            .addAction(
                if (pausedNow) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                if (pausedNow) "Resume" else "Pause",
                pauseIntent,
            )
            // android.R.drawable.ic_media_stop is private to AAPT; use the
            // app's own vector icon for the Stop action.
            .addAction(R.drawable.ic_overlay_stop, "Stop", stopIntent)
            .build()
    }

    private fun updateNotification(stats: LiveStats) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(stats))
    }

    // ------------------------------------------------------------ helpers --

    private fun log(message: String) = RecordingStateBus.log(message)

    private fun formatElapsed(elapsedUs: Long): String {
        val totalSeconds = elapsedUs / 1_000_000L
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    private fun registerScreenOffReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                // Screen off mid-game-recording: pause rather than keep
                // encoding a black screen and burning battery.
                val active = segment ?: return
                if (!active.isPaused()) {
                    togglePause()
                    log("Paused because the screen turned off")
                }
            }
        }
        screenOffReceiver = receiver
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(receiver, filter)
        }
    }

    private fun unregisterScreenOffReceiver() {
        screenOffReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (e: Exception) {
                // Not registered.
            }
        }
        screenOffReceiver = null
    }

    companion object {
        const val ACTION_START = "com.kimia.recorder.action.START_RECORDING"
        const val ACTION_STOP = "com.kimia.recorder.action.STOP_RECORDING"
        const val ACTION_PAUSE_TOGGLE = "com.kimia.recorder.action.TOGGLE_PAUSE"

        private const val EXTRA_RESULT_CODE = "kimia_extra_result_code"
        private const val EXTRA_DATA = "kimia_extra_projection_data"

        private const val CHANNEL_ID = "kimia_recording"
        private const val NOTIFICATION_ID = 1001
        private const val RESIZE_DEBOUNCE_MS = 700L
        private const val MIN_RESTART_INTERVAL_MS = 2_000L

        fun startIntent(context: Context, resultCode: Int, data: Intent): Intent =
            Intent(context, RecordingService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)

        fun actionIntent(context: Context, action: String): Intent =
            Intent(context, RecordingService::class.java).setAction(action)
    }
}
