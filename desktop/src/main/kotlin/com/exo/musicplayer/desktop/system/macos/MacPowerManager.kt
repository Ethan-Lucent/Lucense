package com.exo.musicplayer.desktop.system.macos

import com.exo.musicplayer.desktop.system.Platform

/**
 * Native macOS Power Management (`IOKit` `IOPMAssertion` + `NSWorkspace` sleep/wake).
 *
 * - Prevents idle system sleep while music is actively playing (and releases the
 *   assertion as soon as playback pauses or stops).
 * - Notifies Lucense when macOS is about to sleep or has woken up so playback
 *   pauses gracefully before sleep and audio outputs recover cleanly on wake.
 */
class MacPowerManager(
    private val onWillSleep: () -> Unit,
    private val onDidWake: () -> Unit
) {
    private var callbackRef: MacNativeBridge.PowerCallback? = null

    @Volatile var running: Boolean = false
        private set

    @Volatile private var preventingSleep: Boolean = false

    @Synchronized
    fun start(): Boolean {
        if (!Platform.isMac) return false
        if (running) return true
        val lib = MacNativeBridge.get() ?: return false
        return runCatching {
            val cb = object : MacNativeBridge.PowerCallback {
                override fun invoke(event: Int) {
                    when (event) {
                        POWER_WILL_SLEEP -> runCatching { onWillSleep() }
                        POWER_DID_WAKE -> runCatching { onDidWake() }
                    }
                }
            }
            if (lib.lucense_mac_power_init(cb) > 0) {
                callbackRef = cb
                running = true
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    /** Holds or releases `kIOPMAssertionTypePreventUserIdleSystemSleep`. */
    fun setPreventIdleSleep(prevent: Boolean, reason: String = "Lucense audio playback") {
        if (!Platform.isMac || prevent == preventingSleep) return
        val lib = MacNativeBridge.get() ?: return
        preventingSleep = prevent
        runCatching {
            lib.lucense_mac_power_set_prevent_sleep(if (prevent) 1 else 0, reason)
        }
    }

    @Synchronized
    fun stop() {
        val wasRunning = running
        running = false
        preventingSleep = false
        callbackRef = null
        if (wasRunning) {
            runCatching { MacNativeBridge.get()?.lucense_mac_power_shutdown() }
        }
    }

    private companion object {
        const val POWER_WILL_SLEEP = 1
        const val POWER_DID_WAKE = 2
    }
}
