package com.exo.musicplayer.compat

/** Host operating system kind. */
enum class PlatformKind(val label: String) {
    ANDROID("Android"),
    LINUX("Linux"),
    WINDOWS("Windows"),
    MACOS("macOS"),
    OTHER("Other")
}

/** Audio output stack backing playback. */
enum class AudioBackendKind(val label: String) {
    AUDIO_TRACK("AudioTrack"),
    AAUDIO("AAudio"),
    OPENSL_ES("OpenSL ES"),
    PIPEWIRE("PipeWire"),
    PULSEAUDIO("PulseAudio"),
    ALSA("ALSA"),
    JACK("JACK"),
    WASAPI_SHARED("WASAPI (Shared)"),
    WASAPI_EXCLUSIVE("WASAPI (Exclusive)"),
    DIRECTSOUND("DirectSound"),
    COREAUDIO("CoreAudio"),
    JAVA_SOUND("Java Sound"),
    UNKNOWN("Unknown")
}

/** Normalized category for an audio output endpoint across Android, Windows, and Linux. */
enum class AudioDeviceKind(val label: String) {
    SPEAKER("Speaker"),
    WIRED_HEADPHONES("Wired headphones"),
    WIRED_HEADSET("Wired headset"),
    BLUETOOTH_A2DP("Bluetooth"),
    BLUETOOTH_LE("Bluetooth LE Audio"),
    USB_DAC("USB DAC"),
    HDMI("HDMI / DisplayPort"),
    DOCK("Dock"),
    HEARING_AID("Hearing aid"),
    UNKNOWN("Audio output")
}

/** One audio output device described in platform-independent terms. */
data class CompatAudioDevice(
    val id: String,
    val name: String,
    val kind: AudioDeviceKind,
    val sampleRatesHz: List<Int> = emptyList(),
    val channelCounts: List<Int> = emptyList(),
    val isDefault: Boolean = false
) {
    /** True when the endpoint advertises high-resolution sample rates (> 48 kHz). */
    val supportsHighRes: Boolean get() = sampleRatesHz.any { it > 48_000 }
}

/**
 * Live signal-chain format report.
 *
 * Bit-perfect is never claimed merely because exclusive mode is on: every stage
 * (exclusive output, DSP bypass, no resampling, unity software volume, zero clipping)
 * must preserve the original samples.
 */
data class AudioFormatStatus(
    val sourceSampleRateHz: Int = 0,
    val outputSampleRateHz: Int = 0,
    val bitDepth: Int = 16,
    val channels: Int = 2,
    val backend: AudioBackendKind = AudioBackendKind.UNKNOWN,
    val exclusive: Boolean = false,
    val dspBypass: Boolean = false,
    val unityVolume: Boolean = false,
    val bufferLatencyMs: Int = 0,
    val clippedSamples: Long = 0L,
    val underruns: Int = 0,
    val lineRecoveries: Int = 0
) {
    val resampled: Boolean
        get() = sourceSampleRateHz > 0 && outputSampleRateHz > 0 && sourceSampleRateHz != outputSampleRateHz

    val isBitPerfectPath: Boolean
        get() = exclusive && dspBypass && unityVolume && !resampled && clippedSamples == 0L && outputSampleRateHz > 0

    fun summary(): String {
        val rate = if (outputSampleRateHz > 0) formatRate(outputSampleRateHz) else "—"
        val parts = buildList {
            add(backend.label)
            add("$rate · ${bitDepth}-bit")
            if (bufferLatencyMs > 0) add("${bufferLatencyMs} ms")
            if (isBitPerfectPath) add("Bit-perfect")
            else if (dspBypass) add("DSP bypass")
            if (resampled) add("Resampled from ${formatRate(sourceSampleRateHz)}")
            if (clippedSamples > 0L) add("$clippedSamples clipped")
        }
        return parts.joinToString(" · ")
    }

    companion object {
        fun formatRate(hz: Int): String =
            if (hz % 1000 == 0) "${hz / 1000} kHz" else "${hz / 1000.0} kHz"
    }
}

/** Runtime capability matrix detected for the current host. */
data class PlatformCapabilities(
    val platform: PlatformKind,
    val mediaSession: Boolean = false,
    val mediaLibraryBrowsing: Boolean = false,
    val backgroundPlayback: Boolean = false,
    val deviceHotplug: Boolean = false,
    val exclusiveAudio: Boolean = false,
    val hardwareSampleRateSwitch: Boolean = false,
    val desktopNotifications: Boolean = false,
    val systemThemeDetection: Boolean = false,
    val traySupport: Boolean = false,
    val suspendRecovery: Boolean = false,
    val usbDacDetection: Boolean = false,
    val bluetoothControls: Boolean = false
)

enum class HealthStatus { OK, WARNING, UNAVAILABLE }

data class HealthCheckItem(
    val name: String,
    val status: HealthStatus,
    val detail: String
)

data class SystemDiagnosticsReport(
    val platform: PlatformKind,
    val osDetail: String,
    val environmentDetail: String,
    val audioBackend: AudioBackendKind,
    val capabilities: PlatformCapabilities,
    val activeDevice: CompatAudioDevice? = null,
    val formatStatus: AudioFormatStatus = AudioFormatStatus(),
    val checks: List<HealthCheckItem> = emptyList()
) {
    val hasWarnings: Boolean get() = checks.any { it.status != HealthStatus.OK }

    fun toPlainText(): String = buildString {
        appendLine("Platform: ${platform.label} ($osDetail)")
        if (environmentDetail.isNotBlank()) appendLine("Environment: $environmentDetail")
        appendLine("Audio backend: ${audioBackend.label}")
        activeDevice?.let { appendLine("Active output: ${it.name} (${it.kind.label})") }
        appendLine("Signal chain: ${formatStatus.summary()}")
        if (checks.isNotEmpty()) {
            appendLine("Health checks:")
            for (c in checks) {
                appendLine("  [${c.status.name}] ${c.name}: ${c.detail}")
            }
        }
    }.trimEnd()
}

// ---- Desktop environment & display server detection (Linux / Windows) --------

enum class DesktopEnvironment(val label: String) {
    GNOME("GNOME"),
    KDE("KDE Plasma"),
    COSMIC("COSMIC"),
    XFCE("XFCE"),
    CINNAMON("Cinnamon"),
    MATE("MATE"),
    LXQT("LXQt"),
    HYPRLAND("Hyprland"),
    SWAY("Sway"),
    WINDOWS("Windows"),
    MACOS("macOS Aqua"),
    GENERIC_FREEDESKTOP("Freedesktop"),
    UNKNOWN("Unknown")
}

enum class DisplayServer(val label: String) {
    WAYLAND("Wayland"),
    X11("X11"),
    WIN32("Win32"),
    QUARTZ("Quartz / Metal"),
    UNKNOWN("Unknown")
}

enum class LinuxPackageFormat(val label: String) {
    FLATPAK("Flatpak"),
    APPIMAGE("AppImage"),
    SNAP("Snap"),
    PACMAN("Arch package"),
    NATIVE("Native")
}

enum class LinuxDistroFamily(val label: String) {
    ARCH("Arch-based"),
    DEBIAN("Debian/Ubuntu"),
    FEDORA("Fedora/RHEL"),
    SUSE("openSUSE"),
    GENERIC("Linux")
}

object DesktopEnvironmentDetector {

    fun detectDesktop(
        osName: String,
        xdgCurrentDesktop: String? = null,
        desktopSession: String? = null
    ): DesktopEnvironment {
        if (osName.startsWith("Windows", ignoreCase = true)) return DesktopEnvironment.WINDOWS
        if (osName.startsWith("Mac", ignoreCase = true) || osName.contains("Darwin", ignoreCase = true)) {
            return DesktopEnvironment.MACOS
        }
        val combined = listOfNotNull(xdgCurrentDesktop, desktopSession)
            .joinToString(":")
            .lowercase()
        return when {
            "cosmic" in combined -> DesktopEnvironment.COSMIC
            "kde" in combined || "plasma" in combined -> DesktopEnvironment.KDE
            "cinnamon" in combined -> DesktopEnvironment.CINNAMON
            "xfce" in combined -> DesktopEnvironment.XFCE
            "mate" in combined -> DesktopEnvironment.MATE
            "lxqt" in combined -> DesktopEnvironment.LXQT
            "hyprland" in combined -> DesktopEnvironment.HYPRLAND
            "sway" in combined -> DesktopEnvironment.SWAY
            "gnome" in combined || "ubuntu" in combined || "pop" in combined -> DesktopEnvironment.GNOME
            combined.isNotBlank() -> DesktopEnvironment.GENERIC_FREEDESKTOP
            else -> DesktopEnvironment.UNKNOWN
        }
    }

    fun detectDisplayServer(
        osName: String,
        xdgSessionType: String? = null,
        waylandDisplay: String? = null,
        x11Display: String? = null
    ): DisplayServer {
        if (osName.startsWith("Windows", ignoreCase = true)) return DisplayServer.WIN32
        if (osName.startsWith("Mac", ignoreCase = true) || osName.contains("Darwin", ignoreCase = true)) {
            return DisplayServer.QUARTZ
        }
        val session = xdgSessionType?.trim()?.lowercase().orEmpty()
        return when {
            session == "wayland" || !waylandDisplay.isNullOrBlank() -> DisplayServer.WAYLAND
            session == "x11" || !x11Display.isNullOrBlank() -> DisplayServer.X11
            else -> DisplayServer.UNKNOWN
        }
    }

    fun detectLinuxPackage(
        flatpakId: String? = null,
        appImagePath: String? = null,
        snapName: String? = null,
        pacmanInstalled: Boolean = false
    ): LinuxPackageFormat = when {
        !flatpakId.isNullOrBlank() -> LinuxPackageFormat.FLATPAK
        !appImagePath.isNullOrBlank() -> LinuxPackageFormat.APPIMAGE
        !snapName.isNullOrBlank() -> LinuxPackageFormat.SNAP
        pacmanInstalled -> LinuxPackageFormat.PACMAN
        else -> LinuxPackageFormat.NATIVE
    }

    /** Parses `/etc/os-release` text into `(LinuxDistroFamily, prettyName)`. */
    fun detectLinuxDistro(osReleaseContent: String?): Pair<LinuxDistroFamily, String?> {
        if (osReleaseContent.isNullOrBlank()) return LinuxDistroFamily.GENERIC to null
        val fields = HashMap<String, String>()
        for (raw in osReleaseContent.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val k = line.substring(0, eq).trim()
            val v = line.substring(eq + 1).trim().removeSurrounding("\"").removeSurrounding("'")
            fields[k] = v
        }
        val id = fields["ID"].orEmpty().lowercase()
        val idLike = fields["ID_LIKE"].orEmpty().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        val pretty = fields["PRETTY_NAME"]?.takeIf { it.isNotBlank() }
            ?: fields["NAME"]?.takeIf { it.isNotBlank() }
        val tokens = listOf(id) + idLike
        val family = when {
            tokens.any {
                it in setOf("arch", "cachyos", "endeavouros", "manjaro", "garuda", "artix", "steamos", "blackarch")
            } -> LinuxDistroFamily.ARCH
            tokens.any { it in setOf("debian", "ubuntu", "pop", "linuxmint", "elementary", "zorin") } ->
                LinuxDistroFamily.DEBIAN
            tokens.any { it in setOf("fedora", "rhel", "centos", "rocky", "almalinux", "nobara") } ->
                LinuxDistroFamily.FEDORA
            tokens.any { it.contains("suse") } -> LinuxDistroFamily.SUSE
            else -> LinuxDistroFamily.GENERIC
        }
        return family to pretty
    }

    /** Infers the Linux audio server from `pactl info` output. */
    fun parseLinuxAudioBackend(pactlInfo: String?): AudioBackendKind {
        val text = pactlInfo.orEmpty().lowercase()
        return when {
            "pipewire" in text -> AudioBackendKind.PIPEWIRE
            "pulseaudio" in text -> AudioBackendKind.PULSEAUDIO
            text.isNotBlank() -> AudioBackendKind.ALSA
            else -> AudioBackendKind.JAVA_SOUND
        }
    }

    /** Classifies a desktop audio output mixer/sink name into a normalized [AudioDeviceKind]. */
    fun classifyDesktopDevice(name: String): AudioDeviceKind {
        val n = name.lowercase()
        return when {
            "bluetooth" in n || "bluez" in n || "a2dp" in n || "airpods" in n || "buds" in n ->
                AudioDeviceKind.BLUETOOTH_A2DP
            "usb" in n || "dac" in n || "focusrite" in n || "fiio" in n || "schiit" in n || "scarlett" in n ->
                AudioDeviceKind.USB_DAC
            "hdmi" in n || "displayport" in n || "dp-" in n -> AudioDeviceKind.HDMI
            "headset" in n -> AudioDeviceKind.WIRED_HEADSET
            "headphone" in n -> AudioDeviceKind.WIRED_HEADPHONES
            "speaker" in n || "analog" in n || "built-in" in n || "alc" in n -> AudioDeviceKind.SPEAKER
            else -> AudioDeviceKind.UNKNOWN
        }
    }
}

// ---- Android OEM compatibility profiles --------------------------------------

enum class AndroidOem(
    val label: String,
    val skinName: String,
    val aggressiveBackgroundKiller: Boolean,
    val guidance: String
) {
    SAMSUNG(
        label = "Samsung",
        skinName = "One UI",
        aggressiveBackgroundKiller = true,
        guidance = "In Settings → Apps → Lucense → Battery, pick Unrestricted (and remove Lucense from Sleeping apps)."
    ),
    XIAOMI(
        label = "Xiaomi / Redmi / POCO",
        skinName = "HyperOS / MIUI",
        aggressiveBackgroundKiller = true,
        guidance = "Enable Autostart for Lucense and set Battery saver to No restrictions in App info."
    ),
    ONEPLUS(
        label = "OnePlus",
        skinName = "OxygenOS",
        aggressiveBackgroundKiller = true,
        guidance = "In App info → Battery usage, enable Allow background activity and Allow auto-launch."
    ),
    OPPO(
        label = "Oppo / Realme",
        skinName = "ColorOS",
        aggressiveBackgroundKiller = true,
        guidance = "In App info → Battery usage, turn on Allow foreground and background activity plus Auto-launch."
    ),
    VIVO(
        label = "Vivo / iQOO",
        skinName = "Funtouch OS / OriginOS",
        aggressiveBackgroundKiller = true,
        guidance = "In App info → Battery, select Unrestricted and allow background power consumption."
    ),
    HUAWEI(
        label = "Huawei / Honor",
        skinName = "EMUI / MagicOS",
        aggressiveBackgroundKiller = true,
        guidance = "In Settings → Battery → App launch, switch Lucense to Manage manually and allow Auto-launch and Run in background."
    ),
    GOOGLE(
        label = "Google Pixel",
        skinName = "Pixel Android",
        aggressiveBackgroundKiller = false,
        guidance = "Allow unrestricted battery usage if playback pauses after long screen-off periods."
    ),
    GENERIC(
        label = "Android",
        skinName = "Stock Android",
        aggressiveBackgroundKiller = false,
        guidance = "Allow Lucense to run unrestricted in the background so Android won't stop playback with the screen off."
    )
}

object OemCompatibility {

    fun detect(manufacturer: String?, brand: String? = null): AndroidOem {
        val m = listOfNotNull(manufacturer, brand).joinToString(" ").lowercase()
        return when {
            "samsung" in m -> AndroidOem.SAMSUNG
            "xiaomi" in m || "redmi" in m || "poco" in m -> AndroidOem.XIAOMI
            "oneplus" in m -> AndroidOem.ONEPLUS
            "oppo" in m || "realme" in m -> AndroidOem.OPPO
            "vivo" in m || "iqoo" in m -> AndroidOem.VIVO
            "huawei" in m || "honor" in m -> AndroidOem.HUAWEI
            "google" in m -> AndroidOem.GOOGLE
            else -> AndroidOem.GENERIC
        }
    }
}

// ---- Audio output device connect / disconnect policy ------------------------

/** What Lucense should do when a new audio output device connects (Bluetooth, USB DAC, headphones, HDMI). */
enum class AudioDeviceConnectAction(val label: String, val description: String) {
    DO_NOTHING(
        "Keep as is",
        "Leave playback and output selection unchanged when a new audio device connects."
    ),
    SWITCH_ONLY(
        "Switch output",
        "Route audio to the new device (headphones, USB DAC, Bluetooth, HDMI) without starting playback."
    ),
    RESUME(
        "Resume playback",
        "Switch to the new audio device and automatically resume the current song."
    );

    companion object {
        fun fromName(name: String?): AudioDeviceConnectAction =
            entries.firstOrNull { it.name == name } ?: SWITCH_ONLY
    }
}

/** What Lucense should do when an audio output device disconnects. */
enum class AudioDeviceDisconnectAction(val label: String, val description: String) {
    PAUSE(
        "Pause",
        "Pause playback immediately so audio does not jump to your speakers."
    ),
    KEEP_PLAYING(
        "Keep playing",
        "Continue playback through the fallback speaker or output device."
    ),
    MUTE(
        "Mute",
        "Keep the song advancing silently until you unmute or reconnect an audio device."
    );

    companion object {
        fun fromName(name: String?): AudioDeviceDisconnectAction =
            entries.firstOrNull { it.name == name } ?: PAUSE
    }
}

/** Difference between two snapshots of connected audio output device identifiers. */
data class AudioDeviceDelta(
    val connected: Set<String> = emptySet(),
    val disconnected: Set<String> = emptySet()
) {
    val hasChanges: Boolean get() = connected.isNotEmpty() || disconnected.isNotEmpty()
}

object AudioDeviceTracker {
    /**
     * Computes newly connected and disconnected audio device IDs between
     * [previous] and [current]. Returns an empty delta when [previous] is null
     * (initial startup snapshot) so launching with headphones or a DAC already
     * plugged in never triggers a spurious connect action.
     */
    fun diff(previous: Set<String>?, current: Set<String>): AudioDeviceDelta {
        if (previous == null) return AudioDeviceDelta()
        return AudioDeviceDelta(
            connected = current - previous,
            disconnected = previous - current
        )
    }
}

// ---- Unified compatibility interfaces ----------------------------------------

interface IAudioDeviceManager {
    fun listDevices(): List<CompatAudioDevice>
    fun activeDevice(): CompatAudioDevice?
}

interface ISystemThemeProvider {
    /** True dark, false light, null if the host didn't report a preference. */
    fun systemPrefersDark(): Boolean?
}

interface SystemCompatibilityFacade {
    val capabilities: PlatformCapabilities
    val audioDevices: IAudioDeviceManager
    val systemTheme: ISystemThemeProvider
    fun diagnostics(): SystemDiagnosticsReport
}
