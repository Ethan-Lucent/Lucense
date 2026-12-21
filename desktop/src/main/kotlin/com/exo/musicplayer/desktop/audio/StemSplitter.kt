package com.exo.musicplayer.desktop.audio

import java.io.File
import kotlin.math.exp

typealias StemKind = com.exo.musicplayer.data.audio.StemKind
typealias StemMixState = com.exo.musicplayer.data.audio.StemMixState
typealias DspStemSplitter = com.exo.musicplayer.data.audio.DspStemSplitter

/** Paths to the 4 (or 6 for BS-RoFormer-SW / HTDemucs 6s) separated AI stem files cached for a specific track. */
data class StemFiles(
    val trackPath: String,
    val vocals: File,
    val drums: File,
    val bass: File,
    val other: File,
    val backendLabel: String = "",
    val backendShortLabel: String = "",
    val guitar: File? = null,
    val piano: File? = null
) {
    val allExist: Boolean
        get() = vocals.isFile && vocals.length() > 44L &&
            drums.isFile && drums.length() > 44L &&
            bass.isFile && bass.length() > 44L &&
            other.isFile && other.length() > 44L

    val hasExtendedStems: Boolean
        get() = guitar != null && guitar.isFile && guitar.length() > 44L &&
            piano != null && piano.isFile && piano.length() > 44L
}

/**
 * Decodes 4 or 6 separated stem files in lockstep and mixes them live using [mixProvider]
 * with 20 ms exponential gain smoothing so mute/solo/slider changes never click.
 */
class MultiStemDecoder(
    val stems: StemFiles,
    startFrame: Long = 0L,
    private val rate: Int = AudioDevices.FORMAT.sampleRate.toInt(),
    private val mixProvider: () -> StemMixState
) : Decoder {

    private val hasExtended = stems.hasExtendedStems
    private val vocals = Decoder.open(stems.vocals, startFrame, rate, exactSeek = true)
    private val drums = Decoder.open(stems.drums, startFrame, rate, exactSeek = true)
    private val bass = Decoder.open(stems.bass, startFrame, rate, exactSeek = true)
    private val other = Decoder.open(stems.other, startFrame, rate, exactSeek = true)
    private val guitar = if (hasExtended) Decoder.open(stems.guitar!!, startFrame, rate, exactSeek = true) else null
    private val piano = if (hasExtended) Decoder.open(stems.piano!!, startFrame, rate, exactSeek = true) else null
    private val decoders = listOfNotNull(vocals, drums, bass, other, guitar, piano)

    override val totalFrames: Long = decoders.map { it.totalFrames }.filter { it > 0 }.maxOrNull() ?: -1L
    override val sourceSampleRateHz: Int = vocals.sourceSampleRateHz

    override var positionFrames: Long = startFrame.coerceAtLeast(0L)
        private set

    private var mixBuffer = FloatArray(0)
    private val gainGlide = (1.0 - exp(-1.0 / (0.020 * rate.coerceAtLeast(8_000)))).toFloat()
    private var gainsInitialized = false
    private var curV = 1f
    private var curD = 1f
    private var curB = 1f
    private var curO = 1f
    private var curG = 1f
    private var curP = 1f

    override fun read(frames: Int): FloatArray? {
        val v = vocals.read(frames)
        val d = drums.read(frames)
        val b = bass.read(frames)
        val o = other.read(frames)
        val g = guitar?.read(frames)
        val p = piano?.read(frames)
        val maxSize = maxOf(
            v?.size ?: 0,
            d?.size ?: 0,
            b?.size ?: 0,
            o?.size ?: 0,
            g?.size ?: 0,
            p?.size ?: 0
        )
        if (maxSize <= 0) return null

        val mix = mixProvider()
        val targetV = mix.effectiveGain(StemKind.VOCALS, supportsExtended = hasExtended)
        val targetD = mix.effectiveGain(StemKind.DRUMS, supportsExtended = hasExtended)
        val targetB = mix.effectiveGain(StemKind.BASS, supportsExtended = hasExtended)
        val targetO = mix.effectiveGain(StemKind.OTHER, supportsExtended = hasExtended)
        val targetG = if (hasExtended) mix.effectiveGain(StemKind.GUITAR, supportsExtended = true) else 1f
        val targetP = if (hasExtended) mix.effectiveGain(StemKind.PIANO, supportsExtended = true) else 1f

        if (!gainsInitialized) {
            curV = targetV
            curD = targetD
            curB = targetB
            curO = targetO
            curG = targetG
            curP = targetP
            gainsInitialized = true
        }

        if (mixBuffer.size < maxSize) mixBuffer = FloatArray(maxSize)
        val out = mixBuffer
        val glide = gainGlide
        var i = 0
        while (i + 1 < maxSize) {
            curV += (targetV - curV) * glide
            curD += (targetD - curD) * glide
            curB += (targetB - curB) * glide
            curO += (targetO - curO) * glide
            curG += (targetG - curG) * glide
            curP += (targetP - curP) * glide

            var sumL = 0f
            var sumR = 0f
            if (v != null && i + 1 < v.size) { sumL += v[i] * curV; sumR += v[i + 1] * curV }
            if (d != null && i + 1 < d.size) { sumL += d[i] * curD; sumR += d[i + 1] * curD }
            if (b != null && i + 1 < b.size) { sumL += b[i] * curB; sumR += b[i + 1] * curB }
            if (o != null && i + 1 < o.size) { sumL += o[i] * curO; sumR += o[i + 1] * curO }
            if (g != null && i + 1 < g.size) { sumL += g[i] * curG; sumR += g[i + 1] * curG }
            if (p != null && i + 1 < p.size) { sumL += p[i] * curP; sumR += p[i + 1] * curP }
            out[i] = sumL
            out[i + 1] = sumR
            i += 2
        }
        if (i < maxSize) {
            var sum = 0f
            if (v != null && i < v.size) sum += v[i] * curV
            if (d != null && i < d.size) sum += d[i] * curD
            if (b != null && i < b.size) sum += b[i] * curB
            if (o != null && i < o.size) sum += o[i] * curO
            if (g != null && i < g.size) sum += g[i] * curG
            if (p != null && i < p.size) sum += p[i] * curP
            out[i] = sum
        }
        positionFrames += maxSize / 2
        return out.copyOf(maxSize)
    }

    override fun skip(frames: Long): Long {
        if (frames <= 0L) return 0L
        var moved = 0L
        for (decoder in decoders) {
            moved = maxOf(moved, decoder.skip(frames))
        }
        positionFrames += moved
        return moved
    }

    override fun close() {
        decoders.forEach { runCatching { it.close() } }
    }
}
