package com.exo.musicplayer.compat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SystemCompatibilityTest {

    @Test
    fun `bit-perfect path is only true when the full chain preserves original samples`() {
        val bitPerfect = AudioFormatStatus(
            sourceSampleRateHz = 96_000,
            outputSampleRateHz = 96_000,
            bitDepth = 24,
            channels = 2,
            backend = AudioBackendKind.WASAPI_EXCLUSIVE,
            exclusive = true,
            dspBypass = true,
            unityVolume = true,
            clippedSamples = 0L
        )
        assertTrue(bitPerfect.isBitPerfectPath)
        assertFalse(bitPerfect.resampled)
        assertTrue("Bit-perfect" in bitPerfect.summary())

        // Exclusive alone is NOT bit-perfect if resampled, DSP is active, volume != 100%, or clipped.
        assertFalse(bitPerfect.copy(outputSampleRateHz = 48_000).isBitPerfectPath)
        assertFalse(bitPerfect.copy(dspBypass = false).isBitPerfectPath)
        assertFalse(bitPerfect.copy(unityVolume = false).isBitPerfectPath)
        assertFalse(bitPerfect.copy(clippedSamples = 3).isBitPerfectPath)
        assertFalse(bitPerfect.copy(exclusive = false).isBitPerfectPath)
    }

    @Test
    fun `detects all major Android OEM skins`() {
        assertEquals(AndroidOem.SAMSUNG, OemCompatibility.detect("samsung", "samsung"))
        assertEquals(AndroidOem.XIAOMI, OemCompatibility.detect("Xiaomi", "Redmi"))
        assertEquals(AndroidOem.XIAOMI, OemCompatibility.detect("Xiaomi", "POCO"))
        assertEquals(AndroidOem.ONEPLUS, OemCompatibility.detect("OnePlus"))
        assertEquals(AndroidOem.OPPO, OemCompatibility.detect("OPPO"))
        assertEquals(AndroidOem.OPPO, OemCompatibility.detect("realme"))
        assertEquals(AndroidOem.VIVO, OemCompatibility.detect("vivo"))
        assertEquals(AndroidOem.HUAWEI, OemCompatibility.detect("HUAWEI"))
        assertEquals(AndroidOem.GOOGLE, OemCompatibility.detect("Google"))
        assertEquals(AndroidOem.GENERIC, OemCompatibility.detect("Fairphone"))
    }

    @Test
    fun `detects Linux desktop environments, display servers, package formats, and audio backends`() {
        assertEquals(DesktopEnvironment.GNOME, DesktopEnvironmentDetector.detectDesktop("Linux", "pop:GNOME"))
        assertEquals(DesktopEnvironment.KDE, DesktopEnvironmentDetector.detectDesktop("Linux", "KDE"))
        assertEquals(DesktopEnvironment.COSMIC, DesktopEnvironmentDetector.detectDesktop("Linux", "COSMIC"))
        assertEquals(DesktopEnvironment.XFCE, DesktopEnvironmentDetector.detectDesktop("Linux", "XFCE"))
        assertEquals(DesktopEnvironment.WINDOWS, DesktopEnvironmentDetector.detectDesktop("Windows 11"))

        assertEquals(DisplayServer.WAYLAND, DesktopEnvironmentDetector.detectDisplayServer("Linux", "wayland", "wayland-0", ":0"))
        assertEquals(DisplayServer.X11, DesktopEnvironmentDetector.detectDisplayServer("Linux", "x11", null, ":0"))
        assertEquals(DisplayServer.WIN32, DesktopEnvironmentDetector.detectDisplayServer("Windows 11"))

        assertEquals(LinuxPackageFormat.FLATPAK, DesktopEnvironmentDetector.detectLinuxPackage(flatpakId = "com.exo.Lucense"))
        assertEquals(LinuxPackageFormat.APPIMAGE, DesktopEnvironmentDetector.detectLinuxPackage(appImagePath = "/tmp/Lucense.AppImage"))
        assertEquals(LinuxPackageFormat.PACMAN, DesktopEnvironmentDetector.detectLinuxPackage(pacmanInstalled = true))
        assertEquals(LinuxPackageFormat.NATIVE, DesktopEnvironmentDetector.detectLinuxPackage())

        val cachy = DesktopEnvironmentDetector.detectLinuxDistro(
            "NAME=\"CachyOS Linux\"\nPRETTY_NAME=\"CachyOS\"\nID=cachyos\nID_LIKE=arch\n"
        )
        assertEquals(LinuxDistroFamily.ARCH, cachy.first)
        assertEquals("CachyOS", cachy.second)

        assertEquals(
            LinuxDistroFamily.ARCH,
            DesktopEnvironmentDetector.detectLinuxDistro("ID=endeavouros\nID_LIKE=arch\n").first
        )
        assertEquals(
            LinuxDistroFamily.ARCH,
            DesktopEnvironmentDetector.detectLinuxDistro("ID=manjaro\nID_LIKE=arch\n").first
        )
        assertEquals(
            LinuxDistroFamily.DEBIAN,
            DesktopEnvironmentDetector.detectLinuxDistro("ID=ubuntu\nID_LIKE=debian\n").first
        )
        assertEquals(
            LinuxDistroFamily.FEDORA,
            DesktopEnvironmentDetector.detectLinuxDistro("ID=fedora\n").first
        )

        assertEquals(
            AudioBackendKind.PIPEWIRE,
            DesktopEnvironmentDetector.parseLinuxAudioBackend("Server Name: PulseAudio (on PipeWire 1.0.5)")
        )
        assertEquals(
            AudioBackendKind.PULSEAUDIO,
            DesktopEnvironmentDetector.parseLinuxAudioBackend("Server Name: pulseaudio")
        )
    }

    @Test
    fun `classifies desktop audio device names accurately`() {
        assertEquals(AudioDeviceKind.USB_DAC, DesktopEnvironmentDetector.classifyDesktopDevice("FiiO K7 USB Audio"))
        assertEquals(AudioDeviceKind.BLUETOOTH_A2DP, DesktopEnvironmentDetector.classifyDesktopDevice("Sony WH-1000XM5 (BlueZ A2DP)"))
        assertEquals(AudioDeviceKind.HDMI, DesktopEnvironmentDetector.classifyDesktopDevice("HDMI / DisplayPort 2"))
        assertEquals(AudioDeviceKind.SPEAKER, DesktopEnvironmentDetector.classifyDesktopDevice("Built-in Analog Stereo Speaker"))
    }

    @Test
    fun `AudioDeviceTracker ignores initial snapshot and detects connect and disconnect for any output`() {
        val initial = AudioDeviceTracker.diff(null, setOf("usb:fiio-k7"))
        assertFalse(initial.hasChanges)

        val connected = AudioDeviceTracker.diff(setOf("usb:fiio-k7"), setOf("usb:fiio-k7", "bluez:airpods"))
        assertEquals(setOf("bluez:airpods"), connected.connected)
        assertTrue(connected.disconnected.isEmpty())

        val disconnected = AudioDeviceTracker.diff(setOf("usb:fiio-k7", "bluez:airpods"), setOf("usb:fiio-k7"))
        assertTrue(disconnected.connected.isEmpty())
        assertEquals(setOf("bluez:airpods"), disconnected.disconnected)

        assertEquals(AudioDeviceConnectAction.SWITCH_ONLY, AudioDeviceConnectAction.fromName("unknown"))
        assertEquals(AudioDeviceConnectAction.RESUME, AudioDeviceConnectAction.fromName("RESUME"))
        assertEquals(AudioDeviceDisconnectAction.PAUSE, AudioDeviceDisconnectAction.fromName(null))
        assertEquals(AudioDeviceDisconnectAction.MUTE, AudioDeviceDisconnectAction.fromName("MUTE"))
    }
}
