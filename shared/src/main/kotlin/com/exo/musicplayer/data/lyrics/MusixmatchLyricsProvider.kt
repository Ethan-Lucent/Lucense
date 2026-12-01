package com.exo.musicplayer.data.lyrics

import com.exo.musicplayer.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Musixmatch lyrics provider using the anonymous desktop API (`token.get` + `macro.subtitles.get`).
 *
 * Caches the anonymous `usertoken` in memory and refreshes only on expiration or 401.
 * Persists `Set-Cookie` headers (such as `AWSELB`) across redirects so Musixmatch's
 * load-balancer 301/302 cookie challenge never triggers a JDK redirect loop.
 *
 * Bulk-safety: Musixmatch aggressively issues captcha / rate-limit blocks (HTTP or JSON
 * status 401/402/429). When that happens, this provider enters a local cooldown and returns
 * [LyricsFetch.NotFound] instead of [LyricsFetch.Error] so Musixmatch's captcha never poisons
 * an entire bulk lyrics run as FAILED when LRCLIB, KuGou, and NetEase already answered.
 */
class MusixmatchLyricsProvider(
    private val fetcher: ((url: String, headers: Map<String, String>) -> String?)? = null,
    private val clock: LyricsClock = SYSTEM_LYRICS_CLOCK,
    private val baseUrl: String = DEFAULT_BASE_URL
) : LyricsProvider {

    override val label = "Musixmatch"

    private val tokenMutex = Mutex()
    private val cookies = ConcurrentHashMap<String, String>().apply {
        put("x-mxm-token-guid", "")
        put("AWSELB", "0")
    }
    @Volatile private var cachedToken: String? = null
    @Volatile private var tokenExpiresAtMs: Long = 0L
    @Volatile private var blockedUntilMs: Long = 0L

    override suspend fun fetch(
        title: String,
        artist: String?,
        album: String?,
        durationMs: Long
    ): LyricsFetch = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext LyricsFetch.NotFound
        if (clock() < blockedUntilMs) return@withContext LyricsFetch.NotFound

        var token = acquireToken(forceRefresh = false) ?: return@withContext LyricsFetch.NotFound

        for (attempt in 0..1) {
            val url = buildMacroUrl(baseUrl, token, title, artist, durationMs)
            val body = get(url) ?: return@withContext LyricsFetch.NotFound
            when (val parsed = parseMacroResponse(body)) {
                is MacroResult.Answer -> return@withContext parsed.fetch
                MacroResult.TokenExpired -> {
                    if (attempt == 0) {
                        token = acquireToken(forceRefresh = true) ?: return@withContext LyricsFetch.NotFound
                        continue
                    }
                    enterCooldown()
                    return@withContext LyricsFetch.NotFound
                }
                MacroResult.Blocked -> {
                    enterCooldown()
                    return@withContext LyricsFetch.NotFound
                }
            }
        }
        LyricsFetch.NotFound
    }

    private fun enterCooldown() {
        blockedUntilMs = clock() + BLOCK_COOLDOWN_MS
    }

    private suspend fun acquireToken(forceRefresh: Boolean): String? = tokenMutex.withLock {
        val now = clock()
        if (now < blockedUntilMs) return null
        if (!forceRefresh) {
            val existing = cachedToken
            if (existing != null && now < tokenExpiresAtMs) return existing
        }
        cachedToken = null
        val body = get("$baseUrl/token.get?app_id=$APP_ID") ?: return null
        val parsed = parseTokenResponse(body)
        if (parsed.blocked) {
            enterCooldown()
            return null
        }
        val token = parsed.token ?: return null
        cachedToken = token
        tokenExpiresAtMs = clock() + TOKEN_TTL_MS
        token
    }

    private fun get(url: String): String? {
        val custom = fetcher
        if (custom != null) return custom(url, HEADERS)
        return fetchWithCookies(url)
    }

    /**
     * GET with manual redirect following + `Set-Cookie` capture (fixes Musixmatch's
     * `AWSELB` redirect loop when no global CookieHandler is installed).
     */
    private fun fetchWithCookies(startUrl: String): String? {
        var currentUrl = startUrl
        for (hop in 0..MAX_REDIRECTS) {
            if (Http.isAbandoned()) return null
            val connection = runCatching { URL(currentUrl).openConnection() as HttpURLConnection }.getOrNull()
                ?: return null
            Http.trackOpen(connection)
            try {
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = Http.CONNECT_TIMEOUT_MS
                connection.readTimeout = Http.READ_TIMEOUT_MS
                HEADERS.forEach { (k, v) -> connection.setRequestProperty(k, v) }
                val cookieHeader = cookies.entries.joinToString("; ") { (k, v) -> "$k=$v" }
                if (cookieHeader.isNotEmpty()) connection.setRequestProperty("Cookie", cookieHeader)

                val code = connection.responseCode
                captureCookies(connection)

                if (code in 301..303 || code == 307 || code == 308) {
                    val location = connection.getHeaderField("Location")?.trim()
                    connection.disconnect()
                    if (location.isNullOrEmpty() || hop == MAX_REDIRECTS) return null
                    currentUrl = runCatching { URI(currentUrl).resolve(location).toString() }.getOrNull() ?: return null
                    continue
                }
                if (code == 401 || code == 402 || code == 429) {
                    connection.disconnect()
                    enterCooldown()
                    return null
                }
                if (code !in 200..299) {
                    connection.disconnect()
                    return null
                }
                return connection.inputStream.bufferedReader().use { it.readText() }
            } catch (_: IOException) {
                runCatching { connection.disconnect() }
                return null
            } finally {
                Http.trackClosed(connection)
            }
        }
        return null
    }

    private fun captureCookies(connection: HttpURLConnection) {
        val headers = connection.headerFields ?: return
        for ((key, values) in headers) {
            if (key == null || !key.equals("Set-Cookie", ignoreCase = true) || values == null) continue
            for (raw in values) {
                val pair = raw.substringBefore(';').trim()
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    cookies[pair.substring(0, eq).trim()] = pair.substring(eq + 1).trim()
                }
            }
        }
    }

    internal sealed interface MacroResult {
        data class Answer(val fetch: LyricsFetch) : MacroResult
        data object TokenExpired : MacroResult
        data object Blocked : MacroResult
    }

    internal data class TokenResult(val token: String?, val blocked: Boolean)

    internal companion object {
        private const val DEFAULT_BASE_URL = "https://apic-desktop.musixmatch.com/ws/1.1"
        private const val APP_ID = "web-desktop-app-v1.0"
        private const val INVALID_TOKEN = "UpgradeOnlyUpgradeOnlyUpgradeOnlyUpgradeOnly"
        private const val TOKEN_TTL_MS = 10 * 60_000L
        private const val MAX_REDIRECTS = 4
        internal const val BLOCK_COOLDOWN_MS = 60_000L

        private val HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
            "Origin" to "https://www.musixmatch.com",
            "Referer" to "https://www.musixmatch.com/"
        )

        private val TIMESTAMP_REGEX = Regex("""\[\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?]""")
        private val META_TAG_REGEX = Regex("""^\[[a-zA-Z#]+:.*]$""")
        private val COMMERCIAL_FOOTER = Regex(
            """\*{3,}\s*This Lyrics is NOT for Commercial use\s*\*{3,}[\s\S]*$""",
            RegexOption.IGNORE_CASE
        )

        internal fun buildMacroUrl(
            baseUrl: String,
            token: String,
            title: String,
            artist: String?,
            durationMs: Long
        ): String = buildString {
            append(baseUrl)
            append("/macro.subtitles.get")
            append("?format=json&namespace=lyrics_richsynched&subtitle_format=lrc")
            append("&app_id=").append(APP_ID)
            append("&usertoken=").append(URLEncoder.encode(token, "UTF-8"))
            append("&q_track=").append(URLEncoder.encode(title, "UTF-8"))
            if (!artist.isNullOrBlank()) {
                append("&q_artist=").append(URLEncoder.encode(artist, "UTF-8"))
            }
            if (durationMs > 0L) {
                append("&f_subtitle_length=").append(durationMs / 1000L)
                append("&f_subtitle_length_max_deviation=10")
            }
        }

        internal fun parseTokenResponse(raw: String): TokenResult {
            val root = runCatching { JSONObject(raw) }.getOrNull() ?: return TokenResult(null, blocked = false)
            val message = root.optJSONObject("message") ?: return TokenResult(null, blocked = false)
            val header = message.optJSONObject("header")
            val code = header?.optInt("status_code", 0) ?: 0
            if (code == 401 || code == 402 || code == 429) {
                return TokenResult(null, blocked = true)
            }
            if (code != 200) return TokenResult(null, blocked = false)
            val token = message.optJSONObject("body")?.optString("user_token")?.trim()
            if (token.isNullOrBlank() || token == INVALID_TOKEN) {
                return TokenResult(null, blocked = false)
            }
            return TokenResult(token, blocked = false)
        }

        internal fun parseMacroResponse(raw: String): MacroResult {
            val root = runCatching { JSONObject(raw) }.getOrNull()
                ?: return MacroResult.Answer(LyricsFetch.NotFound)
            val message = root.optJSONObject("message")
                ?: return MacroResult.Answer(LyricsFetch.NotFound)
            val header = message.optJSONObject("header")
            val topCode = header?.optInt("status_code", 0) ?: 0
            val hint = header?.optString("hint").orEmpty()

            if (topCode == 401) {
                return if (isCaptchaHint(hint)) MacroResult.Blocked else MacroResult.TokenExpired
            }
            if (topCode == 402 || topCode == 429) return MacroResult.Blocked
            if (topCode != 200) return MacroResult.Answer(LyricsFetch.NotFound)

            val calls = message.optJSONObject("body")?.optJSONObject("macro_calls")
                ?: return MacroResult.Answer(LyricsFetch.NotFound)

            // Check nested sub-call headers for captcha / rate-limit blocks or expired tokens.
            var sawExpired = false
            for (subKey in listOf("track.subtitles.get", "track.lyrics.get", "matcher.track.get")) {
                val subHeader = calls.optJSONObject(subKey)?.optJSONObject("message")?.optJSONObject("header") ?: continue
                val subCode = subHeader.optInt("status_code", 200)
                val subHint = subHeader.optString("hint").orEmpty()
                if (subCode == 402 || subCode == 429 || (subCode == 401 && isCaptchaHint(subHint))) {
                    return MacroResult.Blocked
                }
                if (subCode == 401) sawExpired = true
            }
            if (sawExpired) return MacroResult.TokenExpired

            var instrumental = false

            // 1. Matcher track metadata (instrumental flag).
            val trackObj = calls.optJSONObject("matcher.track.get")
                ?.optJSONObject("message")?.optJSONObject("body")?.optJSONObject("track")
            if (trackObj?.optInt("instrumental", 0) == 1) {
                instrumental = true
            }

            // 2. Synced LRC subtitles (`track.subtitles.get`).
            var synced: String? = null
            val subBody = calls.optJSONObject("track.subtitles.get")
                ?.optJSONObject("message")?.optJSONObject("body")
            val subList = subBody?.optJSONArray("subtitle_list")
            if (subList != null && subList.length() > 0) {
                val subObj = subList.optJSONObject(0)?.optJSONObject("subtitle")
                if (subObj != null) {
                    if (subObj.optInt("instrumental", 0) == 1) instrumental = true
                    synced = cleanSyncedLrc(subObj.optString("subtitle_body"))
                }
            }

            // 3. Plain lyrics (`track.lyrics.get`).
            var plain: String? = null
            val lyricsObj = calls.optJSONObject("track.lyrics.get")
                ?.optJSONObject("message")?.optJSONObject("body")?.optJSONObject("lyrics")
            if (lyricsObj != null) {
                if (lyricsObj.optInt("instrumental", 0) == 1) instrumental = true
                if (lyricsObj.optInt("restricted", 0) == 0) {
                    plain = cleanPlainLyrics(lyricsObj.optString("lyrics_body"))
                }
            }

            if (synced != null) {
                val derivedPlain = plain ?: stripLrcTimestamps(synced)
                return MacroResult.Answer(LyricsFetch.Found(derivedPlain, synced))
            }
            if (instrumental) {
                return MacroResult.Answer(LyricsFetch.Instrumental)
            }
            if (plain != null) {
                return MacroResult.Answer(LyricsFetch.Found(plain, null))
            }
            return MacroResult.Answer(LyricsFetch.NotFound)
        }

        private fun isCaptchaHint(hint: String): Boolean =
            hint.contains("captcha", ignoreCase = true) || hint.contains("limit", ignoreCase = true)

        private fun cleanSyncedLrc(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val lines = raw.replace("\r\n", "\n").replace('\r', '\n')
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !META_TAG_REGEX.matches(it) }
                .toList()
            if (lines.none { TIMESTAMP_REGEX.containsMatchIn(it) && it.replace(TIMESTAMP_REGEX, "").isNotBlank() }) {
                return null
            }
            return lines.joinToString("\n").takeIf { it.isNotBlank() }
        }

        private fun cleanPlainLyrics(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            return raw.replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace(COMMERCIAL_FOOTER, "")
                .replace(Regex("""\n{3,}"""), "\n\n")
                .trim()
                .takeIf { it.isNotBlank() }
        }

        private fun stripLrcTimestamps(lrc: String): String? = lrc.lineSequence()
            .map { it.replace(TIMESTAMP_REGEX, "").trim() }
            .filter { it.isNotEmpty() && !META_TAG_REGEX.matches(it) }
            .joinToString("\n")
            .takeIf { it.isNotBlank() }
    }
}
