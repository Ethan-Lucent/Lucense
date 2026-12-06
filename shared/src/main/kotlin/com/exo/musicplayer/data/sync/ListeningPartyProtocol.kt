package com.exo.musicplayer.data.sync

import java.util.Locale
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

object ListeningPartyProtocol {
    const val VERSION = 1
    const val PATH_STATE = "/lucense/party/state"
    const val PATH_AUDIO = "/lucense/party/audio"
    const val PATH_COVER = "/lucense/party/cover"
    const val PATH_COMMAND = "/lucense/party/command"
    const val PATH_LEAVE = "/lucense/party/leave"

    const val HEADER_CLIENT_ID = "X-Lucense-Client-Id"
    const val HEADER_CLIENT_NAME = "X-Lucense-Client-Name"
    const val HEADER_PLATFORM = "X-Lucense-Platform"

    const val DISCOVERY_PORT = 45821
    const val DISCOVERY_PROBE = "LUCENSE_PARTY_DISCOVER_V1"

    const val LISTENER_TIMEOUT_MS = 15_000L
    const val POLL_INTERVAL_MS = 750L

    fun audioMimeType(ext: String): String = when (ext.trim().lowercase(Locale.ROOT).removePrefix(".")) {
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "ogg", "oga", "opus" -> "audio/ogg"
        "m4a", "aac", "mp4" -> "audio/mp4"
        "wav", "wave" -> "audio/wav"
        "webm" -> "audio/webm"
        "aif", "aiff", "aifc" -> "audio/aiff"
        else -> "application/octet-stream"
    }

    /**
     * Parses a single HTTP Range header (`bytes=start-end`, `bytes=start-`, or `bytes=-suffix`)
     * against [fileLength]. Returns `null` for missing, multi-range, malformed, or
     * unsatisfiable ranges.
     */
    fun parseByteRange(rangeHeader: String?, fileLength: Long): LongRange? {
        if (fileLength <= 0L || rangeHeader.isNullOrBlank()) return null
        val trimmed = rangeHeader.trim()
        if (!trimmed.startsWith("bytes=", ignoreCase = true)) return null
        val spec = trimmed.substring(6).trim()
        if (spec.isEmpty() || ',' in spec) return null
        val dash = spec.indexOf('-')
        if (dash < 0) return null

        val startPart = spec.substring(0, dash).trim()
        val endPart = spec.substring(dash + 1).trim()

        return if (startPart.isEmpty()) {
            // Suffix range: bytes=-suffix
            val suffix = endPart.toLongOrNull() ?: return null
            if (suffix <= 0L) return null
            val start = (fileLength - suffix).coerceAtLeast(0L)
            start..(fileLength - 1L)
        } else {
            val start = startPart.toLongOrNull() ?: return null
            if (start < 0L || start >= fileLength) return null
            val end = if (endPart.isEmpty()) {
                fileLength - 1L
            } else {
                val parsedEnd = endPart.toLongOrNull() ?: return null
                if (parsedEnd < start) return null
                parsedEnd.coerceAtMost(fileLength - 1L)
            }
            if (start > end) null else start..end
        }
    }
}

data class PartyTrackInfo(
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val fileExt: String,
    val hasCover: Boolean
) {
    fun toJsonObj(): JSONObject = JSONObject()
        .put("trackId", trackId)
        .put("title", title)
        .put("artist", artist)
        .put("album", album)
        .put("durationMs", durationMs)
        .put("fileExt", fileExt)
        .put("hasCover", hasCover)

    fun toJson(): String = toJsonObj().toString()

    companion object {
        fun fromJsonObj(obj: JSONObject): PartyTrackInfo? {
            val trackId = obj.optString("trackId").trim()
            val title = obj.optString("title").trim()
            if (trackId.isEmpty() || title.isEmpty()) return null
            return PartyTrackInfo(
                trackId = trackId,
                title = title,
                artist = obj.optString("artist", ""),
                album = obj.optString("album", ""),
                durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L),
                fileExt = obj.optString("fileExt", ""),
                hasCover = obj.optBoolean("hasCover", false)
            )
        }

        fun fromJson(raw: String): PartyTrackInfo? = runCatching {
            fromJsonObj(JSONObject(raw))
        }.getOrNull()
    }
}

data class PartyListener(
    val id: String,
    val name: String,
    val platform: String
) {
    fun toJsonObj(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("platform", platform)

    fun toJson(): String = toJsonObj().toString()

    companion object {
        fun fromJsonObj(obj: JSONObject): PartyListener? {
            val id = obj.optString("id").trim()
            if (id.isEmpty()) return null
            return PartyListener(
                id = id,
                name = obj.optString("name", "Listener").ifBlank { "Listener" },
                platform = obj.optString("platform", "Desktop").ifBlank { "Desktop" }
            )
        }

        fun fromJson(raw: String): PartyListener? = runCatching {
            fromJsonObj(JSONObject(raw))
        }.getOrNull()
    }
}

data class PartyStateSnapshot(
    val active: Boolean,
    val hostName: String,
    val allowGuestControl: Boolean,
    val serverTimeMs: Long,
    val revision: Long,
    val track: PartyTrackInfo?,
    val nextTrackId: String?,
    val playing: Boolean,
    val positionMs: Long,
    val playbackSpeed: Float,
    val listeners: List<PartyListener>
) {
    fun toJson(): String {
        val listenersArr = JSONArray()
        for (listener in listeners) {
            listenersArr.put(listener.toJsonObj())
        }
        val root = JSONObject()
            .put("version", ListeningPartyProtocol.VERSION)
            .put("active", active)
            .put("hostName", hostName)
            .put("allowGuestControl", allowGuestControl)
            .put("serverTimeMs", serverTimeMs)
            .put("revision", revision)
            .put("playing", playing)
            .put("positionMs", positionMs)
            .put("playbackSpeed", playbackSpeed.toDouble())
            .put("listeners", listenersArr)
        if (track != null) {
            root.put("track", track.toJsonObj())
        } else {
            root.put("track", JSONObject.NULL)
        }
        if (nextTrackId != null) {
            root.put("nextTrackId", nextTrackId)
        } else {
            root.put("nextTrackId", JSONObject.NULL)
        }
        return root.toString()
    }

    companion object {
        fun fromJson(raw: String): PartyStateSnapshot? = runCatching {
            val root = JSONObject(raw)
            val trackObj = root.optJSONObject("track")
            val track = trackObj?.let { PartyTrackInfo.fromJsonObj(it) }
            val nextRaw = if (root.isNull("nextTrackId")) "" else root.optString("nextTrackId", "")
            val nextTrackId = nextRaw.trim().takeIf { it.isNotEmpty() }

            val listeners = mutableListOf<PartyListener>()
            val lArr = root.optJSONArray("listeners") ?: JSONArray()
            for (i in 0 until lArr.length()) {
                val obj = lArr.optJSONObject(i) ?: continue
                PartyListener.fromJsonObj(obj)?.let { listeners.add(it) }
            }

            PartyStateSnapshot(
                active = root.optBoolean("active", false),
                hostName = root.optString("hostName", "Lucense"),
                allowGuestControl = root.optBoolean("allowGuestControl", false),
                serverTimeMs = root.optLong("serverTimeMs", 0L),
                revision = root.optLong("revision", 0L),
                track = track,
                nextTrackId = nextTrackId,
                playing = root.optBoolean("playing", false),
                positionMs = root.optLong("positionMs", 0L).coerceAtLeast(0L),
                playbackSpeed = root.optDouble("playbackSpeed", 1.0).toFloat().coerceIn(0.5f, 2.0f),
                listeners = listeners
            )
        }.getOrNull()
    }
}

enum class PartyAction(val wire: String) {
    TOGGLE_PLAY("toggle_play"),
    PLAY("play"),
    PAUSE("pause"),
    NEXT("next"),
    PREVIOUS("previous"),
    SEEK("seek");

    companion object {
        fun fromWire(v: String): PartyAction? = entries.firstOrNull { it.wire == v }
    }
}

data class PartyCommand(
    val action: PartyAction,
    val positionMs: Long = 0L
) {
    fun toJson(): String = JSONObject()
        .put("version", ListeningPartyProtocol.VERSION)
        .put("action", action.wire)
        .put("positionMs", positionMs)
        .toString()

    companion object {
        fun fromJson(raw: String): PartyCommand? = runCatching {
            val root = JSONObject(raw)
            val action = PartyAction.fromWire(root.optString("action").trim()) ?: return null
            PartyCommand(
                action = action,
                positionMs = root.optLong("positionMs", 0L).coerceAtLeast(0L)
            )
        }.getOrNull()
    }
}

data class DiscoveredParty(
    val hostName: String,
    val address: String,
    val listeners: Int,
    val nowPlaying: String
) {
    fun toJson(): String = JSONObject()
        .put("version", ListeningPartyProtocol.VERSION)
        .put("hostName", hostName)
        .put("address", address)
        .put("listeners", listeners)
        .put("nowPlaying", nowPlaying)
        .toString()

    companion object {
        fun fromJson(raw: String): DiscoveredParty? = runCatching {
            val root = JSONObject(raw)
            val address = root.optString("address").trim()
            if (address.isEmpty()) return null
            DiscoveredParty(
                hostName = root.optString("hostName", "Lucense Host").ifBlank { "Lucense Host" },
                address = address,
                listeners = root.optInt("listeners", 0).coerceAtLeast(0),
                nowPlaying = root.optString("nowPlaying", "")
            )
        }.getOrNull()
    }
}

class PartyClockSync(private val windowSize: Int = 8) {
    private data class Sample(val rttMs: Long, val offsetMs: Long)

    private val samples = ArrayDeque<Sample>()

    @Synchronized
    fun record(clientSendMs: Long, serverTimeMs: Long, clientRecvMs: Long) {
        val rtt = (clientRecvMs - clientSendMs).coerceAtLeast(0L)
        val offset = serverTimeMs - (clientSendMs + rtt / 2L)
        samples.addLast(Sample(rtt, offset))
        while (samples.size > windowSize.coerceAtLeast(1)) {
            samples.removeFirst()
        }
    }

    val offsetMs: Long
        @Synchronized get() = samples.minByOrNull { it.rttMs }?.offsetMs ?: 0L

    val bestRttMs: Long
        @Synchronized get() = samples.minByOrNull { it.rttMs }?.rttMs ?: -1L

    fun estimatedServerNowMs(clientNowMs: Long = System.currentTimeMillis()): Long =
        clientNowMs + offsetMs

    @Synchronized
    fun reset() {
        samples.clear()
    }
}

sealed class PartyDriftAction {
    data class Hold(val speed: Float) : PartyDriftAction()
    data class Nudge(val speed: Float, val driftMs: Long) : PartyDriftAction()
    data class Seek(val targetMs: Long, val speed: Float, val driftMs: Long) : PartyDriftAction()
    data class PauseAt(val targetMs: Long, val shouldSeek: Boolean) : PartyDriftAction()
}

object PartySyncMath {
    const val SOFT_DEADBAND_MS = 120L
    const val HARD_SEEK_THRESHOLD_MS = 650L
    const val PAUSED_SEEK_THRESHOLD_MS = 250L
    const val NUDGE_FACTOR = 0.03f

    fun targetPositionMs(snapshot: PartyStateSnapshot, estimatedServerNowMs: Long): Long {
        if (!snapshot.playing) return snapshot.positionMs.coerceAtLeast(0L)
        val elapsedMs = (estimatedServerNowMs - snapshot.serverTimeMs).coerceAtLeast(0L)
        val projected = snapshot.positionMs + (elapsedMs * snapshot.playbackSpeed.coerceIn(0.5f, 2.0f)).toLong()
        val duration = snapshot.track?.durationMs ?: 0L
        return if (duration > 0L) projected.coerceIn(0L, duration) else projected.coerceAtLeast(0L)
    }

    fun computeDriftAction(
        localPosMs: Long,
        localPlaying: Boolean,
        targetMs: Long,
        hostPlaying: Boolean,
        hostSpeed: Float,
        canHardSeek: Boolean
    ): PartyDriftAction {
        val base = hostSpeed.coerceIn(0.5f, 2.0f)
        if (!hostPlaying) {
            return PartyDriftAction.PauseAt(
                targetMs = targetMs,
                shouldSeek = abs(localPosMs - targetMs) > PAUSED_SEEK_THRESHOLD_MS
            )
        }
        val drift = localPosMs - targetMs
        if (!localPlaying) {
            return PartyDriftAction.Seek(targetMs, base, drift)
        }
        val absDrift = abs(drift)
        if (absDrift <= SOFT_DEADBAND_MS) {
            return PartyDriftAction.Hold(base)
        }
        if (absDrift > HARD_SEEK_THRESHOLD_MS && canHardSeek) {
            return PartyDriftAction.Seek(targetMs, base, drift)
        }
        val factor = if (drift < 0L) 1f + NUDGE_FACTOR else 1f - NUDGE_FACTOR
        return PartyDriftAction.Nudge((base * factor).coerceIn(0.5f, 2.0f), drift)
    }
}
