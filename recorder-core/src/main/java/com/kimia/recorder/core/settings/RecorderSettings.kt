package com.kimia.recorder.core.settings

import android.content.Context
import com.kimia.recorder.core.model.AudioMode
import com.kimia.recorder.core.model.RecordingProfile
import com.kimia.recorder.core.model.ResolutionPreset
import com.kimia.recorder.core.model.VideoCodec

/**
 * User settings. Stored in a single SharedPreferences file so the UI (app
 * module) and the recording service (recorder-core) read/write exactly the
 * same keys. The service re-reads settings when a recording starts and when
 * a segment restarts, so changes made before pressing Record always apply.
 */
data class RecorderSettingsData(
    /** "performance" | "balanced" | "gaming" | "quality" | "custom" */
    val profileId: String = RecordingProfile.PERFORMANCE.id,
    val resolutionPreset: ResolutionPreset = ResolutionPreset.P720,
    val fps: Int = RecordingProfile.PERFORMANCE.fps,
    val bitrateBps: Int = RecordingProfile.PERFORMANCE.bitrateBps,
    val codec: VideoCodec = VideoCodec.AVC,
    val audioMode: AudioMode = AudioMode.MICROPHONE,
    val adaptiveEnabled: Boolean = true,
    val floatingControls: Boolean = false,
    /** Delay before segment 1 starts, seconds (0 = immediate). */
    val countdownSeconds: Int = 0,
    /** Stop recording automatically after N minutes (0 = disabled). */
    val autoStopMinutes: Int = 0,
    /** Hold a partial wake lock for the duration of a recording. */
    val keepScreenOn: Boolean = false,
) {
    /** The profile/settings combination as a [RecordingProfile] request. */
    fun toProfile(): RecordingProfile = RecordingProfile(
        id = profileId,
        name = profileId,
        maxWidth = resolutionPreset.maxWidth,
        maxHeight = resolutionPreset.maxHeight,
        fps = fps,
        bitrateBps = bitrateBps,
        codec = codec,
    )

    fun withProfile(profile: RecordingProfile): RecorderSettingsData = copy(
        profileId = profile.id,
        resolutionPreset = ResolutionPreset.values().firstOrNull {
            it.maxWidth == profile.maxWidth && it.maxHeight == profile.maxHeight
        } ?: ResolutionPreset.DEVICE,
        fps = profile.fps,
        bitrateBps = profile.bitrateBps,
        codec = profile.codec,
    )

    /** Any manual edit leaves the named preset and becomes "custom". */
    fun asCustom(): RecorderSettingsData = copy(profileId = "custom")
}

object RecorderSettings {

    const val PREFS_NAME = "kimia_recorder_prefs"

    private const val KEY_PROFILE_ID = "profile_id"
    private const val KEY_RESOLUTION = "resolution_preset"
    private const val KEY_FPS = "fps"
    private const val KEY_BITRATE = "bitrate_bps"
    private const val KEY_CODEC = "codec"
    private const val KEY_AUDIO_MODE = "audio_mode"
    private const val KEY_ADAPTIVE = "adaptive_enabled"
    private const val KEY_FLOATING = "floating_controls"
    private const val KEY_COUNTDOWN = "countdown_seconds"
    private const val KEY_AUTOSTOP = "auto_stop_minutes"
    private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"

    val FPS_OPTIONS = listOf(24, 30, 60, 120)
    const val MIN_BITRATE_BPS = 1_000_000
    const val MAX_BITRATE_BPS = 40_000_000

    fun load(context: Context): RecorderSettingsData {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val defaults = RecorderSettingsData()
        return RecorderSettingsData(
            profileId = prefs.getString(KEY_PROFILE_ID, defaults.profileId) ?: defaults.profileId,
            resolutionPreset = ResolutionPreset.fromName(prefs.getString(KEY_RESOLUTION, null)),
            fps = prefs.getInt(KEY_FPS, defaults.fps).coerceIn(1, 240),
            bitrateBps = prefs.getInt(KEY_BITRATE, defaults.bitrateBps)
                .coerceIn(MIN_BITRATE_BPS, MAX_BITRATE_BPS),
            codec = runCatching {
                VideoCodec.valueOf(prefs.getString(KEY_CODEC, defaults.codec.name)!!)
            }.getOrDefault(defaults.codec),
            audioMode = runCatching {
                AudioMode.valueOf(prefs.getString(KEY_AUDIO_MODE, defaults.audioMode.name)!!)
            }.getOrDefault(defaults.audioMode),
            adaptiveEnabled = prefs.getBoolean(KEY_ADAPTIVE, defaults.adaptiveEnabled),
            floatingControls = prefs.getBoolean(KEY_FLOATING, defaults.floatingControls),
            countdownSeconds = prefs.getInt(KEY_COUNTDOWN, defaults.countdownSeconds)
                .coerceIn(0, 30),
            autoStopMinutes = prefs.getInt(KEY_AUTOSTOP, defaults.autoStopMinutes)
                .coerceIn(0, 600),
            keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, defaults.keepScreenOn),
        )
    }

    fun save(context: Context, data: RecorderSettingsData) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_PROFILE_ID, data.profileId)
            .putString(KEY_RESOLUTION, data.resolutionPreset.name)
            .putInt(KEY_FPS, data.fps)
            .putInt(KEY_BITRATE, data.bitrateBps)
            .putString(KEY_CODEC, data.codec.name)
            .putString(KEY_AUDIO_MODE, data.audioMode.name)
            .putBoolean(KEY_ADAPTIVE, data.adaptiveEnabled)
            .putBoolean(KEY_FLOATING, data.floatingControls)
            .putInt(KEY_COUNTDOWN, data.countdownSeconds)
            .putInt(KEY_AUTOSTOP, data.autoStopMinutes)
            .putBoolean(KEY_KEEP_SCREEN_ON, data.keepScreenOn)
            .apply()
    }
}
