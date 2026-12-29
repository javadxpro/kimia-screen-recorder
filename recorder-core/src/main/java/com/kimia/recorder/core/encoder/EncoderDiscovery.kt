package com.kimia.recorder.core.encoder

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import com.kimia.recorder.core.model.CaptureSizing
import com.kimia.recorder.core.model.VideoCodec

/**
 * One hardware/software video encoder as reported by the device, reduced to
 * the capabilities KIMIA actually depends on.
 */
data class EncoderCandidate(
    val name: String,
    val mimeType: String,
    /** True for GPU/DSP-backed encoders. Software fallbacks are ranked last. */
    val hardwareAccelerated: Boolean,
    /** True when the encoder accepts a Surface input (zero-copy frame delivery). */
    val surfaceInput: Boolean,
    val maxWidth: Int,
    val maxHeight: Int,
    val bitRateMinBps: Int,
    val bitRateMaxBps: Int,
    val frameRateMax: Double,
    /** Raw "profile/level" ints as reported (label mapping is OEM-specific). */
    val profileLevels: List<String>,
)

/** Result of clamping a requested configuration to an encoder's capabilities. */
data class EncoderValidation(
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrateBps: Int,
    /** True when Surface input is available (required for the zero-copy path). */
    val surfaceInputAvailable: Boolean,
    val adjustments: List<String>,
)

/**
 * Hardware encoder discovery and capability validation.
 *
 * Selection policy (Performance First): hardware encoders that accept
 * Surface input always win; among those, Qualcomm's `c2.qti.*` / `omx.qti.*`
 * encoders (the POCO X3 Pro's Adreno/Snapdragon media path) are preferred.
 * A software encoder is only ever selected if no hardware Surface encoder
 * exists, and the UI reports that loudly - software encoding during gaming
 * would burn CPU the game needs.
 */
object EncoderDiscovery {

    fun discover(mimeType: String): List<EncoderCandidate> {
        val codecList = MediaCodecList(MediaCodecList.ALL_CODECS)
        val out = mutableListOf<EncoderCandidate>()
        for (info in codecList.codecInfos) {
            if (!info.isEncoder) continue
            if (info.supportedTypes.none { it.equals(mimeType, ignoreCase = true) }) continue
            val caps = try {
                info.getCapabilitiesForType(mimeType)
            } catch (e: Exception) {
                continue
            }
            val videoCaps = caps.videoCapabilities
            out += EncoderCandidate(
                name = info.name,
                mimeType = mimeType,
                hardwareAccelerated = isHardwareAccelerated(info),
                surfaceInput = caps.colorFormats.contains(
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
                ),
                maxWidth = videoCaps?.supportedWidths?.upper ?: 0,
                maxHeight = videoCaps?.supportedHeights?.upper ?: 0,
                bitRateMinBps = videoCaps?.bitrateRange?.lower ?: 0,
                bitRateMaxBps = videoCaps?.bitrateRange?.upper ?: 0,
                frameRateMax = (videoCaps?.supportedFrameRates?.upper ?: 0).toDouble(),
                profileLevels = caps.profileLevels.map { "p${it.profile}/l${it.level}" },
            )
        }
        return out.sortedWith(
            compareByDescending<EncoderCandidate> { if (it.hardwareAccelerated) 1 else 0 }
                .thenByDescending { it.surfaceInput }
                .thenByDescending { preferenceScore(it.name) },
        )
    }

    fun discover(codec: VideoCodec): List<EncoderCandidate> = discover(codec.mimeType)

    /** Best encoder for [codec], preferring hardware Surface-input encoders. */
    fun select(codec: VideoCodec): EncoderCandidate? {
        val all = discover(codec)
        return all.firstOrNull { it.surfaceInput } ?: all.firstOrNull()
    }

    /**
     * Clamp a requested configuration to [candidate]'s reported limits.
     * Every clamp is recorded in [EncoderValidation.adjustments] so the UI
     * can tell the user exactly what changed and why.
     */
    fun validate(
        candidate: EncoderCandidate,
        requestedWidth: Int,
        requestedHeight: Int,
        requestedFps: Int,
        requestedBitrateBps: Int,
    ): EncoderValidation {
        val adjustments = mutableListOf<String>()
        var width = CaptureSizing.even(requestedWidth)
        var height = CaptureSizing.even(requestedHeight)
        var fps = requestedFps
        var bitrate = requestedBitrateBps

        if (candidate.maxWidth > 0 && width > candidate.maxWidth) {
            adjustments += "Width $width exceeded encoder max ${candidate.maxWidth}; clamped"
            width = CaptureSizing.even(candidate.maxWidth)
        }
        if (candidate.maxHeight > 0 && height > candidate.maxHeight) {
            adjustments += "Height $height exceeded encoder max ${candidate.maxHeight}; clamped"
            height = CaptureSizing.even(candidate.maxHeight)
        }
        if (candidate.frameRateMax > 0.0 && fps > candidate.frameRateMax.toInt()) {
            adjustments += "FPS $fps exceeded encoder max ${candidate.frameRateMax.toInt()}; clamped"
            fps = candidate.frameRateMax.toInt().coerceAtLeast(1)
        }
        if (candidate.bitRateMaxBps > 0 && bitrate > candidate.bitRateMaxBps) {
            adjustments += "Bitrate $bitrate exceeded encoder max ${candidate.bitRateMaxBps}; clamped"
            bitrate = candidate.bitRateMaxBps
        }
        if (candidate.bitRateMinBps > 0 && bitrate < candidate.bitRateMinBps) {
            adjustments += "Bitrate $bitrate below encoder min ${candidate.bitRateMinBps}; raised"
            bitrate = candidate.bitRateMinBps
        }
        if (!candidate.surfaceInput) {
            adjustments += "WARNING: encoder has no Surface input; frames would need CPU copying"
        }
        if (!candidate.hardwareAccelerated) {
            adjustments += "WARNING: software encoder selected (no hardware encoder found)"
        }
        return EncoderValidation(
            width = width,
            height = height,
            fps = fps,
            bitrateBps = bitrate,
            surfaceInputAvailable = candidate.surfaceInput,
            adjustments = adjustments,
        )
    }

    private fun preferenceScore(name: String): Int = when {
        name.contains("qti", ignoreCase = true) -> 3       // Qualcomm (POCO X3 Pro)
        name.startsWith("c2.", ignoreCase = true) -> 2     // Codec2 vendor/OS ports
        name.startsWith("omx.", ignoreCase = true) -> 1
        else -> 0
    }

    private fun isHardwareAccelerated(info: MediaCodecInfo): Boolean {
        // isHardwareAccelerated() exists on MediaCodecInfo since API 29.
        return if (Build.VERSION.SDK_INT >= 29) {
            info.isHardwareAccelerated
        } else {
            isSoftwareByName(info.name)
        }
    }

    fun isSoftwareByName(name: String): Boolean {
        val n = name.lowercase()
        return n.contains("google") || n.startsWith("c2.android") || n.contains("software")
    }
}
