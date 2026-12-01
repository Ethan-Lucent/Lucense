package com.exo.musicplayer.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import com.exo.musicplayer.desktop.system.Platform
import com.sun.jna.Callback
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.awt.Frame
import java.awt.Window

/** What the main window's moving background / glass glow does when unfocused. */
enum class UnfocusedBackdropMode(val label: String, val note: String) {
    OFF(
        "Off",
        "Pauses backdrop motion whenever Lucense isn't the focused window (lowest power draw)."
    ),
    WHEN_VISIBLE(
        "When visible (Recommended)",
        "Keeps animating while visible beside another app or on a second monitor. Pauses automatically when minimized, in the tray, on another desktop, or covered, and caps unfocused rate (30 fps reactive / 15 fps ambient)."
    ),
    ALWAYS(
        "Always",
        "Keeps animating whenever the window is open (even if covered), pausing only when minimized or hidden in the tray, at the power-saving unfocused rate."
    );

    companion object {
        fun fromName(name: String?): UnfocusedBackdropMode =
            entries.firstOrNull { it.name == name } ?: OFF
    }
}

@Immutable
internal data class BackdropMotionState(
    val animateWhenUnfocused: Boolean = false,
    val throttled: Boolean = false
)

internal val LocalBackdropMotion = compositionLocalOf { BackdropMotionState() }

internal data class IntRectBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val empty: Boolean get() = right <= left || bottom <= top
    fun covers(other: IntRectBounds): Boolean =
        !empty && !other.empty && left <= other.left && top <= other.top && right >= other.right && bottom >= other.bottom
}

/**
 * Simple & Reliable visibility tracker for unfocused backdrop animation.
 *
 * When unfocused and [mode] is [UnfocusedBackdropMode.WHEN_VISIBLE], polls at a
 * low cadence (~400 ms, <0.1 ms per check) on [Dispatchers.IO] to detect when the
 * window is minimized, hidden in tray, on another workspace, or 100% covered.
 */
@Composable
internal fun rememberBackdropMotion(window: Window?, mode: UnfocusedBackdropMode): BackdropMotionState {
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var unfocusedVisible by remember { mutableStateOf(false) }

    LaunchedEffect(window, mode, windowFocused) {
        if (windowFocused) {
            unfocusedVisible = true
            return@LaunchedEffect
        }
        if (mode == UnfocusedBackdropMode.OFF || window == null) {
            unfocusedVisible = false
            return@LaunchedEffect
        }
        while (isActive) {
            val open = WindowVisibility.isOpenNotMinimized(window)
            val shown = if (!open) {
                false
            } else if (mode == UnfocusedBackdropMode.ALWAYS) {
                true
            } else if (Platform.isWindows) {
                // Resolve the native HWND on the UI thread; calling JAWT/Native.getWindowPointer
                // from Dispatchers.IO contends on AWT's global lock while Skia is painting.
                val hwnd = WindowVisibility.windowPointerOnUiThread(window)
                withContext(Dispatchers.IO) { WindowVisibility.isHwndVisibleOnWindows(hwnd) }
            } else {
                withContext(Dispatchers.IO) { WindowVisibility.isWindowVisibleOnScreen(window) }
            }
            unfocusedVisible = shown
            delay(POLL_INTERVAL_MS)
        }
    }

    return when {
        windowFocused -> BackdropMotionState(animateWhenUnfocused = false, throttled = false)
        mode == UnfocusedBackdropMode.OFF -> BackdropMotionState(animateWhenUnfocused = false, throttled = false)
        else -> BackdropMotionState(animateWhenUnfocused = unfocusedVisible, throttled = true)
    }
}

private const val POLL_INTERVAL_MS = 400L

internal object WindowVisibility {

    fun isOpenNotMinimized(window: Window): Boolean {
        if (!window.isShowing) return false
        val frame = window as? Frame ?: return true
        return (frame.extendedState and Frame.ICONIFIED) == 0
    }

    fun isRectCoveredByAny(target: IntRectBounds, coveringTopDown: List<IntRectBounds>): Boolean {
        if (target.empty) return true
        return coveringTopDown.any { it.covers(target) }
    }

    fun windowPointerOnUiThread(window: Window): Pointer? =
        runCatching { Native.getWindowPointer(window) }.getOrNull()

    fun isWindowVisibleOnScreen(window: Window): Boolean {
        if (!isOpenNotMinimized(window)) return false
        return when {
            Platform.isWindows -> isHwndVisibleOnWindows(windowPointerOnUiThread(window))
            Platform.isLinux -> LinuxFrame.isWindowVisibleOnX11(window)
            else -> true
        }
    }

    internal fun isHwndVisibleOnWindows(self: Pointer?): Boolean {
        val api = win32 ?: return true
        if (self == null) return true
        if (!api.IsWindowVisible(self) || api.IsIconic(self) || isCloaked(self)) return false
        val selfR = WinDef.RECT()
        if (!api.GetWindowRect(self, selfR)) return true
        val target = IntRectBounds(selfR.left, selfR.top, selfR.right, selfR.bottom)
        if (target.empty) return false

        val above = ArrayList<IntRectBounds>()
        val otherR = WinDef.RECT()
        val proc = object : EnumWindowsProc {
            override fun callback(hWnd: Pointer, data: Pointer?): Boolean {
                if (Pointer.nativeValue(hWnd) == Pointer.nativeValue(self)) return false
                if (!api.IsWindowVisible(hWnd) || api.IsIconic(hWnd) || isCloaked(hWnd)) return true
                val exStyle = api.GetWindowLongW(hWnd, GWL_EXSTYLE)
                if ((exStyle and WS_EX_TRANSPARENT) != 0) return true
                if (api.GetWindowRect(hWnd, otherR)) {
                    val bounds = IntRectBounds(otherR.left, otherR.top, otherR.right, otherR.bottom)
                    if (!bounds.empty) above.add(bounds)
                }
                return true
            }
        }
        api.EnumWindows(proc, null)
        return !isRectCoveredByAny(target, above)
    }

    private interface EnumWindowsProc : StdCallLibrary.StdCallCallback {
        fun callback(hWnd: Pointer, data: Pointer?): Boolean
    }

    @Suppress("FunctionName")
    private interface Win32Vis : StdCallLibrary {
        fun EnumWindows(proc: EnumWindowsProc, data: Pointer?): Boolean
        fun IsWindowVisible(hWnd: Pointer): Boolean
        fun IsIconic(hWnd: Pointer): Boolean
        fun GetWindowRect(hWnd: Pointer, rect: WinDef.RECT): Boolean
        fun GetWindowLongW(hWnd: Pointer, index: Int): Int
    }

    @Suppress("FunctionName")
    private interface DwmapiVis : StdCallLibrary {
        fun DwmGetWindowAttribute(hWnd: Pointer, attr: Int, pvAttr: IntByReference, cbAttr: Int): Int
    }

    private val win32: Win32Vis? by lazy {
        runCatching { Native.load("user32", Win32Vis::class.java) }.getOrNull()
    }
    private val dwmapi: DwmapiVis? by lazy {
        runCatching { Native.load("dwmapi", DwmapiVis::class.java) }.getOrNull()
    }

    private const val GWL_EXSTYLE = -20
    private const val WS_EX_TRANSPARENT = 0x00000020
    private const val DWMWA_CLOAKED = 14

    private fun isCloaked(hWnd: Pointer): Boolean {
        val api = dwmapi ?: return false
        val out = IntByReference()
        val hr = runCatching { api.DwmGetWindowAttribute(hWnd, DWMWA_CLOAKED, out, 4) }.getOrDefault(-1)
        return hr == 0 && out.value != 0
    }
}
