package com.kimia.recorder.core.muxer

/**
 * Extracts SPS/PPS NAL units from an H.264 Annex-B codec-config sample.
 *
 * Why this exists: some encoders (notably Codec2-based hardware encoders on
 * recent Android) do NOT put `csd-0`/`csd-1` into the output `MediaFormat`;
 * the SPS/PPS only arrive in the first `BUFFER_FLAG_CODEC_CONFIG` output
 * buffer. If the muxer track is built from a format without them, the MP4
 * gets an empty `avcC` record: lenient players (Google Photos/ExoPlayer)
 * still play it, strict players (several OEM galleries, some VLC builds)
 * refuse. The fix is to inject the extracted SPS/PPS into the track format
 * before `addTrack`.
 *
 * Pure byte work (no Android types) so it is unit-testable on the JVM.
 */
internal object AnnexBConfig {

    /**
     * Returns (SPS, PPS) payloads without start codes, or null if either is
     * absent. SEI and other NAL types in the config sample are ignored.
     * Emulation-prevention sequences (`00 00 03`) inside payloads are not
     * mistaken for start codes because the scan requires a literal
     * `00 00 01` (optionally preceded by one more zero byte).
     */
    fun extractAvcSpsPps(config: ByteArray): Pair<ByteArray, ByteArray>? {
        val nals = splitNals(config)
        val sps = nals.firstOrNull { it.isNotEmpty() && (it[0].toInt() and 0x1F) == 7 } ?: return null
        val pps = nals.firstOrNull { it.isNotEmpty() && (it[0].toInt() and 0x1F) == 8 } ?: return null
        return sps to pps
    }

    /** Splits an Annex-B stream into NAL payloads (start codes stripped). */
    fun splitNals(data: ByteArray): List<ByteArray> {
        // Locate start codes: positions of the 00 00 01 core, extended back
        // by one byte when it is the 4-byte form 00 00 00 01.
        val starts = ArrayList<Pair<Int, Int>>() // (startCodeIndex, headerLength)
        var i = 0
        while (i + 2 < data.size) {
            if (data[i] == 0.toByte() && data[i + 1] == 0.toByte() && data[i + 2] == 1.toByte()) {
                val idx = if (i > 0 && data[i - 1] == 0.toByte() &&
                    (starts.lastOrNull()?.let { it.first + it.second != i } ?: true)
                ) {
                    i - 1
                } else {
                    i
                }
                starts += idx to (i + 3 - idx)
                i += 3
            } else {
                i++
            }
        }
        if (starts.isEmpty()) return emptyList()
        val out = ArrayList<ByteArray>(starts.size)
        for (k in starts.indices) {
            val (startIdx, headerLen) = starts[k]
            val payloadStart = startIdx + headerLen
            val end = if (k + 1 < starts.size) starts[k + 1].first else data.size
            if (end > payloadStart) {
                out += data.copyOfRange(payloadStart, end)
            }
        }
        return out
    }
}
