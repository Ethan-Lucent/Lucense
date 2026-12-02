package com.exo.musicplayer.desktop.system.macos

import com.exo.musicplayer.desktop.system.Platform
import java.util.concurrent.TimeUnit

/**
 * Native macOS OS / hardware / appearance queries (`ProcessInfo`, `sysctl`, `NSUserDefaults`).
 */
object MacSystemInfo {

    /** Human-readable macOS version string from `NSProcessInfo` (or Java property fallback). */
    fun osVersionString(): String {
        if (!Platform.isMac) return ""
        MacNativeBridge.get()?.let { lib ->
            val buf = ByteArray(256)
            val len = runCatching { lib.lucense_mac_os_version(buf, buf.size) }.getOrDefault(-1)
            if (len > 0) return String(buf, 0, len, Charsets.UTF_8)
        }
        return "macOS ${System.getProperty("os.version").orEmpty()}".trim()
    }

    /** True when running an x86_64 JVM under Rosetta 2 on Apple Silicon. */
    fun isRosetta(): Boolean {
        if (!Platform.isMac) return false
        MacNativeBridge.get()?.let { lib ->
            return runCatching { lib.lucense_mac_is_rosetta() == 1 }.getOrDefault(false)
        }
        return runCatching {
            val p = ProcessBuilder("sysctl", "-in", "sysctl.proc_translated").redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText().trim()
            p.waitFor(2, TimeUnit.SECONDS)
            out == "1"
        }.getOrDefault(false)
    }

    /** Native macOS dark appearance detection (`AppleInterfaceStyle == Dark`). */
    fun prefersDark(): Boolean? {
        if (!Platform.isMac) return null
        MacNativeBridge.get()?.let { lib ->
            val v = runCatching { lib.lucense_mac_prefers_dark() }.getOrDefault(-1)
            if (v == 1) return true
            if (v == 0) return false
        }
        return runCatching {
            val p = ProcessBuilder("defaults", "read", "-g", "AppleInterfaceStyle")
                .redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText().trim()
            p.waitFor(2, TimeUnit.SECONDS)
            out.equals("Dark", ignoreCase = true)
        }.getOrDefault(false)
    }

    /** Short architecture badge for diagnostics (e.g. "Apple Silicon", "Intel", "Intel (Rosetta 2)"). */
    fun architectureLabel(): String {
        val arch = System.getProperty("os.arch").orEmpty().lowercase()
        return when {
            arch == "aarch64" || arch == "arm64" -> "Apple Silicon"
            isRosetta() -> "Intel (Rosetta 2)"
            else -> "Intel"
        }
    }
}
