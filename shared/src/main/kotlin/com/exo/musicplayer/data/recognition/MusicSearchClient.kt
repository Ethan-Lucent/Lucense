package com.exo.musicplayer.data.recognition

import com.exo.musicplayer.data.net.Http
import com.exo.musicplayer.data.net.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection

/**
 * Search-by-name against the iTunes Search API.
 *
 * Chosen because it needs no account, no key and no rate-limit registration, and
 * it was the one music endpoint reachable from this machine *without* the proxy.
 * Uses [Http.exchange] so persistent HTTPS keep-alive sockets are reused across
 * bulk runs and abandoned lookups close immediately.
 */
class MusicSearchClient {

    suspend fun search(query: String, limit: Int = 20): RecognitionResult =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext RecognitionResult.NoMatch

            val url = "https://itunes.apple.com/search" +
                "?term=${encodeQuery(trimmed)}&media=music&entity=song&limit=$limit"
            try {
                val reply = Http.exchange(
                    url = url,
                    method = "GET",
                    headers = emptyMap(),
                    body = null,
                    proxy = null,
                    userAgent = Http.USER_AGENT,
                    limits = LIMITS
                )
                if (reply.code != HttpURLConnection.HTTP_OK || reply.body == null) {
                    if (reply.code >= 500 || reply.code == 429) Http.noteTrouble()
                    return@withContext RecognitionResult.Error("Search failed (HTTP ${reply.code}).")
                }
                val results = JSONObject(reply.body).optJSONArray("results")
                    ?: return@withContext RecognitionResult.NoMatch

                val matches = (0 until results.length()).mapNotNull { index ->
                    results.optJSONObject(index)?.toMatch()
                }
                if (matches.isEmpty()) RecognitionResult.NoMatch
                else RecognitionResult.Found(matches)
            } catch (t: Throwable) {
                if (t is IOException && t.message != "abandoned") {
                    Http.noteTrouble()
                    Http.noteUnreachable()
                } else if (t !is IOException) {
                    Http.noteUnreachable()
                }
                Log.warn(TAG, "Search failed", t)
                RecognitionResult.Error(t.message ?: "Search failed.")
            }
        }

    private fun JSONObject.toMatch(): MusicMatch? {
        val title = optString("trackName").takeIf { it.isNotBlank() } ?: return null
        return MusicMatch(
            title = title,
            artist = optString("artistName").takeIf { it.isNotBlank() },
            album = optString("collectionName").takeIf { it.isNotBlank() },
            genre = optString("primaryGenreName").takeIf { it.isNotBlank() },
            // The API hands back a 100px thumbnail; ask for something usable.
            artworkUrl = optString("artworkUrl100")
                .takeIf { it.isNotBlank() }
                ?.replace("100x100bb", "400x400bb"),
            releaseYear = optString("releaseDate").take(4).toIntOrNull(),
            durationMs = optLong("trackTimeMillis", 0L).takeIf { it > 0L },
            source = MusicMatch.Source.SEARCH,
            drmProtected = true
        )
    }

    private companion object {
        const val TAG = "MusicSearchClient"
        val LIMITS = Http.Limits(connectMs = 5_000, readMs = 15_000)
    }
}

private fun encodeQuery(value: String): String =
    java.net.URLEncoder.encode(value, "UTF-8")
