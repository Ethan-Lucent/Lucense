package com.exo.musicplayer.desktop

import com.exo.musicplayer.compat.AudioBackendKind
import com.exo.musicplayer.compat.DesktopEnvironment
import com.exo.musicplayer.compat.DesktopEnvironmentDetector
import com.exo.musicplayer.compat.DisplayServer
import com.exo.musicplayer.compat.PlatformKind
import com.exo.musicplayer.desktop.system.DuckKey
import com.exo.musicplayer.desktop.system.Platform
import com.exo.musicplayer.desktop.system.macos.MacAudioMonitor
import com.exo.musicplayer.desktop.system.macos.MacGlobalHotkey
import com.exo.musicplayer.desktop.system.macos.MacMediaControls
import com.exo.musicplayer.desktop.system.macos.MacNativeBridge
import com.exo.musicplayer.desktop.system.macos.MacPowerManager
import com.exo.musicplayer.desktop.system.macos.MacSystemInfo
import com.exo.musicplayer.desktop.system.Mpris
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MacOsBackendTest {

    @Test
    fun `macos environment and display server detect native Aqua and Quartz Metal`() {
        assertEquals(DesktopEnvironment.MACOS, DesktopEnvironmentDetector.detectDesktop("Mac OS X"))
        assertEquals(DesktopEnvironment.MACOS, DesktopEnvironmentDetector.detectDesktop("Darwin"))
        assertEquals(DisplayServer.QUARTZ, DesktopEnvironmentDetector.detectDisplayServer("Mac OS X"))
        assertEquals(DisplayServer.QUARTZ, DesktopEnvironmentDetector.detectDisplayServer("Darwin"))
        assertEquals("macOS", PlatformKind.MACOS.label)
        assertEquals("CoreAudio", AudioBackendKind.COREAUDIO.label)
    }

    @Test
    fun `every DuckKey maps to a distinct macOS Carbon virtual keycode`() {
        val mapped = DuckKey.entries.map { key ->
            val code = MacGlobalHotkey.macVirtualKeyCode(key.virtualKey)
            assertNotNull(code, "Missing macOS Carbon keycode for DuckKey.${key.name}")
            code
        }
        assertEquals(DuckKey.entries.size, mapped.toSet().size, "Duplicate macOS Carbon keycode mapping")
    }

    @Test
    fun `macos app icon is a valid Apple icns container`() {
        val icns = listOf(
            File("icons/lucense.icns"),
            File("desktop/icons/lucense.icns")
        ).firstOrNull { it.isFile }
        assertNotNull(icns, "desktop/icons/lucense.icns must exist")
        val header = icns.inputStream().use { it.readNBytes(4) }
        assertEquals("icns", String(header, Charsets.US_ASCII))
        assertTrue(icns.length() > 10_000, "lucense.icns should contain multi-resolution Retina icon chunks")
    }

    @Test
    fun `native macOS bridge source exports all Apple framework C ABI entrypoints`() {
        val src = listOf(
            File("native/lucense_macos.mm"),
            File("desktop/native/lucense_macos.mm")
        ).firstOrNull { it.isFile }
        assertNotNull(src, "desktop/native/lucense_macos.mm must exist")
        val text = src.readText()
        for (symbol in listOf(
            "lucense_mac_media_init",
            "lucense_mac_media_update",
            "lucense_mac_media_shutdown",
            "lucense_mac_audio_monitor_start",
            "lucense_mac_audio_monitor_stop",
            "lucense_mac_power_init",
            "lucense_mac_power_set_prevent_sleep",
            "lucense_mac_power_shutdown",
            "lucense_mac_hotkey_bind",
            "lucense_mac_hotkey_unbind",
            "lucense_mac_notify_show",
            "lucense_mac_keychain_set",
            "lucense_mac_keychain_get",
            "lucense_mac_keychain_delete",
            "lucense_mac_os_version",
            "lucense_mac_is_rosetta",
            "lucense_mac_prefers_dark"
        )) {
            assertTrue(symbol in text, "Expected C ABI export $symbol in lucense_macos.mm")
        }
    }

    @Test
    fun `native macOS bridge loads and initializes frameworks cleanly on macOS`() {
        assumeTrue(Platform.isMac, "Runs on macOS hosts only")
        assertTrue(MacNativeBridge.isAvailable, "liblucense-macos.dylib should be compiled and loadable on macOS")

        val version = MacSystemInfo.osVersionString()
        assertTrue(version.isNotBlank(), "NSProcessInfo OS version should be non-blank")
        assertNotNull(MacSystemInfo.prefersDark(), "Appearance query should succeed on macOS")

        val audioMonitor = MacAudioMonitor {}
        assertTrue(audioMonitor.start(), "CoreAudio property listener should start")
        audioMonitor.stop()

        val power = MacPowerManager(onWillSleep = {}, onDidWake = {})
        assertTrue(power.start(), "IOKit/NSWorkspace power manager should start")
        power.setPreventIdleSleep(true, "Lucense unit test")
        power.setPreventIdleSleep(false)
        power.stop()

        val noopActions = object : Mpris.Actions {
            override fun playPause() {}
            override fun play() {}
            override fun pause() {}
            override fun next() {}
            override fun previous() {}
            override fun stop() {}
            override fun seekTo(ms: Long) {}
            override fun positionMs(): Long = 0L
            override fun setShuffle(on: Boolean) {}
            override fun setLoop(status: String) {}
        }
        val media = MacMediaControls(noopActions)
        assertTrue(media.start(), "MediaPlayer Now Playing bridge should start")
        media.update(
            playing = true,
            hasTrack = true,
            canPrevious = true,
            canNext = true,
            title = "Test Track",
            artist = "Test Artist",
            album = "Test Album",
            coverPath = "",
            positionMs = 15_000L,
            durationMs = 180_000L
        )
        media.stop()
    }
}
