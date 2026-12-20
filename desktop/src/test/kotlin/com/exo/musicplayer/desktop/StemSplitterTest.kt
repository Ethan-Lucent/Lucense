package com.exo.musicplayer.desktop

import com.exo.musicplayer.desktop.audio.AiStemSeparator
import com.exo.musicplayer.desktop.audio.DspStemSplitter
import com.exo.musicplayer.desktop.audio.MultiStemDecoder
import com.exo.musicplayer.desktop.audio.StemFiles
import com.exo.musicplayer.desktop.audio.StemKind
import com.exo.musicplayer.desktop.audio.StemMixState
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StemSplitterTest {

    private val rate = 44_100

    private fun rms(samples: FloatArray, startFrame: Int = 2_000): Double {
        var sum = 0.0
        var count = 0
        var i = startFrame * 2
        while (i < samples.size) {
            sum += samples[i] * samples[i]
            count++
            i++
        }
        return if (count == 0) 0.0 else sqrt(sum / count)
    }

    private fun writeWav(file: File, frames: Int, sampleAt: (Int) -> Pair<Short, Short>) {
        val dataSize = frames * 4
        val buf = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataSize)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1)
        buf.putShort(2)
        buf.putInt(rate)
        buf.putInt(rate * 4)
        buf.putShort(4)
        buf.putShort(16)
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataSize)
        for (i in 0 until frames) {
            val (l, r) = sampleAt(i)
            buf.putShort(l)
            buf.putShort(r)
        }
        file.writeBytes(buf.array())
    }

    @Test
    fun dspSplitterIsExactIdentityWhenAllStemsAtUnity() {
        val splitter = DspStemSplitter(rate)
        val input = FloatArray(4096) { i ->
            val t = (i / 2).toDouble() / rate
            val sign = if (i % 2 == 0) 1.0 else -0.7
            (sin(2 * PI * 100.0 * t) * 0.3 + sin(2 * PI * 1000.0 * t) * 0.4 * sign).toFloat()
        }
        val expected = input.copyOf()
        splitter.process(input, StemMixState(enabled = true))
        assertContentEquals(expected, input)
    }

    @Test
    fun dspSplitterMutingVocalsAttenuatesCenterMidbandAndPreservesStereoSide() {
        val frames = 10_000
        val center = FloatArray(frames * 2) { i ->
            val s = sin(2 * PI * 1_000.0 * (i / 2) / rate) * 0.5
            s.toFloat()
        }
        val side = FloatArray(frames * 2) { i ->
            val s = sin(2 * PI * 1_000.0 * (i / 2) / rate) * 0.5
            (if (i % 2 == 0) s else -s).toFloat()
        }
        val expectedCenterRms = rms(center)
        val expectedSideRms = rms(side)

        val splitter = DspStemSplitter(rate)
        val mix = StemMixState().instrumental()
        splitter.process(center, mix)
        splitter.reset()
        splitter.process(side, mix)

        val afterCenterRms = rms(center)
        val afterSideRms = rms(side)
        assertTrue(afterCenterRms < expectedCenterRms * 0.2, "Center 1 kHz vocal should be strongly attenuated ($afterCenterRms vs $expectedCenterRms)")
        assertTrue(afterSideRms > expectedSideRms * 0.95, "Stereo side 1 kHz should be preserved ($afterSideRms vs $expectedSideRms)")
    }

    @Test
    fun dspSplitterSoloBassIsolatesLowFrequencyAndAttenuatesHighFrequency() {
        val frames = 10_000
        val low = FloatArray(frames * 2) { i ->
            (sin(2 * PI * 70.0 * (i / 2) / rate) * 0.5).toFloat()
        }
        val high = FloatArray(frames * 2) { i ->
            (sin(2 * PI * 2_000.0 * (i / 2) / rate) * 0.5).toFloat()
        }
        val lowBefore = rms(low)
        val highBefore = rms(high)

        val splitter = DspStemSplitter(rate)
        val mix = StemMixState().bassOnly()
        splitter.process(low, mix)
        splitter.reset()
        splitter.process(high, mix)

        assertTrue(rms(low) > lowBefore * 0.85, "70 Hz bass should pass through bass solo")
        assertTrue(rms(high) < highBefore * 0.05, "2 kHz tone should be strongly attenuated in bass solo")
    }

    @Test
    fun stemMixStateMuteSoloAndPresets() {
        val off = StemMixState(enabled = false, vocals = 0f, muted = setOf(StemKind.BASS))
        assertEquals(1f, off.effectiveGain(StemKind.VOCALS))
        assertEquals(1f, off.effectiveGain(StemKind.BASS))
        assertTrue(off.isUnity)

        val on = StemMixState(enabled = true)
            .withGain(StemKind.VOCALS, 2.0f)
            .withGain(StemKind.DRUMS, -0.5f)
        assertEquals(1.5f, on.vocals)
        assertEquals(0f, on.drums)
        assertFalse(on.isUnity)

        val muted = on.toggleMute(StemKind.VOCALS)
        assertEquals(0f, muted.effectiveGain(StemKind.VOCALS))
        assertEquals(1.5f, muted.toggleMute(StemKind.VOCALS).effectiveGain(StemKind.VOCALS))

        val soloBass = StemMixState(enabled = true).bassOnly()
        assertEquals(1f, soloBass.effectiveGain(StemKind.BASS))
        assertEquals(0f, soloBass.effectiveGain(StemKind.VOCALS))
        assertEquals(0f, soloBass.effectiveGain(StemKind.DRUMS))
        assertEquals(0f, soloBass.effectiveGain(StemKind.OTHER))

        val instrumental = StemMixState().instrumental()
        assertEquals(0f, instrumental.effectiveGain(StemKind.VOCALS))
        assertEquals(1f, instrumental.effectiveGain(StemKind.DRUMS))

        val noDrums = StemMixState().noDrums()
        assertEquals(0f, noDrums.effectiveGain(StemKind.DRUMS))
        assertEquals(1f, noDrums.effectiveGain(StemKind.OTHER))

        val vocalsOnly = StemMixState().vocalsOnly()
        assertEquals(1f, vocalsOnly.effectiveGain(StemKind.VOCALS))
        assertEquals(0f, vocalsOnly.effectiveGain(StemKind.BASS))

        assertTrue(vocalsOnly.resetLevels().isUnity)
    }

    @Test
    fun multiStemDecoderMixesFourStemsInLockstepAndAppliesLiveGains() {
        val dir = Files.createTempDirectory("lucense-multistem").toFile()
        try {
            val frames = 1024
            val vFile = File(dir, "vocals.wav").also { writeWav(it, frames) { 1000.toShort() to 1000.toShort() } }
            val dFile = File(dir, "drums.wav").also { writeWav(it, frames) { 2000.toShort() to 2000.toShort() } }
            val bFile = File(dir, "bass.wav").also { writeWav(it, frames) { 4000.toShort() to 4000.toShort() } }
            val oFile = File(dir, "other.wav").also { writeWav(it, frames) { 8000.toShort() to 8000.toShort() } }
            val stems = StemFiles("track.wav", vFile, dFile, bFile, oFile)
            assertTrue(stems.allExist)

            var mix = StemMixState(enabled = true)
            MultiStemDecoder(stems, 0L, rate) { mix }.use { decoder ->
                val all = decoder.read(128)!!
                val expectedAll = (1000 + 2000 + 4000 + 8000) / 32768f
                assertEquals(expectedAll, all[0], 1e-4f)
                assertEquals(128L, decoder.positionFrames)

                mix = mix.instrumental()
                val inst = decoder.read(128)!!
                val expectedInst = (2000 + 4000 + 8000) / 32768f
                assertEquals(expectedInst, inst[0], 1e-4f)
                assertEquals(256L, decoder.positionFrames)

                mix = mix.vocalsOnly()
                val vox = decoder.read(128)!!
                assertEquals(1000 / 32768f, vox[0], 1e-4f)
                assertEquals(384L, decoder.positionFrames)

                val skipped = decoder.skip(200)
                assertEquals(200L, skipped)
                assertEquals(584L, decoder.positionFrames)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aiSeparatorParsesProgressAndManagesStemCache() {
        assertEquals(0.42f, AiStemSeparator.parseProgressPercent("  42%|████      | 12.0/28.5")!!, 1e-4f)
        assertEquals(1.0f, AiStemSeparator.parseProgressPercent("100% complete")!!, 1e-4f)
        assertEquals(0.0f, AiStemSeparator.parseProgressPercent("0 %")!!, 1e-4f)
        assertNull(AiStemSeparator.parseProgressPercent("No progress yet"))
        assertNull(AiStemSeparator.parseProgressPercent("145% invalid"))

        val root = Files.createTempDirectory("lucense-ai-sep").toFile()
        try {
            val stemsRoot = File(root, "stems")
            val runtimeRoot = File(root, "runtime")
            val track = File(root, "song.wav").also { writeWav(it, 100) { 100.toShort() to 100.toShort() } }

            val sep = AiStemSeparator(stemsRoot, runtimeRoot)
            assertNull(sep.cachedStems(track))

            val keyDir = File(stemsRoot, sep.trackKey(track)).apply { mkdirs() }
            listOf("vocals.wav", "drums.wav", "bass.wav", "other.wav").forEach { name ->
                writeWav(File(keyDir, name), 64) { 10.toShort() to 10.toShort() }
            }
            val cached = sep.cachedStems(track)
            assertNotNull(cached)
            assertTrue(cached.allExist)
            assertTrue(sep.cacheSizeBytes() > 0L)

            val removed = sep.clearCache()
            assertTrue(removed > 0L)
            assertEquals(0L, sep.cacheSizeBytes())
            assertNull(sep.cachedStems(track))
        } finally {
            root.deleteRecursively()
        }
    }
}
