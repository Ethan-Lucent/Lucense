package com.exo.musicplayer.data.sync

import android.content.Context
import android.os.Build
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class AndroidPartyState(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val hostAddress: String = "",
    val hostPin: String = "",
    val hostName: String = "",
    val allowGuestControl: Boolean = false,
    val track: PartyTrackInfo? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val coverUrl: String? = null,
    val listeners: List<PartyListener> = emptyList(),
    val rttMs: Long = -1L,
    val statusNote: String? = null,
    val error: String? = null
)

/**
 * Guest client for joining a LAN Listening Party from Lucense Android.
 *
 * Streams the host's active track directly over HTTP with byte-range seeking
 * via a dedicated [ExoPlayer] instance and stays locked to the host's clock
 * using [PartyClockSync] and [PartySyncMath].
 */
@androidx.annotation.OptIn(UnstableApi::class)
class ListeningPartyClient(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val clockSync = PartyClockSync()
    private val clientId = UUID.randomUUID().toString()
    private val httpFactory = DefaultHttpDataSource.Factory()
        .setConnectTimeoutMs(5_000)
        .setReadTimeoutMs(15_000)
        .setAllowCrossProtocolRedirects(true)

    private var player: ExoPlayer? = null
    private var pollJob: Job? = null
    private var tickerJob: Job? = null

    private var activeAddress: String = ""
    private var activePin: String = ""
    private var activeName: String = ""
    private var loadedTrackId: String? = null
    private var lastHardSeekMs: Long = 0L
    private var lastSnapshot: PartyStateSnapshot? = null

    private val _state = MutableStateFlow(AndroidPartyState())
    val state: StateFlow<AndroidPartyState> = _state.asStateFlow()

    fun join(address: String, pin: String, deviceName: String) {
        val cleanAddr = address.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        val cleanPin = pin.trim()
        val cleanName = deviceName.trim().ifBlank {
            "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" }
        }

        if (!cleanAddr.contains(':')) {
            _state.update { it.copy(error = "Enter PC address as IP:port (for example 192.168.1.42:54321).") }
            return
        }
        if (cleanPin.length != 6 || cleanPin.any { !it.isDigit() }) {
            _state.update { it.copy(error = "Enter the 6-digit PIN shown on Lucense Desktop.") }
            return
        }

        val prevAddr = activeAddress
        val prevPin = activePin
        cancelJobs()
        if (prevAddr.isNotEmpty() && prevPin.isNotEmpty()) {
            scope.launch(Dispatchers.IO) { postLeave(prevAddr, prevPin) }
        }

        activeAddress = cleanAddr
        activePin = cleanPin
        activeName = cleanName
        loadedTrackId = null
        lastHardSeekMs = 0L
        lastSnapshot = null
        clockSync.reset()
        httpFactory.setDefaultRequestProperties(mapOf(LanSyncProtocol.HEADER_PIN to cleanPin))

        _state.value = AndroidPartyState(
            connecting = true,
            hostAddress = cleanAddr,
            hostPin = cleanPin,
            statusNote = "Connecting to $cleanAddr…"
        )

        pollJob = scope.launch(Dispatchers.Main.immediate) {
            var failures = 0
            try {
                while (isActive) {
                    val result = withContext(Dispatchers.IO) {
                        fetchStateOnce(cleanAddr, cleanPin, cleanName)
                    }
                    val snapshot = result.getOrNull()
                    if (snapshot == null) {
                        val err = result.exceptionOrNull()
                        if (!_state.value.connected) {
                            releasePlayerOnMain()
                            _state.value = AndroidPartyState(
                                hostAddress = cleanAddr,
                                error = err?.message ?: "Could not reach Host PC."
                            )
                            break
                        }
                        failures++
                        if (failures >= MAX_TRANSIENT_FAILURES) {
                            releasePlayerOnMain()
                            _state.value = AndroidPartyState(
                                hostAddress = cleanAddr,
                                error = err?.message ?: "Lost connection to Host PC."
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
                        releasePlayerOnMain()
                        _state.value = AndroidPartyState(
                            hostAddress = cleanAddr,
                            statusNote = if (_state.value.connected) msg else null,
                            error = if (_state.value.connected) null else msg
                        )
                        break
                    }

                    applySnapshotOnMain(snapshot, cleanAddr, cleanPin)
                    delay(ListeningPartyProtocol.POLL_INTERVAL_MS)
                }
            } catch (_: CancellationException) {
                // Normal cancellation.
            }
        }
    }

    fun sendCommand(action: PartyAction, positionMs: Long = 0L) {
        val addr = activeAddress
        val pin = activePin
        if (addr.isEmpty() || pin.isEmpty()) return
        scope.launch(Dispatchers.Main.immediate) {
            val t0 = System.currentTimeMillis()
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val url = URL("http://$addr${ListeningPartyProtocol.PATH_COMMAND}")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        doOutput = true
                        connectTimeout = 4_000
                        readTimeout = 6_000
                        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                        setRequestProperty(LanSyncProtocol.HEADER_PIN, pin)
                        setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_ID, clientId)
                        setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_NAME, activeName)
                        setRequestProperty(ListeningPartyProtocol.HEADER_PLATFORM, "Android")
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
            }
            val t3 = System.currentTimeMillis()
            res.onSuccess { snapshot ->
                clockSync.record(t0, snapshot.serverTimeMs, t3)
                lastHardSeekMs = 0L
                applySnapshotOnMain(snapshot, addr, pin)
            }.onFailure { err ->
                _state.update { it.copy(statusNote = err.message ?: "Command failed") }
            }
        }
    }

    fun resyncNow() {
        lastHardSeekMs = 0L
        val addr = activeAddress
        val pin = activePin
        if (addr.isEmpty() || pin.isEmpty()) return
        scope.launch(Dispatchers.Main.immediate) {
            val fresh = withContext(Dispatchers.IO) { fetchStateOnce(addr, pin, activeName) }.getOrNull()
            if (fresh != null && fresh.active) {
                applySnapshotOnMain(fresh, addr, pin)
            }
        }
    }

    fun leave() {
        val prevAddr = activeAddress
        val prevPin = activePin
        cancelJobs()
        activeAddress = ""
        activePin = ""
        loadedTrackId = null
        lastSnapshot = null
        if (prevAddr.isNotEmpty() && prevPin.isNotEmpty()) {
            scope.launch(Dispatchers.IO) { postLeave(prevAddr, prevPin) }
        }
        scope.launch(Dispatchers.Main.immediate) {
            releasePlayerOnMain()
            _state.value = AndroidPartyState()
        }
    }

    private fun cancelJobs() {
        pollJob?.cancel()
        pollJob = null
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val built = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(10_000, 25_000, 400, 800)
                    .build()
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .build().apply {
                setWakeMode(C.WAKE_MODE_NETWORK)
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        _state.update {
                            it.copy(statusNote = "Stream error (${error.errorCodeName}) — resyncing…")
                        }
                        loadedTrackId = null
                    }
                })
            }
        player = built
        return built
    }

    private fun releasePlayerOnMain() {
        tickerJob?.cancel()
        tickerJob = null
        player?.let { p ->
            p.stop()
            p.release()
        }
        player = null
        loadedTrackId = null
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch(Dispatchers.Main.immediate) {
            while (isActive) {
                val cur = _state.value
                val p = player
                if (cur.connected && p != null && loadedTrackId != null) {
                    val dur = p.duration.takeIf { it > 0L } ?: cur.durationMs
                    _state.update {
                        it.copy(
                            positionMs = p.currentPosition.coerceAtLeast(0L),
                            durationMs = dur
                        )
                    }
                }
                delay(250L)
            }
        }
    }

    private fun applySnapshotOnMain(snapshot: PartyStateSnapshot, address: String, pin: String) {
        lastSnapshot = snapshot
        val track = snapshot.track
        if (track == null) {
            player?.stop()
            loadedTrackId = null
            _state.update {
                it.copy(
                    connected = true,
                    connecting = false,
                    hostAddress = address,
                    hostPin = pin,
                    hostName = snapshot.hostName,
                    allowGuestControl = snapshot.allowGuestControl,
                    track = null,
                    playing = false,
                    positionMs = 0L,
                    durationMs = 0L,
                    coverUrl = null,
                    listeners = snapshot.listeners,
                    rttMs = clockSync.bestRttMs,
                    statusNote = "Waiting for host to play a song",
                    error = null
                )
            }
            return
        }

        val activePlayer = ensurePlayer()
        startTicker()
        val coverUrl = if (track.hasCover) {
            "http://$address${ListeningPartyProtocol.PATH_COVER}?trackId=${track.trackId}"
        } else {
            null
        }
        val now = System.currentTimeMillis()
        val targetMs = PartySyncMath.targetPositionMs(snapshot, clockSync.estimatedServerNowMs(now))

        if (track.trackId != loadedTrackId) {
            val audioUrl = "http://$address${ListeningPartyProtocol.PATH_AUDIO}?trackId=${track.trackId}"
            val item = MediaItem.Builder()
                .setMediaId(track.trackId)
                .setUri(audioUrl)
                .build()
            activePlayer.setMediaItem(item, targetMs)
            activePlayer.playbackParameters = PlaybackParameters(snapshot.playbackSpeed.coerceIn(0.5f, 2.0f))
            activePlayer.playWhenReady = snapshot.playing
            activePlayer.prepare()
            loadedTrackId = track.trackId
            lastHardSeekMs = now

            _state.update {
                it.copy(
                    connected = true,
                    connecting = false,
                    hostAddress = address,
                    hostPin = pin,
                    hostName = snapshot.hostName,
                    allowGuestControl = snapshot.allowGuestControl,
                    track = track,
                    playing = snapshot.playing,
                    positionMs = targetMs,
                    durationMs = track.durationMs,
                    coverUrl = coverUrl,
                    listeners = snapshot.listeners,
                    rttMs = clockSync.bestRttMs,
                    statusNote = syncStatusLabel(snapshot.playing, clockSync.bestRttMs, 0L),
                    error = null
                )
            }
            return
        }

        val readyOrBuffering = activePlayer.playbackState == Player.STATE_READY
        if (!readyOrBuffering) {
            activePlayer.playWhenReady = snapshot.playing
            _state.update {
                it.copy(
                    connected = true,
                    connecting = false,
                    hostAddress = address,
                    hostPin = pin,
                    hostName = snapshot.hostName,
                    allowGuestControl = snapshot.allowGuestControl,
                    track = track,
                    playing = snapshot.playing,
                    coverUrl = coverUrl,
                    listeners = snapshot.listeners,
                    rttMs = clockSync.bestRttMs,
                    statusNote = "Buffering…",
                    error = null
                )
            }
            return
        }

        val localPos = activePlayer.currentPosition.coerceAtLeast(0L)
        val localPlaying = activePlayer.isPlaying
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
                if (activePlayer.playbackParameters.speed != action.speed) {
                    activePlayer.playbackParameters = PlaybackParameters(action.speed)
                }
                0L
            }
            is PartyDriftAction.Nudge -> {
                if (activePlayer.playbackParameters.speed != action.speed) {
                    activePlayer.playbackParameters = PlaybackParameters(action.speed)
                }
                action.driftMs
            }
            is PartyDriftAction.Seek -> {
                activePlayer.playbackParameters = PlaybackParameters(action.speed)
                activePlayer.seekTo(action.targetMs)
                if (!activePlayer.playWhenReady) activePlayer.play()
                lastHardSeekMs = now
                action.driftMs
            }
            is PartyDriftAction.PauseAt -> {
                activePlayer.playbackParameters = PlaybackParameters(snapshot.playbackSpeed.coerceIn(0.5f, 2.0f))
                if (activePlayer.playWhenReady) activePlayer.pause()
                if (action.shouldSeek) activePlayer.seekTo(action.targetMs)
                0L
            }
        }

        _state.update {
            it.copy(
                connected = true,
                connecting = false,
                hostAddress = address,
                hostPin = pin,
                hostName = snapshot.hostName,
                allowGuestControl = snapshot.allowGuestControl,
                track = track,
                playing = snapshot.playing,
                positionMs = activePlayer.currentPosition.coerceAtLeast(0L),
                durationMs = activePlayer.duration.takeIf { d -> d > 0L } ?: track.durationMs,
                coverUrl = coverUrl,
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

    private fun fetchStateOnce(address: String, pin: String, name: String): Result<PartyStateSnapshot> {
        val t0 = System.currentTimeMillis()
        val result = runCatching {
            val url = URL("http://$address${ListeningPartyProtocol.PATH_STATE}")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4_000
                readTimeout = 6_000
                setRequestProperty(LanSyncProtocol.HEADER_PIN, pin)
                setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_ID, clientId)
                setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_NAME, name)
                setRequestProperty(ListeningPartyProtocol.HEADER_PLATFORM, "Android")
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

    private fun postLeave(address: String, pin: String) {
        runCatching {
            val url = URL("http://$address${ListeningPartyProtocol.PATH_LEAVE}")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 1_500
                readTimeout = 1_500
                setRequestProperty(LanSyncProtocol.HEADER_PIN, pin)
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

    private companion object {
        const val HARD_SEEK_COOLDOWN_MS = 1_500L
        const val MAX_TRANSIENT_FAILURES = 8
    }
}
