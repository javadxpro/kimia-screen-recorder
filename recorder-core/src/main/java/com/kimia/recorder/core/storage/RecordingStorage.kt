package com.kimia.recorder.core.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.MediaStore
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Where recordings go and how a finished file becomes visible.
 *
 * Primary path (API 29+): MediaStore with RELATIVE_PATH "Movies/KIMIA" and
 * IS_PENDING=1 while recording (so half-written files never appear in the
 * user's gallery), flipped to 0 only after the muxer finalized successfully.
 * A crashed/recording-killed file can be deleted from MediaStore cleanly.
 *
 * Fallback path (MediaStore insert unavailable): app-specific external files
 * dir Movies/KIMIA, which needs no permissions on modern Android.
 */
object RecordingStorage {

    const val MOVIES_DIR = "Movies/KIMIA"

    class Session internal constructor(
        private val context: Context,
        val displayName: String,
        private val uri: Uri?,
        private val file: File?,
        val fileDescriptor: FileDescriptor,
        private val fileStream: FileOutputStream?,
        // Retained for the whole session: the muxer writes through this fd,
        // and an unreferenced ParcelFileDescriptor is closed by its
        // finalizer during GC - mid-recording - which made every muxer
        // write fail and the recording get discarded as "invalid".
        private val parcelFd: ParcelFileDescriptor?,
    ) {
        /** MediaStore URI string for UI/deep-linking, null for fallback files. */
        val uriString: String? get() = uri?.toString()

        /** Absolute path when using the fallback file store, else null. */
        val filePath: String? get() = file?.absolutePath

        fun publish() {
            if (uri != null) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                try {
                    context.contentResolver.update(uri, values, null, null)
                } catch (e: Exception) {
                    // File still exists in Movies/KIMIA; pending flag is cosmetic here.
                }
            } else {
                try {
                    fileStream?.flush()
                } catch (e: Exception) {
                    // Nothing useful to do at finalize time.
                }
            }
        }

        /** Deletes the incomplete recording (failed/unwritable segment). */
        fun discard() {
            closeStream()
            try {
                if (uri != null) {
                    context.contentResolver.delete(uri, null, null)
                }
                file?.delete()
            } catch (e: Exception) {
                // Best effort cleanup.
            }
        }

        fun closeStream() {
            try {
                fileStream?.close()
            } catch (e: Exception) {
                // Already closed.
            }
            try {
                parcelFd?.close()
            } catch (e: Exception) {
                // Already closed.
            }
        }
    }

    fun newSession(context: Context, displayName: String): Session {
        // 1) MediaStore (visible in Gallery under Movies/KIMIA).
        try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, MOVIES_DIR)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                values,
            )
            if (uri != null) {
                val pfd = context.contentResolver.openFileDescriptor(uri, "w")
                if (pfd != null) {
                    return Session(context, displayName, uri, null, pfd.fileDescriptor, null, pfd)
                }
                context.contentResolver.delete(uri, null, null)
            }
        } catch (e: Exception) {
            // Fall through to the file fallback.
        }

        // 2) App-specific external storage (no permission needed, API 29+).
        val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: context.filesDir
        val dir = File(baseDir, "KIMIA").apply { mkdirs() }
        val file = File(dir, displayName)
        val stream = FileOutputStream(file)
        return Session(context, displayName, null, file, stream.fd, stream, null)
    }

    /** Available space where recordings are written, in MiB (0 if unknown). */
    fun freeSpaceMb(context: Context): Long {
        val path = (context.getExternalFilesDir(null) ?: context.filesDir).path
        return try {
            StatFs(path).availableBytes / (1024L * 1024L)
        } catch (e: Exception) {
            0L
        }
    }

    /** e.g. KIMIA_20261229_194512.mp4, or ..._seg2.mp4 for segment restarts. */
    fun displayName(segmentIndex: Int = 1): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val suffix = if (segmentIndex > 1) "_seg$segmentIndex" else ""
        return "KIMIA_${stamp}$suffix.mp4"
    }
}
