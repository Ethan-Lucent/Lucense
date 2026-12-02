package com.exo.musicplayer.data.playlist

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
            else -> Service.OTHER
        }
    }

    /** Spotify, Apple Music and SoundCloud are read directly here; YouTube and other sites use yt-dlp. */
    fun readsDirectly(service: Service): Boolean =
        service == Service.SPOTIFY || service == Service.APPLE_MUSIC || service == Service.SOUNDCLOUD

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
            null -> Outcome.Problem("That isn't a link.")
            else -> Outcome.Problem("That link is read with yt-dlp, not here.")
        }
    }.getOrElse { Outcome.Problem("Couldn't read that page: ${it.message ?: it.javaClass.simpleName}") }

    private const val BROWSER =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    private val WHITESPACE = Regex("""[\s\u00A0]+""")

    internal fun cleanText(text: String?): String? =
        text?.replace(WHITESPACE, " ")?.trim()?.takeIf { it.isNotEmpty() }

    /** Follows HTTP redirects for mobile short links (`spotify.link`, `spoti.fi`, `on.soundcloud.com`). */
    fun expandShortLink(link: String, proxy: Proxy?): String {
        val host = runCatching { URI(link).host?.lowercase() }.getOrNull().orEmpty()
        if (host != "spotify.link" && host != "spoti.fi" && host != "on.soundcloud.com") return link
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
        val at = path.indexOfFirst { it == "playlist" || it == "album" || it == "track" }
        if (at < 0 || at + 1 >= path.size) {
            return Outcome.Problem("That Spotify link isn't a track, playlist or album.")
        }
        val kind = path[at]
        val id = path[at + 1].substringBefore('?')
        val page = Http.get("https://open.spotify.com/embed/$kind/$id", mapOf("User-Agent" to BROWSER), proxy)
            ?: return Outcome.Problem("Spotify didn't answer. A private playlist can't be read; make it public first.")
        val data = nextData(page) ?: return Outcome.Problem("Spotify's page has changed and couldn't be read.")
        val parsed = parseSpotifyEmbed(data, kind, id)
            ?: return Outcome.Problem("Spotify said that playlist doesn't exist, or isn't public.")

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
            entity.optJSONObject("coverArt")?.optJSONArray("sources")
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

    private fun soundcloud(rawLink: String, proxy: Proxy?): Outcome {
        val link = expandShortLink(rawLink, proxy)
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
            else -> Outcome.Problem("That SoundCloud link isn't a playlist or track.")
        }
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
            "playlist" in path -> applePlaylist(link, proxy)
            else -> Outcome.Problem("That Apple Music link isn't a song, album, or playlist.")
        }
    }

    internal fun extractAppleNumericId(pathSegments: List<String>): String? =
        pathSegments.asReversed()
            .map { it.removePrefix("id") }
            .firstOrNull { it.isNotEmpty() && it.all(Char::isDigit) }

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
