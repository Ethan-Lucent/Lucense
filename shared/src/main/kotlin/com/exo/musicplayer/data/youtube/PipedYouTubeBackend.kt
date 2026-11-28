package com.exo.musicplayer.data.youtube

import com.exo.musicplayer.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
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

    private companion object {
        const val DEFAULT_COOLDOWN_MS = 10L * 60 * 1000
        val LIMITS = Http.Limits(connectMs = 2_500, readMs = 4_000)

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
