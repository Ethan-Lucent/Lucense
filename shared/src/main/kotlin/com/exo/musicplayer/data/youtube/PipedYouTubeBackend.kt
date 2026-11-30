package com.exo.musicplayer.data.youtube

import com.exo.musicplayer.data.net.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.Proxy
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * The fast path for YouTube search: Piped, a keyless privacy front-end.
 *
 * Worth having despite being unreliable, for two reasons measured against the
 * live endpoints: a healthy instance answers quickly where a yt-dlp search spawns
 * a separate process, and it carries upload dates and channel avatars that yt-dlp's
 * flat mode does not report.
 *
 * Instances rot regularly, so dead/failing instances are placed on a cooldown
 * ([cooldownMs]) and the last working instance is promoted to the front. That way
 * bulk runs and playlist downloads never waste seconds retrying dead instances on
 * every single song.
 */
class PipedYouTubeBackend(
    private val instances: List<String> = INSTANCES,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val fetch: (String) -> String? = { url ->
        Http.get(url, mapOf("Accept" to "application/json"), limits = LIMITS)
    }
) : YouTubeBackend {

    override val label = "Piped"

    private val deadUntil = ConcurrentHashMap<String, Long>()
    private val preferred = AtomicReference<String?>(null)

    override suspend fun search(query: String, limit: Int): List<YouTubeVideo> =
        withContext(Dispatchers.IO) {
            if (instances.isEmpty()) return@withContext emptyList()
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val now = clock()
            val ordered = orderedCandidates(now)
            for (instance in ordered) {
                val body = fetch("$instance/search?q=$encoded&filter=videos")
                if (body == null) {
                    deadUntil[instance] = now + cooldownMs
                    preferred.compareAndSet(instance, null)
                    continue
                }
                val parsed = parse(body, limit)
                if (parsed == null) {
                    // Non-JSON or error page (e.g. Cloudflare HTML): treat as unhealthy.
                    deadUntil[instance] = now + cooldownMs
                    preferred.compareAndSet(instance, null)
                    continue
                }
                deadUntil.remove(instance)
                preferred.set(instance)
                if (parsed.isNotEmpty()) return@withContext parsed
            }
            emptyList()
        }

    private fun orderedCandidates(now: Long): List<String> {
        val pref = preferred.get()
        val healthy = ArrayList<String>(instances.size)
        if (pref != null && pref in instances && (deadUntil[pref] ?: Long.MIN_VALUE) <= now) {
            healthy += pref
        }
        for (instance in instances) {
            if (instance == pref) continue
            if ((deadUntil[instance] ?: Long.MIN_VALUE) <= now) healthy += instance
        }
        if (healthy.isNotEmpty()) return healthy
        // Every instance is on cooldown: probe only the one whose cooldown expires soonest.
        val earliest = instances.minByOrNull { deadUntil[it] ?: Long.MIN_VALUE }
        return listOfNotNull(earliest)
    }

    /** Returns null when [body] isn't a valid Piped search payload; empty list when valid with 0 items. */
    private fun parse(body: String, limit: Int): List<YouTubeVideo>? = runCatching {
        val items = JSONObject(body).optJSONArray("items") ?: return null
        val out = ArrayList<YouTubeVideo>(minOf(items.length(), limit))
        for (index in 0 until items.length()) {
            if (out.size >= limit) break
            val item = items.optJSONObject(index) ?: continue
            if (item.optString("type") !in setOf("stream", "video")) continue

            val title = item.optString("title").takeIf { it.isNotBlank() } ?: continue
            // A site-relative "/watch?v=ID".
            val videoId = item.optString("url")
                .substringAfter("v=", "")
                .substringBefore('&')
                .takeIf { it.isNotBlank() } ?: continue

            out += YouTubeVideo(
                id = videoId,
                title = title,
                channel = item.optString("uploaderName").takeIf { it.isNotBlank() }
                    ?: "Unknown channel",
                channelVerified = item.optBoolean("uploaderVerified", false),
                channelAvatarUrl = item.optString("uploaderAvatar")
                    .takeIf { it.isNotBlank() && it != "null" },
                viewCount = item.optLong("views", -1L).takeIf { it >= 0 },
                uploadedText = item.optString("uploadedDate")
                    .takeIf { it.isNotBlank() && it != "null" },
                description = item.optString("shortDescription")
                    .takeIf { it.isNotBlank() && it != "null" },
                durationSeconds = item.optInt("duration", -1).takeIf { it > 0 },
                isShort = item.optBoolean("isShort", false),
                source = label
            )
        }
        out
    }.getOrNull()

    /**
     * Fast HTTP audio stream URL lookup via Piped `/streams/{videoId}`.
     *
     * Tries the preferred healthy instance first; if none is preferred or it
     * fails, races all remaining healthy instances in parallel so previews start
     * in ~300 ms instead of spawning a bundled Python yt-dlp process.
     */
    suspend fun audioStreamUrl(videoId: String, proxy: Proxy? = null): String? =
        withContext(Dispatchers.IO) {
            if (instances.isEmpty() || videoId.isBlank()) return@withContext null
            val now = clock()
            val candidates = orderedCandidates(now)
            if (candidates.isEmpty()) return@withContext null

            val pref = preferred.get()
            if (pref != null && candidates.firstOrNull() == pref) {
                val url = fetchStreamFrom(pref, videoId, proxy, now)
                if (url != null) return@withContext url
            }

            val remaining = candidates.filter { it != pref }
            if (remaining.isEmpty()) return@withContext null
            if (remaining.size == 1) return@withContext fetchStreamFrom(remaining.first(), videoId, proxy, now)

            coroutineScope {
                val winner = Channel<String?>(Channel.UNLIMITED)
                val jobs = remaining.map { instance ->
                    launch(Dispatchers.IO) {
                        val found = try {
                            fetchStreamFrom(instance, videoId, proxy, now)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            null
                        }
                        winner.trySend(found)
                    }
                }
                var resolved: String? = null
                repeat(remaining.size) {
                    val candidate = winner.receive()
                    if (candidate != null && resolved == null) {
                        resolved = candidate
                        jobs.forEach { it.cancel() }
                        return@coroutineScope resolved
                    }
                }
                resolved
            }
        }

    private fun fetchStreamFrom(instance: String, videoId: String, proxy: Proxy?, now: Long): String? {
        val body = Http.get(
            "$instance/streams/$videoId",
            mapOf("Accept" to "application/json"),
            limits = STREAM_LIMITS,
            proxy = proxy
        )
        if (body == null) {
            deadUntil[instance] = now + cooldownMs
            preferred.compareAndSet(instance, null)
            return null
        }
        val url = parseBestAudioStream(body)
        if (url == null) {
            // Invalid JSON or Cloudflare page: cool down this instance.
            if (!body.trimStart().startsWith("{")) {
                deadUntil[instance] = now + cooldownMs
                preferred.compareAndSet(instance, null)
            }
            return null
        }
        deadUntil.remove(instance)
        preferred.set(instance)
        return url
    }

    private fun parseBestAudioStream(body: String): String? = runCatching {
        val streams = JSONObject(body).optJSONArray("audioStreams") ?: return null
        var bestUrl: String? = null
        var bestScore = Int.MIN_VALUE
        for (i in 0 until streams.length()) {
            val s = streams.optJSONObject(i) ?: continue
            val url = s.optString("url").takeIf { it.startsWith("http") } ?: continue
            val mime = s.optString("mimeType").lowercase()
            val bitrate = s.optInt("bitrate", 0)
            // Prefer Opus in WebM (opens in one HTTP request on ExoPlayer), capped around 160 kbps for fast preview startup.
            val codecBonus = when {
                "webm" in mime || "opus" in mime -> 200_000
                "mp4" in mime || "m4a" in mime -> 100_000
                else -> 0
            }
            val bitrateScore = if (bitrate in 1..170_000) bitrate else 170_000 - kotlin.math.abs(bitrate - 130_000)
            val score = codecBonus + bitrateScore
            if (score > bestScore) {
                bestScore = score
                bestUrl = url
            }
        }
        bestUrl
    }.getOrNull()

    private companion object {
        const val DEFAULT_COOLDOWN_MS = 10L * 60 * 1000
        val LIMITS = Http.Limits(connectMs = 1_500, readMs = 2_400)
        val STREAM_LIMITS = Http.Limits(connectMs = 1_500, readMs = 2_200)

        /**
         * Confirmed answering `search?filter=videos` with valid JSON;
         * dead instances are automatically cooled down at runtime.
         */
        val INSTANCES = listOf(
            "https://api.piped.private.coffee",
            "https://pipedapi.ducks.party",
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.adminforge.de"
        )
    }
}
