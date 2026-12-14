package com.exo.musicplayer.playback

import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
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

    @Test
    fun selectingNightcoreMidPlaybackWithFullDeckChainKeepsDrainingAndPlayingCleanly() {
        val sampleRate = 48_000
        MusicSpeedPitchProcessor.warmUp()
        val speedPitch = MusicSpeedPitchProcessor()
        val tone = ToneProcessor()
        val noopSink = object : TeeAudioProcessor.AudioBufferSink {
            override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) = Unit
            override fun handleBuffer(buffer: ByteBuffer) = Unit
        }
        val chain = MusicAudioProcessorChain(
            speedPitch = speedPitch,
            tone = tone,
            tees = listOf(TeeAudioProcessor(noopSink), TeeAudioProcessor(noopSink))
        )
        val pipeline = AudioProcessingPipeline(ImmutableList.copyOf(chain.audioProcessors))
        val outFmt = pipeline.configure(AudioFormat(sampleRate, 2, C.ENCODING_PCM_16BIT))
        assertEquals(C.ENCODING_PCM_16BIT, outFmt.encoding)
        pipeline.flush()

        fun pump(blocks: Int, chunkFrames: Int): Pair<Int, Double> {
            var samples = 0
            var energy = 0.0
            repeat(blocks) {
                pipeline.queueInput(pcm16Sine(sampleRate, 2, chunkFrames, 440.0))
                while (true) {
                    val out = pipeline.output
                    if (!out.hasRemaining()) break
                    out.order(ByteOrder.nativeOrder())
                    while (out.remaining() >= 2) {
                        val s = out.short / 32_768.0
                        samples++
                        energy += s * s
                    }
                }
            }
            return samples to energy
        }

        fun applyDefaultAudioSinkSpeedTransition(speed: Float) {
            // Mirrors DefaultAudioSink.handleBuffer -> drainToEndOfStream -> applyPlaybackParameters -> flush
            pipeline.queueEndOfStream()
            var safety = 0
            while (!pipeline.isEnded && safety < 100) {
                val tail = pipeline.output
                if (tail.hasRemaining()) tail.position(tail.limit())
                safety++
            }
            assertTrue("Full 4-processor pipeline must reach EOS cleanly during speed transition", pipeline.isEnded)
            chain.applyPlaybackParameters(PlaybackParameters(speed, 1f))
            pipeline.flush()
        }

        // 1. Normal playback
        val (normalSamples, _) = pump(10, 1024)
        assertTrue(normalSamples > 10_000)

        // 2. Select Nightcore mid-song (pitch updated immediately; speed synced cleanly at checkpoint)
        val nightcore = FxPreset.NIGHTCORE.state
        speedPitch.setPitch(nightcore.pitchRatio)
        // Media duration must still use 1.0x until DefaultAudioSink snapshots its checkpoint!
        assertEquals(150_000_000L, chain.getMediaDuration(150_000_000L))
        applyDefaultAudioSinkSpeedTransition(nightcore.speed)
        assertEquals((1_000_000L * nightcore.speed).toLong(), chain.getMediaDuration(1_000_000L))

        val (ncSamples, ncEnergy) = pump(20, 1024)
        assertTrue("Nightcore must produce continuous audio (got $ncSamples samples)", ncSamples > 25_000)
        assertTrue("Nightcore output must be audible (energy=$ncEnergy)", ncEnergy > 5.0)

        // 3. Also test tiny buffers (e.g. 24 frames) and Slowed -> Nightcore -> Normal transitions
        val (tinySamples, _) = pump(12, 24)
        assertTrue("Tiny buffers in Nightcore must still drain cleanly", tinySamples > 0)

        val slowed = FxPreset.SLOWED.state
        speedPitch.setPitch(slowed.pitchRatio)
        applyDefaultAudioSinkSpeedTransition(slowed.speed)
        pump(10, 1024)

        speedPitch.setPitch(nightcore.pitchRatio)
        applyDefaultAudioSinkSpeedTransition(nightcore.speed)
        val (ncAfterSlowed, ncEnergy2) = pump(20, 1024)
        assertTrue("Nightcore after Slowed must keep playing (got $ncAfterSlowed)", ncAfterSlowed > 25_000)
        assertTrue("Nightcore after Slowed must be audible (energy=$ncEnergy2)", ncEnergy2 > 5.0)
    }

    /**
     * Exact regression test for the Samsung S24 Ultra AAC Nightcore freeze:
     * DefaultAudioSink prepends an upstream processor (TrimmingAudioProcessor on AAC/MP3
     * files with encoderDelay/encoderPadding) BEFORE MusicSpeedPitchProcessor. During
     * drainToEndOfStream(), AudioProcessingPipeline calls downstream queueEndOfStream()
     * on EVERY processData() pass once processor[0].isEnded() is true. Previously,
     * Nightcore (the only preset where WSOLA is bypassed) re-emitted resampler flush
     * frames on every repeated queueEndOfStream(), deadlocking drainToEndOfStream() forever.
     */
    @Test
    fun nightcoreDrainsCleanlyWhenPrecededByUpstreamProcessorLikeTrimmingAudioProcessor() {
        val sampleRate = 44_100
        MusicSpeedPitchProcessor.warmUp()
        val upstreamPassthrough = object : androidx.media3.common.audio.BaseAudioProcessor() {
            override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat = inputAudioFormat
            override fun queueInput(inputBuffer: ByteBuffer) {
                val n = inputBuffer.remaining()
                if (n == 0) return
                replaceOutputBuffer(n).put(inputBuffer).flip()
            }
        }
        val speedPitch = MusicSpeedPitchProcessor()
        val tone = ToneProcessor()
        val noopSink = object : TeeAudioProcessor.AudioBufferSink {
            override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) = Unit
            override fun handleBuffer(buffer: ByteBuffer) = Unit
        }
        val chain = MusicAudioProcessorChain(
            speedPitch = speedPitch,
            tone = tone,
            tees = listOf(TeeAudioProcessor(noopSink), TeeAudioProcessor(noopSink))
        )
        // Mirrors DefaultAudioSink's real pipeline: [TrimmingAudioProcessor, speedPitch, tone, tee1, tee2]
        val pipeline = AudioProcessingPipeline(
            ImmutableList.builder<androidx.media3.common.audio.AudioProcessor>()
                .add(upstreamPassthrough)
                .add(*chain.audioProcessors)
                .build()
        )
        pipeline.configure(AudioFormat(sampleRate, 2, C.ENCODING_PCM_16BIT))
        pipeline.flush()

        fun pump(blocks: Int): Pair<Int, Double> {
            var samples = 0
            var energy = 0.0
            repeat(blocks) {
                pipeline.queueInput(pcm16Sine(sampleRate, 2, 1024, 440.0))
                while (true) {
                    val out = pipeline.output
                    if (!out.hasRemaining()) break
                    out.order(ByteOrder.nativeOrder())
                    while (out.remaining() >= 2) {
                        val s = out.short / 32_768.0
                        samples++
                        energy += s * s
                    }
                }
            }
            return samples to energy
        }

        // Exact mirror of DefaultAudioSink.drainToEndOfStream() with partial AudioTrack writes!
        fun drainExactlyLikeDefaultAudioSink(maxBytesPerWrite: Int) {
            var calls = 0
            while (calls < 50) {
                calls++
                pipeline.queueEndOfStream()
                while (!pipeline.isEnded) {
                    val out = pipeline.output
                    if (!out.hasRemaining()) break
                    val take = minOf(out.remaining(), maxBytesPerWrite)
                    out.position(out.position() + take)
                    if (out.hasRemaining()) break
                }
                if (pipeline.isEnded) return
            }
            throw AssertionError("DefaultAudioSink.drainToEndOfStream() deadlocked after $calls iterations!")
        }

        // 1. Normal playback
        assertTrue(pump(10).first > 10_000)

        // 2. Switch to Nightcore (including already-active Nightcore params before drain, as in v1.60.2)
        val nightcore = FxPreset.NIGHTCORE.state
        speedPitch.setParameters(nightcore.speed, nightcore.pitchRatio)
        pump(7)
        drainExactlyLikeDefaultAudioSink(maxBytesPerWrite = 512)
        chain.applyPlaybackParameters(PlaybackParameters(nightcore.speed, 1f))
        pipeline.flush()

        val (samplesAfterDrain, energyAfterDrain) = pump(20)
        assertTrue("Nightcore must keep decoding/playing after drain (got $samplesAfterDrain)", samplesAfterDrain > 25_000)
        assertTrue("Nightcore must output audible audio (energy=$energyAfterDrain)", energyAfterDrain > 5.0)

        // 3. Cycle through Sped up -> Slowed+reverb -> Nightcore again with partial writes
        for (preset in listOf(FxPreset.SPED_UP, FxPreset.SLOWED_REVERB, FxPreset.NIGHTCORE, FxPreset.NORMAL)) {
            val st = preset.state
            speedPitch.setPitch(st.pitchRatio)
            drainExactlyLikeDefaultAudioSink(maxBytesPerWrite = 256)
            chain.applyPlaybackParameters(PlaybackParameters(st.speed, 1f))
            pipeline.flush()
            val (s, e) = pump(12)
            assertTrue("${preset.label} must produce audio after drain (got $s)", s > 10_000)
            assertTrue("${preset.label} must be audible (energy=$e)", e > 2.0)
        }
    }
}
