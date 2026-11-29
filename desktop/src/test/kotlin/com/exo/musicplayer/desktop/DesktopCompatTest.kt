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
    fun `Bluetooth connect and disconnect settings persist and appear in Settings search`() {
        val node = java.util.prefs.Preferences.userRoot().node("com/exo/musicplayer/test_bt_${System.nanoTime()}")
        try {
            val settings = com.exo.musicplayer.desktop.data.DesktopSettings(node)
            assertEquals("SWITCH_ONLY", settings.bluetoothConnectAction)
            assertEquals("PAUSE", settings.bluetoothDisconnectAction)

            settings.bluetoothConnectAction = "RESUME"
            settings.bluetoothDisconnectAction = "MUTE"
            assertEquals("RESUME", settings.bluetoothConnectAction)
            assertEquals("MUTE", settings.bluetoothDisconnectAction)

            val hits = com.exo.musicplayer.desktop.ui.findSettings("bluetooth")
            assertTrue(hits.any { it.label.contains("connects") })
            assertTrue(hits.any { it.label.contains("disconnects") })
        } finally {
            runCatching { node.removeNode() }
        }
    }
}
