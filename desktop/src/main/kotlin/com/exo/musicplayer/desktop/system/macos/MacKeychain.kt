package com.exo.musicplayer.desktop.system.macos

import com.exo.musicplayer.desktop.system.Platform
import java.util.concurrent.TimeUnit

/**
 * Native macOS Keychain credential store (`Security.framework`).
 *
 * Uses `SecItemAdd` / `SecItemCopyMatching` / `SecItemDelete` via [MacNativeBridge]
 * when bundled, with a safe `/usr/bin/security` CLI fallback for unbundled runs.
 */
object MacKeychain {

    const val SERVICE = "com.exo.musicplayer.lucense"

    fun set(account: String, secret: String): Boolean {
        if (!Platform.isMac || account.isBlank()) return false
        MacNativeBridge.get()?.let { lib ->
            return runCatching { lib.lucense_mac_keychain_set(SERVICE, account, secret) > 0 }.getOrDefault(false)
        }
        return runCatching {
            val p = ProcessBuilder(
                "/usr/bin/security", "add-generic-password",
                "-U", "-s", SERVICE, "-a", account, "-w", secret
            ).redirectErrorStream(true).start()
            p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0
        }.getOrDefault(false)
    }

    fun get(account: String): String? {
        if (!Platform.isMac || account.isBlank()) return null
        MacNativeBridge.get()?.let { lib ->
            val buf = ByteArray(8192)
            val len = runCatching { lib.lucense_mac_keychain_get(SERVICE, account, buf, buf.size) }.getOrDefault(-1)
            return if (len >= 0) String(buf, 0, len, Charsets.UTF_8) else null
        }
        return runCatching {
            val p = ProcessBuilder(
                "/usr/bin/security", "find-generic-password",
                "-s", SERVICE, "-a", account, "-w"
            ).redirectErrorStream(false).start()
            val out = p.inputStream.bufferedReader(Charsets.UTF_8).readText().trimEnd('\r', '\n')
            if (p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0) out else null
        }.getOrNull()
    }

    fun delete(account: String): Boolean {
        if (!Platform.isMac || account.isBlank()) return false
        MacNativeBridge.get()?.let { lib ->
            return runCatching { lib.lucense_mac_keychain_delete(SERVICE, account) > 0 }.getOrDefault(false)
        }
        return runCatching {
            val p = ProcessBuilder(
                "/usr/bin/security", "delete-generic-password",
                "-s", SERVICE, "-a", account
            ).redirectErrorStream(true).start()
            p.waitFor(5, TimeUnit.SECONDS)
            true
        }.getOrDefault(false)
    }
}
