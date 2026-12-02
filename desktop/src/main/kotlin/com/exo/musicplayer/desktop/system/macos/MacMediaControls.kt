package com.exo.musicplayer.desktop.system.macos

import com.exo.musicplayer.desktop.system.Mpris
import com.exo.musicplayer.desktop.system.Platform

/**
 * Native macOS Now Playing & Remote Media Controls (`MediaPlayer.framework`).
 *
 * Exposes song metadata, artwork, seekable progress bar, and playback transport
 * controls in macOS Control Center, Menu Bar Now Playing, Lock Screen, Touch Bar,
 * AirPods/Bluetooth controls, and keyboard media keys using Lucense's standard
 * [Mpris.Actions] interface.
 */
class MacMediaControls(private val actions: Mpris.Actions) {

    // Strong reference prevents GC from collecting the JNA callback while registered natively.
    private var callbackRef: MacNativeBridge.MediaCallback? = null

    @Volatile var running: Boolean = false
        private set

    @Synchronized
    fun start(): Boolean {
        if (!Platform.isMac) return false
        if (running) return true
        val lib = MacNativeBridge.get() ?: return false
        return runCatching {
            val cb = object : MacNativeBridge.MediaCallback {
                override fun invoke(action: Int, value: Long) {
                    when (action) {
                        ACTION_PLAY -> actions.play()
                        ACTION_PAUSE -> actions.pause()
                        ACTION_NEXT -> actions.next()
                        ACTION_PREVIOUS -> actions.previous()
                        ACTION_STOP -> actions.stop()
                        ACTION_SEEK -> actions.seekTo(value)
                        ACTION_TOGGLE_PLAY_PAUSE -> actions.playPause()
                    }
                }
            }
            if (lib.lucense_mac_media_init(cb) > 0) {
                callbackRef = cb
                running = true
                true
            } else {
                false
            }
        }.onFailure { err ->
            System.err.println("Lucense: macOS Now Playing init failed (${err.message})")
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
        if (!running) return
        val lib = MacNativeBridge.get() ?: return
        runCatching {
            lib.lucense_mac_media_update(
                if (playing) 1 else 0,
                if (hasTrack) 1 else 0,
                if (canPrevious) 1 else 0,
                if (canNext) 1 else 0,
                title,
                artist,
                album,
                coverPath,
                positionMs.coerceAtLeast(0L),
                durationMs.coerceAtLeast(0L)
            )
        }
    }

    @Synchronized
    fun stop() {
        val wasRunning = running
        running = false
        callbackRef = null
        if (wasRunning) {
            runCatching { MacNativeBridge.get()?.lucense_mac_media_shutdown() }
        }
    }

    private companion object {
        const val ACTION_PLAY = 1
        const val ACTION_PAUSE = 2
        const val ACTION_NEXT = 3
        const val ACTION_PREVIOUS = 4
        const val ACTION_STOP = 5
        const val ACTION_SEEK = 6
        const val ACTION_TOGGLE_PLAY_PAUSE = 7
    }
}
