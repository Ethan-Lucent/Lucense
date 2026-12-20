package com.exo.musicplayer.desktop.audio

import java.io.File

typealias StemKind = com.exo.musicplayer.data.audio.StemKind
typealias StemMixState = com.exo.musicplayer.data.audio.StemMixState
typealias DspStemSplitter = com.exo.musicplayer.data.audio.DspStemSplitter

/** Paths to the 4 separated AI stem WAV files cached for a specific track. */
data class StemFiles(
    val trackPath: String,
    val vocals: File,
    val drums: File,
    val bass: File,
    val other: File
) {
    val allExist: Boolean
        get() = vocals.isFile && vocals.length() > 44L &&
            drums.isFile && drums.length() > 44L &&
            bass.isFile && bass.length() > 44L &&
            other.isFile && other.length() > 44L
}

/**
 * Decodes 4 separated stem files in lockstep and mixes them live using [mixProvider].
 */
class MultiStemDecoder(
    val stems: StemFiles,
    startFrame: Long = 0L,
    rate: Int = AudioDevices.FORMAT.sampleRate.toInt(),
    private val mixProvider: () -> StemMixState
) : Decoder {

    private val vocals = Decoder.open(stems.vocals, startFrame, rate)
    private val drums = Decoder.open(stems.drums, startFrame, rate)
    private val bass = Decoder.open(stems.bass, startFrame, rate)
    private val other = Decoder.open(stems.other, startFrame, rate)
    private val decoders = listOf(vocals, drums, bass, other)

    override val totalFrames: Long = decoders.map { it.totalFrames }.filter { it > 0 }.maxOrNull() ?: -1L
    override val sourceSampleRateHz: Int = vocals.sourceSampleRateHz

    override var positionFrames: Long = startFrame.coerceAtLeast(0L)
        private set

    private var mixBuffer = FloatArray(0)

    override fun read(frames: Int): FloatArray? {
        val v = vocals.read(frames)
        val d = drums.read(frames)
        val b = bass.read(frames)
        val o = other.read(frames)
        val maxSize = maxOf(v?.size ?: 0, d?.size ?: 0, b?.size ?: 0, o?.size ?: 0)
        if (maxSize <= 0) return null

        val mix = mixProvider()
        val vG = mix.effectiveGain(StemKind.VOCALS)
        val dG = mix.effectiveGain(StemKind.DRUMS)
        val bG = mix.effectiveGain(StemKind.BASS)
        val oG = mix.effectiveGain(StemKind.OTHER)

        if (mixBuffer.size < maxSize) mixBuffer = FloatArray(maxSize)
        val out = mixBuffer
        for (i in 0 until maxSize) {
            var sum = 0f
            if (v != null && i < v.size) sum += v[i] * vG
            if (d != null && i < d.size) sum += d[i] * dG
            if (b != null && i < b.size) sum += b[i] * bG
            if (o != null && i < o.size) sum += o[i] * oG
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
