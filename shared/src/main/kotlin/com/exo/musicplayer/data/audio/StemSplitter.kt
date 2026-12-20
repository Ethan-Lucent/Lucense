package com.exo.musicplayer.data.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** The four BandLab-style audio stems. */
enum class StemKind(val label: String) {
    VOCALS("Vocals"),
    DRUMS("Drums"),
    BASS("Bass"),
    OTHER("Other")
}

/**
 * Live mixer state for the Stem Splitter.
 *
 * When [enabled] is false, all stems pass through untouched at unity.
 * When [solo] is non-null, only that stem (unless also in [muted]) is audible.
 */
data class StemMixState(
    val enabled: Boolean = false,
    val vocals: Float = 1f,
    val drums: Float = 1f,
    val bass: Float = 1f,
    val other: Float = 1f,
    val muted: Set<StemKind> = emptySet(),
    val solo: StemKind? = null,
    val preferAi: Boolean = true
) {
    fun gain(kind: StemKind): Float = when (kind) {
        StemKind.VOCALS -> vocals
        StemKind.DRUMS -> drums
        StemKind.BASS -> bass
        StemKind.OTHER -> other
    }

    fun withGain(kind: StemKind, value: Float): StemMixState {
        val clamped = value.coerceIn(0f, 1.5f)
        return when (kind) {
            StemKind.VOCALS -> copy(vocals = clamped)
            StemKind.DRUMS -> copy(drums = clamped)
            StemKind.BASS -> copy(bass = clamped)
            StemKind.OTHER -> copy(other = clamped)
        }
    }

    fun toggleMute(kind: StemKind): StemMixState =
        if (kind in muted) copy(muted = muted - kind) else copy(muted = muted + kind)

    fun toggleSolo(kind: StemKind): StemMixState =
        copy(solo = if (solo == kind) null else kind)

    fun effectiveGain(kind: StemKind): Float {
        if (!enabled) return 1f
        return if (solo != null) {
            if (solo == kind && kind !in muted) gain(kind).coerceIn(0f, 1.5f) else 0f
        } else {
            if (kind in muted) 0f else gain(kind).coerceIn(0f, 1.5f)
        }
    }

    val isUnity: Boolean
        get() = !enabled || StemKind.entries.all { effectiveGain(it) in 0.999f..1.001f }

    fun resetLevels(): StemMixState = copy(
        vocals = 1f,
        drums = 1f,
        bass = 1f,
        other = 1f,
        muted = emptySet(),
        solo = null
    )

    fun instrumental(): StemMixState = copy(enabled = true, muted = setOf(StemKind.VOCALS), solo = null)
    fun vocalsOnly(): StemMixState = copy(enabled = true, muted = emptySet(), solo = StemKind.VOCALS)
    fun noDrums(): StemMixState = copy(enabled = true, muted = setOf(StemKind.DRUMS), solo = null)
    fun bassOnly(): StemMixState = copy(enabled = true, muted = emptySet(), solo = StemKind.BASS)
}

/**
 * Zero-allocation-per-block complementary 4-stem DSP separator for instant playback.
 *
 * Every sample satisfies `bass + vocals + drums + other == input`, so leaving all
 * four effective gains at 1.0 returns the input signal untouched.
 *
 *  - **Bass (< 180 Hz)**: two cascaded 2nd-order Butterworth LPFs per channel.
 *  - **Vocals (Center 260 Hz – 4200 Hz)**: bandpass on the Mid component of `hi = in - bass`.
 *  - **Drums vs Other**: fast (~2 ms) vs slow (~45 ms) envelope transient detector on `rem = hi - vocals`.
 */
class DspStemSplitter(private val sampleRate: Int = 44_100) {

    private class Biquad {
        var b0 = 1.0
        var b1 = 0.0
        var b2 = 0.0
        var a1 = 0.0
        var a2 = 0.0
        var z1 = 0.0
        var z2 = 0.0

        fun reset() {
            z1 = 0.0
            z2 = 0.0
        }

        fun setLowPass(freq: Double, sampleRate: Double, q: Double = 1.0 / sqrt(2.0)) {
            val w0 = 2.0 * PI * freq / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = ((1.0 - cosW0) * 0.5) / a0
            b1 = (1.0 - cosW0) / a0
            b2 = ((1.0 - cosW0) * 0.5) / a0
            a1 = (-2.0 * cosW0) / a0
            a2 = (1.0 - alpha) / a0
        }

        fun setHighPass(freq: Double, sampleRate: Double, q: Double = 1.0 / sqrt(2.0)) {
            val w0 = 2.0 * PI * freq / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = ((1.0 + cosW0) * 0.5) / a0
            b1 = (-(1.0 + cosW0)) / a0
            b2 = ((1.0 + cosW0) * 0.5) / a0
            a1 = (-2.0 * cosW0) / a0
            a2 = (1.0 - alpha) / a0
        }

        fun process(input: Float): Float {
            val x = input.toDouble()
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y.toFloat()
        }
    }

    private val sr = sampleRate.toDouble().coerceAtLeast(1.0)
    private val bassLp1L = Biquad().apply { setLowPass(BASS_HZ, sr) }
    private val bassLp2L = Biquad().apply { setLowPass(BASS_HZ, sr) }
    private val bassLp1R = Biquad().apply { setLowPass(BASS_HZ, sr) }
    private val bassLp2R = Biquad().apply { setLowPass(BASS_HZ, sr) }
    private val vocalHp = Biquad().apply { setHighPass(VOCAL_LOW_HZ, sr) }
    private val vocalLp = Biquad().apply { setLowPass(VOCAL_HIGH_HZ, sr) }

    private val fastAlpha = (1.0 - exp(-1.0 / (0.002 * sr))).toFloat()
    private val slowAlpha = (1.0 - exp(-1.0 / (0.045 * sr))).toFloat()
    private var fastEnv = 0f
    private var slowEnv = 0f

    fun reset() {
        bassLp1L.reset()
        bassLp2L.reset()
        bassLp1R.reset()
        bassLp2R.reset()
        vocalHp.reset()
        vocalLp.reset()
        fastEnv = 0f
        slowEnv = 0f
    }

    fun process(buffer: FloatArray, mix: StemMixState) {
        process(buffer, buffer.size, 2, mix)
    }

    fun process(buffer: FloatArray, count: Int, channels: Int, mix: StemMixState) {
        if (mix.isUnity || count <= 0 || channels <= 0) return
        val limit = count.coerceAtMost(buffer.size)
        val vG = mix.effectiveGain(StemKind.VOCALS)
        val dG = mix.effectiveGain(StemKind.DRUMS)
        val bG = mix.effectiveGain(StemKind.BASS)
        val oG = mix.effectiveGain(StemKind.OTHER)

        if (channels == 1) {
            for (i in 0 until limit) {
                val x = buffer[i]
                val bass = bassLp2L.process(bassLp1L.process(x))
                val hi = x - bass
                val voc = vocalLp.process(vocalHp.process(hi))
                val rem = hi - voc
                val energy = abs(rem)
                fastEnv += fastAlpha * (energy - fastEnv)
                slowEnv += slowAlpha * (energy - slowEnv)
                val drumsW = (((fastEnv - slowEnv) / (fastEnv + 1e-5f)) * 1.4f).coerceIn(0f, 1f)
                val drums = rem * drumsW
                val other = rem - drums
                buffer[i] = bass * bG + voc * vG + drums * dG + other * oG
            }
            return
        }

        var i = 0
        while (i + 1 < limit) {
            val inL = buffer[i]
            val inR = buffer[i + 1]

            // Bass (< 180 Hz)
            val bassL = bassLp2L.process(bassLp1L.process(inL))
            val bassR = bassLp2R.process(bassLp1R.process(inR))

            // Mid-high complement
            val hiL = inL - bassL
            val hiR = inR - bassR

            // Vocals (center 260 Hz - 4200 Hz)
            val mid = 0.5f * (hiL + hiR)
            val vocMid = vocalLp.process(vocalHp.process(mid))
            val vocL = vocMid
            val vocR = vocMid

            // Remaining complement split into transient drums vs sustained other
            val remL = hiL - vocL
            val remR = hiR - vocR
            val energy = abs(remL) + abs(remR)
            fastEnv += fastAlpha * (energy - fastEnv)
            slowEnv += slowAlpha * (energy - slowEnv)
            val drumsW = (((fastEnv - slowEnv) / (fastEnv + 1e-5f)) * 1.4f).coerceIn(0f, 1f)
            val drumsL = remL * drumsW
            val drumsR = remR * drumsW
            val otherL = remL - drumsL
            val otherR = remR - drumsR

            buffer[i] = bassL * bG + vocL * vG + drumsL * dG + otherL * oG
            buffer[i + 1] = bassR * bG + vocR * vG + drumsR * dG + otherR * oG
            i += channels
        }
    }

    private companion object {
        const val BASS_HZ = 180.0
        const val VOCAL_LOW_HZ = 260.0
        const val VOCAL_HIGH_HZ = 4_200.0
    }
}
