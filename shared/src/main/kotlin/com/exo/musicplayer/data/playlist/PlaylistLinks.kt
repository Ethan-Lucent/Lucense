package com.exo.musicplayer.data.playlist

import com.exo.musicplayer.data.library.DuplicateMatcher
import com.exo.musicplayer.data.net.Http
import com.exo.musicplayer.data.youtube.YouTubeVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Playlists (and single tracks/albums) brought over from other services by their link,
 * after Riff's playlist migration (github.com/rootscripts/riff, MIT).
 *
 * Only the list is read - names, artists, lengths and (where available) direct links
 * and cover art - and then matched against the library or downloaded via yt-dlp.
 * Nothing signs in anywhere: every source here is what the service shows anyone with the link.
 *
 * - Spotify: the embed page carries the first hundred songs (or a single track's metadata)
 *   and an anonymous token, which pages through the rest in parallel via Pathfinder.
 * - SoundCloud: extracts the public web client_id once (cached) and resolves sets/tracks via
 *   api-v2 with parallel 50-track batch fetches (~3 s for 200+ songs vs ~4 min via yt-dlp),
 *   falling back to yt-dlp if SoundCloud ever changes its public endpoint.
 * - Apple Music: a playlist page carries its songs in the data it renders from; an album
 *   comes from the iTunes lookup, which is public.
 * - YouTube, YouTube Music and anything else yt-dlp reads: handled via yt-dlp.
 */
object PlaylistLinks {

    enum class Service(val label: String) {
        SPOTIFY("Spotify"),
        APPLE_MUSIC("Apple Music"),
        YOUTUBE("YouTube"),
        SOUNDCLOUD("SoundCloud"),
        DEEZER("Deezer"),
        BANDCAMP("Bandcamp"),
        OTHER("that site")
    }

    /** What reading a link came to. */
    sealed interface Outcome {
        /** [note] says what was left out, when something was. */
        data class Read(val playlist: ParsedPlaylist, val note: String? = null) : Outcome
        data class Problem(val message: String) : Outcome
    }

    /** Which service a link belongs to, or null when it isn't a web link. */
    fun serviceOf(link: String): Service? {
        val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
        val host = uri.host?.lowercase() ?: return null
        return when {
            host == "spotify.com" || host.endsWith(".spotify.com") || host == "spotify.link" || host == "spoti.fi" ->
                Service.SPOTIFY
            host == "music.apple.com" || host.endsWith(".music.apple.com") ||
                host == "itunes.apple.com" || host.endsWith(".itunes.apple.com") ->
                Service.APPLE_MUSIC
            host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be" ->
                Service.YOUTUBE
            host == "soundcloud.com" || host.endsWith(".soundcloud.com") ->
                Service.SOUNDCLOUD
            host == "deezer.com" || host.endsWith(".deezer.com") ||
                host == "deezer.page.link" || host == "link.deezer.com" ->
                Service.DEEZER
            host == "bandcamp.com" || host.endsWith(".bandcamp.com") ->
                Service.BANDCAMP
            else -> Service.OTHER
        }
    }

    /** Spotify, Apple Music, SoundCloud and Deezer are read directly here; YouTube, Bandcamp and other sites use yt-dlp. */
    fun readsDirectly(service: Service): Boolean =
        service == Service.SPOTIFY ||
            service == Service.APPLE_MUSIC ||
            service == Service.SOUNDCLOUD ||
            service == Service.DEEZER

    /**
     * Fallback mode when yt-dlp reads a SoundCloud set directly: its flat listing names
     * no songs, only URLs, so yt-dlp needs a full print pass if direct SoundCloud resolution fails.
     */
    fun needsFullListing(service: Service): Boolean = service == Service.SOUNDCLOUD

    /** Arguments after the link for [needsFullListing]: one `title, artist, seconds` line a song, then the name. */
    val PRINT_ARGUMENTS: List<String> = listOf(
        "--skip-download",
        "--no-warnings",
        "--ignore-config",
        "--yes-playlist",
        "--print", "%(title)s\t%(artist,creator,uploader)s\t%(duration)s\t%(webpage_url)s",
        "--print", "playlist:$NAME_MARK\t%(title)s"
    )

    private const val NAME_MARK = "#LUCENSE-NAME"

    suspend fun read(link: String, proxy: Proxy? = null): Outcome = withContext(Dispatchers.IO) { readBlocking(link, proxy) }

    /** [read], on the calling thread. */
    fun readBlocking(link: String, proxy: Proxy? = null): Outcome = runCatching {
        when (serviceOf(link)) {
            Service.SPOTIFY -> spotify(link.trim(), proxy)
            Service.APPLE_MUSIC -> apple(link.trim(), proxy)
            Service.SOUNDCLOUD -> soundcloud(link.trim(), proxy)
            Service.DEEZER -> deezer(link.trim(), proxy)
            null -> Outcome.Problem("That isn't a link.")
            else -> Outcome.Problem("That link is read with yt-dlp, not here.")
        }
    }.getOrElse { Outcome.Problem("Couldn't read that page: ${it.message ?: it.javaClass.simpleName}") }

    private const val BROWSER =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    private val WHITESPACE = Regex("""[\s\u00A0]+""")

    internal fun cleanText(text: String?): String? =
        text?.replace(WHITESPACE, " ")?.trim()?.takeIf { it.isNotEmpty() }

    /** Follows HTTP redirects for mobile short links (`spotify.link`, `spoti.fi`, `on.soundcloud.com`, `deezer.page.link`, `link.deezer.com`). */
    fun expandShortLink(link: String, proxy: Proxy?): String {
        val host = runCatching { URI(link).host?.lowercase() }.getOrNull().orEmpty()
        if (host !in SHORT_LINK_HOSTS) return link
        return runCatching {
            val opened = if (proxy != null) URL(link).openConnection(proxy) else URL(link).openConnection()
            val conn = opened as HttpURLConnection
            try {
                conn.instanceFollowRedirects = true
                conn.requestMethod = "GET"
                conn.connectTimeout = 6_000
                conn.readTimeout = 8_000
                conn.setRequestProperty("User-Agent", BROWSER)
                conn.responseCode
                conn.url.toString().takeIf { it.startsWith("http", ignoreCase = true) } ?: link
            } finally {
                runCatching { conn.inputStream.close() }
                runCatching { conn.errorStream?.close() }
                conn.disconnect()
            }
        }.getOrDefault(link)
    }

    private val SHORT_LINK_HOSTS = setOf(
        "spotify.link", "spoti.fi", "on.soundcloud.com", "deezer.page.link", "link.deezer.com"
    )

    // ---- Spotify -----------------------------------------------------------------

    /** Spotify's own web player asks for a playlist's pages with this saved query. */
    private const val FETCH_PLAYLIST_HASH = "8964e8eafb21aa992a7d951d256d83285c04be2105d209262901de70cb97584a"

    /** More than any real playlist; a stop for one that never ends. */
    private const val MOST_SONGS = 10_000

    private val SPOTIFY_PATHFINDER_ENDPOINTS = listOf(
        "https://api-partner.spotify.com/pathfinder/v2/query",
        "https://api-partner.spotify.com/pathfinder/v1/query"
    )

    data class SpotifyEmbedParsed(
        val name: String,
        val entries: List<PlaylistEntry>,
        val accessToken: String?
    )

    private fun spotify(rawLink: String, proxy: Proxy?): Outcome {
        val link = expandShortLink(rawLink, proxy)
        val path = URI(link).path.orEmpty().split('/').filter { it.isNotBlank() }
        val at = path.indexOfFirst { it == "playlist" || it == "album" || it == "track" || it == "artist" }
        if (at < 0 || at + 1 >= path.size) {
            return Outcome.Problem("That Spotify link isn't a track, album, playlist, or artist.")
        }
        val kind = path[at]
        val id = path[at + 1].substringBefore('?')
        val page = Http.get("https://open.spotify.com/embed/$kind/$id", mapOf("User-Agent" to BROWSER), proxy)
            ?: return Outcome.Problem("Spotify didn't answer. A private playlist can't be read; make it public first.")
        val data = nextData(page) ?: return Outcome.Problem("Spotify's page has changed and couldn't be read.")
        val parsed = parseSpotifyEmbed(data, kind, id)
            ?: return Outcome.Problem("Spotify said that $kind doesn't exist, or isn't public.")

        if (kind == "artist") {
            val fullDiscography = parsed.accessToken?.takeIf { it.isNotBlank() }
                ?.let { spotifyArtistTracks(id, it, proxy) }
            val (entries, note) = if (!fullDiscography.isNullOrEmpty()) {
                val deduped = DuplicateMatcher.filterAgainstLibrary(
                    candidates = fullDiscography,
                    library = emptyList(),
                    artistOf = { it.artist },
                    titleOf = { it.title },
                    durationOf = { it.durationMs }
                ).toDownload
                deduped to null
            } else {
                parsed.entries to (
                    if (parsed.entries.isNotEmpty()) {
                        "Spotify only exposed the artist's top ${parsed.entries.size} songs."
                    } else null
                )
            }
            if (entries.isEmpty()) return Outcome.Problem("That Spotify artist has no songs that can be read.")
            return Outcome.Read(ParsedPlaylist(parsed.name, entries), note)
        }

        val entries = ArrayList(parsed.entries)

        // The embed stops at a hundred; the rest come in pages (fetched in parallel after page 1).
        var note: String? = null
        if (kind == "playlist" && entries.size >= 100) {
            val rest = parsed.accessToken?.takeIf { it.isNotBlank() }?.let { spotifyPages(id, it, entries.size, proxy) }
            when {
                rest == null -> note = "Spotify only showed the first ${entries.size} songs."
                else -> entries += rest
            }
        }
        if (entries.isEmpty()) return Outcome.Problem("That Spotify list has no songs that can be read.")
        return Outcome.Read(ParsedPlaylist(parsed.name, entries), note)
    }

    private const val MAX_SPOTIFY_ARTIST_ALBUMS = 200
    private const val SPOTIFY_ALBUM_BATCH = 20

    private fun spotifyArtistTracks(artistId: String, token: String, proxy: Proxy?): List<PlaylistEntry>? {
        val headers = mapOf("Authorization" to "Bearer $token", "User-Agent" to BROWSER)
        val albumIds = ArrayList<String>()
        var offset = 0
        while (albumIds.size < MAX_SPOTIFY_ARTIST_ALBUMS) {
            val url = "https://api.spotify.com/v1/artists/$artistId/albums?include_groups=album,single&limit=50&offset=$offset"
            val json = Http.get(url, headers, proxy) ?: break
            val obj = runCatching { JSONObject(json) }.getOrNull() ?: break
            val items = obj.optJSONArray("items") ?: break
            if (items.length() == 0) break
            for (i in 0 until items.length()) {
                val id = items.optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() } ?: continue
                if (id !in albumIds) albumIds += id
            }
            if (obj.isNull("next") || obj.optString("next").isBlank()) break
            offset += items.length()
        }
        if (albumIds.isEmpty()) return null

        val batches = albumIds.chunked(SPOTIFY_ALBUM_BATCH)
        val out = ArrayList<PlaylistEntry>()
        fun fetchBatch(ids: List<String>): List<PlaylistEntry> {
            val batchJson = Http.get(
                "https://api.spotify.com/v1/albums?ids=${ids.joinToString(",")}",
                headers,
                proxy
            ) ?: return emptyList()
            val parsed = parseSpotifyAlbumsBatch(batchJson).toMutableList()
            // Also page any album whose track listing exceeded 50 tracks.
            val albumsArr = runCatching { JSONObject(batchJson).optJSONArray("albums") }.getOrNull() ?: return parsed
            for (i in 0 until albumsArr.length()) {
                val albumObj = albumsArr.optJSONObject(i) ?: continue
                val albumId = albumObj.optString("id").takeIf { it.isNotBlank() } ?: continue
                val cover = largestSpotifyImage(albumObj)
                var nextUrl = albumObj.optJSONObject("tracks")?.optString("next")?.takeIf { it.startsWith("http") }
                while (nextUrl != null) {
                    val pageJson = Http.get(nextUrl, headers, proxy) ?: break
                    val pageObj = runCatching { JSONObject(pageJson) }.getOrNull() ?: break
                    val items = pageObj.optJSONArray("items") ?: break
                    for (j in 0 until items.length()) {
                        parseSpotifyApiTrack(items.optJSONObject(j), cover)?.let { parsed += it }
                    }
                    nextUrl = pageObj.optString("next").takeIf { it.startsWith("http") && !pageObj.isNull("next") }
                }
                // Guard against empty id warning
                if (albumId.isEmpty()) break
            }
            return parsed
        }

        if (batches.size == 1) {
            out += fetchBatch(batches[0])
            return out.takeIf { it.isNotEmpty() }
        }
        val pool = Executors.newFixedThreadPool(minOf(4, batches.size))
        try {
            val futures = batches.map { batch -> pool.submit(Callable { fetchBatch(batch) }) }
            for (future in futures) {
                runCatching { future.get() }.getOrNull()?.let { out += it }
            }
        } finally {
            pool.shutdownNow()
        }
        return out.takeIf { it.isNotEmpty() }
    }

    internal fun parseSpotifyAlbumsBatch(json: String): List<PlaylistEntry> {
        val albums = runCatching { JSONObject(json).optJSONArray("albums") }.getOrNull() ?: return emptyList()
        val out = ArrayList<PlaylistEntry>()
        for (i in 0 until albums.length()) {
            val album = albums.optJSONObject(i) ?: continue
            val cover = largestSpotifyImage(album)
            val items = album.optJSONObject("tracks")?.optJSONArray("items") ?: continue
            for (j in 0 until items.length()) {
                parseSpotifyApiTrack(items.optJSONObject(j), cover)?.let { out += it }
            }
        }
        return out
    }

    private fun parseSpotifyApiTrack(track: JSONObject?, coverUrl: String?): PlaylistEntry? {
        if (track == null) return null
        val title = cleanText(track.optString("name")) ?: return null
        val artistsArr = track.optJSONArray("artists")
        val artist = artistsArr?.let { arr ->
            (0 until arr.length())
                .mapNotNull { cleanText(arr.optJSONObject(it)?.optString("name")) }
                .joinToString(", ")
                .takeIf { it.isNotBlank() }
        }
        val duration = track.optLong("duration_ms", 0L).coerceAtLeast(0L)
        val uri = track.optString("uri").takeIf { it.isNotBlank() }
            ?: track.optString("id").takeIf { it.isNotBlank() }?.let { "spotify:track:$it" }
        return PlaylistEntry(artist, title, duration, coverUrl = coverUrl, externalId = uri)
    }

    fun parseSpotifyEmbed(data: JSONObject, kind: String, id: String): SpotifyEmbedParsed? {
        val state = data.optJSONObject("props")?.optJSONObject("pageProps")?.optJSONObject("state")
        val entity = state?.optJSONObject("data")?.optJSONObject("entity") ?: return null
        val name = cleanText(entity.optString("name")) ?: cleanText(entity.optString("title")) ?: "Spotify $kind"
        val token = state.optJSONObject("settings")?.optJSONObject("session")?.optString("accessToken")
            ?.takeIf { it.isNotBlank() }
        val entityCover = largestSpotifyImage(entity)

        if (kind == "track") {
            val artistsArray = entity.optJSONArray("artists")
            val artist = artistsArray?.let { arr ->
                (0 until arr.length())
                    .mapNotNull { cleanText(arr.optJSONObject(it)?.optString("name")) }
                    .joinToString(", ")
                    .takeIf { it.isNotBlank() }
            } ?: cleanText(entity.optString("subtitle"))
            val duration = entity.optLong("duration", 0L)
            val uri = entity.optString("uri").takeIf { it.isNotBlank() } ?: "spotify:track:$id"
            return SpotifyEmbedParsed(
                name = name,
                entries = listOf(PlaylistEntry(artist, name, duration, coverUrl = entityCover, externalId = uri)),
                accessToken = token
            )
        }

        val list = entity.optJSONArray("trackList") ?: JSONArray()
        val entries = ArrayList<PlaylistEntry>(list.length())
        for (i in 0 until list.length()) {
            val t = list.optJSONObject(i) ?: continue
            val title = cleanText(t.optString("title")) ?: continue
            val artist = cleanText(t.optString("subtitle"))
            val uri = t.optString("uri").takeIf { it.isNotBlank() }
            // An album's cover applies to all its tracks; a playlist's cover is a collage so leave track cover null.
            val cover = if (kind == "album") entityCover else null
            entries += PlaylistEntry(artist, title, t.optLong("duration", 0L), coverUrl = cover, externalId = uri)
        }
        return SpotifyEmbedParsed(name = name, entries = entries, accessToken = token)
    }

    private fun largestSpotifyImage(entity: JSONObject): String? {
        val arrays = listOfNotNull(
            entity.optJSONObject("visualIdentity")?.optJSONArray("image"),
            entity.optJSONObject("coverArt")?.optJSONArray("sources"),
            entity.optJSONArray("images")
        )
        var bestUrl: String? = null
        var bestWidth = -1
        for (arr in arrays) {
            for (i in 0 until arr.length()) {
                val img = arr.optJSONObject(i) ?: continue
                val url = img.optString("url").takeIf { it.startsWith("http") } ?: continue
                val width = img.optInt("maxWidth", img.optInt("width", 0))
                if (width >= bestWidth) {
                    bestWidth = width
                    bestUrl = url
                }
            }
        }
        return bestUrl
    }

    data class PathfinderPage(val totalCount: Int, val entries: List<PlaylistEntry>, val rawItemCount: Int)

    fun parseSpotifyPathfinderPage(answer: String): PathfinderPage? {
        val content = runCatching {
            JSONObject(answer).optJSONObject("data")?.optJSONObject("playlistV2")?.optJSONObject("content")
        }.getOrNull() ?: return null
        val total = content.optInt("totalCount", 0)
        val items = content.optJSONArray("items") ?: return PathfinderPage(total, emptyList(), 0)
        val out = ArrayList<PlaylistEntry>(items.length())
        for (i in 0 until items.length()) {
            val track = items.optJSONObject(i)?.optJSONObject("itemV2")?.optJSONObject("data") ?: continue
            // Podcast episodes and local files sit in playlists too, and aren't songs to find.
            if (track.optString("__typename", "Track") != "Track") continue
            val title = cleanText(track.optString("name")) ?: continue
            val artists = track.optJSONObject("artists")?.optJSONArray("items")
                ?: track.optJSONObject("albumOfTrack")?.optJSONObject("artists")?.optJSONArray("items")
            val artist = artists?.let { a ->
                (0 until a.length()).mapNotNull { cleanText(a.optJSONObject(it)?.optJSONObject("profile")?.optString("name")) }
                    .joinToString(", ")
                    .takeIf { it.isNotBlank() }
            }
            val length = track.optJSONObject("trackDuration")?.optLong("totalMilliseconds", 0L) ?: 0L
            val uri = track.optString("uri").takeIf { it.isNotBlank() }
            val cover = track.optJSONObject("albumOfTrack")?.let(::largestSpotifyImage)
            out += PlaylistEntry(artist, title, length, coverUrl = cover, externalId = uri)
        }
        return PathfinderPage(total, out, items.length())
    }

    private fun fetchPathfinderPage(id: String, token: String, offset: Int, proxy: Proxy?): PathfinderPage? {
        val body = JSONObject()
            .put("operationName", "fetchPlaylist")
            .put(
                "variables",
                JSONObject()
                    .put("uri", "spotify:playlist:$id")
                    .put("offset", offset)
                    .put("limit", 100)
                    .put("enableWatchFeedEntrypoint", false)
            )
            .put(
                "extensions",
                JSONObject().put("persistedQuery", JSONObject().put("version", 1).put("sha256Hash", FETCH_PLAYLIST_HASH))
            ).toString()
        val headers = mapOf(
            "Authorization" to "Bearer $token",
            "Content-Type" to "application/json;charset=UTF-8",
            "User-Agent" to BROWSER
        )
        for (endpoint in SPOTIFY_PATHFINDER_ENDPOINTS) {
            val answer = Http.post(endpoint, body, headers, proxy) ?: continue
            val parsed = parseSpotifyPathfinderPage(answer)
            if (parsed != null) return parsed
        }
        return null
    }

    /** The songs after the first [from], fetched a hundred at a time (in parallel once totalCount is known). */
    private fun spotifyPages(id: String, token: String, from: Int, proxy: Proxy?): List<PlaylistEntry>? {
        val first = fetchPathfinderPage(id, token, from, proxy) ?: return null
        val out = ArrayList<PlaylistEntry>(first.entries)
        val total = minOf(first.totalCount, MOST_SONGS)
        val nextOffset = from + first.rawItemCount
        if (first.rawItemCount <= 0 || nextOffset >= total) return out

        val remainingOffsets = ArrayList<Int>()
        var offset = nextOffset
        while (offset < total) {
            remainingOffsets += offset
            offset += 100
        }
        if (remainingOffsets.size == 1) {
            fetchPathfinderPage(id, token, remainingOffsets[0], proxy)?.let { out += it.entries }
            return out
        }

        val pool = Executors.newFixedThreadPool(minOf(4, remainingOffsets.size))
        try {
            val futures = remainingOffsets.map { pageOffset ->
                pool.submit(Callable { fetchPathfinderPage(id, token, pageOffset, proxy) })
            }
            for (future in futures) {
                val page = runCatching { future.get() }.getOrNull() ?: continue
                out += page.entries
            }
        } finally {
            pool.shutdownNow()
        }
        return out
    }

    private fun nextData(page: String): JSONObject? {
        val match = Regex("""<script id="__NEXT_DATA__" type="application/json">(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(page) ?: return null
        return runCatching { JSONObject(match.groupValues[1]) }.getOrNull()
    }

    // ---- SoundCloud (fast API v2 + 50-track parallel batching) -------------------

    private val SC_ASSET_SCRIPT = Regex("""https://a-v2\.sndcdn\.com/assets/[^"']+\.js""")
    private val SC_CLIENT_ID = Regex("""client_id\s*[:=]\s*["']([A-Za-z0-9]{20,40})["']""")
    private const val SC_CLIENT_ID_TTL_MS = 6L * 60 * 60 * 1000
    private const val SC_BATCH_SIZE = 50

    @Volatile private var cachedScClientId: String? = null
    @Volatile private var cachedScClientIdAt: Long = 0L

    /** Resolves (and caches) a live SoundCloud API v2 `client_id`. */
    fun resolveSoundCloudClientId(proxy: Proxy?, forceRefresh: Boolean = false): String? =
        soundCloudClientId(proxy, forceRefresh)

    private fun soundCloudClientId(proxy: Proxy?, forceRefresh: Boolean = false): String? {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val kept = cachedScClientId
            if (kept != null && now - cachedScClientIdAt < SC_CLIENT_ID_TTL_MS) return kept
        }
        val headers = mapOf("User-Agent" to BROWSER)
        val pages = listOf("https://soundcloud.com/discover", "https://soundcloud.com")
        for (pageUrl in pages) {
            val html = Http.get(pageUrl, headers, proxy, Http.Limits(connectMs = 5_000, readMs = 10_000)) ?: continue
            val scripts = SC_ASSET_SCRIPT.findAll(html).map { it.value }.toList().distinct().asReversed()
            for (scriptUrl in scripts) {
                val js = Http.get(scriptUrl, headers, proxy, Http.Limits(connectMs = 5_000, readMs = 10_000)) ?: continue
                val id = SC_CLIENT_ID.find(js)?.groupValues?.get(1)
                if (!id.isNullOrBlank()) {
                    cachedScClientId = id
                    cachedScClientIdAt = System.currentTimeMillis()
                    return id
                }
            }
        }
        return null
    }

    private val SOUNDCLOUD_ARTIST_TABS = setOf("tracks", "popular-tracks", "albums", "sets", "reposts")

    private fun normalizeSoundCloudTarget(link: String): String {
        val uri = runCatching { URI(link) }.getOrNull() ?: return link
        val segs = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
        return if (segs.size == 2 && segs[1].lowercase() in SOUNDCLOUD_ARTIST_TABS) {
            "${uri.scheme ?: "https"}://${uri.host}/${segs[0]}"
        } else {
            link
        }
    }

    private fun soundcloud(rawLink: String, proxy: Proxy?): Outcome {
        val link = normalizeSoundCloudTarget(expandShortLink(rawLink, proxy))
        var clientId = soundCloudClientId(proxy, forceRefresh = false)
            ?: return Outcome.Problem("Couldn't reach SoundCloud right now.")

        val resolveUrl = "https://api-v2.soundcloud.com/resolve?url=" + URLEncoder.encode(link, "UTF-8")
        var reply = runCatching {
            Http.exchange("$resolveUrl&client_id=$clientId", "GET", emptyMap(), null, proxy, BROWSER, Http.Limits())
        }.getOrNull()

        // Client ID rotated by SoundCloud: refresh once and retry.
        if (reply != null && (reply.code == 401 || reply.code == 403)) {
            clientId = soundCloudClientId(proxy, forceRefresh = true)
                ?: return Outcome.Problem("Couldn't reach SoundCloud right now.")
            reply = runCatching {
                Http.exchange("$resolveUrl&client_id=$clientId", "GET", emptyMap(), null, proxy, BROWSER, Http.Limits())
            }.getOrNull()
        }

        val body = reply?.body
            ?: return Outcome.Problem("SoundCloud didn't answer. A private playlist can't be read.")
        val resolved = runCatching { JSONObject(body) }.getOrNull()
            ?: return Outcome.Problem("SoundCloud's response couldn't be read.")

        return when (resolved.optString("kind")) {
            "track" -> {
                val entry = parseSoundCloudTrack(resolved)
                    ?: return Outcome.Problem("That SoundCloud track couldn't be read.")
                Outcome.Read(ParsedPlaylist(entry.title, listOf(entry)))
            }
            "playlist" -> {
                val rawTracks = resolved.optJSONArray("tracks") ?: JSONArray()
                val stubIds = ArrayList<Long>()
                for (i in 0 until rawTracks.length()) {
                    val t = rawTracks.optJSONObject(i) ?: continue
                    if (t.optString("title").isBlank()) {
                        val id = t.optLong("id", -1L)
                        if (id > 0) stubIds += id
                    }
                }
                val fetchedById = fetchSoundCloudTrackBatches(stubIds, clientId, proxy)
                val parsed = assembleSoundCloudPlaylist(resolved, fetchedById)
                if (parsed.entries.isEmpty()) {
                    Outcome.Problem("That SoundCloud playlist has no songs that can be read.")
                } else {
                    Outcome.Read(parsed)
                }
            }
            "user" -> {
                val userId = resolved.optLong("id", -1L)
                if (userId <= 0L) return Outcome.Problem("That SoundCloud artist couldn't be read.")
                val name = cleanText(resolved.optString("username")) ?: "SoundCloud artist"
                val entries = soundCloudUserTracks(userId, clientId, proxy)
                if (entries.isEmpty()) {
                    Outcome.Problem("That SoundCloud artist has no tracks that can be read.")
                } else {
                    Outcome.Read(ParsedPlaylist(name, entries))
                }
            }
            else -> Outcome.Problem("That SoundCloud link isn't a track, playlist, or artist.")
        }
    }

    private fun soundCloudUserTracks(userId: Long, clientId: String, proxy: Proxy?): List<PlaylistEntry> {
        val headers = mapOf("User-Agent" to BROWSER)
        val out = ArrayList<PlaylistEntry>()
        var nextUrl: String? =
            "https://api-v2.soundcloud.com/users/$userId/tracks?client_id=$clientId&limit=200&linked_partitioning=1"
        while (nextUrl != null && out.size < MOST_SONGS) {
            val requestUrl = if ("client_id=" in nextUrl) {
                nextUrl
            } else {
                val sep = if ('?' in nextUrl) '&' else '?'
                "$nextUrl${sep}client_id=$clientId"
            }
            val json = Http.get(requestUrl, headers, proxy) ?: break
            val (pageEntries, nextHref) = parseSoundCloudUserTracksPage(json)
            if (pageEntries.isEmpty() && nextHref == null) break
            out += pageEntries
            nextUrl = nextHref?.takeIf { it != nextUrl }
        }
        return out
    }

    internal fun parseSoundCloudUserTracksPage(json: String): Pair<List<PlaylistEntry>, String?> {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList<PlaylistEntry>() to null
        val collection = obj.optJSONArray("collection") ?: return emptyList<PlaylistEntry>() to null
        val out = ArrayList<PlaylistEntry>(collection.length())
        for (i in 0 until collection.length()) {
            val item = collection.optJSONObject(i) ?: continue
            parseSoundCloudTrack(item)?.let { out += it }
        }
        val nextHref = obj.optString("next_href").takeIf { it.startsWith("http") && !obj.isNull("next_href") }
        return out to nextHref
    }

    private fun fetchSoundCloudTrackBatches(
        stubIds: List<Long>,
        clientId: String,
        proxy: Proxy?
    ): Map<Long, JSONObject> {
        if (stubIds.isEmpty()) return emptyMap()
        val batches = stubIds.distinct().chunked(SC_BATCH_SIZE)
        val headers = mapOf("User-Agent" to BROWSER)
        val results = HashMap<Long, JSONObject>(stubIds.size)

        fun fetchBatch(ids: List<Long>): List<JSONObject> {
            val url = "https://api-v2.soundcloud.com/tracks?ids=${ids.joinToString(",")}&client_id=$clientId"
            val json = Http.get(url, headers, proxy) ?: return emptyList()
            val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        }

        if (batches.size == 1) {
            for (obj in fetchBatch(batches[0])) {
                val id = obj.optLong("id", -1L)
                if (id > 0) results[id] = obj
            }
            return results
        }

        val pool = Executors.newFixedThreadPool(minOf(4, batches.size))
        try {
            val futures = batches.map { batch -> pool.submit(Callable { fetchBatch(batch) }) }
            for (future in futures) {
                val items = runCatching { future.get() }.getOrDefault(emptyList())
                for (obj in items) {
                    val id = obj.optLong("id", -1L)
                    if (id > 0) results[id] = obj
                }
            }
        } finally {
            pool.shutdownNow()
        }
        return results
    }

    fun assembleSoundCloudPlaylist(
        resolved: JSONObject,
        fetchedById: Map<Long, JSONObject>
    ): ParsedPlaylist {
        val name = cleanText(resolved.optString("title")) ?: "SoundCloud playlist"
        val rawTracks = resolved.optJSONArray("tracks") ?: JSONArray()
        val entries = ArrayList<PlaylistEntry>(rawTracks.length())
        for (i in 0 until rawTracks.length()) {
            val raw = rawTracks.optJSONObject(i) ?: continue
            val full = if (raw.optString("title").isNotBlank()) {
                raw
            } else {
                fetchedById[raw.optLong("id", -1L)] ?: continue
            }
            parseSoundCloudTrack(full)?.let { entries += it }
        }
        return ParsedPlaylist(name, entries)
    }

    fun parseSoundCloudTrack(track: JSONObject): PlaylistEntry? {
        val rawTitle = cleanText(track.optString("title")) ?: return null
        val uploader = cleanText(track.optJSONObject("user")?.optString("username"))
        val dash = rawTitle.indexOf(" - ")
        val (artist, title) = if (dash > 0) {
            cleanText(rawTitle.substring(0, dash)) to (cleanText(rawTitle.substring(dash + 3)) ?: rawTitle)
        } else {
            uploader to rawTitle
        }
        val durationMs = track.optLong("duration", 0L).coerceAtLeast(0L)
        val link = track.optString("permalink_url").takeIf { it.startsWith("http") }
        val art = track.optString("artwork_url")
            .takeIf { it.startsWith("http") }
            ?.replace("-large.", "-t500x500.")
        val id = track.optLong("id", -1L).takeIf { it > 0 }?.let { "soundcloud:$it" } ?: link
        return PlaylistEntry(artist, title, durationMs, link = link, coverUrl = art, externalId = id)
    }

    // ---- Apple Music -------------------------------------------------------------

    private fun apple(link: String, proxy: Proxy?): Outcome {
        val uri = runCatching { URI(link) }.getOrNull()
            ?: return Outcome.Problem("That doesn't look like a valid Apple Music link.")
        val path = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
        val storefront = path.firstOrNull()?.takeIf { it.length == 2 && it.all(Char::isLetter) }?.lowercase() ?: "us"
        val querySongId = uri.rawQuery.orEmpty()
            .split('&')
            .firstOrNull { it.startsWith("i=") }
            ?.substringAfter('=')
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }

        return when {
            "song" in path -> {
                val songId = extractAppleNumericId(path)
                if (songId != null) appleSong(songId, storefront, link, proxy)
                else applePageFallback(link, proxy)
            }
            "album" in path && querySongId != null -> appleSong(querySongId, storefront, link, proxy)
            "album" in path -> {
                val albumId = extractAppleNumericId(path)
                if (albumId != null) appleAlbum(albumId, storefront, proxy)
                else Outcome.Problem("That Apple Music album link has no album number in it.")
            }
            "artist" in path -> {
                val artistId = extractAppleNumericId(path)
                if (artistId != null) appleArtist(artistId, storefront, link, proxy)
                else applePlaylist(link, proxy)
            }
            "playlist" in path -> applePlaylist(link, proxy)
            else -> Outcome.Problem("That Apple Music link isn't a song, album, playlist, or artist.")
        }
    }

    internal fun extractAppleNumericId(pathSegments: List<String>): String? =
        pathSegments.asReversed()
            .map { it.removePrefix("id") }
            .firstOrNull { it.isNotEmpty() && it.all(Char::isDigit) }

    internal fun parseItunesTracksJson(json: String): Pair<String?, List<PlaylistEntry>> {
        val results = runCatching { JSONObject(json).optJSONArray("results") }.getOrNull()
            ?: return null to emptyList()
        var artistName: String? = null
        val entries = ArrayList<PlaylistEntry>()
        for (i in 0 until results.length()) {
            val r = results.optJSONObject(i) ?: continue
            val wrapper = r.optString("wrapperType")
            if (wrapper == "artist" && artistName == null) {
                artistName = cleanText(r.optString("artistName"))
                continue
            }
            if (wrapper != "track" && !r.has("trackName")) continue
            val kind = r.optString("kind")
            if (kind.isNotBlank() && kind != "song") continue
            val title = cleanText(r.optString("trackName")) ?: continue
            val artist = cleanText(r.optString("artistName")) ?: artistName
            val art = r.optString("artworkUrl100").takeIf { it.isNotBlank() }?.replace("100x100bb", "500x500bb")
            val trackId = r.optLong("trackId", 0L).takeIf { it > 0L }?.let { "apple:$it" }
            entries += PlaylistEntry(
                artist = artist,
                title = title,
                durationMs = r.optLong("trackTimeMillis", 0L).coerceAtLeast(0L),
                coverUrl = art,
                externalId = trackId
            )
        }
        return artistName to entries
    }

    private fun appleArtist(artistId: String, storefront: String, originalLink: String, proxy: Proxy?): Outcome {
        val countries = if (storefront == "us") listOf("us") else listOf(storefront, "us")
        for (country in countries) {
            val encodedCountry = URLEncoder.encode(country, "UTF-8")
            val albumsJson = Http.get(
                "https://itunes.apple.com/lookup?id=$artistId&entity=album&limit=200&country=$encodedCountry",
                proxy = proxy
            )
            val songsJson = Http.get(
                "https://itunes.apple.com/lookup?id=$artistId&entity=song&limit=200&country=$encodedCountry",
                proxy = proxy
            )
            if (albumsJson == null && songsJson == null) continue

            var artistName: String? = null
            val albumIds = ArrayList<String>()
            albumsJson?.let { raw ->
                val results = runCatching { JSONObject(raw).optJSONArray("results") }.getOrNull()
                if (results != null) {
                    for (i in 0 until results.length()) {
                        val r = results.optJSONObject(i) ?: continue
                        when (r.optString("wrapperType")) {
                            "artist" -> if (artistName == null) artistName = cleanText(r.optString("artistName"))
                            "collection" -> r.optLong("collectionId", 0L).takeIf { it > 0L }?.toString()?.let {
                                if (it !in albumIds) albumIds += it
                            }
                        }
                    }
                }
            }

            val allEntries = ArrayList<PlaylistEntry>()
            songsJson?.let { raw ->
                val (parsedName, parsedSongs) = parseItunesTracksJson(raw)
                if (artistName == null) artistName = parsedName
                allEntries += parsedSongs
            }

            val albumBatches = albumIds.chunked(10)
            if (albumBatches.isNotEmpty()) {
                val pool = Executors.newFixedThreadPool(minOf(4, albumBatches.size))
                try {
                    val futures = albumBatches.map { batch ->
                        pool.submit(Callable {
                            val json = Http.get(
                                "https://itunes.apple.com/lookup?id=${batch.joinToString(",")}&entity=song&limit=200&country=$encodedCountry",
                                proxy = proxy
                            ) ?: return@Callable emptyList()
                            parseItunesTracksJson(json).second
                        })
                    }
                    for (future in futures) {
                        runCatching { future.get() }.getOrNull()?.let { allEntries += it }
                    }
                } finally {
                    pool.shutdownNow()
                }
            }

            if (allEntries.isNotEmpty()) {
                val byId = LinkedHashMap<String, PlaylistEntry>(allEntries.size)
                for (entry in allEntries) {
                    val key = entry.externalId ?: "${entry.artist.orEmpty()}|${entry.title}"
                    byId.putIfAbsent(key, entry)
                }
                val deduped = DuplicateMatcher.filterAgainstLibrary(
                    candidates = byId.values.toList(),
                    library = emptyList(),
                    artistOf = { it.artist },
                    titleOf = { it.title },
                    durationOf = { it.durationMs }
                ).toDownload
                val displayName = artistName ?: deduped.firstNotNullOfOrNull { it.artist } ?: "Apple Music artist"
                return Outcome.Read(ParsedPlaylist(displayName, deduped))
            }
        }
        val fallback = applePlaylist(originalLink, proxy)
        return if (fallback is Outcome.Read) fallback
        else Outcome.Problem("Couldn't find any songs for that Apple Music artist.")
    }

    private fun appleSong(songId: String, storefront: String, originalLink: String, proxy: Proxy?): Outcome {
        val countries = if (storefront == "us") listOf("us") else listOf(storefront, "us")
        for (country in countries) {
            val json = Http.get(
                "https://itunes.apple.com/lookup?id=$songId&country=" + URLEncoder.encode(country, "UTF-8"),
                proxy = proxy
            ) ?: continue
            val results = runCatching { JSONObject(json).optJSONArray("results") }.getOrNull() ?: continue
            for (i in 0 until results.length()) {
                val r = results.optJSONObject(i) ?: continue
                if (r.optString("wrapperType") == "track" || r.has("trackName")) {
                    val title = cleanText(r.optString("trackName")) ?: continue
                    val artist = cleanText(r.optString("artistName"))
                    val durationMs = r.optLong("trackTimeMillis", 0L).coerceAtLeast(0L)
                    val art = r.optString("artworkUrl100").takeIf { it.isNotBlank() }?.replace("100x100bb", "500x500bb")
                    val id = r.optLong("trackId", 0L).takeIf { it > 0L }?.let { "apple:$it" } ?: "apple:$songId"
                    val entry = PlaylistEntry(artist, title, durationMs, coverUrl = art, externalId = id)
                    return Outcome.Read(ParsedPlaylist(entry.title, listOf(entry)))
                }
            }
        }
        return applePageFallback(originalLink, proxy)
    }

    private fun appleAlbum(id: String, storefront: String, proxy: Proxy?): Outcome {
        if (id.isBlank() || !id.all(Char::isDigit)) return Outcome.Problem("That Apple Music album link has no album number in it.")
        val countries = if (storefront == "us") listOf("us") else listOf(storefront, "us")
        var hadReply = false
        for (country in countries) {
            val json = Http.get(
                "https://itunes.apple.com/lookup?id=$id&entity=song&limit=300&country=" + URLEncoder.encode(country, "UTF-8"),
                proxy = proxy
            ) ?: continue
            hadReply = true
            val results = runCatching { JSONObject(json).optJSONArray("results") }.getOrNull() ?: continue
            var name = "Apple Music album"
            val entries = ArrayList<PlaylistEntry>()
            for (i in 0 until results.length()) {
                val r = results.optJSONObject(i) ?: continue
                when (r.optString("wrapperType")) {
                    "collection" -> name = cleanText(r.optString("collectionName")) ?: name
                    "track" -> cleanText(r.optString("trackName"))?.let { title ->
                        val art = r.optString("artworkUrl100").takeIf { it.isNotBlank() }?.replace("100x100bb", "500x500bb")
                        val trackId = r.optLong("trackId", 0L).takeIf { it > 0L }?.let { "apple:$it" }
                        entries += PlaylistEntry(
                            cleanText(r.optString("artistName")),
                            title,
                            r.optLong("trackTimeMillis", 0L).coerceAtLeast(0L),
                            coverUrl = art,
                            externalId = trackId
                        )
                    }
                }
            }
            if (entries.isNotEmpty()) return Outcome.Read(ParsedPlaylist(name, entries))
        }
        return if (!hadReply) {
            Outcome.Problem("Apple didn't answer.")
        } else {
            Outcome.Problem("Apple has no songs listed for that album here.")
        }
    }

    private fun applePageFallback(link: String, proxy: Proxy?): Outcome {
        val outcome = applePlaylist(link, proxy)
        if (outcome is Outcome.Read && outcome.playlist.entries.isNotEmpty()) {
            val first = outcome.playlist.entries.first()
            return Outcome.Read(ParsedPlaylist(first.title, listOf(first)))
        }
        return Outcome.Problem("Couldn't read that Apple Music song.")
    }

    private fun applePlaylist(link: String, proxy: Proxy?): Outcome {
        val page = Http.get(link, mapOf("User-Agent" to BROWSER), proxy)
            ?: return Outcome.Problem("Apple Music didn't answer. A private playlist can't be read; share it publicly first.")
        return parseApplePlaylistHtml(page)
    }

    /** Parses an Apple Music web page (serialized-server-data + JSON-LD fallback). */
    internal fun parseApplePlaylistHtml(page: String): Outcome {
        val songs = LinkedHashMap<String, PlaylistEntry>()
        val serialized = Regex(
            """<script[^>]*id="serialized-server-data"[^>]*>(.*?)</script>""",
            RegexOption.DOT_MATCHES_ALL
        ).find(page)?.groupValues?.get(1)?.trim()

        if (!serialized.isNullOrEmpty()) {
            val root = runCatching { org.json.JSONTokener(serialized).nextValue() }.getOrNull()
            walk(root) { node ->
                val cd = node.optJSONObject("contentDescriptor")
                val kind = cd?.optString("kind")
                if (kind == "song" && node.has("title")) {
                    val title = cleanText(node.optString("title")) ?: return@walk
                    val artist = cleanText(node.optString("artistName"))
                        ?: node.optJSONArray("subtitleLinks")?.optJSONObject(0)?.optString("title")?.let(::cleanText)
                    val adamId = cd.optJSONObject("identifiers")?.optString("storeAdamID")?.takeIf { it.isNotBlank() }
                    val key = adamId ?: "$title|${artist.orEmpty()}"
                    if (key !in songs) {
                        val art = extractAppleArtworkUrl(node.optJSONObject("artwork"))
                        songs[key] = PlaylistEntry(
                            artist = artist,
                            title = title,
                            durationMs = node.optLong("duration", 0L).coerceAtLeast(0L),
                            coverUrl = art,
                            externalId = adamId?.let { "apple:$it" }
                        )
                    }
                    return@walk
                }
                // Newer Apple Music API song objects: { type: "songs", id: "...", attributes: { name, artistName, ... } }
                if (node.optString("type") == "songs" && node.has("attributes")) {
                    val attrs = node.optJSONObject("attributes") ?: return@walk
                    val title = cleanText(attrs.optString("name")) ?: return@walk
                    val artist = cleanText(attrs.optString("artistName"))
                    val adamId = node.optString("id").takeIf { it.isNotBlank() }
                    val key = adamId ?: "$title|${artist.orEmpty()}"
                    if (key !in songs) {
                        val art = extractAppleArtworkUrl(attrs.optJSONObject("artwork"))
                        songs[key] = PlaylistEntry(
                            artist = artist,
                            title = title,
                            durationMs = attrs.optLong("durationInMillis", 0L).coerceAtLeast(0L),
                            coverUrl = art,
                            externalId = adamId?.let { "apple:$it" }
                        )
                    }
                }
            }
        }

        // JSON-LD fallback (<script type="application/ld+json"> with "@type": "MusicPlaylist")
        if (songs.isEmpty()) {
            val ldRegex = Regex(
                """<script[^>]*type="application/ld\+json"[^>]*>(.*?)</script>""",
                RegexOption.DOT_MATCHES_ALL
            )
            for (match in ldRegex.findAll(page)) {
                val obj = runCatching { JSONObject(match.groupValues[1].trim()) }.getOrNull() ?: continue
                val tracks = obj.optJSONArray("track") ?: continue
                for (i in 0 until tracks.length()) {
                    val t = tracks.optJSONObject(i) ?: continue
                    val title = cleanText(t.optString("name")) ?: continue
                    val artistObj = t.opt("byArtist")
                    val artist = when (artistObj) {
                        is JSONObject -> cleanText(artistObj.optString("name"))
                        is JSONArray -> cleanText(artistObj.optJSONObject(0)?.optString("name"))
                        is String -> cleanText(artistObj)
                        else -> null
                    }
                    val url = t.optString("url")
                    val adamId = url.substringAfterLast('/').takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                    val key = adamId ?: "$title|${artist.orEmpty()}"
                    if (key !in songs) {
                        songs[key] = PlaylistEntry(
                            artist = artist,
                            title = title,
                            durationMs = parseIsoDurationMs(t.optString("duration")),
                            externalId = adamId?.let { "apple:$it" }
                        )
                    }
                }
            }
        }

        val name = Regex(""""@type"\s*:\s*"MusicPlaylist"\s*,\s*"name"\s*:\s*"((?:[^"\\]|\\.)*)"""").find(page)?.groupValues?.get(1)
            ?.let { runCatching { JSONArray("[\"$it\"]").getString(0) }.getOrNull() }
            ?: Regex("""<meta property="og:title" content="([^"]*)"""").find(page)?.groupValues?.get(1)?.let(::unescape)
            ?: "Apple Music playlist"
        if (songs.isEmpty()) return Outcome.Problem("That Apple Music playlist has no songs that can be read.")
        return Outcome.Read(ParsedPlaylist(name, songs.values.toList()))
    }

    private fun extractAppleArtworkUrl(artwork: JSONObject?): String? {
        if (artwork == null) return null
        val raw = artwork.optJSONObject("dictionary")?.optString("url")?.takeIf { it.isNotBlank() }
            ?: artwork.optString("url").takeIf { it.isNotBlank() }
            ?: return null
        return raw
            .replace("{w}", "500")
            .replace("{h}", "500")
            .replace("{f}", "jpg")
            .replace("{c}", "bb")
    }

    private fun parseIsoDurationMs(iso: String): Long {
        val m = Regex("""PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?""").find(iso.trim()) ?: return 0L
        val h = m.groupValues[1].toLongOrNull() ?: 0L
        val min = m.groupValues[2].toLongOrNull() ?: 0L
        val s = m.groupValues[3].toLongOrNull() ?: 0L
        return ((h * 3600L) + (min * 60L) + s) * 1000L
    }

    private fun walk(node: Any?, visit: (JSONObject) -> Unit) {
        when (node) {
            is JSONObject -> {
                visit(node)
                for (key in node.keys()) walk(node.opt(key), visit)
            }
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), visit)
        }
    }

    private fun unescape(text: String): String = text
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")

    // ---- Deezer ------------------------------------------------------------------

    private const val MAX_DEEZER_ARTIST_ALBUMS = 200

    private fun deezer(rawLink: String, proxy: Proxy?): Outcome {
        val link = expandShortLink(rawLink, proxy)
        val path = runCatching { URI(link).path.orEmpty() }.getOrDefault("")
            .split('/').filter { it.isNotBlank() }
        val at = path.indexOfFirst { it in setOf("track", "album", "playlist", "artist") }
        if (at < 0 || at + 1 >= path.size) {
            return Outcome.Problem("That Deezer link isn't a track, album, playlist, or artist.")
        }
        val kind = path[at].lowercase()
        val id = path[at + 1].substringBefore('?').takeIf { it.isNotBlank() && it.all(Char::isDigit) }
            ?: return Outcome.Problem("That Deezer $kind link has no ID in it.")

        return when (kind) {
            "track" -> deezerTrack(id, proxy)
            "album" -> deezerAlbum(id, proxy)
            "playlist" -> deezerPlaylist(id, proxy)
            "artist" -> deezerArtist(id, proxy)
            else -> Outcome.Problem("That Deezer link isn't supported.")
        }
    }

    private fun deezerTrack(id: String, proxy: Proxy?): Outcome {
        val json = Http.get("https://api.deezer.com/track/$id", proxy = proxy)
            ?: return Outcome.Problem("Deezer didn't answer.")
        val obj = runCatching { JSONObject(json) }.getOrNull()
            ?: return Outcome.Problem("Deezer's response couldn't be read.")
        if (obj.has("error")) return Outcome.Problem("Deezer couldn't find that track.")
        val entry = parseDeezerTrackObject(obj, fallbackArtist = null, fallbackCover = null)
            ?: return Outcome.Problem("That Deezer track couldn't be read.")
        return Outcome.Read(ParsedPlaylist(entry.title, listOf(entry)))
    }

    private fun deezerAlbum(id: String, proxy: Proxy?): Outcome {
        val json = Http.get("https://api.deezer.com/album/$id", proxy = proxy)
            ?: return Outcome.Problem("Deezer didn't answer.")
        val obj = runCatching { JSONObject(json) }.getOrNull()
            ?: return Outcome.Problem("Deezer's response couldn't be read.")
        if (obj.has("error")) return Outcome.Problem("Deezer couldn't find that album.")
        val name = cleanText(obj.optString("title")) ?: "Deezer album"
        val cover = deezerCoverUrl(obj)
        val artist = cleanText(obj.optJSONObject("artist")?.optString("name"))
        val tracks = ArrayList(parseDeezerTracksJson(obj.optJSONObject("tracks")?.toString().orEmpty(), artist, cover))
        var nextUrl = obj.optJSONObject("tracks")?.optString("next")?.takeIf { it.startsWith("http") }
        while (nextUrl != null && tracks.size < MOST_SONGS) {
            val pageJson = Http.get(nextUrl, proxy = proxy) ?: break
            val pageObj = runCatching { JSONObject(pageJson) }.getOrNull() ?: break
            tracks += parseDeezerTracksJson(pageJson, artist, cover)
            nextUrl = pageObj.optString("next").takeIf { it.startsWith("http") && !pageObj.isNull("next") }
        }
        if (tracks.isEmpty()) return Outcome.Problem("That Deezer album has no songs that can be read.")
        return Outcome.Read(ParsedPlaylist(name, tracks))
    }

    private fun deezerPlaylist(id: String, proxy: Proxy?): Outcome {
        val json = Http.get("https://api.deezer.com/playlist/$id", proxy = proxy)
            ?: return Outcome.Problem("Deezer didn't answer.")
        val obj = runCatching { JSONObject(json) }.getOrNull()
            ?: return Outcome.Problem("Deezer's response couldn't be read.")
        if (obj.has("error")) return Outcome.Problem("Deezer couldn't find that playlist.")
        val name = cleanText(obj.optString("title")) ?: "Deezer playlist"
        val tracks = ArrayList(parseDeezerTracksJson(obj.optJSONObject("tracks")?.toString().orEmpty(), null, null))
        var nextUrl = obj.optJSONObject("tracks")?.optString("next")?.takeIf { it.startsWith("http") }
        while (nextUrl != null && tracks.size < MOST_SONGS) {
            val pageJson = Http.get(nextUrl, proxy = proxy) ?: break
            val pageObj = runCatching { JSONObject(pageJson) }.getOrNull() ?: break
            tracks += parseDeezerTracksJson(pageJson, null, null)
            nextUrl = pageObj.optString("next").takeIf { it.startsWith("http") && !pageObj.isNull("next") }
        }
        if (tracks.isEmpty()) return Outcome.Problem("That Deezer playlist has no songs that can be read.")
        return Outcome.Read(ParsedPlaylist(name, tracks))
    }

    private fun deezerArtist(id: String, proxy: Proxy?): Outcome {
        val artistJson = Http.get("https://api.deezer.com/artist/$id", proxy = proxy)
            ?: return Outcome.Problem("Deezer didn't answer.")
        val artistObj = runCatching { JSONObject(artistJson) }.getOrNull()
            ?: return Outcome.Problem("Deezer's response couldn't be read.")
        if (artistObj.has("error")) return Outcome.Problem("Deezer couldn't find that artist.")
        val artistName = cleanText(artistObj.optString("name")) ?: "Deezer artist"

        data class AlbumRef(val id: String, val coverUrl: String?)
        val albums = ArrayList<AlbumRef>()
        var nextAlbumsUrl: String? = "https://api.deezer.com/artist/$id/albums?limit=100"
        while (nextAlbumsUrl != null && albums.size < MAX_DEEZER_ARTIST_ALBUMS) {
            val pageJson = Http.get(nextAlbumsUrl, proxy = proxy) ?: break
            val pageObj = runCatching { JSONObject(pageJson) }.getOrNull() ?: break
            val data = pageObj.optJSONArray("data") ?: break
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val albumId = item.optLong("id", 0L).takeIf { it > 0L }?.toString() ?: continue
                if (albums.none { it.id == albumId }) {
                    albums += AlbumRef(albumId, deezerCoverUrl(item))
                }
            }
            nextAlbumsUrl = pageObj.optString("next").takeIf { it.startsWith("http") && !pageObj.isNull("next") }
        }

        val collected = ArrayList<PlaylistEntry>()
        if (albums.isNotEmpty()) {
            fun fetchAlbumTracks(album: AlbumRef): List<PlaylistEntry> {
                val list = ArrayList<PlaylistEntry>()
                var url: String? = "https://api.deezer.com/album/${album.id}/tracks?limit=100"
                while (url != null) {
                    val tracksJson = Http.get(url, proxy = proxy) ?: break
                    val pageObj = runCatching { JSONObject(tracksJson) }.getOrNull() ?: break
                    list += parseDeezerTracksJson(tracksJson, artistName, album.coverUrl)
                    url = pageObj.optString("next").takeIf { it.startsWith("http") && !pageObj.isNull("next") }
                }
                return list
            }
            val pool = Executors.newFixedThreadPool(minOf(4, albums.size))
            try {
                val futures = albums.map { album -> pool.submit(Callable { fetchAlbumTracks(album) }) }
                for (future in futures) {
                    runCatching { future.get() }.getOrNull()?.let { collected += it }
                }
            } finally {
                pool.shutdownNow()
            }
        }

        if (collected.isEmpty()) {
            val topJson = Http.get("https://api.deezer.com/artist/$id/top?limit=100", proxy = proxy)
            if (topJson != null) collected += parseDeezerTracksJson(topJson, artistName, null)
        }
        if (collected.isEmpty()) return Outcome.Problem("That Deezer artist has no tracks that can be read.")

        val deduped = DuplicateMatcher.filterAgainstLibrary(
            candidates = collected,
            library = emptyList(),
            artistOf = { it.artist },
            titleOf = { it.title },
            durationOf = { it.durationMs }
        ).toDownload
        return Outcome.Read(ParsedPlaylist(artistName, deduped))
    }

    internal fun parseDeezerTracksJson(
        json: String,
        fallbackArtist: String? = null,
        fallbackCover: String? = null
    ): List<PlaylistEntry> {
        val data = runCatching { JSONObject(json).optJSONArray("data") }.getOrNull() ?: return emptyList()
        val out = ArrayList<PlaylistEntry>(data.length())
        for (i in 0 until data.length()) {
            parseDeezerTrackObject(data.optJSONObject(i), fallbackArtist, fallbackCover)?.let { out += it }
        }
        return out
    }

    private fun parseDeezerTrackObject(
        obj: JSONObject?,
        fallbackArtist: String?,
        fallbackCover: String?
    ): PlaylistEntry? {
        if (obj == null) return null
        val title = cleanText(obj.optString("title")) ?: return null
        val artist = cleanText(obj.optJSONObject("artist")?.optString("name")) ?: fallbackArtist
        val durationMs = obj.optLong("duration", 0L).coerceAtLeast(0L) * 1000L
        val cover = obj.optJSONObject("album")?.let(::deezerCoverUrl) ?: fallbackCover
        val id = obj.optLong("id", 0L).takeIf { it > 0L }?.let { "deezer:$it" }
        return PlaylistEntry(
            artist = artist,
            title = title,
            durationMs = durationMs,
            coverUrl = cover,
            externalId = id
        )
    }

    private fun deezerCoverUrl(obj: JSONObject): String? =
        obj.optString("cover_xl").takeIf { it.startsWith("http") }
            ?: obj.optString("cover_big").takeIf { it.startsWith("http") }
            ?: obj.optString("cover_medium").takeIf { it.startsWith("http") }

    // ---- What yt-dlp listed ------------------------------------------------------

    /**
     * A YouTube playlist as songs. Music videos are mostly titled "Artist -
     * Song", so that is split where it is there; otherwise the channel is the
     * artist, without the " - Topic" YouTube Music puts on its channels.
     */
    fun fromVideos(name: String?, videos: List<YouTubeVideo>): ParsedPlaylist = ParsedPlaylist(
        name?.takeIf { it.isNotBlank() } ?: "YouTube playlist",
        videos.map { video ->
            val channel = video.channel.removeSuffix(" - Topic").removeSuffix("VEVO").trim()
                .takeUnless { it == "Unknown channel" || it.isBlank() }
            val dash = video.title.indexOf(" - ")
            val topic = video.channel.endsWith(" - Topic")
            val (artist, title) = if (!topic && dash > 0) {
                video.title.substring(0, dash).trim() to video.title.substring(dash + 3).trim()
            } else {
                channel to video.title.trim()
            }
            PlaylistEntry(artist, title, (video.durationSeconds ?: 0) * 1000L, video.watchUrl, externalId = video.id)
        }
    )

    /** The output of [PRINT_ARGUMENTS]: songs, and the list's name when yt-dlp gave it. */
    fun fromPrinted(output: String, fallbackName: String): ParsedPlaylist {
        var name: String? = null
        val entries = ArrayList<PlaylistEntry>()
        for (line in output.lineSequence()) {
            val parts = line.split('\t')
            if (parts.firstOrNull() == NAME_MARK) {
                name = parts.getOrNull(1)?.takeIf { it.isNotBlank() && it != "NA" }
                continue
            }
            if (parts.size < 3) continue
            val rawTitle = parts[0].trim().takeIf { it.isNotBlank() && it != "NA" } ?: continue
            val artist = parts[1].trim().takeIf { it.isNotBlank() && it != "NA" }
            // SoundCloud uploads are often titled "Artist - Song" whoever posted them.
            val dash = rawTitle.indexOf(" - ")
            val (who, title) = if (dash > 0) {
                rawTitle.substring(0, dash).trim() to rawTitle.substring(dash + 3).trim()
            } else {
                artist to rawTitle
            }
            val seconds = parts[2].trim().toDoubleOrNull() ?: 0.0
            val page = parts.getOrNull(3)?.trim()?.takeIf { it.startsWith("http") }
            entries += PlaylistEntry(who, title, (seconds * 1000).toLong(), page, externalId = page)
        }
        return ParsedPlaylist(name ?: fallbackName, entries)
    }
}
