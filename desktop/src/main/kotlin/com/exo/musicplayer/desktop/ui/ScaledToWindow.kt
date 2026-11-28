package com.exo.musicplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import com.exo.musicplayer.desktop.system.Platform
import com.sun.jna.NativeLong
import com.sun.jna.platform.unix.X11
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.NativeLongByReference
import com.sun.jna.ptr.PointerByReference
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * How big the user wants everything (Settings > Appearance > Interface size),
 * 1 being normal. Set from the saved setting when the controller starts, and
 * by the choice; read by [ScaledToWindow], which makes it the most it will
 * scale up to.
 */
object UiScale {
    var factor by mutableStateOf(1f)
}

/**
 * Brings Linux element scaling 1:1 with Windows.
 *
 * On Windows, Java AWT reports fractional display scaling (125%, 150%, 175%,
 * 200%) directly through `GraphicsConfiguration.defaultTransform.scaleX`, so
 * Compose's `LocalDensity.current.density` scales every element to match the
 * desktop. On Linux X11 / Xwayland, OpenJDK AWT only honours integer
 * `GDK_SCALE` and leaves `defaultTransform.scaleX` at `1.0` for fractional
 * scales (e.g. 125% = 120 DPI in GNOME/Pop!_OS/Ubuntu/KDE), causing every UI
 * element and window to render smaller than on Windows on the same display.
 *
 * This reads the desktop's configured DPI (`gnome.Xft/DPI`, X11
 * `RESOURCE_MANAGER` `Xft.dpi`, or AWT's screen resolution) and returns only
 * the missing factor `desktopScale / awtScale` so 200% `GDK_SCALE=2` is never
 * double-scaled, explicit `-Dsun.java2d.uiScale` is respected, and headless
 * tests keep `1f`.
 */
object LinuxDisplayScale {

    /**
     * Extra density multiplier to apply on top of AWT's reported scale on Linux
     * so element sizing matches Windows 1:1. Always `1f` on Windows/macOS, when
     * headless, or when the user set `-Dsun.java2d.uiScale` explicitly.
     */
    val extra: Float by lazy { detect() }

    private fun detect(): Float {
        if (!Platform.isLinux) return 1f
        if (!System.getProperty("sun.java2d.uiScale").isNullOrBlank()) return 1f
        if (GraphicsEnvironment.isHeadless()) return 1f
        return runCatching {
            val awtScale = GraphicsEnvironment.getLocalGraphicsEnvironment()
                .defaultScreenDevice.defaultConfiguration.defaultTransform.scaleX.toFloat()
                .takeIf { it.isFinite() && it > 0f } ?: 1f
            val dpi = readDesktopDpi() ?: return@runCatching 1f
            extraScale(dpi, awtScale)
        }.getOrDefault(1f)
    }

    /** Pure calculation from [desktopDpi] and [awtScale], exposed for tests. */
    internal fun extraScale(desktopDpi: Float, awtScale: Float): Float {
        if (!desktopDpi.isFinite() || desktopDpi <= 0f || !awtScale.isFinite() || awtScale <= 0f) return 1f
        val desktopScale = desktopDpi / BASE_DPI
        val ratio = desktopScale / awtScale
        // Ignore sub-4% rounding noise around 1.0, and never shrink below AWT's own scale.
        if (abs(ratio - 1f) < 0.04f || ratio < 1f) return 1f
        return ratio.coerceIn(1f, 3f)
    }

    /** Parses `gnome.Xft/DPI` desktop property (stored in 1024 * DPI units). */
    internal fun parseGnomeDpi(property: Any?): Float? {
        val raw = (property as? Number)?.toFloat() ?: return null
        if (raw <= 0f) return null
        val dpi = raw / 1024f
        return dpi.takeIf { it in MIN_VALID_DPI..MAX_VALID_DPI }
    }

    /** Parses `Xft.dpi: <value>` from X11 `RESOURCE_MANAGER` text. */
    internal fun parseXftDpi(resources: String?): Float? {
        if (resources.isNullOrBlank()) return null
        val match = XFT_DPI.find(resources) ?: return null
        val dpi = match.groupValues[1].toFloatOrNull() ?: return null
        return dpi.takeIf { it in MIN_VALID_DPI..MAX_VALID_DPI }
    }

    private fun readDesktopDpi(): Float? {
        val toolkit = Toolkit.getDefaultToolkit()
        parseGnomeDpi(runCatching { toolkit.getDesktopProperty("gnome.Xft/DPI") }.getOrNull())?.let { return it }
        parseXftDpi(readX11ResourceManager())?.let { return it }
        val resolution = runCatching { toolkit.screenResolution.toFloat() }.getOrNull()
        if (resolution != null && resolution in MIN_VALID_DPI..MAX_VALID_DPI && abs(resolution - BASE_DPI) >= 4f) {
            return resolution
        }
        return null
    }

    /** Reads X11 root window `RESOURCE_MANAGER` string without spawning a subprocess. */
    private fun readX11ResourceManager(): String? = runCatching {
        val x11 = X11.INSTANCE
        val display = x11.XOpenDisplay(null) ?: return null
        try {
            val atom = x11.XInternAtom(display, "RESOURCE_MANAGER", false)
            if (atom == null || atom.toLong() == 0L) return null
            val type = X11.AtomByReference()
            val format = IntByReference()
            val count = NativeLongByReference()
            val after = NativeLongByReference()
            val data = PointerByReference()
            val status = x11.XGetWindowProperty(
                display,
                x11.XDefaultRootWindow(display),
                atom,
                NativeLong(0),
                NativeLong(65_536),
                false,
                X11.XA_STRING,
                type,
                format,
                count,
                after,
                data
            )
            val ptr = data.value ?: return null
            try {
                if (status != X11.Success || format.value != 8) return null
                val len = count.value.toInt().coerceIn(0, 262_144)
                if (len == 0) return null
                String(ptr.getByteArray(0, len), Charsets.UTF_8)
            } finally {
                x11.XFree(ptr)
            }
        } finally {
            x11.XCloseDisplay(display)
        }
    }.getOrNull()

    private const val BASE_DPI = 96f
    private const val MIN_VALID_DPI = 72f
    private const val MAX_VALID_DPI = 384f
    private val XFT_DPI = Regex("""(?m)^\s*Xft\.dpi\s*:\s*([0-9]+(?:\.[0-9]+)?)""")
}

/**
 * Applies [LinuxDisplayScale.extra] to [LocalDensity] for windows that do not
 * wrap their content in [ScaledToWindow] (mini player, fullscreen lyrics).
 */
@Composable
fun LinuxScaledDensity(content: @Composable () -> Unit) {
    val extra = LinuxDisplayScale.extra
    if (extra == 1f) {
        content()
        return
    }
    val outer = LocalDensity.current
    val scaled = remember(outer, extra) { Density(outer.density * extra, outer.fontScale) }
    CompositionLocalProvider(LocalDensity provides scaled, content = content)
}

/** The sizes offered, by name: the choice in Settings and the Ctrl+K rows step through these in order. */
internal val UI_SCALES = listOf("Small" to 0.9f, "Normal" to 1f, "Large" to 1.15f, "Larger" to 1.3f)

/** The size [steps] places away from [current] (-1 smaller, +1 larger), stopping at the ends; for the Ctrl+K rows. */
internal fun stepUiScale(current: Float, steps: Int): Float {
    val at = UI_SCALES.indices.minByOrNull { kotlin.math.abs(UI_SCALES[it].second - current) } ?: 1
    return UI_SCALES[(at + steps).coerceIn(0, UI_SCALES.lastIndex)].second
}

/**
 * The scale [ScaledToWindow] draws at. The window still decides: the layout is
 * shrunk until its design size fits the window, down to [minScale], so it can
 * never overflow or clip. [userFactor] only raises how far a roomy window may
 * enlarge it - at 1 that is the old rule, never above normal size. Before the
 * window has a size (the first frame) it is drawn at normal size.
 */
internal fun fitScale(
    windowW: Float,
    windowH: Float,
    density: Float,
    designW: Float,
    designH: Float,
    minScale: Float,
    userFactor: Float
): Float {
    if (windowW <= 0f || windowH <= 0f) return 1f
    val fit = min(windowW / density / designW, windowH / density / designH)
    return fit.coerceIn(minScale, max(minScale, userFactor))
}

/**
 * Lays [content] out at the size it was designed for and scales all of it -
 * text, spacing, panels, controls - to fit the window.
 *
 * A layout squeezed below its design size wraps, clips and overlaps; the same
 * layout drawn smaller does none of that, so a small window shows exactly the
 * big one in miniature. The scale follows the window continuously as it is
 * resized, never goes above 1 (a large window keeps everything at its normal
 * size, with more room - unless the user chose a bigger interface size, see
 * [fitScale]) and stops at [minScale]; each window sets a minimum
 * size so it cannot be dragged smaller than that still fits.
 *
 * The scale is worked out from the window's size while composing, not while
 * measuring. It used to come from BoxWithConstraints, which composes its
 * content in the middle of the measure pass: a new density there recomposed
 * the whole window inside a measure, and on Windows a resize could then reach
 * a layout already being measured - "layout state is not idle before measure
 * starts", one error box per frame of the drag. Read here, a resize recomposes
 * first and measures after, as everything else does.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ScaledToWindow(
    designWidth: Dp,
    designHeight: Dp,
    minScale: Float = 0.62f,
    content: @Composable () -> Unit
) {
    val outer = LocalDensity.current
    val baseDensity = outer.density * LinuxDisplayScale.extra
    // The window's content area, in pixels; zero before the first layout, which draws at full size.
    val window = LocalWindowInfo.current.containerSize
    val scale = fitScale(
        window.width.toFloat(), window.height.toFloat(), baseDensity,
        designWidth.value, designHeight.value, minScale, UiScale.factor
    )
    // One Density per scale, so unchanged sizes don't hand the content a new one.
    val scaled = remember(outer, baseDensity, scale) { Density(baseDensity * scale, outer.fontScale) }
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalDensity provides scaled) {
            content()
        }
    }
}
