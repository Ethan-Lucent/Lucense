package com.exo.musicplayer.data.ingest

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import com.exo.musicplayer.data.db.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/** External storage URIs located for a set of Lucense tracks prior to file deletion. */
data class ExternalDeleteTargets(
    val mediaStoreUris: List<Uri>,
    val safDocumentUris: List<Uri>
) {
    val isEmpty: Boolean get() = mediaStoreUris.isEmpty() && safDocumentUris.isEmpty()
}

/**
 * Remembers two lightweight pieces of bookkeeping in SharedPreferences (no Room
 * schema migration needed):
 *  1. Which tracks the user removed from Lucense with "don't re-add on scan"
 *     (keyed by SHA-256 content hash and source URI).
 *  2. The original external `content://` URI each imported track came from, so
 *     "Delete from device files" can remove the original file in Downloads or a
 *     watched folder cleanly via Android's MediaStore / SAF APIs.
 */
class RemovedTracksStore(private val context: Context) {

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    @Synchronized
    fun recordSourceUri(contentHash: String, uri: Uri) {
        if (contentHash.isBlank() || uri.scheme != ContentResolver.SCHEME_CONTENT) return
        // Only remember persistent MediaStore or SAF document URIs, not transient share URIs.
        val str = uri.toString()
        if (!isMediaStoreUri(uri) && !isSafDocumentUri(uri)) return
        prefs.edit().putString(KEY_SRC_PREFIX + contentHash, str).apply()
    }

    @Synchronized
    fun sourceUriFor(contentHash: String): Uri? {
        if (contentHash.isBlank()) return null
        val raw = prefs.getString(KEY_SRC_PREFIX + contentHash, null) ?: return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    @Synchronized
    fun forgetSourceUri(contentHash: String) {
        if (contentHash.isBlank()) return
        prefs.edit().remove(KEY_SRC_PREFIX + contentHash).apply()
    }

    @Synchronized
    fun exclude(track: Track) {
        val hashes = prefs.getStringSet(KEY_EXCLUDED_HASHES, emptySet()).orEmpty().toMutableSet()
        hashes.add(track.contentHash)

        val uris = prefs.getStringSet(KEY_EXCLUDED_URIS, emptySet()).orEmpty().toMutableSet()
        sourceUriFor(track.contentHash)?.toString()?.let { uris.add(it) }

        prefs.edit()
            .putStringSet(KEY_EXCLUDED_HASHES, hashes)
            .putStringSet(KEY_EXCLUDED_URIS, uris)
            .apply()
    }

    @Synchronized
    fun unexclude(contentHash: String, uri: Uri? = null) {
        val hashes = prefs.getStringSet(KEY_EXCLUDED_HASHES, emptySet()).orEmpty()
        val uris = prefs.getStringSet(KEY_EXCLUDED_URIS, emptySet()).orEmpty()
        val uriStr = uri?.toString()
        val removeHash = contentHash in hashes
        val removeUri = uriStr != null && uriStr in uris
        if (!removeHash && !removeUri) return

        val editor = prefs.edit()
        if (removeHash) {
            editor.putStringSet(KEY_EXCLUDED_HASHES, hashes.toMutableSet().apply { remove(contentHash) })
        }
        if (removeUri) {
            editor.putStringSet(KEY_EXCLUDED_URIS, uris.toMutableSet().apply { remove(uriStr) })
        }
        editor.apply()
    }

    @Synchronized
    fun isExcludedHash(contentHash: String): Boolean {
        if (contentHash.isBlank()) return false
        return contentHash in prefs.getStringSet(KEY_EXCLUDED_HASHES, emptySet()).orEmpty()
    }

    @Synchronized
    fun isExcludedUri(uri: Uri): Boolean {
        return uri.toString() in prefs.getStringSet(KEY_EXCLUDED_URIS, emptySet()).orEmpty()
    }

    /**
     * Resolves any external MediaStore or SAF document URIs backing [tracks].
     *
     * Uses the stored source URI when present, and falls back to verifying
     * MediaStore candidates by `(DISPLAY_NAME, SIZE)` + SHA-256 content hash so
     * tracks imported prior to this update can still be safely deleted from
     * Downloads / storage without risking an unrelated file.
     */
    suspend fun resolveExternalUrisForDelete(tracks: List<Track>): ExternalDeleteTargets =
        withContext(Dispatchers.IO) {
            val mediaUris = LinkedHashSet<Uri>()
            val safUris = LinkedHashSet<Uri>()

            for (track in tracks) {
                val stored = sourceUriFor(track.contentHash)
                if (stored != null && uriExists(stored)) {
                    if (isMediaStoreUri(stored)) mediaUris.add(stored)
                    else if (isSafDocumentUri(stored)) safUris.add(stored)
                    continue
                }
                // Fallback for songs scanned before source URIs were tracked.
                if (DeviceAudioScanner.hasAudioPermission(context)) {
                    findMatchingMediaStoreUri(track)?.let { mediaUris.add(it) }
                }
            }

            ExternalDeleteTargets(
                mediaStoreUris = mediaUris.toList(),
                safDocumentUris = safUris.toList()
            )
        }

    /** Deletes SAF document URIs (and pre-API-30 MediaStore URIs directly where allowed). */
    suspend fun deleteSafDocuments(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        var deleted = 0
        for (uri in uris) {
            val ok = runCatching {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            }.getOrDefault(false)
            if (ok) deleted++
        }
        deleted
    }

    private fun uriExists(uri: Uri): Boolean = runCatching {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use {
            it.moveToFirst()
        } ?: false
    }.getOrDefault(false)

    private fun findMatchingMediaStoreUri(track: Track): Uri? {
        val originalName = track.originalName?.takeIf { it.isNotBlank() } ?: return null
        val expectedSize = track.sizeBytes
        val collections = buildList {
            add(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Downloads.EXTERNAL_CONTENT_URI)
            }
        }
        val selection = if (expectedSize > 0L) {
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.SIZE} = ?"
        } else {
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        }
        val args = if (expectedSize > 0L) {
            arrayOf(originalName, expectedSize.toString())
        } else {
            arrayOf(originalName)
        }
        for (collection in collections) {
            runCatching {
                context.contentResolver.query(
                    collection,
                    arrayOf(MediaStore.MediaColumns._ID),
                    selection,
                    args,
                    null
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                    if (idIdx < 0) return@use
                    while (cursor.moveToNext()) {
                        val uri = ContentUris.withAppendedId(collection, cursor.getLong(idIdx))
                        if (hashOf(uri) == track.contentHash) {
                            return uri
                        }
                    }
                }
            }.onFailure { Log.w(TAG, "MediaStore fallback lookup failed for $originalName", it) }
        }
        return null
    }

    private fun hashOf(uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                digest.update(buf, 0, read)
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    }.getOrNull()

    companion object {
        private const val TAG = "RemovedTracksStore"
        private const val PREFS_NAME = "removed_tracks"
        private const val KEY_EXCLUDED_HASHES = "excluded_hashes"
        private const val KEY_EXCLUDED_URIS = "excluded_uris"
        private const val KEY_SRC_PREFIX = "src_"

        fun isMediaStoreUri(uri: Uri): Boolean =
            uri.scheme == ContentResolver.SCHEME_CONTENT && uri.authority == MediaStore.AUTHORITY

        fun isSafDocumentUri(uri: Uri): Boolean =
            uri.scheme == ContentResolver.SCHEME_CONTENT &&
                uri.authority?.endsWith(".documents") == true
    }
}
