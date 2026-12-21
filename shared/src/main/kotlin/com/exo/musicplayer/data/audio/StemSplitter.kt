package com.exo.musicplayer.data.audio

import com.exo.musicplayer.data.recognition.Dsp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/** The four standard stems plus optional extended stems (Guitar, Piano) for 6-stem models. */
enum class StemKind(val label: String, val isExtended: Boolean = false) {
    VOCALS("Vocals"),
    DRUMS("Drums"),
    BASS("Bass"),
    OTHER("Other"),
    GUITAR("Guitar", isExtended = true),
    PIANO("Piano", isExtended = true);

    companion object {
        val FOUR_STEMS: List<StemKind> = listOf(VOCALS, DRUMS, BASS, OTHER)
        val SIX_STEMS: List<StemKind> = listOf(VOCALS, DRUMS, BASS, GUITAR, PIANO, OTHER)
    }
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
    val preferAi: Boolean = true,
    val guitar: Float = 1f,
    val piano: Float = 1f
) {
    fun gain(kind: StemKind): Float = when (kind) {
        StemKind.VOCALS -> vocals
        StemKind.DRUMS -> drums
        StemKind.BASS -> bass
        StemKind.OTHER -> other
        StemKind.GUITAR -> guitar
        StemKind.PIANO -> piano
    }

    fun withGain(kind: StemKind, value: Float): StemMixState {
        val clamped = value.coerceIn(0f, 1.5f)
        return when (kind) {
            StemKind.VOCALS -> copy(vocals = clamped)
            StemKind.DRUMS -> copy(drums = clamped)
            StemKind.BASS -> copy(bass = clamped)
            StemKind.OTHER -> copy(other = clamped)
            StemKind.GUITAR -> copy(guitar = clamped)
            StemKind.PIANO -> copy(piano = clamped)
        }
    }

    fun toggleMute(kind: StemKind): StemMixState =
        if (kind in muted) copy(muted = muted - kind) else copy(muted = muted + kind)

    fun toggleSolo(kind: StemKind): StemMixState =
        copy(solo = if (solo == kind) null else kind)

    fun effectiveGain(kind: StemKind): Float = effectiveGain(kind, supportsExtended = true)

    fun effectiveGain(kind: StemKind, supportsExtended: Boolean): Float {
        if (!enabled) return 1f
        if (!supportsExtended && kind.isExtended) return 1f
        val activeSolo = solo?.takeUnless { !supportsExtended && it.isExtended }
        return if (activeSolo != null) {
            if (activeSolo == kind && kind !in muted) gain(kind).coerceIn(0f, 1.5f) else 0f
        } else {
            if (kind in muted) 0f else gain(kind).coerceIn(0f, 1.5f)
        }
    }

    fun isUnityFor(supportsExtended: Boolean): Boolean {
        if (!enabled) return true
        val kinds = if (supportsExtended) StemKind.SIX_STEMS else StemKind.FOUR_STEMS
        return kinds.all { effectiveGain(it, supportsExtended) in 0.999f..1.001f }
    }

    val isUnity: Boolean
        get() = isUnityFor(true)

    /** Short human-readable label for file names and Trim descriptions. */
    fun describe(): String = when {
        isUnity -> ""
        solo == null && muted == setOf(StemKind.VOCALS) &&
            drums in 0.99f..1.01f && bass in 0.99f..1.01f && other in 0.99f..1.01f &&
            guitar in 0.99f..1.01f && piano in 0.99f..1.01f -> "instrumental"
        solo == StemKind.VOCALS && muted.isEmpty() -> "vocals only"
        solo == null && muted == setOf(StemKind.DRUMS) &&
            vocals in 0.99f..1.01f && bass in 0.99f..1.01f && other in 0.99f..1.01f &&
            guitar in 0.99f..1.01f && piano in 0.99f..1.01f -> "no drums"
        solo == null && muted == setOf(StemKind.GUITAR) &&
            vocals in 0.99f..1.01f && drums in 0.99f..1.01f && bass in 0.99f..1.01f &&
            other in 0.99f..1.01f && piano in 0.99f..1.01f -> "no guitar"
        solo == null && muted == setOf(StemKind.PIANO) &&
            vocals in 0.99f..1.01f && drums in 0.99f..1.01f && bass in 0.99f..1.01f &&
            other in 0.99f..1.01f && guitar in 0.99f..1.01f -> "no piano"
        solo == StemKind.BASS && muted.isEmpty() -> "bass only"
        solo == StemKind.DRUMS && muted.isEmpty() -> "drums only"
        solo == StemKind.GUITAR && muted.isEmpty() -> "guitar only"
        solo == StemKind.PIANO && muted.isEmpty() -> "piano only"
        solo == StemKind.OTHER && muted.isEmpty() -> "other only"
        else -> "stems"
    }

    fun resetLevels(): StemMixState = copy(
        vocals = 1f,
        drums = 1f,
        bass = 1f,
        other = 1f,
        guitar = 1f,
        piano = 1f,
        muted = emptySet(),
        solo = null
    )

    fun instrumental(): StemMixState = copy(enabled = true, muted = setOf(StemKind.VOCALS), solo = null)
    fun vocalsOnly(): StemMixState = copy(enabled = true, muted = emptySet(), solo = StemKind.VOCALS)
    fun noDrums(): StemMixState = copy(enabled = true, muted = setOf(StemKind.DRUMS), solo = null)
    fun bassOnly(): StemMixState = copy(enabled = true, muted = emptySet(), solo = StemKind.BASS)
    fun guitarOnly(): StemMixState = copy(enabled = true, muted = emptySet(), solo = StemKind.GUITAR)
    fun pianoOnly(): StemMixState = copy(enabled = true, muted = emptySet(), solo = StemKind.PIANO)
}

/**
 * Zero-allocation-per-hop STFT Overlap-Add 4-stem DSP separator for instant playback.
 *
 * Replaces the old phase-cancelling time-domain biquads with linear-phase spectral
 * Wiener masks that form an exact partition of unity (`mVocals + mDrums + mBass + mOther == 1`),
 * eliminating comb filtering, crossover bumps, and broadband transient pumping:
 *
 *  - **STFT/iSTFT**: 2048-point FFT, 512-sample hop (75% overlap), sqrt-periodic-Hann
 *    analysis & synthesis windows (exact COLA sum = 2.0, normalized to 1.0).
 *  - **Drums (Percussive)**: Soft Wiener HPSS mask using an 11-frame rolling magnitude
 *    median across time (harmonic) vs 11-bin median across frequency (percussive).
 *    Separates kicks, snares, and hi-hats across the full spectrum.
 *  - **Vocals (Center Harmonic)**: Spectral L/R phase+magnitude coherence and balance
 *    multiplied by a smooth formant curve (160 Hz – 11.5 kHz, keeping vocal air/sibilance)
 *    applied *only* to the harmonic layer so center snares stay in Drums.
 *  - **Bass (Low Harmonic)**: Smooth cosine crossover (130 Hz – 230 Hz) applied *only* to
 *    the harmonic layer so punchy kicks stay in Drums and sustained bass stays in Bass.
 *  - **Other**: Exact complement `1 - mDrums - mVocal - mBass`.
 *  - **Smoothing**: 20 ms exponential glide on all four stem gains so sliders, mute, and
 *    solo never click or zipper.
 */
class DspStemSplitter(private val sampleRate: Int = 44_100) {

    /** Processing latency introduced by the 2048-sample STFT window. */
    val latencyFrames: Int = FFT_SIZE

    private val sr = sampleRate.toDouble().coerceAtLeast(8_000.0)
    private val window = StftUtils.sqrtPeriodicHann(FFT_SIZE)

    // Exact per-bin frequency weights (precomputed once per instance)
    private val vocalFreqW = FloatArray(BINS) { b ->
        val hz = b * sr / FFT_SIZE
        when {
            hz <= 130.0 -> 0f
            hz < 220.0 -> cosineRamp((hz - 130.0) / 90.0)
            hz <= 5_500.0 -> 1f
            hz < 9_000.0 -> 1f - 0.65f * cosineRamp((hz - 5_500.0) / 3_500.0)
            hz < 11_500.0 -> 0.35f * (1f - cosineRamp((hz - 9_000.0) / 2_500.0))
            else -> 0f
        }
    }

    private val bassFreqW = FloatArray(BINS) { b ->
        val hz = b * sr / FFT_SIZE
        when {
            hz <= 130.0 -> 1f
            hz < 230.0 -> 1f - cosineRamp((hz - 130.0) / 100.0)
            else -> 0f
        }
    }

    // Ring buffers for streaming input and overlap-add output
    private val inRingL = FloatArray(FFT_SIZE)
    private val inRingR = FloatArray(FFT_SIZE)
    private var inRingPos = 0

    private val outRingL = FloatArray(FFT_SIZE)
    private val outRingR = FloatArray(FFT_SIZE)
    private var outReadPos = 0

    // Per-hop countdown
    private var hopFill = 0

    // Fixed scratch buffers for FFT (zero allocations per frame)
    private val reL = FloatArray(FFT_SIZE)
    private val imL = FloatArray(FFT_SIZE)
    private val reR = FloatArray(FFT_SIZE)
    private val imR = FloatArray(FFT_SIZE)

    // Rolling spectrogram magnitudes for HPSS median filtering: [HPSS_FRAMES * BINS]
    private val magHistory = FloatArray(HPSS_FRAMES * BINS)
    private var histCursor = 0
    private var histFilled = 0
    private val curMag = FloatArray(BINS)
    private val sortScratch = FloatArray(HPSS_FRAMES)

    // 20 ms exponential gain smoothing updated per STFT hop
    private val hopGlide = (1.0 - exp(-HOP.toDouble() / (GAIN_GLIDE_SECONDS * sr))).toFloat()
    private var curV = 1f
    private var curD = 1f
    private var curB = 1f
    private var curO = 1f
    private var active = false

    fun reset() {
        inRingL.fill(0f)
        inRingR.fill(0f)
        inRingPos = 0
        outRingL.fill(0f)
        outRingR.fill(0f)
        outReadPos = 0
        hopFill = 0
        magHistory.fill(0f)
        histCursor = 0
        histFilled = 0
        curMag.fill(0f)
        curV = 1f
        curD = 1f
        curB = 1f
        curO = 1f
        active = false
    }

    fun process(buffer: FloatArray, mix: StemMixState) {
        process(buffer, buffer.size, 2, mix)
    }

    fun process(buffer: FloatArray, count: Int, channels: Int, mix: StemMixState) {
        if (count <= 0 || channels <= 0) return
        val targetV = mix.effectiveGain(StemKind.VOCALS, supportsExtended = false)
        val targetD = mix.effectiveGain(StemKind.DRUMS, supportsExtended = false)
        val targetB = mix.effectiveGain(StemKind.BASS, supportsExtended = false)
        val targetO = mix.effectiveGain(StemKind.OTHER, supportsExtended = false)

        val settledUnity = mix.isUnityFor(false) &&
            curV in 0.999f..1.001f &&
            curD in 0.999f..1.001f &&
            curB in 0.999f..1.001f &&
            curO in 0.999f..1.001f

        if (settledUnity) {
            if (active) reset()
            return
        }
        active = true

        val limit = count.coerceAtMost(buffer.size)
        if (channels == 1) {
            for (i in 0 until limit) {
                val x = buffer[i]
                inRingL[inRingPos] = x
                inRingR[inRingPos] = x
                inRingPos = (inRingPos + 1) and FFT_MASK

                val y = outRingL[outReadPos] * OLA_NORM
                outRingL[outReadPos] = 0f
                outRingR[outReadPos] = 0f
                outReadPos = (outReadPos + 1) and FFT_MASK
                buffer[i] = y

                hopFill++
                if (hopFill == HOP) {
                    hopFill = 0
                    curV += (targetV - curV) * hopGlide
                    curD += (targetD - curD) * hopGlide
                    curB += (targetB - curB) * hopGlide
                    curO += (targetO - curO) * hopGlide
                    processHop(mono = true)
                }
            }
            return
        }

        var i = 0
        while (i + 1 < limit) {
            inRingL[inRingPos] = buffer[i]
            inRingR[inRingPos] = buffer[i + 1]
            inRingPos = (inRingPos + 1) and FFT_MASK

            val outL = outRingL[outReadPos] * OLA_NORM
            val outR = outRingR[outReadPos] * OLA_NORM
            outRingL[outReadPos] = 0f
            outRingR[outReadPos] = 0f
            outReadPos = (outReadPos + 1) and FFT_MASK
            buffer[i] = outL
            buffer[i + 1] = outR

            hopFill++
            if (hopFill == HOP) {
                hopFill = 0
                curV += (targetV - curV) * hopGlide
                curD += (targetD - curD) * hopGlide
                curB += (targetB - curB) * hopGlide
                curO += (targetO - curO) * hopGlide
                processHop(mono = false)
            }
            i += channels
        }
    }

    private fun processHop(mono: Boolean) {
        // 1. Window the most recent FFT_SIZE samples from the input ring buffer.
        for (k in 0 until FFT_SIZE) {
            val idx = (inRingPos + k) and FFT_MASK
            val w = window[k]
            reL[k] = inRingL[idx] * w
            imL[k] = 0f
            if (!mono) {
                reR[k] = inRingR[idx] * w
                imR[k] = 0f
            }
        }

        // 2. Forward FFT.
        Dsp.fft(reL, imL)
        if (!mono) Dsp.fft(reR, imR)

        // 3. Update rolling magnitude history for HPSS.
        val rowOffset = histCursor * BINS
        if (mono) {
            for (b in 0 until BINS) {
                val rl = reL[b]
                val il = imL[b]
                val m = sqrt(rl * rl + il * il)
                curMag[b] = m
                magHistory[rowOffset + b] = m
            }
        } else {
            for (b in 0 until BINS) {
                val rl = reL[b]; val il = imL[b]
                val rr = reR[b]; val ir = imR[b]
                val m = sqrt(0.5f * (rl * rl + il * il + rr * rr + ir * ir))
                curMag[b] = m
                magHistory[rowOffset + b] = m
            }
        }
        histCursor = (histCursor + 1) % HPSS_FRAMES
        if (histFilled < HPSS_FRAMES) histFilled++

        val vG = curV
        val dG = curD
        val bG = curB
        val oG = curO

        // 4. Compute linear-phase Wiener masks summing strictly to 1.0 per bin.
        val useHpss = histFilled >= 3
        for (b in 0 until BINS) {
            val mPerc: Float = if (useHpss) {
                val harm = medianTime(b, histFilled)
                val perc = medianFreq(b)
                val h2 = harm * harm
                val p2 = perc * perc
                p2 / (h2 + p2 + EPS)
            } else {
                0f
            }
            val harmWeight = 1f - mPerc

            if (mono) {
                val mVocal = (harmWeight * vocalFreqW[b] * 0.85f).coerceIn(0f, 1f)
                val mBass = (harmWeight * bassFreqW[b] * (1f - mVocal)).coerceIn(0f, 1f)
                val mDrums = mPerc.coerceIn(0f, 1f)
                val mOther = (1f - mDrums - mVocal - mBass).coerceIn(0f, 1f)
                val gain = mVocal * vG + mDrums * dG + mBass * bG + mOther * oG
                reL[b] *= gain
                imL[b] *= gain
            } else {
                // True Mid/Side spectral decomposition: cut center vocals aggressively from Mid
                // while leaving stereo Side instruments completely intact.
                val rl = reL[b]; val il = imL[b]
                val rr = reR[b]; val ir = imR[b]
                val mRe = 0.5f * (rl + rr)
                val mIm = 0.5f * (il + ir)
                val sRe = 0.5f * (rl - rr)
                val sIm = 0.5f * (il - ir)
                val eMid = mRe * mRe + mIm * mIm
                val eSide = sRe * sRe + sIm * sIm
                val centerBias = (eMid / (eMid + eSide * 0.30f + EPS)).coerceIn(0f, 1f)

                val mVocalMid = (harmWeight * vocalFreqW[b] * centerBias).coerceIn(0f, 1f)
                val mBassMid = (harmWeight * bassFreqW[b] * (1f - mVocalMid)).coerceIn(0f, 1f)
                val mDrumsMid = mPerc.coerceIn(0f, 1f)
                val mOtherMid = (1f - mDrumsMid - mVocalMid - mBassMid).coerceIn(0f, 1f)
                val gainMid = mVocalMid * vG + mDrumsMid * dG + mBassMid * bG + mOtherMid * oG

                val mBassSide = (harmWeight * bassFreqW[b]).coerceIn(0f, 1f)
                val mDrumsSide = mPerc.coerceIn(0f, 1f)
                val mOtherSide = (1f - mDrumsSide - mBassSide).coerceIn(0f, 1f)
                val gainSide = mDrumsSide * dG + mBassSide * bG + mOtherSide * oG

                reL[b] = mRe * gainMid + sRe * gainSide
                imL[b] = mIm * gainMid + sIm * gainSide
                reR[b] = mRe * gainMid - sRe * gainSide
                imR[b] = mIm * gainMid - sIm * gainSide
            }
        }

        // 5. Enforce Hermitian symmetry on negative frequency bins.
        for (b in 1 until BINS - 1) {
            val mirror = FFT_SIZE - b
            reL[mirror] = reL[b]
            imL[mirror] = -imL[b]
            if (!mono) {
                reR[mirror] = reR[b]
                imR[mirror] = -imR[b]
            }
        }

        // 6. Inverse FFT + sqrt-Hann synthesis overlap-add.
        Dsp.ifft(reL, imL)
        if (!mono) Dsp.ifft(reR, imR)

        for (k in 0 until FFT_SIZE) {
            val dst = (outReadPos + k) and FFT_MASK
            val w = window[k]
            outRingL[dst] += reL[k] * w
            if (!mono) outRingR[dst] += reR[k] * w
        }
    }

    /** Median of bin [bin] across the last [count] spectrogram frames (harmonic estimate). */
    private fun medianTime(bin: Int, count: Int): Float {
        for (t in 0 until count) {
            sortScratch[t] = magHistory[t * BINS + bin]
        }
        return insertionMedian(sortScratch, count)
    }

    /** Median across frequency neighborhood `[bin - HALF .. bin + HALF]` (percussive estimate). */
    private fun medianFreq(bin: Int): Float {
        val lo = (bin - HPSS_HALF).coerceAtLeast(0)
        val hi = (bin + HPSS_HALF).coerceAtMost(BINS - 1)
        var n = 0
        for (k in lo..hi) {
            sortScratch[n++] = curMag[k]
        }
        return insertionMedian(sortScratch, n)
    }

    private fun insertionMedian(a: FloatArray, n: Int): Float {
        if (n <= 0) return 0f
        if (n == 1) return a[0]
        for (i in 1 until n) {
            val key = a[i]
            var j = i - 1
            while (j >= 0 && a[j] > key) {
                a[j + 1] = a[j]
                j--
            }
            a[j + 1] = key
        }
        return a[n / 2]
    }

    companion object {
        const val FFT_SIZE = 2048
        private const val FFT_MASK = FFT_SIZE - 1
        private const val BINS = FFT_SIZE / 2 + 1
        const val HOP = 512
        // For N=2048, hop=512, sqrt-Hann^2 = Hann sums to exactly 2.0 everywhere.
        private const val OLA_NORM = 0.5f
        private const val HPSS_FRAMES = 11
        private const val HPSS_HALF = HPSS_FRAMES / 2
        private const val GAIN_GLIDE_SECONDS = 0.020
        private const val EPS = 1e-12f

        private fun cosineRamp(t: Double): Float {
            val x = t.coerceIn(0.0, 1.0)
            return (0.5 - 0.5 * cos(PI * x)).toFloat()
        }
    }
}
