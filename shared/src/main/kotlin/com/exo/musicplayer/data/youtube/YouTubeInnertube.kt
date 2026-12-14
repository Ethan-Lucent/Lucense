package com.exo.musicplayer.data.youtube

import com.exo.musicplayer.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.Proxy
import kotlin.math.abs

/**
 * Direct HTTPS YouTube Innertube player client for sub-second preview audio URLs.
 *
 * Queries `youtubei/v1/player` with the `ANDROID_VR` client profile, which returns
 * direct un-obfuscated `streamingData.adaptiveFormats` URLs (Opus in WebM or AAC in M4A)
 * in ~200–400 ms without spawning Python `yt-dlp` or depending on third-party Piped instances.
 *
 * Raced in parallel with [PipedYouTubeBackend.audioStreamUrl]; if both fail (e.g. age-gated
 * or region-locked tracks requiring signed-in cookies), the caller falls back to `yt-dlp`.
 */
class YouTubeInnertube(
    private val post: (url: String, body: String, headers: Map<String, String>, proxy: Proxy?) -> String? =
        { url, body, headers, proxy -> Http.post(url, body, headers, proxy = proxy, limits = LIMITS) }
) {

    suspend fun audioStreamUrl(videoId: String, proxy: Proxy? = null): String? =
        withContext(Dispatchers.IO) {
            if (videoId.isBlank()) return@withContext null
            for (profile in PROFILES) {
                val payload = buildPayload(videoId, profile)
                val headers = mapOf(
                    "Content-Type" to "application/json",
                    "Accept" to "application/json",
                    "X-YouTube-Client-Name" to profile.clientNameId,
                    "X-YouTube-Client-Version" to profile.clientVersion,
                    "Origin" to "https://www.youtube.com"
                )
                val body = post(PLAYER_ENDPOINT, payload, headers, proxy) ?: continue
                parseBestAudioStream(body)?.let { return@withContext it }
            }
            null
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

    private fun buildPayload(videoId: String, profile: ClientProfile): String {
        val client = JSONObject()
            .put("clientName", profile.clientName)
            .put("clientVersion", profile.clientVersion)
            .put("hl", "en")
            .put("gl", "US")
        profile.androidSdkVersion?.let { client.put("androidSdkVersion", it) }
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
        val deviceModel: String? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val androidSdkVersion: Int? = null
    )

    companion object {
        private const val PLAYER_ENDPOINT = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        private val LIMITS = Http.Limits(connectMs = 1_500, readMs = 2_200)

        private val PROFILES = listOf(
            ClientProfile(
                clientName = "ANDROID_VR",
                clientNameId = "28",
                clientVersion = "1.60.19",
                deviceModel = "Quest 3",
                osName = "Android",
                osVersion = "12L",
                androidSdkVersion = 32
            ),
            ClientProfile(
                clientName = "IOS",
                clientNameId = "5",
                clientVersion = "20.10.4",
                deviceModel = "iPhone16,2",
                osName = "iPhone",
                osVersion = "18.3.2.22D82"
            )
        )
    }
}
