package com.exo.musicplayer.data.download

import com.exo.musicplayer.data.net.Http
import com.exo.musicplayer.data.playlist.PlaylistLinks
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.net.URLEncoder

/**
 * Direct SoundCloud audio downloader using SoundCloud's own API v2 and CDN streams
 * (progressive MP3 / HLS MPEG-audio), without requiring yt-dlp or YouTube fallback.
 *
 * Flow:
 *  1. Expand mobile short links (`on.soundcloud.com/...`).
 *  2. Resolve the track via `https://api-v2.soundcloud.com/resolve?url=...&client_id=...`
 *     (refreshing `client_id` once automatically if SoundCloud rotated it).
 *  3. Select the best direct audio transcoding (`progressive` MP3 preferred, then `hls` MP3,
 *     then `progressive` Ogg/AAC), query the signed CDN URL (forwarding `track_authorization`
 *     when present), and stream directly to disk with real progress reporting.
 *  4. Return rich SoundCloud metadata (title, artist, album, year, genre, high-res `t500x500`
 *     artwork URL) so the caller can populate library tags and cover art cleanly.
 */
object SoundCloudDirectDownloader {

    data class TrackInfo(
        val title: String,
        val artist: String?,
        val album: String?,
        val genre: String?,
        val year: Int?,
        val artworkUrl: String?,
        val durationMs: Long?,
        val permalinkUrl: String,
        val isPreviewOnly: Boolean,
        val transcodings: List<Transcoding>,
        val trackAuthorization: String?
    )

    data class Transcoding(
        val url: String,
        val protocol: String,      // "progressive" or "hls"
        val mimeType: String,      // e.g. "audio/mpeg", "audio/ogg; codecs=\"opus\""
        val formatPreset: String,  // e.g. "mp3_1_0", "opus_0_0"
        val snipped: Boolean
    )

    sealed interface Result {
        data class Downloaded(
            val file: File,
            val info: TrackInfo
        ) : Result

        /** Resolved to a SoundCloud playlist/set rather than a single track (e.g. `on.soundcloud.com` set link). */
        data class IsPlaylist(val canonicalUrl: String) : Result

        /** Direct SoundCloud download failed with a human-readable reason. */
        data class Failed(
            val message: String,
            /** True when yt-dlp might still succeed (e.g. encrypted/fMP4-only transcoding). */
            val allowYtDlpFallback: Boolean = false
        ) : Result
    }

    private const val BROWSER =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    /**
     * Resolves and downloads a SoundCloud track directly into [workDir].
     *
     * Calls [onProgress] with `(percent 0..100, etaSeconds, statusLine)`.
     */
    fun download(
        rawUrl: String,
        workDir: File,
        proxy: Proxy? = null,
        onProgress: (percent: Float, etaSeconds: Long, line: String) -> Unit = { _, _, _ -> }
    ): Result {
        val link = normalizeUrl(PlaylistLinks.expandShortLink(rawUrl.trim(), proxy))
        var clientId = PlaylistLinks.resolveSoundCloudClientId(proxy, forceRefresh = false)
            ?: return Result.Failed(
                "Couldn't reach SoundCloud right now.",
                allowYtDlpFallback = true
            )

        val resolveBase = "https://api-v2.soundcloud.com/resolve?url=" + URLEncoder.encode(link, "UTF-8")
        var reply = runCatching {
            Http.exchange("$resolveBase&client_id=$clientId", "GET", emptyMap(), null, proxy, BROWSER, Http.Limits())
        }.getOrNull()

        if (reply != null && (reply.code == 401 || reply.code == 403)) {
            clientId = PlaylistLinks.resolveSoundCloudClientId(proxy, forceRefresh = true)
                ?: return Result.Failed("Couldn't reach SoundCloud right now.", allowYtDlpFallback = true)
            reply = runCatching {
                Http.exchange("$resolveBase&client_id=$clientId", "GET", emptyMap(), null, proxy, BROWSER, Http.Limits())
            }.getOrNull()
        }

        if (reply == null) {
            return Result.Failed("Couldn't reach SoundCloud. Check your internet connection.", allowYtDlpFallback = true)
        }
        if (reply.code == 404) {
            return Result.Failed("That SoundCloud track was not found or is private.", allowYtDlpFallback = false)
        }
        val body = reply.body
            ?: return Result.Failed("SoundCloud returned HTTP ${reply.code}.", allowYtDlpFallback = true)
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return Result.Failed("Couldn't read SoundCloud's response.", allowYtDlpFallback = true)

        when (json.optString("kind")) {
            "playlist" -> return Result.IsPlaylist(json.optString("permalink_url").ifBlank { link })
            "track" -> Unit
            else -> return Result.Failed("That SoundCloud link isn't a downloadable track.", allowYtDlpFallback = true)
        }

        val info = parseTrack(json, link)
            ?: return Result.Failed("Couldn't read that SoundCloud track's metadata.", allowYtDlpFallback = true)

        if (info.transcodings.isEmpty()) {
            return Result.Failed(
                if (info.isPreviewOnly) "This SoundCloud track is Go+ only and cannot be downloaded in full."
                else "SoundCloud didn't provide a playable stream for this track.",
                allowYtDlpFallback = !info.isPreviewOnly
            )
        }

        val chosen = pickBestTranscoding(info.transcodings)
            ?: return Result.Failed(
                "SoundCloud only offered an unsupported stream format for this track.",
                allowYtDlpFallback = true
            )

        val streamUrl = fetchSignedStreamUrl(chosen.url, clientId, info.trackAuthorization, proxy)
            ?: run {
                // Retry once with a refreshed client_id in case it rotated mid-flight.
                val freshId = PlaylistLinks.resolveSoundCloudClientId(proxy, forceRefresh = true)
                if (freshId != null && freshId != clientId) {
                    fetchSignedStreamUrl(chosen.url, freshId, info.trackAuthorization, proxy)
                } else {
                    null
                }
            }
            ?: return Result.Failed(
                "SoundCloud refused the audio stream request.",
                allowYtDlpFallback = true
            )

        workDir.mkdirs()
        val ext = extensionFor(chosen.mimeType)
        val baseName = sanitizeFilename(
            listOfNotNull(info.artist?.takeIf { it.isNotBlank() }, info.title).joinToString(" - ")
                .ifBlank { info.title }
        )
        val target = File(workDir, "$baseName.$ext")

        return try {
            val ok = if (chosen.protocol == "progressive") {
                downloadProgressive(streamUrl, target, proxy, onProgress)
            } else {
                downloadHlsAudio(streamUrl, target, proxy, onProgress)
            }
            if (!ok || !target.isFile || target.length() < 1024L) {
                runCatching { target.delete() }
                Result.Failed("SoundCloud audio download did not complete.", allowYtDlpFallback = true)
            } else {
                onProgress(100f, 0L, "Downloaded from SoundCloud")
                Result.Downloaded(target, info)
            }
        } catch (t: Throwable) {
            runCatching { target.delete() }
            Result.Failed(t.message ?: "SoundCloud download failed.", allowYtDlpFallback = true)
        }
    }

    /**
     * Searches SoundCloud's API v2 track index for [query] and returns the best full
     * (non-snipped) track `permalink_url`, or null if no strong match exists.
     */
    fun searchTrack(query: String, durationMs: Long? = null, proxy: Proxy? = null): String? {
        val cleaned = cleanSearchQuery(query)
        if (cleaned.isBlank()) return null

        var clientId = PlaylistLinks.resolveSoundCloudClientId(proxy, forceRefresh = false) ?: return null
        val encoded = URLEncoder.encode(cleaned, "UTF-8")
        val base = "https://api-v2.soundcloud.com/search/tracks?q=$encoded&limit=8"

        var reply = runCatching {
            Http.exchange("$base&client_id=$clientId", "GET", emptyMap(), null, proxy, BROWSER, Http.Limits())
        }.getOrNull()

        if (reply != null && (reply.code == 401 || reply.code == 403)) {
            clientId = PlaylistLinks.resolveSoundCloudClientId(proxy, forceRefresh = true) ?: return null
            reply = runCatching {
                Http.exchange("$base&client_id=$clientId", "GET", emptyMap(), null, proxy, BROWSER, Http.Limits())
            }.getOrNull()
        }

        val body = reply?.takeIf { it.code in 200..299 }?.body ?: return null
        return pickBestSearchMatch(body, cleaned, durationMs)
    }

    internal fun cleanSearchQuery(raw: String): String =
        raw.replace(BOILERPLATE_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

    internal fun pickBestSearchMatch(body: String, query: String, durationMs: Long? = null): String? = runCatching {
        val collection = JSONObject(body).optJSONArray("collection") ?: return null
        val cleanedQuery = cleanSearchQuery(query)
        val queryTokens = tokenizeForMatch(cleanedQuery)
        if (queryTokens.isEmpty()) return null
        val requestedModifiers = VARIANT_MODIFIERS.filter { it in queryTokens }

        var bestUrl: String? = null
        var bestScore = Double.NEGATIVE_INFINITY

        for (i in 0 until collection.length()) {
            val item = collection.optJSONObject(i) ?: continue
            val policy = item.optString("policy").trim().uppercase()
            if (policy == "SNIP" || policy == "BLOCK") continue

            val permalink = item.optString("permalink_url").trim().takeIf { it.startsWith("http") } ?: continue
            val transcodings = item.optJSONObject("media")?.optJSONArray("transcodings") ?: continue
            var hasFullStream = false
            for (j in 0 until transcodings.length()) {
                val t = transcodings.optJSONObject(j) ?: continue
                if (!t.optBoolean("snipped", false) && t.optString("url").isNotBlank()) {
                    hasFullStream = true
                    break
                }
            }
            if (!hasFullStream) continue

            val title = item.optString("title").trim()
            val username = item.optJSONObject("user")?.optString("username")?.trim().orEmpty()
            val candidateTokens = tokenizeForMatch("$title $username")
            if (candidateTokens.isEmpty()) continue

            val matches = queryTokens.count { it in candidateTokens }
            val overlap = matches.toDouble() / queryTokens.size
            if (overlap < 0.55) continue
            if (queryTokens.size >= 2 && matches < 2) continue

            val candDurationMs = item.optLong("duration", 0L).takeIf { it > 0L }
            if (durationMs != null && durationMs > 0L && candDurationMs != null) {
                val diffMs = kotlin.math.abs(candDurationMs - durationMs)
                if (diffMs > 75_000L) continue
            }

            var score = overlap * 100.0 + matches * 5.0
            for (mod in requestedModifiers) {
                score += if (mod in candidateTokens) 25.0 else -60.0
            }
            // Penalize extra variant modifiers when not requested in query.
            for (mod in VARIANT_MODIFIERS) {
                if (mod !in requestedModifiers && mod in candidateTokens) score -= 20.0
            }
            if (durationMs != null && durationMs > 0L && candDurationMs != null) {
                val diffMs = kotlin.math.abs(candDurationMs - durationMs)
                if (diffMs <= 20_000L) score += 20.0
                else score -= (diffMs / 5_000.0)
            }

            if (score > bestScore && score >= 50.0) {
                bestScore = score
                bestUrl = permalink
            }
        }
        bestUrl
    }.getOrNull()

    private fun tokenizeForMatch(text: String): Set<String> =
        text.lowercase()
            .replace(Regex("['’]"), "")
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotEmpty() && it !in SEARCH_FILLER }
            .toSet()

    private val BOILERPLATE_REGEX = Regex(
        """(?i)(\((?:official|lyric|lyrics|audio|music\s+video|visualizer|hd|4k|hq|mv)[^)]*\)|\[(?:official|lyric|lyrics|audio|music\s+video|visualizer|hd|4k|hq|mv)[^\]]*\]|\b(?:official\s+(?:music\s+)?(?:video|audio|visualizer)|lyric\s+video)\b)"""
    )
    private val MULTI_SPACE_REGEX = Regex("""\s+""")
    private val VARIANT_MODIFIERS = setOf("slowed", "sped", "reverb", "nightcore", "remix", "instrumental", "live", "acoustic")
    private val SEARCH_FILLER = setOf("x", "feat", "ft", "by", "w", "with", "and", "the", "a", "an", "official", "visualizer", "video", "audio")

    /**
     * Normalizes mobile `m.soundcloud.com` URLs to `soundcloud.com` and strips tracking
     * query parameters (`si`, `ref`, `p`, `c`, `utm_*`, `in`) while preserving `secret_token`.
     */
    internal fun normalizeUrl(rawUrl: String): String {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return rawUrl.trim()
        val host = uri.host?.lowercase() ?: return rawUrl.trim()
        val normalizedHost = if (host == "m.soundcloud.com" || host == "www.soundcloud.com") "soundcloud.com" else host
        val keptQuery = uri.rawQuery
            ?.split('&')
            ?.filter { param ->
                val key = param.substringBefore('=').lowercase()
                key == "secret_token"
            }
            ?.takeIf { it.isNotEmpty() }
            ?.joinToString("&")
        val path = uri.rawPath.orEmpty()
        return buildString {
            append(uri.scheme ?: "https")
            append("://")
            append(normalizedHost)
            append(path)
            if (!keptQuery.isNullOrEmpty()) {
                append('?')
                append(keptQuery)
            }
        }
    }

    /** Parses a SoundCloud API v2 `kind == "track"` JSON object. */
    internal fun parseTrack(json: JSONObject, fallbackUrl: String): TrackInfo? {
        val rawTitle = json.optString("title").trim().takeIf { it.isNotEmpty() } ?: return null
        val user = json.optJSONObject("user")
        val uploader = user?.optString("username")?.trim()?.takeIf { it.isNotEmpty() }
        val pub = json.optJSONObject("publisher_metadata")
        val pubArtist = pub?.optString("artist")?.trim()?.takeIf { it.isNotEmpty() }
        val pubAlbum = pub?.optString("album_title")?.trim()?.takeIf { it.isNotEmpty() }

        val (artist, title) = splitArtistAndTitle(rawTitle, pubArtist, uploader)
        val genre = json.optString("genre").trim().takeIf { it.isNotEmpty() }
        val year = extractYear(
            json.optString("release_date").ifBlank {
                json.optString("display_date").ifBlank { json.optString("created_at") }
            }
        )
        val rawArt = json.optString("artwork_url").trim().takeIf { it.isNotEmpty() }
            ?: user?.optString("avatar_url")?.trim()?.takeIf { it.isNotEmpty() }
        val artworkUrl = rawArt?.replace("-large.", "-t500x500.")
        val durationMs = json.optLong("duration", 0L).takeIf { it > 0L }
        val permalink = json.optString("permalink_url").trim().ifBlank { fallbackUrl }
        val policy = json.optString("policy").trim().uppercase()
        val isPreviewOnly = policy == "SNIP" || policy == "BLOCK"
        val trackAuth = json.optString("track_authorization").trim().takeIf { it.isNotEmpty() }

        val transcodings = ArrayList<Transcoding>()
        val media = json.optJSONObject("media")
        val arr = media?.optJSONArray("transcodings") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val url = item.optString("url").trim()
            if (url.isEmpty()) continue
            val fmt = item.optJSONObject("format")
            val protocol = fmt?.optString("protocol")?.trim()?.lowercase().orEmpty()
            val mime = fmt?.optString("mime_type")?.trim()?.lowercase().orEmpty()
            val preset = item.optString("preset").trim().lowercase()
            val snipped = item.optBoolean("snipped", false)
            if (protocol.isNotEmpty()) {
                transcodings += Transcoding(url, protocol, mime, preset, snipped)
            }
        }

        return TrackInfo(
            title = title,
            artist = artist,
            album = pubAlbum,
            genre = genre,
            year = year,
            artworkUrl = artworkUrl,
            durationMs = durationMs,
            permalinkUrl = permalink,
            isPreviewOnly = isPreviewOnly,
            transcodings = transcodings,
            trackAuthorization = trackAuth
        )
    }

    /**
     * Picks the best directly downloadable transcoding:
     *  1. Non-snipped progressive MP3 (single clean HTTPS file, best compatibility)
     *  2. Non-snipped HLS MP3 (raw MPEG frames concatenated directly into valid MP3)
     *  3. Non-snipped progressive Ogg/AAC/M4A
     *  4. Same priority order among snipped streams if all streams are preview-snipped
     */
    internal fun pickBestTranscoding(transcodings: List<Transcoding>): Transcoding? {
        if (transcodings.isEmpty()) return null
        val candidates = transcodings.filterNot { it.snipped }.ifEmpty { transcodings }

        fun score(t: Transcoding): Int {
            val isMp3 = "mpeg" in t.mimeType || "mp3" in t.formatPreset
            val isProgressive = t.protocol == "progressive"
            val isHls = t.protocol == "hls"
            val isOggOrAac = "ogg" in t.mimeType || "opus" in t.mimeType || "mp4" in t.mimeType || "aac" in t.mimeType
            return when {
                isProgressive && isMp3 -> 100
                isHls && isMp3 -> 80
                isProgressive && isOggOrAac -> 60
                isProgressive -> 50
                else -> -1 // Non-MP3 HLS (Opus/fMP4) needs container remuxing; let yt-dlp/ffmpeg handle if encountered.
            }
        }

        return candidates
            .map { it to score(it) }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first
    }

    internal fun splitArtistAndTitle(rawTitle: String, pubArtist: String?, uploader: String?): Pair<String?, String> {
        // SoundCloud uploads often format titles as "Artist - Song Title".
        val sep = rawTitle.indexOf(" - ")
        if (sep in 1 until rawTitle.length - 3) {
            val left = rawTitle.substring(0, sep).trim()
            val right = rawTitle.substring(sep + 3).trim()
            if (left.isNotEmpty() && right.isNotEmpty()) {
                return (pubArtist ?: left) to right
            }
        }
        return (pubArtist ?: uploader) to rawTitle
    }

    private fun extractYear(date: String): Int? =
        Regex("""\b(19\d{2}|20\d{2})\b""").find(date)?.groupValues?.getOrNull(1)?.toIntOrNull()

    private fun extensionFor(mimeType: String): String = when {
        "mpeg" in mimeType || "mp3" in mimeType -> "mp3"
        "opus" in mimeType || "ogg" in mimeType -> "ogg"
        "mp4" in mimeType || "aac" in mimeType -> "m4a"
        else -> "mp3"
    }

    private fun sanitizeFilename(name: String): String =
        name.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_")
            .trim()
            .take(160)
            .ifBlank { "soundcloud_track" }

    private fun fetchSignedStreamUrl(
        transcodingUrl: String,
        clientId: String,
        trackAuthorization: String?,
        proxy: Proxy?
    ): String? {
        val sep = if ('?' in transcodingUrl) "&" else "?"
        val fullUrl = buildString {
            append(transcodingUrl)
            append(sep)
            append("client_id=")
            append(URLEncoder.encode(clientId, "UTF-8"))
            if (!trackAuthorization.isNullOrBlank()) {
                append("&track_authorization=")
                append(URLEncoder.encode(trackAuthorization, "UTF-8"))
            }
        }
        val body = Http.get(fullUrl, mapOf("User-Agent" to BROWSER), proxy, Http.Limits(connectMs = 8_000, readMs = 15_000))
            ?: return null
        return runCatching { JSONObject(body).optString("url").trim().takeIf { it.startsWith("http") } }.getOrNull()
    }

    private fun openConnection(url: String, proxy: Proxy?): HttpURLConnection {
        val target = URL(url)
        val conn = (if (proxy != null) target.openConnection(proxy) else target.openConnection()) as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", BROWSER)
        conn.setRequestProperty("Accept", "*/*")
        return conn
    }

    internal fun downloadProgressive(
        streamUrl: String,
        target: File,
        proxy: Proxy?,
        onProgress: (Float, Long, String) -> Unit
    ): Boolean {
        val conn = openConnection(streamUrl, proxy)
        return try {
            if (conn.responseCode !in 200..299) return false
            val total = conn.contentLengthLong
            val startedAt = System.nanoTime()
            var copied = 0L
            var lastEmit = 0L
            conn.inputStream.use { input ->
                BufferedOutputStream(FileOutputStream(target), 64 * 1024).use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        copied += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 120L) {
                            lastEmit = now
                            val pct = if (total > 0L) (copied * 100f / total).coerceIn(0f, 99f) else 0f
                            val elapsedSec = ((System.nanoTime() - startedAt) / 1e9).coerceAtLeast(0.1)
                            val eta = if (total > 0L && copied > 0L) {
                                ((total - copied) / (copied / elapsedSec)).toLong().coerceAtLeast(0L)
                            } else 0L
                            onProgress(pct, eta, "Downloading from SoundCloud…")
                        }
                    }
                }
            }
            copied > 0L
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Parses an HLS `.m3u8` media playlist and streams every audio segment sequentially
     * into [target]. For SoundCloud `audio/mpeg` HLS streams, segments are raw MPEG frames
     * so concatenation yields a valid, standard MP3 file directly.
     */
    internal fun parseM3u8Segments(playlistText: String, playlistUrl: String): List<String> {
        val base = runCatching { URI(playlistUrl) }.getOrNull()
        val segments = ArrayList<String>()
        for (rawLine in playlistText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val resolved = when {
                line.startsWith("http://", true) || line.startsWith("https://", true) -> line
                base != null -> runCatching { base.resolve(line).toString() }.getOrNull() ?: line
                else -> line
            }
            segments += resolved
        }
        return segments
    }

    internal fun downloadHlsAudio(
        m3u8Url: String,
        target: File,
        proxy: Proxy?,
        onProgress: (Float, Long, String) -> Unit
    ): Boolean {
        val playlistText = Http.get(m3u8Url, mapOf("User-Agent" to BROWSER), proxy, Http.Limits(connectMs = 10_000, readMs = 15_000))
            ?: return false
        // Refuse encrypted HLS streams (EXT-X-KEY with METHOD != NONE) so caller can fall back cleanly.
        if (playlistText.contains("#EXT-X-KEY", ignoreCase = true) &&
            !playlistText.contains("METHOD=NONE", ignoreCase = true)
        ) {
            return false
        }
        val segments = parseM3u8Segments(playlistText, m3u8Url)
        if (segments.isEmpty()) return false

        val startedAt = System.nanoTime()
        var totalBytes = 0L
        BufferedOutputStream(FileOutputStream(target), 64 * 1024).use { out ->
            val buf = ByteArray(32 * 1024)
            for ((index, segUrl) in segments.withIndex()) {
                val conn = openConnection(segUrl, proxy)
                try {
                    if (conn.responseCode !in 200..299) return false
                    conn.inputStream.use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            totalBytes += n
                        }
                    }
                } finally {
                    conn.disconnect()
                }
                val done = index + 1
                val pct = (done * 100f / segments.size).coerceIn(0f, 99f)
                val elapsedSec = ((System.nanoTime() - startedAt) / 1e9).coerceAtLeast(0.1)
                val eta = ((segments.size - done) * (elapsedSec / done)).toLong().coerceAtLeast(0L)
                onProgress(pct, eta, "Downloading from SoundCloud ($done/${segments.size})…")
            }
        }
        return totalBytes > 0L
    }
}
