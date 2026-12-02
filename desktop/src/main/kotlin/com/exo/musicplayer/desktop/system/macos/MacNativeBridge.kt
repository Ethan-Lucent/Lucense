package com.exo.musicplayer.desktop.system.macos

import com.exo.musicplayer.desktop.data.ToolPaths
import com.exo.musicplayer.desktop.system.Platform
import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native

/**
 * JNA binding to Lucense's native Objective-C++ macOS bridge (`liblucense-macos.dylib`).
 *
 * Exposes genuine Apple framework APIs (MediaPlayer, CoreAudio, IOKit, AppKit,
 * Carbon, UserNotifications, Security, Foundation/sysctl) without any Linux shim.
 */
object MacNativeBridge {

    interface NativeLib : Library {
        fun lucense_mac_media_init(callback: MediaCallback): Int
        fun lucense_mac_media_update(
            playing: Int,
            hasTrack: Int,
            canPrevious: Int,
            canNext: Int,
            titleUtf8: String,
            artistUtf8: String,
            albumUtf8: String,
            coverPathUtf8: String,
            positionMs: Long,
            durationMs: Long
        )
        fun lucense_mac_media_shutdown()

        fun lucense_mac_audio_monitor_start(callback: AudioCallback): Int
        fun lucense_mac_audio_monitor_stop()

        fun lucense_mac_power_init(callback: PowerCallback): Int
        fun lucense_mac_power_set_prevent_sleep(prevent: Int, reasonUtf8: String)
        fun lucense_mac_power_shutdown()

        fun lucense_mac_hotkey_bind(macKeyCode: Int, carbonModifiers: Int, callback: HotkeyCallback): Int
        fun lucense_mac_hotkey_unbind()

        fun lucense_mac_notify_show(titleUtf8: String, bodyUtf8: String, imagePathUtf8: String?): Int

        fun lucense_mac_keychain_set(serviceUtf8: String, accountUtf8: String, secretUtf8: String): Int
        fun lucense_mac_keychain_get(serviceUtf8: String, accountUtf8: String, outBuf: ByteArray, outBufLen: Int): Int
        fun lucense_mac_keychain_delete(serviceUtf8: String, accountUtf8: String): Int

        fun lucense_mac_os_version(outBuf: ByteArray, outBufLen: Int): Int
        fun lucense_mac_is_rosetta(): Int
        fun lucense_mac_prefers_dark(): Int
    }

    interface MediaCallback : Callback {
        fun invoke(action: Int, value: Long)
    }

    interface AudioCallback : Callback {
        fun invoke(defaultChanged: Int)
    }

    interface PowerCallback : Callback {
        fun invoke(event: Int)
    }

    interface HotkeyCallback : Callback {
        fun invoke()
    }

    @Volatile private var attempted = false
    @Volatile private var loaded: NativeLib? = null

    /** Loads `liblucense-macos.dylib` once on macOS, or returns null when unavailable. */
    @Synchronized
    fun get(): NativeLib? {
        if (!Platform.isMac) return null
        if (attempted) return loaded
        attempted = true
        val dylib = ToolPaths.macBridgeDylib?.takeIf { it.isFile } ?: return null
        loaded = runCatching {
            Native.load(dylib.absolutePath, NativeLib::class.java)
        }.onFailure { err ->
            System.err.println("Lucense: native macOS bridge unavailable (${err.message})")
        }.getOrNull()
        return loaded
    }

    val isAvailable: Boolean get() = get() != null
}
