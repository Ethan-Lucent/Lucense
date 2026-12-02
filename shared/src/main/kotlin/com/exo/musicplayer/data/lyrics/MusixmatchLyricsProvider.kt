package com.exo.musicplayer.data.lyrics

import com.exo.musicplayer.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Opt-in user-authenticated Musixmatch lyrics provider.
 *
 * Anonymous `web-desktop-app-v1.0` tokens were turned into an anti-scraping
 * honeypot by Musixmatch (returning HTTP 200 with fake 4-second-spaced random
 * gibberish). Therefore this provider NEVER mints anonymous tokens: it stays
 * completely inactive (returns [LyricsFetch.NotFound] with zero network calls)
 * unless the user supplies their own Musixmatch `usertoken` in Settings.
 *
 * Even with a user token, every response passes three anti-decoy sanity checks:
 * 1. Track-title verification against `matcher.track.get` (rejects unrelated decoy songs).
 * 2. Timestamp range verification against `durationMs` (rejects late-offset dummy LRC).
 * 3. Synthetic constant-interval gibberish detection (rejects fake 4.00s pseudo-word traps).
 *
 * Bulk-safety: HTTP/JSON 401, 402, and 429 trigger a 60s local cooldown and
 * return [LyricsFetch.NotFound] without poisoning [com.exo.musicplayer.data.net.HttpTally].
 */
class MusixmatchLyricsProvider(
    private val tokenProvider: () -> String?,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val fetchUrl: (suspend (url: String) -> HttpReply)? = null
) : LyricsProvider {

    override val label = "Musixmatch"

    data class HttpReply(val code: Int, val body: String?)

    private val cookieJar = ConcurrentHashMap<String, String>()
    private val blockedUntilMs = AtomicLong(0L)

    override suspend fun fetch(
        title: String,
        artist: String?,
        album: String?,
        durationMs: Long
    ): LyricsFetch {
        val token = tokenProvider()?.trim().orEmpty()
        if (token.isEmpty()) return LyricsFetch.NotFound
        if (title.isBlank()) return LyricsFetch.NotFound
        if (nowMs() < blockedUntilMs.get()) return LyricsFetch.NotFound

        val url = buildMacroUrl(token, title, artist, album, durationMs)
        val reply = get(url)
        if (reply.code == 401 || reply.code == 402 || reply.code == 429) {
            enterCooldown()
            return LyricsFetch.NotFound
        }
        val body = reply.body ?: return LyricsFetch.NotFound
        return when (val parsed = parseMacroResponse(body, wantTitle = title, durationMs = durationMs)) {
            is MacroResult.Answer -> parsed.fetch
            MacroResult.Blocked -> {
                enterCooldown()
                LyricsFetch.NotFound
            }
            MacroResult.Decoy -> {
                enterCooldown()
                LyricsFetch.NotFound
            }
            MacroResult.TokenExpired -> {
                enterCooldown()
                LyricsFetch.NotFound
            }
        }
    }

    private fun enterCooldown() {
        blockedUntilMs.set(nowMs() + BLOCK_COOLDOWN_MS)
    }

    private fun buildMacroUrl(
        token: String,
        title: String,
        artist: String?,
        album: String?,
        durationMs: Long
    ): String = buildString {
        append(baseUrl)
        append("/macro.subtitles.get?format=json&namespace=lyrics_richsynched")
        append("&subtitle_format=lrc&app_id=").append(APP_ID)
        append("&usertoken=").append(encode(token))
        append("&q_track=").append(encode(title.trim()))
        if (!artist.isNullOrBlank()) append("&q_artist=").append(encode(artist.trim()))
        if (!album.isNullOrBlank()) append("&q_album=").append(encode(album.trim()))
        if (durationMs > 0L) append("&f_subtitle_length=").append(durationMs / 1_000L)
    }

    private suspend fun get(url: String): HttpReply {
        fetchUrl?.let { return it(url) }
        return getWithCookies(url)
    }

    /**
     * GET with manual redirect following + `Set-Cookie` capture (`AWSELB`),
     * respecting [Http.tally] and cooperative cancellation without reporting
     * Musixmatch rate-limits (401/402/429) as transport errors.
     */
    private suspend fun getWithCookies(startUrl: String): HttpReply = withContext(Dispatchers.IO) {
        if (Http.isAbandoned()) return@withContext HttpReply(0, null)
        var currentUrl = startUrl
        try {
            repeat(MAX_REDIRECTS + 1) {
                if (Http.isAbandoned()) return@withContext HttpReply(0, null)
                val conn = URI(currentUrl).toURL().openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = false
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.setRequestProperty("User-Agent", USER_AGENT)
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                val cookieHeader = cookieJar.entries.joinToString("; ") { "${it.key}=${it.value}" }
                if (cookieHeader.isNotEmpty()) conn.setRequestProperty("Cookie", cookieHeader)

                Http.trackOpen(conn)
                try {
                    val code = conn.responseCode
                    captureCookies(conn)
                    if (code in REDIRECT_CODES) {
                        val location = conn.getHeaderField("Location")?.trim()
                        if (location.isNullOrEmpty()) return@withContext HttpReply(code, null)
                        currentUrl = URI(currentUrl).resolve(location).toString()
                        return@repeat
                    }
                    if (code in 200..299) {
                        val body = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                        return@withContext HttpReply(code, body)
                    }
                    return@withContext HttpReply(code, null)
                } finally {
                    Http.trackClosed(conn)
                    conn.disconnect()
                }
            }
            HttpReply(0, null)
        } catch (_: Throwable) {
            HttpReply(0, null)
        }
    }

    private fun captureCookies(conn: HttpURLConnection) {
        val headers = conn.headerFields ?: return
        for ((key, values) in headers) {
            if (key != null && key.equals("Set-Cookie", ignoreCase = true) && values != null) {
                for (raw in values) {
                    val pair = raw.substringBefore(';').trim()
                    val eq = pair.indexOf('=')
                    if (eq > 0) {
                        cookieJar[pair.substring(0, eq).trim()] = pair.substring(eq + 1).trim()
                    }
                }
            }
        }
    }

    internal sealed class MacroResult {
        data class Answer(val fetch: LyricsFetch) : MacroResult()
        data object TokenExpired : MacroResult()
        data object Blocked : MacroResult()
        data object Decoy : MacroResult()
    }

    companion object {
        private const val DEFAULT_BASE_URL = "https://apic-desktop.musixmatch.com/ws/1.1"
        private const val APP_ID = "web-desktop-app-v1.0"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val MAX_REDIRECTS = 5
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        internal const val BLOCK_COOLDOWN_MS = 60_000L

        private val TIMESTAMP_RE = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        private val META_TAG_RE = Regex("""^\[[a-zA-Z#]+:.*]$""")
        private val PUNCT_RE = Regex("""[',?!.;:"()\-—]""")
        private val COMMERCIAL_FOOTER_RE = Regex(
            """\*{3,}\s*This Lyrics is NOT for Commercial use\s*\*{3,}.*""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )

        private fun encode(s: String): String =
            URLEncoder.encode(s, StandardCharsets.UTF_8.name())

        private fun normalize(s: String): String =
            s.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

        internal fun parseMacroResponse(
            jsonBody: String,
            wantTitle: String? = null,
            durationMs: Long = 0L
        ): MacroResult {
            val root = runCatching { JSONObject(jsonBody) }.getOrNull()
                ?: return MacroResult.Answer(LyricsFetch.NotFound)
            val message = root.optJSONObject("message")
                ?: return MacroResult.Answer(LyricsFetch.NotFound)
            val header = message.optJSONObject("header")
            val topStatus = header?.optInt("status_code", 200) ?: 200
            val hint = header?.optString("hint", "").orEmpty()

            if (topStatus == 401) {
                return if (hint.contains("captcha", ignoreCase = true) || hint.contains("limit", ignoreCase = true)) {
                    MacroResult.Blocked
                } else {
                    MacroResult.TokenExpired
                }
            }
            if (topStatus == 402 || topStatus == 429) return MacroResult.Blocked
            if (topStatus != 200) return MacroResult.Answer(LyricsFetch.NotFound)

            val calls = message.optJSONObject("body")?.optJSONObject("macro_calls")
                ?: return MacroResult.Answer(LyricsFetch.NotFound)

            val trackCall = calls.optJSONObject("matcher.track.get")?.optJSONObject("message")
            val trackStatus = trackCall?.optJSONObject("header")?.optInt("status_code", 200) ?: 200
            if (trackStatus == 401 || trackStatus == 402 || trackStatus == 429) return MacroResult.Blocked
            val trackObj = trackCall?.optJSONObject("body")?.optJSONObject("track")
            val instrumental = trackObj?.optInt("instrumental", 0) == 1

            // 1. Track-title verification: reject unrelated decoy tracks (e.g. hardcoded "NOKIA").
            val returnedTitle = trackObj?.optString("track_name")?.trim().orEmpty()
            if (!wantTitle.isNullOrBlank() && returnedTitle.isNotEmpty() && !titlesCompatible(wantTitle, returnedTitle)) {
                return MacroResult.Decoy
            }

            val subCall = calls.optJSONObject("track.subtitles.get")?.optJSONObject("message")
            val subStatus = subCall?.optJSONObject("header")?.optInt("status_code", 200) ?: 200
            if (subStatus == 401 || subStatus == 402 || subStatus == 429) return MacroResult.Blocked
            val subtitleBody = subCall?.optJSONObject("body")
                ?.optJSONArray("subtitle_list")
                ?.optJSONObject(0)
                ?.optJSONObject("subtitle")
                ?.optString("subtitle_body")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

            val lyrCall = calls.optJSONObject("track.lyrics.get")?.optJSONObject("message")
            val lyrStatus = lyrCall?.optJSONObject("header")?.optInt("status_code", 200) ?: 200
            if (lyrStatus == 401 || lyrStatus == 402 || lyrStatus == 429) return MacroResult.Blocked
            val lyricsObj = lyrCall?.optJSONObject("body")?.optJSONObject("lyrics")
            val lyricsInstrumental = lyricsObj?.optInt("instrumental", 0) == 1
            val rawPlain = lyricsObj?.optString("lyrics_body")?.trim()?.takeIf { it.isNotEmpty() }

            val cleanedPlain = rawPlain?.let(::cleanPlainLyrics)?.takeIf { it.isNotEmpty() }
            val cleanedSynced = subtitleBody?.let(::cleanSyncedLrc)?.takeIf { it.isNotEmpty() }

            // 2 & 3. Anti-gibberish decoy check (timestamp bounds + constant-interval synthetic pseudo-words).
            if (cleanedSynced != null && looksLikeDecoySynced(cleanedSynced, durationMs)) {
                return MacroResult.Decoy
            }

            val derivedPlain = cleanedPlain ?: cleanedSynced?.let(::stripLrcTimestamps)?.takeIf { it.isNotEmpty() }

            return when {
                derivedPlain != null -> MacroResult.Answer(LyricsFetch.Found(derivedPlain, cleanedSynced))
                instrumental || lyricsInstrumental -> MacroResult.Answer(LyricsFetch.Instrumental)
                else -> MacroResult.Answer(LyricsFetch.NotFound)
            }
        }

        internal fun titlesCompatible(wantTitle: String, gotTitle: String): Boolean {
            val w = normalize(wantTitle)
            val g = normalize(gotTitle)
            if (w.isEmpty() || g.isEmpty()) return true
            if (w == g || w.contains(g) || g.contains(w)) return true
            val wTokens = w.split(' ').filter { it.length >= 2 }.toSet()
            val gTokens = g.split(' ').filter { it.length >= 2 }.toSet()
            if (wTokens.isEmpty() || gTokens.isEmpty()) return true
            return wTokens.any { it in gTokens }
        }

        /**
         * Catches Musixmatch's synthetic honeypot responses such as:
         * `[10:28.00]Xiw jal nikiqa / [10:32.00]Poya kovus xijeq / [10:36.00]Qike jan jaruya`
         *
         * Rejects when:
         * - The first synced line begins past `durationMs + 30s` (when duration is known), OR
         * - At least 8 lines have >= 88% identical exact-integer-second intervals (e.g. every
         *   line exactly 4000 ms apart) with virtually zero repeated lines and almost no punctuation.
         */
        internal fun looksLikeDecoySynced(syncedLrc: String, durationMs: Long): Boolean {
            val timestamps = mutableListOf<Long>()
            val texts = mutableListOf<String>()
            for (line in syncedLrc.lineSequence()) {
                val match = TIMESTAMP_RE.find(line) ?: continue
                val mins = match.groupValues[1].toLongOrNull() ?: continue
                val secs = match.groupValues[2].toLongOrNull() ?: continue
                val fracRaw = match.groupValues[3]
                val ms = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                val text = TIMESTAMP_RE.replace(line, "").trim()
                if (text.isNotEmpty()) {
                    timestamps += (mins * 60_000L + secs * 1_000L + ms)
                    texts += text
                }
            }
            if (timestamps.isEmpty()) return false

            // Check 1: synced lyrics starting past the entire song's duration.
            if (durationMs > 30_000L && timestamps.first() > durationMs + 30_000L) {
                return true
            }

            // Check 2: synthetic constant-interval pseudo-word trap (e.g. exact 4.00s spacing).
            if (timestamps.size >= 8) {
                val deltas = LongArray(timestamps.size - 1) { i -> timestamps[i + 1] - timestamps[i] }
                val modeEntry = deltas.asList().groupingBy { it }.eachCount().maxByOrNull { it.value }
                if (modeEntry != null) {
                    val step = modeEntry.key
                    val stepRatio = modeEntry.value.toDouble() / deltas.size
                    val exactWholeSecond = step in 2_000L..10_000L && step % 1_000L == 0L
                    val uniqueRatio = texts.map { it.lowercase() }.toSet().size.toDouble() / texts.size
                    val punctRatio = texts.count { PUNCT_RE.containsMatchIn(it) }.toDouble() / texts.size
                    if (exactWholeSecond && stepRatio >= 0.88 && uniqueRatio >= 0.95 && punctRatio < 0.05) {
                        return true
                    }
                }
            }
            return false
        }

        private fun cleanPlainLyrics(raw: String): String =
            COMMERCIAL_FOOTER_RE.replace(raw, "")
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .lines()
                .map { it.trimEnd() }
                .dropLastWhile { it.isBlank() }
                .joinToString("\n")
                .trim()

        private fun cleanSyncedLrc(raw: String): String =
            raw.replace("\r\n", "\n")
                .replace('\r', '\n')
                .lineSequence()
                .map { it.trim() }
                .filter { line ->
                    line.isNotEmpty() &&
                        !META_TAG_RE.matches(line) &&
                        TIMESTAMP_RE.containsMatchIn(line) &&
                        TIMESTAMP_RE.replace(line, "").trim().isNotEmpty()
                }
                .joinToString("\n")

        private fun stripLrcTimestamps(lrc: String): String =
            lrc.lineSequence()
                .map { TIMESTAMP_RE.replace(it, "").trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
    }
}
