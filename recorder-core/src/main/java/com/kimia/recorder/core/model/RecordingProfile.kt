package com.kimia.recorder.core.model

import kotlin.math.min

/** Video codecs supported by the pipeline. H.264 is the primary path. */
enum class VideoCodec(val mimeType: String, val label: String) {
    AVC("video/avc", "H.264"),
    HEVC("video/hevc", "H.265"),
}

enum class AudioMode {
    OFF,
    MICROPHONE,
    INTERNAL,

    /** Two separate AAC tracks in the MP4 (track 0 = microphone, track 1 = internal). */
    MIC_AND_INTERNAL,
}

/** User-facing resolution ceiling. DEVICE means "whatever the display is". */
enum class ResolutionPreset(val maxWidth: Int, val maxHeight: Int) {
    DEVICE(0, 0),
    P1080(1920, 1080),
    P720(1280, 720),
    P480(854, 480);

    companion object {
        fun fromName(name: String?): ResolutionPreset =
            values().firstOrNull { it.name == name } ?: DEVICE
    }
}

/**
 * A recording configuration: either one of the presets below or a manual
 * combination edited in Settings. Presets are *requests*; they are validated
 * against the selected hardware encoder and the actual display before use
 * (see EncoderDiscovery.validate). A preset the device cannot do is clamped
 * and the adjustment is reported to the user - never silently faked.
 */
data class RecordingProfile(
    val id: String,
    val name: String,
    val maxWidth: Int,
    val maxHeight: Int,
    val fps: Int,
    val bitrateBps: Int,
    val codec: VideoCodec = VideoCodec.AVC,
) {
    companion object {
        val PERFORMANCE = RecordingProfile("performance", "Performance", 1280, 720, 60, 8_000_000)
        val BALANCED = RecordingProfile("balanced", "Balanced", 1920, 1080, 30, 8_000_000)
        val GAMING = RecordingProfile("gaming", "Gaming", 1920, 1080, 60, 16_000_000)
        val QUALITY = RecordingProfile("quality", "Quality", 1920, 1080, 60, 24_000_000)

        val PRESETS: List<RecordingProfile> = listOf(PERFORMANCE, BALANCED, GAMING, QUALITY)

        fun byId(id: String?): RecordingProfile =
            PRESETS.firstOrNull { it.id == id } ?: PERFORMANCE
    }
}

/** The configuration actually used for a segment, after all clamping. */
data class EffectiveRecordingConfig(
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrateBps: Int,
    val codec: VideoCodec,
    val audioMode: AudioMode,
    val encoderName: String?,
    /** Human-readable notes about every clamp applied (empty when none). */
    val adjustments: List<String>,
    /** The requested profile/settings this config was derived from. */
    val profile: RecordingProfile,
) {
    val summary: String
        get() = "$width×$height @ ${fps}fps • ${bitrateBps / 1_000_000} Mbps • ${codec.label}"

    val resolutionLabel: String get() = "$width×$height"
}

object CaptureSizing {

    /** H.264/H.265 require even dimensions. */
    fun even(value: Int): Int = (value / 2 * 2).coerceAtLeast(2)

    /**
     * Compute capture dimensions that fit inside the requested ceiling
     * (preset or DEVICE), preserving the display aspect ratio (no distortion,
     * no crop), never upscaling beyond the display, and optionally scaled
     * further by [scale] (used by the adaptive resolution ladder).
     *
     * The ceiling is applied to the long/short edges independently so the
     * same preset behaves sensibly in portrait and landscape:
     *   display 2400×1080, ceiling 1280×720 -> 1280×576 (fits, keeps 20:9)
     *   display 1080×2400, ceiling 1920×1080 -> 864×1920 (long edge capped)
     */
    fun computeCaptureSize(
        displayWidth: Int,
        displayHeight: Int,
        maxWidth: Int,
        maxHeight: Int,
        scale: Double = 1.0,
    ): Pair<Int, Int> {
        require(displayWidth > 0 && displayHeight > 0) { "display size must be positive" }
        val boundedScale = if (maxWidth <= 0 || maxHeight <= 0) {
            1.0
        } else {
            val displayLong = maxOf(displayWidth, displayHeight).toDouble()
            val displayShort = minOf(displayWidth, displayHeight).toDouble()
            val presetLong = maxOf(maxWidth, maxHeight).toDouble()
            val presetShort = minOf(maxWidth, maxHeight).toDouble()
            min(presetLong / displayLong, presetShort / displayShort).coerceAtMost(1.0)
        }
        val factor = (boundedScale * scale).coerceIn(0.01, 1.0)
        return even((displayWidth * factor).toInt()) to even((displayHeight * factor).toInt())
    }
}
