package com.exo.musicplayer.data.youtube

import com.exo.musicplayer.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import kotlin.math.abs

/**
 * Direct HTTPS YouTube Innertube player client for sub-second preview audio URLs.
 *
 * Queries `youtubei/v1/player` with the `ANDROID_VR` client profile first for a full
 * direct stream, verifying via [probe] (`HEAD` 2xx) so 403 URLs never poison the cache.
 *
 * When `ANDROID_VR` hits `LOGIN_REQUIRED` on VPN/shared IPs without user cookies,
 * [iosPreviewStreamUrl] falls back to the `IOS` client's `audio/mp4` (`mp4a.40.2`)
 * fragmented-MP4 stream capped to a verified playable byte prefix (`#lucense_cap=N`).
 */
class YouTubeInnertube(
    private val post: (url: String, body: String, headers: Map<String, String>, proxy: Proxy?) -> String? =
        { url, body, headers, proxy -> Http.post(url, body, headers, proxy = proxy, limits = LIMITS) },
    private val probe: (url: String, proxy: Proxy?) -> Boolean = ::probeStream,
    private val probeRange: (url: String, endInclusive: Long, proxy: Proxy?) -> Boolean = ::probeByteRange
) {

    data class PreviewCandidate(val url: String, val contentLength: Long)

    suspend fun audioStreamUrl(videoId: String, proxy: Proxy? = null): String? =
        withContext(Dispatchers.IO) {
            if (videoId.isBlank()) return@withContext null
            for (profile in PROFILES) {
                val body = fetchPlayerJson(videoId, profile, proxy) ?: continue
                val candidate = parseBestAudioStream(body) ?: continue
                if (probe(candidate, proxy)) return@withContext candidate
            }
            null
        }

    /**
     * Resolves a ~260 KB - 1 MB fragmented-MP4 (`mp4a.40.2`) preview URL via the `IOS` client.
     *
     * On bot-checked/VPN IPs where `ANDROID_VR`, `TV`, and anonymous `yt-dlp` all get
     * `LOGIN_REQUIRED`, `IOS` returns `status=OK` and serves initial byte ranges (`HTTP 206`)
     * containing `ftyp`+`moov`+`sidx` and ~30-60s of playable AAC audio while rejecting
     * open-ended requests (`HTTP 403`). Appends [CAP_FRAGMENT_PREFIX] with the largest
     * verified byte limit so [YouTubePreviewPlayer] can clamp HTTP requests safely.
     */
    suspend fun iosPreviewStreamUrl(videoId: String, proxy: Proxy? = null): String? =
        withContext(Dispatchers.IO) {
            if (videoId.isBlank()) return@withContext null
            val body = fetchPlayerJson(videoId, IOS_PROFILE, proxy) ?: return@withContext null
            val candidate = parseBestIosPreviewAudio(body) ?: return@withContext null
            val caps = PREVIEW_BYTE_CAPS.mapNotNull { cap ->
                val bounded = if (candidate.contentLength > 1L) minOf(cap, candidate.contentLength - 1L) else cap
                bounded.takeIf { it >= MIN_PREVIEW_BYTES }
            }.distinct()
            for (cap in caps) {
                if (probeRange(candidate.url, cap - 1L, proxy)) {
                    return@withContext "${candidate.url}$CAP_FRAGMENT_PREFIX$cap"
                }
            }
            null
        }

    private fun fetchPlayerJson(videoId: String, profile: ClientProfile, proxy: Proxy?): String? {
        val payload = buildPayload(videoId, profile)
        val headers = buildMap {
            put("Content-Type", "application/json")
            put("Accept", "application/json")
            put("X-YouTube-Client-Name", profile.clientNameId)
            put("X-YouTube-Client-Version", profile.clientVersion)
            put("Origin", "https://www.youtube.com")
            profile.userAgent?.let { put("User-Agent", it) }
        }
        return post(PLAYER_ENDPOINT, payload, headers, proxy)
    }

    internal fun parseBestAudioStream(body: String): String? = runCatching {
        val root = JSONObject(body)
        val status = root.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
        if (status.isNotEmpty() && status != "OK") return null
        val streaming = root.optJSONObject("streamingData") ?: return null
        val formats = streaming.optJSONArray("adaptiveFormats") ?: return null

        var bestUrl: String? = null
        var bestScore = Int.MIN_VALUE
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            val mime = f.optString("mimeType").lowercase()
            if (!mime.startsWith("audio/")) continue
            val url = f.optString("url").takeIf { it.startsWith("http") } ?: continue
            val bitrate = f.optInt("averageBitrate", f.optInt("bitrate", 0))
            // Prefer Opus in WebM (native on ExoPlayer, single-request start), around 128–160 kbps.
            val codecBonus = when {
                "webm" in mime || "opus" in mime -> 200_000
                "mp4" in mime || "mp4a" in mime -> 100_000
                else -> 0
            }
            val bitrateScore = if (bitrate in 1..170_000) bitrate else 170_000 - abs(bitrate - 130_000)
            val score = codecBonus + bitrateScore
            if (score > bestScore) {
                bestScore = score
                bestUrl = url
            }
        }
        bestUrl
    }.getOrNull()

    internal fun parseBestIosPreviewAudio(body: String): PreviewCandidate? = runCatching {
        val root = JSONObject(body)
        val status = root.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
        if (status.isNotEmpty() && status != "OK") return null
        val streaming = root.optJSONObject("streamingData") ?: return null
        val formats = streaming.optJSONArray("adaptiveFormats") ?: return null

        var best: PreviewCandidate? = null
        var bestScore = Int.MIN_VALUE
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            val mime = f.optString("mimeType").lowercase()
            if (!mime.startsWith("audio/")) continue
            val url = f.optString("url").takeIf { it.startsWith("http") } ?: continue
            val contentLength = f.optString("contentLength").toLongOrNull() ?: f.optLong("contentLength", 0L)
            val bitrate = f.optInt("averageBitrate", f.optInt("bitrate", 0))
            // Strongly prefer audio/mp4 mp4a.40.2 (itag 140) whose initial byte range starts cleanly with moov+sidx.
            val codecBonus = when {
                "mp4" in mime && "mp4a.40.2" in mime -> 400_000
                "mp4" in mime -> 250_000
                "webm" in mime || "opus" in mime -> 100_000
                else -> 0
            }
            val bitrateScore = if (bitrate in 1..170_000) bitrate else 170_000 - abs(bitrate - 130_000)
            val score = codecBonus + bitrateScore
            if (score > bestScore) {
                bestScore = score
                best = PreviewCandidate(url, contentLength)
            }
        }
        best
    }.getOrNull()

    private fun buildPayload(videoId: String, profile: ClientProfile): String {
        val client = JSONObject()
            .put("clientName", profile.clientName)
            .put("clientVersion", profile.clientVersion)
            .put("hl", "en")
            .put("gl", "US")
        profile.androidSdkVersion?.let { client.put("androidSdkVersion", it) }
        profile.deviceMake?.let { client.put("deviceMake", it) }
        profile.deviceModel?.let { client.put("deviceModel", it) }
        profile.osName?.let { client.put("osName", it) }
        profile.osVersion?.let { client.put("osVersion", it) }
        return JSONObject()
            .put("videoId", videoId)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)
            .put("context", JSONObject().put("client", client))
            .toString()
    }

    private data class ClientProfile(
        val clientName: String,
        val clientNameId: String,
        val clientVersion: String,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val androidSdkVersion: Int? = null,
        val userAgent: String? = null
    )

    companion object {
        private const val PLAYER_ENDPOINT = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        private val LIMITS = Http.Limits(connectMs = 1_500, readMs = 2_200)
        const val CAP_FRAGMENT_PREFIX = "#lucense_cap="
        private const val MIN_PREVIEW_BYTES = 131_072L
        private val PREVIEW_BYTE_CAPS = listOf(1_048_576L, 524_288L, 262_144L)

        /** Fast HEAD check verifying that a direct stream URL returns HTTP 2xx before caching/playing. */
        fun probeStream(url: String, proxy: Proxy? = null): Boolean {
            var conn: HttpURLConnection? = null
            return try {
                val target = URI(url).toURL()
                conn = ((proxy?.let { target.openConnection(it) } ?: target.openConnection()) as HttpURLConnection).apply {
                    requestMethod = "HEAD"
                    connectTimeout = 1_500
                    readTimeout = 2_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", Http.USER_AGENT)
                }
                conn.responseCode in 200..299
            } catch (_: Throwable) {
                false
            } finally {
                runCatching { conn?.disconnect() }
            }
        }

        /** Verifies that an initial byte range (`0..endInclusive`) responds with HTTP 206/200. */
        fun probeByteRange(url: String, endInclusive: Long, proxy: Proxy? = null): Boolean {
            var conn: HttpURLConnection? = null
            return try {
                val target = URI(url).toURL()
                conn = ((proxy?.let { target.openConnection(it) } ?: target.openConnection()) as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 1_500
                    readTimeout = 2_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", Http.USER_AGENT)
                    setRequestProperty("Range", "bytes=0-$endInclusive")
                }
                conn.responseCode == 206 || conn.responseCode == 200
            } catch (_: Throwable) {
                false
            } finally {
                runCatching { conn?.disconnect() }
            }
        }

        private val PROFILES = listOf(
            ClientProfile(
                clientName = "ANDROID_VR",
                clientNameId = "28",
                clientVersion = "1.61.48",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                osName = "Android",
                osVersion = "12L",
                androidSdkVersion = 32,
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
            )
        )

        private val IOS_PROFILE = ClientProfile(
            clientName = "IOS",
            clientNameId = "5",
            clientVersion = "20.10.4",
            deviceMake = "Apple",
            deviceModel = "iPhone16,2",
            osName = "iPhone",
            osVersion = "18.3.2.22D82",
            userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
        )
    }
}
