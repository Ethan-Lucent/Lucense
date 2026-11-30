package com.exo.musicplayer.data.ingest

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import com.exo.musicplayer.util.AudioTypes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Discovers audio files stored in the user's Downloads folder and device
 * storage using [MediaStore], gated by the OS audio/storage runtime permission.
 *
 * Android 11+ blocks `ACTION_OPEN_DOCUMENT_TREE` from picking the system root
 * `Download` directory directly. Requesting `READ_MEDIA_AUDIO` (Android 13+) or
 * `READ_EXTERNAL_STORAGE` (Android 7–12) restores one-tap scanning of `Download/`
 * and shared audio folders.
 */
object DeviceAudioScanner {

    private const val TAG = "DeviceAudioScanner"
    private const val MAX_FILES = 5000
    private val scanMutex = Mutex()

    data class ScanSummary(
        val permissionMissing: Boolean = false,
        val scanned: Int = 0,
        val added: Int = 0,
        val duplicates: Int = 0,
        val failed: Int = 0
    ) {
        fun describe(downloadsOnly: Boolean): String {
            if (permissionMissing) return "Storage permission is needed to access Downloads."
            if (scanned == 0) {
                return if (downloadsOnly) "No audio files found in Downloads." else "No audio files found on device."
            }
            return buildString {
                append(if (added == 1) "Added 1 song" else "Added $added songs")
                if (duplicates > 0) append(", $duplicates already in library")
                if (failed > 0) append(", $failed skipped")
            }
        }
    }

    fun requiredPermission(): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    fun hasAudioPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, requiredPermission()) == PackageManager.PERMISSION_GRANTED

    suspend fun findAudio(context: Context, downloadsOnly: Boolean): List<FolderScanner.Found> =
        withContext(Dispatchers.IO) {
            if (!hasAudioPermission(context)) return@withContext emptyList()
            val found = LinkedHashMap<String, FolderScanner.Found>()
            queryUri(context, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, downloadsOnly, found)
            if (downloadsOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && found.size < MAX_FILES) {
                queryUri(context, MediaStore.Downloads.EXTERNAL_CONTENT_URI, filterDownloads = false, out = found)
            }
            found.values.toList()
        }

    suspend fun scanAndImport(
        context: Context,
        importer: TrackImporter,
        downloadsOnly: Boolean,
        sourceApp: String = if (downloadsOnly) "Downloads" else "Device storage"
    ): ScanSummary = scanMutex.withLock {
        if (!hasAudioPermission(context)) return ScanSummary(permissionMissing = true)
        val items = findAudio(context, downloadsOnly)
        var added = 0
        var duplicates = 0
        var failed = 0
        for (item in items) {
            when (importer.import(item.uri, sourceApp = sourceApp, respectExclusions = true)) {
                is ImportResult.Imported -> added++
                is ImportResult.Duplicate, is ImportResult.SkippedExcluded -> duplicates++
                else -> failed++
            }
        }
        ScanSummary(
            permissionMissing = false,
            scanned = items.size,
            added = added,
            duplicates = duplicates,
            failed = failed
        )
    }

    private fun queryUri(
        context: Context,
        collectionUri: Uri,
        filterDownloads: Boolean,
        out: MutableMap<String, FolderScanner.Found>
    ) {
        val resolver = context.contentResolver
        val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.MediaColumns.RELATIVE_PATH
        } else {
            @Suppress("DEPRECATION")
            MediaStore.MediaColumns.DATA
        }
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            pathCol
        )
        try {
            resolver.query(
                collectionUri,
                projection,
                null,
                null,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val pathIdx = cursor.getColumnIndex(pathCol)
                if (idIdx < 0) return@use
                while (cursor.moveToNext()) {
                    if (out.size >= MAX_FILES) break
                    val id = cursor.getLong(idIdx)
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    val relPath = if (pathIdx >= 0) cursor.getString(pathIdx).orEmpty() else ""

                    if (".lucense-share" in relPath || "/Android/data/${context.packageName}/" in relPath) continue
                    if (filterDownloads && !isInDownloads(relPath)) continue
                    if (!AudioTypes.isProbablyAudio(mime, name)) continue

                    val itemUri = ContentUris.withAppendedId(collectionUri, id)
                    val key = "${name.lowercase()}|${relPath.lowercase()}"
                    if (!out.containsKey(key)) {
                        out[key] = FolderScanner.Found(itemUri, name.ifBlank { "Track $id" })
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "MediaStore query failed for $collectionUri", t)
        }
    }

    private fun isInDownloads(path: String): Boolean {
        val lower = path.lowercase()
        return lower == "download" ||
            lower == "download/" ||
            lower.startsWith("download/") ||
            lower.startsWith("downloads/") ||
            "/download/" in lower ||
            "/downloads/" in lower
    }
}
