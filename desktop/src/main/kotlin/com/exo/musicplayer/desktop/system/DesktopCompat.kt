package com.exo.musicplayer.desktop.system

import com.exo.musicplayer.compat.AudioBackendKind
import com.exo.musicplayer.compat.AudioDeviceKind
import com.exo.musicplayer.compat.AudioFormatStatus
import com.exo.musicplayer.compat.CompatAudioDevice
import com.exo.musicplayer.compat.DesktopEnvironment
import com.exo.musicplayer.compat.DesktopEnvironmentDetector
import com.exo.musicplayer.compat.DisplayServer
import com.exo.musicplayer.compat.HealthCheckItem
import com.exo.musicplayer.compat.HealthStatus
import com.exo.musicplayer.compat.IAudioDeviceManager
import com.exo.musicplayer.compat.ISystemThemeProvider
import com.exo.musicplayer.compat.LinuxPackageFormat
import com.exo.musicplayer.compat.PlatformCapabilities
import com.exo.musicplayer.compat.PlatformKind
import com.exo.musicplayer.compat.SystemCompatibilityFacade
import com.exo.musicplayer.compat.SystemDiagnosticsReport
import com.exo.musicplayer.desktop.audio.AudioDevices
import com.exo.musicplayer.desktop.audio.DesktopAudioOutput
import com.exo.musicplayer.desktop.audio.PlaybackEngine
import com.exo.musicplayer.desktop.audio.WindowsWasapi
import com.exo.musicplayer.desktop.data.AppDirs
import com.exo.musicplayer.desktop.data.ToolPaths
import com.sun.jna.Native
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.ptr.LongByReference
import com.sun.jna.win32.StdCallLibrary
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Watches for audio output additions, removals, and default-sink changes so
 * plugging in headphones, Bluetooth earbuds, or a USB DAC updates the output
 * list and recovers active playback without restarting Lucense.
 */
class DesktopAudioHotplugMonitor(
    private val onDevicesChanged: (defaultSinkChanged: Boolean) -> Unit
) {
    private val running = AtomicBoolean(false)
    @Volatile private var worker: Thread? = null
    @Volatile private var process: Process? = null
    @Volatile private var macMonitor: com.exo.musicplayer.desktop.system.macos.MacAudioMonitor? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        if (Platform.isMac) {
            val native = com.exo.musicplayer.desktop.system.macos.MacAudioMonitor(onDevicesChanged)
            if (native.start()) {
                macMonitor = native
                return
            }
        }
        worker = thread(name = "lucense-audio-hotplug", isDaemon = true, priority = Thread.MIN_PRIORITY) {
            if (Platform.isLinux && tryLinuxPactlSubscribe()) {
                return@thread
            }
            pollLoop()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        macMonitor?.stop()
        macMonitor = null
        runCatching { process?.destroyForcibly() }
        process = null
        worker?.interrupt()
        worker = null
    }

    /**
     * Subscribes to PipeWire / PulseAudio sink and server events via `pactl subscribe`.
     * Returns true if the stream ran until stopped, false to fall back to polling.
     */
    private fun tryLinuxPactlSubscribe(): Boolean {
        val started = runCatching {
            ProcessBuilder("pactl", "subscribe")
                .redirectErrorStream(true)
                .start()
        }.getOrNull() ?: return false
        process = started
        val lastFired = AtomicLong(0L)
        var lastDefaultSink = runProcess("pactl", "get-default-sink")
        return try {
            BufferedReader(InputStreamReader(started.inputStream)).use { reader ->
                while (running.get()) {
                    val line = reader.readLine() ?: break
                    val lower = line.lowercase()
                    val isSinkEvent = " on sink " in lower || " on card " in lower
                    val isServerEvent = " on server " in lower
                    if (!isSinkEvent && !isServerEvent) continue
                    // Routine PipeWire volume/metadata changes fire 'change' on sink/server continuously;
                    // only reopen the playing stream if a device appeared/disappeared or the default sink moved.
                    val topologyChange = "new" in lower || "remove" in lower
                    var defaultMoved = false
                    var nextDefaultSink: String? = null
                    if (isServerEvent && !topologyChange) {
                        val currentDefault = runProcess("pactl", "get-default-sink")
                        if (currentDefault != null && currentDefault != lastDefaultSink) {
                            nextDefaultSink = currentDefault
                            defaultMoved = true
                        } else {
                            continue
                        }
                    } else if (isSinkEvent && !topologyChange) {
                        continue
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastFired.get() >= DEBOUNCE_MS) {
                        lastFired.set(now)
                        if (nextDefaultSink != null) {
                            lastDefaultSink = nextDefaultSink
                        } else if (topologyChange) {
                            runProcess("pactl", "get-default-sink")?.let { lastDefaultSink = it }
                        }
                        runCatching { onDevicesChanged(topologyChange || defaultMoved) }
                    }
                }
            }
            !running.get()
        } catch (_: Throwable) {
            !running.get()
        } finally {
            runCatching { started.destroyForcibly() }
            if (process === started) process = null
        }
    }

    private fun pollLoop() {
        val useWasapi = Platform.isWindows && WindowsWasapi.isAvailable()
        var lastNames: Set<String> = readDeviceKeys(useWasapi) ?: emptySet()
        while (running.get()) {
            try {
                Thread.sleep(POLL_INTERVAL_MS)
            } catch (_: InterruptedException) {
                break
            }
            if (!running.get()) break
            val current = readDeviceKeys(useWasapi) ?: continue
            if (current != lastNames) {
                lastNames = current
                // On Windows, poll only notifies controller when active devices change; let refreshOutputs decide if reopen is needed.
                runCatching { onDevicesChanged(false) }
            }
        }
    }

    private fun readDeviceKeys(useWasapi: Boolean): Set<String>? = runCatching {
        if (useWasapi) {
            WindowsWasapi.listDevices().mapTo(HashSet()) { it.id }
        } else {
            // Lightweight mixer-name set check: avoid instantiating every DirectSound Mixer
            // every few seconds (which contends with active audio) and ignore benign order jitter.
            javax.sound.sampled.AudioSystem.getMixerInfo().mapTo(HashSet()) { it.name }
        }
    }.getOrNull()

    private companion object {
        const val DEBOUNCE_MS = 500L
        const val POLL_INTERVAL_MS = 10_000L
    }
}

/**
 * Detects system suspend/hibernate resume across both Linux and Windows by
 * comparing wall-clock progression against a short daemon sleep.
 *
 * When a laptop wakes from sleep, PipeWire/ALSA/DirectSound handles can remain
 * silently wedged until reopened; firing [onWake] lets the controller refresh
 * devices and cleanly reopen the active output line.
 */
class SystemWakeMonitor(
    private val onWake: (gapMs: Long) -> Unit
) {
    private val running = AtomicBoolean(false)
    @Volatile private var worker: Thread? = null

    private interface Kernel32Time : StdCallLibrary {
        fun QueryUnbiasedInterruptTime(unbiasedTime: LongByReference): Boolean
    }

    private val kernel32: Kernel32Time? by lazy {
        if (!Platform.isWindows) null
        else runCatching { Native.load("kernel32", Kernel32Time::class.java) }.getOrNull()
    }

    private fun readUnbiasedMs(): Long? {
        val lib = kernel32 ?: return null
        val ref = LongByReference()
        if (!runCatching { lib.QueryUnbiasedInterruptTime(ref) }.getOrDefault(false)) return null
        return ref.value / 10_000L
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        worker = thread(name = "lucense-wake-monitor", isDaemon = true, priority = Thread.NORM_PRIORITY) {
            var lastWall = System.currentTimeMillis()
            var lastUnbiased = readUnbiasedMs()
            var lastMonoMs = System.nanoTime() / 1_000_000L
            var lastWakeAt = 0L
            while (running.get()) {
                try {
                    Thread.sleep(TICK_MS)
                } catch (_: InterruptedException) {
                    break
                }
                if (!running.get()) break
                val wall = System.currentTimeMillis()
                val unbiased = readUnbiasedMs()
                val monoMs = System.nanoTime() / 1_000_000L

                val wallDelta = wall - lastWall
                val hasUnbiased = unbiased != null && lastUnbiased != null
                val activeDelta = if (hasUnbiased) unbiased!! - lastUnbiased!! else monoMs - lastMonoMs

                lastWall = wall
                lastUnbiased = unbiased
                lastMonoMs = monoMs

                val gap = detectSleepGapMs(wallDelta, activeDelta, hasUnbiased)
                if (gap != null && wall - lastWakeAt >= COOLDOWN_MS) {
                    lastWakeAt = wall
                    runCatching { onWake(gap) }
                }
            }
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        worker?.interrupt()
        worker = null
    }

    internal companion object {
        const val TICK_MS = 2_000L
        const val WAKE_THRESHOLD_MS = 10_000L
        const val FALLBACK_WALL_THRESHOLD_MS = 60_000L
        const val COOLDOWN_MS = 15_000L

        /**
         * Returns the detected sleep duration in ms, or null if the elapsed interval reflects
         * normal thread scheduling delay rather than OS suspend/hibernate.
         *
         * On Windows, [hasUnbiasedClock] is true when `QueryUnbiasedInterruptTime` is available:
         * unbiased interrupt time pauses during sleep/hibernate/Modern Standby but keeps ticking
         * during CPU or E-core scheduling delays, so `wallDeltaMs - activeDeltaMs` isolates actual
         * OS sleep and never false-triggers on background scheduling jitter.
         */
        internal fun detectSleepGapMs(
            wallDeltaMs: Long,
            activeDeltaMs: Long,
            hasUnbiasedClock: Boolean
        ): Long? {
            if (wallDeltaMs <= 0L) return null
            val drift = wallDeltaMs - activeDeltaMs.coerceAtLeast(0L)
            return if (hasUnbiasedClock) {
                drift.takeIf { it >= WAKE_THRESHOLD_MS }
            } else {
                when {
                    drift >= WAKE_THRESHOLD_MS -> maxOf(wallDeltaMs, drift)
                    wallDeltaMs >= FALLBACK_WALL_THRESHOLD_MS -> wallDeltaMs
                    else -> null
                }
            }
        }
    }
}

/** Reads the host OS dark/light preference on Windows 10/11 and Linux desktops. */
class DesktopSystemThemeProvider : ISystemThemeProvider {

    override fun systemPrefersDark(): Boolean? = when {
        Platform.isWindows -> windowsPrefersDark()
        Platform.isLinux -> linuxPrefersDark()
        Platform.isMac -> macPrefersDark()
        else -> null
    }

    private fun macPrefersDark(): Boolean? =
        com.exo.musicplayer.desktop.system.macos.MacSystemInfo.prefersDark()

    private fun windowsPrefersDark(): Boolean? = runCatching {
        val value = Advapi32Util.registryGetIntValue(
            WinReg.HKEY_CURRENT_USER,
            "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
            "AppsUseLightTheme"
        )
        value == 0
    }.getOrNull()

    private fun linuxPrefersDark(): Boolean? {
        // Freedesktop XDG Desktop Portal standard (works across GNOME, KDE, COSMIC, Hyprland, Flatpak).
        val portal = runProcess(
            "dbus-send", "--session", "--print-reply=literal",
            "--dest=org.freedesktop.portal.Desktop",
            "/org/freedesktop/portal/desktop",
            "org.freedesktop.portal.Settings.Read",
            "string:org.freedesktop.appearance",
            "string:color-scheme"
        )
        if (portal != null) {
            val match = Regex("uint32\\s+(\\d+)").find(portal)?.groupValues?.get(1)?.toIntOrNull()
            if (match == 1) return true
            if (match == 2) return false
        }
        // Fallback for GNOME / GTK desktops without portal running.
        val gnome = runProcess("gsettings", "get", "org.gnome.desktop.interface", "color-scheme")?.lowercase()
        if (gnome != null) {
            if ("dark" in gnome) return true
            if ("light" in gnome || "default" in gnome) return false
        }
        // Fallback for KDE Plasma when xdg-desktop-portal is unavailable.
        kdeGlobalsPrefersDark()?.let { return it }
        return null
    }

    private fun kdeGlobalsPrefersDark(): Boolean? = runCatching {
        val home = System.getProperty("user.home") ?: return@runCatching null
        val file = java.io.File(home, ".config/kdeglobals")
        if (!file.isFile) return@runCatching null
        var inWindowColors = false
        var colorScheme: String? = null
        var bgLuminance: Double? = null
        for (raw in file.readLines()) {
            val line = raw.trim()
            if (line.startsWith("[")) {
                inWindowColors = line.equals("[Colors:Window]", ignoreCase = true)
                continue
            }
            if (line.startsWith("ColorScheme=", ignoreCase = true)) {
                colorScheme = line.substringAfter('=').trim()
            } else if (inWindowColors && line.startsWith("BackgroundNormal=", ignoreCase = true)) {
                val rgb = line.substringAfter('=').split(',').mapNotNull { it.trim().toIntOrNull() }
                if (rgb.size >= 3) {
                    bgLuminance = 0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2]
                }
            }
        }
        if (bgLuminance != null) return@runCatching bgLuminance < 128.0
        val scheme = colorScheme?.lowercase() ?: return@runCatching null
        when {
            "dark" in scheme -> true
            "light" in scheme -> false
            else -> null
        }
    }.getOrNull()
}

/**
 * Desktop implementation of [SystemCompatibilityFacade] for Linux and Windows.
 */
class DesktopCompatibilityFacade(
    private val engine: PlaybackEngine,
    private val outputsProvider: () -> List<DesktopAudioOutput>,
    private val selectedOutputsProvider: () -> List<String>,
    private val mediaKeysActive: () -> Boolean,
    private val ignoreExternalPause: () -> Boolean,
    private val smtcActive: () -> Boolean = { false },
    private val macMediaActive: () -> Boolean = { false }
) : SystemCompatibilityFacade {

    val desktopEnvironment: DesktopEnvironment = DesktopEnvironmentDetector.detectDesktop(
        osName = System.getProperty("os.name").orEmpty(),
        xdgCurrentDesktop = System.getenv("XDG_CURRENT_DESKTOP"),
        desktopSession = System.getenv("DESKTOP_SESSION")
    )

    val displayServer: DisplayServer = DesktopEnvironmentDetector.detectDisplayServer(
        osName = System.getProperty("os.name").orEmpty(),
        xdgSessionType = System.getenv("XDG_SESSION_TYPE"),
        waylandDisplay = System.getenv("WAYLAND_DISPLAY"),
        x11Display = System.getenv("DISPLAY")
    )

    private val linuxDistroInfo: Pair<com.exo.musicplayer.compat.LinuxDistroFamily, String?> by lazy {
        if (!Platform.isLinux) com.exo.musicplayer.compat.LinuxDistroFamily.GENERIC to null
        else {
            val content = runCatching { java.io.File("/etc/os-release").readText() }.getOrNull()
            DesktopEnvironmentDetector.detectLinuxDistro(content)
        }
    }

    val linuxDistroFamily: com.exo.musicplayer.compat.LinuxDistroFamily
        get() = linuxDistroInfo.first

    val linuxDistroName: String?
        get() = linuxDistroInfo.second

    private val linuxSniTray: Boolean by lazy {
        Platform.isLinux && LinuxTray.isWatcherAvailable()
    }

    val linuxPackage: LinuxPackageFormat = DesktopEnvironmentDetector.detectLinuxPackage(
        flatpakId = System.getenv("FLATPAK_ID"),
        appImagePath = System.getenv("APPIMAGE"),
        snapName = System.getenv("SNAP_NAME"),
        pacmanInstalled = Platform.isLinux && runCatching {
            java.io.File("/var/lib/pacman/local").listFiles { f ->
                f.isDirectory && f.name.startsWith("lucense")
            }?.isNotEmpty() == true
        }.getOrDefault(false)
    )

    private val cachedBackend: AudioBackendKind by lazy { detectAudioBackend() }

    val audioBackend: AudioBackendKind get() = cachedBackend

    override val systemTheme: ISystemThemeProvider = DesktopSystemThemeProvider()

    override val capabilities: PlatformCapabilities = PlatformCapabilities(
        platform = when {
            Platform.isWindows -> PlatformKind.WINDOWS
            Platform.isLinux -> PlatformKind.LINUX
            Platform.isMac -> PlatformKind.MACOS
            else -> PlatformKind.OTHER
        },
        mediaSession = Platform.isLinux || Platform.isWindows || Platform.isMac,
        mediaLibraryBrowsing = false,
        backgroundPlayback = true,
        deviceHotplug = true,
        exclusiveAudio = false,
        hardwareSampleRateSwitch = Platform.isLinux,
        desktopNotifications = Platform.isLinux || Platform.isWindows || Platform.isMac,
        systemThemeDetection = Platform.isWindows || Platform.isLinux || Platform.isMac,
        traySupport = linuxSniTray || runCatching { java.awt.SystemTray.isSupported() }.getOrDefault(false),
        suspendRecovery = true,
        usbDacDetection = true,
        bluetoothControls = Platform.isLinux || Platform.isWindows || Platform.isMac
    )

    override val audioDevices: IAudioDeviceManager = object : IAudioDeviceManager {
        override fun listDevices(): List<CompatAudioDevice> =
            outputsProvider().map { it.toCompatDevice() }

        override fun activeDevice(): CompatAudioDevice? {
            val selected = selectedOutputsProvider().firstOrNull()
            val all = outputsProvider()
            val chosen = all.firstOrNull { it.name == selected } ?: all.firstOrNull()
            return chosen?.toCompatDevice()
        }
    }

    fun formatStatus(): AudioFormatStatus = engine.formatStatus(audioBackend)

    /**
     * Returns identifiers for currently connected audio output devices
     * (Bluetooth, USB DACs, wired headphones/headsets, HDMI/DisplayPort sinks, etc.).
     *
     * On Windows, output endpoints appear directly as Java Sound mixers.
     * On Linux (PipeWire/PulseAudio), Java Sound often exposes only a generic
     * "default" sink, so we also inspect `pactl list short sinks` for real sinks.
     */
    fun detectAudioDeviceIds(outputs: List<DesktopAudioOutput>): Set<String> = buildSet {
        outputs.forEach { out ->
            if (!out.isDefault) {
                add("mixer:${out.name}")
            }
        }
        if (Platform.isLinux) {
            val sinks = runProcess("pactl", "list", "short", "sinks")
            sinks?.lineSequence()?.forEach { line ->
                val cols = line.trim().split(Regex("\\s+"))
                val sinkName = cols.getOrNull(1).orEmpty()
                if (sinkName.isNotBlank() &&
                    !sinkName.equals("auto_null", ignoreCase = true) &&
                    !sinkName.endsWith(".monitor", ignoreCase = true)
                ) {
                    add("pactl:$sinkName")
                }
            }
        }
    }

    override fun diagnostics(): SystemDiagnosticsReport {
        val status = formatStatus()
        val active = audioDevices.activeDevice()
        val allDevices = audioDevices.listDevices()
        val darkPref = systemTheme.systemPrefersDark()
        val ffmpegOk = ToolPaths.ffmpeg.isFile || isOnPath("ffmpeg")
        val ytdlpOk = ToolPaths.ytDlp.isFile || isOnPath("yt-dlp")
        val dataWritable = AppDirs.root.isDirectory && AppDirs.root.canWrite()

        val envParts = buildList {
            if (Platform.isLinux) linuxDistroName?.let { add(it) }
            add(desktopEnvironment.label)
            add(displayServer.label)
            if (Platform.isLinux) add(linuxPackage.label)
            if (Platform.isMac) add(com.exo.musicplayer.desktop.system.macos.MacSystemInfo.architectureLabel())
            darkPref?.let { add(if (it) "System dark mode" else "System light mode") }
        }.joinToString(" · ")

        val checks = buildList {
            add(
                HealthCheckItem(
                    name = "Audio backend",
                    status = if (audioBackend == AudioBackendKind.UNKNOWN) HealthStatus.WARNING else HealthStatus.OK,
                    detail = "${audioBackend.label} @ ${AudioFormatStatus.formatRate(engine.rate)} (${allDevices.size} output${if (allDevices.size == 1) "" else "s"})"
                )
            )
            add(
                HealthCheckItem(
                    name = "Signal chain",
                    status = when {
                        status.clippedSamples > 0L -> HealthStatus.WARNING
                        status.underruns > 0 || status.lineRecoveries > 0 -> HealthStatus.WARNING
                        else -> HealthStatus.OK
                    },
                    detail = buildString {
                        append(status.summary())
                        if (status.underruns > 0) append(" · ${status.underruns} underrun${if (status.underruns == 1) "" else "s"}")
                        if (status.lineRecoveries > 0) append(" · ${status.lineRecoveries} auto-recover${if (status.lineRecoveries == 1) "y" else "ies"}")
                    }
                )
            )
            add(
                HealthCheckItem(
                    name = when {
                        Platform.isLinux -> "MPRIS & media keys"
                        Platform.isMac -> "macOS Now Playing & media controls"
                        smtcActive() -> "Windows SMTC & media controls"
                        else -> "Media keys"
                    },
                    status = if (mediaKeysActive() || smtcActive() || macMediaActive()) HealthStatus.OK else HealthStatus.WARNING,
                    detail = buildString {
                        append(if (mediaKeysActive() || smtcActive() || macMediaActive()) "Enabled" else "Disabled in settings")
                        if (Platform.isWindows) {
                            append(if (smtcActive()) " · System media overlay active" else " · Hotkeys only")
                        }
                        if (Platform.isMac) {
                            append(if (macMediaActive()) " · MediaPlayer Now Playing active" else " · Native bridge not loaded")
                        }
                        if (Platform.isLinux && ignoreExternalPause()) {
                            append(" · External pause guard active")
                        }
                    }
                )
            )
            add(
                HealthCheckItem(
                    name = "Audio decoders (ffmpeg)",
                    status = if (ffmpegOk) HealthStatus.OK else HealthStatus.WARNING,
                    detail = if (ffmpegOk) "Available (FLAC/Opus/M4A/AAC ready)" else "Missing — only WAV/MP3 available"
                )
            )
            add(
                HealthCheckItem(
                    name = "Downloader (yt-dlp)",
                    status = if (ytdlpOk) HealthStatus.OK else HealthStatus.WARNING,
                    detail = if (ytdlpOk) "Available" else "Not downloaded yet"
                )
            )
            add(
                HealthCheckItem(
                    name = "Storage & tray",
                    status = if (dataWritable) HealthStatus.OK else HealthStatus.UNAVAILABLE,
                    detail = buildString {
                        append(if (dataWritable) "Data folder writable" else "Data folder not writable")
                        append(" · ")
                        append(
                            when {
                                linuxSniTray -> "System tray ready (StatusNotifier)"
                                capabilities.traySupport -> "System tray ready"
                                else -> "No system tray"
                            }
                        )
                    }
                )
            )
            if (Platform.isWindows) {
                val gfx = WindowsGraphicsGuard.activeDecision
                add(
                    HealthCheckItem(
                        name = "Graphics renderer",
                        status = if (gfx?.autoRecovered == true) HealthStatus.WARNING else HealthStatus.OK,
                        detail = gfx?.note ?: "Direct3D (default)"
                    )
                )
            }
        }

        val osDetail = "${System.getProperty("os.name").orEmpty()} ${System.getProperty("os.version").orEmpty()} (${System.getProperty("os.arch").orEmpty()})"
        return SystemDiagnosticsReport(
            platform = capabilities.platform,
            osDetail = osDetail.trim(),
            environmentDetail = envParts,
            audioBackend = audioBackend,
            capabilities = capabilities,
            activeDevice = active,
            formatStatus = status,
            checks = checks
        )
    }

    private fun detectAudioBackend(): AudioBackendKind = when {
        Platform.isWindows -> if (WindowsWasapi.isAvailable()) AudioBackendKind.WASAPI_SHARED else AudioBackendKind.DIRECTSOUND
        Platform.isMac -> AudioBackendKind.COREAUDIO
        Platform.isLinux -> {
            val pactl = runProcess("pactl", "info")
            DesktopEnvironmentDetector.parseLinuxAudioBackend(pactl)
        }
        else -> AudioBackendKind.JAVA_SOUND
    }

    private fun DesktopAudioOutput.toCompatDevice(): CompatAudioDevice = CompatAudioDevice(
        id = name,
        name = name,
        kind = DesktopEnvironmentDetector.classifyDesktopDevice(name),
        sampleRatesHz = listOf(engine.rate),
        channelCounts = listOf(2),
        isDefault = isDefault
    )

    private fun isOnPath(executable: String): Boolean {
        val path = System.getenv("PATH") ?: return false
        val exts = if (Platform.isWindows) listOf("", ".exe", ".cmd") else listOf("")
        return path.split(java.io.File.pathSeparatorChar).any { dir ->
            exts.any { ext -> java.io.File(dir, executable + ext).isFile }
        }
    }
}

private fun runProcess(vararg command: String, timeoutMs: Long = 1_500L): String? = runCatching {
    val process = ProcessBuilder(*command).redirectErrorStream(true).start()
    val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
    if (!finished) {
        process.destroyForcibly()
        return null
    }
    if (process.exitValue() != 0) return null
    process.inputStream.bufferedReader().readText().trim()
}.getOrNull()
