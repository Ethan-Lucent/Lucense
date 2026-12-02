package com.exo.musicplayer.desktop.system.macos

import com.exo.musicplayer.desktop.system.Platform
import java.util.concurrent.atomic.AtomicLong

/**
 * Native CoreAudio hotplug listener (`AudioObjectAddPropertyListenerBlock`).
 *
 * Subscribes directly to `kAudioHardwarePropertyDefaultOutputDevice` and
 * `kAudioHardwarePropertyDevices` so AirPods, Bluetooth headphones, USB DACs,
 * and HDMI outputs trigger instant updates without polling.
 */
class MacAudioMonitor(
    private val onDevicesChanged: (defaultOutputChanged: Boolean) -> Unit
) {
    private var callbackRef: MacNativeBridge.AudioCallback? = null
    private val lastFired = AtomicLong(0L)

    @Volatile var running: Boolean = false
        private set

    @Synchronized
    fun start(): Boolean {
        if (!Platform.isMac) return false
        if (running) return true
        val lib = MacNativeBridge.get() ?: return false
        return runCatching {
            val cb = object : MacNativeBridge.AudioCallback {
                override fun invoke(defaultChanged: Int) {
                    val now = System.currentTimeMillis()
                    if (now - lastFired.get() < DEBOUNCE_MS) return
                    lastFired.set(now)
                    runCatching { onDevicesChanged(defaultChanged != 0) }
                }
            }
            if (lib.lucense_mac_audio_monitor_start(cb) > 0) {
                callbackRef = cb
                running = true
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    @Synchronized
    fun stop() {
        val wasRunning = running
        running = false
        callbackRef = null
        if (wasRunning) {
            runCatching { MacNativeBridge.get()?.lucense_mac_audio_monitor_stop() }
        }
    }

    private companion object {
        const val DEBOUNCE_MS = 450L
    }
}
