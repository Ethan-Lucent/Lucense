package com.exo.musicplayer.desktop.system

import com.exo.musicplayer.data.sync.DiscoveredParty
import com.exo.musicplayer.data.sync.LanPartyBeacon
import com.exo.musicplayer.data.sync.ListeningPartyProtocol
import com.exo.musicplayer.data.sync.PartyCommand
import com.exo.musicplayer.data.sync.PartyListener
import com.exo.musicplayer.data.sync.PartyStateSnapshot
import com.exo.musicplayer.data.sync.PartyTrackInfo
import com.exo.musicplayer.desktop.library.DesktopTrack
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

interface ListeningPartyHostHandler {
    fun getState(clientId: String?, clientName: String?, platform: String?): PartyStateSnapshot
    fun resolveAudioFile(trackId: String): Pair<File, String>?
    fun resolveCoverBytes(trackId: String): Pair<ByteArray, String>?
    fun handleCommand(clientId: String?, command: PartyCommand): Result<PartyStateSnapshot>
    fun handleLeave(clientId: String?)
}

/**
 * Host state & track-registry coordinator for LAN Listening Parties.
 *
 * Only tracks explicitly registered as current, up-next, or recent are served
 * over HTTP by opaque [trackId] hashes — arbitrary filesystem paths are never
 * exposed to clients.
 */
class ListeningPartyHost(
    private val hostName: () -> String,
    private val addressProvider: () -> String,
    private val currentTrack: () -> DesktopTrack?,
    private val nextTrack: () -> DesktopTrack?,
    private val isPlaying: () -> Boolean,
    private val positionMs: () -> Long,
    private val playbackSpeed: () -> Float,
    private val coverBytesProvider: (DesktopTrack) -> ByteArray?,
    private val onCommand: (PartyCommand) -> Unit,
    private val onListenersChanged: (List<PartyListener>) -> Unit = {}
) : ListeningPartyHostHandler {

    private data class ListenerRecord(val listener: PartyListener, val lastSeenMs: Long)
    private data class ServedEntry(val track: DesktopTrack, val touchedAtMs: Long)

    @Volatile var active: Boolean = false
        private set
    @Volatile var allowGuestControl: Boolean = false

    private val revision = AtomicLong(1L)
    private val listeners = ConcurrentHashMap<String, ListenerRecord>()
    private val servedTracks = ConcurrentHashMap<String, ServedEntry>()
    private val coverCache = ConcurrentHashMap<String, Pair<ByteArray, String>>()
    private val listenerLock = Any()

    private val beacon = LanPartyBeacon {
        if (!active) return@LanPartyBeacon null
        val addr = addressProvider().trim()
        if (addr.isEmpty()) return@LanPartyBeacon null
        val track = currentTrack()
        val nowPlaying = track?.let { "${it.displayArtist} — ${it.title}" }.orEmpty()
        DiscoveredParty(
            hostName = hostName(),
            address = addr,
            listeners = currentListeners().size,
            nowPlaying = nowPlaying
        )
    }

    fun start() {
        active = true
        revision.incrementAndGet()
        registerActiveTracks()
        beacon.start()
    }

    fun stop() {
        active = false
        beacon.stop()
        val hadListeners = synchronized(listenerLock) {
            val had = listeners.isNotEmpty()
            listeners.clear()
            had
        }
        servedTracks.clear()
        coverCache.clear()
        revision.incrementAndGet()
        if (hadListeners) onListenersChanged(emptyList())
    }

    fun bumpRevision() {
        if (active) revision.incrementAndGet()
    }

    fun currentListeners(): List<PartyListener> {
        val now = System.currentTimeMillis()
        synchronized(listenerLock) {
            pruneExpiredLocked(now)
            return sortedListenersLocked()
        }
    }

    override fun getState(clientId: String?, clientName: String?, platform: String?): PartyStateSnapshot {
        val now = System.currentTimeMillis()
        var notifyList: List<PartyListener>? = null
        synchronized(listenerLock) {
            val beforeIds = listeners.keys.toSet()
            val beforeNames = listeners.mapValues { it.value.listener }
            if (active && !clientId.isNullOrBlank()) {
                val cleanId = clientId.trim().take(64)
                val cleanName = clientName?.trim()?.takeIf { it.isNotEmpty() }?.take(64) ?: "Listener"
                val cleanPlatform = platform?.trim()?.takeIf { it.isNotEmpty() }?.take(32) ?: "Desktop"
                listeners[cleanId] = ListenerRecord(
                    listener = PartyListener(cleanId, cleanName, cleanPlatform),
                    lastSeenMs = now
                )
            }
            pruneExpiredLocked(now)
            val afterNames = listeners.mapValues { it.value.listener }
            if (beforeIds != listeners.keys || beforeNames != afterNames) {
                notifyList = sortedListenersLocked()
            }
        }
        notifyList?.let(onListenersChanged)

        val current = currentTrack()
        val next = nextTrack()
        val currentId = current?.let { registerTrack(it, now) }
        val nextId = next?.let { registerTrack(it, now) }
        val listenersList = currentListeners()

        val trackInfo = if (active && current != null && currentId != null) {
            val cover = coverForTrack(currentId, current)
            PartyTrackInfo(
                trackId = currentId,
                title = current.title,
                artist = current.displayArtist,
                album = current.displayAlbum,
                durationMs = current.durationMs.coerceAtLeast(0L),
                fileExt = current.file.extension.lowercase(),
                hasCover = cover != null
            )
        } else {
            null
        }

        return PartyStateSnapshot(
            active = active,
            hostName = hostName(),
            allowGuestControl = allowGuestControl,
            serverTimeMs = System.currentTimeMillis(),
            revision = revision.get(),
            track = trackInfo,
            nextTrackId = if (active) nextId else null,
            playing = active && isPlaying(),
            positionMs = if (active) positionMs().coerceAtLeast(0L) else 0L,
            playbackSpeed = playbackSpeed().coerceIn(0.5f, 2.0f),
            listeners = listenersList
        )
    }

    override fun resolveAudioFile(trackId: String): Pair<File, String>? {
        if (!active || trackId.isBlank()) return null
        val entry = servedTracks[trackId] ?: return null
        val file = entry.track.file
        if (!file.isFile) return null
        return file to ListeningPartyProtocol.audioMimeType(file.extension)
    }

    override fun resolveCoverBytes(trackId: String): Pair<ByteArray, String>? {
        if (!active || trackId.isBlank()) return null
        coverCache[trackId]?.let { return it }
        val entry = servedTracks[trackId] ?: return null
        return coverForTrack(trackId, entry.track)
    }

    override fun handleCommand(clientId: String?, command: PartyCommand): Result<PartyStateSnapshot> {
        if (!active) return Result.failure(IllegalStateException("Listening Party is not active."))
        if (!allowGuestControl) return Result.failure(SecurityException("Host has locked playback controls."))
        onCommand(command)
        revision.incrementAndGet()
        return Result.success(getState(clientId, null, null))
    }

    override fun handleLeave(clientId: String?) {
        if (clientId.isNullOrBlank()) return
        val updated = synchronized(listenerLock) {
            val removed = listeners.remove(clientId.trim()) != null
            if (removed) sortedListenersLocked() else null
        }
        updated?.let(onListenersChanged)
    }

    private fun registerActiveTracks() {
        val now = System.currentTimeMillis()
        currentTrack()?.let { registerTrack(it, now) }
        nextTrack()?.let { registerTrack(it, now) }
    }

    private fun registerTrack(track: DesktopTrack, now: Long): String {
        val id = trackIdOf(track.file)
        servedTracks[id] = ServedEntry(track, now)
        if (servedTracks.size > MAX_SERVED_TRACKS) {
            val currentId = currentTrack()?.let { trackIdOf(it.file) }
            val nextId = nextTrack()?.let { trackIdOf(it.file) }
            val candidates = servedTracks.entries
                .filter { it.key != currentId && it.key != nextId }
                .sortedBy { it.value.touchedAtMs }
            val toDrop = servedTracks.size - MAX_SERVED_TRACKS
            candidates.take(toDrop.coerceAtLeast(0)).forEach { servedTracks.remove(it.key) }
        }
        return id
    }

    private fun coverForTrack(trackId: String, track: DesktopTrack): Pair<ByteArray, String>? {
        coverCache[trackId]?.let { return it }
        val bytes = runCatching { coverBytesProvider(track) }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        val mime = detectImageMime(bytes)
        val pair = bytes to mime
        if (coverCache.size >= MAX_COVER_CACHE) {
            val keepId = currentTrack()?.let { trackIdOf(it.file) }
            coverCache.keys.firstOrNull { it != keepId && it != trackId }?.let { coverCache.remove(it) }
        }
        coverCache[trackId] = pair
        return pair
    }

    private fun pruneExpiredLocked(now: Long) {
        val it = listeners.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if (now - entry.value.lastSeenMs > ListeningPartyProtocol.LISTENER_TIMEOUT_MS) {
                it.remove()
            }
        }
    }

    private fun sortedListenersLocked(): List<PartyListener> =
        listeners.values.map { it.listener }.sortedBy { it.name.lowercase() }

    companion object {
        private const val MAX_SERVED_TRACKS = 6
        private const val MAX_COVER_CACHE = 2

        fun trackIdOf(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = "${file.absolutePath}|${file.length()}|${file.lastModified()}"
            val bytes = digest.digest(input.toByteArray(Charsets.UTF_8))
            return bytes.take(8).joinToString("") { "%02x".format(it) }
        }

        private fun detectImageMime(bytes: ByteArray): String {
            if (bytes.size >= 4 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte()
            ) {
                return "image/png"
            }
            return "image/jpeg"
        }
    }
}
