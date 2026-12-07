package com.exo.musicplayer.data.youtube

import org.json.JSONObject

/**
 * The yt-dlp side of YouTube search, minus the part that runs the binary.
 *
 * Both platforms already ship yt-dlp — Windows as a bundled exe, Android as the
 * Python binding — so it is the one backend that is always present and always
 * current. What differs is only how a process gets started, so that is left to
 * the caller and everything else lives here.
 *
 * `--flat-playlist` is what makes this usable interactively. Without it yt-dlp
 * resolves every hit in full, which means one player-JS extraction per result;
 * with it a search is a single request and the fields a list needs — title,
 * channel, duration, view count, description — come back anyway.
 *
 * The cost of flat mode is that upload dates and channel avatars are absent.
 * Those are left null rather than guessed at, and [PipedYouTubeBackend] fills
 * them in when it is reachable.
 */
object YtDlpFlatSearch {

    /** Arguments after the target, identical on both platforms. */
    val ARGUMENTS: List<String> = listOf(
        "--flat-playlist",
        "-J",              // one JSON object on stdout
        "--no-warnings",
        "--no-playlist",
        "--ignore-config"  // never pick up a user's ~/.config/yt-dlp
    )

    /**
     * Arguments for listing what a playlist link holds: the same flat document
     * as a search, but following the list rather than the one video.
     */
    val PLAYLIST_ARGUMENTS: List<String> = listOf(
        "--flat-playlist",
        "-J",
        "--no-warnings",
        "--yes-playlist",
        "--ignore-config"
    )

    /** What a playlist link turned out to hold. */
    data class Playlist(
        val title: String?,
        val songs: List<YouTubeVideo>,
        /** How many entries are private or deleted, and so can't be had at all. */
        val gone: Int,
        /** Nested album/tab playlists returned for artist/channel pages (e.g. YouTube Releases, Bandcamp albums). */
        val subPlaylists: List<String> = emptyList()
    )

    /** Parses a playlist's `-J` document (including nested channel/artist tabs). Null when it isn't one. */
    fun parsePlaylist(json: String, source: String = "yt-dlp"): Playlist? = runCatching {
        val document = JSONObject(json)
        val entries = document.optJSONArray("entries") ?: return null
        val songs = LinkedHashMap<String, YouTubeVideo>()
        val subPlaylists = LinkedHashSet<String>()
        var gone = 0

        val rawTop = (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
        val hasPrimaryTabs = rawTop.any { item ->
            item.optString("_type") == "playlist" &&
                isPreferredChannelTab(item.optString("title"))
        }

        fun collect(node: JSONObject, isTopLevel: Boolean) {
            val type = node.optString("_type")
            val nested = node.optJSONArray("entries")
            val entryTitle = node.optString("title")
            val entryUrl = node.optString("url").takeIf { it.startsWith("http") }
                ?: node.optString("webpage_url").takeIf { it.startsWith("http") }

            if (nested != null && (type == "playlist" || node.has("entries"))) {
                if (isTopLevel && hasPrimaryTabs && isSecondaryChannelTab(entryTitle)) return
                for (i in 0 until nested.length()) {
                    nested.optJSONObject(i)?.let { collect(it, isTopLevel = false) }
                }
                return
            }

            if (type == "playlist" ||
                (entryUrl != null && ("list=" in entryUrl || "/album/" in entryUrl || entryUrl.endsWith("/videos") || entryUrl.endsWith("/releases")))
            ) {
                if (!isTopLevel || !hasPrimaryTabs || !isSecondaryChannelTab(entryTitle)) {
                    entryUrl?.let { subPlaylists += it }
                }
                return
            }

            if (node.isNull("title") || entryTitle in PLACEHOLDERS) {
                gone++
                return
            }
            val video = toVideo(node, source) ?: return
            songs.putIfAbsent(video.id, video)
        }

        for (item in rawTop) {
            collect(item, isTopLevel = true)
        }

        Playlist(
            title = document.optString("title").takeIf { it.isNotBlank() },
            songs = songs.values.toList(),
            gone = gone,
            subPlaylists = subPlaylists.toList()
        )
    }.getOrNull()

    private fun isPreferredChannelTab(title: String): Boolean {
        val t = title.trim().lowercase()
        return t.endsWith("- videos") || t.endsWith("- releases") || t == "videos" || t == "releases"
    }

    private fun isSecondaryChannelTab(title: String): Boolean {
        val t = title.trim().lowercase()
        return t.endsWith("- shorts") || t.endsWith("- live") || t.endsWith("- streams") ||
            t == "shorts" || t == "live" || t == "streams" || t.endsWith("- community")
    }

    private val PLACEHOLDERS = setOf("[Private video]", "[Deleted video]", "")

    /**
     * YouTube's home page as the signed-in account sees it: what its
     * recommendations put there. Signed out it is empty - YouTube suggests
     * nothing to someone it doesn't know.
     */
    const val HOME_FEED = ":ytrec"

    /** Arguments for reading the home page, as far as its first [limit] suggestions. */
    fun feedArguments(limit: Int): List<String> = PLAYLIST_ARGUMENTS + listOf("--playlist-end", "$limit")

    /** A mix YouTube made: a list it keeps going, around a song or the account's taste. */
    data class Mix(val id: String, val title: String) {
        /**
         * Where it can be read. A mix has no playlist page of its own - YouTube
         * says "This playlist type is unviewable" - only a watch page of the song
         * it grew from, with the list beside it; the song is the id's last eleven
         * characters. YouTube Music's lists ("RDCLAK…") are ordinary playlists.
         */
        val url: String
            get() {
                val seed = id.takeLast(11)
                return if (!id.startsWith("RDCLAK") && id.length >= 13 && VIDEO_ID.matches(seed)) {
                    "https://www.youtube.com/watch?v=$seed&list=$id"
                } else {
                    "https://www.youtube.com/playlist?list=$id"
                }
            }
    }

    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

    /** How much of a mix is read: it never ends, so it is cut off. */
    const val MIX_LIMIT = 50

    /** What the home page suggested: videos and Shorts, and the mixes among them. */
    data class Feed(val videos: List<YouTubeVideo>, val mixes: List<Mix>)

    /**
     * Parses the home page's `-J` document. A video comes as a watch link, a
     * Short as a shorts link, a mix as a playlist whose id starts "RD"; other
     * playlists on the page are left out. Null when it isn't a feed at all.
     */
    fun parseFeed(json: String, source: String = "yt-dlp"): Feed? = runCatching {
        val entries = JSONObject(json).optJSONArray("entries") ?: return null
        val videos = ArrayList<YouTubeVideo>()
        val mixes = ArrayList<Mix>()
        for (index in 0 until entries.length()) {
            val entry = entries.optJSONObject(index) ?: continue
            val url = entry.optString("url")
            val id = entry.optString("id")
            if (entry.optString("ie_key") == "YoutubeTab" || "list=" in url) {
                val title = entry.optString("title").takeIf { it.isNotBlank() && !entry.isNull("title") }
                if (id.startsWith("RD") && title != null) mixes += Mix(id, title)
                continue
            }
            val video = toVideo(entry, source) ?: continue
            videos += if ("/shorts/" in url) video.copy(isShort = true) else video
        }
        Feed(videos.distinctBy { it.id }, mixes.distinctBy { it.id })
    }.getOrNull()

    /**
     * The search target. `ytsearchN:` is yt-dlp's own search scheme, so this
     * takes the same code path as any other URL it is handed.
     */
    fun target(query: String, limit: Int): String = "ytsearch$limit:${query.trim()}"

    /** Parses the `-J` document. Returns empty on anything unexpected. */
    fun parse(json: String, source: String = "yt-dlp"): List<YouTubeVideo> = runCatching {
        val entries = JSONObject(json).optJSONArray("entries") ?: return emptyList()
        (0 until entries.length()).mapNotNull { index ->
            entries.optJSONObject(index)?.let { toVideo(it, source) }
        }
    }.getOrDefault(emptyList())

    private fun toVideo(entry: JSONObject, source: String): YouTubeVideo? {
        val id = entry.optString("id").takeIf { it.isNotBlank() } ?: return null
        // A null title reads back as the word "null" on Android, which is not a title.
        val title = entry.optString("title").takeIf { it.isNotBlank() && !entry.isNull("title") } ?: return null

        // Live and upcoming entries are not songs, and a download of one either
        // never finishes or produces a fragment.
        val liveStatus = entry.optString("live_status")
        if (liveStatus == "is_live" || liveStatus == "is_upcoming") return null

        return YouTubeVideo(
            id = id,
            title = title,
            // "channel" is the display name; "uploader" is the same thing on
            // search results but survives on some other extractors.
            channel = entry.optString("channel").takeIf { it.isNotBlank() }
                ?: entry.optString("uploader").takeIf { it.isNotBlank() }
                ?: "Unknown channel",
            channelVerified = entry.optBoolean("channel_is_verified", false),
            channelAvatarUrl = null,
            viewCount = entry.optLong("view_count", -1L).takeIf { it >= 0 },
            uploadedText = null,
            description = entry.optString("description").takeIf { it.isNotBlank() },
            durationSeconds = entry.optDouble("duration", -1.0)
                .takeIf { !it.isNaN() && it > 0 }?.toInt(),
            // Flat search does not say, and the duration is a better signal
            // anyway: a Short is at most three minutes.
            isShort = false,
            source = source
        )
    }
}
