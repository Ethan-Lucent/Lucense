package com.exo.musicplayer.desktop.data

import com.exo.musicplayer.compat.AudioDeviceConnectAction
import com.exo.musicplayer.compat.AudioDeviceDisconnectAction
import com.exo.musicplayer.compat.AudioDeviceKind
import com.exo.musicplayer.compat.AudioDeviceTracker
import com.exo.musicplayer.compat.DesktopEnvironmentDetector
import com.exo.musicplayer.compat.SystemDiagnosticsReport
import com.exo.musicplayer.data.sync.DiscoveredParty
import com.exo.musicplayer.data.sync.LanPartyScanner
import com.exo.musicplayer.data.sync.LanSyncProtocol
import com.exo.musicplayer.data.sync.LanSyncSnapshot
import com.exo.musicplayer.data.sync.PartyAction
import com.exo.musicplayer.data.sync.PartyCommand
import com.exo.musicplayer.data.sync.PartyListener
import com.exo.musicplayer.data.sync.SyncPlaylist
import com.exo.musicplayer.data.sync.SyncTrackKey
import com.exo.musicplayer.data.sync.SyncTrackMeta
import com.exo.musicplayer.desktop.system.DesktopAudioHotplugMonitor
import com.exo.musicplayer.desktop.system.DesktopCompatibilityFacade
import com.exo.musicplayer.desktop.system.DesktopPartyClient
import com.exo.musicplayer.desktop.system.LanSyncServer
import com.exo.musicplayer.desktop.system.LinuxTray
import com.exo.musicplayer.desktop.system.ListeningPartyHost
import com.exo.musicplayer.desktop.system.Platform
import com.exo.musicplayer.desktop.system.Mpris
import com.exo.musicplayer.desktop.system.WindowsGraphicsGuard
import com.exo.musicplayer.desktop.system.GraphicsRendererMode
import com.exo.musicplayer.desktop.system.WindowsSmtc
import com.exo.musicplayer.desktop.system.SystemWakeMonitor
import com.exo.musicplayer.desktop.ui.Glass
import com.exo.musicplayer.desktop.ui.Advanced
import com.exo.musicplayer.desktop.ui.Notes
import com.exo.musicplayer.desktop.ui.UI_SCALES
import com.exo.musicplayer.desktop.ui.UiScale
import com.exo.musicplayer.desktop.ui.SettingsTab
import com.exo.musicplayer.desktop.download.YouTubeAhead
import com.exo.musicplayer.desktop.download.YouTubeSignIn
import com.exo.musicplayer.data.playlist.ParsedPlaylist
import com.exo.musicplayer.data.youtube.StreamItem
import com.exo.musicplayer.data.youtube.StreamResolver
import com.exo.musicplayer.data.youtube.StreamQueue
import com.exo.musicplayer.data.playlist.PlaylistLinks
import com.exo.musicplayer.data.audio.Trim
import androidx.compose.ui.graphics.toArgb
import com.exo.musicplayer.data.art.CoverColour
import com.exo.musicplayer.data.library.AutoPlaylist
import com.exo.musicplayer.data.library.DuplicateMatcher
import com.exo.musicplayer.data.library.SearchQuery
import com.exo.musicplayer.data.library.Genres
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import com.exo.musicplayer.data.download.DownloadQuality
import com.exo.musicplayer.data.download.LinkResolver
import com.exo.musicplayer.data.download.ResolvedLink
import com.exo.musicplayer.data.library.TelegramName
import com.exo.musicplayer.data.lyrics.GeniusLyricsProvider
import com.exo.musicplayer.data.lyrics.KuGouLyricsProvider
import com.exo.musicplayer.data.lyrics.LrcLibProvider
import com.exo.musicplayer.data.lyrics.LyricsFetch
import com.exo.musicplayer.data.lyrics.LyricsProviderChain
import com.exo.musicplayer.data.lyrics.LyricsRunMemo
import com.exo.musicplayer.data.lyrics.LyricsTerm
import com.exo.musicplayer.data.lyrics.MusixmatchLyricsProvider
import com.exo.musicplayer.data.lyrics.NeteaseLyricsProvider
import com.exo.musicplayer.data.lyrics.QQMusicLyricsProvider
import com.exo.musicplayer.data.lyrics.tidyLyrics
import com.exo.musicplayer.data.net.Http
import com.exo.musicplayer.data.recognition.AudiusProvider
import com.exo.musicplayer.data.recognition.DeezerProvider
import com.exo.musicplayer.data.recognition.GeniusLyricSearch
import com.exo.musicplayer.data.recognition.GeniusMetadataProvider
import com.exo.musicplayer.data.recognition.ITunesProvider
import com.exo.musicplayer.data.recognition.InternetArchiveProvider
import com.exo.musicplayer.data.recognition.MetadataProviderChain
import com.exo.musicplayer.data.recognition.MusicBrainzProvider
import com.exo.musicplayer.data.recognition.MatchRanker
import com.exo.musicplayer.data.recognition.MusicMatch
import com.exo.musicplayer.data.recognition.NeteaseLyricSearch
import com.exo.musicplayer.data.recognition.RecognitionResult
import com.exo.musicplayer.data.net.HttpTally
import com.exo.musicplayer.data.recognition.ShazamClient
import com.exo.musicplayer.data.recognition.YouTubeSearchProvider
import com.exo.musicplayer.data.playlist.ImportResult
import com.exo.musicplayer.data.playlist.PlaylistEntry
import com.exo.musicplayer.data.playlist.PlaylistFile
import com.exo.musicplayer.data.update.Updates
import com.exo.musicplayer.desktop.update.InstallLayout
import com.exo.musicplayer.desktop.update.UpdateController
import com.exo.musicplayer.desktop.update.UpdateNotice
import com.exo.musicplayer.desktop.update.UpdateState
import com.exo.musicplayer.data.weather.Affinity
import com.exo.musicplayer.data.weather.GeoPlace
import com.exo.musicplayer.data.weather.OpenMeteo
import com.exo.musicplayer.data.weather.WeatherAffinity
import com.exo.musicplayer.data.weather.WeatherCondition
import com.exo.musicplayer.data.weather.WeatherSnapshot
import com.exo.musicplayer.data.download.YouTubeTrouble
import com.exo.musicplayer.data.download.DownloadFormat
import com.exo.musicplayer.desktop.AppVersion
import com.exo.musicplayer.data.audio.OnnxStemModel
import com.exo.musicplayer.data.audio.StemEngineMode
import com.exo.musicplayer.desktop.audio.AiSplitterStatus
import com.exo.musicplayer.desktop.audio.AiStemSeparator
import com.exo.musicplayer.desktop.audio.AudioDevices
import com.exo.musicplayer.desktop.audio.DesktopAudioOutput
import com.exo.musicplayer.desktop.audio.MediaAudio
import com.exo.musicplayer.desktop.audio.SampleOutcome
import com.exo.musicplayer.desktop.audio.StemFiles
import com.exo.musicplayer.desktop.audio.StemHardwareProbe
import com.exo.musicplayer.desktop.audio.StemMixState
import com.exo.musicplayer.data.youtube.PipedYouTubeBackend
import com.exo.musicplayer.data.youtube.YouTubeLinkFinder
import com.exo.musicplayer.data.youtube.YouTubeSearch
import com.exo.musicplayer.data.youtube.YouTubeVideo
import com.exo.musicplayer.data.youtube.YtDlpFlatSearch
import com.exo.musicplayer.desktop.audio.PreviewPlayer
import com.exo.musicplayer.data.lyrics.LyricsTranslator
import com.exo.musicplayer.data.lyrics.SavedTranslations
import com.exo.musicplayer.data.lyrics.LrcParser
import com.exo.musicplayer.data.youtube.PreviewLabel
import androidx.compose.runtime.mutableStateMapOf
import com.exo.musicplayer.data.discover.Discovery
import com.exo.musicplayer.data.discover.DiscoverTrack
import com.exo.musicplayer.data.discover.DiscoverBrowser
import com.exo.musicplayer.data.discover.YouTubeForYou
import com.exo.musicplayer.desktop.audio.SongGraph
import com.exo.musicplayer.desktop.download.DesktopYouTubeBackend
import com.exo.musicplayer.desktop.audio.PlaybackEngine
import com.exo.musicplayer.desktop.audio.Volume
import com.exo.musicplayer.desktop.download.ToolStatus
import com.exo.musicplayer.desktop.download.YtDlp
import com.exo.musicplayer.desktop.library.AudioKind
import com.exo.musicplayer.desktop.library.FolderWatcher
import com.exo.musicplayer.desktop.system.DiscordPresence
import com.exo.musicplayer.desktop.system.FileAssociations
import com.exo.musicplayer.desktop.system.DuckKey
import com.exo.musicplayer.desktop.system.Explorer
import com.exo.musicplayer.desktop.system.GlobalHotkey
import com.exo.musicplayer.desktop.library.DesktopTrack
import com.exo.musicplayer.desktop.library.FolderLibrary
import com.exo.musicplayer.desktop.system.MediaKeys
import com.exo.musicplayer.desktop.ui.AccentChoice
import com.exo.musicplayer.desktop.ui.BackdropStyle
import com.exo.musicplayer.desktop.ui.DesktopFxState
import com.exo.musicplayer.desktop.ui.Palette
import com.exo.musicplayer.desktop.ui.Modals
import com.exo.musicplayer.desktop.ui.MouseButtonsMode
import com.exo.musicplayer.desktop.ui.NavHistory
import com.exo.musicplayer.desktop.ui.NavPlace
import com.exo.musicplayer.desktop.ui.ReactiveIntensity
import com.exo.musicplayer.desktop.ui.ReactiveMode
import com.exo.musicplayer.desktop.ui.SidePanelKind
import com.exo.musicplayer.desktop.ui.ThemeColors
import com.exo.musicplayer.desktop.ui.UnfocusedBackdropMode
import com.exo.musicplayer.util.AudioTypes
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import com.exo.musicplayer.desktop.system.SongNotifications

/**
 * Everything the Windows UI reads and acts on.
 *
 * A single observable state holder rather than thirty hoisted parameters. The
 * screens grew past the point where threading callbacks through the shell was
 * readable, and unlike Android there is no ViewModel to inherit — so this plays
 * the same role, owning the store, the playback engine and the provider chains,
 * and exposing plain Compose state.
 *
 * Every network and disk call goes through [io]; Compose state is only ever
 * written from the caller's (main) dispatcher.
 */
@Stable
class DesktopController(parent: CoroutineScope) {

    /**
     * The controller's own scope, supervised.
     *
     * Everything in here is launched from it. As a plain child of the window's
     * scope, the first job to throw - an unreadable file, a service dying
     * mid-call - cancelled that scope, and with it every later scan, lyric
     * fetch, download and identification, silently, until the app was
     * restarted. Supervised, a failure stays where it happened, and the handler
     * clears whatever was marked as running so nothing is left spinning for
     * work that has died.
     */
    private val scope = CoroutineScope(
        parent.coroutineContext +
            SupervisorJob(parent.coroutineContext[Job]) +
            CoroutineExceptionHandler { _, error ->
                scanning = false
                lyricsLoading = false
                youtubeBusy = false
                identifyTabs.values.forEach { it.busy = false }
                merging = false
                // A bulk run left "running" refuses every later run, so it is ended here too.
                if (bulk.running) {
                    bulk = bulk.copy(running = false, current = "", stopped = true, finishedNote = "Stopped: something went wrong.")
                }
                System.err.println("Lucense: a background job failed: ${error.stackTraceToString()}")
            }
    )

    val settings = DesktopSettings()
    val store = DesktopStore(AppDirs.database)
    val engine = PlaybackEngine(AudioDevices.playbackRateFast(settings.outputRate, settings.cachedServerRate))

    /** The playing song read ahead, for the Waves background. */
    val songGraph = SongGraph(engine)

    init {
        ThemeColors.decode(settings.customTheme)?.let(Palette::setCustom)
        Palette.setStars(ThemeColors.parse(settings.backdropColor))
        Palette.setLyricsActive(ThemeColors.parse(settings.lyricsActiveColor))
        Palette.setLyricsInactive(ThemeColors.parse(settings.lyricsInactiveColor))
        val savedAccent = AccentChoice.fromName(settings.accentName)
        val initialAccent = if (settings.christmasThemeEnabled && com.exo.musicplayer.desktop.ui.isChristmasSeason()) {
            if (savedAccent.light) AccentChoice.CHRISTMAS_LIGHT else AccentChoice.CHRISTMAS
        } else {
            savedAccent
        }
        Palette.use(initialAccent)
    }

    // ---- Providers ----------------------------------------------------------
    //
    // Seven catalogues, four lyric tiers. Identical to the Android build: the
    // implementations live in :shared, so neither platform has its own copy to
    // fall out of date.

    private val catalogue by lazy {
        MetadataProviderChain(
            listOf(
                ITunesProvider(),
                DeezerProvider(),
                MusicBrainzProvider(),
                AudiusProvider(),
                InternetArchiveProvider(),
                YouTubeSearchProvider(),
                GeniusMetadataProvider()
            )
        )
    }

    /**
     * Where the bulk cover and tag tools look, fastest & richest first: iTunes and
     * Deezer answer in ~250–350 ms with square official album art, album, year and genre;
     * YouTube, Audius and Genius catch unofficial/independent tracks; MusicBrainz sits
     * last for the long tail. A circuit breaker skips providers that fail repeatedly.
     */
    private val libraryLookup by lazy {
        MetadataProviderChain(
            listOf(
                ITunesProvider(),
                DeezerProvider(),
                YouTubeSearchProvider(),
                AudiusProvider(),
                GeniusMetadataProvider(),
                MusicBrainzProvider()
            ),
            breaker = com.exo.musicplayer.data.lyrics.ProviderBreaker()
        )
    }

    private val musixmatchProvider by lazy { MusixmatchLyricsProvider(tokenProvider = { musixmatchToken }) }

    private val lyricsChain by lazy {
        LyricsProviderChain(
            listOf(
                LrcLibProvider(),
                KuGouLyricsProvider(),
                NeteaseLyricsProvider(),
                GeniusLyricsProvider(),
                QQMusicLyricsProvider(),
                musixmatchProvider
            ),
            isOn = { label -> lyricsProviderActive(label) }
        )
    }

    /**
     * Lyric-text search, kept separate from the catalogue chain.
     *
     * Only these two index the words themselves; sending a remembered line to
     * iTunes or MusicBrainz returns nothing, so mixing them in would only add
     * latency and empty rows.
     */
    private val lyricSearch by lazy {
        MetadataProviderChain(
            listOf(GeniusLyricSearch(), NeteaseLyricSearch())
        )
    }

    private val shazam by lazy { ShazamClient() }

    init {
        // Every path that writes a tag goes through TagWriter, so this is the
        // one place that has to remember what was there first.
        TagWriter.beforeChange = { file, original ->
            val path = file.absolutePath
            runCatching {
                store.rememberOriginal(
                    path = path,
                    title = original.title,
                    artist = original.artist,
                    album = original.album,
                    year = original.year,
                    genre = original.genre
                )
            }
            if (originals.add(path)) revertable = originals.size
        }

        // The engine rolls into the next song by itself now, so everything that
        // used to happen when the controller started a track has to happen here
        // too. This arrives on the playback thread, so nothing may block: the
        // work is handed straight to the scope.
        engine.onAdvanced = { finished, started ->
            scope.launch {
                // It reached the end, so that is how much of it was heard -
                // by the time this runs the position already belongs to the
                // song that followed it.
                closeListenEvent(finished.durationMs)
                openListenEvent(started)
                engine.trackGain = gainFor(started)
                loadLyricsFor(started)
                followCover(started)
                applyFxFor(started)
                refreshCachedStemsFor(started)
                tellDiscord()
                refreshUpNext()
                rememberPlace()
                partyHost.bumpRevision()
            }
        }
    }

    // ---- Library ------------------------------------------------------------

    var folders by mutableStateOf(settings.folders)
        private set
    var tracks by mutableStateOf<List<DesktopTrack>>(emptyList())
        private set
    var scanning by mutableStateOf(false)
        private set
    var scanned by mutableStateOf(0)
        private set
    var scanningName by mutableStateOf("")
        private set

    init {
        // Every song's row cover into memory, in the background, so the lists
        // scroll with their covers there already. Started again when the library
        // changes; after a moment, so that a scan's run of changes starts it once
        // and the first screen's covers come first.
        scope.launch {
            var lastWarmedPaths: Set<String> = emptySet()
            snapshotFlow { tracks }.collectLatest { library ->
                delay(800)
                val paths = library.mapTo(HashSet(library.size)) { it.file.absolutePath }
                if (paths == lastWarmedPaths) return@collectLatest
                lastWarmedPaths = paths
                Covers.warm(library)
            }
        }
    }

    var query by mutableStateOf("")

    /** What the Albums and Artists pages are searched for, each its own. */
    var albumQuery by mutableStateOf("")
    var artistQuery by mutableStateOf("")

    fun collectionQuery(kind: CollectionKind): String = if (kind == CollectionKind.ALBUMS) albumQuery else artistQuery

    fun searchCollection(kind: CollectionKind, text: String) {
        if (kind == CollectionKind.ALBUMS) albumQuery = text else artistQuery = text
    }

    /** The album and the artist open on a page of their own, by card key; null shows the cards. */
    var openAlbum by mutableStateOf<String?>(null)
        private set
    var openArtist by mutableStateOf<String?>(null)
        private set

    fun openGroupKey(kind: CollectionKind): String? = if (kind == CollectionKind.ALBUMS) openAlbum else openArtist

    fun openGroup(kind: CollectionKind, key: String?) {
        if (kind == CollectionKind.ALBUMS) openAlbum = key else openArtist = key
    }

    /** Which of those pages is on screen, if one is: what Escape goes back from. */
    var groupPageShown by mutableStateOf<CollectionKind?>(null)

    /** Back from the album or artist page on screen to the cards; false when none is showing. */
    fun closeGroupPage(): Boolean {
        val kind = groupPageShown ?: return false
        openGroup(kind, null)
        return true
    }

    /**
     * Whether the queue is [tracks], in that order: an album playing from its
     * own page, where the big button pauses it rather than starting it over.
     */
    fun isQueue(tracks: List<DesktopTrack>): Boolean =
        queue.size == tracks.size && queue.indices.all { queue[it].file == tracks[it].file }

    /** Albums whose songs were dragged into an order of their own, by album key: the files' paths in that order. */
    var albumOrders by mutableStateOf<Map<String, List<String>>>(emptyMap())
        private set

    /**
     * Puts [group]'s songs in the order [tracks] are in, from now on: on its
     * page, from its card's play button, and - when the album is what's
     * playing - for the rest of what's playing now.
     */
    fun reorderAlbum(group: TrackGroup, tracks: List<DesktopTrack>) {
        val paths = tracks.map { it.file.absolutePath }
        albumOrders = albumOrders + (group.key to paths)
        scope.launch { io { store.saveAlbumOrder(group.key, paths) } }
        followNewOrder(group.tracks, tracks)
    }

    /** Back to the album's own order, by track number. */
    fun resetAlbumOrder(group: TrackGroup) {
        albumOrders = albumOrders - group.key
        scope.launch { io { store.deleteAlbumOrder(group.key) } }
        followNewOrder(group.tracks, group.tracks.sortedWith(TrackGroups.ALBUM_ORDER))
    }

    /** When the album playing is put in another order, what's still to come follows it. */
    private fun followNewOrder(before: List<DesktopTrack>, after: List<DesktopTrack>) {
        if (!isQueue(before)) return
        // Only when the order playing is the album's as it was: a shuffle, or songs
        // queued by hand, are kept as they are.
        val plain = !shuffle && order.size == before.size && order.indices.all { order[it].file == before[it].file }
        queue = after
        if (plain) order = after
        refreshUpNext()
    }

    // Ordering is remembered between sessions: each of these writes itself
    // into the settings as it changes, and is read back by name on the way in.
    private val sortState = mutableStateOf(
        SortMode.entries.firstOrNull { it.name == settings.librarySort } ?: SortMode.ARTIST
    )
    var sort: SortMode
        get() = sortState.value
        set(value) {
            sortState.value = value
            settings.librarySort = value.name
        }
    var favourites by mutableStateOf<Set<String>>(emptySet())
        private set
    var favouritesOnly by mutableStateOf(false)

    private var listenTimes by mutableStateOf<Map<String, Long>>(emptyMap())
    var playCounts by mutableStateOf<Map<String, Int>>(emptyMap())
        private set

    /**
     * The rows the table should show, after search, filter and sort.
     *
     * Derived rather than computed on read: the transport bar updates several
     * times a second, and without this the whole library would be filtered and
     * re-sorted on every one of those ticks.
     */
    val visibleTracks: List<DesktopTrack> get() = visibleTracksState.value

    private val visibleTracksState = derivedStateOf {
        val search = SearchQuery.of(query)
        val filtered = tracks.filter { track ->
            (!favouritesOnly || track.file.absolutePath in favourites) &&
                (search.isEmpty || matchesQuery(search, track))
        }
        when (sort) {
            SortMode.ARTIST -> filtered.sortedWith(
                compareBy({ it.displayArtist.lowercase() }, { it.title.lowercase() })
            )
            SortMode.TITLE -> filtered.sortedBy { it.title.lowercase() }
            SortMode.ALBUM -> filtered.sortedWith(
                compareBy({ it.displayAlbum.lowercase() }, { it.trackNumber ?: 0 })
            )
            SortMode.DURATION -> filtered.sortedByDescending { it.durationMs }
            SortMode.PLAYS -> filtered.sortedByDescending {
                playCounts[it.file.absolutePath] ?: 0
            }
            SortMode.LISTEN_TIME -> filtered.sortedByDescending {
                listenTimes[it.file.absolutePath] ?: 0L
            }
            SortMode.ADDED -> filtered.newestFirst()
            SortMode.RATING -> filtered.sortedWith(
                compareByDescending<DesktopTrack> { ratings[it.file.absolutePath] ?: 0 }
                    .thenBy { it.title.lowercase() }
            )
            SortMode.YEAR -> filtered.sortedWith(
                compareByDescending<DesktopTrack> { it.year ?: 0 }
                    .thenBy { it.displayArtist.lowercase() }
                    .thenBy { it.title.lowercase() }
            )
        }
    }

    fun playCountOf(track: DesktopTrack): Int = playCounts[track.file.absolutePath] ?: 0

    // ---- Going back to what the file itself said --------------------------------

    /** Paths that have a snapshot to go back to. */
    private val originals = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /**
     * Bumped whenever [originals] grows, purely so the menu re-reads it.
     *
     * The set itself is written from the tag-writing threads and cannot be
     * Compose state; this counter is the part composition watches.
     */
    var revertable by mutableStateOf(0)
        private set

    fun canRevert(track: DesktopTrack): Boolean {
        revertable
        return track.file.absolutePath in originals
    }

    var revertNote by mutableStateOf<String?>(null)

    fun dismissRevertNote() { revertNote = null }

    /**
     * Puts a song's details back to whatever its own file said before the app
     * first changed them.
     *
     * Written with blanks cleared, so a field that was empty to begin with goes
     * back to being empty rather than keeping whatever was guessed for it. The
     * snapshot is kept afterwards: a second bad guess should be just as
     * undoable as the first.
     */
    fun revertToOriginal(tracks: List<DesktopTrack>) {
        val targets = tracks.filter { it.file.absolutePath in originals }
        if (targets.isEmpty()) {
            revertNote = "Nothing to go back to — the app has not changed these."
            return
        }
        scope.launch {
            val put = io {
                targets.count { track ->
                    val was = store.originalFor(track.file.absolutePath) ?: return@count false
                    TagWriter.write(
                        file = track.file,
                        title = was.title,
                        artist = was.artist,
                        album = was.album,
                        year = was.year?.take(4)?.toIntOrNull(),
                        genre = was.genre,
                        clearBlanks = true
                    ).isSuccess
                }
            }
            rescan()
            revertNote = if (targets.size == 1) {
                "\"${targets.first().title}\" is back to what the file said."
            } else {
                "$put of ${targets.size} songs put back to what their files said."
            }
        }
    }

    /**
     * Whether a song answers a rule.
     *
     * The library search box and the smart playlists ask the same question of
     * the same parser, so anything that can be typed into one works in the
     * other - which is the whole reason smart lists are written as text.
     */
    internal fun matchesQuery(query: SearchQuery, track: DesktopTrack): Boolean = query.matches(
        title = track.title,
        artist = track.displayArtist,
        album = track.displayAlbum,
        favourite = track.file.absolutePath in favourites,
        plays = playCounts[track.file.absolutePath] ?: 0,
        rating = ratings[track.file.absolutePath] ?: 0,
        year = track.year,
        // Asked of the disk only when the rule has an added: term. This runs for
        // every song on every keystroke in the search box, on the UI thread.
        addedAt = if (query.addedWithinDays != null) {
            track.lastModifiedMs.takeIf { it > 0L } ?: track.file.lastModified()
        } else {
            0L
        },
        genre = track.genre
    )

    /** The library by path, for the lists that are kept as paths. */
    private val byPath: Map<String, DesktopTrack>
        get() = tracks.associateBy { it.file.absolutePath }

    /** Paths of what was played most recently, newest first. */
    var recentlyPlayed by mutableStateOf<List<String>>(emptyList())
        private set

    /** The last few things typed into the search box, newest first. */
    var searchHistory by mutableStateOf(settings.searchHistory)
        private set

    /** Keeps a search worth offering again; the trivial ones are not. */
    fun rememberSearch(text: String) {
        val trimmed = text.trim()
        if (trimmed.length < 2) return
        val kept = (listOf(trimmed) + searchHistory.filter { !it.equals(trimmed, ignoreCase = true) })
            .take(8)
        searchHistory = kept
        settings.searchHistory = kept
    }

    fun forgetSearches() {
        searchHistory = emptyList()
        settings.searchHistory = emptyList()
    }

    // ---- Stars ----------------------------------------------------------------

    var ratings by mutableStateOf<Map<String, Int>>(emptyMap())
        private set

    fun ratingOf(track: DesktopTrack): Int = ratings[track.file.absolutePath] ?: 0

    fun setRating(track: DesktopTrack, stars: Int) {
        val path = track.file.absolutePath
        ratings = if (stars <= 0) ratings - path else ratings + (path to stars)
        scope.launch { io { store.setRating(path, stars) } }
    }

    // ---- Levelling --------------------------------------------------------------

    /** Loudness and peak per track, as far as they have been measured. */
    var levels by mutableStateOf<Map<String, Pair<Float, Float>>>(emptyMap())
        private set

    private val levellingState = mutableStateOf(settings.levelling)

    var levelling: Boolean
        get() = levellingState.value
        set(value) {
            levellingState.value = value
            settings.levelling = value
            engine.trackGain = gainFor(engine.status.value.track)
        }

    /** Cached standard ReplayGain tags read lazily off-thread for tracks without a measured level. */
    private val replayGainCache = java.util.concurrent.ConcurrentHashMap<String, com.exo.musicplayer.data.audio.ReplayGainInfo>()
    private val replayGainChecked = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** What a track is multiplied by, using measured loudness first and standard ReplayGain tags as fallback. */
    fun gainFor(track: DesktopTrack?): Float {
        if (!levelling || track == null) return 1f
        val path = track.file.absolutePath
        levels[path]?.let { measured ->
            return Loudness.gainFor(measured.first, measured.second)
        }
        replayGainCache[path]?.let { return it.linearGain() }
        if (replayGainChecked.add(path)) {
            scope.launch {
                val found = io { com.exo.musicplayer.data.audio.ReplayGainInfo.readFromFile(track.file) }
                if (found != null) {
                    replayGainCache[path] = found
                    if (levelling && engine.status.value.track?.file?.absolutePath == path) {
                        engine.trackGain = found.linearGain()
                    }
                }
            }
        }
        return 1f
    }

    fun listenedMsOf(track: DesktopTrack): Long = listenTimes[track.file.absolutePath] ?: 0L

    fun addFolder(dir: File) {
        folders = (folders + dir.absolutePath).distinct()
        settings.folders = folders
        watcher.watch(roots())
        rescan()
    }

    fun removeFolder(path: String) {
        folders = folders - path
        settings.folders = folders
        watcher.watch(roots())
        rescan()
    }

    /**
     * Adds freshly downloaded files to the library straight away.
     *
     * Downloads used to appear only when the download folder happened to sit
     * inside a library folder, which by default it does not. Reading just the new
     * files also spares re-reading every tag in the library after each download.
     */
    private fun addToLibrary(files: List<File>) {
        if (files.isEmpty()) return
        scope.launch {
            val added = FolderLibrary.readFiles(files)
            if (added.isEmpty()) return@launch
            val paths = added.map { it.file.absolutePath }.toSet()
            tracks = (tracks.filterNot { it.file.absolutePath in paths } + added)
                .sortedWith(compareBy({ it.displayArtist.lowercase() }, { it.title.lowercase() }))
            refreshAggregates()
        }
    }

    private fun File.canonicalKey(): String =
        runCatching { canonicalPath }.getOrElse { absoluteFile.normalize().path }

    private fun isInsideRoots(file: File, activeRoots: List<File> = roots()): Boolean {
        val filePathLower = file.absoluteFile.normalize().path.lowercase()
        return activeRoots.any { root ->
            val prefix = root.absoluteFile.normalize().path.trimEnd('\\', '/').lowercase() + File.separator
            filePathLower.startsWith(prefix)
        }
    }

    /**
     * Adds a user-provided audio file (e.g. located for a missing backup song) to
     * `linked_files` if it lives outside the configured library folders, and loads
     * it into the active library immediately.
     */
    fun addLinkedTrack(file: File) {
        if (!file.isFile || !AudioTypes.isProbablyAudio(null, file.name)) return
        val activeRoots = roots()
        val currentTracks = tracks
        scope.launch {
            val insideRoots = isInsideRoots(file, activeRoots)
            val added = FolderLibrary.readFiles(listOf(file))
            if (added.isEmpty()) return@launch
            val merged = io {
                val fileKey = file.canonicalKey()
                val alreadyInLibrary = currentTracks.any { it.file.canonicalKey() == fileKey }
                if (!insideRoots && !alreadyInLibrary) store.addLinkedFile(file.absolutePath)
                val addedKeys = added.mapTo(HashSet()) { it.file.canonicalKey() }
                (currentTracks.filterNot { it.file.canonicalKey() in addedKeys } + added)
                    .distinctBy { it.file.canonicalKey() }
                    .sortedWith(FolderLibrary.ORDER)
            }
            tracks = merged
            refreshAggregates()
        }
    }
    /** Every folder the library reads from, the download folder included. */
    private fun roots(): List<File> = (folders + settings.downloadDir)
        .map(::File)
        .filter { it.isDirectory }
        .distinctBy { it.absoluteFile.normalize().path.lowercase() }

    private val watcher = FolderWatcher {
        // Arrives on the watcher's own thread, so it hops back before touching
        // anything, and stays out of the way of a scan already under way.
        scope.launch { if (!scanning) rescan() }
    }

    /** Whether the folders are being watched, for the Settings line that says so. */
    val watchingFolders: Boolean get() = watcher.watching

    /** The scan running now, if any; [rescanWanted] when another was asked for meanwhile. */
    private var scanJob: Job? = null
    private var rescanWanted = false

    fun rescan() {
        // Decided on the scope's own thread, so two requests can't both start a
        // scan. Two at once each wrote the library when done - the older possibly
        // last - and the first to finish said scanning had stopped while the other
        // went on. One asked for during a scan runs straight after it, with the
        // folders as they are by then, rather than cancelling it, which a stream
        // of downloads could otherwise do for as long as it lasted.
        scope.launch {
            if (scanJob?.isActive == true) {
                rescanWanted = true
                return@launch
            }
            scanJob = coroutineContext[Job]
            do {
                rescanWanted = false
                // The download folder always counts, so anything downloaded is in the
                // library whether or not that folder was ever added by hand.
                val roots = roots()
                val linkedFiles = io {
                    store.linkedFiles()
                        .map(::File)
                        .filter { it.isFile && AudioTypes.isProbablyAudio(null, it.name) }
                }
                if (roots.isEmpty() && linkedFiles.isEmpty()) {
                    tracks = emptyList()
                    scanning = false
                    break
                }
                scanning = true
                scanned = 0
                val known = io { runCatching { store.libraryCache() }.getOrDefault(emptyMap()) }
                val linkedSet = linkedFiles.mapTo(HashSet()) { it.absolutePath }
                // At startup, the library as the last scan left it, straight away,
                // while this one makes sure of it - which, with nothing changed, is
                // a stat per file rather than every tag read again.
                if (tracks.isEmpty() && known.isNotEmpty()) {
                    val inRoots = roots.map { it.absolutePath + File.separator }
                    tracks = known.entries
                        .filter { (path, entry) ->
                            entry.track != null && (path in linkedSet || inRoots.any { path.startsWith(it) })
                        }
                        .mapNotNull { it.value.track }
                        .sortedWith(FolderLibrary.ORDER)
                    refreshAggregates()
                    if (tracks.any { it.file.absolutePath == settings.lastTrack }) restorePlace()
                }
                val (scannedTracks, scannedCache) = if (roots.isNotEmpty()) {
                    FolderLibrary.scan(roots, known, { count, name ->
                        // Called from the IO dispatcher; only cheap value writes here.
                        scanned = count
                        scanningName = name
                    })
                } else {
                    emptyList<DesktopTrack>() to emptyMap()
                }
                val (extraTracks, mergedCache, found) = io {
                    val cache = LinkedHashMap(scannedCache)
                    val canonByTrack = HashMap<String, String>(scannedTracks.size * 2)
                    val seenPaths = HashSet<String>(scannedTracks.size * 2)
                    val seenCanonical = HashSet<String>(scannedTracks.size * 2)
                    for (t in scannedTracks) {
                        val abs = t.file.absolutePath
                        val key = t.file.canonicalKey()
                        canonByTrack[abs] = key
                        seenPaths.add(abs)
                        seenCanonical.add(key)
                    }
                    val extraLinkedFiles = linkedFiles.filter { f ->
                        val abs = f.absolutePath
                        abs !in seenPaths && f.canonicalKey() !in seenCanonical
                    }
                    val cachedExtra = mutableListOf<DesktopTrack>()
                    val needRead = mutableListOf<File>()
                    for (f in extraLinkedFiles) {
                        val p = f.absolutePath
                        val before = known[p]
                        if (before != null && before.size == f.length() && before.modified == f.lastModified()) {
                            cache[p] = before
                            before.track?.let { cachedExtra += it }
                        } else {
                            needRead += f
                        }
                    }
                    Triple(cachedExtra, cache, needRead to canonByTrack)
                }
                val (needRead, canonByTrack) = found
                val freshExtra = if (needRead.isNotEmpty()) FolderLibrary.readFiles(needRead) else emptyList()
                val allFound = io {
                    freshExtra.forEach { t ->
                        mergedCache[t.file.absolutePath] = FolderLibrary.Cached(t.file.length(), t.file.lastModified(), t)
                    }
                    (scannedTracks + extraTracks + freshExtra)
                        .distinctBy { t -> canonByTrack.getOrPut(t.file.absolutePath) { t.file.canonicalKey() } }
                        .sortedWith(FolderLibrary.ORDER)
                }
                if (tracks != allFound) tracks = allFound
                scanning = false
                io {
                    runCatching { store.saveLibraryCache(mergedCache) }
                        .onFailure { System.err.println("Lucense: the library cache wasn't saved: ${it.message}") }
                }
                reconcileStaleDbPaths(allFound)
                refreshAggregates()
                restorePlace()
            } while (rescanWanted)
        }
    }

    private suspend fun refreshAggregates() {
        val snap = io {
            AggregatesSnapshot(
                listen = store.listenTimeByPath(),
                plays = store.playCountByPath(),
                favs = store.favourites(),
                stars = store.ratings(),
                orig = store.pathsWithOriginals(),
                measured = store.levels(),
                orders = store.albumOrders()
            )
        }
        originals.clear()
        originals.addAll(snap.orig)
        revertable = originals.size
        albumOrders = snap.orders
        listenTimes = snap.listen
        playCounts = snap.plays
        favourites = snap.favs
        ratings = snap.stars
        levels = snap.measured
    }

    private class AggregatesSnapshot(
        val listen: Map<String, Long>,
        val plays: Map<String, Int>,
        val favs: Set<String>,
        val stars: Map<String, Int>,
        val orig: Set<String>,
        val measured: Map<String, Pair<Float, Float>>,
        val orders: Map<String, List<String>>
    )

    fun toggleFavourite(track: DesktopTrack) {
        val path = track.file.absolutePath
        val next = path !in favourites
        favourites = if (next) favourites + path else favourites - path
        scope.launch { io { store.setFavourite(path, next) } }
    }

    // ---- Playback -----------------------------------------------------------

    // Backed by explicit state objects rather than `by mutableStateOf` so the
    // setter can push straight to the audio thread: assigning is the whole API,
    // and there is no way to change one without the engine hearing about it.
    private val fxState = mutableStateOf(DesktopFxState())
    /** True when the song playing has its own effects saved against it. */
    var fxRemembered by mutableStateOf(false)
        private set

    fun rememberFxForCurrent() {
        val track = engine.status.value.track ?: return
        val encoded = encodeFxWithStems(fx, stemMix)
        fxRemembered = true
        scope.launch {
            io { store.saveFx(track.file.absolutePath, encoded) }
            dropNote = "These effects & stem settings will come back with \"${track.title}\"."
        }
    }

    fun forgetFxForCurrent() {
        val track = engine.status.value.track ?: return
        fxRemembered = false
        scope.launch {
            io { store.deleteFx(track.file.absolutePath) }
            dropNote = "\"${track.title}\" plays with the usual effects again."
        }
    }

    /**
     * Puts back whatever was saved for [track].
     *
     * Nothing saved means the chain is left exactly as it is, rather than
     * reset - someone who turned reverb on for the evening meant it for the
     * evening, not for one song.
     */
    private fun applyFxFor(track: DesktopTrack) {
        scope.launch {
            val saved = io { store.fxFor(track.file.absolutePath) }
            fxRemembered = saved != null
            val (savedFx, savedStems) = decodeFxWithStems(saved ?: return@launch) ?: return@launch
            fx = savedFx
            if (savedStems != null && stemSplitterEnabled) {
                stemMix = savedStems
                syncActiveStems()
            }
        }
    }

    var fx: DesktopFxState
        get() = fxState.value
        set(value) {
            fxState.value = value
            engine.effects.use(value)
        }

    // ---- Stem Splitter (Instant STFT DSP + ONNX BS-RoFormer-SW / SCNet) --------

    private fun resolvedStemCacheDir(): File =
        settings.stemCacheDir.trim().takeIf { it.isNotEmpty() }?.let(::File) ?: AppDirs.stems

    val aiSeparator = AiStemSeparator(resolvedStemCacheDir(), AppDirs.stemModels)

    private val stemCacheDirState = mutableStateOf(resolvedStemCacheDir().absolutePath)
    var stemCacheDir: String
        get() = stemCacheDirState.value
        private set(value) { stemCacheDirState.value = value }

    val isCustomStemCacheDir: Boolean
        get() = settings.stemCacheDir.isNotBlank()

    fun chooseStemCacheDir(dir: File) {
        runCatching { dir.mkdirs() }
        settings.stemCacheDir = dir.absolutePath
        stemCacheDir = dir.absolutePath
        aiSeparator.setStemsRoot(dir)
        refreshCachedStemsFor(engine.status.value.track)
        refreshAiSplitterStatus()
        dropNote = "Stem cache folder set to ${dir.absolutePath}."
    }

    fun resetStemCacheDir() {
        settings.stemCacheDir = ""
        stemCacheDir = AppDirs.stems.absolutePath
        aiSeparator.setStemsRoot(AppDirs.stems)
        refreshCachedStemsFor(engine.status.value.track)
        refreshAiSplitterStatus()
        dropNote = "Stem cache folder reset to default."
    }

    fun openStemCacheDir() {
        val dir = resolvedStemCacheDir()
        runCatching {
            dir.mkdirs()
            java.awt.Desktop.getDesktop().open(dir)
        }
    }

    private val stemSplitterEnabledState = mutableStateOf(settings.stemSplitterEnabled)
    var stemSplitterEnabled: Boolean
        get() = stemSplitterEnabledState.value
        set(value) {
            stemSplitterEnabledState.value = value
            settings.stemSplitterEnabled = value
            if (value) {
                refreshAiSplitterStatus()
            } else {
                cancelAiSplitter()
                engine.effects.liveNeuralStems.close()
                stemMix = StemMixState()
                engine.setStemFiles(null)
            }
        }

    private val stemEngineModeState = mutableStateOf(StemEngineMode.fromName(settings.stemEngineMode))
    var stemEngineMode: StemEngineMode
        get() = stemEngineModeState.value
        set(value) {
            stemEngineModeState.value = value
            settings.stemEngineMode = value.name
            refreshAiSplitterStatus()
            refreshCachedStemsFor(engine.status.value.track)
        }

    private val stemCacheFormatState = mutableStateOf(
        com.exo.musicplayer.data.audio.StemCacheFormat.fromName(settings.stemCacheFormat)
    )
    var stemCacheFormat: com.exo.musicplayer.data.audio.StemCacheFormat
        get() = stemCacheFormatState.value
        set(value) {
            stemCacheFormatState.value = value
            settings.stemCacheFormat = value.name
        }

    private val stemMixState = mutableStateOf(StemMixState())
    var stemMix: StemMixState
        get() = stemMixState.value
        set(value) {
            val prev = stemMixState.value
            stemMixState.value = value
            engine.effects.stemMix = value
            if (prev.enabled != value.enabled || prev.preferAi != value.preferAi) {
                syncActiveStems()
            }
        }

    var currentTrackAiStems by mutableStateOf<StemFiles?>(null)
        private set

    var aiSplitterStatus by mutableStateOf(AiSplitterStatus(engineMode = stemEngineModeState.value))
        private set

    private var aiSplitterJob: Job? = null

    fun refreshAiSplitterStatus() {
        val mode = stemEngineModeState.value
        val enabled = stemSplitterEnabledState.value
        scope.launch {
            val hw = io { StemHardwareProbe.detect() }
            val scnetOk = io { aiSeparator.onnx.isModelAvailable(OnnxStemModel.SCNET_BASE) }
            val mdxOk = io { aiSeparator.onnx.isModelAvailable(OnnxStemModel.MDX_VOCALS) }
            val mdxDel = io { aiSeparator.onnx.isModelDeletable(OnnxStemModel.MDX_VOCALS) }
            val stemgenFile = io { aiSeparator.onnx.findModelFile(OnnxStemModel.STEMGEN_RT) }
            val stemgenOk = stemgenFile != null
            val stemgenDel = io { aiSeparator.onnx.isModelDeletable(OnnxStemModel.STEMGEN_RT) }
            val roformerOk = io { aiSeparator.onnx.isModelAvailable(OnnxStemModel.BS_ROFORMER_SW) }
            val roformerDel = io { aiSeparator.onnx.isModelDeletable(OnnxStemModel.BS_ROFORMER_SW) }
            val pyOk = io { aiSeparator.pythonDemucs.detectDemucsCommand() != null }
            val bytes = io { aiSeparator.cacheSizeBytes() }

            val liveActive = enabled && mode == StemEngineMode.STEMGEN_RT_LIVE && stemgenOk
            engine.effects.liveNeuralStems.configure(enabled = liveActive, modelFile = stemgenFile)

            val available = when (mode) {
                StemEngineMode.AUTO -> scnetOk || roformerOk || mdxOk || stemgenOk
                StemEngineMode.STEMGEN_RT_LIVE -> stemgenOk
                StemEngineMode.MDX_VOCALS_ONNX -> mdxOk
                StemEngineMode.SCNET_ONNX -> scnetOk
                StemEngineMode.BS_ROFORMER_ONNX -> roformerOk
                StemEngineMode.PYTHON_LEGACY -> pyOk
            }
            aiSplitterStatus = aiSplitterStatus.copy(
                available = available,
                engineMode = mode,
                activeBackendLabel = aiSeparator.describeBackend(mode, hw),
                hardwareInfo = hw,
                scnetReady = scnetOk,
                mdxReady = mdxOk,
                mdxDeletable = mdxDel,
                stemgenRtReady = stemgenOk,
                stemgenRtDeletable = stemgenDel,
                roformerReady = roformerOk,
                roformerDeletable = roformerDel,
                liveNeuralActive = liveActive,
                pythonDemucsInstalled = pyOk,
                cacheBytes = bytes
            )
        }
    }

    private fun syncActiveStems() {
        val current = engine.status.value.track
        val cached = currentTrackAiStems?.takeIf {
            current != null && it.trackPath == current.file.absolutePath && it.allExist
        }
        engine.setStemFiles(if (stemMix.enabled && stemMix.preferAi) cached else null)
    }

    private fun refreshCachedStemsFor(track: DesktopTrack?) {
        if (track == null) {
            currentTrackAiStems = null
            engine.setStemFiles(null)
            return
        }
        if (currentTrackAiStems?.trackPath != track.file.absolutePath) {
            currentTrackAiStems = null
            engine.setStemFiles(null)
        }
        scope.launch {
            val cached = io { aiSeparator.cachedStems(track.file, stemEngineModeState.value) }
            if (engine.status.value.track?.file?.absolutePath != track.file.absolutePath) return@launch
            currentTrackAiStems = cached
            engine.setStemFiles(if (stemMix.enabled && stemMix.preferAi) cached else null)
        }
    }

    fun splitCurrentTrackWithAi(forceResplit: Boolean = false) {
        val track = engine.status.value.track ?: return
        if (aiSplitterJob?.isActive == true) return
        val mode = stemEngineModeState.value
        val cacheFmt = stemCacheFormatState.value
        aiSplitterStatus = aiSplitterStatus.copy(
            separatingTrackPath = track.file.absolutePath,
            progress = 0.02f,
            stageMessage = "Preparing ${aiSeparator.describeBackend(mode)}…",
            error = null
        )
        aiSplitterJob = scope.launch {
            val result = io {
                aiSeparator.separate(
                    track.file,
                    mode = mode,
                    cacheFormat = cacheFmt,
                    forceResplit = forceResplit
                ) { pct, message ->
                    scope.launch {
                        if (aiSplitterStatus.separatingTrackPath == track.file.absolutePath) {
                            aiSplitterStatus = aiSplitterStatus.copy(
                                progress = pct,
                                stageMessage = message
                            )
                        }
                    }
                }
            }
            refreshAiSplitterStatus()
            result.onSuccess { stems ->
                aiSplitterStatus = aiSplitterStatus.copy(
                    separatingTrackPath = null,
                    progress = 1f,
                    stageMessage = "AI stems ready.",
                    error = null
                )
                if (engine.status.value.track?.file?.absolutePath == track.file.absolutePath) {
                    currentTrackAiStems = stems
                    stemMix = stemMix.copy(enabled = true, preferAi = true)
                    syncActiveStems()
                }
                dropNote = "AI stems ready for \"${track.title}\"."
            }.onFailure { err ->
                aiSplitterStatus = aiSplitterStatus.copy(
                    separatingTrackPath = null,
                    progress = 0f,
                    stageMessage = "",
                    error = err.message ?: "AI stem separation failed."
                )
            }
        }
    }

    fun downloadStemModel(model: OnnxStemModel) {
        if (aiSplitterJob?.isActive == true) return
        aiSplitterStatus = aiSplitterStatus.copy(
            downloadingModel = model,
            downloadProgress = 0f,
            stageMessage = "Downloading ${model.label}…",
            error = null
        )
        aiSplitterJob = scope.launch {
            val res = io {
                aiSeparator.onnx.downloadModel(model) { pct, msg ->
                    scope.launch {
                        if (aiSplitterStatus.downloadingModel == model) {
                            aiSplitterStatus = aiSplitterStatus.copy(
                                downloadProgress = pct,
                                stageMessage = msg
                            )
                        }
                    }
                }
            }
            aiSplitterStatus = aiSplitterStatus.copy(
                downloadingModel = null,
                downloadProgress = 0f,
                stageMessage = "",
                error = res.exceptionOrNull()?.message
            )
            if (res.isSuccess) dropNote = "${model.label} downloaded."
            refreshAiSplitterStatus()
        }
    }

    fun deleteStemModel(model: OnnxStemModel) {
        scope.launch {
            val deleted = io { aiSeparator.onnx.deleteDownloadedModel(model) }
            if (deleted) dropNote = "Removed ${model.label}."
            refreshAiSplitterStatus()
        }
    }

    fun retryGpuProbe() {
        if (aiSplitterJob?.isActive == true) return
        scope.launch {
            io {
                aiSeparator.onnx.shutdown()
                StemHardwareProbe.clearCache()
            }
            val hw = io { StemHardwareProbe.detect() }
            aiSplitterStatus = aiSplitterStatus.copy(
                error = if (hw.hasGpuAccelerator) null else hw.gpuError
            )
            if (hw.hasGpuAccelerator) {
                dropNote = "GPU acceleration active (${hw.acceleratorLabel})."
            }
            refreshAiSplitterStatus()
        }
    }

    fun installGpuRuntime(forceReinstall: Boolean = false) {
        if (aiSplitterJob?.isActive == true) return
        aiSplitterStatus = aiSplitterStatus.copy(
            installingGpuRuntime = true,
            downloadProgress = 0f,
            stageMessage = "Preparing CUDA GPU runtime download…",
            error = null
        )
        aiSplitterJob = scope.launch {
            val res = io {
                aiSeparator.onnx.shutdown()
                aiSeparator.onnx.downloadGpuRuntime(forceReinstall = forceReinstall) { pct, msg ->
                    scope.launch {
                        if (aiSplitterStatus.installingGpuRuntime) {
                            aiSplitterStatus = aiSplitterStatus.copy(
                                downloadProgress = pct,
                                stageMessage = msg
                            )
                        }
                    }
                }
            }
            val hw = io {
                StemHardwareProbe.clearCache()
                StemHardwareProbe.detect()
            }
            val errorMsg = when {
                res.isFailure -> res.exceptionOrNull()?.message
                hw.hasGpuAccelerator -> null
                else -> hw.gpuError ?: "CUDA runtime downloaded, but GPU failed to activate."
            }
            aiSplitterStatus = aiSplitterStatus.copy(
                installingGpuRuntime = false,
                downloadProgress = 0f,
                stageMessage = "",
                error = errorMsg
            )
            when {
                res.isSuccess && hw.hasGpuAccelerator -> dropNote = "CUDA GPU runtime enabled (${hw.acceleratorLabel})."
                res.isSuccess -> dropNote = "CUDA runtime downloaded, but GPU could not activate."
            }
            refreshAiSplitterStatus()
        }
    }

    fun installPythonDemucs() {
        if (aiSplitterJob?.isActive == true) return
        aiSplitterStatus = aiSplitterStatus.copy(
            installingPythonDemucs = true,
            stageMessage = "Setting up Python Demucs environment (~1.5–2.5 GB)…",
            error = null
        )
        aiSplitterJob = scope.launch {
            val res = io {
                aiSeparator.pythonDemucs.installDemucs { msg ->
                    scope.launch {
                        if (aiSplitterStatus.installingPythonDemucs) {
                            aiSplitterStatus = aiSplitterStatus.copy(stageMessage = msg)
                        }
                    }
                }
            }
            aiSplitterStatus = aiSplitterStatus.copy(
                installingPythonDemucs = false,
                stageMessage = "",
                error = res.exceptionOrNull()?.message
            )
            if (res.isSuccess) dropNote = "Python Demucs (HTDemucs) installed."
            refreshAiSplitterStatus()
        }
    }

    fun cancelAiSplitter() {
        aiSplitterJob?.cancel()
        aiSplitterJob = null
        aiSeparator.cancel()
        aiSplitterStatus = aiSplitterStatus.copy(
            installingGpuRuntime = false,
            installingPythonDemucs = false,
            downloadingModel = null,
            downloadProgress = 0f,
            separatingTrackPath = null,
            progress = 0f,
            stageMessage = ""
        )
    }

    fun clearStemCache() {
        scope.launch {
            io { aiSeparator.clearCache() }
            val bytes = io { aiSeparator.cacheSizeBytes() }
            currentTrackAiStems = null
            engine.setStemFiles(null)
            aiSplitterStatus = aiSplitterStatus.copy(cacheBytes = bytes, error = null)
            dropNote = "Cleared cached AI stems."
        }
    }

    private val dspBypassState = mutableStateOf(settings.dspBypass)

    /** Bypasses speed, pitch, EQ, character FX, and reverb so PCM passes through cleanly. */
    var dspBypass: Boolean
        get() = dspBypassState.value
        set(value) {
            dspBypassState.value = value
            settings.dspBypass = value
            engine.effects.dspBypass = value
        }

    private val deviceConnectState = mutableStateOf(AudioDeviceConnectAction.fromName(settings.deviceConnectAction))
    var deviceConnectAction: AudioDeviceConnectAction
        get() = deviceConnectState.value
        set(value) {
            deviceConnectState.value = value
            settings.deviceConnectAction = value.name
        }

    private val deviceDisconnectState = mutableStateOf(AudioDeviceDisconnectAction.fromName(settings.deviceDisconnectAction))
    var deviceDisconnectAction: AudioDeviceDisconnectAction
        get() = deviceDisconnectState.value
        set(value) {
            deviceDisconnectState.value = value
            settings.deviceDisconnectAction = value.name
        }

    private val volumeState = mutableStateOf(settings.volume)
    var volume: Float
        get() = volumeState.value
        set(value) {
            volumeState.value = value
            settings.volume = value
            pushVolume()
        }

    /** Where the volume was before the speaker was clicked to silence it. */
    private var unmutedAt = 0.6f

    /**
     * Silences, or puts back the level it was at before.
     *
     * The level is remembered rather than restored to some fixed amount, so
     * muting and unmuting is not also a way of losing the level you chose. A
     * slider that was already at nothing comes back to a sensible level.
     */
    fun toggleMute() {
        if (volume > 0.001f) {
            unmutedAt = volume
            volume = 0f
        } else {
            volume = unmutedAt.takeIf { it > 0.001f } ?: 0.6f
        }
    }

    /** True while the duck hotkey has the music turned down. */
    var ducked by mutableStateOf(false)
        private set

    private val duckEnabledState = mutableStateOf(settings.duckEnabled)
    var duckEnabled: Boolean
        get() = duckEnabledState.value
        set(value) {
            duckEnabledState.value = value
            settings.duckEnabled = value
            applyDuckBinding()
        }

    private val duckKeyState = mutableStateOf(DuckKey.fromName(settings.duckKeyName))
    var duckKey: DuckKey
        get() = duckKeyState.value
        set(value) {
            duckKeyState.value = value
            settings.duckKeyName = value.name
            applyDuckBinding()
        }

    private val duckPercentState = mutableStateOf(settings.duckPercent)
    var duckPercent: Int
        get() = duckPercentState.value
        set(value) {
            duckPercentState.value = value.coerceIn(10, 100)
            settings.duckPercent = duckPercentState.value
            if (ducked) pushVolume()
        }

    var duckError by mutableStateOf<String?>(null)
        private set

    private val hotkey = GlobalHotkey()

    /** Volume actually sent to the engine, after any ducking. */
    private fun pushVolume() {
        // The duck is a share of the gain, not of the slider's position:
        // "turn it down to a third" means a third as loud, not a third of the
        // way along a scale whose bottom is forty decibels down.
        val factor = if (ducked) (100 - duckPercent) / 100f else 1f
        val gain = Volume.gainFor(volume) * factor
        engine.setVolume(gain)
        partyClient.setVolume(gain)
    }

    private fun applyDuckBinding() {
        hotkey.unbind()
        duckError = null
        if (ducked) {
            ducked = false
            pushVolume()
        }
        if (!duckEnabled) return

        hotkey.bind(duckKey.virtualKey) {
            // Runs on the hotkey thread. Snapshot state is thread-safe, and the
            // engine reads volume from a volatile, so no hop to the UI thread is
            // needed - which matters, because the whole point is that this
            // responds while a game has focus and the UI is not being drawn.
            ducked = !ducked
            pushVolume()
        }
        duckError = hotkey.lastError
    }


    var outputs by mutableStateOf(listOf(DesktopAudioOutput("System default", null)))
        private set
    var selectedOutputs by mutableStateOf(
        settings.outputs.ifEmpty { listOf("System default") }
    )
        private set

    /** The list playback walks through — whatever the user is currently looking at. */
    private var queue by mutableStateOf<List<DesktopTrack>>(emptyList())

    /** [queue] in the order it is played: the same list, or a shuffled one. */
    private var order by mutableStateOf<List<DesktopTrack>>(emptyList())

    /** What follows whatever is playing, in the order it will play. */
    val upNext: List<DesktopTrack>
        get() {
            val list = order.ifEmpty { queue }
            val index = list.indexOfFirst { it.file == engine.status.value.track?.file }
            return if (index < 0) emptyList() else list.drop(index + 1)
        }

    /** Jumps to something already in the queue, leaving the order alone. */
    fun playFromQueue(track: DesktopTrack) = start(track)

    /** Said once after a queue change, so the button press visibly did something. */
    var queueNote by mutableStateOf<String?>(null)
        private set

    fun dismissQueueNote() { queueNote = null }

    /**
     * Rewrites the play order around whatever is playing.
     *
     * The list handed to [change] is the order as it stands; the index is where
     * the current song sits in it, or -1 when nothing is playing. Turning
     * shuffle on or off rebuilds the order from the library, so anything queued
     * by hand is lost at that point - which is what the shuffle button means.
     */
    private fun editOrder(change: (MutableList<DesktopTrack>, Int) -> Unit) {
        val list = order.ifEmpty { queue }.toMutableList()
        val playing = engine.status.value.track
        change(list, list.indexOfFirst { it.file == playing?.file })
        order = list
        if (queue.isEmpty()) queue = list
        refreshUpNext()
        rememberQueueAsync()
    }

    /** Drops copies of [items] that are already waiting, so nothing queues twice. */
    private fun MutableList<DesktopTrack>.removeQueued(items: List<DesktopTrack>, keep: Int) {
        val paths = items.map { it.file.absolutePath }.toSet()
        for (index in indices.reversed()) {
            if (index != keep && this[index].file.absolutePath in paths) removeAt(index)
        }
    }

    /** Puts these straight after whatever is playing. */
    fun playNext(items: List<DesktopTrack>) {
        if (items.isEmpty()) return
        editOrder { list, index ->
            val current = list.getOrNull(index)
            list.removeQueued(items, index)
            val at = list.indexOfFirst { it.file == current?.file }
            list.addAll(if (at < 0) 0 else at + 1, items)
        }
        queueNote = if (items.size == 1) {
            "\"${items.first().title}\" plays next."
        } else {
            "${items.size} songs play next."
        }
    }

    /** Puts these at the end of what is already waiting. */
    fun addToQueue(items: List<DesktopTrack>) {
        if (items.isEmpty()) return
        editOrder { list, index ->
            list.removeQueued(items, index)
            list.addAll(items)
        }
        queueNote = if (items.size == 1) {
            "\"${items.first().title}\" added to the queue."
        } else {
            "${items.size} songs added to the queue."
        }
    }

    /** Takes one out of the queue without touching what is playing. */
    fun removeFromQueue(track: DesktopTrack) {
        editOrder { list, index ->
            val at = list.indexOfFirst { it.file == track.file }
            if (at >= 0 && at != index) list.removeAt(at)
        }
    }

    /** Moves the [from]th song waiting to the [to]th place, both counted from 0. */
    fun moveInQueue(from: Int, to: Int) {
        editOrder { list, index ->
            val first = index + 1
            val source = first + from
            val target = (first + to).coerceIn(first, list.lastIndex)
            if (source !in first..list.lastIndex || source == target) return@editOrder
            list.add(target, list.removeAt(source))
        }
    }

    fun clearQueue() {
        editOrder { list, index ->
            val current = list.getOrNull(index) ?: return@editOrder
            list.clear()
            list.add(current)
        }
        queueNote = "Queue cleared."
    }

    /**
     * One of the made-for-you lists. Capped where the list would otherwise be
     * most of the library, which is a queue nobody asked for.
     */
    fun autoPlaylist(kind: AutoPlaylist): List<DesktopTrack> = when (kind) {
        AutoPlaylist.RECENT -> tracks.newestFirst().take(60)
        AutoPlaylist.MOST_PLAYED -> tracks
            .filter { (playCounts[it.file.absolutePath] ?: 0) > 0 }
            .sortedByDescending { playCounts[it.file.absolutePath] ?: 0 }
            .take(60)
        AutoPlaylist.NEVER_PLAYED -> tracks.filter { (playCounts[it.file.absolutePath] ?: 0) == 0 }
        AutoPlaylist.HISTORY -> recentlyPlayed.mapNotNull { path -> byPath[path] }
        AutoPlaylist.FAVOURITES -> tracks.filter { it.file.absolutePath in favourites }
        AutoPlaylist.TOP_RATED -> tracks
            .filter { ratingOf(it) >= 4 }
            .sortedByDescending { ratingOf(it) }
    }

    /** Plays one of those lists, which becomes the queue. */
    fun playAuto(kind: AutoPlaylist) {
        val list = autoPlaylist(kind)
        list.firstOrNull()?.let { play(it, list) }
    }

    private val shuffleState = mutableStateOf(settings.shuffle)

    var shuffle: Boolean
        get() = shuffleState.value
        set(value) {
            shuffleState.value = value
            settings.shuffle = value
            tellDesktopPlayer()
            // Shuffled around whatever is playing rather than from the top, so
            // turning it on doesn't cut the current track off, and turning it
            // off puts the rest of the list back in its own order.
            order = orderFrom(engine.status.value.track, queue)
            refreshUpNext()
            rememberQueueAsync()
        }

    private val repeatState = mutableStateOf(RepeatMode.fromName(settings.repeat))

    var repeat: RepeatMode
        get() = repeatState.value
        set(value) {
            repeatState.value = value
            tellDesktopPlayer()
            settings.repeat = value.name
            // Repeat one means the next song is this one again, and repeat all
            // means the end of the list runs back to the top; both change what
            // the engine should be holding ready.
            refreshUpNext()
        }

    /**
     * The A-B button: A at what is playing now, then B and round from A, then
     * off. Off carries on from wherever in the loop playback had got to.
     */
    fun cycleAbLoop() {
        val status = engine.status.value
        if (status.track == null) return
        when {
            status.loopEndMs != null -> engine.clearLoop()
            status.loopStartMs != null -> engine.closeLoop()
            else -> engine.openLoop()
        }
    }

    fun cycleRepeat() {
        repeat = when (repeat) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
    }

    /** [list] in playing order, with [first] at the front of a shuffle. */
    internal fun orderFrom(first: DesktopTrack?, list: List<DesktopTrack>): List<DesktopTrack> {
        if (!shuffle) return list
        val rest = list.filter { it.file != first?.file }.shuffled()
        return if (first != null && list.any { it.file == first.file }) listOf(first) + rest else rest
    }

    /**
     * The play currently being timed.
     *
     * The row id only exists once the insert has landed, which is a dispatch
     * later than the play itself — so it is carried in a deferred rather than a
     * field. Skipping quickly through tracks used to close the wrong row.
     */
    private class OpenPlay(val path: String) {
        val rowId = CompletableDeferred<Long>()
    }

    private var openPlay: OpenPlay? = null

    private val sidePanelState = mutableStateOf(
        SidePanelKind.entries.firstOrNull { it.name == settings.sidePanel }
    )

    /** Which docked panel is open, if any. Remembered, like the sort orders. */
    var sidePanel: SidePanelKind?
        get() = sidePanelState.value
        set(value) {
            sidePanelState.value = value
            settings.sidePanel = value?.name.orEmpty()
        }

    private val userDisplayNameState = mutableStateOf(settings.userDisplayName)

    /** User's display name for personalised greetings and profile badge. */
    var userDisplayName: String
        get() = userDisplayNameState.value
        set(value) {
            val clean = value.trim()
            userDisplayNameState.value = clean
            settings.userDisplayName = clean
            if (clean.isNotEmpty()) {
                settings.namePrompted = true
                showNamePrompt = false
            }
        }

    /** Shown once on launch until the user enters a name or skips. */
    var showNamePrompt by mutableStateOf(shouldPromptForName(settings.userDisplayName, settings.namePrompted))

    fun saveUserDisplayName(name: String) {
        val clean = name.trim()
        userDisplayNameState.value = clean
        settings.userDisplayName = clean
        settings.namePrompted = true
        showNamePrompt = false
    }

    fun dismissNamePrompt() {
        settings.namePrompted = true
        showNamePrompt = false
    }

    private val christmasThemeEnabledState = mutableStateOf(settings.christmasThemeEnabled)

    val isChristmasSeasonNow: Boolean
        get() = com.exo.musicplayer.desktop.ui.isChristmasSeason()

    val christmasThemeActive: Boolean
        get() = christmasThemeEnabledState.value && isChristmasSeasonNow

    var christmasThemeEnabled: Boolean
        get() = christmasThemeEnabledState.value
        set(value) {
            christmasThemeEnabledState.value = value
            settings.christmasThemeEnabled = value
            applyConfiguredTheme()
        }

    private fun applyConfiguredTheme() {
        val base = AccentChoice.fromName(settings.accentName)
        val effective = if (christmasThemeActive) {
            if (base.light) AccentChoice.CHRISTMAS_LIGHT else AccentChoice.CHRISTMAS
        } else {
            base
        }
        Palette.use(effective)
        if (coverColours) followCover(engine.status.value.track)
    }

    var accent: AccentChoice
        get() = Palette.choice
        set(value) {
            if (value == AccentChoice.CHRISTMAS || value == AccentChoice.CHRISTMAS_LIGHT) {
                christmasThemeEnabledState.value = true
                settings.christmasThemeEnabled = true
                val base = AccentChoice.fromName(settings.accentName)
                val syncedMode = base.variant(value.light)
                settings.accentName = syncedMode.name
                Palette.use(if (isChristmasSeasonNow || value == AccentChoice.CHRISTMAS || value == AccentChoice.CHRISTMAS_LIGHT) value else syncedMode)
            } else {
                if (christmasThemeEnabledState.value && isChristmasSeasonNow) {
                    christmasThemeEnabledState.value = false
                    settings.christmasThemeEnabled = false
                }
                Palette.use(value)
                settings.accentName = value.name
            }
            // Taken again against the new theme's background, which may be light.
            if (coverColours) followCover(engine.status.value.track)
        }

    /** The liquid glass look. */
    var glass: Boolean
        get() = Glass.on
        set(value) {
            Glass.on = value
            settings.glass = value
        }

    /** How see-through the glass is, 0 to 1 (Settings > Appearance). */
    var glassSeeThrough: Float
        get() = Glass.seeThrough
        set(value) {
            Glass.seeThrough = value.coerceIn(0f, 1f)
            settings.glassSeeThrough = Glass.seeThrough
        }

    /** Whether the glass background is colourful rather than one calm colour (Settings > Appearance). */
    var glassRainbow: Boolean
        get() = Glass.colourful
        set(value) {
            Glass.colourful = value
            settings.glassRainbow = value
        }

    /** Optical refraction lens on floating glass controls (Settings > Appearance). */
    var glassRefractive: Boolean
        get() = Glass.refractiveLens
        set(value) {
            Glass.refractiveLens = value
            settings.glassRefractive = value
        }

    /**
     * Whether resting the mouse on a menu item shows its note. [Notes.on] is
     * already Compose state, so it is the mirror; this keeps it and the
     * setting together, as [glass] does with [Glass.on].
     */
    var hoverNotes: Boolean
        get() = Notes.on
        set(value) {
            Notes.on = value
            settings.hoverNotes = value
        }

    private val mouseButtonsState = mutableStateOf(MouseButtonsMode.fromName(settings.mouseButtons))

    /** What the mouse's side buttons do in the main window: page history, or previous and next song. */
    var mouseButtons: MouseButtonsMode
        get() = mouseButtonsState.value
        set(value) {
            mouseButtonsState.value = value
            settings.mouseButtons = value.name
        }

    /** Whether the extra controls are shown; [Advanced.on] is the state, this keeps it and the setting together. */
    var advancedMode: Boolean
        get() = Advanced.on
        set(value) {
            Advanced.on = value
            settings.advancedMode = value
        }

    private val tipsSeenState = mutableStateOf(settings.tipsSeen)

    /** Whether the one-time tip on the Library page has been dismissed. */
    var tipsSeen: Boolean
        get() = tipsSeenState.value
        set(value) {
            tipsSeenState.value = value
            settings.tipsSeen = value
        }

    /** How big everything is drawn; [UiScale.factor] is the state, this keeps it and the setting together. */
    var uiScale: Float
        get() = UiScale.factor
        set(value) {
            UiScale.factor = value
            settings.uiScale = value
        }

    private val railMoreState = mutableStateOf(settings.railMoreOpen)

    /** Whether the sidebar's More group (Moods, Stats) was left unfolded; remembered across runs. */
    var railMoreOpen: Boolean
        get() = railMoreState.value
        set(value) {
            railMoreState.value = value
            settings.railMoreOpen = value
        }

    init {
        Glass.on = settings.glass
        Glass.seeThrough = settings.glassSeeThrough.coerceIn(0f, 1f)
        Glass.colourful = settings.glassRainbow
        Glass.refractiveLens = settings.glassRefractive
        Notes.on = settings.hoverNotes
        Advanced.on = settings.advancedMode
        UiScale.factor = settings.uiScale.coerceIn(UI_SCALES.first().second, UI_SCALES.last().second)
    }

    // Colours from the cover, after Riff (github.com/rootscripts/riff, MIT).

    private val coverColoursState = mutableStateOf(settings.coverColours)

    /** Whether the accent follows the cover of the song playing. */
    var coverColours: Boolean
        get() = coverColoursState.value
        set(value) {
            coverColoursState.value = value
            settings.coverColours = value
            followCover(engine.status.value.track)
        }

    private var coverJob: Job? = null

    /** Eases the accent to [track]'s cover colour, or back to the theme's own. */
    private fun followCover(track: DesktopTrack?) {
        if (!coverColours && Palette.colors === Palette.themeColors) return
        coverJob?.cancel()
        coverJob = scope.launch {
            val target = if (coverColours && track != null) {
                val art = Covers.cached(track) ?: if (Covers.knownMissing(track)) null else Covers.load(track)
                art?.let { accentOf(it) }
            } else {
                null
            }
            val from = Palette.Accent
            val to = target ?: Palette.themeColors.accent
            if (from != to) {
                for (step in 1..COVER_STEPS) {
                    Palette.setCoverAccent(androidx.compose.ui.graphics.lerp(from, to, step / COVER_STEPS.toFloat()))
                    delay(24)
                }
            }
            Palette.setCoverAccent(target)
        }
    }

    private suspend fun accentOf(art: ImageBitmap): Color? = withContext(Dispatchers.Default) {
        if (art.width == 0 || art.height == 0) return@withContext null
        val pixels = IntArray(art.width * art.height)
        art.readPixels(pixels)
        CoverColour.accentFrom(pixels, Palette.Content.toArgb())?.let { Color(it) }
    }

    private val backdropState = mutableStateOf(BackdropStyle.fromName(settings.backdrop))

    /** What is drawn behind the sidebar, the library and the lyrics. */
    var backdrop: BackdropStyle
        get() = backdropState.value
        set(value) {
            backdropState.value = value
            settings.backdrop = value.name
        }

    /** True whenever Christmas styling is visually active (seasonally or chosen directly). */
    val isChristmasVisualActive: Boolean
        get() = christmasThemeActive ||
            accent == AccentChoice.CHRISTMAS ||
            accent == AccentChoice.CHRISTMAS_LIGHT

    /** Active backdrop — automatically enables gentle winter snow when the Christmas theme is active. */
    val effectiveBackdrop: BackdropStyle
        get() = if (isChristmasVisualActive) BackdropStyle.SNOW else backdrop

    private val graphicsRendererState = mutableStateOf(GraphicsRendererMode.fromName(settings.graphicsRenderer))

    /** Windows Skiko graphics backend preference (applied on next launch). */
    var graphicsRenderer: GraphicsRendererMode
        get() = graphicsRendererState.value
        set(value) {
            graphicsRendererState.value = value
            settings.graphicsRenderer = value.name
            WindowsGraphicsGuard.saveUserMode(value)
        }

    private val unfocusedBackdropState = mutableStateOf(UnfocusedBackdropMode.fromName(settings.unfocusedBackdrop))

    /** Whether moving backdrops keep animating when the window isn't focused. */
    var unfocusedBackdrop: UnfocusedBackdropMode
        get() = unfocusedBackdropState.value
        set(value) {
            unfocusedBackdropState.value = value
            settings.unfocusedBackdrop = value.name
        }

    private val reactiveModeState = mutableStateOf(ReactiveMode.fromName(settings.reactiveMode))

    /** Which of Reactive's looks is shown. */
    var reactiveMode: ReactiveMode
        get() = reactiveModeState.value
        set(value) {
            reactiveModeState.value = value
            settings.reactiveMode = value.name
        }

    /** Cycles to the next Reactive visual style (enabling Reactive backdrop if needed). */
    fun cycleReactiveMode(): ReactiveMode {
        val entries = ReactiveMode.entries
        val next = entries[(entries.indexOf(reactiveMode) + 1) % entries.size]
        if (backdrop != BackdropStyle.REACTIVE) backdrop = BackdropStyle.REACTIVE
        reactiveMode = next
        return next
    }

    private val reactiveIntensityState = mutableStateOf(ReactiveIntensity.fromName(settings.reactiveIntensity))

    /** How pronounced the Reactive backdrop's brightness and audio response are. */
    var reactiveIntensity: ReactiveIntensity
        get() = reactiveIntensityState.value
        set(value) {
            reactiveIntensityState.value = value
            settings.reactiveIntensity = value.name
        }

    private val ballCoverState = mutableStateOf(settings.ballCover)

    /** Whether Reactive's ball has the playing song's cover in the middle. */
    var ballCover: Boolean
        get() = ballCoverState.value
        set(value) {
            ballCoverState.value = value
            settings.ballCover = value
        }

    /** Lyrics popped out into a window of their own. */
    var lyricsDetached by mutableStateOf(false)

    /** Stores the Custom theme and switches to it. */
    fun saveCustomTheme(colors: ThemeColors) {
        Palette.setCustom(colors)
        settings.customTheme = colors.encode()
        accent = AccentChoice.CUSTOM
    }

    /** The background effect's own colour, or null to follow the theme. */
    fun setBackdropColor(color: Color?) {
        Palette.setStars(color)
        settings.backdropColor = color?.let { ThemeColors.hex(it) }.orEmpty()
    }

    /** The lyric line being sung, or null to follow the theme. */
    fun setLyricsActiveColor(color: Color?) {
        Palette.setLyricsActive(color)
        settings.lyricsActiveColor = color?.let { ThemeColors.hex(it) }.orEmpty()
    }

    /** The other lyric lines, or null to follow the theme. */
    fun setLyricsInactiveColor(color: Color?) {
        Palette.setLyricsInactive(color)
        settings.lyricsInactiveColor = color?.let { ThemeColors.hex(it) }.orEmpty()
    }

    // ---- Wallpaper ----------------------------------------------------------

    /** The user's own background picture, scaled to screen size; null for none. */
    var wallpaper by mutableStateOf<ImageBitmap?>(null)
        private set

    private val wallpaperDimState = mutableStateOf(settings.wallpaperDim)

    /** How far the picture is darkened under everything, 0 to 0.9. */
    var wallpaperDim: Float
        get() = wallpaperDimState.value
        set(value) {
            wallpaperDimState.value = value.coerceIn(0f, 0.9f)
            settings.wallpaperDim = wallpaperDimState.value
        }

    var wallpaperNote by mutableStateOf<String?>(null)
        private set

    /** Lucense's own copy, so moving or deleting the original doesn't take the wallpaper with it. */
    private val wallpaperFile: File get() = File(AppDirs.root, "wallpaper.img")

    fun setWallpaper(file: File) {
        scope.launch {
            val image = io {
                runCatching {
                    val decoded = decodeWallpaper(file) ?: return@runCatching null
                    if (file.canonicalFile != wallpaperFile.canonicalFile) {
                        file.copyTo(wallpaperFile, overwrite = true)
                    }
                    decoded
                }.getOrNull()
            }
            if (image == null) {
                wallpaperNote = "Couldn't read that picture. JPEG, PNG, WebP and BMP work."
                return@launch
            }
            wallpaper = image
            wallpaperNote = null
            settings.hasWallpaper = true
        }
    }

    fun clearWallpaper() {
        wallpaper = null
        wallpaperNote = null
        settings.hasWallpaper = false
        runCatching { wallpaperFile.delete() }
    }

    private fun loadWallpaper() {
        if (!settings.hasWallpaper) return
        scope.launch {
            wallpaper = io { runCatching { decodeWallpaper(wallpaperFile) }.getOrNull() }
        }
    }

    /** Longest edge 2560: sharp on a 1440p window, a fraction of a 4K photo's memory. */
    /** Scales wallpaper to the display's max dimension (1920–2560 px) so 1080p screens don't pay QHD RAM. */
    private fun decodeWallpaper(file: File): ImageBitmap? {
        val screenMax = runCatching {
            val env = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
            env.screenDevices.maxOfOrNull { dev ->
                val mode = dev.displayMode
                maxOf(mode.width, mode.height)
            }
        }.getOrNull() ?: 1920
        val maxEdge = screenMax.coerceIn(1920, 2560)
        return Thumbnails.decodeScaled(file.readBytes(), maxEdge = maxEdge)
    }

    // ---- Profile avatar -----------------------------------------------------

    var userAvatar by mutableStateOf<ImageBitmap?>(null)
        private set

    var userAvatarNote by mutableStateOf<String?>(null)
        private set

    private val userAvatarFile: File get() = File(AppDirs.root, "profile-avatar.img")

    fun setUserAvatar(file: File) {
        scope.launch {
            val image = io {
                runCatching {
                    val decoded = Thumbnails.decodeScaled(file.readBytes(), maxEdge = 256)
                        ?: return@runCatching null
                    if (file.canonicalFile != userAvatarFile.canonicalFile) {
                        file.copyTo(userAvatarFile, overwrite = true)
                    }
                    decoded
                }.getOrNull()
            }
            if (image == null) {
                userAvatarNote = "Couldn't read that picture. JPEG, PNG, WebP and BMP work."
                return@launch
            }
            userAvatar = image
            userAvatarNote = null
        }
    }

    fun clearUserAvatar() {
        userAvatar = null
        userAvatarNote = null
        scope.launch { io { runCatching { userAvatarFile.delete() } } }
    }

    private fun loadUserAvatar() {
        if (!userAvatarFile.isFile) return
        scope.launch {
            userAvatar = io { runCatching { Thumbnails.decodeScaled(userAvatarFile.readBytes(), maxEdge = 256) }.getOrNull() }
        }
    }

    // ---- Proxy --------------------------------------------------------------

    private val proxyState = mutableStateOf(
        ProxyConfig(ProxyMode.fromName(settings.proxyMode), settings.proxyHost, settings.proxyPort)
    )

    init {
        // Before anything goes online: every request the app makes, and every
        // yt-dlp it starts, reads the route from here.
        NetworkProxy.apply(proxyState.value)
    }

    /** Applied the moment it changes, so the next connection already takes the new route. */
    var proxy: ProxyConfig
        get() = proxyState.value
        set(value) {
            proxyState.value = value
            settings.proxyMode = value.mode.name
            settings.proxyHost = value.host
            settings.proxyPort = value.port
            NetworkProxy.apply(value)
            proxyTestNote = null
        }

    var proxyTestNote by mutableStateOf<String?>(null)
        private set

    fun testProxy() {
        val tested = proxy
        proxyTestNote = "Testing…"
        scope.launch {
            val result = NetworkProxy.test()
            // A result for a setting changed since would describe the wrong route.
            if (proxy == tested) proxyTestNote = result
        }
    }

    // ---- Music folder -------------------------------------------------------

    /** Opens the folder downloads and dropped songs are saved to. */
    fun openMusicFolder() {
        val dir = File(settings.downloadDir)
        runCatching {
            dir.mkdirs()
            java.awt.Desktop.getDesktop().open(dir)
        }
    }

    // ---- Drag and drop ------------------------------------------------------

    /** True while something is being dragged over the window. */
    var dropHover by mutableStateOf(false)

    var dropNote by mutableStateOf<String?>(null)
        private set

    fun dismissDropNote() { dropNote = null }

    /**
     * Files and folders dropped on the window.
     *
     * Folders join the library where they are, the same as adding one by hand.
     * Loose songs are copied into the music folder, where downloads go, so they
     * stay in the library if the originals are moved or deleted. Songs already
     * inside the library are added as they are rather than copied again.
     */
    fun importDropped(files: List<File>) {
        val droppedFolders = files.filter { it.isDirectory }
        val songs = files.filter { it.isFile && AudioTypes.isProbablyAudio(null, it.name) }
        val ignored = files.size - droppedFolders.size - songs.size

        scope.launch {
            val music = File(settings.downloadDir)
            // Compared as lowercase text: Windows paths ignore case, File.startsWith does not.
            val roots = (folders + settings.downloadDir)
                .map { File(it).absoluteFile.normalize().path.trimEnd('\\', '/').lowercase() + File.separator }
            val placed = io {
                songs.mapNotNull { song ->
                    val source = song.absoluteFile.normalize()
                    if (roots.any { source.path.lowercase().startsWith(it) }) {
                        source
                    } else {
                        runCatching {
                            music.mkdirs()
                            source.copyTo(freeName(music, source.name))
                        }.getOrNull()
                    }
                }
            }

            if (droppedFolders.isNotEmpty()) {
                folders = (folders + droppedFolders.map { it.absolutePath }).distinct()
                settings.folders = folders
                // Covers the copied songs too: the music folder is always scanned.
                rescan()
            } else {
                addToLibrary(placed)
            }

            dropNote = buildList {
                if (placed.isNotEmpty()) add("added ${placed.size} song${if (placed.size == 1) "" else "s"}")
                if (droppedFolders.isNotEmpty()) {
                    add("added ${droppedFolders.size} folder${if (droppedFolders.size == 1) "" else "s"}")
                }
                if (songs.size > placed.size) add("${songs.size - placed.size} couldn't be copied")
                if (ignored > 0) add("skipped $ignored that aren't audio")
            }.joinToString(", ").replaceFirstChar { it.uppercase() }.ifBlank { "Nothing there to add." }
        }
    }

    /** A link dropped on the window starts downloading it. */
    fun importDroppedText(text: String): Boolean {
        val link = text.trim().lineSequence().firstOrNull()?.trim().orEmpty()
        if (!link.startsWith("http", ignoreCase = true)) return false
        startDownload(link)
        dropNote = if (tools.ready) {
            "Downloading that link. It's in the Download list."
        } else {
            "Install yt-dlp first, on the Download page, then drop the link again."
        }
        return true
    }

    /** [name] in [dir], or "name (2)" and so on if that is taken. */
    private fun freeName(dir: File, name: String): File {
        val stem = name.substringBeforeLast('.')
        val extension = name.substringAfterLast('.', "")
        var candidate = File(dir, name)
        var n = 2
        while (candidate.exists()) {
            candidate = File(dir, if (extension.isEmpty()) "$stem ($n)" else "$stem ($n).$extension")
            n++
        }
        return candidate
    }

    fun togglePanel(kind: SidePanelKind) {
        // The lyrics button brings popped-out lyrics back into the panel.
        if (kind == SidePanelKind.LYRICS && lyricsDetached) {
            lyricsDetached = false
            sidePanel = kind
            return
        }
        sidePanel = if (sidePanel == kind) null else kind
    }

    fun toggleOutput(output: DesktopAudioOutput) {
        selectedOutputs = if (output.name in selectedOutputs) {
            // Never end up with nothing selected — silence with no way back.
            (selectedOutputs - output.name).ifEmpty { listOf(outputs.first().name) }
        } else {
            selectedOutputs + output.name
        }
        settings.outputs = selectedOutputs
        val activeOutputs = outputs.filter { it.name in selectedOutputs }
        engine.setOutputs(activeOutputs)
        partyClient.setOutputs(activeOutputs)
    }

    fun applyOutputs() {
        val activeOutputs = outputs.filter { it.name in selectedOutputs }
        engine.setOutputs(activeOutputs)
        partyClient.setOutputs(activeOutputs)
    }

    fun play(track: DesktopTrack, from: List<DesktopTrack> = visibleTracks) {
        queue = from
        order = orderFrom(track, from)
        start(track)
        rememberPlace()
    }

    /** Plays [track] without disturbing the order the queue is already in. */
    private fun start(track: DesktopTrack) {
        closeListenEvent()
        engine.trackGain = gainFor(track)
        engine.play(track)
        openListenEvent(track)
        loadLyricsFor(track)
        followCover(track)
        applyFxFor(track)
        refreshCachedStemsFor(track)
        tellDiscord()
        refreshUpNext()
        partyHost.bumpRevision()
    }

    /**
     * Plays files handed over by Windows, from a double-click or "Open with".
     *
     * They are played where they lie rather than imported: someone opening one
     * song from a folder did not ask for that folder to join the library.
     */
    fun openExternal(paths: List<String>) {
        val files = paths.map(::File).filter { it.isFile && it.extension.lowercase() in PLAYABLE }
        if (files.isEmpty()) return
        scope.launch {
            // readFiles does its own dispatch to IO, so this is already off
            // the caller's thread.
            val loaded = FolderLibrary.readFiles(files)
            loaded.firstOrNull()?.let { play(it, loaded) }
        }
    }

    fun togglePlay() {
        val wasIdle = !engine.status.value.playing
        engine.togglePlay()
        if (wasIdle && engine.status.value.playing) {
            engine.status.value.track?.let { current ->
                if (queue.isEmpty() && tracks.isNotEmpty()) {
                    queue = visibleTracks.ifEmpty { tracks }
                    order = orderFrom(current, queue)
                }
                engine.trackGain = gainFor(current)
                refreshUpNext()
                if (openPlay == null) openListenEvent(current)
            }
        }
        tellDiscord()
        partyHost.bumpRevision()
        // Saved on the way to paused, so closing the app from there comes back
        // to the same spot.
        if (!engine.status.value.playing) rememberPlace()
    }

    /** Nudges playback by [deltaMs], for the arrow keys. */
    fun seekBy(deltaMs: Long) {
        val status = engine.status.value
        if (status.track == null) return
        val target = (status.positionMs + deltaMs).coerceAtLeast(0L)
        val end = status.durationMs
        engine.seekTo(if (end > 0L) target.coerceAtMost((end - 1000L).coerceAtLeast(0L)) else target)
        tellDiscord()
        partyHost.bumpRevision()
    }

    // ---- Where playback left off ---------------------------------------------

    private var restored = false
    private var queueSaveJob: Job? = null

    private fun rememberQueueAsync() {
        val qPaths = queue.map { it.file.absolutePath }
        val oPaths = order.map { it.file.absolutePath }
        if (qPaths.isEmpty() && oPaths.isEmpty()) return
        queueSaveJob?.cancel()
        queueSaveJob = scope.launch {
            io { DesktopQueueMemory.save(qPaths, oPaths) }
        }
    }

    private fun rememberPlace(syncQueue: Boolean = false) {
        val status = engine.status.value
        val track = status.track ?: return
        settings.lastTrack = track.file.absolutePath
        settings.lastPosition = status.positionMs
        val qPaths = queue.map { it.file.absolutePath }
        val oPaths = order.map { it.file.absolutePath }
        if (qPaths.isNotEmpty() || oPaths.isNotEmpty()) {
            if (syncQueue) {
                queueSaveJob?.cancel()
                DesktopQueueMemory.save(qPaths, oPaths)
            } else {
                rememberQueueAsync()
            }
        }
    }

    /**
     * Comes back to whatever was playing when the app was last closed, paused
     * where it stopped — along with its queue and up-next track so playback
     * keeps rolling into the next song instead of stopping isolated.
     */
    private fun restorePlace() {
        if (restored) return
        restored = true
        val path = settings.lastTrack.takeIf { it.isNotBlank() } ?: return
        val track = tracks.firstOrNull { it.file.absolutePath == path } ?: return
        val byPath = tracks.associateBy { it.file.absolutePath }
        val saved = DesktopQueueMemory.load()
        val restoredQueue = saved?.queuePaths?.mapNotNull { byPath[it] }.orEmpty()
        val restoredOrder = saved?.orderPaths?.mapNotNull { byPath[it] }.orEmpty()
        if (restoredQueue.any { it.file == track.file }) {
            queue = restoredQueue
            order = if (restoredOrder.any { it.file == track.file }) restoredOrder else orderFrom(track, restoredQueue)
        } else {
            // Upgrade or missing queue file: place the restored track back in the library list.
            val fallback = visibleTracks.ifEmpty { tracks }
            queue = fallback
            order = orderFrom(track, fallback)
        }
        engine.trackGain = gainFor(track)
        engine.prepare(track, settings.lastPosition)
        loadLyricsFor(track)
        followCover(track)
        applyFxFor(track)
        refreshCachedStemsFor(track)
        refreshUpNext()
        tellDesktopPlayer()
    }

    // ---- Sleep timer ----------------------------------------------------------

    private var sleepJob: Job? = null

    /** When the music stops, as a wall clock; null when no timer is set. */
    var sleepEndsAt by mutableStateOf<Long?>(null)
        private set

    /** Minutes left on the timer, rounded up, or null when there isn't one. */
    val sleepMinutesLeft: Int?
        get() = sleepEndsAt?.let { ((it - System.currentTimeMillis()) / 60_000L + 1).toInt().coerceAtLeast(0) }

    private val sleepFadeState = mutableStateOf(settings.sleepFade)

    /** Whether the last half minute is faded out rather than cut off mid-bar. */
    var sleepFade: Boolean
        get() = sleepFadeState.value
        set(value) {
            sleepFadeState.value = value
            settings.sleepFade = value
        }

    /** Set when the timer is "when this song ends" rather than a clock. */
    var stopAfterTrack by mutableStateOf(false)
        private set

    /** Stops at the end of whatever is playing, however long that is. */
    fun sleepAfterTrack() {
        setSleepTimer(null)
        stopAfterTrack = true
        // Nothing follows, so the engine stops at the end instead of rolling on.
        refreshUpNext()
        dropNote = "Stopping when this song ends."
    }

    fun setSleepTimer(minutes: Int?) {
        sleepJob?.cancel()
        sleepJob = null
        val wasStopping = stopAfterTrack
        stopAfterTrack = false
        if (wasStopping) refreshUpNext()
        // Whatever the fade left it at, the slider is the truth again.
        pushVolume()
        if (minutes == null) {
            sleepEndsAt = null
            return
        }
        val until = System.currentTimeMillis() + minutes * 60_000L
        sleepEndsAt = until
        sleepJob = scope.launch {
            while (System.currentTimeMillis() < until) {
                val left = until - System.currentTimeMillis()
                // Ramped on the engine rather than through `volume`, so the
                // slider and the saved setting are left where the user put them.
                if (sleepFade && left <= SLEEP_FADE_MS) {
                    engine.setVolume(
                        Volume.gainFor(volume) * (left.toFloat() / SLEEP_FADE_MS).coerceIn(0f, 1f)
                    )
                }
                delay(if (sleepFade && left <= SLEEP_FADE_MS) 200 else 1_000)
            }
            if (engine.status.value.playing) engine.togglePlay()
            pushVolume()
            rememberPlace()
            sleepEndsAt = null
            sleepJob = null
            dropNote = "Sleep timer: paused."
        }
    }

    // ---- File types ------------------------------------------------------------

    /** Whether Lucense is currently offered for music files in Explorer. */
    var fileTypes by mutableStateOf(false)
        private set

    /**
     * False when there is no installed launcher to register.
     *
     * Started from a classpath the running program is java.exe, and handing
     * every MP3 on the machine to a bare JVM would be worse than doing nothing.
     */
    val canAssociate: Boolean get() = FileAssociations.launcher() != null

    var fileTypesNote by mutableStateOf<String?>(null)

    fun refreshFileTypes() {
        scope.launch { fileTypes = io { FileAssociations.registered() } }
    }

    fun changeFileTypes(wanted: Boolean) {
        scope.launch {
            val result = io {
                if (wanted) FileAssociations.register() else FileAssociations.unregister()
            }
            fileTypes = io { FileAssociations.registered() }
            fileTypesNote = result.fold(
                onSuccess = {
                    if (wanted) {
                        "Done. Windows will not let a program make itself the default, so " +
                            "right-click a song, choose Open with, pick Lucense and tick " +
                            "\"Always use this app\"."
                    } else {
                        "Lucense is no longer offered for music files."
                    }
                },
                onFailure = { "Could not change that: ${it.message}" }
            )
        }
    }

    // ---- Media keys -----------------------------------------------------------

    private val mediaKeys = MediaKeys()
    private val mediaKeysState = mutableStateOf(settings.mediaKeys)
    private val ignoreExternalPauseState = mutableStateOf(settings.ignoreExternalPause)

    /** Linux: when on, external MPRIS Pause/Stop requests (e.g. from notifications or other apps) are ignored. */
    var ignoreExternalPause: Boolean
        get() = ignoreExternalPauseState.value
        set(value) {
            ignoreExternalPauseState.value = value
            settings.ignoreExternalPause = value
        }

    /** Covers handed to OS media controls, by song path: local file path, or blank for none. */
    private val desktopCovers = java.util.concurrent.ConcurrentHashMap<String, String>()

    @Volatile private var attachedWindow: java.awt.Window? = null

    private val desktopMediaActions = object : Mpris.Actions {
        override fun playPause() {
            System.err.println("Lucense: OS media PlayPause")
            scope.launch { togglePlay() }
        }
        override fun play() {
            scope.launch { if (!engine.status.value.playing && engine.status.value.track != null) togglePlay() }
        }
        override fun pause() {
            if (Platform.isLinux && ignoreExternalPause) {
                System.err.println("Lucense: ignored external pause (MPRIS Pause)")
                return
            }
            System.err.println("Lucense: paused by OS media control")
            scope.launch { if (engine.status.value.playing) togglePlay() }
        }
        override fun next() { scope.launch { this@DesktopController.next() } }
        override fun previous() { scope.launch { this@DesktopController.previous() } }
        override fun stop() {
            if (Platform.isLinux && ignoreExternalPause) {
                System.err.println("Lucense: ignored external stop (MPRIS Stop)")
                return
            }
            System.err.println("Lucense: stopped by OS media control")
            scope.launch {
                engine.stop()
                tellDiscord()
            }
        }
        override fun seekTo(ms: Long) {
            scope.launch {
                engine.seekTo(ms)
                tellDiscord()
            }
        }
        override fun positionMs(): Long = engine.status.value.positionMs
        override fun setShuffle(on: Boolean) { scope.launch { shuffle = on } }
        override fun setLoop(status: String) {
            scope.launch {
                repeat = when (status) {
                    Mpris.LOOP_TRACK -> RepeatMode.ONE
                    Mpris.LOOP_PLAYLIST -> RepeatMode.ALL
                    else -> RepeatMode.OFF
                }
            }
        }
        override val canRaise: Boolean get() = true
        override fun raise() { scope.launch { showWindow() } }
    }

    /** Linux's media keys and media controls: Lucense announced on D-Bus. */
    private val mpris: Mpris? = if (!Platform.isLinux) null else Mpris(desktopMediaActions)

    /** Windows 10/11 SMTC media overlay & taskbar controls bound to the main HWND. */
    private val windowsSmtc: WindowsSmtc? = if (!Platform.isWindows) null else WindowsSmtc(desktopMediaActions)

    /** macOS native Now Playing & Remote Command Center integration (MediaPlayer.framework). */
    private val macMediaControls: com.exo.musicplayer.desktop.system.macos.MacMediaControls? =
        if (!Platform.isMac) null else com.exo.musicplayer.desktop.system.macos.MacMediaControls(desktopMediaActions)

    /** macOS native IOKit power assertion + NSWorkspace sleep/wake monitor. */
    private val macPowerManager: com.exo.musicplayer.desktop.system.macos.MacPowerManager? =
        if (!Platform.isMac) null else com.exo.musicplayer.desktop.system.macos.MacPowerManager(
            onWillSleep = {
                scope.launch {
                    if (engine.status.value.playing) {
                        System.err.println("Lucense: pausing playback before macOS sleep")
                        togglePlay()
                    }
                }
            },
            onDidWake = {
                System.err.println("Lucense: macOS wake detected; refreshing audio outputs")
                refreshOutputs(reopenDefaultIfPlaying = true)
            }
        )

    fun attachWindow(window: java.awt.Window) {
        attachedWindow = window
        if (Platform.isWindows || Platform.isMac) applyMediaKeys()
    }

    private val songNotifications: SongNotifications? = if (Platform.isLinux) SongNotifications() else null
    private val macNotifications: com.exo.musicplayer.desktop.system.macos.MacNotifications? =
        if (Platform.isMac) com.exo.musicplayer.desktop.system.macos.MacNotifications() else null

    private val notifySongsState = mutableStateOf(settings.notifySongs)

    /** Whether a song starting shows as a desktop notification; Linux only. */
    var notifySongs: Boolean
        get() = notifySongsState.value
        set(value) {
            notifySongsState.value = value
            settings.notifySongs = value
        }

    /** The song last announced, so each is announced once. */
    private var notifiedKey: String? = null

    /** Tells the Linux (MPRIS), Windows (SMTC), or macOS (MediaPlayer) desktop what is playing. */
    private fun tellDesktopPlayer() {
        val status = engine.status.value
        macPowerManager?.setPreventIdleSleep(status.playing)
        val bus = mpris
        val smtc = windowsSmtc
        val macMedia = macMediaControls
        val anyMedia = bus != null || (smtc != null && smtc.running) || (macMedia != null && macMedia.running)
        if (!anyMedia && !notifySongs) return
        val track = status.track
        val key = track?.file?.absolutePath
        val coverPath = key?.let { desktopCovers[it] }
        val coverUri = coverPath?.takeIf { it.isNotBlank() }?.let { File(it).toPath().toUri().toString() }
        val durationMs = status.durationMs.takeIf { it > 0L } ?: track?.durationMs ?: 0L

        bus?.update(
            Mpris.NowPlaying(
                key = key,
                title = track?.title,
                artist = track?.displayArtist,
                album = track?.album?.takeIf { it.isNotBlank() },
                lengthMs = durationMs,
                playing = status.playing,
                artUrl = coverUri,
                shuffle = shuffle,
                loop = when (repeat) {
                    RepeatMode.ONE -> Mpris.LOOP_TRACK
                    RepeatMode.ALL -> Mpris.LOOP_PLAYLIST
                    RepeatMode.OFF -> Mpris.LOOP_NONE
                }
            ),
            status.positionMs
        )
        smtc?.update(
            playing = status.playing,
            hasTrack = track != null,
            canPrevious = hasNextIn(forward = false),
            canNext = hasNextIn(forward = true),
            title = track?.title.orEmpty(),
            artist = track?.displayArtist.orEmpty(),
            album = track?.album.orEmpty(),
            coverPath = coverPath.orEmpty(),
            positionMs = status.positionMs,
            durationMs = durationMs
        )
        macMedia?.update(
            playing = status.playing,
            hasTrack = track != null,
            canPrevious = hasNextIn(forward = false),
            canNext = hasNextIn(forward = true),
            title = track?.title.orEmpty(),
            artist = track?.displayArtist.orEmpty(),
            album = track?.album.orEmpty(),
            coverPath = coverPath.orEmpty(),
            positionMs = status.positionMs,
            durationMs = durationMs
        )
        // Once per song, while it plays - not for the one put back at startup - and
        // once its cover has been looked for: null is "not yet", blank is "none".
        if (notifySongs && track != null && key != null && key != notifiedKey && status.playing && coverPath != null) {
            notifiedKey = key
            songNotifications?.show(track.title, track.displayArtist, coverUri)
            macNotifications?.show(track.title, track.displayArtist, coverPath)
        }
        if (track != null && key != null && coverPath == null) {
            if (desktopCovers.size > DESKTOP_COVERS_KEPT * 2) desktopCovers.clear()
            desktopCovers[key] = ""
            scope.launch {
                val file = withContext(Dispatchers.IO) { coverForDesktop(track) } ?: return@launch
                desktopCovers[key] = file.absolutePath
                if (engine.status.value.track?.file?.absolutePath == key) tellDesktopPlayer()
            }
        }
    }

    private fun hasNextIn(forward: Boolean): Boolean {
        val track = engine.status.value.track ?: return false
        val list = order.ifEmpty { queue }
        if (list.isEmpty()) return false
        if (!forward) return true // previous() restarts current track or jumps to previous track
        val index = list.indexOfFirst { it.file == track.file }
        return repeat == RepeatMode.ALL || (index >= 0 && index < list.lastIndex)
    }

    /**
     * The song's cover as a file, for the desktop to show: one per song, as it
     * keeps pictures by their address, and only the last few kept.
     */
    private suspend fun coverForDesktop(track: DesktopTrack): File? {
        val bytes = Covers.bytes(track) ?: return null
        val folder = File(AppDirs.root, "now-playing").apply { mkdirs() }
        val png = bytes.size > 4 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()
        val file = File(folder, Integer.toHexString(track.file.absolutePath.hashCode()) + if (png) ".png" else ".jpg")
        if (!file.isFile) file.writeBytes(bytes)
        file.setLastModified(System.currentTimeMillis())
        folder.listFiles()?.sortedByDescending { it.lastModified() }?.drop(DESKTOP_COVERS_KEPT)?.forEach { it.delete() }
        return file
    }

    var mediaKeysEnabled: Boolean
        get() = mediaKeysState.value
        set(value) {
            mediaKeysState.value = value
            settings.mediaKeys = value
            applyMediaKeys()
        }

    private fun startMediaKeysAsync() {
        scope.launch {
            val shouldTell = io {
                mpris?.let { bus ->
                    if (!mediaKeysEnabled) {
                        bus.stop()
                        return@io false
                    }
                    return@io bus.start()
                }
                macMediaControls?.let { mac ->
                    if (!mediaKeysEnabled) {
                        mac.stop()
                        return@io false
                    }
                    return@io mac.start()
                }
                if (!mediaKeysEnabled) {
                    windowsSmtc?.stop()
                    mediaKeys.unbind()
                    return@io false
                }
                if (windowsSmtc?.start(attachedWindow) == true) {
                    mediaKeys.unbind()
                    return@io true
                }
                mediaKeys.bind(
                    onPlayPause = { scope.launch { togglePlay() } },
                    onNext = { scope.launch { next() } },
                    onPrevious = { scope.launch { previous() } },
                    onStop = { scope.launch { engine.stop() } }
                )
                false
            }
            if (shouldTell) tellDesktopPlayer()
        }
    }

    private fun applyMediaKeys() {
        mpris?.let { bus ->
            if (!mediaKeysEnabled) {
                bus.stop()
            } else if (bus.start()) {
                tellDesktopPlayer()
            }
            return
        }
        macMediaControls?.let { mac ->
            if (!mediaKeysEnabled) {
                mac.stop()
            } else if (mac.start()) {
                tellDesktopPlayer()
            }
            return
        }
        if (!mediaKeysEnabled) {
            windowsSmtc?.stop()
            mediaKeys.unbind()
            return
        }
        if (windowsSmtc?.start(attachedWindow) == true) {
            // SMTC delivers VK_MEDIA_* keys cleanly while driving the Windows overlay; unbind RegisterHotKey so keys don't double-fire.
            mediaKeys.unbind()
            tellDesktopPlayer()
            return
        }
        // Fallback when the native SMTC bridge isn't bundled (e.g. plain Gradle run):
        // bind hardware media keys via Win32 RegisterHotKey.
        mediaKeys.bind(
            onPlayPause = { scope.launch { togglePlay() } },
            onNext = { scope.launch { next() } },
            onPrevious = { scope.launch { previous() } },
            onStop = { scope.launch { engine.stop() } }
        )
    }

    // ---- Updates --------------------------------------------------------------

    /**
     * The in-app updater: finds a newer release, downloads only the files that
     * changed (when the user asks), and hands over to a helper that swaps them
     * in and starts Lucense again. A copy it can't update in place (a run from
     * Gradle, a layout it doesn't recognise) keeps the release-page link.
     */
    val updater = UpdateController(
        scope = scope,
        currentVersion = AppVersion.name,
        layout = InstallLayout.detect(),
        updatesRoot = File(AppDirs.root, "update"),
        findProgram = { Platform.onPath(it) },
        exitApp = { exitRequested = true }
    )

    val updateState: UpdateState get() = updater.state

    private val updateNoticeState = mutableStateOf(settings.updateNotice)

    /**
     * Whether Lucense looks for a newer version when it starts and offers it
     * in a card. Off: no look-up at launch (no network traffic) and no card;
     * "Check now" and the Settings row work as ever.
     */
    var updateNotice: Boolean
        get() = updateNoticeState.value
        set(value) {
            updateNoticeState.value = value
            settings.updateNotice = value
        }

    /** The launch card: when to show it, and what its buttons do. */
    val announcer = UpdateNotice(
        updater = updater,
        settingOn = { updateNotice },
        skippedVersion = { settings.updateSkipped },
        saveSkipped = { settings.updateSkipped = it }
    )

    /** Set once the update helper is running: the window quits on it (Main.kt). */
    var exitRequested by mutableStateOf(false)
        private set

    val update: Updates.Release? get() = updater.release?.legacy
    val updateNote: String? get() = updater.note
    val updateChecking: Boolean get() = updater.state is UpdateState.Checking

    /** Whether what was found is actually newer than what is running. */
    val updateReady: Boolean
        get() = update?.let { Updates.isNewer(it.version, AppVersion.name) } == true

    fun checkForUpdate(announce: Boolean = false) {
        updater.check { newest ->
            if (announce && newest != null && Updates.isNewer(newest.version, AppVersion.name)) {
                dropNote = "Lucense ${newest.version} is out — see Settings."
            }
        }
    }

    fun next() {
        val list = order.ifEmpty { queue }
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.file == engine.status.value.track?.file }
        when {
            index >= 0 && index < list.lastIndex -> start(list[index + 1])
            repeat == RepeatMode.ALL -> start(list.first())
        }
    }

    fun previous() {
        // Well into a song, the first press goes back to its start rather than
        // to the one before it - which is what every other player does, and
        // what people reach for when they missed the opening.
        if (engine.status.value.track != null && engine.status.value.positionMs > RESTART_WINDOW_MS) {
            engine.seekTo(0)
            tellDiscord()
            partyHost.bumpRevision()
            return
        }
        val list = order.ifEmpty { queue }
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.file == engine.status.value.track?.file }
        when {
            index > 0 -> start(list[index - 1])
            index == 0 && repeat == RepeatMode.ALL -> start(list.last())
        }
    }

    /**
     * Bumped to ask the library list to scroll to the current song. A counter
     * rather than a flag, so asking twice in a row still moves the list.
     */
    var jumpRequest by mutableStateOf(0)
        private set

    fun jumpToNowPlaying() {
        if (engine.status.value.track != null) jumpRequest++
    }

    fun seekFraction(fraction: Float) {
        val duration = engine.status.value.durationMs
        if (duration <= 0) return
        // Stops a second short of the very end, as the arrow keys already do.
        // Landing exactly on the end runs the decoder dry on the spot, so the
        // song was gone and the next one playing before the bar had finished
        // being dragged there - which is the bar not sticking to the end.
        val target = (duration * fraction.coerceIn(0f, 1f)).toLong()
            .coerceAtMost((duration - 1_000L).coerceAtLeast(0L))
        engine.seekTo(target)
        tellDiscord()
        partyHost.bumpRevision()
    }

    /** Called when a track finishes on its own. */
    /**
     * What the engine should run into when this song ends, if anything.
     *
     * The same reckoning [next] makes, but handed over in advance so the
     * playback thread can open it before it is needed rather than after.
     */
    private fun followingTrack(): DesktopTrack? {
        if (stopAfterTrack) return null
        val current = engine.status.value.track ?: return null
        if (repeat == RepeatMode.ONE) return current
        val list = order.ifEmpty { queue }
        if (list.isEmpty()) return null
        val index = list.indexOfFirst { it.file == current.file }
        return when {
            index >= 0 && index < list.lastIndex -> list[index + 1]
            index >= 0 && repeat == RepeatMode.ALL -> list.firstOrNull()
            else -> null
        }
    }

    /** Keeps the engine told what follows, and how loud it is. */
    internal fun refreshUpNext() {
        val follow = followingTrack()
        engine.setUpNext(follow, gainFor(follow))
    }

    private val crossfadeState = mutableStateOf(settings.crossfadeMs / 1000)

    /** Seconds one song overlaps the next; 0 hands over cleanly instead. */
    var crossfadeSeconds: Int
        get() = crossfadeState.value
        set(value) {
            val seconds = value.coerceIn(0, 12)
            crossfadeState.value = seconds
            settings.crossfadeMs = seconds * 1000
            engine.crossfadeMs = seconds * 1000
        }

    fun advance() {
        closeListenEvent()
        if (stopAfterTrack) {
            stopAfterTrack = false
            refreshUpNext()
            rememberPlace()
            dropNote = "Stopped at the end of the song."
            return
        }
        val current = engine.status.value.track
        if (repeat == RepeatMode.ONE && current != null) {
            start(current)
            return
        }
        next()
    }

    // ---- Listening history --------------------------------------------------

    // ---- Scrobbling (Last.fm & ListenBrainz) --------------------------------

    private val lastFmEnabledState = mutableStateOf(settings.lastFmEnabled)
    var lastFmEnabled: Boolean
        get() = lastFmEnabledState.value
        set(value) {
            lastFmEnabledState.value = value
            settings.lastFmEnabled = value
        }

    private val lastFmApiKeyState = mutableStateOf(settings.lastFmApiKey)
    var lastFmApiKey: String
        get() = lastFmApiKeyState.value
        set(value) {
            lastFmApiKeyState.value = value
            settings.lastFmApiKey = value
        }

    private val lastFmSecretState = mutableStateOf(settings.lastFmSecret)
    var lastFmSecret: String
        get() = lastFmSecretState.value
        set(value) {
            lastFmSecretState.value = value
            settings.lastFmSecret = value
        }

    private val lastFmSessionKeyState = mutableStateOf(settings.lastFmSessionKey)
    var lastFmSessionKey: String
        get() = lastFmSessionKeyState.value
        set(value) {
            lastFmSessionKeyState.value = value
            settings.lastFmSessionKey = value
        }

    var lastFmNote by mutableStateOf<String?>(null)
        private set

    fun signInLastFm(username: String, password: String) {
        lastFmNote = "Signing in…"
        scope.launch {
            val res = io {
                com.exo.musicplayer.data.scrobble.LastFmClient.authenticateMobile(
                    apiKey = lastFmApiKey,
                    sharedSecret = lastFmSecret,
                    username = username,
                    password = password
                )
            }
            res.fold(
                onSuccess = { sk ->
                    lastFmSessionKey = sk
                    lastFmEnabled = true
                    lastFmNote = "Signed in to Last.fm."
                },
                onFailure = { err ->
                    lastFmNote = err.message ?: "Last.fm sign-in failed."
                }
            )
        }
    }

    fun signOutLastFm() {
        lastFmSessionKey = ""
        lastFmNote = "Signed out."
    }

    private val listenBrainzEnabledState = mutableStateOf(settings.listenBrainzEnabled)
    var listenBrainzEnabled: Boolean
        get() = listenBrainzEnabledState.value
        set(value) {
            listenBrainzEnabledState.value = value
            settings.listenBrainzEnabled = value
        }

    private val listenBrainzTokenState = mutableStateOf(settings.listenBrainzToken)
    var listenBrainzToken: String
        get() = listenBrainzTokenState.value
        set(value) {
            listenBrainzTokenState.value = value
            settings.listenBrainzToken = value
        }

    private var activeScrobble: com.exo.musicplayer.data.scrobble.ScrobbleTrack? = null

    private fun openListenEvent(track: DesktopTrack) {
        val open = OpenPlay(track.file.absolutePath)
        openPlay = open
        val group = weather?.condition?.name
        scope.launch { open.rowId.complete(io { store.startPlay(open.path, group) }) }

        val scrobble = com.exo.musicplayer.data.scrobble.ScrobbleTrack(
            title = track.title,
            artist = track.displayArtist,
            album = track.album,
            durationMs = track.durationMs
        )
        activeScrobble = scrobble
        if (lastFmEnabled && lastFmSessionKey.isNotBlank() && lastFmSecret.isNotBlank()) {
            val key = lastFmApiKey; val sec = lastFmSecret; val sk = lastFmSessionKey
            scope.launch { io { com.exo.musicplayer.data.scrobble.LastFmClient.updateNowPlaying(key, sec, sk, scrobble) } }
        }
        if (listenBrainzEnabled && listenBrainzToken.isNotBlank()) {
            val tok = listenBrainzToken
            scope.launch { io { com.exo.musicplayer.data.scrobble.ListenBrainzClient.updateNowPlaying(tok, scrobble) } }
        }
    }

    /**
     * Writes how much of the outgoing track was actually heard.
     *
     * [listenedMs] is given when the engine has already moved on and the
     * position on screen belongs to the next song rather than to this one.
     */
    fun closeListenEvent(listenedMs: Long? = null) {
        val open = openPlay ?: return
        openPlay = null
        val finishedScrobble = activeScrobble
        activeScrobble = null
        val listened = listenedMs ?: engine.status.value.positionMs
        if (finishedScrobble != null && com.exo.musicplayer.data.scrobble.ScrobbleRules.qualifies(listened, finishedScrobble.durationMs)) {
            if (lastFmEnabled && lastFmSessionKey.isNotBlank() && lastFmSecret.isNotBlank()) {
                val key = lastFmApiKey; val sec = lastFmSecret; val sk = lastFmSessionKey
                scope.launch { io { com.exo.musicplayer.data.scrobble.LastFmClient.scrobble(key, sec, sk, finishedScrobble) } }
            }
            if (listenBrainzEnabled && listenBrainzToken.isNotBlank()) {
                val tok = listenBrainzToken
                scope.launch { io { com.exo.musicplayer.data.scrobble.ListenBrainzClient.scrobble(tok, finishedScrobble) } }
            }
        }
        scope.launch {
            val id = open.rowId.await()
            if (id < 0) return@launch
            io { store.updateListened(id, listened) }
            if (listened >= DesktopStore.QUALIFYING_MS) {
                refreshAggregates()
                refreshRecentlyPlayed()
            }
        }
    }

    // ---- Lyrics -------------------------------------------------------------

    var lyricsPlain by mutableStateOf<String?>(null)
        private set
    var lyricsSynced by mutableStateOf<String?>(null)
        private set
    var lyricsSource by mutableStateOf<String?>(null)
        private set
    var lyricsLoading by mutableStateOf(false)
        private set
    var lyricsNote by mutableStateOf<String?>(null)
        private set

    // Timing and translation, after Riff (github.com/rootscripts/riff, MIT).

    /** Each song's lyrics offset, by a hash of its path; only songs that have one are written. */
    private val lyricsOffsets = java.util.prefs.Preferences.userRoot().node("com/exo/musicplayer/lyrics-offsets")

    /** Each song's synced-lyrics speed multiplier, by path hash; only non-default songs are stored. */
    private val lyricsSpeeds = java.util.prefs.Preferences.userRoot().node("com/exo/musicplayer/lyrics-speeds")

    private fun offsetKey(track: DesktopTrack): String =
        java.security.MessageDigest.getInstance("SHA-1")
            .digest(track.file.absolutePath.lowercase().toByteArray())
            .joinToString("") { "%02x".format(it) }

    /** How far this song's lyrics are moved; positive shows each line sooner. */
    var lyricsOffsetMs by mutableStateOf(0L)
        private set

    /** Speed multiplier for timestamped lyrics (e.g. >1.0x for sped-up audio). */
    var lyricsSpeed by mutableStateOf(LrcParser.DEFAULT_SPEED)
        private set

    /** A translation, one line per line of the lyrics, or null when none is showing. */
    var lyricsTranslation by mutableStateOf<List<String>?>(null)
        private set
    var lyricsTranslating by mutableStateOf(false)
        private set
    var lyricsTranslationNote by mutableStateOf<String?>(null)
        private set

    /** Whether the fullscreen lyrics window is open. */
    var lyricsFullscreen by mutableStateOf(false)

    private val lyricsOwnBackgroundState = mutableStateOf(settings.lyricsOwnBackground)

    /** Fullscreen lyrics over your own background (wallpaper, background effect) instead of the cover. */
    var lyricsOwnBackground: Boolean
        get() = lyricsOwnBackgroundState.value
        set(value) {
            lyricsOwnBackgroundState.value = value
            settings.lyricsOwnBackground = value
        }

    fun nudgeLyrics(deltaMs: Long) {
        val track = engine.status.value.track ?: return
        val offset = (lyricsOffsetMs + deltaMs).coerceIn(-15_000L, 15_000L)
        lyricsOffsetMs = offset
        runCatching {
            if (offset == 0L) lyricsOffsets.remove(offsetKey(track)) else lyricsOffsets.putLong(offsetKey(track), offset)
        }
    }

    fun resetLyricsOffset() = nudgeLyrics(-lyricsOffsetMs)

    fun updateLyricsSpeed(speed: Float, persist: Boolean = true) {
        val track = engine.status.value.track ?: return
        val finalSpeed = LrcParser.roundSpeed(speed)
        lyricsSpeed = finalSpeed
        if (persist) {
            runCatching {
                if (finalSpeed == LrcParser.DEFAULT_SPEED) lyricsSpeeds.remove(offsetKey(track))
                else lyricsSpeeds.putFloat(offsetKey(track), finalSpeed)
            }
        }
    }

    fun nudgeLyricsSpeed(delta: Float) = updateLyricsSpeed(lyricsSpeed + delta, persist = true)

    fun resetLyricsSpeed() = updateLyricsSpeed(LrcParser.DEFAULT_SPEED, persist = true)

    /** Translations fetched before, so a song translated once shows it again without asking Google. */
    private val savedTranslations = SavedTranslations(File(AppDirs.root, "translations"))

    /** The lyrics showing, line by line: the timed ones where there are, else the plain. */
    private fun lyricLines(): List<String>? =
        lyricsSynced?.let { LrcParser.parse(it).map { line -> line.text } }?.takeIf { it.isNotEmpty() }
            ?: lyricsPlain?.lines()

    /**
     * Translates the lyrics into the computer's language, or hides the
     * translation if one is showing. A translation is saved once fetched, and
     * remembers whether it was left showing: one left on comes back with the
     * song, one hidden stays hidden.
     */
    fun translateLyrics() {
        val language = LyricsTranslator.deviceLanguage()
        if (lyricsTranslation != null) {
            lyricsTranslation = null
            lyricsTranslationNote = null
            lyricLines()?.let { lines -> scope.launch { io { savedTranslations.setShown(lines, language, false) } } }
            return
        }
        val track = engine.status.value.track ?: return
        val lines = lyricLines() ?: return
        if (lyricsTranslating) return
        lyricsTranslating = true
        scope.launch {
            val saved = io { savedTranslations.get(lines, language) }
            val result = saved?.let { LyricsTranslator.Translation(it.lines, it.from) } ?: LyricsTranslator.translate(lines)
            lyricsTranslating = false
            if (engine.status.value.track?.file != track.file) return@launch
            val already = result != null && result.lines.all { it.isBlank() }
            if (result != null) io { savedTranslations.put(lines, language, result, shown = !already) }
            when {
                result == null -> lyricsTranslationNote = "Google Translate couldn't be reached, or is turning this network away for now. Try again in a while."
                already -> lyricsTranslationNote =
                    "These lyrics are already in ${LyricsTranslator.languageName(language) ?: "your language"}."
                else -> showTranslation(result, language)
            }
        }
    }

    private fun showTranslation(result: LyricsTranslator.Translation, language: String) {
        val into = LyricsTranslator.languageName(language) ?: "your language"
        lyricsTranslation = result.lines
        lyricsTranslationNote = LyricsTranslator.languageName(result.from)
            ?.let { "Translated from $it into $into" } ?: "Translated into $into"
    }

    /** A saved translation that was left showing comes back with its lyrics, without a fetch. */
    private fun restoreTranslation(track: DesktopTrack) {
        val lines = lyricLines() ?: return
        val language = LyricsTranslator.deviceLanguage()
        scope.launch {
            val saved = io { savedTranslations.get(lines, language) } ?: return@launch
            // Still this song, still these lyrics, and nothing shown in the meantime.
            if (!saved.shown || engine.status.value.track?.file != track.file) return@launch
            if (lyricsTranslation != null || lyricLines() != lines) return@launch
            showTranslation(LyricsTranslator.Translation(saved.lines, saved.from), language)
        }
    }

    /** Providers already shown or tried for the current track so "Try another source" skips them. */
    private var triedLyricsTrackPath: String? = null
    private var triedLyricsSources by mutableStateOf<Set<String>>(emptySet())
    private var lyricsLookupJob: Job? = null

    /** True when another enabled lyrics provider is available to try for the current track. */
    val canTryAnotherLyricsSource: Boolean
        get() {
            val current = lyricsSource?.takeIf { it in lyricsChain.labels } ?: return false
            val excluded = triedLyricsSources + current
            return lyricsChain.labels.any { lyricsProviderActive(it) && it !in excluded }
        }

    private fun loadLyricsFor(track: DesktopTrack) {
        lyricsLookupJob?.cancel()
        lyricsLookupJob = null
        lyricsLoading = false
        triedLyricsTrackPath = track.file.absolutePath
        triedLyricsSources = emptySet()
        lyricsPlain = null
        lyricsSynced = null
        lyricsSource = null
        lyricsNote = null
        lyricsTranslation = null
        lyricsTranslationNote = null
        lyricsOffsetMs = runCatching { lyricsOffsets.getLong(offsetKey(track), 0L) }.getOrDefault(0L)
        lyricsSpeed = runCatching {
            LrcParser.clampSpeed(lyricsSpeeds.getFloat(offsetKey(track), LrcParser.DEFAULT_SPEED))
        }.getOrDefault(LrcParser.DEFAULT_SPEED)
        scope.launch {
            val stored = io { store.lyricsFor(track.file.absolutePath) }
            if (stored != null && engine.status.value.track?.file == track.file) {
                lyricsPlain = stored.plain?.let(::tidyLyrics)
                lyricsSynced = stored.synced
                lyricsSource = stored.source
                restoreTranslation(track)
            }
        }
    }

    private val lyricsTermState = mutableStateOf(LyricsTerm.of(settings.lyricsTerm))

    /** Which words go to the lyrics services when a song is looked up. */
    var lyricsTerm: LyricsTerm
        get() = lyricsTermState.value
        set(value) {
            lyricsTermState.value = value
            settings.lyricsTerm = value.name
        }

    private val lyricsCustomState = mutableStateOf(settings.lyricsTermCustom)

    /** The pattern used when [lyricsTerm] is CUSTOM: {artist}, {title}, {album}, {file}. */
    var lyricsTermCustom: String
        get() = lyricsCustomState.value
        set(value) {
            lyricsCustomState.value = value
            settings.lyricsTermCustom = value
        }

    /**
     * The title and artist to search for, which are not always the tagged ones.
     *
     * Downloaded files carry titles like "Song (Official Music Video) [HD]",
     * and no lyrics service has heard of that song. Which cleanup helps depends
     * on where a library came from, so it is a setting rather than a guess.
     */
    internal fun lyricsQueryFor(track: DesktopTrack): Pair<String, String?> =
        lyricsTerm.query(track.artist, track.title, track.album, track.file.nameWithoutExtension, lyricsTermCustom)

    fun fetchLyrics(track: DesktopTrack) {
        val (title, artist) = lyricsQueryFor(track)
        triedLyricsTrackPath = track.file.absolutePath
        triedLyricsSources = emptySet()
        runLyricsLookup(track, title, artist, album = track.album, exclude = emptySet(), keepExistingOnMiss = false)
    }

    /**
     * Skips the current (and any previously tried) lyrics provider for [track]
     * and asks the remaining enabled services. Keeps the current lyrics intact
     * if no other provider has a match.
     */
    fun tryAnotherLyricsSource(track: DesktopTrack) {
        val path = track.file.absolutePath
        if (triedLyricsTrackPath != path) {
            triedLyricsTrackPath = path
            triedLyricsSources = emptySet()
        }
        val current = lyricsSource?.takeIf { it in lyricsChain.labels }
        val excluded = if (current != null) triedLyricsSources + current else triedLyricsSources
        triedLyricsSources = excluded
        val (title, artist) = lyricsQueryFor(track)
        runLyricsLookup(track, title, artist, album = track.album, exclude = excluded, keepExistingOnMiss = true)
    }

    /**
     * Searches lyrics using a user-supplied [title] and optional [artist] without
     * modifying the audio file's tags, then saves any match to the lyrics cache.
     */
    fun searchLyricsCustom(track: DesktopTrack, title: String, artist: String?) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        val cleanArtist = artist?.trim()?.takeIf { it.isNotEmpty() }
        triedLyricsTrackPath = track.file.absolutePath
        triedLyricsSources = emptySet()
        runLyricsLookup(track, cleanTitle, cleanArtist, album = null, exclude = emptySet(), keepExistingOnMiss = true)
    }

    private fun runLyricsLookup(
        track: DesktopTrack,
        title: String,
        artist: String?,
        album: String?,
        exclude: Set<String>,
        keepExistingOnMiss: Boolean
    ) {
        lyricsLookupJob?.cancel()
        lyricsLoading = true
        lyricsNote = null
        var jobRef: Job? = null
        val launched = scope.launch {
            try {
                val (result, provider) = lyricsChain.fetch(
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = track.durationMs,
                    excludeProviders = exclude
                )
                val stillCurrent = engine.status.value.track?.file == track.file
                when (result) {
                    is LyricsFetch.Found -> {
                        io {
                            store.saveLyrics(
                                track.file.absolutePath,
                                result.plain,
                                result.synced,
                                provider ?: "unknown"
                            )
                        }
                        if (stillCurrent) {
                            lyricsPlain = result.plain
                            lyricsSynced = result.synced
                            lyricsSource = provider
                            if (provider != null) triedLyricsSources = triedLyricsSources + provider
                            lyricsTranslation = null
                            lyricsTranslationNote = null
                            restoreTranslation(track)
                        }
                    }
                    LyricsFetch.Instrumental -> if (stillCurrent) {
                        lyricsNote = if (keepExistingOnMiss) {
                            "Other services reported this as instrumental — kept what you had."
                        } else {
                            "Every service reports this as an instrumental."
                        }
                    }
                    is LyricsFetch.Error -> if (stillCurrent) lyricsNote = result.message
                    LyricsFetch.NotFound -> if (stillCurrent) {
                        lyricsNote = if (keepExistingOnMiss && exclude.isNotEmpty()) {
                            "No other lyrics service had a match — kept what you had."
                        } else if (keepExistingOnMiss) {
                            "No lyrics found for \"$title\"."
                        } else {
                            "None of the lyrics services had lyrics for this. You can paste them in or search under another name."
                        }
                    }
                }
                // Only an answer counts as checked; a failed lookup would otherwise hide
                // the song from every later Lyrics run.
                if (result !is LyricsFetch.Error && exclude.isEmpty()) {
                    io { store.mark(track.file.absolutePath, "lyricsCheckedAt") }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (engine.status.value.track?.file == track.file) {
                    lyricsNote = "Lyrics lookup failed: ${failure.message ?: failure.javaClass.simpleName}"
                }
            } finally {
                if (lyricsLookupJob === jobRef) {
                    lyricsLoading = false
                    lyricsLookupJob = null
                }
            }
        }
        jobRef = launched
        lyricsLookupJob = launched
    }

    fun saveManualLyrics(track: DesktopTrack, text: String) {
        val trimmed = text.trim()
        scope.launch {
            if (trimmed.isEmpty()) {
                io { store.deleteLyrics(track.file.absolutePath) }
                lyricsPlain = null
                lyricsSynced = null
                lyricsSource = null
            } else {
                // A pasted LRC is kept as synced so it still highlights in time.
                val looksTimed = Regex("""\[\d{1,3}:\d{1,2}""").containsMatchIn(trimmed)
                val plain = if (looksTimed) {
                    trimmed.lineSequence()
                        .map { it.replace(Regex("""\[[^]]*]"""), "").trim() }
                        .filter { it.isNotEmpty() }
                        .joinToString("\n")
                } else {
                    trimmed
                }
                io {
                    store.saveLyrics(
                        track.file.absolutePath,
                        plain,
                        if (looksTimed) trimmed else null,
                        "Added by hand"
                    )
                    store.mark(track.file.absolutePath, "lyricsCheckedAt")
                }
                lyricsPlain = plain
                lyricsSynced = if (looksTimed) trimmed else null
                lyricsSource = "Added by hand"
            }
            // Other lyrics, so the translation shown was of the old ones.
            lyricsTranslation = null
            lyricsTranslationNote = null
            if (trimmed.isNotEmpty()) restoreTranslation(track)
            lyricsNote = null
        }
    }

    // ---- Identify -----------------------------------------------------------

    private val identifyTabs = IdentifyMode.entries.associateWith { IdentifyTab() }

    /** The tab [mode] keeps; the open one by default. */
    fun identifyTab(mode: IdentifyMode = identifyMode): IdentifyTab = identifyTabs.getValue(mode)

    /** The open tab's box. */
    var identifyQuery: String
        get() = identifyTab().query
        set(value) {
            identifyTab().query = value
        }
    val identifyResults: List<MusicMatch> get() = identifyTab().results
    val identifyBusy: Boolean get() = identifyTab().busy
    val identifyStatus: String? get() = identifyTab().status

    var identifyTarget by mutableStateOf<DesktopTrack?>(null)
    var identifyMode by mutableStateOf(IdentifyMode.NAME)

    /** Artist and title asked for separately, so each can be scored on its own field. */
    var identifyArtist by mutableStateOf("")
    var identifyTitle by mutableStateOf("")

    /**
     * The tab bar's switch: clears the tab being left, then opens [to].
     *
     * Only the tab bar calls this. The buttons that carry text from one tab to
     * another set [identifyMode] directly, because there the text has to
     * survive the move.
     */
    fun switchIdentifyTab(to: IdentifyMode) {
        if (to == identifyMode) return
        clearLeftIdentifyTab(identifyMode, identifyTabs) { left ->
            when (left) {
                IdentifyMode.NAME -> {
                    identifyArtist = ""
                    identifyTitle = ""
                }
                IdentifyMode.YOUTUBE -> resetYouTubeTab()
                else -> Unit
            }
        }
        identifyMode = to
    }

    // ---- YouTube search -----------------------------------------------------
    //
    // A separate list from identifyResults, because a YouTube hit is a
    // different kind of thing: a video with a channel, a view count and an
    // upload date, not a catalogue's claim about what a song is. Merging them
    // would mean deciding that an uploader is an artist, which is how wrong
    // metadata ends up written into tags.
    //
    // Piped is asked first because it answers in well under a second and
    // carries the upload date; the bundled yt-dlp answers in about three and
    // always works. Whichever replies first wins - see YouTubeSearch.

    private val youtubeBackend = DesktopYouTubeBackend()

    private val youtube = YouTubeSearch(
        listOf(PipedYouTubeBackend(), youtubeBackend)
    )

    /**
     * Resolves song names to links for the downloader. yt-dlp is never handed a
     * search: see YouTubeLinkFinder for what "first result" turned out to mean.
     */
    private val linkFinder = YouTubeLinkFinder(youtube)

    // Previews play at the gain the engine is already at (slider, mute, duck and
    // sleep fade included), read from the same place, so they can't be louder
    // than the song would be at this setting.
    val preview = PreviewPlayer(
        ffmpegPath = { ToolPaths.ffmpeg },
        volume = { engine.effects.volume },
    )

    var youtubeResults by mutableStateOf<List<YouTubeVideo>>(emptyList())
        private set
    var youtubeBusy by mutableStateOf(false)
        private set
    var youtubeStatus by mutableStateOf<String?>(null)
        private set

    /**
     * Bumped whenever the YouTube tab is cleared, the same job
     * [IdentifyTab.generation] does for the other tabs: a search that was
     * started before the clear finds the number changed and drops its answer.
     */
    private var youtubeGeneration = 0

    /** Empties the YouTube tab (box, results, status, busy bar). The preview card is left alone. */
    private fun resetYouTubeTab() {
        youtubeGeneration++
        youtubeQuery = ""
        youtubeResults = emptyList()
        youtubeStatus = null
        youtubeBusy = false
    }

    fun searchYouTube(text: String = youtubeQuery) {
        val query = text.trim()
        if (query.isBlank() || youtubeBusy) return

        youtubeBusy = true
        youtubeStatus = "Searching YouTube…"
        val generation = youtubeGeneration
        scope.launch {
            val result = youtube.search(query, limit = 25)
            if (generation != youtubeGeneration) return@launch
            youtubeResults = result.videos
            // The first few are read now, while the list is being looked at, so a
            // preview starts at once instead of waiting for yt-dlp (several seconds).
            if (tools.ready) YouTubeAhead.lookAhead(result.videos.take(SEARCH_AHEAD).map { it.id }, downloadQuality)
            youtubeStatus = when {
                result.videos.isEmpty() ->
                    "Nothing came back. yt-dlp may need updating — one click in " +
                        "the Download tab."
                result.skipped.isEmpty() ->
                    "${result.videos.size} results via ${result.via}"
                else ->
                    // Named rather than hidden: a slow search is worth
                    // explaining, and a dead Piped is the usual reason.
                    "${result.videos.size} results via ${result.via} — " +
                        "${result.skipped.joinToString(", ")} did not answer"
            }
            youtubeBusy = false
        }
    }

    var youtubeQuery by mutableStateOf("")

    /** Plays a result without downloading it. Tapping the same row stops it. */
    fun previewYouTube(video: YouTubeVideo) {
        // The main player keeps its place; two things playing at once is never
        // what a preview tap meant.
        if (engine.status.value.playing) engine.togglePlay()
        preview.toggle(
            video.id,
            PreviewLabel(video.title, video.channel, video.thumbnail(YouTubeVideo.ThumbSize.SMALL)),
            retry = ::readAgain
        ) { id -> YouTubeAhead.audioUrl(id, downloadQuality) }
    }

    /**
     * A kept address that played nothing is read afresh: YouTube may have
     * stopped answering it, or the connection now comes from elsewhere. One
     * read moments ago is left be; reading it again wouldn't change anything.
     */
    private suspend fun readAgain(id: String): String? =
        if (YouTubeAhead.forgetIfOlder(id, READ_AGAIN_AFTER_MS)) YouTubeAhead.audioUrl(id, downloadQuality) else null

    fun stopPreview() = preview.stop()

    // ---- Streaming, after Riff (github.com/rootscripts/riff, MIT) ------------
    //
    // Songs played online one after another, through the preview player and
    // its small player: nothing joins the library, the queue or the counts.

    /** The list being streamed, or null. */
    var streamQueue by mutableStateOf<StreamQueue?>(null)
        private set

    private val streamResolver by lazy {
        StreamResolver({ page ->
            // A YouTube video is read once for everything (YouTubeAhead); SoundCloud and the rest as before.
            YouTubeAhead.videoId(page)?.let { YouTubeAhead.audioUrl(it, downloadQuality) }
                ?: youtubeBackend.audioUrl(page, downloadQuality)
        }, linkFinder)
    }

    /** Songs in a row that wouldn't play; past a few, the list stops rather than asking YouTube for every one. */
    private var streamFailures = 0

    fun stream(queue: StreamQueue) {
        if (queue.items.isEmpty()) return
        if (!tools.ready) {
            toolNote = "Install yt-dlp first; it finds what to stream."
            return
        }
        streamFailures = 0
        playStreamAt(queue, queue.index)
    }

    fun streamNext() {
        val queue = streamQueue ?: return
        if (queue.hasNext) playStreamAt(queue, queue.index + 1)
    }

    fun streamPrevious() {
        val queue = streamQueue ?: return
        if (queue.hasPrevious) playStreamAt(queue, queue.index - 1)
    }

    /** Downloads the song being streamed, to keep it. */
    fun keepStreamed() {
        val item = streamQueue?.current ?: return
        item.link?.let { downloader.queueDownload(it, song = null) } ?: downloadSong(item.artist.orEmpty(), item.title, item.durationMs)
    }

    private fun playStreamAt(queue: StreamQueue, at: Int) {
        val moved = queue.copy(index = at)
        streamQueue = moved
        // One thing playing at a time.
        if (engine.status.value.playing) engine.togglePlay()
        val item = moved.items[at]
        preview.toggle(moved.key(at), moved.label(at), retry = { _ -> streamAgain(item) }) { streamResolver.resolve(item) }
        // The next one is looked up meanwhile, so it starts as soon as this ends.
        moved.items.getOrNull(at + 1)?.let { next -> scope.launch { runCatching { streamResolver.resolve(next) } } }
    }

    init {
        // On to the next song when one ends; gone when something else is
        // previewed or the small player is closed.
        scope.launch {
            preview.state.collect { state ->
                val queue = streamQueue ?: return@collect
                when {
                    !queue.owns(state.videoId) -> streamQueue = null
                    state.videoId != queue.key() -> Unit
                    state.ended && queue.hasNext -> {
                        streamFailures = 0
                        playStreamAt(queue, queue.index + 1)
                    }
                    state.playing -> streamFailures = 0
                    state.error != null && queue.hasNext && ++streamFailures < STREAM_FAILURES_TO_STOP -> {
                        delay(1_500)
                        if (streamQueue?.key() == state.videoId) playStreamAt(queue, queue.index + 1)
                    }
                }
            }
        }
    }

    /** A streamed YouTube song whose kept address played nothing, read afresh; see [readAgain]. */
    private suspend fun streamAgain(item: StreamItem): String? {
        val id = item.link?.let(YouTubeAhead::videoId) ?: return null
        return readAgain(id)
    }

    /** Streams a list read from a link, in its own order. */
    fun streamImport() {
        val playlist = linkPlaylist ?: return
        stream(StreamQueue.ofPlaylist(playlist))
    }

    /** The list behind the import under review, when it came from a link. */
    private var linkPlaylist: ParsedPlaylist? = null

    // ---- Trimming, after Riff (github.com/rootscripts/riff, MIT) -------------

    /** The song open in the trimmer, or null. */
    var trimming by mutableStateOf<DesktopTrack?>(null)

    /** The preview key for a cut of [track], so the trimmer knows its own preview. */
    fun trimKey(track: DesktopTrack): String = "trim:" + track.file.absolutePath

    /** Plays [startMs] to [endMs] of [track] in the small player, without touching the queue. */
    fun previewTrim(track: DesktopTrack, startMs: Long, endMs: Long) {
        if (engine.status.value.playing) engine.togglePlay()
        // A new key for every stretch, so asking for another one starts it rather than stopping this.
        preview.toggle(
            "${trimKey(track)}#$startMs-$endMs",
            PreviewLabel("Trim: ${track.title}", track.displayArtist),
            clip = startMs..endMs
        ) { track.file.absolutePath }
    }

    /** Plays one or two kept stretches (e.g. a cut-out splice or join preview) cleanly. */
    fun previewTrimSegments(track: DesktopTrack, segments: List<LongRange>, tag: String = "seg") {
        val clean = segments.filter { it.last > it.first }
        if (clean.isEmpty()) return
        if (clean.size == 1) {
            previewTrim(track, clean[0].first, clean[0].last)
            return
        }
        if (engine.status.value.playing) engine.togglePlay()
        val sig = clean.joinToString(",") { "${it.first}-${it.last}" }
        preview.toggle(
            "${trimKey(track)}#$tag-$sig",
            PreviewLabel("Trim: ${track.title}", track.displayArtist),
            clips = clean
        ) { track.file.absolutePath }
    }

    /**
     * Saves the trimmed [track] as a new song beside it, and adds it to the library.
     * Supports both keeping `[startMs..endMs]` and cutting `[startMs..endMs]` out of the song.
     */
    suspend fun saveTrim(
        track: DesktopTrack,
        startMs: Long,
        endMs: Long,
        withEffects: Boolean = false,
        mode: com.exo.musicplayer.data.audio.TrimMode = com.exo.musicplayer.data.audio.TrimMode.KEEP,
        lengthMs: Long = track.durationMs
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val ffmpeg = ToolPaths.ffmpeg
            check(ffmpeg.isFile) { "ffmpeg is missing, and it does the cutting. The Download page can fetch it." }
            // Beside the original, unless that folder can't be written to.
            val dir = track.file.parentFile?.takeIf { it.canWrite() } ?: File(settings.downloadDir).apply { mkdirs() }
            val effectiveLen = maxOf(lengthMs, track.durationMs)
            val kept = Trim.keptRanges(effectiveLen, startMs, endMs, mode)
            check(kept.isNotEmpty()) { "Nothing left to save." }
            val effects = fx
            val activeStemMix = stemMix
            val hasEffects = !effects.isDefault || !activeStemMix.isUnity
            if (withEffects && hasEffects) {
                val activeMode = stemEngineMode
                val stemsForTrack = currentTrackAiStems?.takeIf {
                    it.trackPath == track.file.absolutePath && it.allExist
                } ?: aiSeparator.cachedStems(track.file, activeMode)
                    ?: if (activeMode != StemEngineMode.STEMGEN_RT_LIVE) aiSeparator.cachedStems(track.file, null) else null
                return@runCatching saveTrimWithEffects(track, kept, effects, activeStemMix, stemsForTrack, ffmpeg, dir)
            }
            val args = if (kept.size == 1) {
                val out = File(dir, Trim.outputName(track.file.name) { File(dir, it).exists() })
                out to (listOf(ffmpeg.absolutePath) +
                    Trim.ffmpegArgs(track.file.absolutePath, out.absolutePath, kept[0].first, kept[0].last, Trim.title(track.title)))
            } else {
                val ext = EffectTrim.extension(track.file)
                val baseName = "${track.file.nameWithoutExtension}.$ext"
                val out = File(dir, Trim.outputName(baseName) { File(dir, it).exists() })
                out to (listOf(ffmpeg.absolutePath) +
                    Trim.removeSectionFfmpegArgs(
                        input = track.file.absolutePath,
                        output = out.absolutePath,
                        startMs = startMs,
                        endMs = endMs,
                        title = Trim.title(track.title),
                        lengthMs = effectiveLen
                    ))
            }
            val (out, cmd) = args
            val process = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val log = process.inputStream.bufferedReader().readText()
            val code = process.waitFor()
            if (code != 0 || !out.isFile || out.length() == 0L) {
                out.delete()
                error(log.lines().lastOrNull { it.isNotBlank() } ?: "ffmpeg stopped with code $code.")
            }
            addToLibrary(listOf(out))
            out
        }
    }

    private fun saveTrimWithEffects(
        track: DesktopTrack,
        segments: List<LongRange>,
        effects: DesktopFxState,
        activeStemMix: StemMixState,
        aiStems: StemFiles?,
        ffmpeg: File,
        dir: File
    ): File {
        val label = EffectTrim.describe(effects, activeStemMix)
        val ext = EffectTrim.extension(track.file)
        val stem = track.file.nameWithoutExtension
        var out = File(dir, "$stem ($label).$ext")
        var n = 2
        while (out.exists()) out = File(dir, "$stem ($label ${n++}).$ext")
        val process = ProcessBuilder(listOf(ffmpeg.absolutePath) + EffectTrim.ffmpegArgs(track.file, out, "${track.title} ($label)"))
            .redirectErrorStream(true).start()
        // Read as it comes, so ffmpeg never stalls on a full pipe while being fed.
        val log = StringBuilder()
        val reader = kotlin.concurrent.thread(isDaemon = true) { log.append(process.inputStream.bufferedReader().readText()) }
        val liveModel = if (stemSplitterEnabled && stemEngineMode == StemEngineMode.STEMGEN_RT_LIVE) {
            aiSeparator.onnx.findModelFile(OnnxStemModel.STEMGEN_RT)
        } else null
        val fed = runCatching {
            process.outputStream.buffered().use {
                EffectTrim.render(track.file, segments, effects, it, activeStemMix, aiStems, liveModel)
            }
        }
        val code = process.waitFor()
        reader.join(2_000)
        if (fed.isFailure || code != 0 || !out.isFile || out.length() == 0L) {
            out.delete()
            error(fed.exceptionOrNull()?.message ?: log.lines().lastOrNull { it.isNotBlank() } ?: "ffmpeg stopped with code $code.")
        }
        addToLibrary(listOf(out))
        return out
    }

    /** Hands the video to the existing downloader, in the chosen format at the set quality. */
    fun downloadYouTube(video: YouTubeVideo) {
        startDownload(video.watchUrl)
    }

    fun clearYouTube() {
        youtubeResults = emptyList()
        youtubeStatus = null
        preview.stop()
    }

    // ---- Discover ------------------------------------------------------------
    //
    // The browsing is shared with the phone (DiscoverBrowser). What is here is
    // what the desktop adds: its preview player, its downloader, and which
    // download each song turned into, so a row can show how its own is going.

    private val discovery = Discovery(File(AppDirs.root, "discover"))

    private val discoverSafeguardState = mutableStateOf(settings.discoverArtistSafeguard)
    private val discoverHiddenState = mutableStateOf(settings.discoverHiddenArtists)

    var discoverArtistSafeguard: Boolean
        get() = discoverSafeguardState.value
        set(value) {
            discoverSafeguardState.value = value
            settings.discoverArtistSafeguard = value
            discover.setSafeguard(value, discoverHiddenState.value)
        }

    var discoverHiddenArtists: Set<String>
        get() = discoverHiddenState.value
        private set(value) {
            discoverHiddenState.value = value
            settings.discoverHiddenArtists = value
        }

    fun hideDiscoverArtist(artistId: Long?, artistName: String) {
        val key = Discovery.hiddenKey(artistId, artistName)
        val updated = discoverHiddenState.value + key
        discoverHiddenArtists = updated
        discover.hideArtistFromFresh(artistId, artistName)
        discover.setSafeguard(discoverSafeguardState.value, updated)
    }

    fun clearHiddenDiscoverArtists() {
        discoverHiddenArtists = emptySet()
        discover.setSafeguard(discoverSafeguardState.value, emptySet())
    }

    val discover = DiscoverBrowser(scope, discovery).also {
        it.setSafeguard(discoverSafeguardState.value, discoverHiddenState.value)
    }

    /**
     * Discover's "Your YouTube": the songs among what YouTube suggests to the
     * account yt-dlp signs in with. Read when the tab is first opened.
     */
    val forYou = YouTubeForYou(
        scope = scope,
        discovery = discovery,
        signedIn = { YouTubeSignIn.active },
        read = read@{
            if (!tools.ready) return@read null to "Install yt-dlp first; it reads YouTube's home page."
            val (feed, error) = youtubeBackend.homeFeed(YouTubeForYou.LIMIT)
            feed to error?.let { line ->
                if (YouTubeTrouble.refused(line)) YouTubeTrouble.explain(line) else YouTubeSignIn.explain(line, youtubeSignIn)
            }
        },
        readMix = { url ->
            val (playlist, error) = youtubeBackend.playlist(url, limit = YtDlpFlatSearch.MIX_LIMIT)
            playlist?.songs to error?.let(YouTubeTrouble::explain)
        }
    )

    init {
        // Your YouTube's songs are read ahead as soon as they are sorted out, so
        // a preview or a download starts at once; an opened mix's first few too,
        // ahead of the rest, being what was looked at last.
        scope.launch {
            forYou.state.map { state -> state.songs.take(FOR_YOU_AHEAD).map { it.video.id } }
                .distinctUntilChanged()
                .collect { ids -> if (ids.isNotEmpty() && tools.ready) YouTubeAhead.lookAhead(ids, downloadQuality) }
        }
        scope.launch {
            forYou.mixes.map { mixes -> mixes.values.toList().asReversed().flatMap { mix -> mix.songs.take(MIX_AHEAD).map { it.video.id } } }
                .distinctUntilChanged()
                .collect { ids -> if (ids.isNotEmpty() && tools.ready) YouTubeAhead.lookAhead(ids, downloadQuality) }
        }
    }


    /** The download each Discover song was sent to, by the song's Deezer id. */
    private val discoverDownloads = mutableStateMapOf<Long, Long>()

    fun downloadDiscovered(track: DiscoverTrack) {
        downloadSong(track.artist, track.title, track.durationMs)?.let { discoverDownloads[track.id] = it }
    }

    /** How a Discover song's download is going, or null if it was never asked for. */
    fun discoveredDownload(track: DiscoverTrack): DownloadEntry? {
        val id = discoverDownloads[track.id] ?: return null
        return downloads.firstOrNull { it.id == id }
    }

    /**
     * Plays a half-minute clip from Discover: a song's own, or the one an
     * artist or a genre is heard by. Asking for the clip already playing
     * stops it. [label] is what the small player says it is; [found] replaces
     * that once the song has been found, for an artist or a genre.
     */
    fun hear(
        key: String,
        label: PreviewLabel,
        found: () -> PreviewLabel? = { null },
        address: suspend (String) -> String?
    ) {
        if (preview.state.value.videoId != key && engine.status.value.playing) engine.togglePlay()
        preview.toggle(key, label, found, resolve = address)
    }

    /** Opens YouTube search in Identify with [text] already searched for. */
    fun searchYouTubeFor(text: String) {
        preview.stop()
        identifyMode = IdentifyMode.YOUTUBE
        youtubeQuery = text
        searchYouTube(text)
    }

    /** Set when the open tab's last attempt failed only because ffmpeg is missing. */
    val identifyNeedsFfmpeg: Boolean get() = identifyTab().needsFfmpeg

    /**
     * Finds a song from a line of its lyrics.
     *
     * The reverse of the lyrics chain, and a genuinely different index: Genius
     * and NetEase both search lyric text, where the seven catalogues only match
     * titles and artists and would return nothing at all for a remembered line.
     */
    fun searchByLyrics(text: String = identifyTab(IdentifyMode.LYRICS).query) {
        if (text.isBlank()) return
        val tab = identifyTab(IdentifyMode.LYRICS)
        tab.busy = true
        tab.needsFfmpeg = false
        tab.status = "Searching lyrics..."
        val generation = tab.generation
        scope.launch {
            val results = lyricSearch.searchAll(text, limitPer = 8)
            if (!tab.accepts(generation)) return@launch
            tab.results = results
            tab.status = if (results.isEmpty()) {
                "No song matched those words. Try a longer or more distinctive line."
            } else {
                "${results.size} songs contain those words"
            }
            tab.busy = false
        }
    }

    /**
     * Identifies any audio or video file on disk.
     *
     * Video included: ffmpeg pulls twelve seconds of mono out of the middle and
     * the existing fingerprint path takes it from there.
     */
    fun identifyMediaFile(file: File) {
        identifyTarget = null
        val tab = identifyTab()
        tab.busy = true
        tab.needsFfmpeg = false
        tab.status = "Reading ${file.name}..."
        val generation = tab.generation
        scope.launch { fingerprint(file, file.nameWithoutExtension, markPath = null, tab = tab, generation = generation) }
    }

    /**
     * Downloads the audio behind a link and identifies it.
     *
     * The same path a TikTok or Instagram link takes in the download window,
     * stopping at a temporary file rather than the library - yt-dlp handles well
     * over a thousand sites, so this is not limited to the obvious three.
     */
    fun identifyLink(url: String = identifyTab(IdentifyMode.LINK).query) {
        val target = url.trim()
        val tab = identifyTab(IdentifyMode.LINK)
        if (target.isBlank()) return
        if (!tools.ready) {
            tab.status = "yt-dlp is missing from this installation - try reinstalling."
            return
        }
        identifyTarget = null
        tab.busy = true
        tab.needsFfmpeg = false
        tab.status = "Fetching audio from that link..."
        val generation = tab.generation

        scope.launch {
            val staging = io {
                File(AppDirs.tools, "identify-${System.currentTimeMillis()}").apply { mkdirs() }
            }
            try {
                val resolved = io { LinkResolver.resolve(target) }
                if (!tab.accepts(generation)) return@launch
                val fetchTarget = when (resolved) {
                    is ResolvedLink.Direct -> resolved.url
                    is ResolvedLink.Search -> {
                        tab.status = "Finding that track on YouTube..."
                        val outcome = linkFinder.find(YouTubeLinkFinder.Wanted(title = resolved.query))
                        if (!tab.accepts(generation)) return@launch
                        when (val found = outcome) {
                            is YouTubeLinkFinder.Outcome.Found -> found.pick.video.watchUrl
                            is YouTubeLinkFinder.Outcome.NothingSuitable -> {
                                tab.status = found.message
                                tab.busy = false
                                return@launch
                            }
                        }
                    }
                    is ResolvedLink.Unsupported -> {
                        tab.status = resolved.reason
                        tab.busy = false
                        return@launch
                    }
                }

                val result = YtDlp.download(
                    target = fetchTarget,
                    destination = staging,
                    // No conversion: the fingerprinter only needs samples, and
                    // ffmpeg may not be installed.
                    format = null,
                    embedThumbnail = false,
                    wholePlaylist = false,
                    onProgress = { progress ->
                        progress.percent?.takeIf { tab.accepts(generation) }?.let {
                            tab.status = "Fetching audio... ${(it * 100).toInt()}%"
                        }
                    }
                )

                if (!tab.accepts(generation)) return@launch
                val file = result.getOrNull()?.firstOrNull()
                if (file == null) {
                    tab.status = result.exceptionOrNull()?.message
                        ?: "Couldn't get any audio from that link."
                    tab.busy = false
                    return@launch
                }
                fingerprint(file, file.nameWithoutExtension, markPath = null, tab = tab, generation = generation)
            } finally {
                io { staging.deleteRecursively() }
            }
        }
    }

    /**
     * Shared tail of every fingerprint route.
     *
     * [generation] is the tab's number when the work began; if the tab was
     * cleared meanwhile (the user left it), the answer is dropped.
     */
    private suspend fun fingerprint(
        file: File,
        fallbackName: String,
        markPath: String?,
        tab: IdentifyTab,
        generation: Int
    ) {
        val outcome = MediaAudio.sample(file)
        if (!tab.accepts(generation)) return
        when (outcome) {
            SampleOutcome.NeedsFfmpeg -> {
                tab.needsFfmpeg = true
                tab.status = "That format needs ffmpeg - one click in the Download tab."
                tab.busy = false
            }

            is SampleOutcome.Failed -> {
                tab.status = outcome.message
                tab.busy = false
            }

            is SampleOutcome.Ok -> {
                tab.status = "Matching against Shazam..."
                val recognised = shazam.recognize(outcome.samples)
                if (!tab.accepts(generation)) return
                when (val result = recognised) {
                    is RecognitionResult.Found -> {
                        tab.results = result.matches
                        val best = result.matches.firstOrNull()
                        tab.status = "Identified: ${best?.display ?: fallbackName}"
                    }
                    RecognitionResult.NoMatch -> {
                        // Searched by name in this same tab, rather than moving
                        // to Name and writing over what was typed there.
                        tab.status = "No fingerprint match. Searching by name instead..."
                        tab.busy = false
                        markPath?.let { io { store.mark(it, "fingerprintedAt") } }
                        searchCatalogues(fallbackName, tab)
                        return
                    }
                    is RecognitionResult.Error -> tab.status = result.message
                }
                markPath?.let { io { store.mark(it, "fingerprintedAt") } }
                tab.busy = false
            }
        }
    }

    /**
     * Searches on the split artist/title fields.
     *
     * Splitting them is not cosmetic: knowing which half is the performer lets
     * the ranker check each against the field it belongs to, which drops the
     * covers and karaoke versions a single box scores almost as highly as the
     * real recording.
     */
    fun searchByFields() {
        val artist = identifyArtist.trim()
        val title = identifyTitle.trim()
        if (artist.isBlank() && title.isBlank()) return
        val tab = identifyTab(IdentifyMode.NAME)

        tab.busy = true
        tab.needsFfmpeg = false
        tab.status = "Searching seven catalogues..."
        val generation = tab.generation
        scope.launch {
            // Providers take a single string, so the halves are joined for the
            // lookup and separated again only for scoring.
            val combined = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
            val found = catalogue.searchAll(combined, limitPer = 8)
            if (!tab.accepts(generation)) return@launch
            val results = MatchRanker.rankSplit(artist, title, found)
            tab.results = results

            val dropped = found.size - results.size
            val services = results.map { it.provider }.distinct().size
            tab.status = when {
                results.isEmpty() ->
                    "Nothing came back. Try fewer words, or just the artist."
                dropped > 0 ->
                    "${results.size} matches from $services services " +
                        "($dropped unrelated hidden)"
                else ->
                    "${results.size} matches from $services services"
            }
            tab.busy = false
        }
    }

    fun searchCatalogues(text: String = identifyQuery, tab: IdentifyTab = identifyTab()) {
        if (text.isBlank()) return
        tab.busy = true
        tab.needsFfmpeg = false
        tab.status = "Searching seven catalogues…"
        val generation = tab.generation
        scope.launch {
            val found = catalogue.searchAll(text, limitPer = 8)
            if (!tab.accepts(generation)) return@launch
            // Providers each answer loosely and none of them can see the others,
            // so relevance is decided here rather than trusting whatever order
            // they came back in.
            val results = MatchRanker.rank(text, found)
            tab.results = results
            val dropped = found.size - results.size
            tab.status = when {
                results.isEmpty() -> "Nothing came back. Try fewer words, or just the artist."
                dropped > 0 ->
                    "${results.size} matches from " +
                        "${results.map { it.provider }.distinct().size} services " +
                        "($dropped unrelated results hidden)"
                else ->
                    "${results.size} matches from " +
                        "${results.map { it.provider }.distinct().size} services"
            }
            tab.busy = false
        }
    }

    /** Fingerprints a track in the library and asks Shazam what it is. */
    fun identifyFile(track: DesktopTrack) {
        identifyTarget = track
        val tab = identifyTab()
        tab.busy = true
        tab.needsFfmpeg = false
        tab.status = "Fingerprinting ${track.title}..."
        val generation = tab.generation
        scope.launch {
            fingerprint(track.file, track.title, markPath = track.file.absolutePath, tab = tab, generation = generation)
        }
    }

    /** Writes a chosen match onto a track: tags, and art if the match has any. */
    fun applyMatch(track: DesktopTrack, match: MusicMatch) {
        val tab = identifyTab()
        tab.busy = true
        val generation = tab.generation
        scope.launch {
            if (writeTags) {
                io {
                    TagWriter.write(
                        track.file,
                        match.title,
                        match.artist,
                        match.album,
                        match.releaseYear
                    )
                }
            }
            val matchCover = coverOf(match)?.let { Covers.fetchAndStore(track, it, writeTags) } == true
            // The match came with no picture (YouTube results never do), or its
            // link was dead: the same lookup a download gets, so identifying a
            // song from YouTube doesn't leave it coverless. Asked for by hand,
            // so it isn't held back by the setting or an earlier try.
            if (!matchCover) {
                val hint = CoverHint(query = listOfNotNull(match.artist, match.title).joinToString(" "))
                autoCover.ensure(listOf(track.file), hint, force = true)
            }
            io { store.mark(track.file.absolutePath, "identifiedAt") }
            // The tags are written either way; only the word about it is
            // dropped if the tab was left (and cleared) in the meantime.
            if (tab.accepts(generation)) {
                tab.status = "Applied \"${match.display}\" to ${track.file.name}."
                tab.busy = false
            }
            rescan()
        }
    }

    /** Mirrored into Compose state so toggling it redraws the switch. */
    private val writeTagsState = mutableStateOf(settings.writeTagsOnIdentify)
    var writeTags: Boolean
        get() = writeTagsState.value
        set(value) {
            writeTagsState.value = value
            settings.writeTagsOnIdentify = value
        }

    // ---- Editing a track by hand --------------------------------------------

    /** The track whose details are open for editing, if any. */
    var editTarget by mutableStateOf<DesktopTrack?>(null)
    var editNote by mutableStateOf<String?>(null)
        private set

    /**
     * Writes edited details into the file's tags.
     *
     * Manual editing exists because automatic identification is right most of
     * the time and not all of it — a live bootleg, a track nobody has catalogued,
     * a name in a script the services transliterate differently. Fields left
     * blank are cleared rather than ignored, because "remove the wrong album
     * name" has to be expressible.
     */
    fun saveTrackDetails(
        track: DesktopTrack,
        title: String,
        artist: String,
        album: String,
        year: String,
        genre: String
    ) {
        scope.launch {
            val result = io {
                TagWriter.write(
                    file = track.file,
                    title = title.trim().ifBlank { track.file.nameWithoutExtension },
                    artist = artist.trim(),
                    album = album.trim(),
                    year = year.trim().toIntOrNull(),
                    genre = genre.trim(),
                    clearBlanks = true
                )
            }
            editNote = result.fold(
                onSuccess = { "Saved." },
                onFailure = { "Couldn't write those tags: ${it.message}" }
            )
            if (result.isSuccess) {
                editTarget = null
                rescan()
            }
        }
    }

    fun dismissEdit() {
        editTarget = null
        editNote = null
    }

    // ---- Bulk tools ---------------------------------------------------------

    var bulk by mutableStateOf(BulkJob())
        private set
    private var bulkJob: Job? = null


    /** What the last bulk run was asked to do, so a stopped one can be run again in a click. */
    private class LastBulk(
        val kind: BulkKind,
        val names: Boolean,
        val tags: Boolean,
        val overwriteLyrics: Boolean = false
    )
    private var lastBulk: LastBulk? = null

    /** True when the run that just ended was stopped and can be picked up again. */
    val canRunBulkAgain: Boolean get() = bulk.stopped && !bulk.running && lastBulk?.kind?.label == bulk.label

    /**
     * True when the run that just finished left failed songs behind. Failed songs
     * are never marked done, so running again retries exclusively those failures.
     */
    val canRetryBulkFailed: Boolean
        get() = !bulk.running && !bulk.stopped && bulk.failed > 0 && lastBulk?.kind?.label == bulk.label

    /** Picks a stopped run up again: it visits exactly the songs not yet marked as done. */
    fun runBulkAgain(redo: Boolean = false) {
        lastBulk?.let { runBulk(it.kind, redo, it.names, it.tags, it.overwriteLyrics) }
    }

    fun cancelBulk() {
        if (!bulk.running) return
        bulkJob?.cancel()
        bulkJob = null
        // Counted from what was really finished and marked, never from songs in flight.
        bulk = bulk.copy(
            running = false, current = "", stopped = true,
            finishedNote = stoppedNote(bulk.done, bulk.total)
        )
    }

    /**
     * @param redo when false, tracks already processed by this tool are skipped.
     *   Skips are counted and reported rather than silently dropped, so it is
     *   obvious why a run of 400 tracks finished in two seconds.
     */
    /**
     * Runs one of the bulk tools.
     *
     * [names] and [tags] only mean anything to Names & tags, which is the one
     * tool that writes two quite different things at once and is regularly
     * wanted for only one of them.
     */
    fun runBulk(
        kind: BulkKind,
        redo: Boolean,
        names: Boolean = true,
        tags: Boolean = true,
        overwriteLyrics: Boolean = false
    ) {
        if (bulk.running) return
        val column = kind.markColumn
        lastBulk = LastBulk(kind, names, tags, overwriteLyrics)
        // These write names into the files, which the setting says not to do.
        if (!writeTags && kind in WRITES_TAGS) {
            bulk = BulkJob(
                label = kind.label,
                finishedNote = "${kind.label} writes into your files, and \"Write tags and cover art into " +
                    "files\" is off in Settings, so nothing was done."
            )
            return
        }
        if (kind == BulkKind.TAGS && !names && !tags) {
            bulk = BulkJob(label = kind.label, finishedNote = "Pick names, tags or both.")
            return
        }
        bulkJob = scope.launch {
            try {
                runBulkNow(kind, redo, names, tags, column, overwriteLyrics)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                // Left as it was, a run that crashed stayed "running" for good: every
                // later run returned at once and the dialog's buttons stayed greyed out.
                System.err.println("Lucense: ${kind.label} failed: ${failure.stackTraceToString()}")
                bulk = bulk.copy(
                    running = false, current = "", stopped = true,
                    finishedNote = "${kind.label} stopped: ${failure.message ?: failure.javaClass.simpleName}. " +
                        "What it finished is kept; run it again for the rest."
                )
                bulkJob = null
            }
        }
    }

    private suspend fun runBulkNow(
        kind: BulkKind,
        redo: Boolean,
        names: Boolean,
        tags: Boolean,
        column: String?,
        overwriteLyrics: Boolean = false
    ) {
        coroutineScope {
            val effectiveRedo = redo || (kind == BulkKind.LYRICS && overwriteLyrics)
            val already = if (effectiveRedo || column == null) emptySet() else io { store.markedPaths(column) }
            val queue = if (kind == BulkKind.REPAIR) {
                val snapshot = tracks
                val chunkSize = (snapshot.size / LOCAL_WORKERS).coerceAtLeast(32)
                snapshot.chunked(chunkSize).map { chunk ->
                    async(Dispatchers.IO) { chunk.filter { needsRepair(it) } }
                }.awaitAll().flatten()
            } else if (kind == BulkKind.LEVELS) {
                tracks.filter { effectiveRedo || it.file.absolutePath !in levels }
            } else if (kind == BulkKind.FOLDERS) {
                // Only what is actually missing something, unless asked for all.
                tracks.filter {
                    effectiveRedo || it.artist.isNullOrBlank() || it.album.isNullOrBlank() ||
                        it.title == it.file.nameWithoutExtension
                }
            } else {
                bulkQueue(tracks, { it.file.absolutePath }, already, effectiveRedo)
            }
            val skipped = tracks.size - queue.size

            bulk = BulkJob(
                label = kind.label,
                running = true,
                total = queue.size,
                skipped = skipped
            )

            // Identifying decodes audio, so it stays one at a time. Only a song that got
            // an answer is marked (workThroughQueue): a failed lookup is tried again next run.
            // Lyrics pace each service on its own (the chain's ProviderPacer), so more songs
            // go at once and no worker rests between them. Covers and Tags share an in-run
            // memo and artwork byte cache so multi-track albums never re-fetch identical art.
            val memo = LyricsRunMemo()
            val metaMemo = com.exo.musicplayer.data.recognition.MetadataRunMemo()
            val artCache = Covers.ArtworkRunCache()
            val tally = workThrough(
                queue,
                workers = when (kind) {
                    BulkKind.IDENTIFY -> 1
                    BulkKind.LYRICS -> LYRICS_AT_ONCE
                    BulkKind.LEVELS, BulkKind.REPAIR, BulkKind.FOLDERS -> LOCAL_WORKERS
                    else -> SONGS_AT_ONCE
                },
                paceMs = if (kind in ONLINE && kind != BulkKind.LYRICS && kind != BulkKind.IDENTIFY) BULK_PACE_MS else 0L,
                afterEach = { track ->
                    if (column != null) io { store.mark(track.file.absolutePath, column) }
                }
            ) { track ->
                when (kind) {
                    BulkKind.COVERS -> bulkCover(track, metaMemo, artCache)
                    BulkKind.TAGS -> bulkTags(track, names, tags, metaMemo)
                    BulkKind.LYRICS -> bulkLyrics(track, keepStored = !overwriteLyrics, memo = memo)
                    BulkKind.IDENTIFY -> bulkIdentify(track)
                    BulkKind.REPAIR -> bulkRepair(track)
                    BulkKind.LEVELS -> bulkLevel(track)
                    BulkKind.FOLDERS -> bulkFolders(track)
                }
            }

            // Stopped meanwhile: cancelBulk already wrote the note, don't overwrite it.
            ensureActive()
            bulk = bulk.copy(
                running = false,
                done = tally.answered + tally.failed,
                current = "",
                // Gave up early: offer "Run again" for once the connection is back.
                stopped = tally.gaveUp != null,
                finishedNote = bulkNote(kind.words, tally, skipped)
            )
            bulkJob = null
            if (kind == BulkKind.LYRICS && overwriteLyrics) {
                engine.status.value.track?.let { loadLyricsFor(it) }
            }
            // Only tools that rewrite audio files on disk need a library rescan, and only
            // when at least one file actually changed (Covers, Lyrics and Levels don't touch tags).
            if (kind in RESCANS_FILES && tally.updated > 0) rescan()
        }
    }

    /** The run's own loop lives in BulkRun.kt (where it can be tested); this feeds it [bulk]. */
    private suspend fun workThrough(
        queue: List<DesktopTrack>,
        workers: Int,
        paceMs: Long = 0L,
        afterEach: suspend (DesktopTrack) -> Unit = {},
        step: suspend (DesktopTrack) -> BulkOutcome
    ): BulkTally {
        var lastUiUpdateMs = 0L
        return workThroughQueue(
            queue, workers, label = { it.title },
            onProgress = { p ->
                val now = System.currentTimeMillis()
                // Throttle Compose state updates during fast bulk runs so UI thread isn't flooded.
                if (p.done == 0 || p.done >= queue.size || now - lastUiUpdateMs >= 100L) {
                    lastUiUpdateMs = now
                    bulk = bulk.copy(
                        done = p.done, updated = p.updated, alreadyHad = p.alreadyHad,
                        nothing = p.nothing, failed = p.failed, current = p.current
                    )
                }
            },
            afterEach = afterEach,
            paceMs = paceMs,
            step = step
        )
    }

    // ---- Fix: the songs picked out, the parts ticked -------------------------

    /** The songs the Fix dialog is working on. */
    var fixTargets by mutableStateOf<List<DesktopTrack>>(emptyList())
        private set

    fun fixSelection(visible: List<DesktopTrack>) {
        fixTargets = selectedTracks(visible)
    }

    fun dismissFix() {
        fixTargets = emptyList()
    }

    /** Fingerprinting decodes audio, so however many songs are being fixed, one is heard at a time. */
    private val listening = Mutex()

    /**
     * Fetches whichever parts were ticked for [targets] and writes them back.
     *
     * Unlike the bulk tools this never skips a song for having been visited
     * before: picking songs out by hand is the instruction to do them now.
     */
    fun runFix(targets: List<DesktopTrack>, tags: Boolean, genres: Boolean, lyrics: Boolean) {
        if (bulk.running || targets.isEmpty() || !(tags || genres || lyrics)) return
        bulkJob = scope.launch {
            bulk = BulkJob(label = FIX_LABEL, running = true, total = targets.size)
            var tagged = 0
            var genred = 0
            var lyricked = 0
            var heard = 0
            var lyricsUnreached = 0
            val tally = workThrough(targets, SONGS_AT_ONCE) { track ->
                val fixed = fixOne(track, tags, genres, lyrics)
                if (fixed.tags) tagged++
                if (fixed.genre) genred++
                if (fixed.lyrics) lyricked++
                if (fixed.heard) heard++
                if (fixed.lyricsFailed) lyricsUnreached++
                if (fixed.tags || fixed.genre || fixed.lyrics) BulkOutcome.UPDATED else BulkOutcome.NOTHING_FOUND
            }
            val failed = tally.nothing + tally.failed
            val found = buildList {
                if (tags) add("tags for $tagged")
                if (genres) add("genres for $genred")
                if (lyrics) add("lyrics for $lyricked")
            }
            ensureActive()
            bulk = bulk.copy(
                running = false,
                done = targets.size,
                current = "",
                finishedNote = buildString {
                    append("Found ${found.joinToString(", ")} of ${targets.size}.")
                    if (heard > 0) append(" $heard identified by listening.")
                    if (failed > 0) append(" Nothing at all for $failed.")
                    // A lookup that couldn't reach anyone is not "no lyrics": say which it was.
                    if (lyricsUnreached > 0) append(" The lyrics services couldn't be reached for $lyricsUnreached.")
                    if (!writeTags && (tags || genres)) {
                        append(" Tags weren't written: \"Write tags and cover art into files\" is off in Settings.")
                    }
                }
            )
            bulkJob = null
            if (tagged > 0 || genred > 0) rescan()
        }
    }

    private class Fixed(
        val tags: Boolean,
        val genre: Boolean,
        val lyrics: Boolean,
        val heard: Boolean,
        /** The lyrics lookup got no answer (offline, a service down), as opposed to finding none. */
        val lyricsFailed: Boolean = false
    )

    /**
     * One song: who it is, then whichever parts were asked for.
     *
     * By name first when it has a name worth searching for - quick, and the
     * stores know albums and genres. When it hasn't, or the name finds nothing,
     * the song is identified by listening to it, and then looked up under the
     * name that turned out to be its own for the album and genre.
     */
    private suspend fun fixOne(track: DesktopTrack, tags: Boolean, genres: Boolean, lyrics: Boolean): Fixed {
        var details = if (nameWorthSearching(track)) {
            libraryLookup.findDetails(track.artist, track.title, giveUpMs = TAGS_GIVE_UP_MS)
        } else {
            null
        }
        var match: MusicMatch? = null
        if (details == null) {
            match = listening.withLock { listenTo(track) }
            if (match != null && (tags || genres)) {
                details = libraryLookup.findDetails(match.artist, match.title, giveUpMs = TAGS_GIVE_UP_MS)
            }
        }
        val title = details?.title ?: match?.title
        val artist = details?.artist ?: match?.artist
        val album = details?.album ?: match?.album
        val year = details?.year ?: match?.releaseYear
        val genre = details?.genre ?: match?.genre

        val haveTags = tags && (title != null || artist != null || album != null || year != null)
        val haveGenre = genres && genre != null
        // Files are only written where the setting allows it.
        val written = (haveTags || haveGenre) && writeTags && io {
            // The writer leaves a null field alone, so an unticked part is
            // simply a part it isn't offered.
            TagWriter.write(
                file = track.file,
                title = title.takeIf { tags },
                artist = artist.takeIf { tags },
                album = album.takeIf { tags },
                year = year.takeIf { tags },
                genre = genre.takeIf { genres }
            ).isSuccess
        }
        // Looked for under the song's real name whenever one was just found,
        // whether or not that name was wanted in the file.
        val lyricsResult = if (!lyrics) {
            null
        } else {
            try {
                bulkLyrics(track.copy(title = title ?: track.title, artist = artist ?: track.artist), keepStored = false)
            } catch (failure: BulkFailure) {
                BulkOutcome.FAILED
            }
        }
        return Fixed(
            tags = haveTags && written,
            genre = haveGenre && written,
            lyrics = lyricsResult == BulkOutcome.UPDATED,
            heard = match != null,
            lyricsFailed = lyricsResult == BulkOutcome.FAILED
        )
    }

    /**
     * Whether searching by the song's name stands a chance. An artist makes it
     * worth a try. Without one, a title made of nothing but digits and the
     * letters a to f is an id - `9239d7ef-aeb9-45d2-…` - which a search only
     * ever matches by accident, and an accident written into the file is
     * worse than nothing.
     */
    private fun nameWorthSearching(track: DesktopTrack): Boolean {
        if (!track.artist.isNullOrBlank()) return true
        val name = track.title.trim()
        if (name.isEmpty()) return false
        val digits = name.count { it.isDigit() }
        val wordLetters = name.count { it.isLetter() && it.lowercaseChar() !in 'a'..'f' }
        return wordLetters > 0 || digits < 4
    }

    /** The song identified from its own audio, as Identify by sound does it. */
    private suspend fun listenTo(track: DesktopTrack): MusicMatch? {
        // Through MediaAudio rather than the plain sampler, so m4a and video
        // files in the library are covered too.
        val outcome = MediaAudio.sample(track.file, track.durationMs)
        val samples = (outcome as? SampleOutcome.Ok)?.samples ?: return null
        return (shazam.recognize(samples, bulk = true) as? RecognitionResult.Found)?.matches?.firstOrNull()
    }

    /**
     * Whether a file is one of the broken ones: no length, or an MP3 with no
     * Xing header, or an MP4 whose index sits after the audio, or nothing but a
     * "Title   Artist" filename to go on.
     */
    internal fun needsRepair(track: DesktopTrack): Boolean {
        if (track.durationMs <= 0L) return true
        if (lacksHeader(track.file)) return true
        return track.artist.isNullOrBlank() && TelegramName.of(track.file.nameWithoutExtension) != null
    }

    internal fun lacksHeader(file: File): Boolean = runCatching {
        val head = file.inputStream().use { stream -> ByteArray(16 * 1024).also { stream.read(it) } }
        val text = String(head, Charsets.ISO_8859_1)
        when (AudioKind.of(file)) {
            // Without one of these an MP3 carries no statement of its length.
            "mp3" -> !text.contains("Xing") && !text.contains("Info") && !text.contains("VBRI")
            // The index has to come before the audio, or nothing can seek until
            // the whole file has been read.
            "m4a", "mp4", "m4b" -> {
                val moov = text.indexOf("moov")
                val mdat = text.indexOf("mdat")
                moov < 0 || (mdat in 0 until moov)
            }
            else -> false
        }
    }.getOrDefault(false)

    /**
     * Rewrites the container around the audio, which is copied across
     * untouched: an MP3 gains the Xing header that states its length, an MP4
     * gets its index moved to the front. The original is replaced only once the
     * rewrite has finished and is a sensible size.
     */
    internal fun rebuildContainer(file: File): Boolean = runCatching {
        val ffmpeg = ToolPaths.ffmpeg
        if (!ffmpeg.isFile) return false
        val kind = AudioKind.of(file)
        val mp3 = kind == "mp3"
        val format = if (mp3) {
            listOf("-write_xing", "1", "-id3v2_version", "3")
        } else {
            listOf("-movflags", "+faststart")
        }
        // ffmpeg picks the container from the output's name, and a file named
        // for the wrong format would be rewritten into a container its audio
        // can't go in. So when the name is wrong, the right one is stated.
        val muxer = if (kind == file.extension.lowercase()) {
            emptyList()
        } else {
            listOf("-f", if (kind == "m4a") "ipod" else if (kind == "aif") "aiff" else kind)
        }
        val rewritten = File(file.parentFile, file.nameWithoutExtension + ".lucense-fix." + file.extension)
        val process = ProcessBuilder(
            listOf(
                ffmpeg.absolutePath, "-hide_banner", "-loglevel", "error", "-y",
                "-i", file.absolutePath, "-map", "0:a:0", "-c", "copy"
            ) + format + muxer + rewritten.absolutePath
        ).redirectErrorStream(true).start()
        process.inputStream.use { it.readBytes() }
        val finished = process.waitFor(180, TimeUnit.SECONDS)
        val ok = finished && process.exitValue() == 0 && rewritten.isFile &&
            rewritten.length() > file.length() / 2
        if (!ok) {
            rewritten.delete()
            return false
        }
        Files.move(rewritten.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        true
    }.getOrDefault(false)

    private suspend fun bulkLevel(track: DesktopTrack): BulkOutcome {
        val path = track.file.absolutePath
        val reading = io { Loudness.measure(track.file) }
            ?: throw BulkFailure("couldn't be measured (unreadable, too short or silent)")
        io { store.saveLevel(path, reading.dbfs, reading.peak) }
        levels = levels + (path to (reading.dbfs to reading.peak))
        if (engine.status.value.track?.file?.absolutePath == path) {
            engine.trackGain = gainFor(track)
        }
        return BulkOutcome.UPDATED
    }

    private suspend fun bulkRepair(track: DesktopTrack): BulkOutcome {
        val file = track.file
        var mended = false
        var problem: BulkFailure? = null
        if (track.durationMs <= 0L || io { lacksHeader(file) }) {
            when {
                // Without ffmpeg every file fails the same way; saying so beats "nothing to mend".
                !ToolPaths.ffmpeg.isFile -> throw BulkFailure(
                    "couldn't be rebuilt (ffmpeg is missing)",
                    GiveUp("Repair needs ffmpeg, which is missing.", "once it is back")
                )
                io { rebuildContainer(file) } -> mended = true
                else -> problem = BulkFailure("couldn't be rebuilt (ffmpeg refused the file)")
            }
        }
        val named = TelegramName.of(file.nameWithoutExtension)
        // The name goes into the tags only where the setting allows writing them.
        if (named != null && track.artist.isNullOrBlank() && writeTags) {
            val wrote = io { TagWriter.change(TagChange(file, artist = named.artist, title = named.title)) }
            if (wrote.isSuccess) mended = true else problem = writeFailure(wrote)
        }
        problem?.let { throw it }
        return if (mended) BulkOutcome.UPDATED else BulkOutcome.NOTHING_FOUND
    }

    /** A tag that couldn't be written (a locked or read-only file): not done, so tried again next time. */
    private fun writeFailure(result: Result<*>): BulkFailure =
        BulkFailure("couldn't be written (${result.exceptionOrNull()?.message ?: "the file refused"})")

    /** No song database answered at all: the connection, not the song. */
    private fun unreachable(what: String) = BulkFailure(
        "couldn't be reached (check your connection)",
        GiveUp("$what can't be reached right now.")
    )

    /** The cover services, in the order they are normally asked. */
    val coverProviders: List<String> get() = libraryLookup.labels

    /** The lyrics services, in the order they are asked. */
    val lyricsProviders: List<String> get() = lyricsChain.labels

    private val lyricsOffState = mutableStateOf(settings.lyricsProvidersOff)
    private val musixmatchTokenState = mutableStateOf(settings.musixmatchToken)
    private val coversOffState = mutableStateOf(settings.coverProvidersOff)

    /** Optional personal Musixmatch usertoken; blank keeps Musixmatch inactive. */
    var musixmatchToken: String
        get() = musixmatchTokenState.value
        set(value) {
            val clean = MusixmatchLyricsProvider.cleanToken(value)
            musixmatchTokenState.value = clean
            settings.musixmatchToken = clean
        }

    suspend fun verifyMusixmatchToken(token: String = musixmatchToken): MusixmatchLyricsProvider.TokenCheckResult =
        musixmatchProvider.verifyToken(token)

    fun lyricsProviderOn(label: String): Boolean = label !in lyricsOffState.value

    /** True when [label] is ticked in Settings and has any required user token configured. */
    private fun lyricsProviderActive(label: String): Boolean =
        lyricsProviderOn(label) && (label != "Musixmatch" || musixmatchToken.isNotBlank())

    fun setLyricsProvider(label: String, on: Boolean) {
        val next = if (on) lyricsOffState.value - label else lyricsOffState.value + label
        lyricsOffState.value = next
        settings.lyricsProvidersOff = next
    }

    /** Whether covers are taken from [label]; a source not in the list, like Shazam, always is. */
    fun coverProviderOn(label: String?): Boolean = label == null || label !in coversOffState.value

    fun setCoverProvider(label: String, on: Boolean) {
        val next = if (on) coversOffState.value - label else coversOffState.value + label
        coversOffState.value = next
        settings.coverProvidersOff = next
        // The one asked first can't be one that is off.
        if (!on && coverProvider.equals(label, ignoreCase = true)) coverProvider = ""
    }

    /** The cover services that are on, with the preferred one asked first. */
    private fun coverLookup() = libraryLookup.only { coverProviderOn(it) }.preferring(coverProvider)

    /** [match]'s cover, unless it comes from a service turned off. */
    private fun coverOf(match: MusicMatch): String? = match.artworkUrl?.takeIf { coverProviderOn(match.provider) }

    private val coverProviderState = mutableStateOf(settings.coverProvider)

    /** Which of them to ask first; blank asks them all in their usual order. */
    var coverProvider: String
        get() = coverProviderState.value
        set(value) {
            coverProviderState.value = value
            settings.coverProvider = value
        }

    private suspend fun bulkCover(
        track: DesktopTrack,
        memo: com.exo.musicplayer.data.recognition.MetadataRunMemo? = null,
        artCache: Covers.ArtworkRunCache? = null
    ): BulkOutcome {
        if (io { Covers.hasLocalArt(track) }) return BulkOutcome.ALREADY_HAD
        val lookup = coverLookup()
        if (lookup.labels.isEmpty()) {
            throw BulkFailure(
                "weren't looked up (every cover service is off)",
                GiveUp("Every cover service is turned off in Settings.", "once one is on")
            )
        }
        val reach = HttpTally()
        val stored = lookup.findArtwork(track.searchQuery, reach = reach, memo = memo) { url ->
            Covers.fetchAndStore(track, url, writeTags, cache = artCache).takeIf { it }?.also {
                // Kept because Discord needs an address, not a local file.
                io { store.saveCoverUrl(track.file.absolutePath, url) }
            }
        }
        return when {
            stored != null -> BulkOutcome.UPDATED
            // Not one service answered (offline, or the proxy hanging): that says nothing about the song.
            reach.reached == 0 -> throw unreachable("Cover services")
            else -> BulkOutcome.NOTHING_FOUND
        }
    }

    private suspend fun bulkTags(
        track: DesktopTrack,
        names: Boolean,
        tags: Boolean,
        memo: com.exo.musicplayer.data.recognition.MetadataRunMemo? = null
    ): BulkOutcome {
        if (!names && !tags) return BulkOutcome.NOTHING_FOUND
        val reach = HttpTally()
        val details = libraryLookup.findDetails(
            track.artist,
            track.title,
            giveUpMs = TAGS_GIVE_UP_MS,
            reach = reach,
            memo = memo
        ) ?: return if (reach.reached == 0) throw unreachable("Song databases") else BulkOutcome.NOTHING_FOUND
        // Nothing the chosen half can fill in is not a success, it is a miss:
        // counting it as updated would claim work that never happened.
        val useful = (names && (details.title != null || details.artist != null)) ||
            (tags && (details.album != null || details.year != null || details.genre != null))
        if (!useful) return BulkOutcome.NOTHING_FOUND
        // The writer leaves a null field alone, so unticking a half is simply a
        // matter of not offering it those fields, and a field that already says
        // the same is not offered either: a song that is already right isn't rewritten.
        val title = details.title.takeIf { names }.unlessSame(track.title)
        val artist = details.artist.takeIf { names }.unlessSame(track.artist)
        val album = details.album.takeIf { tags }.unlessSame(track.album)
        val year = details.year.takeIf { tags && it != track.year }
        val genre = details.genre.takeIf { tags }.unlessSame(track.genre)
        if (title == null && artist == null && album == null && year == null && genre == null) {
            return BulkOutcome.ALREADY_HAD
        }
        val wrote = io { TagWriter.write(track.file, title, artist, album, year, genre) }
        if (wrote.isFailure) throw writeFailure(wrote)
        return BulkOutcome.UPDATED
    }

    /**
     * Fills in what the folder tree already says, for a song whose tags do not.
     *
     * Only ever fills a blank. Somebody who tagged their library by hand did
     * not ask for their folder names to win an argument with it, and the title
     * is only replaced when it is nothing but the file name, which is what an
     * untagged file shows.
     */
    private suspend fun bulkFolders(track: DesktopTrack): BulkOutcome {
        val path = track.file.absoluteFile.normalize().path.lowercase()
        val root = roots().firstOrNull { path.startsWith(it.absoluteFile.normalize().path.lowercase()) }
        val derived = FolderNames.of(track.file, root)
        val untitled = track.title.isBlank() || track.title == track.file.nameWithoutExtension
        val title = derived.title?.takeIf { untitled && it != track.title }
        val artist = derived.artist?.takeIf { track.artist.isNullOrBlank() }
        val album = derived.album?.takeIf { track.album.isNullOrBlank() }
        if (title == null && artist == null && album == null) return BulkOutcome.NOTHING_FOUND
        val wrote = io {
            TagWriter.change(TagChange(file = track.file, title = title, artist = artist, album = album))
        }
        if (wrote.isFailure) throw writeFailure(wrote)
        return BulkOutcome.UPDATED
    }

    /**
     * One song's lyrics. Only an answer comes back as an outcome; a lookup that
     * couldn't reach the services throws [BulkFailure], so the song stays unmarked.
     *
     * Lyrics already kept (fetched while playing, or pasted by hand) are left
     * alone unless [keepStored] is off, which Fix does: picking a song out is
     * the instruction to look again.
     */
    private suspend fun bulkLyrics(
        track: DesktopTrack,
        keepStored: Boolean = true,
        memo: LyricsRunMemo? = null
    ): BulkOutcome {
        val (title, artist) = lyricsQueryFor(track)
        return lyricsStep(
            lyricsChain, store, track.file.absolutePath, title, artist, track.album, track.durationMs,
            keepStored = keepStored, memo = memo, retryOnTransient = true
        )
    }

    private suspend fun bulkIdentify(track: DesktopTrack): BulkOutcome {
        val samples = when (val sampled = MediaAudio.sample(track.file, track.durationMs)) {
            is SampleOutcome.Ok -> sampled.samples
            SampleOutcome.NeedsFfmpeg -> throw BulkFailure(
                "couldn't be opened (ffmpeg is missing)",
                GiveUp("Identify by sound needs ffmpeg for these files, and it is missing.", "once it is back")
            )
            // An unreadable file stays unreadable; trying it again next run won't help.
            is SampleOutcome.Failed -> return BulkOutcome.NOTHING_FOUND
        }
        val match = when (
            val heard = shazam.recognize(samples, bulk = true) { waitMs ->
                val secs = ((waitMs + 999L) / 1000L).coerceAtLeast(1L)
                bulk = bulk.copy(current = "Shazam rate limit — waiting ${secs}s before retrying ${track.title}…")
            }
        ) {
            is RecognitionResult.Found -> heard.matches.firstOrNull() ?: return BulkOutcome.NOTHING_FOUND
            RecognitionResult.NoMatch -> return BulkOutcome.NOTHING_FOUND
            is RecognitionResult.Error ->
                // These two are about the file, and will say the same next time.
                if (heard.message.startsWith("No audio") || heard.message.startsWith("Could not fingerprint")) {
                    return BulkOutcome.NOTHING_FOUND
                } else if (heard.rateLimited) {
                    throw BulkFailure(
                        "rate-limited by Shazam",
                        GiveUp("Shazam is rate-limiting this network right now.", "in a few minutes")
                    )
                } else {
                    throw BulkFailure(
                        "couldn't be identified (${heard.message})",
                        GiveUp("Shazam can't be reached right now.")
                    )
                }
        }
        var changed = false
        if (writeTags) {
            val title = match.title.unlessSame(track.title)
            val artist = match.artist.unlessSame(track.artist)
            val album = match.album.unlessSame(track.album)
            val year = match.releaseYear?.takeIf { it != track.year }
            if (title != null || artist != null || album != null || year != null) {
                val wrote = io { TagWriter.write(track.file, title, artist, album, year) }
                if (wrote.isFailure) throw writeFailure(wrote)
                changed = true
            }
        }
        coverOf(match)?.let { if (Covers.fetchAndStore(track, it, writeTags)) changed = true }
        return if (changed) BulkOutcome.UPDATED else BulkOutcome.ALREADY_HAD
    }

    /** This value, unless the file already says the same (spacing aside). */
    private fun String?.unlessSame(current: String?): String? =
        this?.takeIf { it.isNotBlank() && it.trim() != current?.trim() }

    // ---- Playlists ----------------------------------------------------------

    var playlists by mutableStateOf<List<StoredPlaylist>>(emptyList())
        private set
    var openPlaylist by mutableStateOf<StoredPlaylist?>(null)
    var openPlaylistTracks by mutableStateOf<List<DesktopTrack>>(emptyList())
        private set

    fun refreshPlaylists() {
        scope.launch { playlists = io { store.playlists() } }
    }

    fun createPlaylist(name: String, initial: List<DesktopTrack> = emptyList()) {
        if (name.isBlank()) return
        scope.launch {
            val id = io { store.createPlaylist(name.trim()) }
            if (initial.isNotEmpty()) {
                io { store.addToPlaylist(id, initial.map { it.file.absolutePath }) }
            }
            playlists = io { store.playlists() }
        }
    }

    fun renamePlaylist(playlist: StoredPlaylist, name: String) {
        if (name.isBlank()) return
        scope.launch {
            io { store.renamePlaylist(playlist.id, name.trim()) }
            playlists = io { store.playlists() }
            if (openPlaylist?.id == playlist.id) openPlaylist = playlist.copy(name = name.trim())
        }
    }

    fun deletePlaylist(playlist: StoredPlaylist) {
        scope.launch {
            io { store.deletePlaylist(playlist.id) }
            if (openPlaylist?.id == playlist.id) openPlaylist = null
            playlists = io { store.playlists() }
        }
    }

    fun addToPlaylist(playlist: StoredPlaylist, items: List<DesktopTrack>) {
        scope.launch {
            io { store.addToPlaylist(playlist.id, items.map { it.file.absolutePath }) }
            playlists = io { store.playlists() }
            if (openPlaylist?.id == playlist.id) show(playlist)
        }
    }

    fun removeFromPlaylist(playlist: StoredPlaylist, track: DesktopTrack) {
        scope.launch {
            io { store.removeFromPlaylist(playlist.id, track.file.absolutePath) }
            playlists = io { store.playlists() }
            if (openPlaylist?.id == playlist.id) show(playlist)
        }
    }

    fun show(playlist: StoredPlaylist?) {
        openPlaylist = playlist
        if (playlist == null) {
            openPlaylistTracks = emptyList()
            return
        }
        scope.launch {
            val paths = io { store.playlistPaths(playlist.id) }
            val byPath = tracks.associateBy { it.file.absolutePath }
            openPlaylistTracks = paths.mapNotNull { byPath[it] }
        }
    }

    // ---- Sharing playlists ---------------------------------------------------

    var importResult by mutableStateOf<ImportResult<DesktopTrack>?>(null)
        private set
    var playlistNote by mutableStateOf<String?>(null)
        private set

    /** Writes a playlist out as text anyone can read, edit or send on. */
    fun exportPlaylist(playlist: StoredPlaylist, target: File) {
        scope.launch {
            val paths = io { store.playlistPaths(playlist.id) }
            val byPath = tracks.associateBy { it.file.absolutePath }
            val entries = paths.mapNotNull { path ->
                byPath[path]?.let {
                    PlaylistEntry(it.artist, it.title, it.durationMs)
                }
            }
            io { target.writeText(PlaylistFile.export(playlist.name, entries)) }
            playlistNote = "Exported ${entries.size} tracks to ${target.name}."
        }
    }

    /**
     * Reads a shared playlist and matches it against this library.
     *
     * Nothing is downloaded: the file names songs, and what is already here gets
     * linked up. Whatever is missing is reported so it can be found separately.
     */
    fun importPlaylist(source: File) {
        scope.launch {
            val parsed = io { PlaylistFile.parse(source.readText(), source.nameWithoutExtension) }
            if (parsed.entries.isEmpty()) {
                playlistNote = "That file had no tracks in it."
                return@launch
            }
            importResult = PlaylistFile.matchAgainst(
                playlist = parsed,
                library = tracks,
                artistOf = { it.artist },
                titleOf = { it.title },
                durationOf = { it.durationMs }
            )
            playlistNote = null
        }
    }

    // ---- Playlists from other services, after Riff (github.com/rootscripts/riff, MIT)

    /** Set while a playlist link is being read: what the note says meanwhile. */
    var readingLink by mutableStateOf(false)
        private set

    /**
     * Reads a Spotify, Apple Music, YouTube or SoundCloud playlist (or album)
     * by its link and matches it against this library, for the same review a
     * playlist file gets.
     */
    fun importPlaylistLink(link: String) {
        val url = link.trim()
        val service = PlaylistLinks.serviceOf(url)
        if (service == null) {
            playlistNote = "That isn't a link. Copy the playlist's share link and paste it here."
            return
        }
        if (readingLink) return
        readingLink = true
        importResult = null
        playlistNote = "Reading the ${service.label} list…"
        scope.launch {
            val outcome: PlaylistLinks.Outcome = when {
                PlaylistLinks.readsDirectly(service) -> {
                    val direct = PlaylistLinks.read(url)
                    // SoundCloud: fall back to yt-dlp printed listing if direct API v2 fails.
                    if (direct is PlaylistLinks.Outcome.Problem &&
                        PlaylistLinks.needsFullListing(service) &&
                        tools.ready
                    ) {
                        playlistNote = "Reading the ${service.label} list via yt-dlp…"
                        val (printed, problem) = youtubeBackend.printedSongs(url)
                        val parsed = printed?.let { PlaylistLinks.fromPrinted(it, "${service.label} playlist") }
                        if (parsed != null && parsed.entries.isNotEmpty()) {
                            PlaylistLinks.Outcome.Read(parsed)
                        } else {
                            PlaylistLinks.Outcome.Problem(problem?.let(YouTubeTrouble::reason) ?: direct.message)
                        }
                    } else {
                        direct
                    }
                }
                !tools.ready -> PlaylistLinks.Outcome.Problem("Install yt-dlp first; it reads ${service.label} lists.")
                PlaylistLinks.needsFullListing(service) -> {
                    val (printed, problem) = youtubeBackend.printedSongs(url)
                    val parsed = printed?.let { PlaylistLinks.fromPrinted(it, "${service.label} playlist") }
                    if (parsed != null && parsed.entries.isNotEmpty()) {
                        PlaylistLinks.Outcome.Read(parsed)
                    } else {
                        PlaylistLinks.Outcome.Problem(problem?.let(YouTubeTrouble::reason) ?: "That list couldn't be read.")
                    }
                }
                else -> {
                    val (playlist, problem) = youtubeBackend.playlist(url)
                    if (playlist != null && playlist.songs.isNotEmpty()) {
                        PlaylistLinks.Outcome.Read(
                            PlaylistLinks.fromVideos(playlist.title, playlist.songs),
                            if (playlist.gone > 0) "${playlist.gone} of its videos are private or deleted." else null
                        )
                    } else {
                        PlaylistLinks.Outcome.Problem(
                            problem?.let(YouTubeTrouble::reason)?.takeIf { it.isNotBlank() }
                                ?: "That playlist couldn't be read. A private one has to be made public or unlisted first."
                        )
                    }
                }
            }
            readingLink = false
            when (outcome) {
                is PlaylistLinks.Outcome.Problem -> playlistNote = outcome.message
                is PlaylistLinks.Outcome.Read -> {
                    linkPlaylist = outcome.playlist
                    importResult = PlaylistFile.matchAgainst(
                        playlist = outcome.playlist,
                        library = tracks,
                        artistOf = { it.artist },
                        titleOf = { it.title },
                        durationOf = { it.durationMs }
                    )
                    importFromLink = true
                    playlistNote = outcome.note
                }
            }
        }
    }

    /** Whether the import under review came from a link rather than a file. */
    var importFromLink by mutableStateOf(false)
        private set

    /**
     * Creates the playlist from a reviewed import. With [downloadMissing], the
     * songs that aren't here are downloaded too, and each joins the playlist
     * as it arrives. Entries that already carry a direct SoundCloud/YouTube link
     * are downloaded directly instead of re-searching by name.
     */
    fun confirmImport(result: ImportResult<DesktopTrack>, downloadMissing: Boolean = false) {
        scope.launch {
            val id = io { store.createPlaylist(result.name) }
            io { store.addToPlaylist(id, result.matched.map { it.second.file.absolutePath }) }
            playlists = io { store.playlists() }
            importResult = null
            val queued = if (downloadMissing) {
                result.missing.mapNotNull { entry ->
                    val direct = entry.link?.takeIf { it.startsWith("http", ignoreCase = true) }
                    val hint = CoverHint(
                        query = listOfNotNull(entry.artist?.takeIf { it.isNotBlank() }, entry.title).joinToString(" "),
                        artworkUrl = entry.coverUrl
                    )
                    if (direct != null) {
                        downloader.queueBatchDownload(direct, display = entry.display, hint = hint)
                    } else {
                        downloader.downloadSong(entry.artist.orEmpty(), entry.title, entry.durationMs, hint = hint)
                    }
                }
            } else {
                emptyList()
            }
            playlistNote = buildString {
                append("Added ${result.matched.size} tracks as \"${result.name}\"")
                when {
                    queued.isNotEmpty() ->
                        append("; downloading the other ${queued.size}, which join it as they arrive (the Download page shows how it's going)")
                    result.missing.isNotEmpty() -> append("; ${result.missing.size} not in your library")
                }
                append(".")
            }
            if (queued.isNotEmpty()) followIntoPlaylist(id, queued)
        }
    }

    /** Adds each of [downloadIds]' songs to the playlist as its download finishes. */
    private fun followIntoPlaylist(playlistId: Long, downloadIds: List<Long>) {
        scope.launch {
            val pending = downloadIds.toMutableSet()
            while (pending.isNotEmpty()) {
                delay(2_000)
                // A failed one stays watched, since its Retry may yet bring it in.
                val finished = downloads.filter { it.id in pending && it.done && !it.failed }
                for (entry in finished) {
                    pending -= entry.id
                    if (entry.files.isNotEmpty()) {
                        io { store.addToPlaylist(playlistId, entry.files.map { it.absolutePath }) }
                    }
                }
                if (finished.any { !it.failed }) {
                    playlists = io { store.playlists() }
                    openPlaylist?.takeIf { it.id == playlistId }?.let { show(it) }
                }
                // A download cleared from the list is one there's nothing more to wait for.
                val listed = downloads.map { it.id }.toSet()
                pending.retainAll(listed)
            }
        }
    }

    fun dismissImport() {
        importResult = null
        importFromLink = false
        playlistNote = null
    }

    // ---- Moods (weather) ----------------------------------------------------

    var weather by mutableStateOf<WeatherSnapshot?>(null)
        private set
    var weatherPlace by mutableStateOf(settings.weatherPlace)
        private set
    var weatherNote by mutableStateOf<String?>(null)
        private set
    var moodCondition by mutableStateOf<WeatherCondition?>(null)
    var moodTracks by mutableStateOf<List<Pair<DesktopTrack, Affinity>>>(emptyList())
        private set
    var moodHistorySize by mutableStateOf(0)
        private set
    var placeResults by mutableStateOf<List<GeoPlace>>(emptyList())
        private set

    fun refreshWeather(force: Boolean = false) {
        scope.launch {
            var latitude = settings.weatherLatitude
            var longitude = settings.weatherLongitude
            if (latitude.isNaN() || longitude.isNaN() || force && weatherPlace.isBlank()) {
                weatherNote = "Working out where you are from your IP address…"
                val place = OpenMeteo.locateByIp()
                if (place == null) {
                    weatherNote = "Couldn't work out your location. Set a city in Settings."
                    return@launch
                }
                latitude = place.latitude
                longitude = place.longitude
                settings.weatherLatitude = latitude
                settings.weatherLongitude = longitude
                if (settings.weatherPlace.isBlank()) {
                    settings.weatherPlace = place.display
                    weatherPlace = place.display
                }
            }
            val snapshot = OpenMeteo.current(latitude, longitude)
            if (snapshot == null) {
                weatherNote = "Open-Meteo didn't answer. Try again shortly."
            } else {
                weather = snapshot
                weatherNote = null
                if (moodCondition == null) moodCondition = snapshot.condition
                loadMood(moodCondition ?: snapshot.condition)
            }
        }
    }

    fun searchPlaces(text: String) {
        scope.launch { placeResults = OpenMeteo.geocode(text) }
    }

    fun usePlace(place: GeoPlace) {
        settings.weatherPlace = place.display
        settings.weatherLatitude = place.latitude
        settings.weatherLongitude = place.longitude
        weatherPlace = place.display
        placeResults = emptyList()
        refreshWeather()
    }

    fun useIpLocation() {
        settings.weatherPlace = ""
        settings.weatherLatitude = Double.NaN
        settings.weatherLongitude = Double.NaN
        weatherPlace = ""
        refreshWeather(force = true)
    }

    fun loadMood(condition: WeatherCondition) {
        moodCondition = condition
        scope.launch {
            val inCondition = io { store.playsPerTrackInCondition(condition.name) }
            val overall = io { store.playsPerTrackWithWeather() }
            val totalInCondition = io { store.totalPlaysInCondition(condition.name) }
            val totalWithWeather = io { store.totalPlaysWithWeather() }
            moodHistorySize = totalWithWeather

            val scored = WeatherAffinity.score(
                inCondition, overall, totalInCondition, totalWithWeather
            )
            // Scoring works in hashed ids; map them back to real files.
            val byKey = tracks.associateBy { DesktopStore.pathKey(it.file.absolutePath) }
            moodTracks = scored.mapNotNull { affinity ->
                byKey[affinity.trackId]?.let { it to affinity }
            }
        }
    }

    // ---- Stats --------------------------------------------------------------

    data class TopListenEntry(
        val row: ListenRow,
        val track: DesktopTrack?,
        val displayTitle: String,
        val displayArtist: String?
    )

    var statsTotalMs by mutableStateOf(0L)
        private set
    var statsPlays by mutableStateOf(0)
        private set
    var statsTracks by mutableStateOf(0)
        private set
    var statsTop by mutableStateOf<List<TopListenEntry>>(emptyList())
        private set
    var statsByHour by mutableStateOf<Map<Int, Int>>(emptyMap())
        private set
    var statsByWeather by mutableStateOf<Map<String, Int>>(emptyMap())
        private set

    private fun refreshRecentlyPlayed() {
        scope.launch { recentlyPlayed = io { store.recentPlays(80) } }
    }

    fun refreshStats() {
        val currentTracks = tracks
        scope.launch {
            val snap = io {
                val totalMs = store.totalListenedMs()
                val plays = store.playCount()
                val distinct = store.distinctTracks()
                val byHour = store.playsByHour()
                val byWeather = store.playsByWeather()
                val rows = store.topByListenTime(0)
                val metaByPath = store.backupTrackMeta()
                val byPath = currentTracks.associateBy { it.file.absolutePath }
                val top = rows.map { row ->
                    val track = byPath[row.path]
                    val meta = metaByPath[row.path]
                    val fallbackTitle = Backup.stripExtension(Backup.crossPlatformFileName(row.path)).ifBlank { row.path }
                    TopListenEntry(
                        row = row,
                        track = track,
                        displayTitle = track?.title ?: meta?.title?.takeIf { it.isNotBlank() } ?: fallbackTitle,
                        displayArtist = track?.displayArtist ?: meta?.artist?.takeIf { it.isNotBlank() }
                    )
                }
                StatsSnapshot(totalMs, plays, distinct, byHour, byWeather, top)
            }
            statsTotalMs = snap.totalMs
            statsPlays = snap.plays
            statsTracks = snap.distinct
            statsByHour = snap.byHour
            statsByWeather = snap.byWeather
            statsTop = snap.top
        }
    }

    private class StatsSnapshot(
        val totalMs: Long,
        val plays: Int,
        val distinct: Int,
        val byHour: Map<Int, Int>,
        val byWeather: Map<String, Int>,
        val top: List<TopListenEntry>
    )

    // ---- YouTube sign-in, for VPN addresses YouTube refuses -----------------
    //
    // Kept in YouTubeSignInSettings (made here, where its settings used to be
    // read, so YouTubeSignIn is set up at the same point as before); these hand
    // the UI's calls through to it.

    private val signIn = YouTubeSignInSettings(scope, settings)

    var youtubeSignIn: YouTubeSignIn.Source
        get() = signIn.youtubeSignIn
        set(value) { signIn.youtubeSignIn = value }
    var youtubeCookieFile: String
        get() = signIn.youtubeCookieFile
        set(value) { signIn.youtubeCookieFile = value }
    val signInNote: String? get() = signIn.signInNote
    val checkingSignIn: Boolean get() = signIn.checkingSignIn
    val signInKeptAt: Long? get() = signIn.signInKeptAt
    val signingIn: Boolean get() = signIn.signingIn

    fun checkYouTubeSignIn() = signIn.checkYouTubeSignIn()
    fun signInHere() = signIn.signInHere()
    fun stopSigningIn() = signIn.stopSigningIn()
    fun doneSigningIn() = signIn.doneSigningIn()
    fun forgetYouTubeSignIn() = signIn.forgetYouTubeSignIn()

    // ---- Downloads ----------------------------------------------------------
    //
    // Kept in Downloader: the download choices, yt-dlp and ffmpeg, and the
    // queue. These hand the UI's calls through to it.

    /**
     * Gives a song that has just landed (downloaded, or applied from a match)
     * the cover it needs, the way the Covers bulk tool would: the same six
     * services, the same writing into the file. It is told apart from the bulk
     * tool by never running over the library, only over what is handed to it.
     */
    private val autoCover = AutoCover(
        searcher = object : CoverSearcher {
            override suspend fun search(track: DesktopTrack, hint: CoverHint?): CoverSearch {
                val troubleBefore = Http.troubleCount
                val started = System.nanoTime()
                // WAV has no room for a cover: it is kept beside the song instead.
                val embed = writeTags && track.file.extension.lowercase() != "wav"
                suspend fun keep(url: String): Boolean =
                    Covers.fetchAndStore(track, url, embed).also { stored ->
                        // Kept because Discord needs an address, not a local file.
                        if (stored) io { store.saveCoverUrl(track.file.absolutePath, url) }
                    }

                // The catalogue's own picture first, if the match came with one.
                val own = hint?.artworkUrl?.takeIf { coverProviderOn(hint?.provider) }
                var found = own != null && keep(own)
                if (!found) {
                    val query = hint?.query?.takeIf { it.isNotBlank() } ?: track.searchQuery
                    found = coverLookup().findArtwork(query, giveUpMs = COVER_GIVE_UP_MS) { url ->
                        keep(url).takeIf { it }
                    } != null
                }
                val timedOut = (System.nanoTime() - started) / 1_000_000 >= COVER_GIVE_UP_MS
                return AutoCoverRule.judge(found, troubleBefore, Http.troubleCount, timedOut)
            }
        },
        ledger = object : CoverLedger {
            override suspend fun hasArt(track: DesktopTrack) = io { Covers.hasOwnArt(track) }
            // The same mark the Covers bulk tool leaves, so neither asks again.
            override suspend fun tried(track: DesktopTrack) =
                io { store.isMarked(track.file.absolutePath, BulkKind.COVERS.markColumn!!) }
            override suspend fun markTried(track: DesktopTrack) =
                io { store.mark(track.file.absolutePath, BulkKind.COVERS.markColumn!!) }
        },
        readTracks = { files -> FolderLibrary.readFiles(files) },
        enabled = { downloadEmbedArt },
        // The file changed under its row: the row is read again.
        changed = { files -> addToLibrary(files) }
    )

    private val downloader = Downloader(
        scope = scope,
        settings = settings,
        youtubeBackend = youtubeBackend,
        linkFinder = linkFinder,
        signIn = signIn,
        addToLibrary = { files -> addToLibrary(files) },
        rescan = { rescan() },
        covers = autoCover,
        existingTracks = {
            tracks.map { DuplicateMatcher.LibraryTrackRef(it.artist, it.title, it.durationMs) }
        }
    )

    val tools: ToolStatus get() = downloader.tools
    var toolNote: String?
        get() = downloader.toolNote
        private set(value) { downloader.toolNote = value }
    val toolProgress: Float? get() = downloader.toolProgress
    var downloadUrl: String
        get() = downloader.downloadUrl
        set(value) { downloader.downloadUrl = value }
    var downloadFormat: DownloadFormat?
        get() = downloader.downloadFormat
        set(value) { downloader.downloadFormat = value }
    var downloadCutNonMusic: Boolean
        get() = downloader.downloadCutNonMusic
        set(value) { downloader.downloadCutNonMusic = value }
    var downloadEmbedArt: Boolean
        get() = downloader.downloadEmbedArt
        set(value) { downloader.downloadEmbedArt = value }
    var downloadPlaylist: Boolean
        get() = downloader.downloadPlaylist
        set(value) { downloader.downloadPlaylist = value }
    var downloadQuality: DownloadQuality
        get() = downloader.downloadQuality
        set(value) { downloader.downloadQuality = value }
    val unseenFinishedDownloads: Int get() = downloader.unseenFinishedDownloads
    val downloads: List<DownloadEntry> get() = downloader.downloads
    val downloadLog: List<String> get() = downloader.downloadLog
    val downloadDir: String get() = downloader.downloadDir

    fun acknowledgeDownloads() = downloader.acknowledgeDownloads()
    fun refreshTools() = downloader.refreshTools()
    fun updateYtDlp() = downloader.updateYtDlp()
    fun startDownload(rawUrl: String = downloadUrl) = downloader.startDownload(rawUrl)
    fun downloadSong(artist: String, title: String, durationMs: Long?): Long? =
        downloader.downloadSong(artist, title, durationMs)
    fun downloadMatch(match: MusicMatch) = downloader.downloadMatch(match)
    fun retryDownload(id: Long) = downloader.retryDownload(id)
    fun clearFinishedDownloads() {
        downloader.clearFinishedDownloads()
        val activeIds = downloader.downloads.map { it.id }.toSet()
        discoverDownloads.entries.removeIf { it.value !in activeIds }
    }
    fun chooseDownloadDir(dir: File) = downloader.chooseDownloadDir(dir)

    // ---- Selecting several tracks -------------------------------------------
    //
    // Windows conventions, because this is a Windows app: Ctrl+click toggles
    // one, Shift+click takes a range from the last thing touched, Ctrl+A takes
    // everything on screen, Escape drops it. A plain click still plays, which
    // is the one place this differs from a file manager - it is a music player
    // first, and losing click-to-play to gain click-to-select would be a poor
    // trade.
    //
    // Held as absolute paths rather than indices: the table is re-sorted and
    // re-filtered constantly, and an index would silently come to mean a
    // different track.

    var selectedPaths by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Where a Shift+click range measures from. */
    private var selectionAnchor: String? = null

    val hasSelection: Boolean get() = selectedPaths.isNotEmpty()

    fun clearSelection() {
        selectedPaths = emptySet()
        selectionAnchor = null
    }

    /** Ctrl+click: add or remove one, and move the anchor here. */
    fun toggleSelection(track: DesktopTrack) {
        val path = track.file.absolutePath
        selectedPaths = if (path in selectedPaths) selectedPaths - path else selectedPaths + path
        selectionAnchor = path
    }

    /**
     * Shift+click: everything between the anchor and here.
     *
     * With no anchor yet this behaves as a plain Ctrl+click, which is what
     * every file manager does on a first Shift+click.
     */
    fun extendSelection(track: DesktopTrack, visible: List<DesktopTrack>) {
        val anchorPath = selectionAnchor
        if (anchorPath == null) {
            toggleSelection(track)
            return
        }
        val from = visible.indexOfFirst { it.file.absolutePath == anchorPath }
        val to = visible.indexOfFirst { it.file.absolutePath == track.file.absolutePath }
        if (from < 0 || to < 0) {
            toggleSelection(track)
            return
        }
        val range = if (from <= to) from..to else to..from
        // Added to what is already selected rather than replacing it, so
        // Ctrl+click then Shift+click builds up as expected.
        selectedPaths = selectedPaths + range.map { visible[it].file.absolutePath }
    }

    fun selectAll(visible: List<DesktopTrack>) {
        selectedPaths = visible.map { it.file.absolutePath }.toSet()
        selectionAnchor = visible.lastOrNull()?.file?.absolutePath
    }

    fun selectedTracks(visible: List<DesktopTrack>): List<DesktopTrack> =
        visible.filter { it.file.absolutePath in selectedPaths }

    /** Plays the selection, in the order it appears on screen. */
    fun playSelection(visible: List<DesktopTrack>) {
        val chosen = selectedTracks(visible)
        chosen.firstOrNull()?.let { play(it, chosen) }
    }

    fun favouriteSelection(visible: List<DesktopTrack>) {
        val chosen = selectedTracks(visible)
        if (chosen.isEmpty()) return
        // One decision for the whole selection: if any are not favourites,
        // favourite all of them. Toggling each would leave a mixed set mixed.
        val makeFavourite = chosen.any { it.file.absolutePath !in favourites }
        scope.launch {
            io {
                for (track in chosen) {
                    store.setFavourite(track.file.absolutePath, makeFavourite)
                }
            }
            favourites = io { store.favourites() }
        }
    }

    fun zipSelection(visible: List<DesktopTrack>) {
        val chosen = selectedTracks(visible)
        clearSelection()
        startArchive("Selection", chosen)
    }

    /** The songs the multi-edit dialog is working on. */
    var editMany by mutableStateOf<List<DesktopTrack>>(emptyList())
        private set

    fun editSelection(visible: List<DesktopTrack>) {
        editMany = selectedTracks(visible)
    }

    fun dismissEditMany() {
        editMany = emptyList()
    }

    /**
     * Writes whichever fields were filled in to every song being edited. A
     * field left blank is left alone rather than cleared: the whole point of
     * editing thirty files at once is to set one thing about them.
     */
    fun applyToMany(artist: String, album: String, year: String, genre: String) {
        val targets = editMany
        if (targets.isEmpty()) return
        editMany = emptyList()
        val newArtist = artist.trim().takeIf { it.isNotEmpty() }
        val newAlbum = album.trim().takeIf { it.isNotEmpty() }
        val newYear = year.trim().takeIf { it.isNotEmpty() }
        val newGenre = genre.trim().takeIf { it.isNotEmpty() }
        if (newArtist == null && newAlbum == null && newYear == null && newGenre == null) return
        scope.launch {
            val written = io {
                targets.count { track ->
                    TagWriter.change(
                        TagChange(
                            file = track.file,
                            artist = newArtist,
                            album = newAlbum,
                            year = newYear,
                            genre = newGenre
                        )
                    ).isSuccess
                }
            }
            rescan()
            dropNote = "Updated $written of ${targets.size} songs."
        }
    }

    /** Opens the containing folder, selecting the first of them. */
    fun revealSelection(visible: List<DesktopTrack>) {
        val first = selectedTracks(visible).firstOrNull() ?: return
        Explorer.reveal(first.file)
    }

    /**
     * Sends the selected files to the Recycle Bin.
     *
     * Not [java.io.File.delete]: these are the user's own files in their own
     * folders, and a mis-click has to be recoverable.
     */
    fun deleteSelection(visible: List<DesktopTrack>) {
        val chosen = selectedTracks(visible)
        if (chosen.isEmpty()) return
        clearSelection()
        deleteTracks(chosen)
    }

    /**
     * Moves tracks to the Recycle Bin and takes them out of the library.
     *
     * Not [java.io.File.delete]: these are the user's own files in their own
     * folders, and a mis-click has to be recoverable. If the song that is playing
     * is among them, playback stops first, because Windows will not move a file
     * that is still open and the delete would otherwise fail without a word.
     */
    fun deleteTracks(chosen: List<DesktopTrack>) {
        if (chosen.isEmpty()) return
        val paths = chosen.map { it.file.absolutePath }.toSet()
        if (engine.status.value.track?.file?.absolutePath in paths) engine.stop()

        scope.launch {
            val failed = io {
                chosen.filterNot { track ->
                    runCatching {
                        val desktop = java.awt.Desktop.getDesktop()
                        if (desktop.isSupported(java.awt.Desktop.Action.MOVE_TO_TRASH)) {
                            desktop.moveToTrash(track.file)
                        } else {
                            track.file.delete()
                        }
                    }.getOrDefault(false)
                }
            }
            val removed = chosen.filterNot { it in failed }
            if (removed.isNotEmpty()) {
                val gone = removed.map { it.file.absolutePath }
                io { store.forgetPaths(gone) }
                // Taken out of the list directly: a rescan would re-read every tag
                // in the library to remove one file.
                val goneSet = gone.toSet()
                tracks = tracks.filterNot { it.file.absolutePath in goneSet }
                favourites = favourites - goneSet
            }
            archiveNote = null
            selectionNote = buildString {
                if (removed.isNotEmpty()) {
                    append("Moved ${removed.size} file${if (removed.size == 1) "" else "s"} to the ${Platform.trashName}.")
                }
                if (failed.isNotEmpty()) {
                    if (isNotEmpty()) append(" ")
                    append(
                        "Couldn't move ${failed.first().file.name}" +
                            (if (failed.size > 1) " and ${failed.size - 1} more" else "") +
                            ". It may be open in another program."
                    )
                }
            }
        }
    }

    var selectionNote by mutableStateOf<String?>(null)
        private set

    fun dismissSelectionNote() { selectionNote = null }

    // ---- Zip and ship -------------------------------------------------------
    //
    // The zipping, and how it is going, are kept in Archiver; what goes into a
    // zip is picked here.

    private val archiver = Archiver(scope, settings)

    val archiveRunning: Boolean get() = archiver.archiveRunning
    val archiveProgress: Float get() = archiver.archiveProgress
    val archiveCurrent: String get() = archiver.archiveCurrent
    var archiveNote: String?
        get() = archiver.archiveNote
        private set(value) { archiver.archiveNote = value }
    val archiveFile: File? get() = archiver.archiveFile

    /** Zips the whole library. */
    fun zipLibrary() = startArchive("Library", tracks)

    /** Zips one playlist, in its own order. */
    fun zipPlaylist(playlist: StoredPlaylist) {
        scope.launch {
            val paths = io { store.playlistPaths(playlist.id) }
            val byPath = tracks.associateBy { it.file.absolutePath }
            startArchive(playlist.name, paths.mapNotNull { byPath[it] })
        }
    }

    internal fun startArchive(label: String, chosen: List<DesktopTrack>) = archiver.startArchive(label, chosen)
    fun cancelArchive() = archiver.cancelArchive()
    fun revealArchive() = archiver.revealArchive()
    fun dismissArchive() = archiver.dismissArchive()

    // ---- Duplicates ---------------------------------------------------------
    //
    // Kept in DuplicateFinder; these hand the UI's calls through to it.

    private val duplicateFinder = DuplicateFinder(
        scope = scope,
        store = store,
        tracks = { tracks },
        playCounts = { playCounts },
        rescan = { rescan() }
    )

    val duplicates: List<DesktopDuplicateGroup> get() = duplicateFinder.duplicates
    val duplicatesScanning: Boolean get() = duplicateFinder.duplicatesScanning
    val duplicatesNote: String? get() = duplicateFinder.duplicatesNote
    val duplicatesListening: Pair<Int, Int>? get() = duplicateFinder.duplicatesListening

    fun findDuplicates(within: List<DesktopTrack>? = null) = duplicateFinder.findDuplicates(within)
    fun removeDuplicates(groups: List<DesktopDuplicateGroup>) = duplicateFinder.removeDuplicates(groups)

    // ---- Albums and artists -------------------------------------------------

    private val albumSortState = mutableStateOf(
        GroupSort.entries.firstOrNull { it.name == settings.albumSort && it.albums } ?: GroupSort.NAME
    )
    var albumSort: GroupSort
        get() = albumSortState.value
        set(value) {
            albumSortState.value = value
            settings.albumSort = value.name
        }

    private val artistSortState = mutableStateOf(
        GroupSort.entries.firstOrNull { it.name == settings.artistSort && it.artists } ?: GroupSort.NAME
    )
    var artistSort: GroupSort
        get() = artistSortState.value
        set(value) {
            artistSortState.value = value
            settings.artistSort = value.name
        }

    /** Keys of the album or artist cards picked with Ctrl or Shift. */
    var pickedGroups by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Which page [pickedGroups] belongs to. */
    var pickedKind by mutableStateOf<CollectionKind?>(null)
        private set

    /** Where a Shift+click on a card measures from. */
    private var pickAnchor: String? = null

    fun clearPicked() {
        pickedGroups = emptySet()
        pickedKind = null
        pickAnchor = null
    }

    /** Ctrl+click on a card: pick it, or unpick it. */
    fun togglePicked(kind: CollectionKind, group: TrackGroup) {
        if (pickedKind != kind) clearPicked()
        pickedKind = kind
        pickedGroups = if (group.key in pickedGroups) pickedGroups - group.key else pickedGroups + group.key
        pickAnchor = group.key
    }

    /** Shift+click on a card: everything from the last Ctrl+click to here. */
    fun extendPicked(kind: CollectionKind, group: TrackGroup, shown: List<TrackGroup>) {
        val from = shown.indexOfFirst { it.key == pickAnchor }
        val to = shown.indexOfFirst { it.key == group.key }
        if (pickedKind != kind || from < 0 || to < 0) {
            togglePicked(kind, group)
            return
        }
        pickedGroups = pickedGroups + (minOf(from, to)..maxOf(from, to)).map { shown[it].key }
    }

    /** What the merge dialog offers: one plan for the picked cards, or one for each duplicate set. */
    var mergePlans by mutableStateOf<List<MergePlan>>(emptyList())
        private set
    var mergeKind by mutableStateOf(CollectionKind.ALBUMS)
        private set
    var mergeFromPicked by mutableStateOf(false)
        private set
    var merging by mutableStateOf(false)
        private set

    /** How the last merge went, shown under the page title. */
    var mergeNote by mutableStateOf<String?>(null)
        private set

    fun planPickedMerge(kind: CollectionKind, shown: List<TrackGroup>) {
        val chosen = shown.filter { it.key in pickedGroups }
        if (pickedKind != kind || chosen.size < 2) return
        mergeKind = kind
        mergeFromPicked = true
        mergeNote = null
        mergePlans = listOf(TrackGroups.plan(kind, chosen))
    }

    fun planDuplicateMerges(kind: CollectionKind, shown: List<TrackGroup>) {
        mergeKind = kind
        mergeFromPicked = false
        mergeNote = null
        mergePlans = TrackGroups.duplicates(kind, shown).map { TrackGroups.plan(kind, it) }
    }

    /**
     * Retags the songs in [plans] so that each set becomes one album or artist,
     * then re-reads only those files.
     *
     * Written into the files themselves: a merge kept only in Lucense would
     * come apart at the next scan, and would show in no other player.
     */
    fun merge(plans: List<MergePlan>) {
        if (plans.isEmpty() || merging) return
        merging = true
        mergeNote = null
        scope.launch {
            val changes = plans.flatMap { TrackGroups.changes(it) }
            // Whatever happens - an unreadable file, a locked one - the merge has
            // to end: leaving it running would disable every merge button for good.
            val outcome = runCatching {
                val written = io { changes.filter { TagWriter.change(it).isSuccess }.map { it.file } }
                val reread = FolderLibrary.readFiles(written).associateBy { it.file.absolutePath }
                tracks = tracks.map { reread[it.file.absolutePath] ?: it }
                written.size
            }
            clearPicked()
            mergePlans = emptyList()
            merging = false
            val what = if (plans.size == 1) {
                "${plans[0].groups.size} ${plans[0].kind.plural} into “${plans[0].name}”"
            } else {
                "${plans.size} sets of ${plans[0].kind.plural}"
            }
            mergeNote = outcome.fold(
                { written ->
                    val failed = changes.size - written
                    "Merged $what · $written songs retagged" +
                        if (failed > 0) " · $failed could not be written - playing, or open elsewhere?" else ""
                },
                { "Merging $what failed: ${it.message ?: it.javaClass.simpleName}" }
            )
        }
    }

    // ---- Discord --------------------------------------------------------------

    private val presence = DiscordPresence { scope.launch { readDiscordState() } }
    private val discordState = mutableStateOf(settings.discord)

    var discord: Boolean
        get() = discordState.value
        set(value) {
            discordState.value = value
            settings.discord = value
            applyDiscord()
        }

    var discordId by mutableStateOf(settings.discordId)
        private set

    /** Whether Discord has actually taken the handshake. */
    var discordConnected by mutableStateOf(false)
        private set

    /** What Discord said about it, when it said anything. */
    var discordNote by mutableStateOf<String?>(null)
        private set

    private fun readDiscordState() {
        discordConnected = presence.connected
        discordNote = presence.note
    }

    /** Waiting for typing in the Discord ID box to stop; see [changeDiscordId]. */
    private var discordIdApply: Job? = null

    fun changeDiscordId(id: String) {
        discordId = id.trim()
        settings.discordId = discordId
        // Restarting the presence waits for Discord's thread on this one - up to
        // a second and a half - and does the handshake again. Done for every key
        // typed, it froze the window as each character went in; it now happens
        // once, when typing stops.
        discordIdApply?.cancel()
        discordIdApply = scope.launch {
            delay(DISCORD_ID_SETTLE_MS)
            applyDiscord()
        }
    }

    private fun applyDiscord() {
        if (!discord || discordId.isBlank()) {
            presence.stop()
            readDiscordState()
            return
        }
        presence.start(discordId)
        tellDiscord()
    }

    private val discordCoverState = mutableStateOf(settings.discordCover)

    /** Whether the song's own cover is shown on Discord instead of the app icon. */
    var discordCover: Boolean
        get() = discordCoverState.value
        set(value) {
            discordCoverState.value = value
            settings.discordCover = value
            tellDiscord()
        }

    /** Cover addresses already known, by song path; blank means "none to be had". */
    private val coverUrls = mutableMapOf<String, String>()
    private val coverLookups = mutableSetOf<String>()

    /**
     * A web address for this song's cover, if there is one.
     *
     * Discord fetches the picture itself, so the copy in the covers folder is
     * no use to it - it has to be something public. Addresses the cover tool
     * already found are kept in the database; anything else is looked up once,
     * in the background, and the presence is told again when it arrives.
     */
    private fun discordCoverUrl(track: DesktopTrack): String? {
        if (!discordCover) return null
        val path = track.file.absolutePath
        coverUrls[path]?.let { return it.ifBlank { null } }
        if (!coverLookups.add(path)) return null
        scope.launch {
            val found = io { store.coverUrl(path) }
                ?: runCatching {
                    coverLookup().searchAll(track.searchQuery, limitPer = 3)
                        .firstNotNullOfOrNull { it.artworkUrl }
                }.getOrNull()
            coverUrls[path] = found.orEmpty()
            if (found != null) {
                io { store.saveCoverUrl(path, found) }
                // Only if it is still the song playing; a lookup can easily
                // outlive the song that asked for it.
                if (engine.status.value.track?.file?.absolutePath == path) tellDiscord()
            }
        }
        return null
    }

    /** Called whenever what is playing changes. */
    private fun tellDiscord() {
        val status = engine.status.value
        val track = status.track
        val startedAt = System.currentTimeMillis() - status.positionMs
        presence.show(
            title = track?.title,
            artist = track?.displayArtist,
            startedAt = startedAt,
            endsAt = if (status.durationMs > 0L) startedAt + status.durationMs else 0L,
            playing = status.playing,
            image = track?.let { discordCoverUrl(it) },
            album = track?.album
        )
        tellDesktopPlayer()
    }

    /** Whether the small always-on-top player is open. */
    var miniPlayer by mutableStateOf(false)

    private var linuxSniTrayFailed by mutableStateOf(false)

    /** Whether KDE/Freedesktop StatusNotifierItem tray is active on Linux. */
    val linuxSniTrayAvailable: Boolean by lazy { Platform.isLinux && LinuxTray.isWatcherAvailable() }

    private val awtTrayAvailable: Boolean by lazy {
        runCatching { java.awt.SystemTray.isSupported() }.getOrDefault(false)
    }

    /** Marks the Linux SNI tray unavailable if runtime D-Bus registration fails so close-to-tray degrades safely. */
    fun markLinuxSniTrayFailed() {
        linuxSniTrayFailed = true
    }

    /** Whether this desktop has a tray to keep Lucense in. Windows always does; plain GNOME doesn't. */
    val trayAvailable: Boolean
        get() = (!linuxSniTrayFailed && linuxSniTrayAvailable) || awtTrayAvailable

    private val keepInTrayState = mutableStateOf(settings.keepInTray)

    /** Closing the window leaves Lucense playing in the tray, quit from there. */
    var keepInTray: Boolean
        get() = keepInTrayState.value
        set(value) {
            keepInTrayState.value = value
            settings.keepInTray = value
        }

    private val trayMiniPlayerState = mutableStateOf(settings.trayMiniPlayer)

    /** Going to the tray brings up the mini player, so what's playing is still in sight. */
    var trayMiniPlayer: Boolean
        get() = trayMiniPlayerState.value
        set(value) {
            trayMiniPlayerState.value = value
            settings.trayMiniPlayer = value
        }

    /** Whether the main window is showing, or Lucense is in the tray. */
    var windowShown by mutableStateOf(true)
        private set

    /** Goes up each time the main window is asked to come to the front. */
    var windowRaised by mutableStateOf(0)
        private set

    /** The window's close button: into the tray when that is chosen and there is one; false means quit. */
    fun closeToTray(): Boolean {
        if (!keepInTray || !trayAvailable) return false
        windowShown = false
        // Shed large 256px covers & remote thumbnails while hidden in the tray;
        // disk thumbs reload in <1 ms when the window comes back.
        Covers.trimForTray()
        com.exo.musicplayer.desktop.ui.RemoteImages.clear()
        if (trayMiniPlayer && !miniPlayer) {
            miniPlayer = true
            miniPlayerFromTray = true
        }
        return true
    }

    /** The mini player came up because the window went to the tray, so it goes when the window is back. */
    private var miniPlayerFromTray = false

    /** Brings the main window back, from the tray, the mini player, or Lucense being started again. */
    fun showWindow() {
        if (!windowShown && miniPlayerFromTray) miniPlayer = false
        miniPlayerFromTray = false
        windowShown = true
        windowRaised++
    }

    /** Whether the list of keyboard shortcuts is on screen. */
    var showShortcuts by mutableStateOf(false)

    /** Whether the Ctrl+K palette is open, and what is in its box when it opens - a pasted link, say. */
    var paletteOpen by mutableStateOf(false)
    var paletteText by mutableStateOf("")
        private set

    /** Ctrl+K: opens the palette, or closes it when open; [text] opens it with that already typed. */
    fun openPalette(text: String? = null) {
        if (text == null && paletteOpen) {
            paletteOpen = false
            return
        }
        paletteText = text.orEmpty()
        paletteOpen = true
    }

    /** The Settings tab on show, kept here so the palette can open Settings at one. */
    var settingsTab by mutableStateOf(SettingsTab.LIBRARY)

    // ---- Back and forward (the mouse's side buttons, Ctrl+K) -------------------------------

    /** The places the user has been; DesktopApp reports each one, see [recordPlace]. */
    val navHistory = NavHistory()

    /** Takes the shell to a place: it owns the page, so it sets this while it is on screen. */
    var navigator: ((NavPlace) -> Unit)? = null

    // Bumped whenever the history changes, so what shows it (the palette's rows) follows.
    private var navVersion by mutableIntStateOf(0)

    val canGoBack: Boolean get() = navVersion >= 0 && navHistory.canGoBack
    val canGoForward: Boolean get() = navVersion >= 0 && navHistory.canGoForward

    /** The screen now shows [place]: one the user went to, or the one history just sent them to (then nothing is added). */
    fun recordPlace(place: NavPlace) {
        navHistory.visit(place)
        navVersion++
    }

    /** To the place before this one; false when there is none. */
    fun goBack(): Boolean = go(navHistory.back())

    /** To the place after this one; false when there is none. */
    fun goForward(): Boolean = go(navHistory.forward())

    private fun go(place: NavPlace?): Boolean {
        if (place == null) return false
        navigator?.invoke(place)
        navVersion++
        return true
    }

    /** Whether a dialog or the palette is open, for the mouse's Back: it closes that instead of leaving the page. */
    val modalOpen: Boolean get() = paletteOpen || Modals.any

    /** Closes what is on top - the palette is drawn over the dialogs - false when nothing is open. */
    fun closeModal(): Boolean {
        if (paletteOpen) {
            paletteOpen = false
            return true
        }
        return Modals.closeTop()
    }

    // ---- Genres --------------------------------------------------------------------

    /** Every genre in the library with how many songs carry it, commonest first. */
    val genres: List<Pair<String, Int>>
        get() = tracks
            .flatMap { Genres.split(it.genre) }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> { it.value }
                    .thenBy { it.key.lowercase(Locale.ROOT) }
            )
            .map { it.key to it.value }

    /** How many songs carry no genre at all, which is what the bulk tool is for. */
    val ungenred: Int get() = tracks.count { Genres.split(it.genre).isEmpty() }

    /**
     * The songs behind something typed into the genre box.
     *
     * A bare word is tried as a genre first, because that is what the box is
     * for. If nothing carries that genre it falls back to an ordinary search,
     * so typing an artist or an album there still does the obvious thing rather
     * than nothing at all. Anything with a field in it - rating:4+, year:2020+ -
     * is passed straight through, so a genre can be narrowed down as well.
     */
    fun promptTracks(prompt: String): List<DesktopTrack> {
        val text = prompt.trim()
        if (text.isEmpty()) return emptyList()
        if (!text.contains(':')) {
            val asGenre = SearchQuery.of("genre:\"" + text + "\"")
            val byGenre = tracks.filter { matchesQuery(asGenre, it) }
            if (byGenre.isNotEmpty()) return byGenre
        }
        val free = SearchQuery.of(text)
        return if (free.isEmpty) emptyList() else tracks.filter { matchesQuery(free, it) }
    }

    var genreNote by mutableStateOf<String?>(null)

    fun dismissGenreNote() { genreNote = null }

    fun playPrompt(prompt: String) {
        val list = promptTracks(prompt)
        if (list.isEmpty()) {
            genreNote = "Nothing in the library matches \"${prompt.trim()}\"."
            return
        }
        play(list.first(), list)
        genreNote = "Playing ${list.size} songs."
    }

    /** Freezes what a prompt matches right now into an ordinary playlist. */
    fun savePrompt(prompt: String) {
        val list = promptTracks(prompt)
        if (list.isEmpty()) {
            genreNote = "Nothing in the library matches \"${prompt.trim()}\"."
            return
        }
        val name = prompt.trim().replaceFirstChar { it.titlecase(Locale.ROOT) }
        createPlaylist(name, list)
        genreNote = "Saved \"$name\" with ${list.size} songs."
    }

    // ---- Lists that keep themselves ---------------------------------------------

    var smartPlaylists by mutableStateOf<List<StoredSmartPlaylist>>(emptyList())
        private set

    var smartNote by mutableStateOf<String?>(null)

    fun dismissSmartNote() { smartNote = null }

    fun refreshSmartPlaylists() {
        scope.launch { smartPlaylists = io { store.smartPlaylists() } }
    }

    /** The songs a rule picks out right now, in the library's own order. */
    fun smartTracks(rule: String): List<DesktopTrack> {
        val query = SearchQuery.of(rule)
        if (query.isEmpty) return emptyList()
        return tracks.filter { matchesQuery(query, it) }
    }

    fun createSmartPlaylist(name: String, rule: String) {
        val cleanName = name.trim().ifBlank { "Smart list" }
        val cleanRule = rule.trim()
        if (cleanRule.isEmpty()) {
            smartNote = "A smart list needs a rule - try rating:4+ or year:2015-2020."
            return
        }
        scope.launch {
            io { store.createSmart(cleanName, cleanRule) }
            smartPlaylists = io { store.smartPlaylists() }
            smartNote = "\"$cleanName\" holds ${smartTracks(cleanRule).size} songs."
        }
    }

    fun updateSmartPlaylist(playlist: StoredSmartPlaylist, name: String, rule: String) {
        val cleanRule = rule.trim()
        if (cleanRule.isEmpty()) return
        scope.launch {
            io { store.updateSmart(playlist.id, name.trim().ifBlank { playlist.name }, cleanRule) }
            smartPlaylists = io { store.smartPlaylists() }
        }
    }

    fun deleteSmartPlaylist(playlist: StoredSmartPlaylist) {
        scope.launch {
            io { store.deleteSmart(playlist.id) }
            smartPlaylists = io { store.smartPlaylists() }
        }
    }

    fun playSmart(playlist: StoredSmartPlaylist) {
        val list = smartTracks(playlist.rule)
        if (list.isEmpty()) {
            smartNote = "\"${playlist.name}\" matches nothing right now."
            return
        }
        play(list.first(), list)
    }

    // ---- Backups --------------------------------------------------------------

    var backupNote by mutableStateOf<String?>(null)
        private set

    var backups by mutableStateOf<List<File>>(emptyList())
        private set

    var missingBackupTracks by mutableStateOf<List<MissingBackupTrack>>(emptyList())
        private set

    var showMissingBackupDialog by mutableStateOf(false)

    fun refreshBackups() {
        scope.launch {
            backups = io { Backup.existing() }
        }
    }

    fun backUpNow() {
        scope.launch {
            val file = io { Backup.take(store, settings, tracks) }
            refreshBackups()
            backupNote = "Saved ${file.name} (full backup)."
        }
    }

    fun restoreBackup(file: File) {
        scope.launch {
            val snapshot = io { Backup.read(file) }
            if (snapshot == null) {
                backupNote = "${file.name} could not be read."
                return@launch
            }
            val currentTracks = tracks
            val result = io {
                val existingLibraryKeys = currentTracks.mapTo(HashSet()) { it.file.canonicalKey() }
                val plan = BackupTrackMatcher.matchSnapshot(snapshot, currentTracks)
                Backup.restore(store, settings, snapshot, plan, existingLibraryPaths = existingLibraryKeys)
            }
            if (result.autoAddedFiles.isNotEmpty()) {
                val added = FolderLibrary.readFiles(result.autoAddedFiles)
                if (added.isNotEmpty()) {
                    val merged = io {
                        val addedKeys = added.mapTo(HashSet()) { it.file.canonicalKey() }
                        (tracks.filterNot { it.file.canonicalKey() in addedKeys } + added)
                            .distinctBy { it.file.canonicalKey() }
                            .sortedWith(FolderLibrary.ORDER)
                    }
                    tracks = merged
                }
            }
            val foldersBefore = folders
            reloadSettingsFromPrefs()
            reconcileStaleDbPaths(tracks, refreshUi = false)
            if (folders != foldersBefore) {
                watcher.watch(roots())
                rescan()
            }
            refreshPlaylists()
            refreshSmartPlaylists()
            refreshAggregates()
            refreshRecentlyPlayed()
            refreshStats()
            loadWallpaper()
            missingBackupTracks = result.missingTracks
            if (result.missingTracks.isNotEmpty()) {
                showMissingBackupDialog = true
            }
            backupNote = "Restored ${result.summary} from ${file.name}."
        }
    }

    /**
     * Reconciles any missing/cross-OS stale paths left behind in SQLite (for example `G:\songs\...`
     * rows from an earlier unmapped backup import) against [currentTracks], deduplicating plays,
     * playlists, and favourites onto the active library tracks.
     */
    private suspend fun reconcileStaleDbPaths(
        currentTracks: List<DesktopTrack>,
        refreshUi: Boolean = true
    ): Int {
        if (currentTracks.isEmpty()) return 0
        val mapping = io {
            val libPaths = currentTracks.mapTo(HashSet()) { it.file.absolutePath }
            val allDbPaths = store.allReferencedPaths()
            val stale = allDbPaths.filter { p -> p !in libPaths && !File(p).isFile }
            if (stale.isEmpty()) return@io emptyMap()
            val meta = store.backupTrackMeta()
            val matched = BackupTrackMatcher.matchPaths(stale, currentTracks, meta)
            matched.mapValues { it.value.file.absolutePath }
                .filter { (oldPath, newPath) -> oldPath != newPath && newPath in libPaths }
        }
        if (mapping.isEmpty()) return 0

        val remapped = io { store.remapPaths(mapping) }
        if (remapped > 0) {
            missingBackupTracks = missingBackupTracks.filterNot { it.originalPath in mapping.keys }
            if (refreshUi) {
                refreshPlaylists()
                refreshRecentlyPlayed()
                refreshStats()
            }
        }
        return remapped
    }

    /**
     * Links [chosenFile] to an unresolved [originalPath] from an imported backup,
     * moving all play history, favourites, ratings, playlists, lyrics, and FX over
     * and adding the file to the library.
     */
    fun relinkMissingTrack(originalPath: String, chosenFile: File) {
        if (!chosenFile.isFile || !AudioTypes.isProbablyAudio(null, chosenFile.name)) return
        val activeRoots = roots()
        val currentTracks = tracks
        scope.launch {
            val (existingTrack, insideRoots) = io {
                val fileKey = chosenFile.canonicalKey()
                val existing = currentTracks.firstOrNull { it.file.canonicalKey() == fileKey }
                existing to isInsideRoots(chosenFile, activeRoots)
            }
            val targetPath = existingTrack?.file?.absolutePath ?: chosenFile.absolutePath
            io {
                store.inTransaction {
                    store.remapPath(originalPath, targetPath)
                    if (existingTrack == null && !insideRoots) {
                        store.addLinkedFile(targetPath)
                    }
                }
            }
            val displayTitle = if (existingTrack != null) {
                existingTrack.title
            } else {
                val added = FolderLibrary.readFiles(listOf(chosenFile))
                if (added.isNotEmpty()) {
                    val merged = io {
                        val addedKeys = added.mapTo(HashSet()) { it.file.canonicalKey() }
                        (tracks.filterNot { it.file.canonicalKey() in addedKeys } + added)
                            .distinctBy { it.file.canonicalKey() }
                            .sortedWith(FolderLibrary.ORDER)
                    }
                    tracks = merged
                }
                added.firstOrNull()?.title ?: chosenFile.nameWithoutExtension
            }
            missingBackupTracks = missingBackupTracks.filterNot { it.originalPath == originalPath }
            refreshPlaylists()
            refreshAggregates()
            refreshRecentlyPlayed()
            refreshStats()
            dropNote = "Linked \"$displayTitle\" to your stats and library."
        }
    }

    /**
     * Scans [dir] for audio files matching any currently missing backup songs,
     * remapping matches automatically and optionally adding [dir] as a library folder.
     */
    fun scanFolderForMissingTracks(dir: File, alsoAddFolderToLibrary: Boolean = true) {
        if (!dir.isDirectory || missingBackupTracks.isEmpty()) return
        val activeRoots = roots()
        val currentTracks = tracks
        val currentMissing = missingBackupTracks
        scope.launch {
            val found = FolderLibrary.scan(listOf(dir))
            val matched = io {
                val meta = store.backupTrackMeta()
                BackupTrackMatcher.matchMissing(currentMissing, found, meta)
            }
            if (matched.isNotEmpty()) {
                val updatedTracks = io {
                    val byCanon = currentTracks.associateBy { it.file.canonicalKey() }
                    val remapMap = LinkedHashMap<String, String>(matched.size)
                    val toLink = mutableListOf<String>()
                    val toAdd = mutableListOf<DesktopTrack>()
                    for ((oldPath, track) in matched) {
                        val key = track.file.canonicalKey()
                        val existing = byCanon[key]
                        val targetPath = existing?.file?.absolutePath ?: track.file.absolutePath
                        remapMap[oldPath] = targetPath
                        if (!alsoAddFolderToLibrary && existing == null) {
                            if (!isInsideRoots(track.file, activeRoots)) toLink += targetPath
                            toAdd += track
                        }
                    }
                    store.inTransaction {
                        store.remapPaths(remapMap)
                        for (path in toLink.distinct()) {
                            store.addLinkedFile(path)
                        }
                    }
                    if (!alsoAddFolderToLibrary && toAdd.isNotEmpty()) {
                        val newTracks = toAdd.distinctBy { it.file.canonicalKey() }
                        val newKeys = newTracks.mapTo(HashSet()) { it.file.canonicalKey() }
                        (currentTracks.filterNot { it.file.canonicalKey() in newKeys } + newTracks)
                            .distinctBy { it.file.canonicalKey() }
                            .sortedWith(FolderLibrary.ORDER)
                    } else {
                        null
                    }
                }
                if (updatedTracks != null) tracks = updatedTracks
                missingBackupTracks = missingBackupTracks.filterNot { it.originalPath in matched.keys }
                refreshPlaylists()
                refreshAggregates()
                refreshRecentlyPlayed()
                refreshStats()
            }
            if (alsoAddFolderToLibrary) {
                addFolder(dir)
            }
            backupNote = if (matched.isNotEmpty()) {
                "Matched ${matched.size} missing song${if (matched.size == 1) "" else "s"} in ${dir.name}."
            } else {
                "No missing backup songs matched files in ${dir.name}."
            }
        }
    }

    /**
     * Removes an unlocated/missing song entry from listening stats, playlists,
     * favourites, and backup metadata.
     */
    fun removeMissingTrack(path: String) {
        if (path.isBlank()) return
        scope.launch {
            io { store.forgetPaths(listOf(path)) }
            missingBackupTracks = missingBackupTracks.filterNot { it.originalPath == path }
            refreshPlaylists()
            refreshAggregates()
            refreshRecentlyPlayed()
            refreshStats()
            dropNote = "Removed missing song from stats."
        }
    }

    private fun reloadSettingsFromPrefs() {
        folders = settings.folders
        sort = SortMode.entries.firstOrNull { it.name == settings.librarySort } ?: SortMode.ARTIST
        levellingState.value = settings.levelling
        engine.trackGain = gainFor(engine.status.value.track)
        dspBypassState.value = settings.dspBypass
        engine.effects.dspBypass = settings.dspBypass
        deviceConnectState.value = AudioDeviceConnectAction.fromName(settings.deviceConnectAction)
        deviceDisconnectState.value = AudioDeviceDisconnectAction.fromName(settings.deviceDisconnectAction)
        volumeState.value = settings.volume
        pushVolume()
        duckEnabledState.value = settings.duckEnabled
        duckKeyState.value = DuckKey.fromName(settings.duckKeyName)
        duckPercentState.value = settings.duckPercent
        applyDuckBinding()
        shuffleState.value = settings.shuffle
        repeatState.value = RepeatMode.fromName(settings.repeat)
        mouseButtonsState.value = MouseButtonsMode.fromName(settings.mouseButtons)
        tipsSeenState.value = settings.tipsSeen
        railMoreState.value = settings.railMoreOpen
        ThemeColors.decode(settings.customTheme)?.let(Palette::setCustom)
        Palette.setStars(ThemeColors.parse(settings.backdropColor))
        Palette.setLyricsActive(ThemeColors.parse(settings.lyricsActiveColor))
        Palette.setLyricsInactive(ThemeColors.parse(settings.lyricsInactiveColor))
        Palette.use(AccentChoice.fromName(settings.accentName))
        Glass.on = settings.glass
        Glass.seeThrough = settings.glassSeeThrough.coerceIn(0f, 1f)
        Glass.colourful = settings.glassRainbow
        Glass.refractiveLens = settings.glassRefractive
        Notes.on = settings.hoverNotes
        Advanced.on = settings.advancedMode
        UiScale.factor = settings.uiScale.coerceIn(UI_SCALES.first().second, UI_SCALES.last().second)
        coverColoursState.value = settings.coverColours
        backdropState.value = BackdropStyle.fromName(settings.backdrop)
        graphicsRendererState.value = GraphicsRendererMode.fromName(settings.graphicsRenderer)
        unfocusedBackdropState.value = UnfocusedBackdropMode.fromName(settings.unfocusedBackdrop)
        reactiveModeState.value = ReactiveMode.fromName(settings.reactiveMode)
        reactiveIntensityState.value = ReactiveIntensity.fromName(settings.reactiveIntensity)
        ballCoverState.value = settings.ballCover
        wallpaperDimState.value = settings.wallpaperDim
        sleepFadeState.value = settings.sleepFade
        mediaKeysState.value = settings.mediaKeys
        ignoreExternalPauseState.value = settings.ignoreExternalPause
        notifySongsState.value = settings.notifySongs
        updateNoticeState.value = settings.updateNotice
        crossfadeState.value = settings.crossfadeMs / 1000
        engine.crossfadeMs = settings.crossfadeMs
        weatherPlace = settings.weatherPlace
        discordState.value = settings.discord
        discordId = settings.discordId
        discordCoverState.value = settings.discordCover
        keepInTrayState.value = settings.keepInTray
        trayMiniPlayerState.value = settings.trayMiniPlayer
        followCover(engine.status.value.track)
        applyDiscord()
    }

    fun revealBackups() = Explorer.reveal(Backup.folder)

    // ---- Cross-device LAN Sync & Listening Party (PC <-> Android & PC <-> PC) ----

    var lanSyncRunning by mutableStateOf(false)
        private set
    var lanSyncAddress by mutableStateOf("")
        private set
    var lanSyncPin by mutableStateOf("")
        private set
    var lanSyncNote by mutableStateOf<String?>(null)
        private set
    var lanSyncBusy by mutableStateOf(false)
        private set

    var partyHosting by mutableStateOf(false)
        private set
    var partyAllowGuestControl by mutableStateOf(false)
        private set
    var partyHostListeners by mutableStateOf<List<PartyListener>>(emptyList())
        private set
    var partyDiscovered by mutableStateOf<List<DiscoveredParty>>(emptyList())
        private set
    var partyScanning by mutableStateOf(false)
        private set

    private val lastPartyAddressState = mutableStateOf(settings.lastPartyAddress)
    var lastPartyAddress: String
        get() = lastPartyAddressState.value
        set(value) {
            lastPartyAddressState.value = value
            settings.lastPartyAddress = value
        }

    private var lanSyncExplicitlyStarted = false
    private val lanSyncLock = Any()

    val partyClient = DesktopPartyClient()

    private val partyHost: ListeningPartyHost = ListeningPartyHost(
        hostName = { "Lucense Desktop (${Platform.systemName})" },
        addressProvider = { lanSyncServer.address },
        currentTrack = { engine.status.value.track },
        nextTrack = { followingTrack() },
        isPlaying = { engine.status.value.playing },
        positionMs = { engine.exactPositionMs() },
        playbackSpeed = { engine.effects.speed },
        coverBytesProvider = { track ->
            kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { Covers.bytes(track) }
        },
        onCommand = { cmd -> scope.launch { applyPartyHostCommand(cmd) } },
        onListenersChanged = { list -> scope.launch { partyHostListeners = list } }
    )

    private val lanSyncServer: LanSyncServer = LanSyncServer(::handleLanSync, partyHost)

    fun toggleLanSync() {
        if (lanSyncExplicitlyStarted) {
            lanSyncExplicitlyStarted = false
            if (partyHosting) {
                lanSyncNote = "LAN Sync stopped (server stays active while hosting Listening Party)."
            } else {
                lanSyncServer.stop()
                lanSyncRunning = false
                lanSyncAddress = ""
                lanSyncPin = ""
                lanSyncNote = "LAN Sync stopped."
            }
            return
        }
        if (lanSyncServer.running) {
            lanSyncExplicitlyStarted = true
            lanSyncRunning = true
            lanSyncAddress = lanSyncServer.address
            lanSyncPin = lanSyncServer.pin
            lanSyncNote = "Ready on local Wi-Fi. Connect from Lucense Android or another PC."
            return
        }
        scope.launch {
            val started = io { lanSyncServer.start() }
            started.onSuccess { (addr, pin) ->
                lanSyncExplicitlyStarted = true
                lanSyncRunning = true
                lanSyncAddress = addr
                lanSyncPin = pin
                lanSyncNote = "Ready on local Wi-Fi. Connect from Lucense Android or another PC."
            }.onFailure { err ->
                lanSyncRunning = false
                lanSyncNote = "Could not start LAN Sync: ${err.message ?: "unknown error"}"
            }
        }
    }

    fun startPartyHosting() {
        if (partyClient.state.value.connected || partyClient.state.value.connecting) {
            partyClient.leave()
        }
        if (lanSyncServer.running) {
            partyHost.allowGuestControl = partyAllowGuestControl
            partyHost.start()
            partyHosting = true
            lanSyncRunning = true
            lanSyncAddress = lanSyncServer.address
            lanSyncPin = lanSyncServer.pin
            return
        }
        scope.launch {
            val started = io { lanSyncServer.start() }
            started.onSuccess { (addr, pin) ->
                lanSyncRunning = true
                lanSyncAddress = addr
                lanSyncPin = pin
                partyHost.allowGuestControl = partyAllowGuestControl
                partyHost.start()
                partyHosting = true
            }.onFailure { err ->
                partyHosting = false
                lanSyncNote = "Could not start Listening Party: ${err.message ?: "unknown error"}"
            }
        }
    }

    fun stopPartyHosting() {
        partyHost.stop()
        partyHosting = false
        partyHostListeners = emptyList()
        if (!lanSyncExplicitlyStarted && lanSyncServer.running) {
            lanSyncServer.stop()
            lanSyncRunning = false
            lanSyncAddress = ""
            lanSyncPin = ""
        }
    }

    fun setPartyGuestControl(allowed: Boolean) {
        partyAllowGuestControl = allowed
        partyHost.allowGuestControl = allowed
        partyHost.bumpRevision()
    }

    fun joinListeningParty(address: String, pin: String, displayName: String) {
        if (partyHosting) stopPartyHosting()
        if (engine.status.value.playing) {
            engine.setPlaying(false)
            tellDiscord()
            rememberPlace()
        }
        stopPreview()
        lastPartyAddress = address.trim()
        val factor = if (ducked) (100 - duckPercent) / 100f else 1f
        partyClient.setVolume(Volume.gainFor(volume) * factor)
        partyClient.setOutputs(outputs.filter { it.name in selectedOutputs })
        partyClient.join(address, pin, displayName)
    }

    fun leaveListeningParty() {
        partyClient.leave()
    }

    fun scanListeningParties() {
        if (partyScanning) return
        partyScanning = true
        scope.launch {
            val found = io { LanPartyScanner.scan() }
            partyDiscovered = found
            partyScanning = false
        }
    }

    private fun applyPartyHostCommand(cmd: PartyCommand) {
        when (cmd.action) {
            PartyAction.TOGGLE_PLAY -> togglePlay()
            PartyAction.PLAY -> if (!engine.status.value.playing) togglePlay()
            PartyAction.PAUSE -> if (engine.status.value.playing) togglePlay()
            PartyAction.NEXT -> next()
            PartyAction.PREVIOUS -> previous()
            PartyAction.SEEK -> {
                if (engine.status.value.track != null) {
                    val dur = engine.status.value.durationMs
                    val clamped = if (dur > 0L) cmd.positionMs.coerceIn(0L, (dur - 1_000L).coerceAtLeast(0L)) else cmd.positionMs.coerceAtLeast(0L)
                    engine.seekTo(clamped)
                    tellDiscord()
                    partyHost.bumpRevision()
                }
            }
        }
    }

    /** Direct PC <-> PC sync client: exchanges snapshots with another running Lucense Desktop. */
    fun syncWithPeerPc(address: String, pin: String) {
        if (lanSyncBusy) return
        val cleanAddr = address.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        val cleanPin = pin.trim()
        if (!cleanAddr.contains(':') || cleanPin.length != 6) {
            lanSyncNote = "Enter peer PC address (IP:port) and 6-digit PIN."
            return
        }
        lanSyncBusy = true
        lanSyncNote = "Syncing with $cleanAddr…"
        scope.launch {
            val result = io {
                runCatching {
                    val outgoing = buildLanSyncSnapshot()
                    val url = java.net.URI("http://$cleanAddr${LanSyncProtocol.PATH_SYNC}").toURL()
                    val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                        requestMethod = "POST"
                        doOutput = true
                        connectTimeout = 8_000
                        readTimeout = 15_000
                        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                        setRequestProperty(LanSyncProtocol.HEADER_PIN, cleanPin)
                    }
                    val body = try {
                        conn.outputStream.use { it.write(outgoing.toJson().toByteArray(Charsets.UTF_8)) }
                        val code = conn.responseCode
                        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                        if (code !in 200..299) error(text.ifBlank { "Sync failed (HTTP $code)" })
                        text
                    } finally {
                        conn.disconnect()
                    }
                    val incoming = LanSyncSnapshot.fromJson(body) ?: error("Peer PC returned unreadable data.")
                    handleLanSync(incoming).second
                }
            }
            lanSyncBusy = false
            result.onSuccess { note -> lanSyncNote = note }
                .onFailure { err -> lanSyncNote = err.message ?: "Could not reach peer PC." }
        }
    }

    private fun buildLanSyncSnapshot(): LanSyncSnapshot {
        val currentTracks = tracks
        val byPath = currentTracks.associateBy { it.file.absolutePath }
        val finalFavs = store.favourites()
        val finalRatings = store.ratings()
        val playCounts = store.playCountByPath()
        val listened = store.listenTimeByPath()
        val finalPlaylists = store.playlists()

        val trackMetas = currentTracks.map { t ->
            val path = t.file.absolutePath
            SyncTrackMeta(
                artist = t.displayArtist,
                title = t.title,
                favorite = path in finalFavs,
                rating = finalRatings[path] ?: 0,
                playCount = playCounts[path] ?: 0,
                listenedMs = listened[path] ?: 0L
            )
        }
        val playlistSnapshots = finalPlaylists.map { pl ->
            val items = store.playlistPaths(pl.id).mapNotNull { path ->
                byPath[path]?.let { SyncTrackKey(it.displayArtist, it.title) }
            }
            SyncPlaylist(pl.name, items)
        }
        return LanSyncSnapshot(
            deviceName = "Lucense Desktop (${Platform.systemName})",
            tracks = trackMetas,
            playlists = playlistSnapshots
        )
    }

    private fun handleLanSync(incoming: LanSyncSnapshot): Pair<LanSyncSnapshot, String> = synchronized(lanSyncLock) {
        val currentTracks = tracks
        val byKey = currentTracks.groupBy { LanSyncProtocol.normalizeKey(it.displayArtist, it.title) }
        val currentFavs = store.favourites()
        val currentRatings = store.ratings()
        val existingByName = store.playlists().associateBy { it.name.trim().lowercase() }

        var matched = 0
        var favsAdded = 0
        var ratingsAdded = 0
        var playlistsUpdated = 0

        for (meta in incoming.tracks) {
            val local = byKey[meta.normalized]?.firstOrNull() ?: continue
            val path = local.file.absolutePath
            matched++
            if (meta.favorite && path !in currentFavs) {
                store.setFavourite(path, true)
                favsAdded++
            }
            if (meta.rating > 0 && (currentRatings[path] ?: 0) == 0) {
                store.setRating(path, meta.rating.coerceIn(1, 5))
                ratingsAdded++
            }
        }
        for (pl in incoming.playlists) {
            val cleanName = pl.name.trim()
            if (cleanName.isEmpty()) continue
            val paths = pl.tracks.mapNotNull { byKey[it.normalized]?.firstOrNull()?.file?.absolutePath }.distinct()
            if (paths.isEmpty()) continue
            val existing = existingByName[cleanName.lowercase()]
            if (existing == null) {
                val id = store.createPlaylist(cleanName)
                store.addToPlaylist(id, paths)
                playlistsUpdated++
            } else {
                val currentPaths = store.playlistPaths(existing.id).toSet()
                val missing = paths.filter { it !in currentPaths }
                if (missing.isNotEmpty()) {
                    store.addToPlaylist(existing.id, missing)
                    playlistsUpdated++
                }
            }
        }

        val finalFavs = store.favourites()
        val finalRatings = store.ratings()
        val outgoing = buildLanSyncSnapshot()
        val note = "Synced with ${incoming.deviceName}: $matched matched · +$favsAdded favs, +$ratingsAdded ratings, +$playlistsUpdated playlists updated."
        scope.launch {
            favourites = finalFavs
            ratings = finalRatings
            refreshPlaylists()
            refreshAggregates()
            lanSyncNote = note
        }
        outgoing to note
    }

    // ---- System compatibility & diagnostics ---------------------------------

    val compat: DesktopCompatibilityFacade by lazy {
        DesktopCompatibilityFacade(
            engine = engine,
            outputsProvider = { outputs },
            selectedOutputsProvider = { selectedOutputs },
            mediaKeysActive = { mediaKeysEnabled },
            ignoreExternalPause = { ignoreExternalPause },
            smtcActive = { windowsSmtc?.running == true },
            macMediaActive = { macMediaControls?.running == true }
        )
    }

    var diagnosticsReport by mutableStateOf<SystemDiagnosticsReport?>(null)
        private set

    var diagnosticsCopied by mutableStateOf(false)
        private set

    fun refreshDiagnostics() {
        scope.launch {
            diagnosticsReport = io { compat.diagnostics() }
            diagnosticsCopied = false
        }
    }

    fun copyDiagnosticsToClipboard() {
        val report = diagnosticsReport ?: compat.diagnostics().also { diagnosticsReport = it }
        runCatching {
            val clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard
            clipboard.setContents(java.awt.datatransfer.StringSelection(report.toPlainText()), null)
            diagnosticsCopied = true
        }
    }

    private var knownAudioDevices: Set<String>? = null
    private var mutedByDeviceDisconnect: Boolean = false

    fun refreshOutputs(reopenDefaultIfPlaying: Boolean = false, reopenActiveIfPlaying: Boolean = false) {
        scope.launch {
            val found = io { AudioDevices.outputs() }
            val currentDevices = io { compat.detectAudioDeviceIds(found) }
            val delta = AudioDeviceTracker.diff(knownAudioDevices, currentDevices)
            knownAudioDevices = currentDevices

            val previousSelected = selectedOutputs
            outputs = found
            val kept = previousSelected.filter { name -> found.any { it.name == name } }
            var next = kept.ifEmpty { listOf(found.first().name) }

            if (delta.connected.isNotEmpty()) {
                when (deviceConnectAction) {
                    AudioDeviceConnectAction.DO_NOTHING -> Unit
                    AudioDeviceConnectAction.SWITCH_ONLY, AudioDeviceConnectAction.RESUME -> {
                        if (mutedByDeviceDisconnect) {
                            mutedByDeviceDisconnect = false
                            if (volume <= 0.001f) toggleMute()
                        }
                        val newMixerName = delta.connected
                            .asSequence()
                            .filter { it.startsWith("mixer:") }
                            .map { it.removePrefix("mixer:") }
                            .firstOrNull { name ->
                                found.any { it.name == name } && !isVirtualOrDisplayEndpoint(name)
                            }
                        if (newMixerName != null) {
                            next = listOf(newMixerName)
                        }
                    }
                }
            }

            val selectionChanged = next != previousSelected
            selectedOutputs = next
            if (selectionChanged) {
                applyOutputs()
            } else if ((reopenActiveIfPlaying || (reopenDefaultIfPlaying && "System default" in next)) &&
                !(delta.connected.isNotEmpty() && deviceConnectAction == AudioDeviceConnectAction.DO_NOTHING)
            ) {
                engine.reopenIfPlaying()
            }

            if (delta.connected.isNotEmpty() && deviceConnectAction == AudioDeviceConnectAction.RESUME) {
                val status = engine.status.value
                val hadRealDevice = delta.connected.any { id ->
                    !id.startsWith("mixer:") || !isVirtualOrDisplayEndpoint(id.removePrefix("mixer:"))
                }
                if (hadRealDevice && status.track != null && !status.playing) {
                    System.err.println("Lucense: resuming playback after new audio device connected")
                    togglePlay()
                }
            } else if (delta.disconnected.isNotEmpty()) {
                // Only react to a disconnect if the user's active output was actually removed
                // (or when routing through System default where the active sink may have moved).
                val activeDisconnected = "System default" in previousSelected ||
                    kept.size < previousSelected.size ||
                    previousSelected.any { name -> "mixer:$name" in delta.disconnected }
                if (activeDisconnected) {
                    when (deviceDisconnectAction) {
                        AudioDeviceDisconnectAction.PAUSE -> {
                            if (engine.status.value.playing) {
                                System.err.println("Lucense: pausing playback after audio device disconnected")
                                togglePlay()
                            }
                        }
                        AudioDeviceDisconnectAction.KEEP_PLAYING -> {
                            if ("System default" in next) engine.reopenIfPlaying()
                        }
                        AudioDeviceDisconnectAction.MUTE -> {
                            if (volume > 0.001f) {
                                mutedByDeviceDisconnect = true
                                toggleMute()
                            }
                            if ("System default" in next) engine.reopenIfPlaying()
                        }
                    }
                }
            }
        }
    }

    private fun isVirtualOrDisplayEndpoint(name: String): Boolean {
        if (DesktopEnvironmentDetector.classifyDesktopDevice(name) == AudioDeviceKind.HDMI) return true
        val lower = name.lowercase()
        return "virtual" in lower ||
            "steam streaming" in lower ||
            "nvidia broadcast" in lower ||
            "oculus" in lower ||
            "vb-audio" in lower ||
            "virtual audio cable" in lower
    }

    private val audioHotplug = DesktopAudioHotplugMonitor { defaultSinkChanged ->
        refreshOutputs(reopenDefaultIfPlaying = defaultSinkChanged)
    }

    private val wakeMonitor = SystemWakeMonitor { gapMs ->
        System.err.println("Lucense: system resume detected after ${gapMs}ms sleep; refreshing audio outputs")
        refreshOutputs(reopenDefaultIfPlaying = true, reopenActiveIfPlaying = true)
    }

    // ---- Lifecycle ----------------------------------------------------------

    fun start() {
        engine.effects.dspBypass = dspBypass
        applyOutputs()
        // Enumerate audio mixers off the UI thread so startup isn't blocked by DirectSound/ALSA probing.
        scope.launch {
            val found = io { AudioDevices.outputs() }
            knownAudioDevices = io { compat.detectAudioDeviceIds(found) }
            outputs = found
            selectedOutputs = settings.outputs.filter { name -> found.any { it.name == name } }
                .ifEmpty { listOf(found.first().name) }
            applyOutputs()
            if (Platform.isLinux && settings.outputRate == 0) {
                io { AudioDevices.detectServerRate() }?.let { detected ->
                    if (detected != settings.cachedServerRate) settings.cachedServerRate = detected
                }
            }
            if (stemSplitterEnabled) refreshAiSplitterStatus()
        }
        audioHotplug.start()
        wakeMonitor.start()
        macPowerManager?.start()
        pushVolume()
        engine.crossfadeMs = settings.crossfadeMs
        applyDuckBinding()
        // Bind OS media controls, Discord presence, and update result check off the UI thread.
        startMediaKeysAsync()
        applyDiscord()
        refreshRecentlyPlayed()
        scope.launch {
            io { updater.startup() }?.let { announcer.showResult(it, updater.lastResultOk != false) }
        }
        refreshBackups()
        watcher.watch(roots())
        rescan()
        refreshPlaylists()
        refreshSmartPlaylists()
        loadWallpaper()
        loadUserAvatar()
        // Stagger non-critical startup housekeeping so first frame & library scan have zero contention.
        scope.launch {
            delay(1_000L)
            refreshFileTypes()
            refreshTools()
            downloader.updateYtDlpIfStale()
            refreshWeather()
            announcer.launchLookup()
            diagnosticsReport = io { compat.diagnostics() }
        }
    }

    fun release() {
        // Release the single-instance socket first so an immediate relaunch never connects to this dying JVM.
        com.exo.musicplayer.desktop.system.SingleInstance.stop()
        partyHost.stop()
        partyClient.release()
        lanSyncServer.stop()
        audioHotplug.stop()
        wakeMonitor.stop()
        macPowerManager?.stop()
        presence.stop()
        watcher.stop()
        preview.release()
        aiSplitterJob?.cancel()
        aiSeparator.shutdown()
        aiSeparator.cancel()
        downloader.stopAll()
        YouTubeAhead.clear()
        ProxyRelay.stop()
        rememberPlace(syncQueue = true)
        mediaKeys.unbind()
        windowsSmtc?.stop()
        macMediaControls?.stop()
        hotkey.unbind()
        // Close MPRIS D-Bus cleanly on Linux so dbus-java's non-daemon threads never leave a zombie JVM.
        mpris?.stop()
        songNotifications?.close()
        // The song playing as the app closes counts as listened to as well.
        // closeListenEvent writes from a coroutine, which never got to run
        // before the store below was closed; this writes it first.
        closeListenEventNow()
        engine.release()
        store.close()
    }

    /**
     * [closeListenEvent] for when nothing will run afterwards: quitting. Only a
     * play whose row is already written can be finished - one that started a
     * moment ago has no row yet, and nothing worth keeping.
     */
    private fun closeListenEventNow() {
        val open = openPlay ?: return
        openPlay = null
        if (!open.rowId.isCompleted) return
        val id = runCatching { runBlocking { open.rowId.await() } }.getOrNull() ?: return
        if (id >= 0) runCatching { store.updateListened(id, engine.status.value.positionMs) }
    }

    private companion object {
        /** Songs in a row that wouldn't stream before a list stops trying. */
        const val STREAM_FAILURES_TO_STOP = 3

        /** How long the Discord ID box has to sit still before Discord is told. */
        const val DISCORD_ID_SETTLE_MS = 700L

        /** Covers kept as files for the Linux desktop's media controls. */
        const val DESKTOP_COVERS_KEPT = 20

        /** A kept YouTube address that plays nothing is read again only if it is at least this old. */
        const val READ_AGAIN_AFTER_MS = 30_000L

        /** How many of Your YouTube's songs, and of an opened mix's, are read ahead. */
        const val FOR_YOU_AHEAD = 10
        const val MIX_AHEAD = 5

        /** How many of the Identify → YouTube search results are read ahead: the ones in view. */
        const val SEARCH_AHEAD = 6
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }
}

/** How many songs the cover and tag tools look up at once. */
private const val SONGS_AT_ONCE = 8

/** Workers for local CPU/disk-bound bulk tools (Levels, Repair, Folders). */
private val LOCAL_WORKERS: Int = Runtime.getRuntime().availableProcessors().coerceIn(4, 8)

/** A breath between one worker's online lookups, skipped on local ALREADY_HAD hits. */
private const val BULK_PACE_MS = 100L

/**
 * How many songs the Lyrics tool looks up at once. Kept moderate so proxied
 * connections and free lyrics APIs (LRCLIB, lyrics.ovh) don't saturate and time out.
 */
private const val LYRICS_AT_ONCE = 4

/** The tools that ask services online. */
private val ONLINE = setOf(BulkKind.COVERS, BulkKind.TAGS, BulkKind.LYRICS, BulkKind.IDENTIFY)

/** The tools whose whole point is writing names into the files, which "Write tags" being off forbids. */
private val WRITES_TAGS = setOf(BulkKind.TAGS, BulkKind.FOLDERS, BulkKind.IDENTIFY)

/** The tools that rewrite audio files on disk and therefore need a library rescan afterwards. */
private val RESCANS_FILES = setOf(BulkKind.TAGS, BulkKind.IDENTIFY, BulkKind.REPAIR, BulkKind.FOLDERS)

/**
 * How long one song's tag lookup may take. Every track goes through the tag
 * tool, not only the ones missing something, so a slow service is cut off
 * sooner than for covers.
 */
private const val TAGS_GIVE_UP_MS = 10_000L

/** How long the sleep timer spends fading out before it pauses. */
private const val SLEEP_FADE_MS = 30_000L

/** How far into a song the previous button restarts it rather than going back. */
private const val RESTART_WINDOW_MS = 4_000L

/** What Lucense will open when Windows hands it a file. */
private val PLAYABLE = setOf(
    "mp3", "m4a", "mp4", "m4b", "flac", "wav", "ogg", "oga", "opus", "aac", "wma", "aiff", "aif"
)

/**
 * Newest file first, each file asked its date once. Sorted by
 * `sortedByDescending { it.file.lastModified() }`, the disk was asked twice per
 * comparison - for 5,000 songs, some 130,000 times per sort, on the UI thread.
 * Stable, as that was, so songs from the same moment keep their order.
 */
private fun List<DesktopTrack>.newestFirst(): List<DesktopTrack> =
    map { it to (it.lastModifiedMs.takeIf { ts -> ts > 0L } ?: it.file.lastModified()) }
        .sortedByDescending { it.second }
        .map { it.first }

/** What to send a catalogue when looking a track up. */
private val DesktopTrack.searchQuery: String
    get() = listOfNotNull(artist?.takeIf { it.isNotBlank() }, title).joinToString(" ")

/** How long the cover services get to answer before a search gives up; as in the bulk tool. */
private const val COVER_GIVE_UP_MS = 15_000L

/** Steps in the accent's ease from one cover to the next, about 0.4 s. */
private const val COVER_STEPS = 16
