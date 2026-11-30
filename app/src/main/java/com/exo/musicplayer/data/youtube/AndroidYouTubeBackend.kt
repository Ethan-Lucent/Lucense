package com.exo.musicplayer.data.youtube

import com.exo.musicplayer.data.download.DownloadQuality
import com.exo.musicplayer.data.download.YtDlpDownloader
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * YouTube search and fast audio stream resolution on Android.
 *
 * For previews:
 *  1. Checks an in-memory 45-minute cache (instant on repeat taps / switching back).
 *  2. Tries [PipedYouTubeBackend.audioStreamUrl] over plain HTTP (~300 ms, no Python startup).
 *  3. Falls back to bundled yt-dlp with [DownloadQuality.PREVIEW_FORMAT_SELECTOR] (plain HTTPS
 *     Opus instead of segmented DASH/HLS) and `-j`, saving the info JSON to [YtDlpDownloader]
 *     so downloading a previewed song skips extraction via `--load-info-json`.
 */
class AndroidYouTubeBackend(
    private val downloader: YtDlpDownloader,
    private val piped: PipedYouTubeBackend? = null
) : YouTubeBackend {

    override val label = "yt-dlp"

    private data class CachedUrl(val url: String, val storedAt: Long)

    private val urlCache = ConcurrentHashMap<String, CachedUrl>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<String?>>()

    override suspend fun search(query: String, limit: Int): List<YouTubeVideo> =
        withContext(Dispatchers.IO) {
            if (!downloader.ensureReady()) return@withContext emptyList()

            runCatching {
                val request = downloader.newRequest(YtDlpFlatSearch.target(query, limit)).apply {
                    addOption("--socket-timeout", "12")
                }
                YtDlpFlatSearch.ARGUMENTS.forEach { request.addOption(it) }
                val response = YoutubeDL.getInstance().execute(request)
                YtDlpFlatSearch.parse(response.out, label)
            }.onFailure { android.util.Log.w("YouTubeSearch", "Search failed: $query", it) }
                .getOrDefault(emptyList())
        }

    /**
     * Resolves a direct, playable audio URL for YouTube [videoId].
     */
    suspend fun audioStreamUrl(
        videoId: String,
        quality: DownloadQuality = DownloadQuality.LOW
    ): String? {
        if (videoId.isBlank()) return null
        val cacheKey = "yt:$videoId"
        cachedUrl(cacheKey)?.let { return it }

        val existing = inFlight[cacheKey]
        if (existing != null) return existing.await()

        val deferred = CompletableDeferred<String?>()
        val raced = inFlight.putIfAbsent(cacheKey, deferred)
        if (raced != null) return raced.await()

        return try {
            val resolved = resolveYouTubeStream(videoId)
            if (resolved != null) {
                urlCache[cacheKey] = CachedUrl(resolved, System.currentTimeMillis())
            }
            deferred.complete(resolved)
            resolved
        } catch (t: Throwable) {
            deferred.complete(null)
            throw t
        } finally {
            inFlight.remove(cacheKey, deferred)
        }
    }

    /** The audio's own address on any page yt-dlp reads: a YouTube video, a SoundCloud track. */
    suspend fun audioUrl(
        page: String,
        quality: DownloadQuality = DownloadQuality.LOW
    ): String? {
        val ytId = extractYouTubeId(page)
        if (ytId != null) return audioStreamUrl(ytId, quality)

        cachedUrl(page)?.let { return it }
        val resolved = withContext(Dispatchers.IO) {
            if (!downloader.ensureReady()) return@withContext null
            runCatching {
                val request = downloader.newRequest(page).apply {
                    addOption("-f", DownloadQuality.PREVIEW_FORMAT_SELECTOR)
                    addOption("-g")
                    addOption("--socket-timeout", "10")
                    addOption("--no-warnings")
                    addOption("--no-playlist")
                    addOption("--ignore-config")
                }
                YoutubeDL.getInstance().execute(request).out
                    .lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.startsWith("http") }
            }.getOrNull()
        }
        if (resolved != null) {
            urlCache[page] = CachedUrl(resolved, System.currentTimeMillis())
        }
        return resolved
    }

    private suspend fun resolveYouTubeStream(videoId: String): String? = withContext(Dispatchers.IO) {
        // Fast path: plain HTTP via Piped (~300 ms, zero Python subprocess cost).
        piped?.audioStreamUrl(videoId, downloader.lookupProxy)?.let { return@withContext it }

        if (!downloader.ensureReady()) return@withContext null

        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        // Extract with -j using PREVIEW_FORMAT_SELECTOR (direct HTTPS Opus) so we
        // both get the playable preview URL and cache info.json for an instant download.
        runCatching {
            val request = downloader.newRequest(watchUrl).apply {
                addOption("-f", DownloadQuality.PREVIEW_FORMAT_SELECTOR)
                addOption("-j")
                addOption("--socket-timeout", "10")
                addOption("--no-warnings")
                addOption("--no-playlist")
                addOption("--ignore-config")
            }
            val raw = YoutubeDL.getInstance().execute(request).out.trim()
            val jsonLine = raw.lineSequence().firstOrNull { it.trimStart().startsWith("{") }
            if (jsonLine != null) {
                downloader.saveInfoJson(videoId, jsonLine)
                val obj = JSONObject(jsonLine)
                val direct = obj.optString("url").takeIf { it.startsWith("http") }
                if (direct != null) return@withContext direct
                val requested = obj.optJSONArray("requested_formats")
                if (requested != null) {
                    for (i in 0 until requested.length()) {
                        val u = requested.optJSONObject(i)?.optString("url")
                        if (u != null && u.startsWith("http")) return@withContext u
                    }
                }
            }
            null
        }.getOrNull()
    }

    private fun cachedUrl(key: String): String? {
        val entry = urlCache[key] ?: return null
        if (System.currentTimeMillis() - entry.storedAt < URL_CACHE_TTL_MS) return entry.url
        urlCache.remove(key, entry)
        return null
    }

    private companion object {
        const val URL_CACHE_TTL_MS = 45L * 60 * 1000
        val YOUTUBE_ID_REGEX = Regex(
            """(?:youtube\.com/(?:watch\?.*v=|shorts/|embed/|live/)|youtu\.be/)([A-Za-z0-9_-]{11})"""
        )

        fun extractYouTubeId(url: String): String? =
            YOUTUBE_ID_REGEX.find(url)?.groupValues?.getOrNull(1)
    }
}
