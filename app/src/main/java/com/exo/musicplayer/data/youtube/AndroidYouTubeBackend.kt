package com.exo.musicplayer.data.youtube

import com.exo.musicplayer.data.download.DownloadQuality
import com.exo.musicplayer.data.download.YtDlpDownloader
import com.exo.musicplayer.data.net.Http
import com.exo.musicplayer.data.net.HttpTally
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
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
    private val piped: PipedYouTubeBackend? = null,
    private val innertube: YouTubeInnertube = YouTubeInnertube()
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

    /** Drops any cached preview URL for [videoId] (e.g. after ExoPlayer receives an expired/403 URL). */
    fun invalidate(videoId: String) {
        if (videoId.isNotBlank()) urlCache.remove("yt:$videoId")
    }

    /** Drops any cached preview URL for a watch page [page]. */
    fun invalidateUrl(page: String) {
        urlCache.remove(page)
        extractYouTubeId(page)?.let { urlCache.remove("yt:$it") }
    }

    /**
     * Resolves a direct, playable audio URL for YouTube [videoId].
     */
    suspend fun audioStreamUrl(
        videoId: String,
        quality: DownloadQuality = DownloadQuality.LOW,
        skipFastPath: Boolean = false
    ): String? {
        if (videoId.isBlank()) return null
        val cacheKey = "yt:$videoId"
        if (!skipFastPath) {
            cachedUrl(cacheKey)?.let { return it }
            val existing = inFlight[cacheKey]
            if (existing != null) return existing.await()
        } else {
            urlCache.remove(cacheKey)
        }

        val deferred = CompletableDeferred<String?>()
        val raced = if (skipFastPath) null else inFlight.putIfAbsent(cacheKey, deferred)
        if (raced != null) return raced.await()

        return try {
            val resolved = resolveYouTubeStream(videoId, skipFastPath)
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
        quality: DownloadQuality = DownloadQuality.LOW,
        skipFastPath: Boolean = false
    ): String? {
        val ytId = extractYouTubeId(page)
        if (ytId != null) return audioStreamUrl(ytId, quality, skipFastPath)

        if (!skipFastPath) cachedUrl(page)?.let { return it } else urlCache.remove(page)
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

    private suspend fun resolveYouTubeStream(
        videoId: String,
        skipFastPath: Boolean = false
    ): String? = withContext(Dispatchers.IO) {
        val proxy = downloader.lookupProxy
        // Fast path: race direct YouTube Innertube HTTPS + Piped in parallel (~200–400 ms,
        // zero Python subprocess startup). First non-null verified stream wins and cancels the other.
        val fastUrl: String? = if (skipFastPath) null else run {
            val sources = buildList<suspend () -> String?> {
                add { innertube.audioStreamUrl(videoId, proxy) }
                if (piped != null) {
                    add { piped.audioStreamUrl(videoId, proxy)?.takeIf { YouTubeInnertube.probeStream(it, proxy) } }
                }
            }
            if (sources.size == 1) {
                runCatching { sources.first().invoke() }.getOrNull()
            } else {
                val tally = HttpTally()
                val winner = Channel<String?>(Channel.UNLIMITED)
                val jobs = sources.map { source ->
                    RACE_SCOPE.launch(Dispatchers.IO + Http.counting(tally)) {
                        val found = try {
                            source()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            null
                        }
                        winner.trySend(found)
                    }
                }
                try {
                    var resolved: String? = null
                    repeat(sources.size) {
                        val candidate = winner.receive()
                        if (candidate != null && resolved == null) {
                            resolved = candidate
                            tally.abandon()
                            jobs.forEach { it.cancel() }
                            return@run resolved
                        }
                    }
                    resolved
                } finally {
                    tally.abandon()
                    jobs.forEach { it.cancel() }
                }
            }
        }
        if (fastUrl != null) return@withContext fastUrl

        if (downloader.hasYouTubeCookies || skipFastPath) {
            resolveViaYtDlp(videoId)?.let { return@withContext it }
            if (!skipFastPath) return@withContext innertube.iosPreviewStreamUrl(videoId, proxy)
            return@withContext null
        } else {
            // Anonymous/VPN IPs often get LOGIN_REQUIRED from ANDROID_VR and yt-dlp alike; try
            // the capped fragmented-MP4 IOS preview stream (~300 ms) before spawning Python yt-dlp.
            innertube.iosPreviewStreamUrl(videoId, proxy)?.let { return@withContext it }
            return@withContext resolveViaYtDlp(videoId)
        }
    }

    private suspend fun resolveViaYtDlp(videoId: String): String? = withContext(Dispatchers.IO) {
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
        }.onFailure {
            android.util.Log.w("YouTubePreview", "yt-dlp preview failed for $videoId", it)
        }.getOrNull()
    }

    private fun cachedUrl(key: String): String? {
        val entry = urlCache[key] ?: return null
        if (System.currentTimeMillis() - entry.storedAt < URL_CACHE_TTL_MS) return entry.url
        urlCache.remove(key, entry)
        return null
    }

    private companion object {
        val RACE_SCOPE = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        const val URL_CACHE_TTL_MS = 45L * 60 * 1000
        val YOUTUBE_ID_REGEX = Regex(
            """(?:youtube\.com/(?:watch\?.*v=|shorts/|embed/|live/)|youtu\.be/)([A-Za-z0-9_-]{11})"""
        )

        fun extractYouTubeId(url: String): String? =
            YOUTUBE_ID_REGEX.find(url)?.groupValues?.getOrNull(1)
    }
}
