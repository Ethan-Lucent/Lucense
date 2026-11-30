package com.exo.musicplayer.playback

import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

@UnstableApi
class MusicSpeedPitchProcessorTest {

    private fun pcm16Sine(sampleRate: Int, channels: Int, frames: Int, freqHz: Double, amp: Double = 0.6): ByteBuffer {
        val buf = ByteBuffer.allocateDirect(frames * channels * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val v = (sin(2.0 * PI * freqHz * i / sampleRate) * amp * 32_767.0).toInt().toShort()
            repeat(channels) { buf.putShort(v) }
        }
        buf.flip()
        return buf
    }

    private fun drainShorts(processor: MusicSpeedPitchProcessor, input: ByteBuffer, chunkBytes: Int = 4096): ShortArray {
        val out = ArrayList<Short>()
        val slice = ByteArray(chunkBytes)
        while (input.hasRemaining()) {
            val n = minOf(chunkBytes, input.remaining())
            input.get(slice, 0, n)
            val chunk = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())
            chunk.put(slice, 0, n)
            chunk.flip()
            processor.queueInput(chunk)
            val produced = processor.output
            produced.order(ByteOrder.nativeOrder())
            while (produced.remaining() >= 2) out.add(produced.short)
        }
        processor.queueEndOfStream()
        val tail = processor.output
        tail.order(ByteOrder.nativeOrder())
        while (tail.remaining() >= 2) out.add(tail.short)
        return out.toShortArray()
    }

    @Test
    fun passthroughAtNormalSpeedPreservesSamples() {
        val processor = MusicSpeedPitchProcessor()
        processor.setParameters(1f, 1f)
        processor.configure(AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT))
        processor.flush()

        val input = pcm16Sine(44_100, 2, 2048, 440.0)
        val expected = ShortArray(2048 * 2)
        input.asShortBuffer().get(expected)

        val actual = drainShorts(processor, input)
        assertEquals(expected.size, actual.size)
        for (i in expected.indices) {
            assertEquals("Mismatch at $i", expected[i], actual[i])
        }
    }

    @Test
    fun slowedPresetProducesExpectedDurationAndSmoothWaveform() {
        val sampleRate = 48_000
        val inFrames = sampleRate // 1.0 second
        val speed = 0.85f
        val pitch = 2f.pow(-1.5f / 12f)

        val processor = MusicSpeedPitchProcessor()
        processor.setParameters(speed, pitch)
        processor.configure(AudioFormat(sampleRate, 2, C.ENCODING_PCM_16BIT))
        processor.flush()

        val out = drainShorts(processor, pcm16Sine(sampleRate, 2, inFrames, 330.0))
        val outFrames = out.size / 2
        val expectedFrames = (inFrames / speed).toInt()
        assertTrue(
            "Expected ~$expectedFrames frames for 0.85x slowed, got $outFrames",
            abs(outFrames - expectedFrames) < sampleRate * 0.08
        )

        // Check continuity across the steady-state interior (no harsh step/pop discontinuities).
        var maxStep = 0
        val start = sampleRate / 4
        val end = outFrames - sampleRate / 4
        for (f in start until end) {
            val prev = out[(f - 1) * 2].toInt()
            val curr = out[f * 2].toInt()
            val diff = abs(curr - prev)
            if (diff > maxStep) maxStep = diff
        }
        // A 330*0.917 Hz sine at 48 kHz with amp 0.6 has max adjacent step ~780; allow headroom for WSOLA joins.
        assertTrue("Unexpected discontinuity spike in slowed output: maxStep=$maxStep", maxStep < 3500)
    }

    @Test
    fun nightcoreBypassesStretcherAndScalesDurationCleanly() {
        val sampleRate = 44_100
        val inFrames = sampleRate
        val speed = 1.30f
        val pitch = 2f.pow(4.54f / 12f)

        val processor = MusicSpeedPitchProcessor()
        processor.setParameters(speed, pitch)
        processor.configure(AudioFormat(sampleRate, 2, C.ENCODING_PCM_16BIT))
        processor.flush()

        val out = drainShorts(processor, pcm16Sine(sampleRate, 2, inFrames, 440.0))
        val outFrames = out.size / 2
        val expectedFrames = (inFrames / speed).toInt()
        assertTrue(
            "Expected ~$expectedFrames frames for Nightcore, got $outFrames",
            abs(outFrames - expectedFrames) < sampleRate * 0.08
        )
    }

    @Test
    fun monoInputWorksWithoutCrashing() {
        val sampleRate = 44_100
        val processor = MusicSpeedPitchProcessor()
        processor.setParameters(0.82f, 2f.pow(-2f / 12f))
        processor.configure(AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT))
        processor.flush()

        val out = drainShorts(processor, pcm16Sine(sampleRate, 1, sampleRate / 2, 220.0))
        assertTrue("Mono slowed output should be non-empty", out.size > sampleRate / 2)
    }

    @Test
    fun chainScalesMediaDurationByPlaybackSpeed() {
        val chain = MusicAudioProcessorChain(MusicSpeedPitchProcessor(), ToneProcessor(), emptyList())
        chain.applyPlaybackParameters(PlaybackParameters(0.85f, 0.917f))
        assertEquals(850_000L, chain.getMediaDuration(1_000_000L))
        chain.applyPlaybackParameters(PlaybackParameters.DEFAULT)
        assertEquals(1_000_000L, chain.getMediaDuration(1_000_000L))
    }
}
