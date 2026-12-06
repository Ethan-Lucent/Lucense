package com.exo.musicplayer.desktop.system

import androidx.compose.ui.graphics.ImageBitmap
import com.exo.musicplayer.data.sync.LanSyncProtocol
import com.exo.musicplayer.data.sync.ListeningPartyProtocol
import com.exo.musicplayer.data.sync.PartyAction
import com.exo.musicplayer.data.sync.PartyClockSync
import com.exo.musicplayer.data.sync.PartyCommand
import com.exo.musicplayer.data.sync.PartyDriftAction
import com.exo.musicplayer.data.sync.PartyListener
import com.exo.musicplayer.data.sync.PartyStateSnapshot
import com.exo.musicplayer.data.sync.PartySyncMath
import com.exo.musicplayer.data.sync.PartyTrackInfo
import com.exo.musicplayer.desktop.audio.DesktopAudioOutput
import com.exo.musicplayer.desktop.audio.PlaybackEngine
import com.exo.musicplayer.desktop.data.AppDirs
import com.exo.musicplayer.desktop.data.Thumbnails
import com.exo.musicplayer.desktop.library.DesktopTrack
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class DesktopPartyState(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val hostAddress: String = "",
    val hostName: String = "",
    val allowGuestControl: Boolean = false,
    val track: PartyTrackInfo? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val cover: ImageBitmap? = null,
    val listeners: List<PartyListener> = emptyList(),
    val rttMs: Long = -1L,
    val statusNote: String? = null,
    val error: String? = null
)

/**
 * Guest client for joining a LAN Listening Party from Lucense Desktop.
 *
 * Streams the host's active track into a small local cache folder and drives a
 * dedicated [PlaybackEngine] instance locked to the host's clock via
 * [PartyClockSync] and [PartySyncMath].
 */
class DesktopPartyClient {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val partyEngine = PlaybackEngine()
    private val clockSync = PartyClockSync()
    private val clientId = UUID.randomUUID().toString()
    private val cacheDir = File(AppDirs.cache, "party")

    private val _state = MutableStateFlow(DesktopPartyState())
    val state: StateFlow<DesktopPartyState> = _state.asStateFlow()

    private var pollJob: Job? = null
    private var prefetchJob: Job? = null
    @Volatile private var activeAddress: String = ""
    @Volatile private var activePin: String = ""
    @Volatile private var activeName: String = "Lucense Desktop"
    @Volatile private var loadedTrackId: String? = null
    @Volatile private var loadedCoverTrackId: String? = null
    @Volatile private var lastHardSeekMs: Long = 0L
    @Volatile private var lastSnapshot: PartyStateSnapshot? = null

    init {
        scope.launch {
            partyEngine.status.collect { engineStatus ->
                val cur = _state.value
                if (!cur.connected) return@collect
                if (loadedTrackId != null) {
                    _state.update {
                        it.copy(
                            positionMs = engineStatus.positionMs,
                            durationMs = engineStatus.durationMs.takeIf { d -> d > 0L } ?: (it.track?.durationMs ?: 0L)
                        )
                    }
                }
            }
        }
    }

    fun setVolume(gain: Float) {
        partyEngine.setVolume(gain)
    }

    fun setOutputs(selected: List<DesktopAudioOutput>) {
        partyEngine.setOutputs(selected)
    }

    fun join(address: String, pin: String, displayName: String) {
        val cleanAddr = address.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        val cleanPin = pin.trim()
        val cleanName = displayName.trim().ifBlank { "Lucense Desktop" }

        if (!cleanAddr.contains(':')) {
            _state.update { it.copy(error = "Enter Host PC address as IP:port (for example 192.168.1.42:54321).") }
            return
        }
        if (cleanPin.length != 6 || cleanPin.any { !it.isDigit() }) {
            _state.update { it.copy(error = "Enter the 6-digit PIN shown on the Host PC.") }
            return
        }

        cancelSession(notifyHost = activeAddress.isNotEmpty())
        activeAddress = cleanAddr
        activePin = cleanPin
        activeName = cleanName
        clockSync.reset()
        loadedTrackId = null
        loadedCoverTrackId = null
        lastHardSeekMs = 0L
        lastSnapshot = null

        _state.value = DesktopPartyState(
            connecting = true,
            hostAddress = cleanAddr,
            statusNote = "Connecting to $cleanAddr…"
        )

        pollJob = scope.launch {
            var failures = 0
            try {
                while (isActive) {
                    val result = fetchStateOnce(cleanAddr, cleanPin, cleanName)
                    val snapshot = result.getOrNull()
                    if (snapshot == null) {
                        val err = result.exceptionOrNull()
                        if (!_state.value.connected) {
                            _state.value = DesktopPartyState(
                                hostAddress = cleanAddr,
                                error = err?.message ?: "Could not connect to host."
                            )
                            break
                        }
                        failures++
                        if (failures >= MAX_TRANSIENT_FAILURES) {
                            cleanupPlayback()
                            _state.value = DesktopPartyState(
                                hostAddress = cleanAddr,
                                error = err?.message ?: "Lost connection to host."
                            )
                            break
                        }
                        _state.update { it.copy(statusNote = "Reconnecting… ($failures/$MAX_TRANSIENT_FAILURES)") }
                        delay(ListeningPartyProtocol.POLL_INTERVAL_MS)
                        continue
                    }

                    failures = 0
                    if (!snapshot.active) {
                        val msg = if (_state.value.connected) {
                            "Host ended the Listening Party."
                        } else {
                            "Host hasn't started a Listening Party."
                        }
                        cleanupPlayback()
                        _state.value = DesktopPartyState(
                            hostAddress = cleanAddr,
                            statusNote = if (_state.value.connected) msg else null,
                            error = if (_state.value.connected) null else msg
                        )
                        break
                    }

                    applySnapshot(snapshot, cleanAddr, cleanPin, cleanName)
                    delay(ListeningPartyProtocol.POLL_INTERVAL_MS)
                }
            } catch (_: CancellationException) {
                // Normal cancellation from leave() or rejoin.
            }
        }
    }

    fun sendCommand(action: PartyAction, positionMs: Long = 0L) {
        val addr = activeAddress
        val pin = activePin
        if (addr.isEmpty() || pin.isEmpty()) return
        scope.launch {
            val t0 = System.currentTimeMillis()
            val res = runCatching {
                val url = URI("http://$addr${ListeningPartyProtocol.PATH_COMMAND}").toURL()
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 4_000
                    readTimeout = 6_000
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty(LanSyncProtocol.HEADER_PIN, pin)
                    setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_ID, clientId)
                    setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_NAME, activeName)
                    setRequestProperty(ListeningPartyProtocol.HEADER_PLATFORM, "Desktop")
                }
                try {
                    val payload = PartyCommand(action, positionMs).toJson().toByteArray(Charsets.UTF_8)
                    conn.outputStream.use { it.write(payload) }
                    val code = conn.responseCode
                    val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    if (code !in 200..299) error(body.ifBlank { "Command failed (HTTP $code)" })
                    PartyStateSnapshot.fromJson(body) ?: error("Unreadable host response.")
                } finally {
                    conn.disconnect()
                }
            }
            val t3 = System.currentTimeMillis()
            res.onSuccess { snapshot ->
                clockSync.record(t0, snapshot.serverTimeMs, t3)
                lastHardSeekMs = 0L
                applySnapshot(snapshot, addr, pin, activeName)
            }.onFailure { err ->
                _state.update { it.copy(statusNote = err.message ?: "Command failed") }
            }
        }
    }

    fun resyncNow() {
        lastHardSeekMs = 0L
        val snapshot = lastSnapshot ?: return
        val addr = activeAddress
        val pin = activePin
        if (addr.isEmpty() || pin.isEmpty()) return
        scope.launch {
            fetchStateOnce(addr, pin, activeName).onSuccess { fresh ->
                if (fresh.active) {
                    applySnapshot(fresh, addr, pin, activeName)
                }
            }
        }
    }

    fun leave() {
        cancelSession(notifyHost = true)
        _state.value = DesktopPartyState()
    }

    fun release() {
        leave()
        partyEngine.release()
        scope.cancel()
    }

    private fun cancelSession(notifyHost: Boolean) {
        val prevAddr = activeAddress
        val prevPin = activePin
        pollJob?.cancel()
        pollJob = null
        prefetchJob?.cancel()
        prefetchJob = null
        activeAddress = ""
        activePin = ""
        loadedTrackId = null
        loadedCoverTrackId = null
        lastSnapshot = null
        cleanupPlayback()
        if (notifyHost && prevAddr.isNotEmpty() && prevPin.isNotEmpty()) {
            scope.launch {
                runCatching {
                    val url = URI("http://$prevAddr${ListeningPartyProtocol.PATH_LEAVE}").toURL()
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        doOutput = true
                        connectTimeout = 1_500
                        readTimeout = 1_500
                        setRequestProperty(LanSyncProtocol.HEADER_PIN, prevPin)
                        setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_ID, clientId)
                    }
                    try {
                        conn.outputStream.use { it.write(ByteArray(0)) }
                        conn.responseCode
                    } finally {
                        conn.disconnect()
                    }
                }
            }
        }
    }

    private fun cleanupPlayback() {
        partyEngine.stop(wait = false)
        runCatching {
            cacheDir.listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }
        }
    }

    private fun fetchStateOnce(address: String, pin: String, name: String): Result<PartyStateSnapshot> {
        val t0 = System.currentTimeMillis()
        val result = runCatching {
            val url = URI("http://$address${ListeningPartyProtocol.PATH_STATE}").toURL()
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4_000
                readTimeout = 6_000
                setRequestProperty(LanSyncProtocol.HEADER_PIN, pin)
                setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_ID, clientId)
                setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_NAME, name)
                setRequestProperty(ListeningPartyProtocol.HEADER_PLATFORM, "Desktop")
            }
            try {
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) error(body.ifBlank { "Host returned HTTP $code" })
                PartyStateSnapshot.fromJson(body) ?: error("Host returned unreadable party state.")
            } finally {
                conn.disconnect()
            }
        }
        val t3 = System.currentTimeMillis()
        result.onSuccess { snapshot ->
            clockSync.record(t0, snapshot.serverTimeMs, t3)
        }
        return result
    }

    private suspend fun applySnapshot(
        snapshot: PartyStateSnapshot,
        address: String,
        pin: String,
        name: String
    ) {
        lastSnapshot = snapshot
        val track = snapshot.track
        if (track == null) {
            if (loadedTrackId != null) {
                partyEngine.stop(wait = false)
                loadedTrackId = null
                loadedCoverTrackId = null
            }
            _state.update {
                it.copy(
                    connected = true,
                    connecting = false,
                    hostAddress = address,
                    hostName = snapshot.hostName,
                    allowGuestControl = snapshot.allowGuestControl,
                    track = null,
                    playing = false,
                    positionMs = 0L,
                    durationMs = 0L,
                    cover = null,
                    listeners = snapshot.listeners,
                    rttMs = clockSync.bestRttMs,
                    statusNote = "Waiting for host to play a song",
                    error = null
                )
            }
            return
        }

        if (track.trackId != loadedTrackId) {
            _state.update {
                it.copy(
                    connected = true,
                    connecting = false,
                    hostAddress = address,
                    hostName = snapshot.hostName,
                    allowGuestControl = snapshot.allowGuestControl,
                    track = track,
                    playing = snapshot.playing,
                    durationMs = track.durationMs,
                    listeners = snapshot.listeners,
                    rttMs = clockSync.bestRttMs,
                    statusNote = "Buffering ${track.title}…",
                    error = null
                )
            }

            val audioFile = downloadAudioIfNeeded(address, pin, track.trackId, track.fileExt)
            if (audioFile == null || activeAddress != address) {
                _state.update { it.copy(statusNote = "Failed to fetch track audio") }
                return
            }

            val coverBitmap = if (track.hasCover && loadedCoverTrackId != track.trackId) {
                loadedCoverTrackId = track.trackId
                fetchCover(address, pin, track.trackId)
            } else if (!track.hasCover) {
                loadedCoverTrackId = null
                null
            } else {
                _state.value.cover
            }

            // Re-fetch or recompute projected position AFTER download completes so transfer time is compensated.
            val freshSnapshot = fetchStateOnce(address, pin, name).getOrNull()?.takeIf {
                it.active && it.track?.trackId == track.trackId
            } ?: snapshot
            lastSnapshot = freshSnapshot

            val targetMs = PartySyncMath.targetPositionMs(freshSnapshot, clockSync.estimatedServerNowMs())
            val desktopTrack = DesktopTrack(
                file = audioFile,
                title = track.title,
                artist = track.artist,
                album = track.album,
                durationMs = track.durationMs,
                trackNumber = null,
                year = null,
                sizeBytes = audioFile.length()
            )
            partyEngine.effects.speed = freshSnapshot.playbackSpeed.coerceIn(0.5f, 2.0f)
            if (freshSnapshot.playing) {
                partyEngine.play(desktopTrack, targetMs)
            } else {
                partyEngine.prepare(desktopTrack, targetMs)
            }
            loadedTrackId = track.trackId
            lastHardSeekMs = System.currentTimeMillis()

            val nextId = freshSnapshot.nextTrackId
            if (!nextId.isNullOrBlank() && nextId != track.trackId) {
                prefetchJob?.cancel()
                prefetchJob = scope.launch {
                    downloadAudioIfNeeded(address, pin, nextId, "dat")
                }
            }

            _state.update {
                it.copy(
                    connected = true,
                    connecting = false,
                    hostAddress = address,
                    hostName = freshSnapshot.hostName,
                    allowGuestControl = freshSnapshot.allowGuestControl,
                    track = track,
                    playing = freshSnapshot.playing,
                    positionMs = targetMs,
                    durationMs = track.durationMs,
                    cover = coverBitmap,
                    listeners = freshSnapshot.listeners,
                    rttMs = clockSync.bestRttMs,
                    statusNote = syncStatusLabel(freshSnapshot.playing, clockSync.bestRttMs, 0L),
                    error = null
                )
            }
            return
        }

        // Ongoing drift correction on the already-loaded track.
        val now = System.currentTimeMillis()
        val targetMs = PartySyncMath.targetPositionMs(snapshot, clockSync.estimatedServerNowMs(now))
        val localPos = partyEngine.exactPositionMs()
        val localPlaying = partyEngine.status.value.playing
        val canHardSeek = (now - lastHardSeekMs) > HARD_SEEK_COOLDOWN_MS

        val action = PartySyncMath.computeDriftAction(
            localPosMs = localPos,
            localPlaying = localPlaying,
            targetMs = targetMs,
            hostPlaying = snapshot.playing,
            hostSpeed = snapshot.playbackSpeed,
            canHardSeek = canHardSeek
        )

        val driftMs = when (action) {
            is PartyDriftAction.Hold -> {
                partyEngine.effects.speed = action.speed
                0L
            }
            is PartyDriftAction.Nudge -> {
                partyEngine.effects.speed = action.speed
                action.driftMs
            }
            is PartyDriftAction.Seek -> {
                partyEngine.effects.speed = action.speed
                partyEngine.seekTo(action.targetMs)
                if (!localPlaying) partyEngine.setPlaying(true)
                lastHardSeekMs = now
                action.driftMs
            }
            is PartyDriftAction.PauseAt -> {
                partyEngine.effects.speed = snapshot.playbackSpeed.coerceIn(0.5f, 2.0f)
                if (localPlaying) partyEngine.setPlaying(false)
                if (action.shouldSeek) partyEngine.seekTo(action.targetMs)
                0L
            }
        }

        _state.update {
            it.copy(
                connected = true,
                connecting = false,
                hostAddress = address,
                hostName = snapshot.hostName,
                allowGuestControl = snapshot.allowGuestControl,
                track = track,
                playing = snapshot.playing,
                listeners = snapshot.listeners,
                rttMs = clockSync.bestRttMs,
                statusNote = syncStatusLabel(snapshot.playing, clockSync.bestRttMs, driftMs),
                error = null
            )
        }
    }

    private fun syncStatusLabel(playing: Boolean, rttMs: Long, driftMs: Long): String {
        if (!playing) return "Paused by host"
        val rttPart = if (rttMs >= 0L) "${rttMs} ms RTT" else "Synced"
        return if (kotlin.math.abs(driftMs) > PartySyncMath.SOFT_DEADBAND_MS) {
            "$rttPart · syncing (${driftMs} ms)"
        } else {
            "$rttPart · in sync"
        }
    }

    private fun downloadAudioIfNeeded(address: String, pin: String, trackId: String, fileExt: String): File? {
        cacheDir.mkdirs()
        val safeExt = fileExt.lowercase().filter { it.isLetterOrDigit() }.ifBlank { "audio" }
        // Reuse any cached file matching this trackId regardless of extension (e.g., from prefetch).
        cacheDir.listFiles()?.firstOrNull {
            it.isFile && !it.name.endsWith(".part") && it.nameWithoutExtension == trackId && it.length() > 0L
        }?.let { existing ->
            return existing
        }

        val target = File(cacheDir, "$trackId.$safeExt")
        val part = File(cacheDir, "$trackId.$safeExt.part")
        return runCatching {
            val url = URI("http://$address${ListeningPartyProtocol.PATH_AUDIO}?trackId=$trackId").toURL()
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 30_000
                setRequestProperty(LanSyncProtocol.HEADER_PIN, pin)
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) error("Audio HTTP $code")
                conn.inputStream.use { input ->
                    FileOutputStream(part).use { out ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                }
            } finally {
                conn.disconnect()
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            pruneCache(keepName = target.name)
            target
        }.onFailure {
            runCatching { part.delete() }
        }.getOrNull()
    }

    private fun fetchCover(address: String, pin: String, trackId: String): ImageBitmap? = runCatching {
        val url = URI("http://$address${ListeningPartyProtocol.PATH_COVER}?trackId=$trackId").toURL()
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 3_000
            readTimeout = 5_000
            setRequestProperty(LanSyncProtocol.HEADER_PIN, pin)
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            val bytes = conn.inputStream.use { it.readBytes() }
            Thumbnails.decodeScaled(bytes)
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun pruneCache(keepName: String) {
        val files = cacheDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") } ?: return
        if (files.size <= MAX_CACHED_FILES) return
        files.filter { it.name != keepName }
            .sortedBy { it.lastModified() }
            .take((files.size - MAX_CACHED_FILES).coerceAtLeast(0))
            .forEach { runCatching { it.delete() } }
    }

    private companion object {
        const val HARD_SEEK_COOLDOWN_MS = 1_500L
        const val MAX_TRANSIENT_FAILURES = 8
        const val MAX_CACHED_FILES = 3
    }
}
