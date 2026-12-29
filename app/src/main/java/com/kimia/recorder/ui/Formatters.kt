package com.kimia.recorder.ui

import java.util.Locale

object Formatters {

    /** Microsecond elapsed -> "MM:SS" or "H:MM:SS". */
    fun elapsed(elapsedUs: Long): String {
        val totalSeconds = elapsedUs / 1_000_000L
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun mbps(bitrateBps: Int): String =
        String.format(Locale.US, "%.1f", bitrateBps / 1_000_000.0)

    fun fps(fps: Double): String = String.format(Locale.US, "%.0f", fps)

    fun storageMb(mb: Long): String = when {
        mb <= 0L -> "—"
        mb < 1024L -> "$mb MB"
        else -> String.format(Locale.US, "%.1f GB", mb / 1024.0)
    }

    fun fileMb(bytes: Long): String =
        String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)

    fun latencyMs(ms: Double): String =
        if (ms < 0.0) "—" else String.format(Locale.US, "%.1f ms", ms)

    fun percent(value: Double): String = String.format(Locale.US, "%.0f%%", value)

    fun memoryMb(mb: Double): String = String.format(Locale.US, "%.0f MB", mb)
}
