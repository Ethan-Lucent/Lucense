package com.exo.musicplayer.ui.download

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.download.DownloadEtaTracker
import com.exo.musicplayer.data.download.DownloadOutcome
import com.exo.musicplayer.data.download.DownloadQuality
import com.exo.musicplayer.data.download.LinkResolver
import com.exo.musicplayer.data.download.ResolvedLink
import com.exo.musicplayer.data.download.SoundCloudDirectDownloader
import com.exo.musicplayer.data.download.YouTubeTrouble
import com.exo.musicplayer.data.download.YtDlpDownloader
import com.exo.musicplayer.data.ingest.ImportResult
import com.exo.musicplayer.data.library.DuplicateMatcher
import com.exo.musicplayer.data.net.Http
import com.exo.musicplayer.data.playlist.PlaylistLinks
import com.exo.musicplayer.data.recognition.AudiusProvider
import com.exo.musicplayer.data.recognition.DeezerProvider
import com.exo.musicplayer.data.recognition.GeniusMetadataProvider
import com.exo.musicplayer.data.recognition.ITunesProvider
import com.exo.musicplayer.data.recognition.MetadataProviderChain
import com.exo.musicplayer.data.recognition.MusicBrainzProvider
import com.exo.musicplayer.data.recognition.YouTubeSearchProvider
import com.exo.musicplayer.data.search.PaletteLinkClassifier
import com.exo.musicplayer.data.youtube.AndroidYouTubeBackend
import com.exo.musicplayer.data.youtube.PipedYouTubeBackend
import com.exo.musicplayer.data.youtube.YouTubeFormat
import com.exo.musicplayer.data.youtube.YouTubeLinkFinder
import com.exo.musicplayer.data.youtube.YouTubeSearch
import com.exo.musicplayer.musicApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

data class DownloadUiState(
    val busy: Boolean = false,
    val stage: String = "",
    val percent: Float = 0f,
    val etaSeconds: Long = 0L,
    /** Smoothed, human-readable ETA (e.g. "1m 14s left", "< 5s left"), hidden during conversion/import. */
    val etaLabel: String? = null,
    val title: String? = null,
    val message: String? = null,
    val isError: Boolean = false,
    /** Shown while downloading: which YouTube video was picked, or the Spotify caveat. */
    val note: String? = null,
    val offerUpdate: Boolean = true,
    /** Which song of a multi-select download this is, counting from 1. */
    val queuePosition: Int = 0,
    val queueSize: Int = 0
)

/** Visible row in the Download screen's queue, supporting per-item retry. */
data class DownloadQueueEntry(
    val id: Long,
    val input: String,
    val title: String,
    val status: String,
    val note: String? = null,
    val percent: Float = 0f,
    val etaLabel: String? = null,
    val done: Boolean = false,
    val failed: Boolean = false,
    val request: DownloadRequest? = null
)

/** Where a song in the download queue has got to, for the button that queued it. */
enum class QueuedDownload { WAITING, DOWNLOADING, DONE, ALREADY_SAVED, FAILED }

/** One song to download: a real link, or a name to find on YouTube first. */
data class DownloadRequest(
    val downloadUrl: String?,
    val artist: String?,
    val title: String,
    val durationMs: Long?,
    val coverUrl: String? = null
)

class DownloadViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application.musicApp
    private val downloader get() = app.downloader
    private val importer = app.importer
    private val prefs = app.prefs
    private val library = app.library
    private val nextEntryId = AtomicLong(1L)

    private val search by lazy {
        YouTubeSearch(listOf(app.piped, app.youtubeBackend))
    }
    private val finder by lazy { YouTubeLinkFinder(search) }
    private val coverLookup by lazy {
        MetadataProviderChain(
            listOf(
                YouTubeSearchProvider(),
                ITunesProvider(),
                DeezerProvider(),
                AudiusProvider(),
                GeniusMetadataProvider(),
                MusicBrainzProvider()
            )
        )
    }

    private val _state = MutableStateFlow(DownloadUiState())
    val state: StateFlow<DownloadUiState> = _state.asStateFlow()

    private val _entries = MutableStateFlow<List<DownloadQueueEntry>>(emptyList())
    val entries: StateFlow<List<DownloadQueueEntry>> = _entries.asStateFlow()

    private val _url = MutableStateFlow("")
    val url: StateFlow<String> = _url.asStateFlow()

    private val _quality = MutableStateFlow(
        DownloadQuality.entries.firstOrNull { it.name == prefs.downloadQuality.value }
            ?: DownloadQuality.DEFAULT
    )
    val quality: StateFlow<DownloadQuality> = _quality.asStateFlow()

    private var job: Job? = null
    private var pendingWanted: YouTubeLinkFinder.Wanted? = null

    fun setUrl(value: String) {
        _url.value = value
        pendingWanted = null
    }

    fun setQuality(value: DownloadQuality) {
        _quality.value = value
        prefs.setDownloadQuality(value.name)
    }

    fun cancel() {
        job?.cancel()
        job = null
        _entries.update { list ->
            list.map { if (!it.done) it.copy(status = "Cancelled", done = true, failed = true) else it }
        }
        _state.value = DownloadUiState(message = "Cancelled", isError = false)
    }

    fun clearFinished() {
        _entries.update { list -> list.filterNot { it.done } }
    }

    fun retryEntry(id: Long) {
        val entry = _entries.value.firstOrNull { it.id == id && it.failed } ?: return
        val req = entry.request
        if (req != null) {
            downloadMatch(req.downloadUrl, req.artist, req.title, req.durationMs)
        } else {
            _url.value = entry.input
            download()
        }
    }

    fun update() {
        job?.cancel()
        job = viewModelScope.launch {
            _state.value = DownloadUiState(busy = true, stage = "Updating yt-dlp…")
            val message = downloader.update()
            _state.value = DownloadUiState(
                message = message,
                isError = message.startsWith("Update failed")
            )
        }
    }

    fun downloadMatch(downloadUrl: String?, artist: String?, title: String, durationMs: Long?) {
        val (input, wanted) = DownloadRequest(downloadUrl, artist, title, durationMs).toInput()
        pendingWanted = wanted
        _url.value = input
        download()
    }

    fun download(forceWholePlaylist: Boolean = false) {
        val input = _url.value.trim()
        if (input.isBlank()) return
        val wanted = pendingWanted?.takeIf { it.query == input }
        val wholePlaylist = forceWholePlaylist || prefs.downloadPlaylist.value

        job?.cancel()
        job = viewModelScope.launch {
            val isDirectSoundCloud = LinkResolver.isSoundCloud(input)
            if (isDirectSoundCloud) {
                _state.value = DownloadUiState(busy = true, stage = "Connecting to SoundCloud…")
                // SoundCloud sets, artist profiles, and on.soundcloud.com short links
                // are read directly via SoundCloud API v2 without starting yt-dlp.
                if (LinkResolver.isSoundCloudCollection(input)) {
                    _state.value = _state.value.copy(
                        stage = if (LinkResolver.isSoundCloudArtist(input)) "Reading SoundCloud artist…" else "Reading SoundCloud…"
                    )
                    when (val read = PlaylistLinks.read(input, downloader.lookupProxy)) {
                        is PlaylistLinks.Outcome.Read -> {
                            val reqs = read.playlist.entries.map { e ->
                                DownloadRequest(
                                    downloadUrl = e.link,
                                    artist = e.artist,
                                    title = e.title,
                                    durationMs = e.durationMs,
                                    coverUrl = e.coverUrl
                                )
                            }
                            if (reqs.size > 1 || PaletteLinkClassifier.isList(input)) {
                                if (reqs.isEmpty()) {
                                    _state.value = DownloadUiState(message = "That SoundCloud collection had no songs.", isError = true, offerUpdate = false)
                                } else {
                                    runAll(reqs)
                                }
                                return@launch
                            }
                        }
                        is PlaylistLinks.Outcome.Problem -> {
                            if (PaletteLinkClassifier.isList(input)) {
                                _state.value = DownloadUiState(message = read.message, isError = true, offerUpdate = false)
                                return@launch
                            }
                            // For an on.soundcloud.com short link, fall through to direct track download.
                        }
                    }
                }
            } else {
                _state.value = DownloadUiState(busy = true, stage = "Starting yt-dlp…")
                if (!ensureReady()) return@launch
            }

            // YouTube channels / Music artists and Bandcamp artist profiles
            if (LinkResolver.isYouTubeArtist(input) || LinkResolver.isBandcampArtist(input)) {
                _state.value = _state.value.copy(stage = "Reading artist catalogue…")
                val (playlist, problem) = downloader.playlist(input)
                if (playlist == null) {
                    _state.value = DownloadUiState(
                        message = problem?.let { "Couldn't read that artist profile: $it" }
                            ?: "Couldn't read that artist profile.",
                        isError = true,
                        offerUpdate = false
                    )
                    return@launch
                }
                val subTargets = playlist.subPlaylists
                    .sortedBy { sub ->
                        val lower = sub.lowercase()
                        when {
                            "/releases" in lower || "list=olak" in lower -> 0
                            "/album/" in lower -> 1
                            "/videos" in lower -> 2
                            else -> 3
                        }
                    }
                    .take(MAX_SUB_PLAYLISTS)
                val releaseSongs = mutableListOf<com.exo.musicplayer.data.youtube.YouTubeVideo>()
                var totalGone = playlist.gone
                for (subUrl in subTargets) {
                    val (sub, _) = downloader.playlist(subUrl)
                    if (sub != null) {
                        releaseSongs += sub.songs
                        totalGone += sub.gone
                    }
                }
                val combined = (releaseSongs + playlist.songs).distinctBy { it.id }
                val parsed = PlaylistLinks.fromVideos(playlist.title, combined)
                if (parsed.entries.isEmpty()) {
                    _state.value = DownloadUiState(
                        message = problem?.let { "Couldn't read that artist profile: $it" }
                            ?: "No tracks could be read from that artist profile.",
                        isError = true,
                        offerUpdate = false
                    )
                } else {
                    runAll(
                        parsed.entries.map { e ->
                            DownloadRequest(e.link, e.artist, e.title, e.durationMs.takeIf { it > 0L }, e.coverUrl)
                        },
                        gone = totalGone
                    )
                }
                return@launch
            }

            // YouTube playlists (honouring "Download the whole playlist" for watch?v=...&list=...)
            if (LinkResolver.isYouTubePlaylist(input, wholeList = wholePlaylist)) {
                _state.value = _state.value.copy(stage = "Reading the playlist…")
                val targetUrl = if (PaletteLinkClassifier.isVideoInList(input)) PaletteLinkClassifier.wholeList(input) else input
                val (playlist, problem) = downloader.playlist(targetUrl)
                val songs = playlist?.songs.orEmpty()
                if (songs.isEmpty()) {
                    _state.value = DownloadUiState(
                        message = problem?.let { "The playlist couldn't be read: $it" }
                            ?: "The playlist couldn't be read. A private playlist has to be made public or unlisted first.",
                        isError = true,
                        offerUpdate = false
                    )
                } else {
                    val parsed = PlaylistLinks.fromVideos(playlist?.title, songs)
                    runAll(
                        parsed.entries.map { e ->
                            DownloadRequest(e.link, e.artist, e.title, e.durationMs.takeIf { it > 0L }, e.coverUrl)
                        },
                        gone = playlist?.gone ?: 0
                    )
                }
                return@launch
            }

            // Spotify, Apple Music, or Deezer links (songs, albums, playlists, and artist profiles)
            val service = PlaylistLinks.serviceOf(input)
            if (service == PlaylistLinks.Service.APPLE_MUSIC ||
                service == PlaylistLinks.Service.DEEZER ||
                (service != null && service != PlaylistLinks.Service.SOUNDCLOUD && PaletteLinkClassifier.isList(input))
            ) {
                _state.value = _state.value.copy(stage = "Reading ${service.label}…")
                when (val read = readPlaylistLink(input)) {
                    is PlaylistLinks.Outcome.Read -> {
                        val reqs = read.playlist.entries.map { e ->
                            DownloadRequest(
                                downloadUrl = e.link,
                                artist = e.artist,
                                title = e.title,
                                durationMs = e.durationMs.takeIf { it > 0L },
                                coverUrl = e.coverUrl
                            )
                        }
                        if (reqs.isEmpty()) {
                            _state.value = DownloadUiState(message = "That list had no songs.", isError = true, offerUpdate = false)
                        } else {
                            runAll(reqs)
                        }
                    }
                    is PlaylistLinks.Outcome.Problem -> {
                        _state.value = DownloadUiState(message = read.message, isError = true, offerUpdate = false)
                    }
                }
                return@launch
            }

            val entryId = addEntry(input, wanted?.title ?: input, "Starting…", null)
            _state.value = when (val outcome = downloadOne(input, wanted, entryId = entryId)) {
                is ItemOutcome.Added -> {
                    updateEntry(entryId) {
                        it.copy(
                            title = outcome.title,
                            status = "Added to library",
                            note = outcome.coverNote ?: it.note,
                            percent = 100f,
                            done = true,
                            failed = false
                        )
                    }
                    finishInput()
                    DownloadUiState(message = "Added \"${outcome.title}\"", note = outcome.coverNote)
                }
                is ItemOutcome.Duplicate -> {
                    updateEntry(entryId) { it.copy(status = "Already in your library", percent = 100f, done = true, failed = false) }
                    finishInput()
                    DownloadUiState(message = "Already in your library")
                }
                is ItemOutcome.Failed -> {
                    updateEntry(entryId) { it.copy(status = outcome.message, done = true, failed = true) }
                    DownloadUiState(
                        message = outcome.message,
                        isError = true,
                        offerUpdate = outcome.offerUpdate
                    )
                }
            }
        }
    }

    fun downloadAll(requests: List<DownloadRequest>, intoPlaylist: Long? = null) {
        if (requests.isEmpty()) return
        if (requests.size == 1 && intoPlaylist == null) {
            requests.first().let { downloadMatch(it.downloadUrl, it.artist, it.title, it.durationMs) }
            return
        }

        job?.cancel()
        job = viewModelScope.launch {
            val allDirectSoundCloud = requests.all { req ->
                val u = req.downloadUrl
                u != null && LinkResolver.isSoundCloud(u)
            }
            _state.value = DownloadUiState(
                busy = true,
                stage = if (allDirectSoundCloud) "Connecting to SoundCloud…" else "Starting yt-dlp…",
                queuePosition = 1,
                queueSize = requests.size
            )
            if (!allDirectSoundCloud && !ensureReady()) return@launch
            runAll(requests, intoPlaylist = intoPlaylist)
        }
    }

    suspend fun readPlaylistLink(link: String): PlaylistLinks.Outcome {
        val url = link.trim()
        val service = PlaylistLinks.serviceOf(url)
            ?: return PlaylistLinks.Outcome.Problem("That isn't a link. Copy the playlist's share link and paste it here.")
        if (PlaylistLinks.readsDirectly(service)) return PlaylistLinks.read(url, downloader.lookupProxy)
        if (PlaylistLinks.needsFullListing(service)) {
            val (printed, problem) = downloader.printedSongs(url)
            val parsed = printed?.let { PlaylistLinks.fromPrinted(it, "${service.label} playlist") }
            return if (parsed != null && parsed.entries.isNotEmpty()) {
                PlaylistLinks.Outcome.Read(parsed)
            } else {
                PlaylistLinks.Outcome.Problem(problem ?: "That list couldn't be read.")
            }
        }
        val (playlist, problem) = downloader.playlist(url)
        return if (playlist != null && playlist.songs.isNotEmpty()) {
            PlaylistLinks.Outcome.Read(
                PlaylistLinks.fromVideos(playlist.title, playlist.songs),
                if (playlist.gone > 0) "${playlist.gone} of its videos are private or deleted." else null
            )
        } else {
            PlaylistLinks.Outcome.Problem(
                problem ?: "That playlist couldn't be read. A private one has to be made public or unlisted first."
            )
        }
    }

    private suspend fun runAll(requests: List<DownloadRequest>, gone: Int = 0, intoPlaylist: Long? = null) {
        val toRun: List<DownloadRequest>
        var duplicates = 0
        if (intoPlaylist == null) {
            val libraryRefs = withContext(Dispatchers.IO) {
                library.allTracks().map { DuplicateMatcher.LibraryTrackRef(it.artist, it.title, it.durationMs) }
            }
            val filtered = DuplicateMatcher.filterAgainstLibrary(
                candidates = requests,
                library = libraryRefs,
                artistOf = { it.artist },
                titleOf = { it.title },
                durationOf = { it.durationMs ?: 0L }
            )
            duplicates = filtered.alreadyInLibrary.size
            toRun = filtered.toDownload
            if (toRun.isEmpty()) {
                finishInput()
                _state.value = DownloadUiState(
                    message = if (duplicates > 0) {
                        "All $duplicates track${if (duplicates == 1) "" else "s"} already in your library."
                    } else {
                        "Nothing to download."
                    },
                    isError = false,
                    offerUpdate = false
                )
                return
            }
        } else {
            toRun = requests
        }

        var added = 0
        val failed = mutableListOf<String>()
        var refusedRunning = 0
        var refusedAll = 0
        var tried = 0

        for ((index, request) in toRun.withIndex()) {
            val (input, wanted) = request.toInput()
            val entryId = addEntry(input, request.title, "Queued…", request)
            _url.value = input
            _state.value = DownloadUiState(
                busy = true,
                stage = "Starting…",
                title = request.title,
                queuePosition = index + 1,
                queueSize = toRun.size
            )
            tried++
            val outcome = downloadOne(input, wanted, entryId = entryId, coverUrlHint = request.coverUrl)
            val arrived = (outcome as? ItemOutcome.Added)?.trackId ?: (outcome as? ItemOutcome.Duplicate)?.trackId
            if (intoPlaylist != null && arrived != null) {
                runCatching { library.addToPlaylist(intoPlaylist, listOf(arrived)) }
            }
            when (outcome) {
                is ItemOutcome.Added -> {
                    added++
                    refusedRunning = 0
                    updateEntry(entryId) {
                        it.copy(title = outcome.title, status = "Added to library", note = outcome.coverNote ?: it.note, percent = 100f, done = true, failed = false)
                    }
                }
                is ItemOutcome.Duplicate -> {
                    duplicates++
                    refusedRunning = 0
                    updateEntry(entryId) { it.copy(status = "Already in your library", percent = 100f, done = true, failed = false) }
                }
                is ItemOutcome.Failed -> {
                    failed += request.title
                    refusedRunning = if (outcome.refused) refusedRunning + 1 else 0
                    if (outcome.refused) refusedAll++
                    updateEntry(entryId) { it.copy(status = outcome.message, done = true, failed = true) }
                }
            }
            if (refusedRunning >= REFUSALS_BEFORE_STOPPING) break
        }

        finishInput()
        val untried = toRun.size - tried
        _state.value = DownloadUiState(
            message = buildString {
                append("Added $added of ${toRun.size}")
                if (duplicates > 0) append(", $duplicates already in your library")
                append(".")
                if (failed.isNotEmpty()) {
                    append(" Not downloaded: ${failed.take(MISSED_NAMED).joinToString("; ")}")
                    append(if (failed.size > MISSED_NAMED) "; and ${failed.size - MISSED_NAMED} more." else ".")
                }
                if (untried > 0) {
                    append(" YouTube began refusing this connection, so the last $untried weren't tried. ")
                    append(YouTubeTrouble.WHY_REFUSED)
                } else if (refusedAll > 0) {
                    append(if (refusedAll == failed.size) " YouTube refused this connection for them. " else " YouTube refused this connection for $refusedAll of them. ")
                    append(YouTubeTrouble.WHY_REFUSED)
                }
                if (gone > 0) {
                    append(" $gone of the playlist's videos ${if (gone == 1) "is" else "are"} private or deleted.")
                }
            },
            isError = added + duplicates == 0,
            offerUpdate = false
        )
    }

    // ---- A queue, for Discover ----------------------------------------------------

    private val waiting = ArrayDeque<Pair<String, DownloadRequest>>()
    private val _queued = MutableStateFlow<Map<String, QueuedDownload>>(emptyMap())
    val queued: StateFlow<Map<String, QueuedDownload>> = _queued.asStateFlow()

    private val _queueFailure = MutableStateFlow<String?>(null)
    val queueFailure: StateFlow<String?> = _queueFailure.asStateFlow()
    fun queueFailureShown() { _queueFailure.value = null }

    private var draining = false

    fun enqueue(key: String, request: DownloadRequest) {
        val state = _queued.value[key]
        if (state == QueuedDownload.WAITING || state == QueuedDownload.DOWNLOADING) return
        waiting.addLast(key to request)
        _queued.value = _queued.value + (key to QueuedDownload.WAITING)
        val entryId = addEntry(request.downloadUrl ?: request.title, request.title, "Waiting…", request)
        if (draining) return
        draining = true
        val before = job?.takeIf { it.isActive }
        job = viewModelScope.launch {
            var done = 0
            try {
                before?.join()
                while (true) {
                    val (next, wanted) = waiting.removeFirstOrNull() ?: break
                    val activeId = _entries.value.lastOrNull { !it.done && it.request == wanted }?.id ?: entryId
                    _queued.value = _queued.value + (next to QueuedDownload.DOWNLOADING)
                    _state.value = DownloadUiState(
                        busy = true,
                        stage = "Starting…",
                        title = wanted.title,
                        queuePosition = done + 1,
                        queueSize = done + 1 + waiting.size
                    )
                    val isDirectSc = wanted.downloadUrl != null && LinkResolver.isSoundCloud(wanted.downloadUrl)
                    val outcome = if (!isDirectSc && !ensureReady()) {
                        ItemOutcome.Failed(downloader.lastInitError ?: "yt-dlp is not available.")
                    } else {
                        val (input, song) = wanted.toInput()
                        _url.value = input
                        downloadOne(input, song, entryId = activeId, coverUrlHint = wanted.coverUrl)
                    }
                    _queued.value = _queued.value + (
                        next to when (outcome) {
                            is ItemOutcome.Added -> QueuedDownload.DONE
                            is ItemOutcome.Duplicate -> QueuedDownload.ALREADY_SAVED
                            is ItemOutcome.Failed -> QueuedDownload.FAILED
                        }
                    )
                    when (outcome) {
                        is ItemOutcome.Added -> {
                            updateEntry(activeId) {
                                it.copy(title = outcome.title, status = "Added to library", note = outcome.coverNote ?: it.note, percent = 100f, done = true, failed = false)
                            }
                            _state.value = DownloadUiState(message = "Added \"${outcome.title}\"", note = outcome.coverNote)
                        }
                        is ItemOutcome.Duplicate -> {
                            updateEntry(activeId) { it.copy(status = "Already in your library", percent = 100f, done = true, failed = false) }
                            _state.value = DownloadUiState(message = "Already in your library")
                        }
                        is ItemOutcome.Failed -> {
                            updateEntry(activeId) { it.copy(status = outcome.message, done = true, failed = true) }
                            _queueFailure.value = "${wanted.title}: ${outcome.message}"
                            _state.value = DownloadUiState(message = outcome.message, isError = true, offerUpdate = outcome.offerUpdate)
                        }
                    }
                    done++
                }
                finishInput()
            } finally {
                before?.cancel()
                draining = false
                waiting.clear()
                _queued.value = _queued.value.filterValues {
                    it != QueuedDownload.WAITING && it != QueuedDownload.DOWNLOADING
                }
            }
        }
    }

    private fun addEntry(input: String, title: String, status: String, request: DownloadRequest?): Long {
        val id = nextEntryId.getAndIncrement()
        _entries.update { list -> (list + DownloadQueueEntry(id, input, title, status, request = request)).takeLast(MAX_ENTRIES) }
        return id
    }

    private fun updateEntry(id: Long?, transform: (DownloadQueueEntry) -> DownloadQueueEntry) {
        if (id == null) return
        _entries.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private suspend fun ensureReady(): Boolean {
        if (downloader.ensureReady()) {
            // Never stall the user's active download waiting on GitHub; refresh silently in the background.
            if (downloader.stale) {
                viewModelScope.launch(Dispatchers.IO) { downloader.updateIfStale() }
            }
            return true
        }
        _state.value = DownloadUiState(
            message = downloader.lastInitError
                ?: "yt-dlp couldn't start. This build ships arm64 libraries only.",
            isError = true
        )
        return false
    }

    private fun finishInput() {
        _url.value = ""
        pendingWanted = null
    }

    private sealed interface ItemOutcome {
        data class Added(val title: String, val trackId: Long? = null, val coverNote: String? = null) : ItemOutcome
        data class Duplicate(val trackId: Long? = null) : ItemOutcome
        data class Failed(
            val message: String,
            val offerUpdate: Boolean = true,
            val refused: Boolean = false
        ) : ItemOutcome
    }

    private suspend fun downloadOne(
        input: String,
        wanted: YouTubeLinkFinder.Wanted?,
        entryId: Long? = null,
        coverUrlHint: String? = null
    ): ItemOutcome {
        var directPeekUrl: String? = null
        var resolvedCoverHint: String? = coverUrlHint
        val picked: Picked = if (downloader.looksLikeUrl(input)) {
            _state.value = _state.value.copy(stage = "Reading the link…")
            updateEntry(entryId) { it.copy(status = "Reading the link…") }
            when (val resolved = downloader.resolve(input)) {
                is ResolvedLink.Direct -> {
                    directPeekUrl = resolved.url
                    Picked(resolved.url, null, null)
                }

                is ResolvedLink.Search -> {
                    if (!resolved.coverUrl.isNullOrBlank()) resolvedCoverHint = resolved.coverUrl
                    val searchWanted = YouTubeLinkFinder.Wanted(
                        title = resolved.title ?: resolved.query,
                        artist = resolved.artist,
                        durationMs = resolved.durationMs
                    )
                    when (val found = findLink(searchWanted)) {
                        is LinkResult.Ok -> found.picked.copy(
                            note = listOfNotNull(resolved.note, found.picked.note).joinToString("\n")
                        )
                        is LinkResult.None -> return ItemOutcome.Failed(found.message, found.offerUpdate)
                    }
                }

                is ResolvedLink.Unsupported -> return ItemOutcome.Failed(resolved.reason, offerUpdate = false)
            }
        } else {
            val text = input.replace(SEARCH_PREFIX, "").trim()
            when (val found = findLink(wanted ?: YouTubeLinkFinder.Wanted(title = text))) {
                is LinkResult.Ok -> {
                    _url.value = found.picked.link
                    found.picked
                }
                is LinkResult.None -> return ItemOutcome.Failed(found.message, found.offerUpdate)
            }
        }

        _state.value = _state.value.copy(
            stage = "Downloading…",
            title = picked.title,
            note = picked.note,
            percent = 0f,
            etaSeconds = 0L,
            etaLabel = null
        )
        updateEntry(entryId) {
            it.copy(
                title = picked.title ?: it.title,
                status = "Downloading…",
                note = picked.note,
                percent = 0f,
                etaLabel = null
            )
        }

        // Resolve YouTube oEmbed title concurrently so it never delays download startup.
        val peekJob = directPeekUrl?.let { targetUrl ->
            viewModelScope.launch(Dispatchers.IO) {
                val title = downloader.peekTitle(targetUrl) ?: return@launch
                if (_state.value.busy && _state.value.title == null) {
                    _state.value = _state.value.copy(title = title)
                }
                updateEntry(entryId) { if (!it.done) it.copy(title = title) else it }
            }
        }

        val etaTracker = DownloadEtaTracker()
        val progress: (Float, Long, String) -> Unit = { percent, eta, line ->
            val snap = etaTracker.onProgress(percent, eta, line)
            if (snap != null) {
                _state.value = _state.value.copy(
                    percent = snap.percent,
                    etaSeconds = snap.etaSeconds,
                    etaLabel = snap.etaLabel,
                    stage = snap.stage
                )
                updateEntry(entryId) {
                    it.copy(
                        status = snap.stage,
                        percent = snap.percent,
                        etaLabel = snap.etaLabel
                    )
                }
            }
        }
        val primaryResult = try {
            downloader.downloadAudio(picked.link, _quality.value, progress)
        } finally {
            peekJob?.cancel()
        }

        // If enabled and YouTube refused a VPN/bot-checked IP, try resolving & downloading from SoundCloud.
        var fallbackNote: String? = null
        val downloadResult: DownloadOutcome = if (
            prefs.soundCloudFallbackForYouTube.value &&
            primaryResult is DownloadOutcome.Failed &&
            primaryResult.refusedByYouTube &&
            LinkResolver.isYouTube(picked.link)
        ) {
            val query = wanted?.query?.takeIf { it.isNotBlank() }
                ?: picked.title?.takeIf { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) }
                ?: _entries.value.firstOrNull { it.id == entryId }?.title
                    ?.takeIf { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) }
                ?: withContext(Dispatchers.IO) { downloader.peekTitle(picked.link) }

            if (!query.isNullOrBlank()) {
                _state.value = _state.value.copy(
                    stage = "YouTube refused — trying SoundCloud…",
                    title = _state.value.title ?: query,
                    percent = 0f,
                    etaLabel = null
                )
                updateEntry(entryId) {
                    it.copy(
                        title = if (it.title.startsWith("http", ignoreCase = true)) query else it.title,
                        status = "YouTube refused — trying SoundCloud…",
                        percent = 0f,
                        etaLabel = null
                    )
                }
                val scUrl = withContext(Dispatchers.IO) {
                    SoundCloudDirectDownloader.searchTrack(query, wanted?.durationMs, downloader.lookupProxy)
                }
                if (scUrl != null) {
                    val scOutcome = downloader.downloadAudio(scUrl, _quality.value, progress)
                    if (scOutcome is DownloadOutcome.Done) {
                        fallbackNote = "Downloaded from SoundCloud (YouTube refused VPN)"
                        scOutcome
                    } else {
                        primaryResult
                    }
                } else {
                    primaryResult
                }
            } else {
                primaryResult
            }
        } else {
            primaryResult
        }

        return when (val outcome = downloadResult) {
            is DownloadOutcome.Done -> {
                _state.value = _state.value.copy(
                    stage = "Adding to library…",
                    percent = 100f,
                    etaSeconds = 0L,
                    etaLabel = null
                )
                updateEntry(entryId) { it.copy(status = "Adding to library…", percent = 100f, etaLabel = null) }
                val result = importer.import(Uri.fromFile(outcome.file), sourceApp = "Download")
                withContext(Dispatchers.IO) { runCatching { outcome.file.parentFile?.deleteRecursively() } }
                when (result) {
                    is ImportResult.Imported -> {
                        var importedTrack = result.track
                        // Direct SoundCloud streams rarely carry embedded ID3 tags; apply the
                        // structured metadata resolved straight from SoundCloud API v2.
                        val hasDirectMeta = !outcome.artist.isNullOrBlank() ||
                            !outcome.album.isNullOrBlank() ||
                            outcome.year != null ||
                            !outcome.genre.isNullOrBlank()
                        if (hasDirectMeta) {
                            val mergedTitle = outcome.title?.takeIf { it.isNotBlank() } ?: importedTrack.title
                            val mergedArtist = importedTrack.artist?.takeIf { it.isNotBlank() }
                                ?: outcome.artist.orEmpty()
                            val mergedAlbum = importedTrack.album?.takeIf { it.isNotBlank() }
                                ?: outcome.album.orEmpty()
                            val mergedYear = importedTrack.year ?: outcome.year
                            val mergedGenre = importedTrack.genre?.takeIf { it.isNotBlank() }
                                ?: outcome.genre.orEmpty()
                            importedTrack = library.saveDetails(
                                track = importedTrack,
                                title = mergedTitle,
                                artist = mergedArtist,
                                album = mergedAlbum,
                                year = mergedYear,
                                genre = mergedGenre
                            )
                        }
                        val bestArtHint = outcome.artworkUrl?.takeIf { it.isNotBlank() } ?: resolvedCoverHint
                        val coverNote = when {
                            !prefs.downloadEmbedArt.value -> fallbackNote
                            importedTrack.artPath != null -> listOfNotNull(fallbackNote, "Cover added").joinToString(" · ")
                            else -> {
                                // Run cover lookup in the background so the downloaded track
                                // finishes immediately (using SoundCloud's official artwork first).
                                viewModelScope.launch(Dispatchers.IO) {
                                    autoCoverIfMissing(importedTrack, wanted?.query, bestArtHint)
                                }
                                fallbackNote
                            }
                        }
                        ItemOutcome.Added(importedTrack.title, importedTrack.id, coverNote)
                    }
                    is ImportResult.Duplicate -> ItemOutcome.Duplicate(result.existing.id)
                    else -> ItemOutcome.Failed("Downloaded, but the file couldn't be imported.", offerUpdate = false)
                }
            }
            is DownloadOutcome.Failed -> ItemOutcome.Failed(outcome.message, refused = outcome.refusedByYouTube)
            DownloadOutcome.NotReady -> ItemOutcome.Failed(downloader.lastInitError ?: "yt-dlp is not available.")
        }
    }

    /**
     * Auto-cover after download (matching desktop AutoCover): if "Embed cover art" is on
     * and the imported file still has no artwork, try the hint cover URL or the six-service
     * lookup chain, marking artCheckedAt only when the network was healthy.
     */
    private suspend fun autoCoverIfMissing(track: Track, queryHint: String?, coverUrlHint: String?): String? {
        if (!prefs.downloadEmbedArt.value) return null
        if (track.artPath != null) return "Cover added"
        return withContext(Dispatchers.IO) {
            if (!coverUrlHint.isNullOrBlank()) {
                val ok = runCatching { library.updateArtwork(track, coverUrlHint) }.getOrDefault(false)
                if (ok) {
                    library.markArtChecked(track.id)
                    return@withContext "Cover added"
                }
            }
            val query = queryHint?.takeIf { it.isNotBlank() }
                ?: listOfNotNull(track.artist, track.title).joinToString(" ").trim()
            if (query.isEmpty()) return@withContext null
            val troubleBefore = Http.troubleCount
            val chain = coverLookup
                .only { it !in prefs.coverProvidersOff.value }
                .preferring(prefs.coverProvider.value.ifBlank { null })
            val found = runCatching {
                chain.findArtwork(query) { url -> library.updateArtwork(track, url).takeIf { it } }
            }.getOrNull() == true
            val troubleAfter = Http.troubleCount
            when {
                found -> {
                    library.markArtChecked(track.id)
                    "Cover added"
                }
                troubleAfter > troubleBefore -> "Cover lookup will be tried again later"
                else -> {
                    library.markArtChecked(track.id)
                    "No cover found"
                }
            }
        }
    }

    private data class Picked(val link: String, val title: String?, val note: String?)

    private sealed interface LinkResult {
        data class Ok(val picked: Picked) : LinkResult
        data class None(val message: String, val offerUpdate: Boolean) : LinkResult
    }

    private suspend fun findLink(wanted: YouTubeLinkFinder.Wanted): LinkResult {
        _state.value = _state.value.copy(stage = "Finding \"${wanted.query}\" on YouTube…")
        return when (val outcome = finder.find(wanted)) {
            is YouTubeLinkFinder.Outcome.Found -> {
                val video = outcome.pick.video
                LinkResult.Ok(
                    Picked(
                        link = video.watchUrl,
                        title = video.title,
                        note = buildString {
                            append("Found on YouTube: ${video.channel}")
                            video.durationSeconds?.let { append(" · ${YouTubeFormat.duration(it)}") }
                            video.viewCount?.let { append(" · ${YouTubeFormat.views(it)}") }
                        }
                    )
                )
            }
            is YouTubeLinkFinder.Outcome.NothingSuitable ->
                LinkResult.None(outcome.message, offerUpdate = outcome.closest == null)
        }
    }

    private fun DownloadRequest.toInput(): Pair<String, YouTubeLinkFinder.Wanted?> {
        val direct = downloadUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
        if (direct != null) return direct to null
        val wanted = YouTubeLinkFinder.Wanted(title = title, artist = artist, durationMs = durationMs)
        return wanted.query to wanted
    }

    private companion object {
        val SEARCH_PREFIX = Regex("""^ytsearch\d*:""", RegexOption.IGNORE_CASE)
        const val REFUSALS_BEFORE_STOPPING = 3
        const val MISSED_NAMED = 8
        const val MAX_ENTRIES = 100
        const val MAX_SUB_PLAYLISTS = 60
    }
}
