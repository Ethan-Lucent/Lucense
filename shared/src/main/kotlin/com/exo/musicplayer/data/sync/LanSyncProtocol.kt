package com.exo.musicplayer.data.sync

import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

data class SyncTrackKey(
    val artist: String,
    val title: String
) {
    val normalized: String get() = LanSyncProtocol.normalizeKey(artist, title)
}

data class SyncTrackMeta(
    val artist: String,
    val title: String,
    val favorite: Boolean = false,
    val rating: Int = 0,
    val playCount: Int = 0,
    val listenedMs: Long = 0L
) {
    val normalized: String get() = LanSyncProtocol.normalizeKey(artist, title)
}

data class SyncPlaylist(
    val name: String,
    val tracks: List<SyncTrackKey>
)

data class LanSyncSnapshot(
    val deviceName: String,
    val takenAtMs: Long = System.currentTimeMillis(),
    val tracks: List<SyncTrackMeta> = emptyList(),
    val playlists: List<SyncPlaylist> = emptyList()
) {
    fun toJson(): String {
        val tracksArr = JSONArray()
        for (t in tracks) {
            tracksArr.put(
                JSONObject()
                    .put("artist", t.artist)
                    .put("title", t.title)
                    .put("favorite", t.favorite)
                    .put("rating", t.rating)
                    .put("playCount", t.playCount)
                    .put("listenedMs", t.listenedMs)
            )
        }
        val listsArr = JSONArray()
        for (pl in playlists) {
            val items = JSONArray()
            for (k in pl.tracks) {
                items.put(JSONObject().put("artist", k.artist).put("title", k.title))
            }
            listsArr.put(JSONObject().put("name", pl.name).put("tracks", items))
        }
        return JSONObject()
            .put("version", LanSyncProtocol.VERSION)
            .put("deviceName", deviceName)
            .put("takenAtMs", takenAtMs)
            .put("tracks", tracksArr)
            .put("playlists", listsArr)
            .toString()
    }

    companion object {
        fun fromJson(raw: String): LanSyncSnapshot? = runCatching {
            val root = JSONObject(raw)
            val tracks = mutableListOf<SyncTrackMeta>()
            val tArr = root.optJSONArray("tracks") ?: JSONArray()
            for (i in 0 until tArr.length()) {
                val obj = tArr.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                if (title.isEmpty()) continue
                tracks.add(
                    SyncTrackMeta(
                        artist = obj.optString("artist").trim(),
                        title = title,
                        favorite = obj.optBoolean("favorite", false),
                        rating = obj.optInt("rating", 0).coerceIn(0, 5),
                        playCount = obj.optInt("playCount", 0).coerceAtLeast(0),
                        listenedMs = obj.optLong("listenedMs", 0L).coerceAtLeast(0L)
                    )
                )
            }
            val playlists = mutableListOf<SyncPlaylist>()
            val pArr = root.optJSONArray("playlists") ?: JSONArray()
            for (i in 0 until pArr.length()) {
                val obj = pArr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                if (name.isEmpty()) continue
                val items = mutableListOf<SyncTrackKey>()
                val itemsArr = obj.optJSONArray("tracks") ?: JSONArray()
                for (j in 0 until itemsArr.length()) {
                    val item = itemsArr.optJSONObject(j) ?: continue
                    val title = item.optString("title").trim()
                    if (title.isNotEmpty()) {
                        items.add(SyncTrackKey(item.optString("artist").trim(), title))
                    }
                }
                playlists.add(SyncPlaylist(name, items))
            }
            LanSyncSnapshot(
                deviceName = root.optString("deviceName", "Lucense"),
                takenAtMs = root.optLong("takenAtMs", System.currentTimeMillis()),
                tracks = tracks,
                playlists = playlists
            )
        }.getOrNull()
    }
}

object LanSyncProtocol {
    const val VERSION = 1
    const val HEADER_PIN = "X-Lucense-Pin"
    const val PATH_SYNC = "/lucense/sync"

    fun normalizeKey(artist: String?, title: String): String {
        val a = artist.orEmpty().trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        val t = title.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        return "$a\u0000$t"
    }
}
