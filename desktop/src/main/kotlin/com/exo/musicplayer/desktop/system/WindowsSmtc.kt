package com.exo.musicplayer.desktop.system

import com.exo.musicplayer.desktop.data.ToolPaths
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.win32.StdCallLibrary
import java.awt.Window

/**
 * Windows System Media Transport Controls (SMTC) integration.
 *
 * Exposes the OS media "play tab" in the Windows 10/11 volume flyout, Quick
 * Settings, and lock screen with song title, artist, album, cover art, seekable
 * timeline bar, play/pause, previous, and next controls using Lucense's own HWND.
 */
class WindowsSmtc(private val actions: Mpris.Actions) {

    private interface NativeSmtc : StdCallLibrary {
        fun lucense_smtc_init(hwnd: Pointer, callback: SmtcCallback): Int
        fun lucense_smtc_update(
            playing: Int,
            hasTrack: Int,
            canPrevious: Int,
            canNext: Int,
            title: WString,
            artist: WString,
            album: WString,
            coverPath: WString,
            positionMs: Long,
            durationMs: Long
        )
        fun lucense_smtc_shutdown()
    }

    private interface SmtcCallback : StdCallLibrary.StdCallCallback {
        fun onAction(action: Int, value: Long)
    }

    private var bridge: NativeSmtc? = null
    // Strong reference prevents GC from collecting the JNA callback trampoline while registered natively.
    private var callbackRef: SmtcCallback? = null

    @Volatile var running: Boolean = false
        private set

    @Synchronized
    fun start(window: Window?): Boolean {
        if (!Platform.isWindows || window == null) return false
        if (running) return true
        val dll = ToolPaths.smtcDll?.takeIf { it.isFile } ?: return false
        val hwnd = runCatching { Native.getComponentPointer(window) }.getOrNull() ?: return false
        return runCatching {
            val lib = Native.load(dll.absolutePath, NativeSmtc::class.java)
            val cb = object : SmtcCallback {
                override fun onAction(action: Int, value: Long) {
                    when (action) {
                        ACTION_PLAY -> actions.play()
                        ACTION_PAUSE -> actions.pause()
                        ACTION_NEXT -> actions.next()
                        ACTION_PREVIOUS -> actions.previous()
                        ACTION_STOP -> actions.stop()
                        ACTION_SEEK -> {
                            System.err.println("Lucense: OS media seek to ${value}ms")
                            actions.seekTo(value)
                        }
                    }
                }
            }
            val rc = lib.lucense_smtc_init(hwnd, cb)
            if (rc > 0) {
                bridge = lib
                callbackRef = cb
                running = true
                true
            } else {
                System.err.println("Lucense: Windows SMTC init returned $rc; falling back to media hotkeys")
                false
            }
        }.onFailure { err ->
            System.err.println("Lucense: Windows SMTC unavailable (${err.message}); falling back to media hotkeys")
        }.getOrDefault(false)
    }

    fun update(
        playing: Boolean,
        hasTrack: Boolean,
        canPrevious: Boolean,
        canNext: Boolean,
        title: String,
        artist: String,
        album: String,
        coverPath: String,
        positionMs: Long,
        durationMs: Long
    ) {
        val lib = bridge ?: return
        if (!running) return
        runCatching {
            lib.lucense_smtc_update(
                if (playing) 1 else 0,
                if (hasTrack) 1 else 0,
                if (canPrevious) 1 else 0,
                if (canNext) 1 else 0,
                WString(title),
                WString(artist),
                WString(album),
                WString(coverPath),
                positionMs.coerceAtLeast(0L),
                durationMs.coerceAtLeast(0L)
            )
        }
    }

    @Synchronized
    fun stop() {
        val lib = bridge
        bridge = null
        running = false
        callbackRef = null
        if (lib != null) {
            runCatching { lib.lucense_smtc_shutdown() }
        }
    }

    private companion object {
        const val ACTION_PLAY = 1
        const val ACTION_PAUSE = 2
        const val ACTION_NEXT = 3
        const val ACTION_PREVIOUS = 4
        const val ACTION_STOP = 5
        const val ACTION_SEEK = 6
    }
}
