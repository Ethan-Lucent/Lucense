package com.exo.musicplayer.data.audio

import com.exo.musicplayer.data.recognition.Dsp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Shared STFT / iSTFT helpers compatible with PyTorch's `torch.stft(..., center=True, normalized=...)`
 * and `torch.istft(...)` using a periodic Hann window (required by SCNet ONNX).
 */
object StftUtils {

    /** Rectangular (all-ones) window matching `torch.stft(..., window=None)` used by SCNet. */
    fun rectangularWindow(size: Int): FloatArray = FloatArray(size) { 1f }

    /** Periodic Hann window matching `torch.hann_window(size, periodic=True)`. */
    fun periodicHann(size: Int): FloatArray = FloatArray(size) { n ->
        (0.5 - 0.5 * cos(2.0 * PI * n / size)).toFloat()
    }

    /** Square-root periodic Hann window for COLA analysis/synthesis pairs. */
    fun sqrtPeriodicHann(size: Int): FloatArray {
        val h = periodicHann(size)
        return FloatArray(size) { sqrt(h[it].coerceAtLeast(0f)) }
    }

    /**
     * Computes reflect padding matching PyTorch's `F.pad(..., (pad, pad), mode="reflect")`.
     */
    fun reflectPad(signal: FloatArray, pad: Int): FloatArray {
        val len = signal.size
        val out = FloatArray(len + 2 * pad)
        if (len == 0) return out
        if (len == 1) {
            out.fill(signal[0])
            return out
        }
        // Left reflection
        for (i in 0 until pad) {
            var idx = pad - i
            // Fold cleanly if pad >= len
            val period = 2 * (len - 1)
            idx %= period
            if (idx >= len) idx = period - idx
            out[i] = signal[idx]
        }
        System.arraycopy(signal, 0, out, pad, len)
        // Right reflection
        for (i in 0 until pad) {
            var idx = len - 2 - i
            val period = 2 * (len - 1)
            if (idx < 0) idx = -idx
            idx %= period
            if (idx >= len) idx = period - idx
            out[pad + len + i] = signal[idx]
        }
        return out
    }

    /**
     * Forward FFT supporting both power-of-2 sizes (delegates to [Dsp.fft]) and
     * `5 * 2^k` sizes (specifically `n_fft = 5120 = 5 * 1024` for UVR-MDX-Net Inst HQ4)
     * via Cooley-Tukey radix-5 decomposition with cached twiddle factors.
     */
    fun fftAny(re: FloatArray, im: FloatArray) {
        fftAnyInternal(re, im, null)
    }

    private fun fftAnyInternal(re: FloatArray, im: FloatArray, scratch: Radix5Scratch?) {
        val n = re.size
        require(n > 0 && im.size == n) { "FFT arrays must be non-empty and equal length." }
        if ((n and (n - 1)) == 0) {
            Dsp.fft(re, im)
            return
        }
        require(n % 5 == 0 && ((n / 5) and ((n / 5) - 1)) == 0) {
            "Unsupported FFT size: $n (expected 2^k or 5 * 2^k)."
        }
        val m = n / 5
        val twiddles = twiddleTable(n)
        val ws = if (scratch != null && scratch.m == m) scratch else Radix5Scratch(m)
        val subRe = ws.subRe
        val subIm = ws.subIm
        for (p in 0 until 5) {
            val sr = subRe[p]
            val si = subIm[p]
            var idx = p
            for (k in 0 until m) {
                sr[k] = re[idx]
                si[k] = im[idx]
                idx += 5
            }
            Dsp.fft(sr, si)
        }
        val w5Re = twiddles.w5Re
        val w5Im = twiddles.w5Im
        val wnRe = twiddles.wnRe
        val wnIm = twiddles.wnIm
        val tmpRe = ws.tmpRe
        val tmpIm = ws.tmpIm
        for (k in 0 until m) {
            for (p in 0 until 5) {
                val sr = subRe[p][k]
                val si = subIm[p][k]
                val twIdx = p * m + k
                val wr = wnRe[twIdx]
                val wi = wnIm[twIdx]
                tmpRe[p] = sr * wr - si * wi
                tmpIm[p] = sr * wi + si * wr
            }
            for (r in 0 until 5) {
                var sumR = 0f
                var sumI = 0f
                val row = r * 5
                for (p in 0 until 5) {
                    val wr = w5Re[row + p]
                    val wi = w5Im[row + p]
                    val tr = tmpRe[p]
                    val ti = tmpIm[p]
                    sumR += tr * wr - ti * wi
                    sumI += tr * wi + ti * wr
                }
                val outIdx = r * m + k
                re[outIdx] = sumR
                im[outIdx] = sumI
            }
        }
    }

    /** Inverse FFT matching [fftAny] (delegates to [Dsp.ifft] for powers of 2). */
    fun ifftAny(re: FloatArray, im: FloatArray) {
        ifftAnyInternal(re, im, null)
    }

    private fun ifftAnyInternal(re: FloatArray, im: FloatArray, scratch: Radix5Scratch?) {
        val n = re.size
        require(n > 0 && im.size == n) { "IFFT arrays must be non-empty and equal length." }
        if ((n and (n - 1)) == 0) {
            Dsp.ifft(re, im)
            return
        }
        for (i in 0 until n) im[i] = -im[i]
        fftAnyInternal(re, im, scratch)
        val inv = 1f / n.toFloat()
        for (i in 0 until n) {
            re[i] *= inv
            im[i] = -im[i] * inv
        }
    }

    private class Radix5Scratch(val m: Int) {
        val subRe = Array(5) { FloatArray(m) }
        val subIm = Array(5) { FloatArray(m) }
        val tmpRe = FloatArray(5)
        val tmpIm = FloatArray(5)
    }

    private fun scratchFor(nFft: Int): Radix5Scratch? {
        if ((nFft and (nFft - 1)) == 0) return null
        return if (nFft % 5 == 0 && ((nFft / 5) and ((nFft / 5) - 1)) == 0) {
            Radix5Scratch(nFft / 5)
        } else null
    }

    private class Radix5Twiddles(
        val w5Re: FloatArray,
        val w5Im: FloatArray,
        val wnRe: FloatArray,
        val wnIm: FloatArray
    )

    private val twiddleCache = java.util.concurrent.ConcurrentHashMap<Int, Radix5Twiddles>()

    private fun twiddleTable(n: Int): Radix5Twiddles = twiddleCache.computeIfAbsent(n) { size ->
        val m = size / 5
        val w5Re = FloatArray(25)
        val w5Im = FloatArray(25)
        for (r in 0 until 5) {
            for (p in 0 until 5) {
                val angle = -2.0 * PI * r * p / 5.0
                w5Re[r * 5 + p] = cos(angle).toFloat()
                w5Im[r * 5 + p] = sin(angle).toFloat()
            }
        }
        val wnRe = FloatArray(size)
        val wnIm = FloatArray(size)
        for (p in 0 until 5) {
            for (k in 0 until m) {
                val angle = -2.0 * PI * p * k / size.toDouble()
                wnRe[p * m + k] = cos(angle).toFloat()
                wnIm[p * m + k] = sin(angle).toFloat()
            }
        }
        Radix5Twiddles(w5Re, w5Im, wnRe, wnIm)
    }

    /**
     * Forward real STFT returning `(real, imag)` flat arrays laid out as `[freq * frames + frame]`,
     * where `freq = nFft / 2 + 1`. Matches `torch.stft(center=True, normalized=normalized)`.
     */
    fun stft(
        signal: FloatArray,
        nFft: Int,
        hopLength: Int,
        window: FloatArray = periodicHann(nFft),
        normalized: Boolean = true
    ): Pair<FloatArray, FloatArray> {
        val pad = nFft / 2
        val padded = reflectPad(signal, pad)
        val numFrames = 1 + (padded.size - nFft) / hopLength
        val bins = nFft / 2 + 1
        val scale = if (normalized) (1.0 / sqrt(nFft.toDouble())).toFloat() else 1f
        val reOut = FloatArray(bins * numFrames)
        val imOut = FloatArray(bins * numFrames)
        val re = FloatArray(nFft)
        val im = FloatArray(nFft)
        val scratch = scratchFor(nFft)

        for (t in 0 until numFrames) {
            val offset = t * hopLength
            for (i in 0 until nFft) {
                re[i] = padded[offset + i] * window[i]
                im[i] = 0f
            }
            fftAnyInternal(re, im, scratch)
            for (b in 0 until bins) {
                val idx = b * numFrames + t
                reOut[idx] = re[b] * scale
                imOut[idx] = im[b] * scale
            }
        }
        return reOut to imOut
    }

    /**
     * Inverse real STFT matching `torch.istft(center=True, normalized=normalized, length=outputLength)`.
     * Inputs `reIn`/`imIn` are laid out as `[freq * numFrames + frame]` with `freq = nFft / 2 + 1`.
     */
    fun istft(
        reIn: FloatArray,
        imIn: FloatArray,
        nFft: Int,
        hopLength: Int,
        numFrames: Int,
        outputLength: Int,
        window: FloatArray = periodicHann(nFft),
        normalized: Boolean = true
    ): FloatArray {
        val bins = nFft / 2 + 1
        val pad = nFft / 2
        val totalPadded = (numFrames - 1) * hopLength + nFft
        val out = FloatArray(totalPadded)
        val winSum = FloatArray(totalPadded)
        val winSq = FloatArray(nFft) { window[it] * window[it] }
        val scale = if (normalized) sqrt(nFft.toDouble()).toFloat() else 1f
        val re = FloatArray(nFft)
        val im = FloatArray(nFft)
        val scratch = scratchFor(nFft)

        for (t in 0 until numFrames) {
            for (b in 0 until bins) {
                val idx = b * numFrames + t
                re[b] = reIn[idx] * scale
                im[b] = imIn[idx] * scale
            }
            // Hermitian symmetry for negative frequencies
            for (b in 1 until bins - 1) {
                re[nFft - b] = re[b]
                im[nFft - b] = -im[b]
            }
            ifftAnyInternal(re, im, scratch)
            val offset = t * hopLength
            for (i in 0 until nFft) {
                out[offset + i] += re[i] * window[i]
                winSum[offset + i] += winSq[i]
            }
        }

        val result = FloatArray(outputLength)
        for (i in 0 until outputLength) {
            val p = i + pad
            if (p < totalPadded) {
                val w = winSum[p]
                result[i] = if (w > 1e-8f) out[p] / w else 0f
            }
        }
        return result
    }
}
