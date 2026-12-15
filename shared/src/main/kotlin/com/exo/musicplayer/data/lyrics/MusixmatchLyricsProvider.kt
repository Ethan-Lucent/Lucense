package com.exo.musicplayer.data.lyrics

import com.exo.musicplayer.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.abs

/**
 * Opt-in user-authenticated Musixmatch lyrics provider.
 *
 * Legacy `apic-desktop.musixmatch.com` endpoints now return hardcoded "NOKIA" /
 * 4-second synthetic gibberish decoys. Modern web lookups against
 * `www.musixmatch.com/ws/1.1` with `app_id=mxm-com-v1.0` require the user's own
 * personal `usertoken` plus a per-URL HMAC-SHA256 signature (`signature_protocol=sha256`).
 *
 * This provider never mints anonymous tokens: it returns [LyricsFetch.NotFound]
 * with zero network calls unless the user supplies a `usertoken` in Settings.
 *
 * Bulk-safety: HTTP/JSON 401, 402, and 429 trigger a 60s local cooldown for that
 * token and return [LyricsFetch.NotFound] without poisoning [com.exo.musicplayer.data.net.HttpTally].
 * Changing the token immediately clears any active cooldown.
 */
@OptIn(ExperimentalEncodingApi::class)
class MusixmatchLyricsProvider(
    private val tokenProvider: () -> String?,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val utcDateProvider: () -> String = ::currentUtcDate,
    signingKey: String = DEFAULT_SIGNING_KEY,
    private val fetchUrl: (suspend (url: String) -> HttpReply)? = null
) : LyricsProvider {

    override val label = "Musixmatch"

    data class HttpReply(val code: Int, val body: String?)

    sealed class TokenCheckResult {
        data object Valid : TokenCheckResult()
        data class Invalid(val reason: String) : TokenCheckResult()
        data class NetworkError(val reason: String) : TokenCheckResult()
    }

    internal data class SearchCandidate(
        val commontrackId: Long,
        val trackId: Long,
        val title: String,
        val artist: String,
        val album: String,
        val lengthSec: Int,
        val rating: Int,
        val hasSubtitles: Boolean,
        val hasLyrics: Boolean,
        val instrumental: Boolean,
        val restricted: Boolean
    )

    private val cookieJar = ConcurrentHashMap<String, String>()
    private val blockedUntilMs = AtomicLong(0L)
    private val lastToken = AtomicReference("")
    private val signingKeyRef = AtomicReference(signingKey)
    private val lastKeyRefreshMs = AtomicLong(0L)

    override suspend fun fetch(
        title: String,
        artist: String?,
        album: String?,
        durationMs: Long
    ): LyricsFetch {
        val token = cleanToken(tokenProvider())
        if (token.isEmpty()) return LyricsFetch.NotFound
        if (token != lastToken.getAndSet(token)) {
            blockedUntilMs.set(0L)
            cookieJar.clear()
        }
        if (title.isBlank()) return LyricsFetch.NotFound
        if (nowMs() < blockedUntilMs.get()) return LyricsFetch.NotFound

        val searchReply = signedGet { buildTrackSearchUrl(token, title, artist, pageSize = 10) }
        val searchStatus = extractStatusCode(searchReply)
        if (isRateOrAuthBlock(searchStatus)) {
            enterCooldown()
            return LyricsFetch.NotFound
        }
        val searchBody = searchReply.body ?: return LyricsFetch.NotFound
        val candidates = parseTrackSearch(searchBody)
        val best = pickBestTrack(candidates, wantTitle = title, wantArtist = artist, durationMs = durationMs)
            ?: return LyricsFetch.NotFound

        if (best.instrumental && !best.hasSubtitles && !best.hasLyrics) {
            return LyricsFetch.Instrumental
        }

        var sawInstrumental = best.instrumental

        if (best.hasSubtitles) {
            val subReply = signedGet {
                buildTrackAssetUrl("track.subtitles.get", token, best.commontrackId, best.trackId, synced = true)
            }
            val subStatus = extractStatusCode(subReply)
            if (isRateOrAuthBlock(subStatus)) {
                enterCooldown()
                return LyricsFetch.NotFound
            }
            val subParsed = subReply.body?.let { parseSubtitlesResponse(it, durationMs) }
            if (subParsed != null) {
                when (subParsed) {
                    is SubtitlesParse.Synced -> return LyricsFetch.Found(
                        plain = stripLrcTimestamps(subParsed.lrc),
                        synced = subParsed.lrc
                    )
                    SubtitlesParse.Instrumental -> sawInstrumental = true
                    SubtitlesParse.Decoy -> {
                        enterCooldown()
                        return LyricsFetch.NotFound
                    }
                    SubtitlesParse.Empty -> Unit
                }
            }
        }

        if (best.hasLyrics) {
            val lyrReply = signedGet {
                buildTrackAssetUrl("track.lyrics.get", token, best.commontrackId, best.trackId, synced = false)
            }
            val lyrStatus = extractStatusCode(lyrReply)
            if (isRateOrAuthBlock(lyrStatus)) {
                enterCooldown()
                return LyricsFetch.NotFound
            }
            val lyrParsed = lyrReply.body?.let(::parseLyricsResponse)
            when (lyrParsed) {
                is PlainLyricsParse.Text -> return LyricsFetch.Found(plain = lyrParsed.plain, synced = null)
                PlainLyricsParse.Instrumental -> sawInstrumental = true
                PlainLyricsParse.Empty, null -> Unit
            }
        }

        return if (sawInstrumental) LyricsFetch.Instrumental else LyricsFetch.NotFound
    }

    /**
     * Checks whether [rawToken] works right now against Musixmatch without leaving
     * any failure cooldown active for subsequent playback lookups.
     */
    suspend fun verifyToken(rawToken: String): TokenCheckResult {
        val token = cleanToken(rawToken)
        if (token.isEmpty()) return TokenCheckResult.Invalid("Paste a Musixmatch usertoken first.")

        val reply = signedGet { buildTrackSearchUrl(token, "Starboy", "The Weeknd", pageSize = 1) }
        val status = extractStatusCode(reply)
        return when {
            reply.code == 0 -> TokenCheckResult.NetworkError("Couldn't reach Musixmatch.")
            status == 429 -> TokenCheckResult.Invalid("Rate limited (429) — wait a minute and try again.")
            status == 401 && extractHint(reply.body).contains("invalid_signature", ignoreCase = true) ->
                TokenCheckResult.NetworkError("Request signature rejected by Musixmatch — please try again later.")
            status == 401 || status == 402 ->
                TokenCheckResult.Invalid("Token rejected (HTTP $status) — paste your mxm-com-v1.0 usertoken.")
            reply.code !in 200..299 ->
                TokenCheckResult.NetworkError("Musixmatch returned HTTP ${reply.code}.")
            else -> {
                val tracks = reply.body?.let(::parseTrackSearch).orEmpty()
                if (tracks.any { titlesCompatible("Starboy", it.title) }) {
                    blockedUntilMs.set(0L)
                    TokenCheckResult.Valid
                } else {
                    TokenCheckResult.Invalid("Unexpected response from Musixmatch — token may be invalid or throttled.")
                }
            }
        }
    }

    private fun enterCooldown() {
        blockedUntilMs.set(nowMs() + BLOCK_COOLDOWN_MS)
    }

    private suspend fun signedGet(buildUnsignedUrl: () -> String): HttpReply {
        val unsigned = buildUnsignedUrl()
        val first = get(signUrl(unsigned, signingKeyRef.get(), utcDateProvider()))
        if (first.code == 401 &&
            extractHint(first.body).contains("invalid_signature", ignoreCase = true) &&
            fetchUrl == null &&
            baseUrl == DEFAULT_BASE_URL &&
            refreshSigningKeyIfDue()
        ) {
            return get(signUrl(unsigned, signingKeyRef.get(), utcDateProvider()))
        }
        return first
    }

    private suspend fun refreshSigningKeyIfDue(): Boolean {
        val now = nowMs()
        val prev = lastKeyRefreshMs.get()
        if (now - prev < KEY_REFRESH_COOLDOWN_MS) return false
        if (!lastKeyRefreshMs.compareAndSet(prev, now)) return false

        val fresh = discoverWebSigningKey() ?: return false
        signingKeyRef.set(fresh)
        return true
    }

    private suspend fun discoverWebSigningKey(): String? = withContext(Dispatchers.IO) {
        if (Http.isAbandoned()) return@withContext null
        try {
            val home = getRawText("https://www.musixmatch.com/") ?: return@withContext null
            val chunks = JS_CHUNK_URL_RE.findAll(home).map { it.value }.distinct().toList()
            for (chunkUrl in chunks) {
                if (Http.isAbandoned()) return@withContext null
                val js = getRawText(chunkUrl) ?: continue
                val match = CLIENT_KEY_RE.find(js) ?: continue
                val decoded = runCatching {
                    String(Base64.Default.decode(match.groupValues[1].reversed()), StandardCharsets.UTF_8)
                }.getOrNull()
                if (!decoded.isNullOrBlank()) return@withContext decoded
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun getRawText(url: String): String? {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        conn.connectTimeout = CONNECT_TIMEOUT_MS
        conn.readTimeout = READ_TIMEOUT_MS
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.setRequestProperty("Accept", "*/*")
        Http.trackOpen(conn)
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } finally {
            Http.trackClosed(conn)
            conn.disconnect()
        }
    }

    private fun buildTrackSearchUrl(
        token: String,
        title: String,
        artist: String?,
        pageSize: Int
    ): String = buildString {
        append(baseUrl)
        append("/track.search?format=json")
        append("&app_id=").append(APP_ID)
        append("&usertoken=").append(encode(token))
        append("&q_track=").append(encode(title.trim()))
        if (!artist.isNullOrBlank()) append("&q_artist=").append(encode(artist.trim()))
        append("&s_track_rating=desc")
        append("&page_size=").append(pageSize)
    }

    private fun buildTrackAssetUrl(
        endpoint: String,
        token: String,
        commontrackId: Long,
        trackId: Long,
        synced: Boolean
    ): String = buildString {
        append(baseUrl)
        append('/').append(endpoint)
        append("?format=json")
        append("&app_id=").append(APP_ID)
        append("&usertoken=").append(encode(token))
        if (commontrackId > 0L) {
            append("&commontrack_id=").append(commontrackId)
        } else {
            append("&track_id=").append(trackId)
        }
        if (synced) append("&subtitle_format=lrc")
    }

    private suspend fun get(url: String): HttpReply {
        fetchUrl?.let { return it(url) }
        return getWithCookies(url)
    }

    /**
     * GET with manual redirect following + `Set-Cookie` capture (`AWSELB`),
     * respecting [Http.tally] and cooperative cancellation without reporting
     * Musixmatch rate-limits (401/402/429) as transport errors.
     *
     * Uses `java.net.http.HttpClient` via reflection on JDK 11+ / Desktop (and
     * Android 13+) because OpenJDK's `HttpURLConnection` silently strips
     * `Sec-Fetch-*` headers unless `-Dsun.net.http.allowRestrictedHeaders=true`
     * is set before class initialization. Falls back to `HttpURLConnection` on
     * Android API 24–32 where OkHttp-backed `HttpURLConnection` sends them natively.
     */
    private suspend fun getWithCookies(startUrl: String): HttpReply = withContext(Dispatchers.IO) {
        if (Http.isAbandoned()) return@withContext HttpReply(0, null)
        var currentUrl = startUrl
        try {
            repeat(MAX_REDIRECTS + 1) {
                if (Http.isAbandoned()) return@withContext HttpReply(0, null)
                val headers = buildRequestHeaders()
                val raw = JdkHttpClient.send(currentUrl, headers, READ_TIMEOUT_MS.toLong())
                    ?: sendViaUrlConnection(currentUrl, headers)
                    ?: return@withContext HttpReply(0, null)

                parseAndStoreCookies(raw.setCookies)
                val code = raw.statusCode
                if (code in REDIRECT_CODES) {
                    val location = raw.location?.trim()
                    if (location.isNullOrEmpty()) return@withContext HttpReply(code, null)
                    currentUrl = URI(currentUrl).resolve(location).toString()
                    return@repeat
                }
                return@withContext HttpReply(code, raw.body)
            }
            HttpReply(0, null)
        } catch (_: Throwable) {
            HttpReply(0, null)
        }
    }

    private fun buildRequestHeaders(): LinkedHashMap<String, String> = LinkedHashMap<String, String>().apply {
        put("User-Agent", USER_AGENT)
        put("Accept", "application/json")
        put("Accept-Language", "en-US,en;q=0.9")
        put("Referer", "https://www.musixmatch.com/")
        put("X-Mxm-App-Version", WEB_APP_VERSION)
        put("Sec-Fetch-Dest", "empty")
        put("Sec-Fetch-Mode", "cors")
        put("Sec-Fetch-Site", "same-origin")
        val cookieHeader = cookieJar.entries.joinToString("; ") { "${it.key}=${it.value}" }
        if (cookieHeader.isNotEmpty()) put("Cookie", cookieHeader)
    }

    private fun sendViaUrlConnection(currentUrl: String, headers: Map<String, String>): RawHttpResponse? {
        val conn = URI(currentUrl).toURL().openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.connectTimeout = CONNECT_TIMEOUT_MS
        conn.readTimeout = READ_TIMEOUT_MS
        for ((k, v) in headers) conn.setRequestProperty(k, v)
        conn.setRequestProperty("Origin", "https://www.musixmatch.com")

        Http.trackOpen(conn)
        return try {
            val code = conn.responseCode
            val cookies = mutableListOf<String>()
            conn.headerFields?.forEach { (key, values) ->
                if (key != null && key.equals("Set-Cookie", ignoreCase = true) && values != null) {
                    cookies += values
                }
            }
            val location = conn.getHeaderField("Location")
            val body = when {
                code in REDIRECT_CODES -> null
                code in 200..299 -> conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                else -> runCatching {
                    conn.errorStream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }
                }.getOrNull()
            }
            RawHttpResponse(code, body, location, cookies)
        } finally {
            Http.trackClosed(conn)
            conn.disconnect()
        }
    }

    private fun parseAndStoreCookies(values: List<String>) {
        for (raw in values) {
            val pair = raw.substringBefore(';').trim()
            val eq = pair.indexOf('=')
            if (eq > 0) {
                cookieJar[pair.substring(0, eq).trim()] = pair.substring(eq + 1).trim()
            }
        }
    }

    private data class RawHttpResponse(
        val statusCode: Int,
        val body: String?,
        val location: String?,
        val setCookies: List<String>
    )

    private object JdkHttpClient {
        private val runtime: RuntimeRefs? by lazy { initRuntime() }

        private class RuntimeRefs(
            val client: Any,
            val durationOfMillis: java.lang.reflect.Method,
            val newReqBuilder: java.lang.reflect.Method,
            val reqTimeout: java.lang.reflect.Method,
            val reqHeader: java.lang.reflect.Method,
            val reqGet: java.lang.reflect.Method,
            val reqBuild: java.lang.reflect.Method,
            val send: java.lang.reflect.Method,
            val stringHandler: Any,
            val respStatusCode: java.lang.reflect.Method,
            val respBody: java.lang.reflect.Method,
            val respHeaders: java.lang.reflect.Method,
            val headersAllValues: java.lang.reflect.Method
        )

        private fun initRuntime(): RuntimeRefs? = runCatching {
            val clientClass = Class.forName("java.net.http.HttpClient")
            val builderClass = Class.forName("java.net.http.HttpClient\$Builder")
            val redirectClass = Class.forName("java.net.http.HttpClient\$Redirect")
            val reqClass = Class.forName("java.net.http.HttpRequest")
            val reqBuilderClass = Class.forName("java.net.http.HttpRequest\$Builder")
            val respClass = Class.forName("java.net.http.HttpResponse")
            val bodyHandlerClass = Class.forName("java.net.http.HttpResponse\$BodyHandler")
            val bodyHandlersClass = Class.forName("java.net.http.HttpResponse\$BodyHandlers")
            val headersClass = Class.forName("java.net.http.HttpHeaders")
            val durationClass = Class.forName("java.time.Duration")

            val durationOfMillis = durationClass.getMethod("ofMillis", Long::class.javaPrimitiveType)
            val neverRedirect = redirectClass.getField("NEVER").get(null)
            val builder = clientClass.getMethod("newBuilder").invoke(null)
            val dynamicProxy = object : ProxySelector() {
                override fun select(uri: URI): List<Proxy> =
                    ProxySelector.getDefault()?.select(uri) ?: listOf(Proxy.NO_PROXY)

                override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
                    ProxySelector.getDefault()?.connectFailed(uri, sa, ioe)
                }
            }
            builderClass.getMethod("proxy", ProxySelector::class.java).invoke(builder, dynamicProxy)
            builderClass.getMethod("followRedirects", redirectClass).invoke(builder, neverRedirect)
            builderClass.getMethod("connectTimeout", durationClass)
                .invoke(builder, durationOfMillis.invoke(null, CONNECT_TIMEOUT_MS.toLong()))
            val client = builderClass.getMethod("build").invoke(builder)

            val stringHandler = bodyHandlersClass.getMethod("ofString", Charset::class.java)
                .invoke(null, StandardCharsets.UTF_8)

            RuntimeRefs(
                client = client,
                durationOfMillis = durationOfMillis,
                newReqBuilder = reqClass.getMethod("newBuilder", URI::class.java),
                reqTimeout = reqBuilderClass.getMethod("timeout", durationClass),
                reqHeader = reqBuilderClass.getMethod("header", String::class.java, String::class.java),
                reqGet = reqBuilderClass.getMethod("GET"),
                reqBuild = reqBuilderClass.getMethod("build"),
                send = clientClass.getMethod("send", reqClass, bodyHandlerClass),
                stringHandler = stringHandler,
                respStatusCode = respClass.getMethod("statusCode"),
                respBody = respClass.getMethod("body"),
                respHeaders = respClass.getMethod("headers"),
                headersAllValues = headersClass.getMethod("allValues", String::class.java)
            )
        }.getOrNull()

        @Suppress("UNCHECKED_CAST")
        fun send(url: String, headers: Map<String, String>, readTimeoutMs: Long): RawHttpResponse? {
            val r = runtime ?: return null
            val rb = r.newReqBuilder.invoke(null, URI.create(url))
            r.reqTimeout.invoke(rb, r.durationOfMillis.invoke(null, readTimeoutMs))
            for ((k, v) in headers) r.reqHeader.invoke(rb, k, v)
            r.reqGet.invoke(rb)
            val req = r.reqBuild.invoke(rb)
            val resp = r.send.invoke(r.client, req, r.stringHandler)
            val code = r.respStatusCode.invoke(resp) as Int
            val body = r.respBody.invoke(resp) as? String
            val hdrs = r.respHeaders.invoke(resp)
            val cookies = r.headersAllValues.invoke(hdrs, "Set-Cookie") as? List<String> ?: emptyList()
            val location = (r.headersAllValues.invoke(hdrs, "Location") as? List<String>)?.firstOrNull()
            return RawHttpResponse(code, body, location, cookies)
        }
    }

    internal sealed class SubtitlesParse {
        data class Synced(val lrc: String) : SubtitlesParse()
        data object Instrumental : SubtitlesParse()
        data object Decoy : SubtitlesParse()
        data object Empty : SubtitlesParse()
    }

    internal sealed class PlainLyricsParse {
        data class Text(val plain: String) : PlainLyricsParse()
        data object Instrumental : PlainLyricsParse()
        data object Empty : PlainLyricsParse()
    }

    companion object {
        private const val DEFAULT_BASE_URL = "https://www.musixmatch.com/ws/1.1"
        private const val APP_ID = "mxm-com-v1.0"
        private const val WEB_APP_VERSION = "1.43.4"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val MAX_REDIRECTS = 5
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        internal const val BLOCK_COOLDOWN_MS = 60_000L
        private const val KEY_REFRESH_COOLDOWN_MS = 10 * 60_000L

        internal val DEFAULT_SIGNING_KEY: String = String(
            Base64.Default.decode("=kDOwEjNyMmM4gDZlVGM4ATM2EWYmFDNjNmM5EDZ3IjZ".reversed()),
            StandardCharsets.UTF_8
        )

        private val JS_CHUNK_URL_RE = Regex("""https://s\.mxmcdn\.net/[^"\s]+\.js""")
        private val CLIENT_KEY_RE = Regex("""Buffer\.from\("([^"]+)"\.split\(""\)\.reverse\(\)\.join\(""\),"base64"\)""")
        private val KEY_VALUE_PREFIX_RE = Regex("""^["']?[A-Za-z0-9._-]+["']?\s*:\s*(.+)$""")
        private val PARAM_TOKEN_PREFIX_RE = Regex("""^(?:user[-_]?token|musixmatchUserToken)\s*=\s*([^&;\s]+)""", RegexOption.IGNORE_CASE)

        private val TIMESTAMP_RE = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        private val META_TAG_RE = Regex("""^\[[a-zA-Z#]+:.*]$""")
        private val PUNCT_RE = Regex("""[',?!.;:"()\-—]""")
        private val ALT_VERSION_WORDS = listOf(
            "remix", "live", "karaoke", "instrumental", "acoustic",
            "sped up", "slowed", "reverb", "cover", "tribute", "nightcore", "8d"
        )
        private val COMMERCIAL_FOOTER_RE = Regex(
            """\*{3,}\s*This Lyrics is NOT for Commercial use\s*\*{3,}.*""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )

        /**
         * Strips whitespace, quotes, trailing punctuation, and copied DevTools labels
         * such as `mxm-com-v1.0:"..."` so pasted tokens work verbatim.
         */
        fun cleanToken(raw: String?): String {
            var s = raw?.trim().orEmpty()
            if (s.isEmpty()) return ""
            s = s.trimEnd(',', ';')
            KEY_VALUE_PREFIX_RE.find(s)?.let { s = it.groupValues[1].trim() }
            PARAM_TOKEN_PREFIX_RE.find(s)?.let { s = it.groupValues[1].trim() }
            s = s.trim('"', '\'', ' ')
            return s
        }

        internal fun currentUtcDate(): String {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
            return String.format(
                Locale.US,
                "%04d%02d%02d",
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH)
            )
        }

        internal fun signUrl(
            unsignedUrl: String,
            signingKey: String = DEFAULT_SIGNING_KEY,
            utcDate: String = currentUtcDate()
        ): String {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(signingKey.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
            val sig = Base64.Default.encode(mac.doFinal((unsignedUrl + utcDate).toByteArray(StandardCharsets.UTF_8)))
            return "$unsignedUrl&signature=${encode(sig)}&signature_protocol=sha256"
        }

        private fun encode(s: String): String =
            URLEncoder.encode(s, StandardCharsets.UTF_8.name())

        private fun normalize(s: String): String =
            s.lowercase(Locale.ROOT).replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

        private fun isRateOrAuthBlock(status: Int): Boolean =
            status == 401 || status == 402 || status == 429

        private fun extractStatusCode(reply: HttpReply): Int {
            val body = reply.body
            if (!body.isNullOrBlank()) {
                val root = runCatching { JSONObject(body) }.getOrNull()
                val msgObj = root?.optJSONObject("message")
                val headerCode = msgObj?.optJSONObject("header")?.optInt("status_code", -1) ?: -1
                if (headerCode > 0) return headerCode
                val dataErrCode = root?.optJSONObject("data")?.optJSONObject("error")?.optInt("code", -1) ?: -1
                if (dataErrCode > 0) return dataErrCode
            }
            return reply.code
        }

        private fun extractHint(body: String?): String {
            if (body.isNullOrBlank()) return ""
            val root = runCatching { JSONObject(body) }.getOrNull() ?: return ""
            val headerHint = root.optJSONObject("message")?.optJSONObject("header")?.optString("hint", "").orEmpty()
            if (headerHint.isNotEmpty()) return headerHint
            return root.optString("message", "")
        }

        internal fun parseTrackSearch(jsonBody: String): List<SearchCandidate> {
            val root = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return emptyList()
            val message = root.optJSONObject("message") ?: return emptyList()
            val status = message.optJSONObject("header")?.optInt("status_code", 200) ?: 200
            if (status != 200) return emptyList()
            val list = message.optJSONObject("body")?.optJSONArray("track_list") ?: return emptyList()
            val out = ArrayList<SearchCandidate>(list.length())
            for (i in 0 until list.length()) {
                val t = list.optJSONObject(i)?.optJSONObject("track") ?: continue
                val commontrackId = t.optLong("commontrack_id", 0L)
                val trackId = t.optLong("track_id", 0L)
                if (commontrackId <= 0L && trackId <= 0L) continue
                out += SearchCandidate(
                    commontrackId = commontrackId,
                    trackId = trackId,
                    title = t.optString("track_name", "").trim(),
                    artist = t.optString("artist_name", "").trim(),
                    album = t.optString("album_name", "").trim(),
                    lengthSec = t.optInt("track_length", 0),
                    rating = t.optInt("track_rating", 0),
                    hasSubtitles = t.optInt("has_subtitles", 0) == 1,
                    hasLyrics = t.optInt("has_lyrics", 0) == 1,
                    instrumental = t.optInt("instrumental", 0) == 1,
                    restricted = t.optInt("restricted", 0) == 1
                )
            }
            return out
        }

        internal fun pickBestTrack(
            candidates: List<SearchCandidate>,
            wantTitle: String,
            wantArtist: String?,
            durationMs: Long
        ): SearchCandidate? {
            val wantTitleNorm = normalize(wantTitle)
            val wantAltWords = ALT_VERSION_WORDS.filter { wantTitleNorm.contains(it) }.toSet()
            val durationSec = if (durationMs > 0L) (durationMs / 1_000L).toInt() else 0

            var best: SearchCandidate? = null
            var bestScore = Int.MIN_VALUE

            for (c in candidates) {
                if (!c.hasSubtitles && !c.hasLyrics && !c.instrumental) continue
                if (!titlesCompatible(wantTitle, c.title)) continue

                var score = 0
                if (!wantArtist.isNullOrBlank()) {
                    if (artistsCompatible(wantArtist, c.artist)) {
                        score += 60
                    } else {
                        // Wrong artist cover/tribute: skip cleanly when artist was specified.
                        continue
                    }
                }

                val gotTitleNorm = normalize(c.title)
                score += when {
                    gotTitleNorm == wantTitleNorm -> 35
                    gotTitleNorm.startsWith(wantTitleNorm) || wantTitleNorm.startsWith(gotTitleNorm) -> 15
                    else -> 0
                }

                for (word in ALT_VERSION_WORDS) {
                    if (gotTitleNorm.contains(word) && word !in wantAltWords) {
                        score -= 35
                    }
                }

                if (durationSec > 0 && c.lengthSec > 0) {
                    val diff = abs(durationSec - c.lengthSec)
                    score += when {
                        diff <= 3 -> 30
                        diff <= 8 -> 15
                        diff <= 20 -> 5
                        diff > 45 -> -25
                        else -> 0
                    }
                }

                if (c.hasSubtitles) score += 20
                if (c.hasLyrics) score += 5
                score += c.rating / 5
                if (c.restricted) score -= 50

                if (score > bestScore) {
                    bestScore = score
                    best = c
                }
            }
            return best
        }

        internal fun parseSubtitlesResponse(jsonBody: String, durationMs: Long): SubtitlesParse {
            val root = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return SubtitlesParse.Empty
            val message = root.optJSONObject("message") ?: return SubtitlesParse.Empty
            val header = message.optJSONObject("header")
            if ((header?.optInt("status_code", 200) ?: 200) != 200) return SubtitlesParse.Empty
            val instrumental = header?.optInt("instrumental", 0) == 1
            val raw = message.optJSONObject("body")
                ?.optJSONArray("subtitle_list")
                ?.optJSONObject(0)
                ?.optJSONObject("subtitle")
                ?.optString("subtitle_body")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return if (instrumental) SubtitlesParse.Instrumental else SubtitlesParse.Empty

            val cleaned = cleanSyncedLrc(raw).takeIf { it.isNotEmpty() }
                ?: return if (instrumental) SubtitlesParse.Instrumental else SubtitlesParse.Empty
            if (looksLikeDecoySynced(cleaned, durationMs)) return SubtitlesParse.Decoy
            return SubtitlesParse.Synced(cleaned)
        }

        internal fun parseLyricsResponse(jsonBody: String): PlainLyricsParse {
            val root = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return PlainLyricsParse.Empty
            val message = root.optJSONObject("message") ?: return PlainLyricsParse.Empty
            if ((message.optJSONObject("header")?.optInt("status_code", 200) ?: 200) != 200) {
                return PlainLyricsParse.Empty
            }
            val lyricsObj = message.optJSONObject("body")?.optJSONObject("lyrics") ?: return PlainLyricsParse.Empty
            if (lyricsObj.optInt("instrumental", 0) == 1) return PlainLyricsParse.Instrumental
            val raw = lyricsObj.optString("lyrics_body")?.trim()?.takeIf { it.isNotEmpty() }
                ?: return PlainLyricsParse.Empty
            val cleaned = cleanPlainLyrics(raw).takeIf { it.isNotEmpty() } ?: return PlainLyricsParse.Empty
            return PlainLyricsParse.Text(cleaned)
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

        internal fun artistsCompatible(wantArtist: String, gotArtist: String): Boolean {
            val w = normalize(wantArtist)
            val g = normalize(gotArtist)
            if (w.isEmpty() || g.isEmpty()) return true
            if (w == g || g.contains(w) || w.contains(g)) return true
            val wTokens = w.split(' ').filter { it.length >= 2 }.toSet()
            val gTokens = g.split(' ').filter { it.length >= 2 }.toSet()
            if (wTokens.isEmpty() || gTokens.isEmpty()) return wTokens == gTokens
            return wTokens.any { it in gTokens }
        }

        /**
         * Catches synthetic honeypot responses such as:
         * `[10:28.00]Xiw jal nikiqa / [10:32.00]Poya kovus xijeq / [10:36.00]Qike jan jaruya`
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

            if (durationMs > 30_000L && timestamps.first() > durationMs + 30_000L) {
                return true
            }

            if (timestamps.size >= 8) {
                val deltas = LongArray(timestamps.size - 1) { i -> timestamps[i + 1] - timestamps[i] }
                val modeEntry = deltas.asList().groupingBy { it }.eachCount().maxByOrNull { it.value }
                if (modeEntry != null) {
                    val step = modeEntry.key
                    val stepRatio = modeEntry.value.toDouble() / deltas.size
                    val exactWholeSecond = step in 2_000L..10_000L && step % 1_000L == 0L
                    val uniqueRatio = texts.map { it.lowercase(Locale.ROOT) }.toSet().size.toDouble() / texts.size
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
