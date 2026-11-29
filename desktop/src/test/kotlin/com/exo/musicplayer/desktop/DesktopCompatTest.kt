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
                color = androidx.compose.ui.graphics.Color(0xFFB885F8)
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
}
