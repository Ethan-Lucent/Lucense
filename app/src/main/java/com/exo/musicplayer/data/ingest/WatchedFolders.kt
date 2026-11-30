package com.exo.musicplayer.data.ingest

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.exo.musicplayer.util.AudioTypes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** A user-picked Storage Access Framework folder watched for new audio files. */
data class WatchedFolder(
    val uri: String,
    val label: String
)

data class WatchedScanSummary(
    val added: Int,
    val skipped: Int,
    val foldersScanned: Int
) {
    fun describe(): String = when {
        foldersScanned == 0 -> "No watched folders added."
        added == 0 -> "Scanned $foldersScanned folder(s) — library is up to date."
        else -> "Added $added new song(s) from $foldersScanned watched folder(s)."
    }
}

/**
 * Persists SAF tree URIs (`ACTION_OPEN_DOCUMENT_TREE`) in SharedPreferences and
 * incrementally imports newly added audio files without requiring full storage
 * permissions or any Room schema migration.
 */
class WatchedFolders(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _folders = MutableStateFlow(loadFolders())
    val folders: StateFlow<List<WatchedFolder>> = _folders.asStateFlow()

    fun addFolder(treeUri: Uri): Boolean {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val uriStr = treeUri.toString()
        val current = prefs.getStringSet(KEY_URIS, emptySet()).orEmpty().toMutableSet()
        val added = current.add(uriStr)
        prefs.edit().putStringSet(KEY_URIS, current).apply()
        _folders.value = loadFolders()
        return added
    }

    fun removeFolder(uriString: String) {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(uriString),
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val current = prefs.getStringSet(KEY_URIS, emptySet()).orEmpty().toMutableSet()
        current.remove(uriString)
        prefs.edit().putStringSet(KEY_URIS, current).apply()
        _folders.value = loadFolders()
    }

    suspend fun scanAll(importer: TrackImporter): WatchedScanSummary = withContext(Dispatchers.IO) {
        val uris = prefs.getStringSet(KEY_URIS, emptySet()).orEmpty().toList()
        if (uris.isEmpty()) return@withContext WatchedScanSummary(0, 0, 0)

        val seen = prefs.getStringSet(KEY_SEEN, emptySet()).orEmpty().toMutableSet()
        var added = 0
        var skipped = 0
        var scanned = 0

        for (raw in uris) {
            val treeUri = runCatching { Uri.parse(raw) }.getOrNull() ?: continue
            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: continue
            scanned++
            val audioDocs = mutableListOf<Pair<Uri, String?>>()
            collectAudioDocs(treeUri, rootDocId, depth = 0, out = audioDocs)

            for ((docUri, mime) in audioDocs) {
                val key = docUri.toString()
                if (key in seen) {
                    skipped++
                    continue
                }
                when (importer.import(docUri, sourceApp = "watched-folder", mimeHint = mime, respectExclusions = true)) {
                    is ImportResult.Imported -> {
                        added++
                        seen.add(key)
                    }
                    is ImportResult.Duplicate, is ImportResult.SkippedExcluded -> {
                        skipped++
                        seen.add(key)
                    }
                    is ImportResult.Rejected -> {
                        skipped++
                        seen.add(key)
                    }
                    is ImportResult.Failed -> {
                        skipped++
                    }
                }
            }
        }

        prefs.edit().putStringSet(KEY_SEEN, seen).apply()
        WatchedScanSummary(added, skipped, scanned)
    }

    private fun collectAudioDocs(
        treeUri: Uri,
        parentDocId: String,
        depth: Int,
        out: MutableList<Pair<Uri, String?>>
    ) {
        if (depth > MAX_DEPTH || out.size >= MAX_FILES_PER_SCAN) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext() && out.size < MAX_FILES_PER_SCAN) {
                    val docId = if (idCol >= 0) cursor.getString(idCol) else continue
                    val name = if (nameCol >= 0) cursor.getString(nameCol) else null
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        collectAudioDocs(treeUri, docId, depth + 1, out)
                    } else if (AudioTypes.isProbablyAudio(mime, name)) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        out.add(docUri to mime)
                    }
                }
            }
        }
    }

    private fun loadFolders(): List<WatchedFolder> {
        val uris = prefs.getStringSet(KEY_URIS, emptySet()).orEmpty().sorted()
        return uris.map { uriStr ->
            val label = runCatching {
                val docId = DocumentsContract.getTreeDocumentId(Uri.parse(uriStr))
                docId.substringAfter(':', docId).ifBlank { docId }
            }.getOrDefault(uriStr)
            WatchedFolder(uri = uriStr, label = label)
        }
    }

    private companion object {
        const val PREFS_NAME = "watched_folders"
        const val KEY_URIS = "tree_uris"
        const val KEY_SEEN = "seen_doc_uris"
        const val MAX_DEPTH = 5
        const val MAX_FILES_PER_SCAN = 2_000
    }
}
