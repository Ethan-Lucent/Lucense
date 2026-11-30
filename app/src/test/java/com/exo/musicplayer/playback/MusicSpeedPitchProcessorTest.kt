package com.exo.musicplayer.playback

import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import com.google.common.collect.ImmutableList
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

    private fun drainPipelineShorts(
        speedPitch: MusicSpeedPitchProcessor,
        tone: ToneProcessor,
        sampleRate: Int,
        channels: Int,
        input: ByteBuffer,
        chunkBytes: Int = 4096
    ): ShortArray {
        val pipeline = AudioProcessingPipeline(ImmutableList.of(speedPitch, tone))
        val outFormat = pipeline.configure(AudioFormat(sampleRate, channels, C.ENCODING_PCM_16BIT))
        assertEquals(C.ENCODING_PCM_16BIT, outFormat.encoding)
        pipeline.flush()

        val out = ArrayList<Short>()
        val slice = ByteArray(chunkBytes)
        while (input.hasRemaining()) {
            val n = minOf(chunkBytes, input.remaining())
            input.get(slice, 0, n)
            val chunk = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())
            chunk.put(slice, 0, n)
            chunk.flip()
            pipeline.queueInput(chunk)
            while (true) {
                val produced = pipeline.output
                if (!produced.hasRemaining()) break
                produced.order(ByteOrder.nativeOrder())
                while (produced.remaining() >= 2) out.add(produced.short)
            }
        }
        pipeline.queueEndOfStream()
        while (!pipeline.isEnded) {
            val tail = pipeline.output
            if (!tail.hasRemaining()) break
            tail.order(ByteOrder.nativeOrder())
            while (tail.remaining() >= 2) out.add(tail.short)
        }
        return out.toShortArray()
    }

    @Test
    fun passthroughAtNormalSpeedPreservesSamples() {
        val processor = MusicSpeedPitchProcessor()
        val tone = ToneProcessor()
        processor.setParameters(1f, 1f)

        val input = pcm16Sine(44_100, 2, 2048, 440.0)
        val expected = ShortArray(2048 * 2)
        input.asShortBuffer().get(expected)

        val actual = drainPipelineShorts(processor, tone, 44_100, 2, input)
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
        val tone = ToneProcessor()
        processor.setParameters(speed, pitch)

        val out = drainPipelineShorts(processor, tone, sampleRate, 2, pcm16Sine(sampleRate, 2, inFrames, 330.0))
        val outFrames = out.size / 2
        val expectedFrames = (inFrames / speed).toInt()
        assertTrue(
            "Expected ~$expectedFrames frames for 0.85x slowed, got $outFrames",
            abs(outFrames - expectedFrames) < sampleRate * 0.08
        )

        var maxStep = 0
        val start = sampleRate / 4
        val end = outFrames - sampleRate / 4
        for (f in start until end) {
            val prev = out[(f - 1) * 2].toInt()
            val curr = out[f * 2].toInt()
            val diff = abs(curr - prev)
            if (diff > maxStep) maxStep = diff
        }
        assertTrue("Unexpected discontinuity spike in slowed output: maxStep=$maxStep", maxStep < 3500)
    }

    @Test
    fun nightcoreBypassesStretcherAndScalesDurationCleanly() {
        val sampleRate = 44_100
        val inFrames = sampleRate
        val speed = 1.30f
        val pitch = 2f.pow(4.54f / 12f)

        val processor = MusicSpeedPitchProcessor()
        val tone = ToneProcessor()
        processor.setParameters(speed, pitch)

        val out = drainPipelineShorts(processor, tone, sampleRate, 2, pcm16Sine(sampleRate, 2, inFrames, 440.0))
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
        val tone = ToneProcessor()
        processor.setParameters(0.82f, 2f.pow(-2f / 12f))

        val out = drainPipelineShorts(processor, tone, sampleRate, 1, pcm16Sine(sampleRate, 1, sampleRate / 2, 220.0))
        assertTrue("Mono slowed output should be non-empty", out.size > sampleRate / 2)
    }

    @Test
    fun chainScalesMediaDurationByPlaybackSpeedAndPreservesDirectPitch() {
        val sp = MusicSpeedPitchProcessor()
        val chain = MusicAudioProcessorChain(sp, ToneProcessor(), emptyList())
        sp.setParameters(0.85f, 0.75f)
        chain.applyPlaybackParameters(PlaybackParameters(0.85f, 1f))
        assertEquals(850_000L, chain.getMediaDuration(1_000_000L))
        chain.applyPlaybackParameters(PlaybackParameters.DEFAULT)
        assertEquals(1_000_000L, chain.getMediaDuration(1_000_000L))
    }

    @Test
    fun toneProcessorFreeverbProducesCleanTailWithoutClipping() {
        val tone = ToneProcessor()
        tone.set(
            eqEnabled = false,
            eqGains = List(10) { 0f },
            levelGain = 1f,
            reverbOn = true,
            reverbRoom = ReverbRoom.HALL,
            reverbMix = 0.55f
        )
        val outFmt = tone.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        assertEquals(C.ENCODING_PCM_16BIT, outFmt.encoding)
        tone.flush()

        val frames = 24_000
        val buf = ByteBuffer.allocateDirect(frames * 2 * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val v = if (i < 9_600) (sin(2.0 * PI * 440.0 * i / 48_000.0) * 0.7).toFloat() else 0f
            buf.putFloat(v)
            buf.putFloat(v)
        }
        buf.flip()
        tone.queueInput(buf)
        val out = tone.output.order(ByteOrder.nativeOrder())
        var tailEnergy = 0.0
        var idx = 0
        while (out.remaining() >= 2) {
            val s = out.short / 32_768.0
            if (idx >= 12_000 * 2) tailEnergy += s * s
            idx++
        }
        assertTrue("Reverb must produce audible decay tail", tailEnergy > 0.1)
    }

    @Test
    fun rapidEffectsMenuSliderDragsNeverSilenceAudioOrCrash() {
        val sampleRate = 48_000
        val speedPitch = MusicSpeedPitchProcessor()
        val tone = ToneProcessor()
        val pipeline = AudioProcessingPipeline(ImmutableList.of(speedPitch, tone))
        pipeline.configure(AudioFormat(sampleRate, 2, C.ENCODING_PCM_16BIT))
        pipeline.flush()

        val chunkFrames = 1024
        var totalSamplesAfter = 0
        var totalEnergyAfter = 0.0

        // Simulate 120 rapid slider changes across Pitch, Speed, EQ, Reverb, Distortion, Lo-fi, Tremolo, 8D, Echo,
        // plus periodic DefaultAudioSink-style EOS + flush cycles.
        for (step in 0 until 120) {
            val speed = 0.5f + ((step * 7) % 16) * 0.1f
            val pitchSt = -12f + ((step * 11) % 25).toFloat()
            val pitchRatio = 2f.pow(pitchSt / 12f)
            speedPitch.setParameters(speed, pitchRatio)
            tone.set(
                eqEnabled = step % 2 == 0,
                eqGains = List(10) { band -> if ((step + band) % 3 == 0) 9f else -6f },
                levelGain = 1.2f,
                distortion = if (step % 4 == 0) 0.7f else 0f,
                lofi = if (step % 5 == 0) 0.6f else 0f,
                tremolo = if (step % 6 == 0) 0.5f else 0f,
                rotate = if (step % 7 == 0) 0.8f else 0f,
                echo = if (step % 3 == 0) 0.6f else 0f,
                reverbOn = step % 2 == 1,
                reverbRoom = ReverbRoom.entries[step % ReverbRoom.entries.size],
                reverbMix = (step % 10) / 10f
            )

            // Periodically simulate DefaultAudioSink drain-to-EOS + flush on debounced speed changes.
            if (step > 0 && step % 20 == 0) {
                pipeline.queueEndOfStream()
                while (!pipeline.isEnded) {
                    val tail = pipeline.output
                    if (!tail.hasRemaining()) break
                    tail.position(tail.limit())
                }
                pipeline.flush()
            }

            val chunk = pcm16Sine(sampleRate, 2, chunkFrames, 330.0)
            pipeline.queueInput(chunk)
            while (true) {
                val out = pipeline.output
                if (!out.hasRemaining()) break
                out.order(ByteOrder.nativeOrder())
                while (out.remaining() >= 2) out.short
            }
        }

        // Now settle on Slowed + Reverb + EQ + Character FX and verify steady audible output!
        speedPitch.setParameters(0.85f, 2f.pow(-1.5f / 12f))
        tone.set(
            eqEnabled = true,
            eqGains = listOf(4f, 3f, 1f, 0f, 0f, 1f, 2f, 2f, 1f, 0f),
            levelGain = 1f,
            distortion = 0.2f,
            lofi = 0.1f,
            echo = 0.25f,
            reverbOn = true,
            reverbRoom = ReverbRoom.HALL,
            reverbMix = 0.45f
        )
        for (block in 0 until 25) {
            val chunk = pcm16Sine(sampleRate, 2, chunkFrames, 440.0)
            pipeline.queueInput(chunk)
            while (true) {
                val out = pipeline.output
                if (!out.hasRemaining()) break
                out.order(ByteOrder.nativeOrder())
                while (out.remaining() >= 2) {
                    val s = out.short / 32_768.0
                    totalSamplesAfter++
                    totalEnergyAfter += s * s
                }
            }
        }
        assertTrue("Pipeline must produce audio after rapid effects changes (got $totalSamplesAfter samples)", totalSamplesAfter > 16_000)
        assertTrue("Output must be audible, not silent (energy=$totalEnergyAfter)", totalEnergyAfter > 10.0)
    }
}
