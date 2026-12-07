package com.exo.musicplayer.data.download

import com.exo.musicplayer.data.net.Http

/** What a pasted link turns into before yt-dlp sees it. */
sealed interface ResolvedLink {
    /** yt-dlp can fetch this URL directly. */
    data class Direct(val url: String, val service: String) : ResolvedLink

    /**
     * The service can't be downloaded from, but its metadata was readable, so
     * the track is looked up by name instead.
     */
    data class Search(
        val query: String,
        val display: String,
        val note: String,
        val artist: String? = null,
        val title: String? = null,
        val durationMs: Long? = null,
        val coverUrl: String? = null
    ) : ResolvedLink

    data class Unsupported(val reason: String) : ResolvedLink
}

/**
 * Works out how a pasted link should be handled.
 *
 * yt-dlp downloads YouTube and SoundCloud natively — SoundCloud has had a
 * maintained extractor for years. Spotify has none, and cannot: its audio is
 * Widevine-protected and never served as a plain stream. Tools advertising
 * "Spotify downloads" are all doing what this does — reading Spotify's metadata
 * and fetching the matching recording from somewhere that isn't Spotify.
 *
 * That distinction is surfaced to the user rather than hidden, because the
 * result is a *match*, not the Spotify file: usually the same recording, but
 * occasionally a live take, a remaster or a cover.
 */
object LinkResolver {

    private val OG_TITLE = Regex("""<meta[^>]+property=["']og:title["'][^>]+content=["']([^"']+)["']""")
    private val OG_DESCRIPTION =
        Regex("""<meta[^>]+property=["']og:description["'][^>]+content=["']([^"']+)["']""")

    /** A youtube.com or youtu.be link, music.youtube.com and m.youtube.com included. */
    fun isYouTube(url: String): Boolean =
        isYouTubeHost(runCatching { java.net.URI(url.trim()).host.orEmpty().lowercase() }.getOrDefault(""))

    private fun isYouTubeHost(host: String): Boolean = host.contains("youtube.com") || host.contains("youtu.be")

    /** A Spotify link, including `spotify.link` and `spoti.fi` mobile share links. */
    fun isSpotify(url: String): Boolean =
        isSpotifyHost(runCatching { java.net.URI(url.trim()).host.orEmpty().lowercase() }.getOrDefault(""))

    private fun isSpotifyHost(host: String): Boolean =
        host == "spotify.com" || host.endsWith(".spotify.com") || host == "spotify.link" || host == "spoti.fi"

    /** An Apple Music or iTunes link (`music.apple.com`, `geo.music.apple.com`, `itunes.apple.com`). */
    fun isAppleMusic(url: String): Boolean =
        isAppleMusicHost(runCatching { java.net.URI(url.trim()).host.orEmpty().lowercase() }.getOrDefault(""))

    private fun isAppleMusicHost(host: String): Boolean =
        host == "music.apple.com" || host.endsWith(".music.apple.com") ||
            host == "itunes.apple.com" || host.endsWith(".itunes.apple.com")

    /** A SoundCloud link, including `on.soundcloud.com` mobile share links. */
    fun isSoundCloud(url: String): Boolean =
        isSoundCloudHost(runCatching { java.net.URI(url.trim()).host.orEmpty().lowercase() }.getOrDefault(""))

    private fun isSoundCloudHost(host: String): Boolean =
        host == "soundcloud.com" || host.endsWith(".soundcloud.com")

    /** A Deezer link (`deezer.com`, `www.deezer.com`, `deezer.page.link`, `link.deezer.com`). */
    fun isDeezer(url: String): Boolean =
        isDeezerHost(runCatching { java.net.URI(url.trim()).host.orEmpty().lowercase() }.getOrDefault(""))

    private fun isDeezerHost(host: String): Boolean =
        host == "deezer.com" || host.endsWith(".deezer.com") || host == "deezer.page.link" || host == "link.deezer.com"

    /** A Bandcamp link (`*.bandcamp.com`). */
    fun isBandcamp(url: String): Boolean =
        isBandcampHost(runCatching { java.net.URI(url.trim()).host.orEmpty().lowercase() }.getOrDefault(""))

    private fun isBandcampHost(host: String): Boolean =
        host == "bandcamp.com" || host.endsWith(".bandcamp.com")

    /** Whether a SoundCloud link points to a set/playlist (or a short link that may redirect to one). */
    fun isSoundCloudPlaylist(url: String): Boolean {
        val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return false
        val host = uri.host.orEmpty().lowercase()
        if (!isSoundCloudHost(host)) return false
        val path = uri.path.orEmpty().lowercase()
        return "/sets/" in path || host == "on.soundcloud.com"
    }

    /** Whether a SoundCloud link points to an artist/user profile (or its tracks/popular-tracks/albums/sets/reposts tab). */
    fun isSoundCloudArtist(url: String): Boolean {
        val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return false
        val host = uri.host.orEmpty().lowercase()
        if (!isSoundCloudHost(host) || host == "on.soundcloud.com") return false
        val segs = uri.path.orEmpty().lowercase().split('/').filter { it.isNotEmpty() }
        if (segs.isEmpty() || segs[0] in SOUNDCLOUD_RESERVED_ROOTS) return false
        return segs.size == 1 || (segs.size == 2 && segs[1] in SOUNDCLOUD_ARTIST_TABS)
    }

    /** Any multi-track SoundCloud link (set/playlist, artist profile, or mobile short link). */
    fun isSoundCloudCollection(url: String): Boolean =
        isSoundCloudPlaylist(url) || isSoundCloudArtist(url)

    fun isSpotifyArtist(url: String): Boolean {
        val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return false
        if (!isSpotifyHost(uri.host.orEmpty().lowercase())) return false
        val segs = uri.path.orEmpty().lowercase().split('/').filter { it.isNotEmpty() }
        val at = segs.indexOf("artist")
        return at >= 0 && at + 1 < segs.size
    }

    fun isAppleMusicArtist(url: String): Boolean {
        val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return false
        if (!isAppleMusicHost(uri.host.orEmpty().lowercase())) return false
        val segs = uri.path.orEmpty().lowercase().split('/').filter { it.isNotEmpty() }
        val at = segs.indexOf("artist")
        return at >= 0 && at + 1 < segs.size
    }

    fun isYouTubeArtist(url: String): Boolean {
        val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return false
        if (!isYouTubeHost(uri.host.orEmpty().lowercase())) return false
        val path = uri.path.orEmpty().lowercase()
        return path.startsWith("/@") ||
            path.startsWith("/channel/") ||
            path.startsWith("/c/") ||
            path.startsWith("/user/")
    }

    fun isBandcampArtist(url: String): Boolean {
        val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return false
        val host = uri.host.orEmpty().lowercase()
        if (!host.endsWith(".bandcamp.com") || host == "bandcamp.com" || host == "www.bandcamp.com") return false
        val path = uri.path.orEmpty().trim('/').lowercase()
        return path.isEmpty() || path in BANDCAMP_ARTIST_TABS
    }

    fun isDeezerArtist(url: String): Boolean {
        val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return false
        if (!isDeezerHost(uri.host.orEmpty().lowercase())) return false
        val segs = uri.path.orEmpty().lowercase().split('/').filter { it.isNotEmpty() }
        val at = segs.indexOf("artist")
        return at >= 0 && at + 1 < segs.size
    }

    /** True when [url] points to an artist/channel profile on any supported platform. */
    fun isArtistProfile(url: String): Boolean =
        isSpotifyArtist(url) ||
            isAppleMusicArtist(url) ||
            isSoundCloudArtist(url) ||
            isYouTubeArtist(url) ||
            isBandcampArtist(url) ||
            isDeezerArtist(url)

    /**
     * Whether a YouTube link is to be taken as a list of songs. A link to a
     * playlist itself always is; a link to one video inside a playlist only
     * when the whole list was asked for.
     */
    fun isYouTubePlaylist(url: String, wholeList: Boolean): Boolean {
        val link = url.trim()
        if (!isYouTube(link) || !PLAYLIST_ID.containsMatchIn(link)) return false
        return wholeList || link.contains("/playlist", ignoreCase = true)
    }

    private val PLAYLIST_ID = Regex("""[?&]list=[\w-]+""")
    private val SOUNDCLOUD_RESERVED_ROOTS = setOf(
        "discover", "stream", "you", "charts", "search", "upload", "pro", "go",
        "pages", "terms-of-use", "privacy", "imprint", "jobs", "settings",
        "notifications", "messages", "people", "popular", "stations"
    )
    private val SOUNDCLOUD_ARTIST_TABS = setOf("tracks", "popular-tracks", "albums", "sets", "reposts")
    private val BANDCAMP_ARTIST_TABS = setOf("music", "releases", "tracks")

    fun resolve(rawUrl: String): ResolvedLink {
        val url = rawUrl.trim()
        if (!url.startsWith("http", ignoreCase = true)) {
            return ResolvedLink.Unsupported("That doesn't look like a link.")
        }
        val host = runCatching { java.net.URI(url).host.orEmpty().lowercase() }
            .getOrDefault("")

        return when {
            isSpotifyHost(host) -> resolveSpotify(url)
            isAppleMusicHost(host) -> resolveAppleMusic(url)
            isDeezerHost(host) -> resolveDeezer(url)
            isSoundCloudHost(host) -> ResolvedLink.Direct(url, "SoundCloud")
            isYouTubeHost(host) -> ResolvedLink.Direct(url, "YouTube")
            isBandcampHost(host) -> ResolvedLink.Direct(url, "Bandcamp")
            // yt-dlp supports well over a thousand sites; anything unrecognised
            // is worth handing over rather than refusing up front.
            else -> ResolvedLink.Direct(url, "link")
        }
    }

    private fun resolveDeezer(url: String): ResolvedLink {
        return when (val outcome = com.exo.musicplayer.data.playlist.PlaylistLinks.readBlocking(url)) {
            is com.exo.musicplayer.data.playlist.PlaylistLinks.Outcome.Read -> {
                val entries = outcome.playlist.entries
                if (entries.isEmpty()) {
                    ResolvedLink.Unsupported("Couldn't find any songs in that Deezer link.")
                } else {
                    val entry = entries.first()
                    val query = listOfNotNull(entry.artist?.takeIf { it.isNotBlank() }, entry.title).joinToString(" ")
                    ResolvedLink.Search(
                        query = query,
                        display = entry.display,
                        note = "Deezer can't be downloaded from directly, so this fetches the matching recording from YouTube.",
                        artist = entry.artist,
                        title = entry.title,
                        durationMs = entry.durationMs.takeIf { it > 0L },
                        coverUrl = entry.coverUrl
                    )
                }
            }
            is com.exo.musicplayer.data.playlist.PlaylistLinks.Outcome.Problem ->
                ResolvedLink.Unsupported(outcome.message)
        }
    }

    private fun resolveAppleMusic(url: String): ResolvedLink {
        return when (val outcome = com.exo.musicplayer.data.playlist.PlaylistLinks.readBlocking(url)) {
            is com.exo.musicplayer.data.playlist.PlaylistLinks.Outcome.Read -> {
                val entries = outcome.playlist.entries
                if (entries.isEmpty()) {
                    ResolvedLink.Unsupported("Couldn't find any songs in that Apple Music link.")
                } else {
                    val entry = entries.first()
                    val query = listOfNotNull(entry.artist?.takeIf { it.isNotBlank() }, entry.title).joinToString(" ")
                    ResolvedLink.Search(
                        query = query,
                        display = entry.display,
                        note = "Apple Music can't be downloaded from directly, so this fetches the matching recording from YouTube.",
                        artist = entry.artist,
                        title = entry.title,
                        durationMs = entry.durationMs.takeIf { it > 0L },
                        coverUrl = entry.coverUrl
                    )
                }
            }
            is com.exo.musicplayer.data.playlist.PlaylistLinks.Outcome.Problem ->
                ResolvedLink.Unsupported(outcome.message)
        }
    }

    private fun resolveSpotify(url: String): ResolvedLink {
        // Prefer the structured embed metadata (handles short links and avoids fragile OG formatting).
        val embedded = com.exo.musicplayer.data.playlist.PlaylistLinks.readBlocking(url)
        if (embedded is com.exo.musicplayer.data.playlist.PlaylistLinks.Outcome.Read && embedded.playlist.entries.size == 1) {
            val entry = embedded.playlist.entries.first()
            val query = listOfNotNull(entry.artist?.takeIf { it.isNotBlank() }, entry.title).joinToString(" ")
            return ResolvedLink.Search(
                query = query,
                display = entry.display,
                note = "Spotify can't be downloaded from directly, so this searches for " +
                    "the same track elsewhere. Check the result is the version you wanted.",
                artist = entry.artist,
                title = entry.title,
                durationMs = entry.durationMs.takeIf { it > 0L },
                coverUrl = entry.coverUrl
            )
        }

        val page = Http.get(
            url,
            mapOf(
                "User-Agent" to BROWSER_AGENT,
                "Accept-Language" to "en"
            )
        ) ?: return ResolvedLink.Unsupported(
            "Couldn't read that Spotify page. Spotify itself can't be downloaded from — " +
                "its audio is DRM protected — so the track has to be looked up by name."
        )

        val title = OG_TITLE.find(page)?.groupValues?.get(1)?.let(::unescape)
            ?: return ResolvedLink.Unsupported(
                "Couldn't read the track name from that Spotify link."
            )

        // "Artist · Album · Song · 1987" — the first segment is the artist.
        val description = OG_DESCRIPTION.find(page)?.groupValues?.get(1)?.let(::unescape).orEmpty()
        val artist = description.split('·').firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

        val query = listOfNotNull(artist, title).joinToString(" ")
        val display = if (artist != null) "$artist — $title" else title

        return ResolvedLink.Search(
            query = query,
            display = display,
            note = "Spotify can't be downloaded from directly, so this searches for " +
                "the same track elsewhere. Check the result is the version you wanted."
        )
    }

    /** yt-dlp treats this prefix as "search and take the first result". */
    fun searchTarget(query: String): String = "ytsearch1:$query"

    private fun unescape(text: String): String = text
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .trim()

    private const val BROWSER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0 Safari/537.36"
}
