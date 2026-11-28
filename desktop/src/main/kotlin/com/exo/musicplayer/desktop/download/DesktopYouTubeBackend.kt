package com.exo.musicplayer.desktop.download

import com.exo.musicplayer.data.playlist.PlaylistLinks
import com.exo.musicplayer.data.download.DownloadQuality
import com.exo.musicplayer.data.youtube.YouTubeBackend
import com.exo.musicplayer.data.youtube.YouTubeVideo
import com.exo.musicplayer.data.youtube.YtDlpFlatSearch
import com.exo.musicplayer.desktop.data.NetworkProxy
import com.exo.musicplayer.desktop.data.ToolPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * YouTube search through the bundled yt-dlp.
 *
 * The reliable half of the search chain. Slower than a Piped call — around
 * three seconds against half a second, measured — but it is the same binary
 * that performs the download, so if a search works the download will too, and
 * it keeps working when every public front-end is down.
 *
 * Every subprocess drains stderr concurrently (preventing pipe-buffer deadlocks),
 * enforces a hard timeout, and destroys the child process in finally so a hung
 * or cancelled call never leaks an orphan yt-dlp process.
 */
class DesktopYouTubeBackend : YouTubeBackend {

    override val label = "yt-dlp"

    override suspend fun search(query: String, limit: Int): List<YouTubeVideo> =
        flatSearch(YtDlpFlatSearch.target(query, limit), label)

    /**
     * Runs yt-dlp with [args], draining stdout and stderr concurrently, enforcing [timeoutSeconds],
     * and destroying the process on timeout/cancellation. Returns (stdout, firstErrorLine).
     */
    private fun runYtDlp(args: List<String>, timeoutSeconds: Long, captureError: Boolean = true): Pair<String, String?> {
        val process = ProcessBuilder(args)
            .redirectErrorStream(false)
            .also(NetworkProxy::configure)
            .start()
        var errors = ""
        val drain = Thread({
            errors = runCatching {
                if (captureError) {
                    process.errorStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                } else {
                    process.errorStream.use { input ->
                        val buf = ByteArray(4096)
                        while (input.read(buf) >= 0) { /* discard */ }
                    }
                    ""
                }
            }.getOrDefault("")
        }, "yt-dlp-stderr").apply { isDaemon = true; start() }

        // Watchdog kills a stalled yt-dlp even if stdout read() is blocked in native I/O.
        val watchdog = Thread({
            if (!runCatching { process.waitFor(timeoutSeconds, TimeUnit.SECONDS) }.getOrDefault(false)) {
                process.destroyForcibly()
            }
        }, "yt-dlp-timeout").apply { isDaemon = true; start() }

        try {
            val out = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly()
            drain.join(2_000)
            val err = if (captureError) {
                errors.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("ERROR") }
            } else {
                null
            }
            return out to err
        } finally {
            watchdog.interrupt()
            if (process.isAlive) process.destroyForcibly()
        }
    }

    /**
     * Every song of a list read in full, for a SoundCloud set whose flat
     * listing names none of them: yt-dlp's printed lines, or why not.
     */
    suspend fun printedSongs(url: String): Pair<String?, String?> = withContext(Dispatchers.IO) {
        val exe = ToolPaths.ytDlp
        if (!exe.isFile) return@withContext null to "yt-dlp is missing from this installation."
        runCatching {
            val (out, err) = runYtDlp(
                buildList {
                    add(exe.absolutePath)
                    add(url)
                    addAll(PlaylistLinks.PRINT_ARGUMENTS)
                    addAll(NetworkProxy.ytDlpArgs() + YouTubeSignIn.ytDlpArgs())
                    addAll(YT_DLP_NETWORK)
                },
                timeoutSeconds = LONG_TIMEOUT_SECONDS
            )
            out.takeIf { it.isNotBlank() } to err
        }.getOrElse { null to it.message }
    }

    /**
     * What a playlist link holds, without downloading any of it; with yt-dlp's
     * own error when it can't be read (a private playlist, a dead link).
     */
    suspend fun playlist(url: String, limit: Int? = null): Pair<YtDlpFlatSearch.Playlist?, String?> = withContext(Dispatchers.IO) {
        val exe = ToolPaths.ytDlp
        if (!exe.isFile) return@withContext null to "yt-dlp is missing from this installation."

        runCatching {
            val (json, err) = runYtDlp(
                buildList {
                    add(exe.absolutePath)
                    add(url)
                    addAll(YtDlpFlatSearch.PLAYLIST_ARGUMENTS)
                    limit?.let { addAll(listOf("--playlist-end", "$it")) }
                    addAll(NetworkProxy.ytDlpArgs() + YouTubeSignIn.ytDlpArgs())
                    addAll(YT_DLP_NETWORK)
                },
                timeoutSeconds = PLAYLIST_TIMEOUT_SECONDS
            )
            YtDlpFlatSearch.parsePlaylist(json, label) to err
        }.getOrElse { null to it.message }
    }

    /**
     * YouTube's home page as the signed-in account sees it, as far as its
     * first [limit] suggestions; with yt-dlp's error line when it couldn't.
     */
    suspend fun homeFeed(limit: Int): Pair<YtDlpFlatSearch.Feed?, String?> = withContext(Dispatchers.IO) {
        val exe = ToolPaths.ytDlp
        if (!exe.isFile) return@withContext null to "yt-dlp is missing from this installation."
        runCatching {
            val (json, err) = runYtDlp(
                buildList {
                    add(exe.absolutePath)
                    add(YtDlpFlatSearch.HOME_FEED)
                    addAll(YtDlpFlatSearch.feedArguments(limit))
                    addAll(NetworkProxy.ytDlpArgs() + YouTubeSignIn.ytDlpArgs())
                    addAll(YT_DLP_NETWORK)
                },
                timeoutSeconds = PLAYLIST_TIMEOUT_SECONDS
            )
            YtDlpFlatSearch.parseFeed(json, label) to err
        }.getOrElse { null to it.message }
    }

    private suspend fun flatSearch(target: String, label: String): List<YouTubeVideo> =
        withContext(Dispatchers.IO) {
            val exe = ToolPaths.ytDlp
            if (!exe.isFile) return@withContext emptyList()

            runCatching {
                val (json, _) = runYtDlp(
                    buildList {
                        add(exe.absolutePath)
                        add(target)
                        addAll(YtDlpFlatSearch.ARGUMENTS)
                        addAll(NetworkProxy.ytDlpArgs() + YouTubeSignIn.ytDlpArgs())
                        addAll(YT_DLP_NETWORK)
                    },
                    timeoutSeconds = SEARCH_TIMEOUT_SECONDS,
                    captureError = false
                )
                YtDlpFlatSearch.parse(json, label)
            }.getOrDefault(emptyList())
        }

    /**
     * Resolves a direct, playable audio URL for [videoId].
     */
    suspend fun audioStreamUrl(
        videoId: String,
        quality: DownloadQuality = DownloadQuality.LOW
    ): String? = audioUrl("https://www.youtube.com/watch?v=$videoId", quality)

    /** The audio's own address on any page yt-dlp reads: a YouTube video, a SoundCloud track. */
    suspend fun audioUrl(
        page: String,
        quality: DownloadQuality = DownloadQuality.LOW
    ): String? = withContext(Dispatchers.IO) {
        val exe = ToolPaths.ytDlp
        if (!exe.isFile) return@withContext null

        runCatching {
            val (out, _) = runYtDlp(
                buildList {
                    add(exe.absolutePath)
                    add(page)
                    addAll(listOf("-f", quality.formatSelector, "-g", "--no-warnings", "--no-playlist", "--ignore-config"))
                    addAll(ytDlpJsEngine() + NetworkProxy.ytDlpArgs() + YouTubeSignIn.ytDlpArgs() + YT_DLP_NETWORK)
                },
                timeoutSeconds = STREAM_TIMEOUT_SECONDS,
                captureError = false
            )
            out.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("http") }
        }.getOrNull()
    }

    private companion object {
        const val SEARCH_TIMEOUT_SECONDS = 45L
        const val STREAM_TIMEOUT_SECONDS = 60L
        const val PLAYLIST_TIMEOUT_SECONDS = 120L
        const val LONG_TIMEOUT_SECONDS = 300L
    }
}
