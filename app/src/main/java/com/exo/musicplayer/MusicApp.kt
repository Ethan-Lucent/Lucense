package com.exo.musicplayer

import android.app.Application
import android.content.Context
import android.os.StrictMode
import androidx.media3.common.util.UnstableApi
import com.exo.musicplayer.data.prefs.AppPrefs
import com.exo.musicplayer.playback.PlayerHost
import com.exo.musicplayer.playback.SleepTimer
import com.exo.musicplayer.data.ingest.TrackImporter
import com.exo.musicplayer.data.repo.LibraryRepository
import com.exo.musicplayer.data.recognition.ShazamClient
import com.exo.musicplayer.data.repo.LyricsRepository
import com.exo.musicplayer.data.repo.StatsRepository
import com.exo.musicplayer.data.weather.WeatherRepository
import com.exo.musicplayer.playback.AudioFxSettings
import com.exo.musicplayer.playback.AudioOutputRepository
import com.exo.musicplayer.playback.InterruptionSettings
import com.exo.musicplayer.playback.ListeningRecorder
import com.exo.musicplayer.ui.theme.ThemeSettings
import com.exo.musicplayer.playback.PlaybackConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Poor-man's DI. The app has a handful of long-lived collaborators, so a
 * container on the Application beats pulling in a framework.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class MusicApp : Application() {

    /**
     * Main-dispatched on purpose: PlaybackConnection drives a MediaController,
     * and Media3 throws if a controller is touched off its application thread.
     * Everything genuinely blocking (file copies, Room writes) switches
     * dispatcher itself.
     */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val library: LibraryRepository by lazy { LibraryRepository(this) }
    val removedTracks: com.exo.musicplayer.data.ingest.RemovedTracksStore by lazy {
        com.exo.musicplayer.data.ingest.RemovedTracksStore(this)
    }
    val importer: TrackImporter by lazy { TrackImporter(this) }
    val watchedFolders: com.exo.musicplayer.data.ingest.WatchedFolders by lazy {
        com.exo.musicplayer.data.ingest.WatchedFolders(this)
    }
    val stats: StatsRepository by lazy { StatsRepository(this) }
    val weather: WeatherRepository by lazy { WeatherRepository(this) }
    val shazam: ShazamClient by lazy { ShazamClient() }
    val lyrics: LyricsRepository by lazy { LyricsRepository(this, prefs) }
    val themeSettings: ThemeSettings by lazy { ThemeSettings(this) }
    val audioFx: AudioFxSettings by lazy { AudioFxSettings(this) }
    val aiStems: com.exo.musicplayer.playback.AndroidAiStemSeparator by lazy {
        com.exo.musicplayer.playback.AndroidAiStemSeparator(this)
    }
    val audioOutputs: AudioOutputRepository by lazy { AudioOutputRepository(this) }
    val interruption: InterruptionSettings by lazy { InterruptionSettings(this) }
    val prefs: AppPrefs by lazy { AppPrefs(this) }
    val compat: com.exo.musicplayer.compat.AndroidCompatibilityFacade by lazy {
        com.exo.musicplayer.compat.AndroidCompatibilityFacade(this)
    }

    /** YouTube's sign-in for yt-dlp, when the user has given one. */
    val youtubeCookies: com.exo.musicplayer.data.download.YouTubeCookies by lazy {
        com.exo.musicplayer.data.download.YouTubeCookies(this)
    }
    val appUpdater: com.exo.musicplayer.data.update.AndroidAppUpdater by lazy {
        com.exo.musicplayer.data.update.AndroidAppUpdater(this)
    }
    /** Shared across Download, Discover, and Identify so runtime init and caches are reused. */
    val downloader: com.exo.musicplayer.data.download.YtDlpDownloader by lazy {
        com.exo.musicplayer.data.download.YtDlpDownloader(this)
    }
    val piped: com.exo.musicplayer.data.youtube.PipedYouTubeBackend by lazy {
        com.exo.musicplayer.data.youtube.PipedYouTubeBackend()
    }
    val youtubeBackend: com.exo.musicplayer.data.youtube.AndroidYouTubeBackend by lazy {
        com.exo.musicplayer.data.youtube.AndroidYouTubeBackend(downloader, piped)
    }
    val sleep: SleepTimer by lazy { SleepTimer() }

    /** The running player service, while there is one. */
    private var host: PlayerHost? = null

    fun attachHost(service: PlayerHost) {
        host = service
        playback.onHostReady()
    }

    fun detachHost(service: PlayerHost) {
        if (host === service) host = null
    }

    private val recorder: ListeningRecorder by lazy {
        ListeningRecorder(appScope, stats, library, weather)
    }

    val playback: PlaybackConnection by lazy {
        PlaybackConnection(
            context = this,
            scope = appScope,
            host = { host },
            onTrackStarted = { trackId -> recorder.onTrackStarted(trackId) },
            onElapsed = { deltaMs -> recorder.onElapsed(deltaMs) },
            onPlaybackPaused = { recorder.flush() }
        )
    }

    val listeningParty: com.exo.musicplayer.data.sync.ListeningPartyClient by lazy {
        com.exo.musicplayer.data.sync.ListeningPartyClient(this, appScope)
    }

    override fun onCreate() {
        super.onCreate()
        // Development builds name any disk or network work done on the main
        // thread, and anything leaked, in the log. Releases don't carry this.
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build()
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder().detectLeakedClosableObjects().detectLeakedSqlLiteObjects()
                    .detectActivityLeaks().penaltyLog().build()
            )
        }
        // Bound straight away, so the service is up - and has put back what
        // was playing last time - before anything on screen asks for it.
        playback.connect()
        // Precompute the Kaiser-sinc window table off the playback & UI threads.
        appScope.launch(Dispatchers.Default) {
            com.exo.musicplayer.playback.MusicSpeedPitchProcessor.warmUp()
        }
        appScope.launch {
            // Defer cold-start housekeeping so first frame & playback bind get full I/O priority.
            kotlinx.coroutines.delay(4_000L)
            // Storage the user cleared behind our back shouldn't leave ghost rows.
            library.pruneMissingFiles()
            importer.cleanupOrphans()
            // Incrementally import any new audio files from persisted SAF watched folders.
            watchedFolders.scanAll(importer)
            // Also scan Downloads when audio/storage permission is granted and enabled.
            if (prefs.autoScanDownloads.value && com.exo.musicplayer.data.ingest.DeviceAudioScanner.hasAudioPermission(this@MusicApp)) {
                com.exo.musicplayer.data.ingest.DeviceAudioScanner.scanAndImport(
                    context = this@MusicApp,
                    importer = importer,
                    downloadsOnly = true
                )
            }
            // Pre-warm bundled Python/yt-dlp/FFmpeg off the UI thread so the first
            // preview or download doesn't stall unpacking binaries, and refresh stale
            // yt-dlp silently in the background instead of blocking a download.
            launch(Dispatchers.IO) {
                appUpdater.cleanupStaleApks(BuildConfig.VERSION_NAME)
                if (downloader.ensureReady() && downloader.stale) {
                    downloader.updateIfStale()
                }
            }
        }
    }
}

val Context.musicApp: MusicApp
    get() = applicationContext as MusicApp
