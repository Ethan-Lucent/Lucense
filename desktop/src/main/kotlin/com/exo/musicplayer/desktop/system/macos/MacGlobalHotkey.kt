package com.exo.musicplayer.desktop.system.macos

import com.exo.musicplayer.desktop.system.DuckKey
import com.exo.musicplayer.desktop.system.Platform

/**
 * Native macOS global shortcut backend (`Carbon.framework` `RegisterEventHotKey`).
 *
 * Registers one specific shortcut with macOS without requesting Accessibility /
 * Input Monitoring permissions (unlike a global CGEventTap).
 */
class MacGlobalHotkey {

    private var callbackRef: MacNativeBridge.HotkeyCallback? = null

    @Volatile var isRegistered: Boolean = false
        private set

    @Volatile var lastError: String? = null
        private set

    fun bind(windowsVirtualKey: Int, onPressed: () -> Unit): Boolean {
        unbind()
        if (!Platform.isMac) return false
        val macKeyCode = macVirtualKeyCode(windowsVirtualKey)
        if (macKeyCode == null) {
            lastError = "That key isn't available as a global shortcut on macOS."
            return false
        }
        val lib = MacNativeBridge.get()
        if (lib == null) {
            lastError = "Native macOS shortcut bridge is not loaded."
            return false
        }
        val cb = object : MacNativeBridge.HotkeyCallback {
            override fun invoke() {
                runCatching { onPressed() }
            }
        }
        val ok = runCatching { lib.lucense_mac_hotkey_bind(macKeyCode, 0, cb) > 0 }.getOrDefault(false)
        if (ok) {
            callbackRef = cb
            isRegistered = true
            lastError = null
        } else {
            lastError = "macOS refused that key — another app or system shortcut may be using it."
            isRegistered = false
        }
        return ok
    }

    fun unbind() {
        val was = isRegistered
        isRegistered = false
        callbackRef = null
        if (was) {
            runCatching { MacNativeBridge.get()?.lucense_mac_hotkey_unbind() }
        }
    }

    companion object {
        /** Maps Lucense's [DuckKey] Win32 virtual-key codes to Carbon `kVK_*` keycodes. */
        fun macVirtualKeyCode(windowsVirtualKey: Int): Int? = when (windowsVirtualKey) {
            DuckKey.F6.virtualKey -> 0x61              // kVK_F6
            DuckKey.F7.virtualKey -> 0x62              // kVK_F7
            DuckKey.F8.virtualKey -> 0x64              // kVK_F8
            DuckKey.F9.virtualKey -> 0x65              // kVK_F9
            DuckKey.F10.virtualKey -> 0x6D             // kVK_F10
            DuckKey.F11.virtualKey -> 0x67             // kVK_F11
            DuckKey.F12.virtualKey -> 0x6F             // kVK_F12
            DuckKey.NUMPAD0.virtualKey -> 0x52         // kVK_ANSI_Keypad0
            DuckKey.NUMPAD1.virtualKey -> 0x53         // kVK_ANSI_Keypad1
            DuckKey.NUMPAD_MULTIPLY.virtualKey -> 0x43 // kVK_ANSI_KeypadMultiply
            DuckKey.NUMPAD_DIVIDE.virtualKey -> 0x4B   // kVK_ANSI_KeypadDivide
            DuckKey.SCROLL_LOCK.virtualKey -> 0x6B     // kVK_F14
            DuckKey.PAUSE.virtualKey -> 0x71           // kVK_F15
            else -> null
        }
    }
}
