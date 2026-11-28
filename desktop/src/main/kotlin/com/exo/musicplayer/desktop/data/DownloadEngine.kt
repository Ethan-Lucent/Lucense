package com.exo.musicplayer.desktop.data

import com.exo.musicplayer.data.download.DownloadFormat
import com.exo.musicplayer.data.download.DownloadQuality
import com.exo.musicplayer.data.playlist.PlaylistLinks
import com.exo.musicplayer.desktop.download.DesktopYouTubeBackend
import com.exo.musicplayer.desktop.download.DownloadProgress
import com.exo.musicplayer.desktop.download.YtDlp
import com.exo.musicplayer.data.youtube.YtDlpFlatSearch
import java.io.File

/**
 * What the downloader runs: yt-dlp, spotdl and the playlist reading. Held
 * behind this so a test can drive every download path with files of its own,
 * with no program started and no network.
 */
internal interface DownloadEngine {

    suspend fun download(
        target: String,
        destination: File,
        format: DownloadFormat?,
        embedThumbnail: Boolean,
        wholePlaylist: Boolean,
        quality: DownloadQuality,
        cutNonMusic: Boolean = false,
        onProgress: (DownloadProgress) -> Unit
    ): Result<List<File>>

    suspend fun downloadSpotify(
        url: String,
        destination: File,
        format: DownloadFormat?,
        quality: DownloadQuality,
        onProgress: (DownloadProgress) -> Unit
    ): Result<List<File>>

    suspend fun playlist(url: String): Pair<YtDlpFlatSearch.Playlist?, String?>

    /** Reads a Spotify, SoundCloud or Apple Music track/album/playlist directly without yt-dlp. */
    suspend fun readLink(url: String): PlaylistLinks.Outcome = PlaylistLinks.read(url)
    /** Kills any active download subprocesses (called on app exit). */
    fun stopAll() {}
}

/** The real thing. */
internal class YtDlpEngine(private val youtube: DesktopYouTubeBackend) : DownloadEngine {

    private val active = java.util.concurrent.ConcurrentHashMap.newKeySet<Process>()

    private fun track(process: Process) {
        active += process
        process.onExit().whenComplete { p, _ -> active -= p }
    }

    override fun stopAll() {
        active.forEach { p -> runCatching { p.destroyForcibly() } }
        active.clear()
    }

    override suspend fun download(
        target: String,
        destination: File,
        format: DownloadFormat?,
        embedThumbnail: Boolean,
        wholePlaylist: Boolean,
        quality: DownloadQuality,
        cutNonMusic: Boolean,
        onProgress: (DownloadProgress) -> Unit
    ): Result<List<File>> = YtDlp.download(
        target = target,
        destination = destination,
        format = format,
        embedThumbnail = embedThumbnail,
        wholePlaylist = wholePlaylist,
        quality = quality,
        cutNonMusic = cutNonMusic,
        onProgress = onProgress,
        registerProcess = ::track
    )

    override suspend fun downloadSpotify(
        url: String,
        destination: File,
        format: DownloadFormat?,
        quality: DownloadQuality,
        onProgress: (DownloadProgress) -> Unit
    ): Result<List<File>> = YtDlp.downloadSpotify(
        url = url,
        destination = destination,
        format = format,
        quality = quality,
        onProgress = onProgress,
        registerProcess = ::track
    )

    override suspend fun playlist(url: String): Pair<YtDlpFlatSearch.Playlist?, String?> = youtube.playlist(url)
}
