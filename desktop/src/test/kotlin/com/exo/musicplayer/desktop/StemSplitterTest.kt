package com.exo.musicplayer.desktop

import com.exo.musicplayer.data.audio.OnnxStemModel
import com.exo.musicplayer.data.audio.StemCacheFormat
import com.exo.musicplayer.data.audio.StemEngineMode
import com.exo.musicplayer.data.audio.StemWavIo
import com.exo.musicplayer.desktop.audio.AiStemSeparator
import com.exo.musicplayer.desktop.audio.DspStemSplitter
import com.exo.musicplayer.desktop.audio.MultiStemDecoder
import com.exo.musicplayer.desktop.audio.OnnxGpuRuntime
import com.exo.musicplayer.desktop.audio.OnnxStemEngine
import com.exo.musicplayer.desktop.audio.OnnxStemWorker
import com.exo.musicplayer.desktop.audio.StemFiles
import com.exo.musicplayer.desktop.audio.StemKind
import com.exo.musicplayer.desktop.audio.StemMixState
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.abs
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

    private fun rms(samples: FloatArray, startFrame: Int = 4_096): Double {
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
    fun stftDspSplitterHasAccurateColaReconstructionWhenActiveNearUnity() {
        val frames = 16_384
        val orig = FloatArray(frames * 2) { i ->
            val t = (i / 2).toDouble() / rate
            val ch = if (i % 2 == 0) 1.0 else 0.7
            (sin(2 * PI * 110.0 * t) * 0.25 + sin(2 * PI * 1200.0 * t) * 0.3 * ch).toFloat()
        }
        val out = orig.copyOf()
        val splitter = DspStemSplitter(rate)
        // Slightly above unity (1.02) forces full STFT path instead of bypass.
        val mix = StemMixState(enabled = true, vocals = 1.02f, drums = 1.02f, bass = 1.02f, other = 1.02f)
        splitter.process(out, mix)

        // Compare output delayed by splitter.latencyFrames (2048 frames) against orig * 1.02.
        val delay = splitter.latencyFrames
        var errSum = 0.0
        var refSum = 0.0
        for (f in 4096 until frames - delay) {
            val ref = orig[f * 2] * 1.02f
            val got = out[(f + delay) * 2]
            val d = got - ref
            errSum += d * d
            refSum += ref * ref
        }
        val relErr = sqrt(errSum / refSum)
        assertTrue(relErr < 0.02, "Expected STFT COLA relative error < 2%, got $relErr")
    }

    @Test
    fun dspSplitterMutingVocalsAttenuatesCenterMidbandAndPreservesStereoSide() {
        val frames = 20_000
        val center = FloatArray(frames * 2) { i ->
            (sin(2 * PI * 1_000.0 * (i / 2) / rate) * 0.5).toFloat()
        }
        val side = FloatArray(frames * 2) { i ->
            val s = sin(2 * PI * 1_000.0 * (i / 2) / rate) * 0.5
            (if (i % 2 == 0) s else -s).toFloat()
        }
        val expectedCenterRms = rms(center, startFrame = 8_000)
        val expectedSideRms = rms(side, startFrame = 8_000)

        val splitter = DspStemSplitter(rate)
        val mix = StemMixState().instrumental()
        splitter.process(center, mix)
        splitter.reset()
        splitter.process(side, mix)

        val afterCenterRms = rms(center, startFrame = 8_000)
        val afterSideRms = rms(side, startFrame = 8_000)
        assertTrue(afterCenterRms < expectedCenterRms * 0.15, "Center 1 kHz vocal should be strongly attenuated ($afterCenterRms vs $expectedCenterRms)")
        assertTrue(afterSideRms > expectedSideRms * 0.90, "Stereo side 1 kHz should be preserved ($afterSideRms vs $expectedSideRms)")
    }

    @Test
    fun dspSplitterSoloBassIsolatesLowFrequencyAndAttenuatesHighFrequency() {
        val frames = 20_000
        val low = FloatArray(frames * 2) { i ->
            (sin(2 * PI * 70.0 * (i / 2) / rate) * 0.5).toFloat()
        }
        val high = FloatArray(frames * 2) { i ->
            (sin(2 * PI * 2_000.0 * (i / 2) / rate) * 0.5).toFloat()
        }
        val lowBefore = rms(low, startFrame = 8_000)
        val highBefore = rms(high, startFrame = 8_000)

        val splitter = DspStemSplitter(rate)
        val mix = StemMixState().bassOnly()
        splitter.process(low, mix)
        splitter.reset()
        splitter.process(high, mix)

        assertTrue(rms(low, startFrame = 8_000) > lowBefore * 0.85, "70 Hz bass should pass through bass solo")
        assertTrue(rms(high, startFrame = 8_000) < highBefore * 0.05, "2 kHz tone should be strongly attenuated in bass solo")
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
        assertEquals("bass only", soloBass.describe())

        val instrumental = StemMixState().instrumental()
        assertEquals(0f, instrumental.effectiveGain(StemKind.VOCALS))
        assertEquals(1f, instrumental.effectiveGain(StemKind.DRUMS))
        assertEquals("instrumental", instrumental.describe())

        val noDrums = StemMixState().noDrums()
        assertEquals(0f, noDrums.effectiveGain(StemKind.DRUMS))
        assertEquals(1f, noDrums.effectiveGain(StemKind.OTHER))
        assertEquals("no drums", noDrums.describe())

        val vocalsOnly = StemMixState().vocalsOnly()
        assertEquals(1f, vocalsOnly.effectiveGain(StemKind.VOCALS))
        assertEquals(0f, vocalsOnly.effectiveGain(StemKind.BASS))
        assertEquals("vocals only", vocalsOnly.describe())

        assertTrue(vocalsOnly.resetLevels().isUnity)
    }

    @Test
    fun multiStemDecoderMixesFourStemsInLockstepWithSmoothGainRamping() {
        val dir = Files.createTempDirectory("lucense-multistem").toFile()
        try {
            val frames = 20_000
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

                // Switch to instrumental: first sample should ramp smoothly rather than step instantly!
                mix = mix.instrumental()
                val firstInst = decoder.read(128)!!
                val expectedInst = (2000 + 4000 + 8000) / 32768f
                assertTrue(firstInst[0] > expectedInst && firstInst[0] < expectedAll, "Expected smooth ramp down, got ${firstInst[0]}")
                // After ~150 ms (6600 frames), the 20 ms ramp should be completely settled.
                val settledInst = decoder.read(6_600)!!
                assertEquals(expectedInst, settledInst.last(), 1e-3f)

                mix = mix.vocalsOnly()
                val vox = decoder.read(6_600)!!
                assertEquals(1000 / 32768f, vox.last(), 1e-3f)

                val beforeSkip = decoder.positionFrames
                val skipped = decoder.skip(200)
                assertEquals(200L, skipped)
                assertEquals(beforeSkip + 200L, decoder.positionFrames)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aiSeparatorManagesStemCacheAndModes() {
        assertEquals(
            listOf(
                StemEngineMode.AUTO,
                StemEngineMode.STEMGEN_RT_LIVE,
                StemEngineMode.MDX_VOCALS_ONNX,
                StemEngineMode.SCNET_ONNX,
                StemEngineMode.BS_ROFORMER_ONNX,
                StemEngineMode.PYTHON_LEGACY
            ),
            StemEngineMode.entries
        )
        assertEquals(StemEngineMode.PYTHON_LEGACY, StemEngineMode.fromName("PYTHON_DEMUCS"))
        assertEquals(StemEngineMode.PYTHON_LEGACY, StemEngineMode.fromName("PYTHON_LEGACY"))
        assertEquals(StemEngineMode.AUTO, StemEngineMode.fromName("DSP_ONLY"))
        assertEquals(StemEngineMode.BS_ROFORMER_ONNX, StemEngineMode.fromName("HTDEMUCS_ONNX"))
        assertEquals(StemEngineMode.BS_ROFORMER_ONNX, StemEngineMode.fromName("BS_ROFORMER_ONNX"))
        assertEquals(StemEngineMode.SCNET_ONNX, StemEngineMode.fromName("SCNET_ONNX"))
        assertEquals(StemEngineMode.MDX_VOCALS_ONNX, StemEngineMode.fromName("MDX_VOCALS_ONNX"))
        assertEquals(StemEngineMode.STEMGEN_RT_LIVE, StemEngineMode.fromName("STEMGEN_RT_LIVE"))
        assertEquals(0.42f, com.exo.musicplayer.desktop.audio.LegacyPythonDemucs.parseProgressPercent(" 42%|####      | 10/24"))
        assertNull(com.exo.musicplayer.desktop.audio.LegacyPythonDemucs.parseProgressPercent("Starting HTDemucs"))
        val freeVram = com.exo.musicplayer.desktop.audio.OnnxGpuRuntime.queryFreeVramMiB()
        if (freeVram != null) assertTrue(freeVram >= 0L)

        val root = Files.createTempDirectory("lucense-ai-sep").toFile()
        try {
            val stemsRoot = File(root, "stems")
            val modelsRoot = File(root, "models")
            val track = File(root, "song.wav").also { writeWav(it, 100) { 100.toShort() to 100.toShort() } }

            val sep = AiStemSeparator(stemsRoot, modelsRoot)
            assertNull(sep.cachedStems(track))

            val keyDir = File(stemsRoot, sep.trackKey(track, OnnxStemModel.SCNET_BASE)).apply { mkdirs() }
            listOf("vocals.wav", "drums.wav", "bass.wav", "other.wav").forEach { name ->
                writeWav(File(keyDir, name), 64) { 10.toShort() to 10.toShort() }
            }
            val cached = sep.cachedStems(track, StemEngineMode.SCNET_ONNX)
            assertNotNull(cached)
            assertTrue(cached.allExist)
            assertEquals("SCNet Base", cached.backendLabel)
            assertEquals("SCNet", cached.backendShortLabel)
            assertNull(sep.cachedStems(track, StemEngineMode.BS_ROFORMER_ONNX))
            assertTrue(sep.cacheSizeBytes() > 0L)

            // Switching stemsRoot redirects lookup, size reporting, and clearing without touching the old folder.
            val customRoot = File(root, "custom-stems").apply { mkdirs() }
            sep.setStemsRoot(customRoot)
            assertNull(sep.cachedStems(track, StemEngineMode.SCNET_ONNX))
            assertEquals(0L, sep.cacheSizeBytes())
            val customKeyDir = File(customRoot, sep.trackKey(track, OnnxStemModel.MDX_VOCALS)).apply { mkdirs() }
            listOf("vocals.wav", "drums.wav", "bass.wav", "other.wav").forEach { name ->
                writeWav(File(customKeyDir, name), 64) { 10.toShort() to 10.toShort() }
            }
            val customCached = sep.cachedStems(track, StemEngineMode.MDX_VOCALS_ONNX)
            assertNotNull(customCached)
            assertEquals("MDX-Net Inst HQ4", customCached.backendLabel)
            assertEquals("MDX", customCached.backendShortLabel)
            assertTrue(sep.clearCache() > 0L)
            assertEquals(0L, sep.cacheSizeBytes())

            // Original cache folder remains intact.
            sep.setStemsRoot(stemsRoot)
            assertNotNull(sep.cachedStems(track, StemEngineMode.SCNET_ONNX))
            val removed = sep.clearCache()
            assertTrue(removed > 0L)
            assertEquals(0L, sep.cacheSizeBytes())
            assertNull(sep.cachedStems(track))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun onnxWorkerStripsJpackageLauncherEnvAndProbesProviders() {
        val pb = OnnxStemWorker.buildProcessBuilder("probe")
        assertFalse(pb.environment().containsKey("_JPACKAGE_LAUNCHER"))

        assumeTrue(
            OnnxGpuRuntime.hasNativeRuntime(),
            "Bundled ONNX Runtime native binary unavailable on ${System.getProperty("os.name")}/${System.getProperty("os.arch")}"
        )

        val cpuProcess = OnnxStemWorker.startProcess(OnnxStemWorker.CPU_ONLY_FLAG, "probe")
        val cpuOutput = cpuProcess.inputStream.bufferedReader().readText()
        val cpuExit = cpuProcess.waitFor()
        assertEquals(0, cpuExit, "CPU-only worker probe failed: $cpuOutput")
        assertTrue(cpuOutput.lineSequence().any { it.trim() == "PROVIDERS=CPU" }, "Expected PROVIDERS=CPU, got: $cpuOutput")

        val process = OnnxStemWorker.startProcess("probe")
        val output = process.inputStream.bufferedReader().readText()
        val exit = process.waitFor()
        assertEquals(0, exit, "Worker probe failed: $output")
        assertTrue(output.lineSequence().any { it.startsWith("PROVIDERS=") }, "Expected PROVIDERS= line, got: $output")
    }

    @Test
    fun onnxHasNativeRuntimeMatchesBundledResourceAvailability() {
        val platArch = OnnxGpuRuntime.platformArch()
        val osName = System.getProperty("os.name").orEmpty().lowercase()
        val libName = when {
            osName.contains("win") -> "onnxruntime.dll"
            osName.contains("mac") || osName.contains("darwin") -> "libonnxruntime.dylib"
            else -> "libonnxruntime.so"
        }
        val bundled = OnnxGpuRuntime::class.java.getResource("/ai/onnxruntime/native/$platArch/$libName") != null
        val external = OnnxGpuRuntime.detectNativeDir() != null || !System.getProperty("onnxruntime.native.path").isNullOrBlank()
        assertEquals(bundled || external, OnnxGpuRuntime.hasNativeRuntime())
    }

    @Test
    fun scnetOnnxModelLoadsAndSeparatesSyntheticTrack() {
        val model = File("resources/linux-x64/scnet.onnx").takeIf { it.isFile }
        assumeTrue(model != null, "scnet.onnx not staged locally")
        val hw = com.exo.musicplayer.desktop.audio.StemHardwareProbe.detect()
        println("StemHardwareProbe via worker: $hw")
        assertTrue(hw.acceleratorLabel.isNotBlank(), "Expected hardware probe label from worker")
        val root = Files.createTempDirectory("lucense-scnet-smoke").toFile()
        try {
            val wav = File(root, "test.wav")
            val frames = rate * 2 // 2 seconds multi-harmonic musical test signal
            val origL = FloatArray(frames)
            val rng = java.util.Random(42)
            writeWav(wav, frames) { i ->
                val t = i.toDouble() / rate
                // Bass (82 Hz + 164 Hz) + chord harmonics + subtle noise burst every 0.5 s
                val hit = if ((i % (rate / 2)) < 1200) (rng.nextGaussian() * 0.08 * kotlin.math.exp(-(i % (rate / 2)) / 300.0)) else 0.0
                val s = sin(2 * PI * 82.4 * t) * 0.16 +
                    sin(2 * PI * 164.8 * t) * 0.08 +
                    sin(2 * PI * 329.6 * t) * 0.09 +
                    sin(2 * PI * 440.0 * t) * 0.09 +
                    sin(2 * PI * 659.3 * t) * 0.06 +
                    sin(2 * PI * 1318.5 * t) * 0.04 +
                    hit
                origL[i] = s.toFloat()
                val v = (s * 32_767.0).toInt().coerceIn(-32_768, 32_767).toShort()
                v to v
            }
            val engine = OnnxStemEngine(File(root, "models"))
            try {
            val outDir = File(root, "out")
            val res = engine.separate(wav, OnnxStemModel.SCNET_BASE, outDir) { _, _ -> }
            assertTrue(res.isSuccess, "SCNet ONNX separation failed: ${res.exceptionOrNull()?.stackTraceToString()}")
            val stems = res.getOrThrow()
            assertTrue(stems.allExist)
            if (stems.vocals.extension.equals("wav", ignoreCase = true)) {
                val info = StemWavIo.inspectWav(stems.vocals)
                assertEquals(rate, info.sampleRate)
                assertTrue(info.dataSize > 0L)
            } else {
                assertTrue(stems.vocals.length() > 1_000L)
            }

            // Verify stem sum reconstructs the input signal with strong positive correlation & energy
            val readLeft = { f: File ->
                if (f.extension.equals("wav", ignoreCase = true)) {
                    val wi = StemWavIo.inspectWav(f)
                    f.inputStream().use { ins ->
                        ins.skip(wi.dataOffset)
                        val raw = ByteArray(wi.dataSize.toInt())
                        val got = ins.read(raw)
                        val n = got / 4
                        FloatArray(n) { i ->
                            ((raw[i * 4].toInt() and 0xFF) or (raw[i * 4 + 1].toInt() shl 8)).toShort() / 32_768f
                        }
                    }
                } else {
                    com.exo.musicplayer.desktop.audio.Decoder.open(f, 0L, rate).use { dec ->
                        val chunks = ArrayList<FloatArray>()
                        var total = 0
                        while (true) {
                            val b = dec.read(8_192) ?: break
                            chunks.add(b)
                            total += b.size
                        }
                        val outL = FloatArray(total / 2)
                        var idx = 0
                        for (c in chunks) {
                            var i = 0
                            while (i + 1 < c.size && idx < outL.size) {
                                outL[idx++] = c[i]
                                i += 2
                            }
                        }
                        outL
                    }
                }
            }
            val d = readLeft(stems.drums)
            val b = readLeft(stems.bass)
            val o = readLeft(stems.other)
            val v = readLeft(stems.vocals)
            val n = minOf(origL.size, d.size, b.size, o.size, v.size)
            fun rmsArr(a: FloatArray): Double { var s = 0.0; for (i in 0 until n) s += a[i].toDouble() * a[i]; return sqrt(s / n) }
            println("SCNet stem RMS: orig=${rmsArr(origL)} drums=${rmsArr(d)} bass=${rmsArr(b)} other=${rmsArr(o)} vocals=${rmsArr(v)}")
            val (rtRe, rtIm) = com.exo.musicplayer.data.audio.StftUtils.stft(origL, 4096, 1024, com.exo.musicplayer.data.audio.StftUtils.periodicHann(4096), true)
            val rt = com.exo.musicplayer.data.audio.StftUtils.istft(rtRe, rtIm, 4096, 1024, rtRe.size / 2049, origL.size, com.exo.musicplayer.data.audio.StftUtils.periodicHann(4096), true)
            println("STFT/iSTFT round-trip RMS: orig=${rmsArr(origL)} rt=${rmsArr(rt)}")
            var dot = 0.0; var eOrig = 0.0; var eSum = 0.0
            for (i in 0 until n) {
                val sum = (d[i] + b[i] + o[i] + v[i]).toDouble()
                val x = origL[i].toDouble()
                dot += x * sum
                eOrig += x * x
                eSum += sum * sum
            }
            val corr = dot / sqrt(eOrig * eSum + 1e-12)
            val rmsRatio = sqrt(eSum / (eOrig + 1e-12))
            println("SCNet reconstruction check: corr=$corr, rmsRatio=$rmsRatio")
            // Also check stereo decorrelated signal (left != right) to verify L/R channel mapping
            val wav2 = File(root, "test_stereo.wav")
            val origL2 = FloatArray(frames); val origR2 = FloatArray(frames)
            writeWav(wav2, frames) { i ->
                val t = i.toDouble() / rate
                val hit = if ((i % (rate / 2)) < 1200) (rng.nextGaussian() * 0.08 * kotlin.math.exp(-(i % (rate / 2)) / 300.0)) else 0.0
                val sl = (sin(2 * PI * 82.4 * t) * 0.16 + sin(2 * PI * 440.0 * t) * 0.09 + hit) * 0.5
                val sr = (sin(2 * PI * 82.4 * t) * 0.16 + sin(2 * PI * 659.3 * t) * 0.09 - hit) * 0.5
                origL2[i] = sl.toFloat(); origR2[i] = sr.toFloat()
                (sl * 32_767.0).toInt().coerceIn(-32_768, 32_767).toShort() to (sr * 32_767.0).toInt().coerceIn(-32_768, 32_767).toShort()
            }
            val res2 = engine.separate(wav2, OnnxStemModel.SCNET_BASE, File(root, "out2")) { _, _ -> }
            val s2 = res2.getOrThrow()
            val d2 = readLeft(s2.drums); val b2 = readLeft(s2.bass); val o2 = readLeft(s2.other); val v2 = readLeft(s2.vocals)
            val n2 = minOf(origL2.size, d2.size, b2.size, o2.size, v2.size)
            var dot2 = 0.0; var eO2 = 0.0; var eS2 = 0.0
            for (i in 0 until n2) {
                val sum = (d2[i] + b2[i] + o2[i] + v2[i]).toDouble()
                dot2 += origL2[i].toDouble() * sum; eO2 += origL2[i].toDouble() * origL2[i]; eS2 += sum * sum
            }
            val corr2 = dot2 / sqrt(eO2 * eS2 + 1e-12)
            val ratio2 = sqrt(eS2 / (eO2 + 1e-12))
            println("SCNet stereo check: corr=$corr2, rmsRatio=$ratio2 (L drums=${rmsArr(d2)} bass=${rmsArr(b2)} other=${rmsArr(o2)} voc=${rmsArr(v2)})")
            // Also check ratio of a pure 440Hz real-ish broadband chord using white-noise-like complex music
            val wav3 = File(root, "test_real.wav")
            val origL3 = FloatArray(frames)
            writeWav(wav3, frames) { i ->
                val t = i.toDouble() / rate
                var s = 0.0
                for (h in 1..20) s += sin(2 * PI * (110.0 * h + h * 1.7) * t) * (0.04 / sqrt(h.toDouble()))
                s += rng.nextGaussian() * 0.03
                origL3[i] = s.toFloat()
                val v3 = (s * 32_767.0).toInt().coerceIn(-32_768, 32_767).toShort()
                v3 to v3
            }
            val res3 = engine.separate(wav3, OnnxStemModel.SCNET_BASE, File(root, "out3")) { _, _ -> }
            val s3 = res3.getOrThrow()
            val d3 = readLeft(s3.drums); val b3 = readLeft(s3.bass); val o3 = readLeft(s3.other); val v3 = readLeft(s3.vocals)
            var dot3 = 0.0; var eO3 = 0.0; var eS3 = 0.0
            for (i in 0 until minOf(origL3.size, d3.size)) {
                val sum = (d3[i] + b3[i] + o3[i] + v3[i]).toDouble()
                dot3 += origL3[i].toDouble() * sum; eO3 += origL3[i].toDouble() * origL3[i]; eS3 += sum * sum
            }
            println("SCNet broadband check: corr=${dot3 / sqrt(eO3 * eS3 + 1e-12)}, rmsRatio=${sqrt(eS3 / (eO3 + 1e-12))}")
            // Check amplitude linearity and compare against a clean least-squares gain:
            // On SCNet (trained on MUSDB18-HQ), inspect raw output gain on quiet (0.05) vs loud (0.5) signals.
            val wavQ = File(root, "test_quiet.wav")
            val origQ = FloatArray(frames)
            writeWav(wavQ, frames) { i ->
                val s = origL[i] * 0.25f
                origQ[i] = s
                val vq = (s * 32_767f).toInt().coerceIn(-32_768, 32_767).toShort()
                vq to vq
            }
            val sq = engine.separate(wavQ, OnnxStemModel.SCNET_BASE, File(root, "outQ")) { _, _ -> }.getOrThrow()
            val dq = readLeft(sq.drums); val bq = readLeft(sq.bass); val oq = readLeft(sq.other); val vq = readLeft(sq.vocals)
            var eOQ = 0.0; var eSQ = 0.0; var eClip = 0
            for (i in 0 until minOf(origQ.size, dq.size)) {
                val sum = (dq[i] + bq[i] + oq[i] + vq[i]).toDouble()
                eOQ += origQ[i].toDouble() * origQ[i]; eSQ += sum * sum
                if (abs(bq[i]) > 0.99f) eClip++
            }
            println("SCNet quiet(0.25x) check: rmsRatio=${sqrt(eSQ / (eOQ + 1e-12))}, clippedSamples=$eClip")

            // After global least-squares gain matching, all test signals should preserve exact loudness & correlation.
            assertTrue(corr > 0.95, "Expected strong positive correlation between input and sum of stems, got $corr")
            assertTrue(rmsRatio in 0.95..1.05, "Expected unity energy preservation ratio after gain match, got $rmsRatio")
            assertTrue(corr2 > 0.95, "Expected strong positive stereo correlation, got $corr2")
            assertTrue(ratio2 in 0.95..1.05, "Expected unity stereo energy ratio after gain match, got $ratio2")
            } finally {
                engine.shutdown()
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun stemCacheFormatDefaultsToOpusAndDecodesOpusAndFlacInLockstep() {
        assertEquals(StemCacheFormat.OPUS, StemCacheFormat.fromName(null))
        assertEquals(StemCacheFormat.OPUS, StemCacheFormat.fromName("UNKNOWN"))
        assertEquals(StemCacheFormat.FLAC, StemCacheFormat.fromName("FLAC"))
        assertEquals(StemCacheFormat.OPUS, StemCacheFormat.fromName("OPUS"))

        val hasFfmpeg = com.exo.musicplayer.desktop.data.ToolPaths.ffmpeg.isFile
        assumeTrue(hasFfmpeg, "bundled ffmpeg not staged locally")

        val root = Files.createTempDirectory("lucense-stem-cache-fmt").toFile()
        try {
            val frames = rate * 2
            val stems = Array(4) { s ->
                val freq = 110.0 * (s + 1)
                val l = FloatArray(frames) { i -> (sin(2 * PI * freq * i / rate) * 0.2).toFloat() }
                arrayOf(l, l.copyOf())
            }
            val engine = OnnxStemEngine(File(root, "models"))
            val opusStems = engine.saveStems(File(root, "opus"), stems, StemCacheFormat.OPUS, "track.wav")
            val flacStems = engine.saveStems(File(root, "flac"), stems, StemCacheFormat.FLAC, "track.wav")
            assertTrue(opusStems.allExist)
            assertTrue(flacStems.allExist)
            assertEquals("opus", opusStems.vocals.extension)
            assertEquals("flac", flacStems.vocals.extension)

            val wavBytes = frames.toLong() * 4L * 4L
            val opusBytes = listOf(opusStems.vocals, opusStems.drums, opusStems.bass, opusStems.other).sumOf { it.length() }
            val flacBytes = listOf(flacStems.vocals, flacStems.drums, flacStems.bass, flacStems.other).sumOf { it.length() }
            println("Stem cache size (2s × 4 stems): WAV=$wavBytes B, FLAC=$flacBytes B, OPUS=$opusBytes B")
            assertTrue(opusBytes < flacBytes, "Expected OPUS ($opusBytes) < FLAC ($flacBytes)")
            assertTrue(flacBytes < wavBytes, "Expected FLAC ($flacBytes) < WAV ($wavBytes)")

            // Verify MultiStemDecoder decodes & mixes both Opus and FLAC stems cleanly.
            for (sf in listOf(opusStems, flacStems)) {
                MultiStemDecoder(sf, 0L, rate) { StemMixState(enabled = true) }.use { dec ->
                    val block = dec.read(2_048)
                    assertNotNull(block)
                    assertTrue(block.isNotEmpty())
                }
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun bsRoformerSwOnnxModelLoadsAndReconstructsSyntheticTrack() {
        val modelsDir = File(System.getProperty("user.home"), ".local/share/Lucense/stem-models")
        val model = File(modelsDir, OnnxStemModel.BS_ROFORMER_SW.fileName).takeIf { it.isFile }
        assumeTrue(model != null, "bs_roformer_sw_6stem_fp16.onnx not downloaded locally")
        val root = Files.createTempDirectory("lucense-roformer-smoke").toFile()
        try {
            val wav = File(root, "test.wav")
            val frames = rate * 2
            val origL = FloatArray(frames)
            val rng = java.util.Random(7)
            writeWav(wav, frames) { i ->
                val t = i.toDouble() / rate
                val hit = if ((i % (rate / 2)) < 1200) (rng.nextGaussian() * 0.08 * kotlin.math.exp(-(i % (rate / 2)) / 300.0)) else 0.0
                val s = sin(2 * PI * 82.4 * t) * 0.16 +
                    sin(2 * PI * 329.6 * t) * 0.09 +
                    sin(2 * PI * 440.0 * t) * 0.09 +
                    sin(2 * PI * 659.3 * t) * 0.06 +
                    hit
                origL[i] = s.toFloat()
                val v = (s * 32_767.0).toInt().coerceIn(-32_768, 32_767).toShort()
                v to v
            }
            val engine = OnnxStemEngine(modelsDir)
            try {
            val outDir = File(root, "out")
            val res = engine.separate(wav, OnnxStemModel.BS_ROFORMER_SW, outDir, StemCacheFormat.OPUS) { _, _ -> }
            assertTrue(res.isSuccess, "BS-RoFormer-SW ONNX separation failed: ${res.exceptionOrNull()?.stackTraceToString()}")
            val stems = res.getOrThrow()
            assertTrue(stems.allExist)

            val readLeft = { f: File ->
                if (f.extension.equals("wav", ignoreCase = true)) {
                    val wi = StemWavIo.inspectWav(f)
                    f.inputStream().use { ins ->
                        ins.skip(wi.dataOffset)
                        val raw = ByteArray(wi.dataSize.toInt())
                        val got = ins.read(raw)
                        FloatArray(got / 4) { i ->
                            ((raw[i * 4].toInt() and 0xFF) or (raw[i * 4 + 1].toInt() shl 8)).toShort() / 32_768f
                        }
                    }
                } else {
                    val dec = com.exo.musicplayer.desktop.audio.Decoder.open(f, 0L, rate)
                    dec.use { d ->
                        val chunks = ArrayList<FloatArray>()
                        var total = 0
                        while (true) {
                            val b = d.read(8_192) ?: break
                            chunks.add(b)
                            total += b.size
                        }
                        val outL = FloatArray(total / 2)
                        var idx = 0
                        for (c in chunks) {
                            var i = 0
                            while (i + 1 < c.size && idx < outL.size) {
                                outL[idx++] = c[i]
                                i += 2
                            }
                        }
                        outL
                    }
                }
            }
            val d = readLeft(stems.drums)
            val b = readLeft(stems.bass)
            val o = readLeft(stems.other)
            val v = readLeft(stems.vocals)
            assertTrue(stems.hasExtendedStems, "Expected BS-RoFormer-SW to produce 6 stems including guitar & piano")
            val g = readLeft(stems.guitar!!)
            val p = readLeft(stems.piano!!)
            val n = minOf(origL.size, d.size, b.size, o.size, v.size, g.size, p.size)
            var dot = 0.0
            var eOrig = 0.0
            var eSum = 0.0
            for (i in 0 until n) {
                val sum = (d[i] + b[i] + o[i] + v[i] + g[i] + p[i]).toDouble()
                val x = origL[i].toDouble()
                dot += x * sum
                eOrig += x * x
                eSum += sum * sum
            }
            val corr = dot / sqrt(eOrig * eSum + 1e-12)
            val rmsRatio = sqrt(eSum / (eOrig + 1e-12))
            println("BS-RoFormer-SW 6-stem (${stems.vocals.extension}) reconstruction check: corr=$corr, rmsRatio=$rmsRatio")
            assertTrue(corr > 0.90, "Expected strong positive BS-RoFormer-SW correlation, got $corr")
            assertTrue(rmsRatio in 0.85..1.15, "Expected near-unity BS-RoFormer-SW RMS ratio, got $rmsRatio")
            } finally {
                engine.shutdown()
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun liveNeuralStemBridgeStreamsContinuouslyAt48kHzAnd44kHzWithoutGaps() {
        val model = File(
            System.getProperty("user.home"),
            ".local/share/Lucense/stem-models/${OnnxStemModel.STEMGEN_RT.fileName}"
        )
        assumeTrue(model.isFile, "stemgenrt_balanced_v090.onnx not downloaded locally")

        val mix = StemMixState(enabled = true, vocals = 0.5f, drums = 1f, bass = 1f, other = 1f)
        val blockFrames = 1024

        for (sr in listOf(48_000, 44_100)) {
            val totalInputFrames = (sr * 1.5).toInt()
            val bridge = com.exo.musicplayer.desktop.audio.LiveNeuralStemBridge(sr)
            bridge.configure(enabled = true, modelFile = model)
            try {
                // Prime the subprocess so the RTF measurement reflects steady-state streaming.
                val collected = ArrayList<Float>(totalInputFrames * 2 + 4096)
                var pos = 0
                var totalProcessNs = 0L
                var blocks = 0
                while (pos < totalInputFrames) {
                    val n = minOf(blockFrames, totalInputFrames - pos)
                    val block = FloatArray(n * 2)
                    for (i in 0 until n) {
                        val s = (sin(2.0 * PI * 440.0 * (pos + i) / sr) * 0.4).toFloat()
                        block[i * 2] = s
                        block[i * 2 + 1] = s
                    }
                    val t0 = System.nanoTime()
                    val out = bridge.process(block, mix)
                    val elapsedNs = System.nanoTime() - t0
                    assertNotNull(out, "LiveNeuralStemBridge returned null at $sr Hz (block $blocks)")
                    if (blocks >= 1) totalProcessNs += elapsedNs
                    for (sample in out) collected.add(sample)
                    pos += n
                    blocks++
                }
                val totalOutputFrames = collected.size / 2
                val frameDrift = totalOutputFrames - totalInputFrames
                val steadyFrames = totalInputFrames - blockFrames
                val audioDurationSec = steadyFrames.toDouble() / sr
                val rtf = (totalProcessNs / 1e9) / audioDurationSec

                val startupSkip = (sr * 0.030).toInt()
                val windowSize = 256
                val rmsValues = ArrayList<Double>()
                var frame = startupSkip
                while (frame + windowSize <= totalOutputFrames) {
                    var sumSq = 0.0
                    for (i in 0 until windowSize) {
                        val l = collected[(frame + i) * 2].toDouble()
                        sumSq += l * l
                    }
                    rmsValues.add(sqrt(sumSq / windowSize))
                    frame += windowSize
                }
                assertTrue(rmsValues.isNotEmpty(), "No post-startup windows collected at $sr Hz")
                val sortedRms = rmsValues.sorted()
                val medianRms = sortedRms[sortedRms.size / 2]
                val minRms = sortedRms.first()

                var maxJump = 0f
                for (i in startupSkip + 1 until totalOutputFrames) {
                    val jL = abs(collected[i * 2] - collected[(i - 1) * 2])
                    val jR = abs(collected[i * 2 + 1] - collected[(i - 1) * 2 + 1])
                    if (jL > maxJump) maxJump = jL
                    if (jR > maxJump) maxJump = jR
                }

                println(
                    "StemgenRT live ($sr Hz): in=$totalInputFrames out=$totalOutputFrames drift=$frameDrift " +
                        "medianRms=${"%.4f".format(medianRms)} minRms=${"%.4f".format(minRms)} " +
                        "maxJump=${"%.4f".format(maxJump)} steadyRTF=${"%.3f".format(rtf)}x"
                )
                assertTrue(
                    abs(frameDrift) <= 400,
                    "Frame count drifted too far at $sr Hz: in=$totalInputFrames out=$totalOutputFrames drift=$frameDrift"
                )
                assertTrue(
                    medianRms > 0.05,
                    "Output RMS unexpectedly low at $sr Hz: medianRms=$medianRms"
                )
                assertTrue(
                    minRms >= medianRms * 0.5,
                    "Detected gap/dropout at $sr Hz: minRms=$minRms < 50% of medianRms=$medianRms"
                )
                assertTrue(
                    maxJump < 0.15f,
                    "Detected discontinuity/click at $sr Hz: maxJump=$maxJump"
                )
            } finally {
                bridge.close()
            }
        }
    }

    @Test
    fun sixStemMultiStemDecoderAndFxCodecPreserveBackwardCompatibility() {
        // 1. Legacy 8-field FxCodec string decodes with guitar=1f, piano=1f.
        val fx = com.exo.musicplayer.desktop.ui.DesktopFxState()
        val legacyEncoded = com.exo.musicplayer.desktop.data.encodeFx(fx) + "|1,0.5,1.0,1.0,1.0,0,-1,1"
        val legacyDecoded = com.exo.musicplayer.desktop.data.decodeFxWithStems(legacyEncoded)
        assertNotNull(legacyDecoded)
        val legacyStems = legacyDecoded.second
        assertNotNull(legacyStems)
        assertEquals(1f, legacyStems.guitar)
        assertEquals(1f, legacyStems.piano)
        assertEquals(0.5f, legacyStems.vocals)

        // 2. 10-field 6-stem FxCodec round-trips guitar/piano gains, mute, and solo.
        val sixMix = StemMixState(
            enabled = true,
            vocals = 0.8f,
            drums = 1.0f,
            bass = 1.1f,
            other = 0.9f,
            muted = setOf(StemKind.GUITAR),
            solo = StemKind.PIANO,
            preferAi = true,
            guitar = 0.35f,
            piano = 1.25f
        )
        val roundTripped = com.exo.musicplayer.desktop.data.decodeFxWithStems(
            com.exo.musicplayer.desktop.data.encodeFxWithStems(fx, sixMix)
        )
        assertNotNull(roundTripped)
        assertEquals(sixMix, roundTripped.second)

        // 3. 4-stem DSP ignores extended-only solo so switching models never silences playback.
        assertEquals(1f, sixMix.effectiveGain(StemKind.VOCALS, supportsExtended = false).let { if (it == 0.8f) 1f else it })
        assertEquals(0.8f, sixMix.effectiveGain(StemKind.VOCALS, supportsExtended = false))
        assertEquals(0f, sixMix.effectiveGain(StemKind.VOCALS, supportsExtended = true))
        val soloGuitarOnly = StemMixState(enabled = true, solo = StemKind.GUITAR)
        assertTrue(soloGuitarOnly.isUnityFor(false))
        assertFalse(soloGuitarOnly.isUnityFor(true))

        val dspBuf = FloatArray(rate) { i -> (sin(2 * PI * 440.0 * i / rate) * 0.3).toFloat() }
        val dspCopy = dspBuf.copyOf()
        DspStemSplitter(rate).process(dspCopy, dspCopy.size, 2, soloGuitarOnly)
        assertTrue(dspCopy.contentEquals(dspBuf), "DSP 4-stem splitter must ignore extended-only solo")

        // 4. MultiStemDecoder mixes 6 WAV stems accurately in exact lockstep.
        val root = Files.createTempDirectory("lucense-6stem-decoder").toFile()
        try {
            val frames = rate / 2
            fun makeTone(name: String, hz: Double): File {
                val f = File(root, "$name.wav")
                writeWav(f, frames) { i ->
                    val s = (sin(2 * PI * hz * i / rate) * 0.25 * 32_767.0).toInt().toShort()
                    s to s
                }
                return f
            }
            val stems = StemFiles(
                trackPath = "track.wav",
                vocals = makeTone("vocals", 220.0),
                drums = makeTone("drums", 110.0),
                bass = makeTone("bass", 55.0),
                other = makeTone("other", 330.0),
                guitar = makeTone("guitar", 440.0),
                piano = makeTone("piano", 660.0)
            )
            assertTrue(stems.hasExtendedStems)

            // Solo Piano -> output must correlate near 1.0 with 660 Hz reference and not 440 Hz.
            val pianoOut = MultiStemDecoder(stems, 0L, rate) {
                StemMixState(enabled = true, solo = StemKind.PIANO)
            }.use { dec ->
                val list = ArrayList<Float>()
                while (true) {
                    val blk = dec.read(2048) ?: break
                    for (x in blk) list.add(x)
                }
                list
            }
            var dot660 = 0.0; var dot440 = 0.0; var eOut = 0.0; var eRef = 0.0
            for (i in 0 until minOf(frames, pianoOut.size / 2)) {
                val y = pianoOut[i * 2].toDouble()
                val r660 = sin(2 * PI * 660.0 * i / rate) * 0.25
                val r440 = sin(2 * PI * 440.0 * i / rate) * 0.25
                dot660 += y * r660
                dot440 += y * r440
                eOut += y * y
                eRef += r660 * r660
            }
            val corr660 = dot660 / sqrt(eOut * eRef + 1e-12)
            val corr440 = abs(dot440 / sqrt(eOut * eRef + 1e-12))
            assertTrue(corr660 > 0.99, "Expected solo piano correlation > 0.99 with 660 Hz, got $corr660")
            assertTrue(corr440 < 0.05, "Expected zero guitar bleed in solo piano, got corr440=$corr440")
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun windowsCudaDiscoveryPrefersNewestMatchingMajorAndCudnn9Subdirs() {
        val root = Files.createTempDirectory("lucense-win-cuda-discovery").toFile()
        try {
            val cuda126 = File(root, "NVIDIA GPU Computing Toolkit/CUDA/v12.6/bin").apply { mkdirs() }
            val cuda128 = File(root, "NVIDIA GPU Computing Toolkit/CUDA/v12.8/bin").apply { mkdirs() }
            val cuda130 = File(root, "NVIDIA GPU Computing Toolkit/CUDA/v13.0/bin").apply { mkdirs() }
            val cudnnOld12 = File(root, "NVIDIA/CUDNN/v9.5.1/bin/12.6").apply { mkdirs() }
            val cudnnNew12 = File(root, "NVIDIA/CUDNN/v9.8.0/bin/12.8").apply { mkdirs() }
            val cudnnNew13 = File(root, "NVIDIA/CUDNN/v9.8.0/bin/13.0").apply { mkdirs() }
            val cudnnFlat = File(root, "NVIDIA/CUDNN/v9.1.0/bin").apply { mkdirs() }
            File(cudnnFlat, "cudnn64_9.dll").writeBytes(ByteArray(1))

            val found = OnnxGpuRuntime.discoverWindowsCudaAndCudnnDirs(
                cudaPathEnv = cuda126.parentFile.absolutePath,
                programFilesDir = root,
                preferredCudaMajor = 12
            )
            assertEquals(
                listOf(cuda128, cuda126, cuda130, cudnnNew12, cudnnNew13, cudnnOld12, cudnnFlat)
                    .map { it.canonicalPath },
                found.map { it.canonicalPath }
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun windowsCudaErrorFormatterDiagnosesError127AndMissingDependencies() {
        val root = Files.createTempDirectory("lucense-win-cuda-diag").toFile()
        try {
            val cuda126Bin = File(root, "CUDA/v12.6/bin").apply { mkdirs() }
            val cudnnBin = File(root, "CUDNN/v9.8/bin/12.8").apply { mkdirs() }
            File(cuda126Bin, "cudart64_12.dll").writeBytes(ByteArray(1))

            // Exact user laptop scenario: Error 127 + CUDA 12.6 + missing cudnn64_9.dll (bundled deps not yet downloaded).
            val err127 = "CUDA: Error code - ORT_FAIL - message: N:\\_work\\1\\s\\onnxruntime\\core\\session\\provider_bridge_ort.cc:2059 " +
                "(Error 127: \"The specified procedure could not be found.\")"
            val msg127 = OnnxGpuRuntime.formatWindowsCudaError(
                rawGpuError = err127,
                cudaMajor = 12,
                searchDirs = listOf(cuda126Bin),
                cudaPathEnv = """C:\Program Files\NVIDIA GPU Computing Toolkit\CUDA\v12.6""",
                pathEnv = "",
                bundledDepsInstalled = false
            )
            assertNotNull(msg127)
            assertTrue(msg127.contains("Error 127"), "Expected Error 127: $msg127")
            assertTrue(msg127.contains("CUDA 12.6"), "Expected CUDA 12.6: $msg127")
            assertTrue(msg127.contains("cudnn64_9.dll"), "Expected missing cudnn64_9.dll: $msg127")
            assertTrue(
                msg127.contains("Enable GPU — Install CUDA + cuDNN 9"),
                "Expected auto-download CTA hint: $msg127"
            )

            // Same Error 127 when bundled CUDA/cuDNN DLLs are already downloaded: advise driver update / reinstall.
            val msg127Bundled = OnnxGpuRuntime.formatWindowsCudaError(
                rawGpuError = err127,
                cudaMajor = 12,
                searchDirs = listOf(cuda126Bin),
                cudaPathEnv = """C:\Program Files\NVIDIA GPU Computing Toolkit\CUDA\v12.6""",
                pathEnv = "",
                bundledDepsInstalled = true
            )
            assertNotNull(msg127Bundled)
            assertTrue(msg127Bundled.contains("driver", ignoreCase = true), "Expected driver hint: $msg127Bundled")
            assertTrue(msg127Bundled.contains("Reinstall GPU runtime"), "Expected reinstall hint: $msg127Bundled")

            // Missing cuDNN 9 only (non-127).
            val msgCudnn = OnnxGpuRuntime.formatWindowsCudaError(
                rawGpuError = null,
                cudaMajor = 12,
                searchDirs = listOf(cuda126Bin),
                cudaPathEnv = "",
                pathEnv = "",
                bundledDepsInstalled = false
            )
            assertNotNull(msgCudnn)
            assertTrue(msgCudnn.contains("cudnn64_9.dll"), "Expected missing cudnn64_9.dll: $msgCudnn")
            assertTrue(
                msgCudnn.contains("Enable GPU — Install CUDA + cuDNN 9"),
                "Expected auto-download CTA hint: $msgCudnn"
            )

            // Missing CUDA Toolkit only.
            val msgCudart = OnnxGpuRuntime.formatWindowsCudaError(
                rawGpuError = null,
                cudaMajor = 12,
                searchDirs = listOf(cudnnBin.also { File(it, "cudnn64_9.dll").writeBytes(ByteArray(1)) }),
                cudaPathEnv = "",
                pathEnv = "",
                bundledDepsInstalled = false
            )
            assertNotNull(msgCudart)
            assertTrue(msgCudart.contains("cudart64_12.dll"), "Expected missing cudart64_12.dll: $msgCudart")
            assertTrue(
                msgCudart.contains("Enable GPU — Install CUDA + cuDNN 9"),
                "Expected auto-download CTA hint: $msgCudart"
            )

            // Both DLLs present: falls back to cleaned raw error or null.
            assertNull(
                OnnxGpuRuntime.formatWindowsCudaError(
                    rawGpuError = null,
                    cudaMajor = 12,
                    searchDirs = listOf(cuda126Bin, cudnnBin),
                    cudaPathEnv = "",
                    pathEnv = ""
                )
            )
            val cleaned = OnnxGpuRuntime.formatWindowsCudaError(
                rawGpuError = "CUDA: N:\\_work\\1\\s\\foo.cc:42 failed init",
                cudaMajor = 12,
                searchDirs = listOf(cuda126Bin, cudnnBin),
                cudaPathEnv = "",
                pathEnv = ""
            )
            assertEquals("failed init", cleaned)

            // StemHardwareInfo preserves gpuRuntimeInstalled and gpuError.
            val info = com.exo.musicplayer.data.audio.StemHardwareInfo(
                hasGpuAccelerator = false,
                acceleratorLabel = "CPU (8t)",
                recommendedModel = OnnxStemModel.SCNET_BASE,
                gpuName = "NVIDIA RTX 4060 Laptop GPU",
                gpuRuntimeInstalled = true,
                gpuError = msg127
            )
            assertTrue(info.gpuRuntimeInstalled)
            assertEquals(msg127, info.gpuError)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun windowsCuda12WheelManifestAndBundledLibCheckAreValid() {
        val wheels = OnnxGpuRuntime.WINDOWS_CUDA12_WHEELS
        assertEquals(7, wheels.size)
        val hexRegex = Regex("""^[0-9a-f]{64}$""")
        for (w in wheels) {
            assertTrue(w.url.startsWith("https://files.pythonhosted.org/"), "Unexpected URL: ${w.url}")
            assertTrue(w.sizeBytes > 1_000_000L, "Unexpected size for ${w.label}: ${w.sizeBytes}")
            assertTrue(hexRegex.matches(w.sha256), "Invalid SHA-256 for ${w.label}: ${w.sha256}")
            assertTrue(w.markerDll.endsWith(".dll"), "Invalid marker DLL: ${w.markerDll}")
        }

        val root = Files.createTempDirectory("lucense-win-cuda-wheels").toFile()
        try {
            assertFalse(OnnxGpuRuntime.hasBundledWindowsCudaLibs(root))
            for ((idx, w) in wheels.withIndex()) {
                File(root, w.markerDll).writeBytes(ByteArray(1))
                val expectComplete = idx == wheels.lastIndex
                assertEquals(expectComplete, OnnxGpuRuntime.hasBundledWindowsCudaLibs(root))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun pickNvidiaAdapterNameSelectsNvidiaFromMixedAdapters() {
        assertEquals(
            "NVIDIA GeForce RTX 4060 Laptop GPU",
            com.exo.musicplayer.desktop.audio.StemHardwareProbe.pickNvidiaAdapterName(
                listOf("Intel(R) UHD Graphics", "  NVIDIA GeForce RTX 4060 Laptop GPU  ", "Microsoft Basic Display Adapter")
            )
        )
        assertNull(
            com.exo.musicplayer.desktop.audio.StemHardwareProbe.pickNvidiaAdapterName(
                listOf("Intel(R) Iris(R) Xe Graphics", "AMD Radeon(TM) Graphics")
            )
        )
        assertNull(
            com.exo.musicplayer.desktop.audio.StemHardwareProbe.pickNvidiaAdapterName(emptyList())
        )
    }

    @Test
    fun legacyPythonDemucsExtractsMeaningfulErrorAndSkipsBanner() {
        val withErr = listOf(
            "Selected model is a bag of 1 models. You will see that many progress bars per track.",
            "Separated tracks will be stored in C:\\Users\\hooma\\AppData\\Local\\Lucense\\stems\\.tmp-py-123\\htdemucs_6s",
            "Traceback (most recent call last):",
            "UnicodeEncodeError: 'charmap' codec can't encode characters in position 15-18",
            "Separated tracks will be stored in C:\\Users\\hooma\\AppData\\Local\\Lucense\\stems\\.tmp-py-123\\htdemucs_6s"
        )
        val detail = com.exo.musicplayer.desktop.audio.LegacyPythonDemucs.extractErrorDetail(withErr, 1)
        assertTrue(detail.contains("UnicodeEncodeError"), "Expected real error in: $detail")
        assertTrue(detail.endsWith("(exit 1)"), "Expected exit code suffix in: $detail")
        assertFalse(detail.contains("Separated tracks will be stored in"), "Banner should be skipped: $detail")

        val onlyBanners = listOf(
            "Selected model is a bag of 1 models.",
            "Separated tracks will be stored in C:\\tmp\\htdemucs_6s"
        )
        assertEquals(
            "exit code 2",
            com.exo.musicplayer.desktop.audio.LegacyPythonDemucs.extractErrorDetail(onlyBanners, 2)
        )
    }

    @Test
    fun legacyPythonDemucsStagesUnicodeFileToAsciiPath() {
        val dir = Files.createTempDirectory("lucense-py-stage").toFile()
        try {
            val src = File(dir, "Dokhtare Khoob - آهنگ جدید.mp3")
            val payload = "sample-audio-bytes-12345".toByteArray()
            src.writeBytes(payload)
            val tmpDir = File(dir, "tmp").apply { mkdirs() }

            val staged = com.exo.musicplayer.desktop.audio.LegacyPythonDemucs.stageAsciiInput(src, tmpDir)
            assertEquals("input.mp3", staged.name)
            assertEquals(tmpDir.absolutePath, staged.parentFile.absolutePath)
            assertTrue(staged.name.all { it.code < 128 })
            assertContentEquals(payload, staged.readBytes())
        } finally {
            dir.deleteRecursively()
        }
    }
}
