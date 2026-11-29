package com.exo.musicplayer.data.scrobble

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.TreeMap
import org.json.JSONArray
import org.json.JSONObject

data class ScrobbleTrack(
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long = 0L,
    val startedAtEpochSec: Long = System.currentTimeMillis() / 1000L
)

object ScrobbleRules {
    /** Standard Last.fm / ListenBrainz rule: track >= 30s and listened >= half or >= 4 min. */
    fun qualifies(listenedMs: Long, durationMs: Long): Boolean {
        if (durationMs in 1L until 30_000L) return false
        val threshold = if (durationMs > 0L) minOf(240_000L, durationMs / 2L) else 30_000L
        return listenedMs >= threshold.coerceAtLeast(30_000L)
    }
}

/**
 * Last.fm API 2.0 scrobbling client.
 *
 * Note: Last.fm requires BOTH `api_key` and `shared_secret` to compute the MD5
 * `api_sig` on write calls (`auth.getMobileSession`, `track.updateNowPlaying`,
 * `track.scrobble`).
 */
object LastFmClient {

    const val DEFAULT_API_KEY = "5c2e3ec372ea23e6bee01ffa3cb00f8d"
    const val DEFAULT_SHARED_SECRET = "e4e3fe7f5747752fc89a26829ae03121"
    private const val ENDPOINT = "https://ws.audioscrobbler.com/2.0/"

    /** Computes the standard Last.fm MD5 `api_sig` over sorted non-format params + sharedSecret. */
    fun sign(params: Map<String, String>, sharedSecret: String): String {
        val sorted = TreeMap<String, String>()
        for ((k, v) in params) {
            if (k != "format" && k != "callback") sorted[k] = v
        }
        val payload = buildString {
            for ((k, v) in sorted) {
                append(k)
                append(v)
            }
            append(sharedSecret)
        }
        val digest = MessageDigest.getInstance("MD5").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun authenticateMobile(
        apiKey: String,
        sharedSecret: String,
        username: String,
        password: String
    ): Result<String> = runCatching {
        require(apiKey.isNotBlank()) { "Last.fm API key is required." }
        require(sharedSecret.isNotBlank()) { "Last.fm Shared Secret is required to sign in and scrobble." }
        require(username.isNotBlank() && password.isNotBlank()) { "Enter both Last.fm username and password." }

        val params = linkedMapOf(
            "method" to "auth.getMobileSession",
            "api_key" to apiKey.trim(),
            "username" to username.trim(),
            "password" to password
        )
        val json = postSigned(params, sharedSecret.trim())
        val root = JSONObject(json)
        if (root.has("error")) {
            error(root.optString("message").ifBlank { "Last.fm error ${root.optInt("error")}" })
        }
        val key = root.optJSONObject("session")?.optString("key").orEmpty()
        require(key.isNotBlank()) { "Last.fm did not return a session key." }
        key
    }

    fun updateNowPlaying(
        apiKey: String,
        sharedSecret: String,
        sessionKey: String,
        track: ScrobbleTrack
    ): Result<Unit> = runCatching {
        if (apiKey.isBlank() || sharedSecret.isBlank() || sessionKey.isBlank()) return@runCatching
        val params = linkedMapOf(
            "method" to "track.updateNowPlaying",
            "api_key" to apiKey.trim(),
            "sk" to sessionKey.trim(),
            "artist" to track.artist,
            "track" to track.title
        )
        track.album?.takeIf { it.isNotBlank() }?.let { params["album"] = it }
        if (track.durationMs > 0L) params["duration"] = (track.durationMs / 1000L).toString()
        val json = postSigned(params, sharedSecret.trim())
        val root = JSONObject(json)
        if (root.has("error")) error(root.optString("message").ifBlank { "Last.fm error" })
    }

    fun scrobble(
        apiKey: String,
        sharedSecret: String,
        sessionKey: String,
        track: ScrobbleTrack
    ): Result<Unit> = runCatching {
        if (apiKey.isBlank() || sharedSecret.isBlank() || sessionKey.isBlank()) return@runCatching
        val params = linkedMapOf(
            "method" to "track.scrobble",
            "api_key" to apiKey.trim(),
            "sk" to sessionKey.trim(),
            "artist" to track.artist,
            "track" to track.title,
            "timestamp" to track.startedAtEpochSec.toString()
        )
        track.album?.takeIf { it.isNotBlank() }?.let { params["album"] = it }
        if (track.durationMs > 0L) params["duration"] = (track.durationMs / 1000L).toString()
        val json = postSigned(params, sharedSecret.trim())
        val root = JSONObject(json)
        if (root.has("error")) error(root.optString("message").ifBlank { "Last.fm error" })
    }

    private fun postSigned(params: Map<String, String>, sharedSecret: String): String {
        val sig = sign(params, sharedSecret)
        val form = (params + ("api_sig" to sig) + ("format" to "json")).entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            setRequestProperty("User-Agent", "Lucense")
        }
        return try {
            conn.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * ListenBrainz scrobbling client (works with a single User Token — no shared secret required).
 */
object ListenBrainzClient {

    private const val ENDPOINT = "https://api.listenbrainz.org/1/submit-listens"

    fun buildPayload(listenType: String, track: ScrobbleTrack): String {
        val meta = JSONObject()
            .put("artist_name", track.artist)
            .put("track_name", track.title)
        track.album?.takeIf { it.isNotBlank() }?.let { meta.put("release_name", it) }
        if (track.durationMs > 0L) {
            meta.put("additional_info", JSONObject().put("duration_ms", track.durationMs).put("media_player", "Lucense"))
        }
        val entry = JSONObject().put("track_metadata", meta)
        if (listenType == "single") entry.put("listened_at", track.startedAtEpochSec)
        return JSONObject()
            .put("listen_type", listenType)
            .put("payload", JSONArray().put(entry))
            .toString()
    }

    fun updateNowPlaying(userToken: String, track: ScrobbleTrack): Result<Unit> =
        submit(userToken, "playing_now", track)

    fun scrobble(userToken: String, track: ScrobbleTrack): Result<Unit> =
        submit(userToken, "single", track)

    private fun submit(userToken: String, listenType: String, track: ScrobbleTrack): Result<Unit> = runCatching {
        val token = userToken.trim()
        if (token.isEmpty()) return@runCatching
        val body = buildPayload(listenType, track)
        val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Authorization", "Token $token")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("User-Agent", "Lucense")
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                error("ListenBrainz HTTP ${conn.responseCode}: $err")
            }
        } finally {
            conn.disconnect()
        }
    }
}
