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
}
