package com.exo.musicplayer.desktop.data

import com.exo.musicplayer.data.audio.EffectPreset
import com.exo.musicplayer.data.audio.StemMixState
import com.exo.musicplayer.desktop.audio.Decoder
import com.exo.musicplayer.desktop.audio.DspStemSplitter
import com.exo.musicplayer.desktop.audio.EffectChain
import com.exo.musicplayer.desktop.audio.MultiStemDecoder
import com.exo.musicplayer.desktop.audio.StemFiles
import com.exo.musicplayer.desktop.ui.DesktopFxState
import java.io.File
import java.io.OutputStream

/** Sets [chain] up as [fx] says: the one place the effects panel's settings become the chain's. */
fun EffectChain.use(
    fx: DesktopFxState,
    stemMix: StemMixState? = null,
    externalStemsActive: Boolean? = null
) {
    speed = fx.speed
    pitchSemitones = fx.pitchSemitones
    reverb.enabled = fx.reverbEnabled
    reverb.mix = fx.reverbMix
    reverb.decay = fx.reverbDecay
    equalizer.enabled = fx.eqEnabled
    equalizer.setGains(fx.eqGains)
    character.drive = fx.drive
    character.lofi = fx.lofi
    character.tremolo = fx.tremolo
    character.rotate = fx.rotate
    character.echo = fx.echo
    if (stemMix != null) this.stemMix = stemMix
    if (externalStemsActive != null) this.externalStemsActive = externalStemsActive
}

/**
 * A trim that keeps the effects: the piece played through the same chain the
 * player uses, and encoded again.
 *
 * A plain trim is cut, not encoded - lossless, but nothing can be done to the
 * sound on the way. With the effects, the piece is decoded, run through an
 * [EffectChain] set up exactly as the player's ([use]), and streamed into
 * ffmpeg as 16-bit PCM, which encodes it in the original's format at a high
 * setting and copies the original's tags and cover across. A reverb gets its
 * tail: the room rings on past the cut rather than stopping with it.
 */
internal object EffectTrim {

    const val RATE = 44_100

    /** How long a reverb is let ring after the cut (in the song's time; the speed stretches it too). */
    const val TAIL_MS = 2_500L

    /** Matches PlaybackEngine.BLOCK_FRAMES so Trim export processes identically to live playback. */
    private const val BLOCK_FRAMES = 1_024

    /** Enough silence to see the stretcher's last held sequence out. */
    private const val FLUSH_FRAMES = 8_192L

    /**
     * Streams [startMs]..[endMs] of [file] through [fx] into [out] as 16-bit
     * little-endian stereo at [RATE]; returns the frames written.
     */
    fun render(
        file: File,
        startMs: Long,
        endMs: Long,
        fx: DesktopFxState,
        out: OutputStream,
        stemMix: StemMixState = StemMixState(),
        aiStems: StemFiles? = null,
        liveNeuralModelFile: File? = null
    ): Long = render(file, listOf(startMs..endMs), fx, out, stemMix, aiStems, liveNeuralModelFile)

    /**
     * Streams one or more [segments] of [file] through a single continuous [EffectChain]
     * into [out], applying a short triangular crossfade at each splice boundary.
     * Supports Mid/Side DSP stem splitting, live StemgenRT neural streaming, and cached AI stems.
     */
    fun render(
        file: File,
        segments: List<LongRange>,
        fx: DesktopFxState,
        out: OutputStream,
        stemMix: StemMixState = StemMixState(),
        aiStems: StemFiles? = null,
        liveNeuralModelFile: File? = null
    ): Long {
        val clean = segments.filter { it.last > it.first }
        if (clean.isEmpty()) return 0L
        val useAiStems = aiStems != null &&
            aiStems.allExist &&
            stemMix.enabled &&
            stemMix.preferAi &&
            !stemMix.isUnityFor(aiStems.hasExtendedStems)
        val useLiveNeural = !useAiStems &&
            !stemMix.isUnityFor(false) &&
            liveNeuralModelFile != null &&
            liveNeuralModelFile.isFile
        val chain = EffectChain(RATE).apply {
            use(fx, stemMix = stemMix, externalStemsActive = useAiStems)
            if (useLiveNeural) {
                liveNeuralStems.configure(enabled = true, modelFile = liveNeuralModelFile)
            }
        }
        fun openSource(startFrame: Long): Decoder = if (useAiStems) {
            MultiStemDecoder(aiStems!!, startFrame, RATE) { stemMix }
        } else {
            Decoder.open(file, startFrame, RATE)
        }
        var written = 0L
        val bytes = ByteArray(8192 * 4)
        fun write(samples: FloatArray) {
            if (samples.isEmpty()) return
            // Soft-limit only when peaks exceed headroom so boosted stems / EQ / reverb never hard-clip.
            var peak = 0f
            for (s in samples) {
                val a = kotlin.math.abs(s)
                if (a > peak) peak = a
            }
            if (peak > 0.98f) EffectChain.softLimit(samples)

            var i = 0
            while (i < samples.size) {
                val n = minOf(samples.size - i, bytes.size / 4)
                for (k in 0 until n) {
                    val bits = samples[i + k].toRawBits()
                    val b = k * 4
                    bytes[b] = bits.toByte()
                    bytes[b + 1] = (bits ushr 8).toByte()
                    bytes[b + 2] = (bits ushr 16).toByte()
                    bytes[b + 3] = (bits ushr 24).toByte()
                }
                out.write(bytes, 0, n * 4)
                i += n
            }
            written += samples.size / 2
        }

        fun processChunked(samples: FloatArray) {
            var pos = 0
            val chunkSamples = BLOCK_FRAMES * 2
            while (pos < samples.size) {
                val end = minOf(pos + chunkSamples, samples.size)
                val block = if (pos == 0 && end == samples.size) samples else samples.copyOfRange(pos, end)
                write(chain.process(block))
                pos = end
            }
        }

        val fadeFrames = (com.exo.musicplayer.data.audio.Trim.SPLICE_CROSSFADE_MS * RATE / 1000).toInt()
        var pendingTail: FloatArray? = null

        fun decodeSegmentFrames(range: LongRange, reserveEndFade: Boolean): FloatArray? {
            if (!reserveEndFade) return null
            val outBuf = java.util.ArrayList<Float>(fadeFrames * 2 + 4096)
            val startFrame = range.first * RATE / 1000
            var left = (range.last - range.first) * RATE / 1000
            openSource(startFrame).use { decoder ->
                while (left > 0) {
                    val block = decoder.read(minOf(BLOCK_FRAMES.toLong(), left).toInt()) ?: break
                    val frames = block.size / 2
                    val takeFrames = minOf(frames.toLong(), left).toInt()
                    left -= takeFrames
                    for (idx in 0 until takeFrames * 2) outBuf.add(block[idx])
                }
            }
            return outBuf.toFloatArray()
        }

        try {
            if (clean.size == 2 && fadeFrames > 0) {
                val s0 = decodeSegmentFrames(clean[0], reserveEndFade = true) ?: FloatArray(0)
                val s0Frames = s0.size / 2
                val spliceCount = minOf(fadeFrames, s0Frames / 3)
                val keep0Samples = (s0Frames - spliceCount).coerceAtLeast(0) * 2
                if (keep0Samples > 0) {
                    processChunked(s0.copyOfRange(0, keep0Samples))
                }
                pendingTail = s0.copyOfRange(keep0Samples, s0.size)

                val startFrame1 = clean[1].first * RATE / 1000
                var left1 = (clean[1].last - clean[1].first) * RATE / 1000
                var fadePos = 0
                val tailFrames = pendingTail.size / 2
                openSource(startFrame1).use { decoder ->
                    while (left1 > 0) {
                        val block = decoder.read(minOf(BLOCK_FRAMES.toLong(), left1).toInt()) ?: break
                        val takeSamples = minOf(block.size.toLong(), left1 * 2).toInt()
                        val working = block.copyOf(takeSamples)
                        var f = 0
                        val blockFrames = takeSamples / 2
                        while (f < blockFrames && fadePos < tailFrames) {
                            val alpha = (fadePos + 0.5f) / tailFrames.toFloat()
                            val idx = f * 2
                            val tidx = fadePos * 2
                            working[idx] = pendingTail[tidx] * (1f - alpha) + working[idx] * alpha
                            working[idx + 1] = pendingTail[tidx + 1] * (1f - alpha) + working[idx + 1] * alpha
                            f++
                            fadePos++
                        }
                        left1 -= blockFrames
                        processChunked(working)
                    }
                }
                if (fadePos < tailFrames) {
                    processChunked(pendingTail.copyOfRange(fadePos * 2, pendingTail.size))
                }
            } else {
                for (seg in clean) {
                    val start = seg.first * RATE / 1000
                    var left = (seg.last - seg.first) * RATE / 1000
                    openSource(start).use { decoder ->
                        while (left > 0) {
                            val block = decoder.read(minOf(BLOCK_FRAMES.toLong(), left).toInt()) ?: break
                            val takeSamples = minOf(block.size.toLong(), left * 2).toInt()
                            left -= takeSamples / 2
                            processChunked(if (takeSamples == block.size) block else block.copyOf(takeSamples))
                        }
                    }
                }
            }

            // Silence after the cut: a reverb's tail rings out into it, and the
            // stretcher / STFT stem splitter hand over their buffered tail frames.
            var tail = when {
                fx.reverbEnabled -> TAIL_MS * RATE / 1000
                kotlin.math.abs(fx.speed - 1f) > 0.005f || kotlin.math.abs(fx.pitchSemitones) > 0.05f -> FLUSH_FRAMES
                useLiveNeural -> 512L
                !useAiStems && !stemMix.isUnityFor(false) -> DspStemSplitter.FFT_SIZE.toLong()
                else -> 0L
            }
            while (tail > 0) {
                val n = minOf(BLOCK_FRAMES.toLong(), tail).toInt()
                tail -= n
                write(chain.process(FloatArray(n * 2)))
            }
            out.flush()
        } finally {
            chain.liveNeuralStems.close()
        }
        return written
    }

    /** The extension the piece is saved with: the original's, where ffmpeg can write it, else MP3. */
    fun extension(original: File): String = when (val ext = original.extension.lowercase()) {
        "mp3", "flac", "ogg", "oga", "opus", "wav", "aiff", "aif", "m4a" -> ext
        "mp4", "m4b", "aac" -> "m4a"
        else -> "mp3"
    }

    /** How ffmpeg encodes [extension]: top-tier settings since this is a final exported render. */
    private fun encoder(extension: String): List<String> = when (extension) {
        "mp3" -> listOf("-c:a", "libmp3lame", "-b:a", "320k")
        "m4a" -> listOf("-c:a", "aac", "-b:a", "320k")
        "flac" -> listOf("-c:a", "flac", "-compression_level", "5")
        "ogg", "oga" -> listOf("-c:a", "libvorbis", "-q:a", "9")
        "opus" -> listOf("-c:a", "libopus", "-b:a", "256k")
        "wav" -> listOf("-c:a", "pcm_s24le")
        "aiff", "aif" -> listOf("-c:a", "pcm_s24be")
        else -> listOf("-c:a", "libmp3lame", "-b:a", "320k")
    }

    /** ffmpeg reading 32-bit float PCM from its input, the original's tags and cover from [original]. */
    fun ffmpegArgs(original: File, output: File, title: String): List<String> = buildList {
        addAll(listOf("-hide_banner", "-loglevel", "error", "-y"))
        addAll(listOf("-f", "f32le", "-ar", RATE.toString(), "-ac", "2", "-i", "pipe:0"))
        addAll(listOf("-i", original.absolutePath))
        add("-map"); add("0:a")
        val ext = output.extension.lowercase()
        // The cover, where the format keeps one as a picture stream.
        if (ext in setOf("mp3", "m4a", "flac")) {
            addAll(listOf("-map", "1:v?", "-c:v", "copy", "-disposition:v", "attached_pic"))
        }
        addAll(listOf("-map_metadata", "1"))
        addAll(encoder(ext))
        addAll(listOf("-metadata", "title=$title", "-metadata:s:a", "title=$title"))
        add(output.absolutePath)
    }

    /** What the effects (and optional stem mix) are called for the saved filename and UI. */
    fun describe(fx: DesktopFxState, stemMix: StemMixState = StemMixState()): String {
        val fxPart = if (fx.isDefault) {
            ""
        } else {
            EffectPreset.entries.firstOrNull { it != EffectPreset.NORMAL && fx.matches(it) }?.label?.lowercase()
                ?: "with effects"
        }
        val stemPart = stemMix.describe()
        return when {
            fxPart.isNotEmpty() && stemPart.isNotEmpty() -> "$fxPart + $stemPart"
            stemPart.isNotEmpty() -> stemPart
            fxPart.isNotEmpty() -> fxPart
            else -> "with effects"
        }
    }
}
