package com.exo.musicplayer.desktop

import com.exo.musicplayer.data.audio.EffectPreset
import com.exo.musicplayer.desktop.audio.Decoder
import com.exo.musicplayer.desktop.data.EffectTrim
import com.exo.musicplayer.desktop.data.use
import com.exo.musicplayer.desktop.ui.DesktopFxState
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A trim with the effects: the piece as the player would play it, in a file of its own. */
class EffectTrimTest {

    private val dir = Files.createTempDirectory("lucense-trim").toFile()

    private fun tone(seconds: Int): File {
        val frames = 44_100 * seconds
        val bytes = ByteArray(frames * 4)
        for (i in 0 until frames) {
            val v = (sin(2 * PI * 440.0 * i / 44_100) * 9_000).toInt()
            for (c in 0..1) { bytes[i * 4 + c * 2] = v.toByte(); bytes[i * 4 + c * 2 + 1] = (v shr 8).toByte() }
        }
        return File(dir, "tone.wav").also {
            AudioSystem.write(AudioInputStream(ByteArrayInputStream(bytes), AudioFormat(44_100f, 16, 2, true, false), frames.toLong()), AudioFileFormat.Type.WAVE, it)
        }
    }

    private fun framesOf(fx: DesktopFxState, file: File, startMs: Long = 0, endMs: Long = 2_000): Long =
        EffectTrim.render(file, startMs, endMs, fx, ByteArrayOutputStream())

    @Test
    fun theEffectsShapeThePiece() {
        val song = tone(3)
        val plain = framesOf(DesktopFxState(speed = 1f), song)
        assertTrue(abs(plain - 88_200) < 2_000, "two seconds stay two: $plain frames")
        val slowed = framesOf(DesktopFxState(speed = 0.5f), song)
        assertTrue(slowed in 172_000..196_000, "at half speed, twice as long - all of it, the end included: $slowed frames")
        val room = framesOf(DesktopFxState(reverbEnabled = true), song)
        assertTrue(abs(room - (88_200 + EffectTrim.TAIL_MS * 441 / 10)) < 2_000, "the reverb rings on past the cut: $room frames")
    }

    @Test
    fun splicingTwoSegmentsWithEffectsProducesCombinedAudioLength() {
        val song = tone(4)
        val out = ByteArrayOutputStream()
        val frames = EffectTrim.render(song, listOf(0L..1_000L, 2_500L..3_500L), DesktopFxState(speed = 1f), out)
        // Two 1s segments with ~15 ms overlap splice -> ~1.985 s (~87,538 frames)
        assertTrue(frames in 85_000L..90_000L, "expected ~87.5k frames for spliced cut-out, got $frames")
    }

    @Test
    fun aPresetNamesThePiece() {
        assertEquals("slowed + reverb", EffectTrim.describe(DesktopFxState().applying(EffectPreset.SLOWED_REVERB)))
        assertEquals("with effects", EffectTrim.describe(DesktopFxState(drive = 0.6f)))
        assertEquals("instrumental", EffectTrim.describe(DesktopFxState(), com.exo.musicplayer.data.audio.StemMixState().instrumental()))
        assertEquals(
            "slowed + reverb + instrumental",
            EffectTrim.describe(
                DesktopFxState().applying(EffectPreset.SLOWED_REVERB),
                com.exo.musicplayer.data.audio.StemMixState().instrumental()
            )
        )
    }

    @Test
    fun effectTrimBakesDspAndAiStemMixIntoRenderedAudio() {
        val song = tone(2)
        // 440 Hz centered tone -> muting vocals via STFT DSP stem splitter strongly attenuates it.
        val instOut = ByteArrayOutputStream()
        val instFrames = EffectTrim.render(
            song, 0L, 1_500L, DesktopFxState(), instOut,
            stemMix = com.exo.musicplayer.data.audio.StemMixState().instrumental()
        )
        assertTrue(instFrames > 60_000L, "Expected rendered DSP stem frames + tail flush, got $instFrames")
        val instBytes = instOut.toByteArray()
        fun readF32(buf: ByteArray, sampleIndex: Int): Float {
            val b = sampleIndex * 4
            val bits = (buf[b].toInt() and 0xFF) or
                ((buf[b + 1].toInt() and 0xFF) shl 8) or
                ((buf[b + 2].toInt() and 0xFF) shl 16) or
                ((buf[b + 3].toInt() and 0xFF) shl 24)
            return Float.fromBits(bits)
        }
        var energy = 0.0
        var count = 0
        var sIdx = 20_000 * 2
        val totalSamples = instBytes.size / 4
        while (sIdx < totalSamples && sIdx < 55_000 * 2) {
            val s = readF32(instBytes, sIdx).toDouble()
            energy += s * s
            count++
            sIdx++
        }
        val instRms = kotlin.math.sqrt(energy / count.coerceAtLeast(1))
        assertTrue(instRms < 0.06, "Expected center 440 Hz tone to be attenuated in instrumental DSP trim, got RMS=$instRms")

        // Cached AI stems: muting vocals should leave pure drums/bass/other signal untouched.
        val makeWav = { name: String, amp: Int ->
            val frames = 44_100
            val bytes = ByteArray(frames * 4)
            for (i in 0 until frames) {
                for (c in 0..1) {
                    bytes[i * 4 + c * 2] = amp.toByte()
                    bytes[i * 4 + c * 2 + 1] = (amp shr 8).toByte()
                }
            }
            File(dir, name).also {
                AudioSystem.write(
                    AudioInputStream(ByteArrayInputStream(bytes), AudioFormat(44_100f, 16, 2, true, false), frames.toLong()),
                    AudioFileFormat.Type.WAVE,
                    it
                )
            }
        }
        val stems = com.exo.musicplayer.desktop.audio.StemFiles(
            trackPath = song.absolutePath,
            vocals = makeWav("ai_v.wav", 10_000),
            drums = makeWav("ai_d.wav", 4_000),
            bass = makeWav("ai_b.wav", 0),
            other = makeWav("ai_o.wav", 0)
        )
        val aiOut = ByteArrayOutputStream()
        EffectTrim.render(
            song, 0L, 500L, DesktopFxState(), aiOut,
            stemMix = com.exo.musicplayer.data.audio.StemMixState().instrumental(),
            aiStems = stems
        )
        val aiBytes = aiOut.toByteArray()
        val sampleAt1000 = readF32(aiBytes, 1000 * 2)
        val expectedDrums = 4_000f / 32_768f
        assertTrue(abs(sampleAt1000 - expectedDrums) < 0.01f, "Expected AI instrumental trim to keep drums ($expectedDrums) and drop vocals, got $sampleAt1000")
    }

    @Test
    fun multiStemFlacTrimAtNonZeroOffsetStaysSampleLockstep() {
        val ffmpeg = File("resources/linux-x64/ffmpeg").takeIf { it.canExecute() }
            ?: File("resources/windows-x64/ffmpeg.exe").takeIf { it.isFile }
        assumeTrue(ffmpeg != null, "needs the bundled ffmpeg")
        val sr = 44_100
        val frames = sr * 2
        val origL = FloatArray(frames) { i -> (0.25 * sin(2 * PI * 440.0 * i / sr) + 0.2 * sin(2 * PI * 1_100.0 * i / sr)).toFloat() }
        fun encodeFlac(name: String, weight: Float): File {
            val wav = File(dir, "$name.wav")
            val flac = File(dir, "$name.flac")
            val bytes = ByteArray(frames * 4)
            for (i in 0 until frames) {
                val v = (origL[i] * weight * 32_767f).toInt().coerceIn(-32_768, 32_767)
                bytes[i * 4] = v.toByte(); bytes[i * 4 + 1] = (v shr 8).toByte()
                bytes[i * 4 + 2] = v.toByte(); bytes[i * 4 + 3] = (v shr 8).toByte()
            }
            AudioSystem.write(AudioInputStream(ByteArrayInputStream(bytes), AudioFormat(sr.toFloat(), 16, 2, true, false), frames.toLong()), AudioFileFormat.Type.WAVE, wav)
            val p = ProcessBuilder(ffmpeg!!.path, "-hide_banner", "-loglevel", "error", "-y", "-i", wav.path, "-c:a", "flac", flac.path).start()
            assertEquals(0, p.waitFor())
            return flac
        }
        val stems = com.exo.musicplayer.desktop.audio.StemFiles(
            trackPath = "mix.flac",
            vocals = encodeFlac("s_v", 0.25f),
            drums = encodeFlac("s_d", 0.25f),
            bass = encodeFlac("s_b", 0.25f),
            other = encodeFlac("s_o", 0.25f)
        )
        val out = ByteArrayOutputStream()
        // Use non-unity gain (1.05x on drums) so MultiStemDecoder is active; start at 750 ms (> 0).
        val mix = com.exo.musicplayer.data.audio.StemMixState(enabled = true, drums = 1.05f, preferAi = true)
        EffectTrim.render(stems.vocals, 750L, 1_500L, DesktopFxState(), out, stemMix = mix, aiStems = stems)
        val raw = out.toByteArray()
        val nFrames = raw.size / 8
        val startSample = (750L * sr / 1000L).toInt()
        var dot = 0.0; var eA = 0.0; var eB = 0.0
        for (i in 0 until minOf(nFrames, frames - startSample)) {
            val b = i * 8
            val bits = (raw[b].toInt() and 0xFF) or
                ((raw[b + 1].toInt() and 0xFF) shl 8) or
                ((raw[b + 2].toInt() and 0xFF) shl 16) or
                ((raw[b + 3].toInt() and 0xFF) shl 24)
            val y = Float.fromBits(bits).toDouble()
            val x = origL[startSample + i].toDouble()
            dot += x * y; eA += x * x; eB += y * y
        }
        val corr = dot / kotlin.math.sqrt((eA * eB).coerceAtLeast(1e-12))
        assertTrue(corr > 0.999, "Expected 0-sample phase drift across 4 FLAC stems at 750ms offset, got corr=$corr")
    }

    @Test
    fun anMp3ComesOutAnMp3WithItsTags() {
        val ffmpeg = File("resources/linux-x64/ffmpeg").takeIf { it.canExecute() }
            ?: File("resources/windows-x64/ffmpeg.exe").takeIf { it.isFile }
        assumeTrue(ffmpeg != null, "needs the bundled ffmpeg (tools/fetch-tools.sh)")
        val wav = tone(3)
        val mp3 = File(dir, "Song.mp3")
        val made = ProcessBuilder(ffmpeg!!.path, "-loglevel", "error", "-y", "-i", wav.path, "-metadata", "artist=Someone", "-c:a", "libmp3lame", "-q:a", "2", mp3.path)
            .redirectErrorStream(true).start()
        assertEquals(0, made.waitFor(), made.inputStream.bufferedReader().readText())

        val fx = DesktopFxState().applying(EffectPreset.SLOWED_REVERB)
        val out = File(dir, "Song (slowed + reverb).mp3")
        val process = ProcessBuilder(listOf(ffmpeg.path) + EffectTrim.ffmpegArgs(mp3, out, "Song (slowed + reverb)")).redirectErrorStream(true).start()
        val log = StringBuilder()
        val reader = Thread { log.append(process.inputStream.bufferedReader().readText()) }.apply { start() }
        process.outputStream.buffered().use { EffectTrim.render(mp3, 500, 2_500, fx, it) }
        assertEquals(0, process.waitFor(), log.toString())
        reader.join()

        val decoded = Decoder.open(out).use { d -> var n = 0L; while (true) n += (d.read(4096) ?: break).size / 2; n }
        // Two seconds and the reverb's tail, both at 0.82x speed.
        val expected = (2_000 + EffectTrim.TAIL_MS) / 0.82 * 44.1
        assertTrue(abs(decoded - expected) < 0.08 * expected, "decoded $decoded frames, expected about ${expected.toLong()}")
        val tags = ProcessBuilder(ffmpeg.path, "-hide_banner", "-i", out.path).redirectErrorStream(true).start().inputStream.bufferedReader().readText()
        assertTrue(tags.contains("Someone"), "the artist came across: $tags")
        assertTrue(tags.contains("Song (slowed + reverb)"), "and the new title")
    }

    @Test
    fun effectChainUsePreservesActiveStemMixAndExternalFlag() {
        val chain = com.exo.musicplayer.desktop.audio.EffectChain(44_100)
        val stems = com.exo.musicplayer.data.audio.StemMixState(
            enabled = true,
            vocals = 0f,
            drums = 1.1f,
            muted = setOf(com.exo.musicplayer.data.audio.StemKind.VOCALS),
            preferAi = true
        )
        chain.stemMix = stems
        chain.externalStemsActive = true

        // Applying another effect (speed/reverb/EQ) must NOT reset stem settings.
        chain.use(DesktopFxState(speed = 0.85f, reverbEnabled = true, eqEnabled = true))

        assertEquals(0.85f, chain.speed)
        assertTrue(chain.reverb.enabled)
        assertTrue(chain.equalizer.enabled)
        assertEquals(stems, chain.stemMix)
        assertTrue(chain.externalStemsActive)
    }

    @Test
    fun fxCodecRoundTripsEffectsWithStemMixAndLegacyStrings() {
        val fx = DesktopFxState(
            speed = 1.15f,
            pitchSemitones = -2f,
            reverbEnabled = true,
            reverbMix = 0.35f,
            reverbDecay = 0.7f,
            eqEnabled = true,
            drive = 0.25f,
            lofi = 0.1f,
            tremolo = 0.2f,
            rotate = 0.3f,
            echo = 0.4f
        )
        val stems = com.exo.musicplayer.data.audio.StemMixState(
            enabled = true,
            vocals = 0.2f,
            drums = 1.3f,
            bass = 0.9f,
            other = 1.0f,
            muted = setOf(com.exo.musicplayer.data.audio.StemKind.VOCALS, com.exo.musicplayer.data.audio.StemKind.OTHER),
            solo = com.exo.musicplayer.data.audio.StemKind.DRUMS,
            preferAi = false
        )
        val encoded = com.exo.musicplayer.desktop.data.encodeFxWithStems(fx, stems)
        val decoded = com.exo.musicplayer.desktop.data.decodeFxWithStems(encoded)
        assertTrue(decoded != null)
        assertEquals(fx, decoded.first)
        assertEquals(stems, decoded.second)

        // Legacy 2-part encoding stays backwards-compatible.
        val legacy = com.exo.musicplayer.desktop.data.encodeFx(fx)
        val legacyDecoded = com.exo.musicplayer.desktop.data.decodeFxWithStems(legacy)
        assertTrue(legacyDecoded != null)
        assertEquals(fx, legacyDecoded.first)
        assertEquals(null, legacyDecoded.second)
    }

    @Test
    fun sixStemTrimBakesGuitarAndPianoLevelsInLockstep() {
        val dir = Files.createTempDirectory("lucense-6stem-trim").toFile()
        try {
            val rate = 44_100
            val frames = rate // 1s
            fun writeToneWav(name: String, hz: Double): File {
                val f = File(dir, name)
                val l = FloatArray(frames) { i -> (kotlin.math.sin(2.0 * kotlin.math.PI * hz * i / rate) * 0.25).toFloat() }
                com.exo.musicplayer.data.audio.StemWavIo.writeStereoWav16(f, l, l, rate)
                return f
            }
            val orig = writeToneWav("orig.wav", 100.0)
            val stems = com.exo.musicplayer.desktop.audio.StemFiles(
                trackPath = orig.absolutePath,
                vocals = writeToneWav("vocals.wav", 200.0),
                drums = writeToneWav("drums.wav", 100.0),
                bass = writeToneWav("bass.wav", 60.0),
                other = writeToneWav("other.wav", 300.0),
                guitar = writeToneWav("guitar.wav", 440.0),
                piano = writeToneWav("piano.wav", 660.0)
            )
            // Trim soloing Guitar at 0.8x gain (Piano muted, all other stems muted).
            val mix = com.exo.musicplayer.data.audio.StemMixState(
                enabled = true,
                guitar = 0.8f,
                piano = 1.0f,
                solo = com.exo.musicplayer.data.audio.StemKind.GUITAR
            )
            val baos = ByteArrayOutputStream()
            val written = EffectTrim.render(
                file = orig,
                startMs = 0L,
                endMs = 1_000L,
                fx = DesktopFxState(),
                out = baos,
                stemMix = mix,
                aiStems = stems
            )
            assertTrue(written > 40_000L, "Expected ~44100 rendered frames, got $written")
            val raw = baos.toByteArray()
            val floats = FloatArray(raw.size / 4)
            java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
            var dot440 = 0.0; var dot660 = 0.0; var eOut = 0.0; var eRef = 0.0
            val n = minOf(frames, floats.size / 2)
            for (i in 0 until n) {
                val y = floats[i * 2].toDouble()
                val r440 = kotlin.math.sin(2.0 * kotlin.math.PI * 440.0 * i / rate) * 0.25 * 0.8
                val r660 = kotlin.math.sin(2.0 * kotlin.math.PI * 660.0 * i / rate) * 0.25
                dot440 += y * r440
                dot660 += y * r660
                eOut += y * y
                eRef += r440 * r440
            }
            val corr440 = dot440 / kotlin.math.sqrt(eOut * eRef + 1e-12)
            val rmsRatio = kotlin.math.sqrt(eOut / (eRef + 1e-12))
            val corr660 = kotlin.math.abs(dot660 / kotlin.math.sqrt(eOut * eRef + 1e-12))
            assertTrue(corr440 > 0.99, "Expected guitar trim corr > 0.99, got $corr440")
            assertTrue(rmsRatio in 0.97..1.03, "Expected guitar trim gain 0.8x (rmsRatio ~1.0), got $rmsRatio")
            assertTrue(corr660 < 0.05, "Expected zero piano bleed, got $corr660")
        } finally {
            dir.deleteRecursively()
        }
    }
}
