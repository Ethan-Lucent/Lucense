package com.exo.musicplayer.data.sync

import android.os.Build
import androidx.room.withTransaction
import com.exo.musicplayer.data.db.MusicDatabase
import com.exo.musicplayer.data.db.Playlist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Bidirectional LAN sync client for Lucense Android.
 *
 * Exports this phone's favourites, ratings, play counts, and playlists to
 * Lucense Desktop over local Wi-Fi, and additively merges Desktop's changes
 * back into Room in one transaction (never deleting local data).
 */
class LanSyncClient(private val db: MusicDatabase) {

    data class SyncSummary(
        val favouritesAdded: Int,
        val ratingsUpdated: Int,
        val playlistsAdded: Int,
        val matchedTracks: Int
    ) {
        fun describe(): String =
            "Synced with PC: $matchedTracks tracks matched · +$favouritesAdded favourites, +$ratingsUpdated ratings, +$playlistsAdded playlists."
    }

    suspend fun syncWithPc(address: String, pin: String): Result<SyncSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAddr = address.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
            require(cleanAddr.contains(':')) { "Enter PC address as IP:port (for example 192.168.1.42:54321)." }
            val cleanPin = pin.trim()
            require(cleanPin.length == 6) { "Enter the 6-digit PIN shown on Lucense Desktop." }

            val outgoing = exportSnapshot()
            val url = URL("http://$cleanAddr${LanSyncProtocol.PATH_SYNC}")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8_000
                readTimeout = 15_000
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty(LanSyncProtocol.HEADER_PIN, cleanPin)
            }
            val response = try {
                conn.outputStream.use { it.write(outgoing.toJson().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) error(body.ifBlank { "Sync failed (HTTP $code)" })
                body
            } finally {
                conn.disconnect()
            }

            val incoming = LanSyncSnapshot.fromJson(response)
                ?: error("PC returned an unreadable sync payload.")
            mergeIncoming(incoming)
        }
    }

    private suspend fun exportSnapshot(): LanSyncSnapshot {
        val tracks = db.trackDao().allOnce()
        val listened = db.playEventDao().observeListenTotals().first().associateBy { it.trackId }
        val trackMetas = tracks.map { t ->
            SyncTrackMeta(
                artist = t.artist.orEmpty(),
                title = t.title,
                favorite = t.isFavorite,
                rating = t.rating,
                playCount = t.playCount,
                listenedMs = listened[t.id]?.totalMs ?: 0L
            )
        }
        val playlists = db.playlistDao().observeSummaries().first().map { p ->
            val items = db.playlistDao().tracksOnce(p.id).map { t ->
                SyncTrackKey(t.artist.orEmpty(), t.title)
            }
            SyncPlaylist(p.name, items)
        }
        return LanSyncSnapshot(
            deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            tracks = trackMetas,
            playlists = playlists
        )
    }

    private suspend fun mergeIncoming(incoming: LanSyncSnapshot): SyncSummary {
        val tracks = db.trackDao().allOnce()
        val byKey = tracks.groupBy { LanSyncProtocol.normalizeKey(it.artist, it.title) }
        val existingByName = db.playlistDao().observeSummaries().first()
            .associateBy { it.name.trim().lowercase() }

        var favsAdded = 0
        var ratingsUpdated = 0
        var playlistsAdded = 0
        var matched = 0

        db.withTransaction {
            for (meta in incoming.tracks) {
                val local = byKey[meta.normalized]?.firstOrNull() ?: continue
                matched++
                if (meta.favorite && !local.isFavorite) {
                    db.trackDao().setFavorite(local.id, true)
                    favsAdded++
                }
                if (meta.rating > 0 && local.rating == 0) {
                    db.trackDao().setRating(local.id, meta.rating.coerceIn(1, 5))
                    ratingsUpdated++
                }
            }
            for (pl in incoming.playlists) {
                val cleanName = pl.name.trim()
                if (cleanName.isEmpty()) continue
                val ids = pl.tracks.mapNotNull { byKey[it.normalized]?.firstOrNull()?.id }.distinct()
                if (ids.isEmpty()) continue
                val existing = existingByName[cleanName.lowercase()]
                if (existing == null) {
                    val id = db.playlistDao().insertPlaylist(Playlist(name = cleanName))
                    db.playlistDao().appendTracks(id, ids)
                    playlistsAdded++
                } else {
                    val currentIds = db.playlistDao().tracksOnce(existing.id).map { it.id }.toSet()
                    val missing = ids.filter { it !in currentIds }
                    if (missing.isNotEmpty()) {
                        db.playlistDao().appendTracks(existing.id, missing)
                        playlistsAdded++
                    }
                }
            }
        }
        return SyncSummary(favsAdded, ratingsUpdated, playlistsAdded, matched)
    }
}
