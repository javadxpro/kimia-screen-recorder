package com.kimia.recorder.ui

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.kimia.recorder.core.storage.RecordingStorage

/** One file in the recordings library (Movies/KIMIA via MediaStore). */
data class RecordingItem(
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val durationMs: Long,
)

/**
 * Reads/deletes our own recordings from MediaStore. Own files are accessible
 * and deletable without any storage permission (scoped storage).
 */
object RecordingsRepository {

    fun load(context: Context): List<RecordingItem> {
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DURATION,
        )
        val selection = "${MediaStore.Video.Media.RELATIVE_PATH} = ?"
        val selectionArgs = arrayOf(RecordingStorage.MOVIES_DIR)
        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"
        val out = mutableListOf<RecordingItem>()
        try {
            context.contentResolver.query(collection, projection, selection, selectionArgs, sortOrder)
                ?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.Video.Media._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                    val dateCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
                    val durationCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                    while (cursor.moveToNext()) {
                        if (idCol < 0) continue
                        val id = cursor.getLong(idCol)
                        out += RecordingItem(
                            uri = ContentUris.withAppendedId(collection, id),
                            name = if (nameCol >= 0) cursor.getString(nameCol) ?: "KIMIA_$id.mp4" else "KIMIA_$id.mp4",
                            sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L,
                            dateAddedSec = if (dateCol >= 0) cursor.getLong(dateCol) else 0L,
                            durationMs = if (durationCol >= 0) cursor.getLong(durationCol) else 0L,
                        )
                    }
                }
        } catch (e: Exception) {
            // MediaStore unavailable: library shows as empty rather than crashing.
        }
        return out
    }

    fun delete(context: Context, item: RecordingItem): Boolean {
        return try {
            context.contentResolver.delete(item.uri, null, null) > 0
        } catch (e: Exception) {
            false
        }
    }
}
