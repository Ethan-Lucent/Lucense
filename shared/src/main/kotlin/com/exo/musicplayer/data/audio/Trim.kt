package com.exo.musicplayer.data.audio

import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.math.sqrt

/** How the trimmer interprets the region between the two handles. */
enum class TrimMode { KEEP, REMOVE }

/**
 * Cutting a song down cleanly, after Riff's lossless trimmer
 * (github.com/rootscripts/riff, MIT), extended with middle/section removal,
 * silence detection, zoom bar slicing, and editable clock parsing.
 *
 * In [TrimMode.KEEP], ffmpeg copies the audio packets between the two points,
 * so what is kept sounds exactly as it did and saving takes a moment however
 * long the song. In [TrimMode.REMOVE], removing an intro or outro still stream-
 * copies a single range; cutting out a middle stretch splices the before and
 * after parts with a brief 15 ms crossfade in a single pass.
 */
object Trim {

    /** The shortest piece worth saving. */
    const val MIN_LENGTH_MS = 1_000L

    /** The shortest middle cut-out that counts as a real edit. */
    const val MIN_CUT_OUT_MS = 100L

    /** How much a nudge button moves a cut. */
    const val NUDGE_MS = 100L

    /** How much of the end is played by "Hear the end". */
    const val END_PREVIEW_MS = 4_000L

    /** Context played on each side of a cut-out splice by "Hear the join". */
    const val JOIN_PREVIEW_MS = 2_500L

    /** Gentle triangular crossfade across a cut-out splice so the join never clicks. */
    const val SPLICE_CROSSFADE_MS = 15L

    /** Intervals of the source file that remain in the finished song. */
    fun keptRanges(lengthMs: Long, startMs: Long, endMs: Long, mode: TrimMode): List<LongRange> {
        if (lengthMs <= 0L) return emptyList()
        val s = startMs.coerceIn(0L, lengthMs)
        val e = endMs.coerceIn(s, lengthMs)
        return when (mode) {
            TrimMode.KEEP -> if (e > s) listOf(s..e) else emptyList()
            TrimMode.REMOVE -> buildList {
                if (s > 0L) add(0L..s)
                if (e < lengthMs) add(e..lengthMs)
            }
        }
    }

    /** Final duration preserved in milliseconds. */
    fun keptDurationMs(lengthMs: Long, startMs: Long, endMs: Long, mode: TrimMode): Long =
        keptRanges(lengthMs, startMs, endMs, mode).sumOf { (it.last - it.first).coerceAtLeast(0L) }

    /** Total milliseconds discarded from the original song. */
    fun removedDurationMs(lengthMs: Long, startMs: Long, endMs: Long, mode: TrimMode): Long =
        (lengthMs - keptDurationMs(lengthMs, startMs, endMs, mode)).coerceAtLeast(0L)

    fun ffmpegArgs(input: String, output: String, startMs: Long, endMs: Long, title: String?): List<String> =
        buildList {
            addAll(listOf("-hide_banner", "-nostdin", "-loglevel", "error", "-y"))
            // Before the input, so ffmpeg seeks rather than reading up to the cut.
            if (startMs > 0) addAll(listOf("-ss", seconds(startMs)))
            addAll(listOf("-i", input))
            addAll(listOf("-t", seconds(endMs - startMs)))
            // The audio, and the cover when there is one.
            addAll(listOf("-map", "0:a", "-map", "0:v?", "-c", "copy", "-map_metadata", "0"))
            // A copied FLAC keeps the old length in its header, and players
            // believe the header. FLAC to FLAC is lossless anyway, so it is
            // encoded again instead, which writes the right one.
            if (output.endsWith(".flac", ignoreCase = true)) addAll(listOf("-c:a", "flac"))
            if (title != null) {
                // Ogg and Opus keep their tags on the audio stream, so it goes there too.
                addAll(listOf("-metadata", "title=$title", "-metadata:s:a", "title=$title"))
            }
            add(output)
        }

    /**
     * Builds an ffmpeg `-filter_complex` string joining non-empty [segments] into `[aout]`.
     * Uses a 15 ms triangular crossfade between two adjacent segments when each is long enough.
     */
    fun filterGraphForSegments(
        segments: List<LongRange>,
        crossfadeMs: Long = SPLICE_CROSSFADE_MS
    ): String {
        val clean = segments.filter { it.last > it.first }
        if (clean.isEmpty()) return ""
        if (clean.size == 1) {
            val seg = clean.single()
            return "[0:a]atrim=start=${seconds(seg.first)}:end=${seconds(seg.last)},asetpts=PTS-STARTPTS[aout]"
        }
        val trims = clean.mapIndexed { idx, seg ->
            "[0:a]atrim=start=${seconds(seg.first)}:end=${seconds(seg.last)},asetpts=PTS-STARTPTS[a$idx]"
        }
        if (clean.size == 2 && crossfadeMs > 0L) {
            val d0 = clean[0].last - clean[0].first
            val d1 = clean[1].last - clean[1].first
            if (d0 >= crossfadeMs * 3 && d1 >= crossfadeMs * 3) {
                val fadeSec = seconds(crossfadeMs)
                return (trims + "[a0][a1]acrossfade=d=$fadeSec:c1=tri:c2=tri[aout]").joinToString(";")
            }
        }
        val inputs = clean.indices.joinToString("") { "[a$it]" }
        return (trims + "${inputs}concat=n=${clean.size}:v=0:a=1[aout]").joinToString(";")
    }

    /** High-quality audio encoder flags for re-encoded section splices. */
    fun encoderArgsForPath(output: String): List<String> = when (output.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "mp3" -> listOf("-c:a", "libmp3lame", "-q:a", "0")
        "m4a", "mp4", "m4b", "aac" -> listOf("-c:a", "aac", "-b:a", "256k")
        "flac" -> listOf("-c:a", "flac")
        "ogg", "oga" -> listOf("-c:a", "libvorbis", "-q:a", "7")
        "opus" -> listOf("-c:a", "libopus", "-b:a", "192k")
        "wav" -> listOf("-c:a", "pcm_s16le")
        "aif", "aiff", "aifc" -> listOf("-c:a", "pcm_s16be")
        else -> listOf("-c:a", "libmp3lame", "-q:a", "0")
    }

    /** Single-pass ffmpeg arguments that remove `[startMs..endMs]` from [input] while preserving tags & cover. */
    fun removeSectionFfmpegArgs(
        input: String,
        output: String,
        startMs: Long,
        endMs: Long,
        title: String?,
        lengthMs: Long = Long.MAX_VALUE / 2,
        crossfadeMs: Long = SPLICE_CROSSFADE_MS
    ): List<String> {
        val segments = listOfNotNull(
            if (startMs > 0L) 0L..startMs else null,
            if (endMs < lengthMs) endMs..lengthMs else null
        )
        val filter = if (segments.size == 2) {
            val trims = listOf(
                "[0:a]atrim=start=0.000:end=${seconds(segments[0].last)},asetpts=PTS-STARTPTS[a0]",
                "[0:a]atrim=start=${seconds(segments[1].first)},asetpts=PTS-STARTPTS[a1]"
            )
            val useFade = crossfadeMs > 0L && startMs >= crossfadeMs * 3
            val join = if (useFade) {
                "[a0][a1]acrossfade=d=${seconds(crossfadeMs)}:c1=tri:c2=tri[aout]"
            } else {
                "[a0][a1]concat=n=2:v=0:a=1[aout]"
            }
            (trims + join).joinToString(";")
        } else {
            filterGraphForSegments(segments, crossfadeMs)
        }
        val ext = output.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return buildList {
            addAll(listOf("-hide_banner", "-nostdin", "-loglevel", "error", "-y"))
            addAll(listOf("-i", input))
            addAll(listOf("-filter_complex", filter, "-map", "[aout]"))
            if (ext in setOf("mp3", "m4a", "flac")) {
                addAll(listOf("-map", "0:v?", "-c:v", "copy", "-disposition:v", "attached_pic"))
            }
            addAll(listOf("-map_metadata", "0"))
            addAll(encoderArgsForPath(output))
            if (title != null) {
                addAll(listOf("-metadata", "title=$title", "-metadata:s:a", "title=$title"))
            }
            add(output)
        }
    }

    /** "Song (trimmed).mp3", or "Song (trimmed 2).mp3" beside an earlier one. */
    fun outputName(name: String, taken: (String) -> Boolean): String {
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 1
        while (true) {
            val candidate = "$stem (trimmed${if (n == 1) "" else " $n"})$ext"
            if (!taken(candidate)) return candidate
            n++
        }
    }

    fun title(original: String): String = "$original (trimmed)"

    /** 83,450 ms as "1:23.4". */
    fun clock(ms: Long): String {
        val tenths = max(0L, ms) / 100
        return String.format(Locale.ROOT, "%d:%02d.%d", tenths / 600, (tenths / 10) % 60, tenths % 10)
    }

    /**
     * Parses user-entered timestamps like `"1:23.4"`, `"1:23"`, `"1:02:03.5"`, or `"83.5"`.
     * Returns null when malformed or negative.
     */
    fun parseClock(text: String): Long? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val parts = clean.split(':')
        val totalSeconds = when (parts.size) {
            1 -> parts[0].toDoubleOrNull() ?: return null
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val s = parts[1].toDoubleOrNull() ?: return null
                if (m < 0 || s < 0.0 || s >= 60.0) return null
                m * 60.0 + s
            }
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val s = parts[2].toDoubleOrNull() ?: return null
                if (h < 0 || m !in 0..59 || s < 0.0 || s >= 60.0) return null
                h * 3600.0 + m * 60.0 + s
            }
            else -> return null
        }
        if (!totalSeconds.isFinite() || totalSeconds < 0.0) return null
        return (totalSeconds * 1000.0).roundToLong()
    }

    /**
     * Scans 10 ms RMS [slices] from both ends to skip leading/trailing digital silence.
     * Returns `(startMs, endMs)` with [padMs] breathing room, or null if nothing meaningful trims off.
     */
    fun detectSilenceBounds(
        slices: FloatArray,
        lengthMs: Long,
        threshold: Float = 0.015f,
        padMs: Long = 120L
    ): Pair<Long, Long>? {
        if (slices.isEmpty() || lengthMs <= MIN_LENGTH_MS) return null
        var first = -1
        for (i in slices.indices) {
            if (slices[i] >= threshold) {
                first = i
                break
            }
        }
        var last = -1
        for (i in slices.indices.reversed()) {
            if (slices[i] >= threshold) {
                last = i
                break
            }
        }
        if (first < 0 || last <= first) return null
        val start = ((first * 10L) - padMs).coerceIn(0L, lengthMs)
        val end = (((last + 1) * 10L) + padMs).coerceIn(0L, lengthMs)
        if (end - start < MIN_LENGTH_MS) return null
        if (start <= 100L && end >= lengthMs - 100L) return null
        return start to end
    }

    private fun seconds(ms: Long) = String.format(Locale.ROOT, "%.3f", ms / 1000.0)

    /**
     * A song's loudness as [count] bars from 0 to 1, from its loudness in
     * short slices, of which the first [filled] are known. Bars past what is
     * known are 0, so the picture fills in as the song is read.
     */
    fun bars(slices: FloatArray, filled: Int, count: Int): FloatArray {
        val out = FloatArray(count)
        if (slices.isEmpty() || count == 0) return out
        val known = filled.coerceIn(0, slices.size)
        var loudest = 0f
        for (bar in 0 until count) {
            val from = (bar.toLong() * slices.size / count).toInt()
            val to = max(from + 1, ((bar + 1).toLong() * slices.size / count).toInt()).coerceAtMost(known)
            if (from >= known) break
            var sum = 0.0
            for (i in from until to) sum += slices[i].toDouble() * slices[i]
            val value = sqrt(sum / max(1, to - from)).toFloat()
            out[bar] = value
            if (value > loudest) loudest = value
        }
        if (loudest > 0f) for (i in out.indices) out[i] = (out[i] / loudest).coerceIn(0f, 1f)
        return out
    }

    /** Computes [count] normalized bars for a zoomed window `[fromMs..toMs]` inside `[lengthMs]`. */
    fun sliceBars(
        slices: FloatArray,
        filled: Int,
        fromMs: Long,
        toMs: Long,
        lengthMs: Long,
        count: Int
    ): FloatArray {
        val out = FloatArray(count)
        val known = filled.coerceIn(0, slices.size)
        if (known == 0 || count <= 0 || lengthMs <= 0L || toMs <= fromMs) return out
        val startSlice = (fromMs.toDouble() / lengthMs * slices.size).toInt().coerceIn(0, slices.size - 1)
        val endSlice = (toMs.toDouble() / lengthMs * slices.size).toInt().coerceIn(startSlice + 1, slices.size)
        val spanSlices = endSlice - startSlice
        var loudest = 0f
        for (bar in 0 until count) {
            val from = startSlice + (bar.toLong() * spanSlices / count).toInt()
            val to = (startSlice + ((bar + 1).toLong() * spanSlices / count).toInt())
                .coerceAtLeast(from + 1)
                .coerceAtMost(known)
            if (from >= known) break
            var sum = 0.0
            for (i in from until to) sum += slices[i].toDouble() * slices[i]
            val value = sqrt(sum / max(1, to - from)).toFloat()
            out[bar] = value
            if (value > loudest) loudest = value
        }
        if (loudest > 0f) for (i in out.indices) out[i] = (out[i] / loudest).coerceIn(0f, 1f)
        return out
    }
}
