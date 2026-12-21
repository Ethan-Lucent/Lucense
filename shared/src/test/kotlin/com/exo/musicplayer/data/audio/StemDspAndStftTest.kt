package com.exo.musicplayer.data.audio

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StemDspAndStftTest {

    @Test
    fun stftRoundTripWorksFor5120PointMdxNetFft() {
        val sr = 44_100
        val n = 16_384
        val nFft = 5_120
        val hop = 1_024
        val hann = StftUtils.periodicHann(nFft)
        val signal = FloatArray(n) { i ->
            (0.4 * sin(2.0 * PI * 440.0 * i / sr) + 0.25 * sin(2.0 * PI * 1_760.0 * i / sr)).toFloat()
        }
        val (re, im) = StftUtils.stft(signal, nFft, hop, hann, normalized = false)
        val bins = nFft / 2 + 1
        val frames = re.size / bins
        val recon = StftUtils.istft(re, im, nFft, hop, frames, n, hann, normalized = false)

        var errSq = 0.0
        for (i in 0 until n) {
            val d = (signal[i] - recon[i]).toDouble()
            errSq += d * d
        }
        val rmse = sqrt(errSq / n)
        assertTrue(rmse < 1e-4, "Expected 5120-pt STFT round-trip RMSE < 1e-4, got $rmse")
    }

    @Test
    fun midSideDspCutsCenterVocalDeeplyWhilePreservingStereoSide() {
        val sr = 44_100
        val frames = sr * 2
        val input = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val t = i.toDouble() / sr
            val centerVocal = (0.4 * sin(2.0 * PI * 800.0 * t)).toFloat()
            val sideInstr = (0.3 * sin(2.0 * PI * 1_250.0 * t)).toFloat()
            input[i * 2] = centerVocal + sideInstr
            input[i * 2 + 1] = centerVocal - sideInstr
        }

        val splitter = DspStemSplitter(sr)
        val mix = StemMixState(enabled = true, vocals = 0f, drums = 1f, bass = 1f, other = 1f)
        val out = input.copyOf()
        val block = 4096
        var pos = 0
        while (pos < out.size) {
            val end = minOf(pos + block, out.size)
            val slice = out.copyOfRange(pos, end)
            splitter.process(slice, mix)
            System.arraycopy(slice, 0, out, pos, slice.size)
            pos = end
        }

        // Measure steady-state second half: mid (center vocal) vs side (wide stereo instrument).
        val start = frames / 2
        var inMid = 0.0; var outMid = 0.0
        var inSide = 0.0; var outSide = 0.0
        for (i in start until frames) {
            val im = 0.5 * (input[i * 2] + input[i * 2 + 1])
            val om = 0.5 * (out[i * 2] + out[i * 2 + 1])
            val isd = 0.5 * (input[i * 2] - input[i * 2 + 1])
            val osd = 0.5 * (out[i * 2] - out[i * 2 + 1])
            inMid += im * im; outMid += om * om
            inSide += isd * isd; outSide += osd * osd
        }
        val midDropDb = 10.0 * log10((inMid + 1e-12) / (outMid + 1e-12))
        val sideDeltaDb = 10.0 * log10((outSide + 1e-12) / (inSide + 1e-12))
        assertTrue(midDropDb >= 15.0, "Expected center vocal cut >= 15 dB, got $midDropDb dB")
        assertTrue(kotlin.math.abs(sideDeltaDb) <= 1.0, "Expected stereo side preserved within ±1 dB, got $sideDeltaDb dB")
    }

    @Test
    fun midSideDspIsExactIdentityAtUnity() {
        val sr = 44_100
        val input = FloatArray(8192) { i -> sin(2.0 * PI * 440.0 * (i / 2) / sr).toFloat() * 0.5f }
        val out = input.copyOf()
        DspStemSplitter(sr).process(out, StemMixState(enabled = true))
        for (i in input.indices) {
            assertEquals(input[i], out[i])
        }
    }
}
