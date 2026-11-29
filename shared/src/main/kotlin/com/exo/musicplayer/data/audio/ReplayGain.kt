package com.exo.musicplayer.data.audio

import java.io.File
import java.io.RandomAccessFile
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Standard ReplayGain & Opus R128 loudness metadata parsed directly from audio files.
 *
 * Supports:
 * - Vorbis comments (FLAC, OGG Vorbis, Opus): `REPLAYGAIN_TRACK_GAIN`, `REPLAYGAIN_ALBUM_GAIN`,
 *   `REPLAYGAIN_TRACK_PEAK`, `REPLAYGAIN_ALBUM_PEAK`, `R128_TRACK_GAIN`, `R128_ALBUM_GAIN`
 * - ID3v2 `TXXX` user-defined text frames (MP3, WAV/AIFF with ID3)
 * - MP4/M4A `----` iTunes freeform atoms (`replaygain_track_gain`, etc.)
 *
 * Pure Kotlin over bounded header bytes (first 128 KB + trailing 4 KB) so it runs
 * identically on both Desktop and Android without extra native libraries or schema changes.
 */
data class ReplayGainInfo(
    val trackGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumGainDb: Float? = null,
    val albumPeak: Float? = null
) {
    /** Best available gain in dB (prefers track gain, falls back to album gain). */
    val effectiveGainDb: Float? get() = trackGainDb ?: albumGainDb

    /** Best available peak amplitude (0..1+). */
    val effectivePeak: Float? get() = if (trackGainDb != null) trackPeak else albumPeak

    /**
     * Converts ReplayGain dB into Lucense's stored `levelDb` representation
     * (relative to Lucense's `-14 dBFS` target, where `wanted = -14f - levelDb`).
     */
    fun toLucenseLevelDb(targetDbfs: Float = -14f): Float? =
        effectiveGainDb?.let { targetDbfs - it }

    /** Linear gain factor with clipping protection matching Lucense's Loudness rules. */
    fun linearGain(preferAlbum: Boolean = false): Float {
        val db = (if (preferAlbum) (albumGainDb ?: trackGainDb) else (trackGainDb ?: albumGainDb))
            ?: return 1f
        val peak = (if (preferAlbum) (albumPeak ?: trackPeak) else (trackPeak ?: albumPeak)) ?: 0f
        return gainFor(db, peak)
    }

    companion object {
        private const val MOST_DB = 12f
        private const val MAX_HEADER_BYTES = 131_072

        fun gainFor(gainDb: Float, peak: Float = 0f): Float {
            val maxPositiveDb = if (peak > 0.001f) MOST_DB else 6f
            val clampedDb = gainDb.coerceIn(-MOST_DB, maxPositiveDb)
            val gain = 10f.pow(clampedDb / 20f)
            val headroom = if (peak > 0.001f) 0.99f / peak else gain
            return max(0.05f, min(gain, headroom))
        }

        /** Parses ReplayGain values from a case-insensitive map of raw tag keys to values. */
        fun fromTags(tags: Map<String, String>): ReplayGainInfo? {
            if (tags.isEmpty()) return null
            val norm = HashMap<String, String>(tags.size)
            for ((k, v) in tags) norm[k.trim().uppercase()] = v.trim()

            var trackGain = parseDb(norm["REPLAYGAIN_TRACK_GAIN"])
            var albumGain = parseDb(norm["REPLAYGAIN_ALBUM_GAIN"])
            val trackPeak = parsePeak(norm["REPLAYGAIN_TRACK_PEAK"])
            val albumPeak = parsePeak(norm["REPLAYGAIN_ALBUM_PEAK"])

            // Opus R128 tags store Q7.8 fixed-point dB relative to -23 LUFS (+5 dB to align with -18 LUFS ReplayGain).
            if (trackGain == null) trackGain = parseR128(norm["R128_TRACK_GAIN"])
            if (albumGain == null) albumGain = parseR128(norm["R128_ALBUM_GAIN"])

            if (trackGain == null && albumGain == null) return null
            return ReplayGainInfo(trackGain, trackPeak, albumGain, albumPeak)
        }

        /** Reads standard ReplayGain / R128 tags from [file]'s header bytes; null if none present. */
        fun readFromFile(file: File): ReplayGainInfo? {
            if (!file.isFile || file.length() <= 16L) return null
            val bytes = runCatching {
                RandomAccessFile(file, "r").use { raf ->
                    val len = min(raf.length(), MAX_HEADER_BYTES.toLong()).toInt()
                    ByteArray(len).also { raf.readFully(it) }
                }
            }.getOrNull() ?: return null
            return parseHeaderBytes(bytes)
        }

        internal fun parseHeaderBytes(bytes: ByteArray): ReplayGainInfo? {
            val text = String(bytes, Charsets.ISO_8859_1)
            val found = LinkedHashMap<String, String>()
            // Matches Vorbis/Opus/FLAC `KEY=VALUE`, ID3v2 TXXX `KEY\0VALUE`, and MP4 freeform `KEY...data...VALUE`.
            val keyPattern = Regex(
                "(?i)(REPLAYGAIN_TRACK_GAIN|REPLAYGAIN_ALBUM_GAIN|REPLAYGAIN_TRACK_PEAK|REPLAYGAIN_ALBUM_PEAK|R128_TRACK_GAIN|R128_ALBUM_GAIN)" +
                    "(?:=|\\u0000{1,2}|[\\u0000-\\u001F]{1,20}data[\\u0000-\\u001F]{8})" +
                    "([+-]?\\d+(?:\\.\\d+)?(?:\\s*dB)?)"
            )
            for (m in keyPattern.findAll(text)) {
                val key = m.groupValues[1].uppercase()
                val value = m.groupValues[2].trim()
                if (key !in found) found[key] = value
            }
            return fromTags(found)
        }

        internal fun parseDb(raw: String?): Float? {
            if (raw.isNullOrBlank()) return null
            val cleaned = raw.trim().removeSuffix("dB").removeSuffix("DB").removeSuffix("db").trim()
            return cleaned.toFloatOrNull()?.takeIf { it.isFinite() && it in -60f..60f }
        }

        internal fun parsePeak(raw: String?): Float? {
            if (raw.isNullOrBlank()) return null
            return raw.trim().toFloatOrNull()?.takeIf { it.isFinite() && it > 0f && it <= 10f }
        }

        internal fun parseR128(raw: String?): Float? {
            val q78 = raw?.trim()?.toIntOrNull() ?: return null
            return (q78 / 256f + 5f).takeIf { it in -60f..60f }
        }
    }
}
