package com.exo.musicplayer.desktop

import com.exo.musicplayer.compat.AudioBackendKind
import com.exo.musicplayer.compat.AudioDeviceKind
import com.exo.musicplayer.desktop.audio.DesktopAudioOutput
import com.exo.musicplayer.desktop.audio.EffectChain
import com.exo.musicplayer.desktop.audio.PlaybackEngine
import com.exo.musicplayer.desktop.system.DesktopCompatibilityFacade
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopCompatTest {

    @Test
    fun `EffectChain dspBypass passes samples through untouched even when effects are enabled`() {
        val chain = EffectChain(sampleRate = 48_000)
        chain.speed = 1.35f
        chain.pitchSemitones = 4f
        chain.reverb.enabled = true
        chain.reverb.mix = 0.7f
        chain.equalizer.enabled = true
        chain.equalizer.setGains(List(10) { 6f })
        chain.character.drive = 0.8f
        chain.volume = 1f
        assertTrue(chain.hasActiveDsp())

        chain.dspBypass = true
        assertFalse(chain.hasActiveDsp())

        val input = floatArrayOf(0.25f, -0.5f, 0.75f, -0.125f, 0.0f, 0.5f)
        val original = input.copyOf()
        val output = chain.process(input)
        assertContentEquals(original, output)
    }

    @Test
    fun `EffectChain dspBypass still scales non-unity volume`() {
        val chain = EffectChain(sampleRate = 48_000)
        chain.dspBypass = true
        chain.volume = 0.5f

        val input = floatArrayOf(0.8f, -0.4f)
        val output = chain.process(input)
        assertEquals(0.4f, output[0], 1e-5f)
        assertEquals(-0.2f, output[1], 1e-5f)
    }

    @Test
    fun `PlaybackEngine counts clipped samples and reports honest signal-chain status`() {
        val engine = PlaybackEngine(rate = 48_000)
        engine.effects.dspBypass = true
        engine.setVolume(1f)
        engine.trackGain = 1f

        val clean = floatArrayOf(0.1f, -0.2f, 0.99f, -1.0f)
        engine.toBytes(clean)
        assertEquals(0L, engine.clippedSamples)

        val hot = floatArrayOf(1.25f, -1.5f, 0.5f, 1.01f)
        engine.toBytes(hot)
        assertEquals(3L, engine.clippedSamples)

        val status = engine.formatStatus(AudioBackendKind.PIPEWIRE)
        assertEquals(48_000, status.outputSampleRateHz)
        assertEquals(3L, status.clippedSamples)
        assertTrue(status.dspBypass)
        assertTrue(status.unityVolume)
        // Shared Java Sound output is never exclusive, so bit-perfect must stay false.
        assertFalse(status.isBitPerfectPath)
        assertTrue(status.summary().contains("3 clipped"))

        engine.resetHealthCounters()
        assertEquals(0L, engine.clippedSamples)
    }

    @Test
    fun `DesktopCompatibilityFacade builds diagnostics report and classifies outputs`() {
        val engine = PlaybackEngine(rate = 48_000)
        val outputs = listOf(
            DesktopAudioOutput("System default", null),
            DesktopAudioOutput("Focusrite Scarlett USB DAC", null),
            DesktopAudioOutput("Sony WH-1000XM5 Bluetooth", null)
        )
        val compat = DesktopCompatibilityFacade(
            engine = engine,
            outputsProvider = { outputs },
            selectedOutputsProvider = { listOf("Focusrite Scarlett USB DAC") },
            mediaKeysActive = { true },
            ignoreExternalPause = { true }
        )

        val devices = compat.audioDevices.listDevices()
        assertEquals(3, devices.size)
        assertEquals(AudioDeviceKind.USB_DAC, compat.audioDevices.activeDevice()?.kind)
        assertEquals(AudioDeviceKind.BLUETOOTH_A2DP, devices[2].kind)

        val report = compat.diagnostics()
        assertTrue(report.checks.any { it.name == "Audio backend" })
        assertTrue(report.checks.any { it.name == "Signal chain" })
        assertTrue(report.toPlainText().contains("Signal chain:"))
    }

    @Test
    fun `Audio device connect and disconnect settings persist and appear in Settings search`() {
        val node = java.util.prefs.Preferences.userRoot().node("com/exo/musicplayer/test_dev_${System.nanoTime()}")
        try {
            val settings = com.exo.musicplayer.desktop.data.DesktopSettings(node)
            assertEquals("SWITCH_ONLY", settings.deviceConnectAction)
            assertEquals("PAUSE", settings.deviceDisconnectAction)

            settings.deviceConnectAction = "RESUME"
            settings.deviceDisconnectAction = "MUTE"
            assertEquals("RESUME", settings.deviceConnectAction)
            assertEquals("MUTE", settings.deviceDisconnectAction)

            val btHits = com.exo.musicplayer.desktop.ui.findSettings("bluetooth")
            assertTrue(btHits.any { it.label.contains("connects") })
            assertTrue(btHits.any { it.label.contains("disconnects") })

            val usbHits = com.exo.musicplayer.desktop.ui.findSettings("usb dac")
            assertTrue(usbHits.any { it.label.contains("connects") })
            assertTrue(usbHits.any { it.label.contains("disconnects") })

            assertTrue(settings.glassRefractive)
            settings.glassRefractive = false
            assertFalse(settings.glassRefractive)
            assertTrue(com.exo.musicplayer.desktop.ui.findSettings("refractive lens").isNotEmpty())
        } finally {
            runCatching { node.removeNode() }
        }
    }

    @Test
    fun `LiquidGlassLensShader compiles SkSL and builds a ShaderBrush over cached backdrop`() {
        val shader = com.exo.musicplayer.desktop.ui.LiquidGlassLensShader.instance
        assertTrue(shader != null, "Expected SkSL LiquidGlassLensShader to compile on Skiko")
        val bmp = org.jetbrains.skia.Bitmap().apply {
            allocN32Pixels(16, 16, true)
            erase(0xFF224466.toInt())
            setImmutable()
        }
        org.jetbrains.skia.Image.makeFromBitmap(bmp).use { img ->
            img.makeShader(
                org.jetbrains.skia.FilterTileMode.CLAMP,
                org.jetbrains.skia.FilterTileMode.CLAMP,
                org.jetbrains.skia.SamplingMode.LINEAR,
                null
            ).use { bgShader ->
                val brush = shader.brush(
                    backdropShader = bgShader,
                    width = 320f,
                    height = 76f,
                    originX = 40f,
                    originY = 600f,
                    rootWidth = 1280f,
                    rootHeight = 720f,
                    texWidth = 16f,
                    texHeight = 16f,
                    cornerRadiusPx = 28f,
                    tint = androidx.compose.ui.graphics.Color(0x66111118),
                    lightTheme = false,
                    strength = 1f
                )
                val skShader = brush.createShader(androidx.compose.ui.geometry.Size(64f, 32f))
                org.jetbrains.skia.Surface.makeRasterN32Premul(64, 32).use { surface ->
                    org.jetbrains.skia.Paint().use { paint ->
                        paint.shader = skShader
                        surface.canvas.drawRect(org.jetbrains.skia.Rect.makeWH(64f, 32f), paint)
                    }
                    surface.makeImageSnapshot().use { snap ->
                        assertEquals(64, snap.width)
                        assertEquals(32, snap.height)
                    }
                }
            }
        }
    }

    @Test
    fun `Minimal and Cyberpunk reactive SkSL shaders compile and rasterize cleanly`() {
        val shaders = listOf(
            "Enso" to com.exo.musicplayer.desktop.ui.ReactiveSkslShader.enso,
            "Eclipse" to com.exo.musicplayer.desktop.ui.ReactiveSkslShader.eclipse,
            "HexGrid" to com.exo.musicplayer.desktop.ui.ReactiveSkslShader.hexGrid,
            "NeonHorizon" to com.exo.musicplayer.desktop.ui.ReactiveSkslShader.neonHorizon
        )
        shaders.forEach { (name, shader) ->
            assertTrue(shader != null, "Expected $name SkSL shader to compile")
            val brush = shader.brush(
                width = 64f,
                height = 36f,
                windowWidth = 64f,
                offsetX = 0f,
                time = 2.4f,
                bass = 0.7f,
                mid = 0.5f,
                treble = 0.4f,
                kick = 0.8f,
                energy = 0.6f,
                color = androidx.compose.ui.graphics.Color(0xFFB885F8),
                travel = 1.2f,
                ringAge = 0.25f
            )
            val skShader = brush.createShader(androidx.compose.ui.geometry.Size(64f, 36f))
            org.jetbrains.skia.Surface.makeRasterN32Premul(64, 36).use { surface ->
                org.jetbrains.skia.Paint().use { paint ->
                    paint.shader = skShader
                    surface.canvas.drawRect(org.jetbrains.skia.Rect.makeWH(64f, 36f), paint)
                }
                surface.makeImageSnapshot().use { snap ->
                    assertEquals(64, snap.width)
                    assertEquals(36, snap.height)
                }
            }
        }

        // Seamless 360-degree Eclipse check: no discontinuity across the negative-X atan(-pi/+pi) seam.
        val eclipse = com.exo.musicplayer.desktop.ui.ReactiveSkslShader.eclipse!!
        val w = 480
        val h = 300
        val eclipseBrush = eclipse.brush(
            width = w.toFloat(), height = h.toFloat(), windowWidth = w.toFloat(), offsetX = 0f,
            time = 4.2f, bass = 0.75f, mid = 0.5f, treble = 0.4f, kick = 0.85f, energy = 0.65f,
            color = androidx.compose.ui.graphics.Color(0xFFD8B45A), travel = 2.0f, ringAge = 0.35f
        )
        val bmp = org.jetbrains.skia.Bitmap().apply { allocN32Pixels(w, h, false) }
        org.jetbrains.skia.Surface.makeRasterN32Premul(w, h).use { surface ->
            surface.canvas.clear(0xFF0E0E14.toInt())
            org.jetbrains.skia.Paint().use { paint ->
                paint.shader = eclipseBrush.createShader(androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat()))
                surface.canvas.drawRect(org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()), paint)
            }
            surface.readPixels(bmp, 0, 0)
            // Sample just above and below y = h/2 along the left corona (where atan jumps from -pi to +pi).
            val cy = h / 2
            var maxSeamDiff = 0
            for (x in (w / 2 - 120) until (w / 2 - 70)) {
                val above = bmp.getColor(x, cy - 1)
                val below = bmp.getColor(x, cy + 1)
                val dr = kotlin.math.abs(((above ushr 16) and 0xFF) - ((below ushr 16) and 0xFF))
                val dg = kotlin.math.abs(((above ushr 8) and 0xFF) - ((below ushr 8) and 0xFF))
                val db = kotlin.math.abs((above and 0xFF) - (below and 0xFF))
                maxSeamDiff = maxOf(maxSeamDiff, dr, dg, db)
            }
            assertTrue(maxSeamDiff <= 18, "Detected visible seam discontinuity on Eclipse corona: diff=$maxSeamDiff")
        }

        // Monotonic Neon Horizon check: at large iTime (600s), dropping energy with fixed travel must NOT teleport grid rows.
        val neon = com.exo.musicplayer.desktop.ui.ReactiveSkslShader.neonHorizon!!
        val bmpHi = org.jetbrains.skia.Bitmap().apply { allocN32Pixels(w, h, false) }
        val bmpLo = org.jetbrains.skia.Bitmap().apply { allocN32Pixels(w, h, false) }
        fun renderTo(
            shader: com.exo.musicplayer.desktop.ui.ReactiveSkslShader,
            target: org.jetbrains.skia.Bitmap,
            energy: Float,
            color: androidx.compose.ui.graphics.Color,
            time: Float = 600f,
            ringAge: Float = 0.30f
        ) {
            org.jetbrains.skia.Surface.makeRasterN32Premul(w, h).use { surface ->
                surface.canvas.clear(0xFF0E0E14.toInt())
                org.jetbrains.skia.Paint().use { paint ->
                    paint.shader = shader.brush(
                        width = w.toFloat(), height = h.toFloat(), windowWidth = w.toFloat(), offsetX = 0f,
                        time = time, bass = 0.65f, mid = 0.55f, treble = 0.45f, kick = 0.70f, energy = energy,
                        color = color, travel = 42.0f, ringAge = ringAge
                    ).createShader(androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat()))
                    surface.canvas.drawRect(org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()), paint)
                }
                surface.readPixels(target, 0, 0)
            }
        }
        renderTo(neon, bmpHi, energy = 0.9f, color = androidx.compose.ui.graphics.Color(0xFFB885F8), ringAge = -1f)
        renderTo(neon, bmpLo, energy = 0.2f, color = androidx.compose.ui.graphics.Color(0xFFB885F8), ringAge = -1f)
        // Find brightest horizontal floor-grid row in the bottom third for both: they must match within 2 px.
        fun brightestGridRow(b: org.jetbrains.skia.Bitmap): Int {
            var bestY = (h * 0.65).toInt()
            var bestSum = -1L
            for (y in (h * 0.65).toInt() until (h - 10)) {
                var sum = 0L
                for (x in 40 until w - 40 step 4) {
                    val c = b.getColor(x, y)
                    sum += ((c ushr 16) and 0xFF) + ((c ushr 8) and 0xFF) + (c and 0xFF)
                }
                if (sum > bestSum) { bestSum = sum; bestY = y }
            }
            return bestY
        }
        val rowHi = brightestGridRow(bmpHi)
        val rowLo = brightestGridRow(bmpLo)
        assertTrue(
            kotlin.math.abs(rowHi - rowLo) <= 2,
            "Neon Horizon grid jumped when energy changed at t=600s (hi=$rowHi, lo=$rowLo)"
        )

        System.getenv("LUCENSE_RENDER_QA")?.takeIf { it.isNotBlank() }?.let { outDir ->
            val dir = java.io.File(outDir).apply { mkdirs() }
            val accent = androidx.compose.ui.graphics.Color(0xFFD8B45A)
            val cyber = androidx.compose.ui.graphics.Color(0xFFB885F8)
            listOf(
                "enso" to (com.exo.musicplayer.desktop.ui.ReactiveSkslShader.enso!! to accent),
                "eclipse" to (com.exo.musicplayer.desktop.ui.ReactiveSkslShader.eclipse!! to accent),
                "hex_grid" to (com.exo.musicplayer.desktop.ui.ReactiveSkslShader.hexGrid!! to cyber),
                "neon_horizon" to (com.exo.musicplayer.desktop.ui.ReactiveSkslShader.neonHorizon!! to cyber)
            ).forEach { (name, pair) ->
                val outBmp = org.jetbrains.skia.Bitmap().apply { allocN32Pixels(w, h, false) }
                renderTo(pair.first, outBmp, energy = 0.72f, color = pair.second, time = 4.2f)
                java.io.File(dir, "$name.png").writeBytes(
                    org.jetbrains.skia.Image.makeFromBitmap(outBmp).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes
                )
            }
        }

        // Verify Pulse peak-hold and beat ring age work cleanly for reactive modes.
        val pulse = com.exo.musicplayer.desktop.ui.Pulse(14)
        var t = 0f
        repeat(30) {
            t += 1f / 60f
            pulse.update(FloatArray(14) { 0.85f }, t)
        }
        val peakHigh = pulse.peaks[2]
        assertTrue(peakHigh > 0.3f, "Expected peak-hold to rise with audio: $peakHigh")
        repeat(60) {
            t += 1f / 60f
            pulse.update(FloatArray(14) { 0f }, t)
        }
        assertTrue(pulse.peaks[2] < peakHigh, "Expected peak-hold to decay smoothly on silence")
    }

    @Test
    fun `SingleInstance stop closes its socket and removes the instance file immediately`() {
        val tmp = java.io.File.createTempFile("lucense-instance-test", ".tmp")
        try {
            com.exo.musicplayer.desktop.system.SingleInstance.listenTracked(tmp) {}
            assertTrue(tmp.exists() && tmp.readText().isNotBlank())
            assertTrue(com.exo.musicplayer.desktop.system.SingleInstance.handOver(emptyArray(), tmp))

            com.exo.musicplayer.desktop.system.SingleInstance.stop()
            assertFalse(tmp.exists(), "instance file should be deleted on stop()")
            assertFalse(com.exo.musicplayer.desktop.system.SingleInstance.handOver(emptyArray(), tmp))
        } finally {
            com.exo.musicplayer.desktop.system.SingleInstance.stop()
            tmp.delete()
        }
    }

    @Test
    fun `LanSyncServer rejects invalid PIN with 403 and completes a valid loopback sync with 200`() {
        val server = com.exo.musicplayer.desktop.system.LanSyncServer { incoming ->
            val reply = com.exo.musicplayer.data.sync.LanSyncSnapshot(
                deviceName = "Test Desktop",
                tracks = listOf(
                    com.exo.musicplayer.data.sync.SyncTrackMeta(
                        artist = "Daft Punk",
                        title = "Veridis Quo",
                        favorite = true,
                        rating = 5,
                        playCount = 12,
                        listenedMs = 1_200_000L
                    )
                ),
                playlists = incoming.playlists
            )
            reply to "ok"
        }
        try {
            val (addr, pin) = server.start().getOrThrow()
            val port = addr.substringAfterLast(':').toInt()
            val payload = com.exo.musicplayer.data.sync.LanSyncSnapshot(
                deviceName = "Test Phone",
                tracks = emptyList(),
                playlists = listOf(
                    com.exo.musicplayer.data.sync.SyncPlaylist(
                        "Late Night",
                        listOf(com.exo.musicplayer.data.sync.SyncTrackKey("Daft Punk", "Veridis Quo"))
                    )
                )
            ).toJson().toByteArray(Charsets.UTF_8)

            // 1. Wrong PIN must be rejected with HTTP 403
            val wrongPin = if (pin == "000000") "999999" else "000000"
            val badConn = (java.net.URI("http://127.0.0.1:$port${com.exo.musicplayer.data.sync.LanSyncProtocol.PATH_SYNC}").toURL()
                .openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty(com.exo.musicplayer.data.sync.LanSyncProtocol.HEADER_PIN, wrongPin)
            }
            badConn.outputStream.use { it.write(payload) }
            val wrongCode = badConn.responseCode
            badConn.disconnect()
            assertEquals(403, wrongCode)

            // 2. Correct PIN succeeds with HTTP 200 and returns the Desktop snapshot
            val okConn = (java.net.URI("http://127.0.0.1:$port${com.exo.musicplayer.data.sync.LanSyncProtocol.PATH_SYNC}").toURL()
                .openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty(com.exo.musicplayer.data.sync.LanSyncProtocol.HEADER_PIN, pin)
            }
            okConn.outputStream.use { it.write(payload) }
            assertEquals(200, okConn.responseCode)
            val responseBody = okConn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            okConn.disconnect()

            val parsed = com.exo.musicplayer.data.sync.LanSyncSnapshot.fromJson(responseBody)
            assertTrue(parsed != null)
            assertEquals("Test Desktop", parsed.deviceName)
            assertEquals(1, parsed.tracks.size)
            assertEquals("Veridis Quo", parsed.tracks.first().title)
            assertEquals("Late Night", parsed.playlists.first().name)
            // 3. Wrong method (GET) and wrong path return 405 and 404 cleanly
            val getConn = (java.net.URI("http://127.0.0.1:$port${com.exo.musicplayer.data.sync.LanSyncProtocol.PATH_SYNC}").toURL()
                .openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
            }
            assertEquals(405, getConn.responseCode)
            getConn.disconnect()

            val notFoundConn = (java.net.URI("http://127.0.0.1:$port/other").toURL()
                .openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            notFoundConn.outputStream.use { it.write("{}".toByteArray()) }
            assertEquals(404, notFoundConn.responseCode)
            notFoundConn.disconnect()
        } finally {
            server.stop()
            assertFalse(server.running)
        }
    }

    @Test
    fun `UnfocusedBackdropMode setting persists, appears in search, and occlusion math works accurately`() {
        val node = java.util.prefs.Preferences.userRoot().node("com/exo/musicplayer/test_unfocused_${System.nanoTime()}")
        try {
            val settings = com.exo.musicplayer.desktop.data.DesktopSettings(node)
            assertEquals("OFF", settings.unfocusedBackdrop)
            settings.unfocusedBackdrop = com.exo.musicplayer.desktop.ui.UnfocusedBackdropMode.WHEN_VISIBLE.name
            assertEquals("WHEN_VISIBLE", settings.unfocusedBackdrop)
            assertEquals(
                com.exo.musicplayer.desktop.ui.UnfocusedBackdropMode.WHEN_VISIBLE,
                com.exo.musicplayer.desktop.ui.UnfocusedBackdropMode.fromName(settings.unfocusedBackdrop)
            )
            assertTrue(com.exo.musicplayer.desktop.ui.findSettings("unfocused").isNotEmpty())
        } finally {
            runCatching { node.removeNode() }
        }

        val target = com.exo.musicplayer.desktop.ui.IntRectBounds(100, 100, 900, 700)
        // Partially covering windows leave Lucense visible
        val partialLeft = com.exo.musicplayer.desktop.ui.IntRectBounds(0, 0, 500, 800)
        assertFalse(com.exo.musicplayer.desktop.ui.WindowVisibility.isRectCoveredByAny(target, listOf(partialLeft)))
        // Full covering window above Lucense hides it completely
        val fullCover = com.exo.musicplayer.desktop.ui.IntRectBounds(0, 0, 1920, 1080)
        assertTrue(com.exo.musicplayer.desktop.ui.WindowVisibility.isRectCoveredByAny(target, listOf(partialLeft, fullCover)))
    }

    @Test
    fun `Slowed preset at 48 kHz stretches smoothly with zero hard clipping`() {
        val rate = 48_000
        val chain = EffectChain(sampleRate = rate).apply {
            speed = com.exo.musicplayer.data.audio.EffectPreset.SLOWED.speed
            pitchSemitones = com.exo.musicplayer.data.audio.EffectPreset.SLOWED.pitchSemitones
        }
        assertTrue(chain.isTimeStretching())

        val engine = PlaybackEngine(rate = rate)
        val totalInputFrames = rate * 2 // 2 seconds of hot near-0 dBFS dual-tone audio
        val blockFrames = 1024
        var producedFrames = 0
        var prevL = 0f
        var maxDelta = 0f
        var sampleIdx = 0

        while (sampleIdx < totalInputFrames) {
            val n = minOf(blockFrames, totalInputFrames - sampleIdx)
            val block = FloatArray(n * 2)
            for (i in 0 until n) {
                val t = (sampleIdx + i).toDouble() / rate
                val v = (0.62 * kotlin.math.sin(2.0 * Math.PI * 110.0 * t) +
                    0.37 * kotlin.math.sin(2.0 * Math.PI * 440.0 * t)).toFloat()
                block[i * 2] = v
                block[i * 2 + 1] = v
            }
            sampleIdx += n
            val out = chain.process(block)
            if (out.isNotEmpty()) {
                engine.toBytes(out)
                var i = 0
                while (i + 1 < out.size) {
                    val l = out[i]
                    assertTrue(l in -1f..1f, "Expected soft-limited sample in [-1, 1], got $l")
                    if (producedFrames > 0) {
                        val diff = kotlin.math.abs(l - prevL)
                        if (diff > maxDelta) maxDelta = diff
                    }
                    prevL = l
                    producedFrames++
                    i += 2
                }
            }
        }

        // Expect zero clipped samples despite hot ~0.99 peak input through resampling + stretching
        assertEquals(0L, engine.clippedSamples)
        // Output duration should match ~1/0.85x stretched input cleanly (~112,941 frames minus trailing tail buffer)
        assertTrue(producedFrames in 104_000..116_000, "Unexpected stretched frame count: $producedFrames")
        // Continuous pitch-synchronous overlap should never produce step clicks (> 0.25 sample jump for 110+440 Hz)
        assertTrue(maxDelta < 0.25f, "Detected sharp phase discontinuity step $maxDelta")
    }

    @Test
    fun `PlaybackEngine rapid play-seek-stop stress test never blocks caller thread and handles no-op setOutputs`() {
        val wav = java.io.File.createTempFile("lucense-stress-", ".wav")
        try {
            // Write a valid 1-second 44.1 kHz stereo 16-bit PCM WAV file.
            val sampleRate = 44_100
            val dataBytes = sampleRate * 4
            java.io.DataOutputStream(wav.outputStream().buffered()).use { out ->
                fun leInt(v: Int) {
                    out.write(v and 0xFF); out.write((v ushr 8) and 0xFF)
                    out.write((v ushr 16) and 0xFF); out.write((v ushr 24) and 0xFF)
                }
                fun leShort(v: Int) {
                    out.write(v and 0xFF); out.write((v ushr 8) and 0xFF)
                }
                out.writeBytes("RIFF"); leInt(36 + dataBytes); out.writeBytes("WAVE")
                out.writeBytes("fmt "); leInt(16); leShort(1); leShort(2)
                leInt(sampleRate); leInt(sampleRate * 4); leShort(4); leShort(16)
                out.writeBytes("data"); leInt(dataBytes)
                out.write(ByteArray(dataBytes))
            }
            val track = com.exo.musicplayer.desktop.library.DesktopTrack(
                file = wav, title = "Stress", artist = "QA", album = null,
                durationMs = 1_000L, trackNumber = null, year = null,
                sizeBytes = wav.length(), lastModifiedMs = wav.lastModified()
            )
            val engine = PlaybackEngine(rate = 44_100)
            // No-op setOutputs transitions (empty -> System default -> System default) must not crash or stall.
            engine.setOutputs(emptyList())
            engine.setOutputs(listOf(DesktopAudioOutput("System default", null)))
            engine.setOutputs(listOf(DesktopAudioOutput("System default", null)))

            var maxCallMs = 0L
            repeat(10) { i ->
                val t0 = System.nanoTime()
                engine.play(track, startMs = (i * 50L) % 500L)
                engine.seekTo((i * 80L) % 800L)
                engine.stop()
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
                if (elapsedMs > maxCallMs) maxCallMs = elapsedMs
            }
            assertTrue(maxCallMs < 200L, "play/seek/stop blocked caller thread for ${maxCallMs}ms")
            engine.release()
        } finally {
            wav.delete()
        }
    }

    @Test
    fun `ReactiveIntensity scales shader luminance monotonically and persists in settings and search`() {
        val prefs = java.util.prefs.Preferences.userRoot().node("lucense-test-intensity-${System.nanoTime()}")
        try {
            val settings = com.exo.musicplayer.desktop.data.DesktopSettings(prefs)
            assertEquals("BALANCED", settings.reactiveIntensity)
            settings.reactiveIntensity = com.exo.musicplayer.desktop.ui.ReactiveIntensity.VIVID.name
            assertEquals(
                com.exo.musicplayer.desktop.ui.ReactiveIntensity.VIVID,
                com.exo.musicplayer.desktop.ui.ReactiveIntensity.fromName(settings.reactiveIntensity)
            )
            assertEquals(
                com.exo.musicplayer.desktop.ui.ReactiveIntensity.BALANCED,
                com.exo.musicplayer.desktop.ui.ReactiveIntensity.fromName("UNKNOWN_VALUE")
            )
            assertTrue(
                com.exo.musicplayer.desktop.ui.settingsIndex.any { it.label == "Reactive intensity" },
                "Reactive intensity should be searchable in Settings"
            )
        } finally {
            prefs.removeNode()
        }

        // Render every reactive SkSL shader at SUBTLE, BALANCED, and VIVID and verify monotonic brightness.
        val w = 160
        val h = 100
        val shaders = listOf(
            "enso" to com.exo.musicplayer.desktop.ui.ReactiveSkslShader.enso!!,
            "eclipse" to com.exo.musicplayer.desktop.ui.ReactiveSkslShader.eclipse!!,
            "hex_grid" to com.exo.musicplayer.desktop.ui.ReactiveSkslShader.hexGrid!!,
            "neon_horizon" to com.exo.musicplayer.desktop.ui.ReactiveSkslShader.neonHorizon!!
        )
        fun avgLuma(shader: com.exo.musicplayer.desktop.ui.ReactiveSkslShader, scale: Float): Double {
            val bmp = org.jetbrains.skia.Bitmap().apply { allocN32Pixels(w, h) }
            val canvas = org.jetbrains.skia.Canvas(bmp)
            canvas.clear(org.jetbrains.skia.Color.makeRGB(12, 12, 18))
            val brush = shader.brush(
                width = w.toFloat(),
                height = h.toFloat(),
                windowWidth = w.toFloat(),
                offsetX = 0f,
                time = 3.5f,
                bass = 0.65f,
                mid = 0.50f,
                treble = 0.40f,
                kick = 0.35f,
                energy = 0.65f,
                color = androidx.compose.ui.graphics.Color(0xFFCBA6F7),
                travel = 0.25f,
                ringAge = 0.25f,
                intensity = scale
            )
            val paint = org.jetbrains.skia.Paint().apply {
                this.shader = brush.createShader(androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat()))
            }
            canvas.drawRect(org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()), paint)
            var sum = 0.0
            for (y in 0 until h step 2) {
                for (x in 0 until w step 2) {
                    val px = bmp.getColor(x, y)
                    sum += ((px ushr 16) and 0xFF) + ((px ushr 8) and 0xFF) + (px and 0xFF)
                }
            }
            return sum / ((w / 2) * (h / 2) * 3.0)
        }
        for ((name, shader) in shaders) {
            val subtle = avgLuma(shader, com.exo.musicplayer.desktop.ui.ReactiveIntensity.SUBTLE.scale)
            val balanced = avgLuma(shader, com.exo.musicplayer.desktop.ui.ReactiveIntensity.BALANCED.scale)
            val vivid = avgLuma(shader, com.exo.musicplayer.desktop.ui.ReactiveIntensity.VIVID.scale)
            assertTrue(
                subtle < balanced && balanced < vivid,
                "$name expected subtle($subtle) < balanced($balanced) < vivid($vivid)"
            )
        }
    }

    @Test
    fun `fullscreenWindowSpec uses EWMH promotion on Linux compositors and full bounds elsewhere`() {
        val screen = java.awt.Rectangle(1920, 0, 2560, 1440)

        val linuxCosmic = fullscreenWindowSpec(isLinux = true, ewmhFullscreen = true, screen = screen)
        assertFalse(linuxCosmic.alwaysOnTop)
        assertTrue(linuxCosmic.useLinuxEwmh)
        assertEquals(androidx.compose.ui.window.WindowPosition(androidx.compose.ui.Alignment.Center), linuxCosmic.position)
        assertTrue(linuxCosmic.size.width.value < screen.width)
        assertTrue(linuxCosmic.size.height.value < screen.height)

        val linuxBare = fullscreenWindowSpec(isLinux = true, ewmhFullscreen = false, screen = screen)
        assertTrue(linuxBare.alwaysOnTop)
        assertFalse(linuxBare.useLinuxEwmh)
        assertEquals(screen.x.toFloat(), (linuxBare.position as androidx.compose.ui.window.WindowPosition.Absolute).x.value, 0.01f)
        assertEquals(screen.width.toFloat(), linuxBare.size.width.value, 0.01f)
        assertEquals(screen.height.toFloat(), linuxBare.size.height.value, 0.01f)

        val windowsSpec = fullscreenWindowSpec(isLinux = false, ewmhFullscreen = true, screen = screen)
        assertTrue(windowsSpec.alwaysOnTop)
        assertFalse(windowsSpec.useLinuxEwmh)
        assertEquals(screen.x.toFloat(), (windowsSpec.position as androidx.compose.ui.window.WindowPosition.Absolute).x.value, 0.01f)
        assertEquals(screen.width.toFloat(), windowsSpec.size.width.value, 0.01f)
        assertEquals(screen.height.toFloat(), windowsSpec.size.height.value, 0.01f)
    }

    @Test
    fun `SystemWakeMonitor ignores Windows scheduling jitter and detects real OS sleep`() {
        // Windows with QueryUnbiasedInterruptTime: thread starved 18s -> unbiased clock also grew 18s -> NOT sleep.
        kotlin.test.assertNull(
            com.exo.musicplayer.desktop.system.SystemWakeMonitor.detectSleepGapMs(
                wallDeltaMs = 18_000L,
                activeDeltaMs = 17_950L,
                hasUnbiasedClock = true
            )
        )
        // Windows real suspend for 45s -> wall grew 47s while unbiased clock only ticked 2s -> 45s sleep gap.
        assertEquals(
            45_000L,
            com.exo.musicplayer.desktop.system.SystemWakeMonitor.detectSleepGapMs(
                wallDeltaMs = 47_000L,
                activeDeltaMs = 2_000L,
                hasUnbiasedClock = true
            )
        )
        // Fallback (no unbiased clock): 14s wall jump with 14s active monotonic time -> NOT sleep.
        kotlin.test.assertNull(
            com.exo.musicplayer.desktop.system.SystemWakeMonitor.detectSleepGapMs(
                wallDeltaMs = 14_000L,
                activeDeltaMs = 14_000L,
                hasUnbiasedClock = false
            )
        )
    }

    @Test
    fun `EffectChain softLimit prevents clipping on resampled and crossfaded peaks`() {
        val engine = PlaybackEngine(rate = 48_000)
        engine.effects.dspBypass = false
        val peakBlock = floatArrayOf(1.08f, -1.05f, 0.5f, -0.5f, 1.15f, -1.12f)
        com.exo.musicplayer.desktop.audio.EffectChain.softLimit(peakBlock)
        engine.toBytes(peakBlock)
        assertEquals(0L, engine.clippedSamples)
        assertTrue(peakBlock.all { it in -1f..1f })
    }
}
