package com.exo.musicplayer.desktop

import com.exo.musicplayer.desktop.ui.LinuxDisplayScale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Verifies Linux fractional DPI detection matches Windows 1:1 without double-scaling integer GDK_SCALE. */
class LinuxScaleTest {

    @Test
    fun matchesWindowsFractionalScalingWhenAwtReportsOne() {
        assertEquals(1f, LinuxDisplayScale.extraScale(desktopDpi = 96f, awtScale = 1f), 0.001f)
        assertEquals(1.25f, LinuxDisplayScale.extraScale(desktopDpi = 120f, awtScale = 1f), 0.001f)
        assertEquals(1.5f, LinuxDisplayScale.extraScale(desktopDpi = 144f, awtScale = 1f), 0.001f)
        assertEquals(1.75f, LinuxDisplayScale.extraScale(desktopDpi = 168f, awtScale = 1f), 0.001f)
        assertEquals(2f, LinuxDisplayScale.extraScale(desktopDpi = 192f, awtScale = 1f), 0.001f)
    }

    @Test
    fun neverDoubleScalesWhenAwtAlreadyScaled() {
        assertEquals(1f, LinuxDisplayScale.extraScale(desktopDpi = 192f, awtScale = 2f), 0.001f)
        assertEquals(1f, LinuxDisplayScale.extraScale(desktopDpi = 144f, awtScale = 2f), 0.001f)
        assertEquals(1.25f, LinuxDisplayScale.extraScale(desktopDpi = 240f, awtScale = 2f), 0.001f)
    }

    @Test
    fun ignoresRoundingNoiseAndInvalidValues() {
        assertEquals(1f, LinuxDisplayScale.extraScale(desktopDpi = 98f, awtScale = 1f), 0.001f)
        assertEquals(1f, LinuxDisplayScale.extraScale(desktopDpi = 0f, awtScale = 1f), 0.001f)
        assertEquals(1f, LinuxDisplayScale.extraScale(desktopDpi = Float.NaN, awtScale = 1f), 0.001f)
        assertEquals(3f, LinuxDisplayScale.extraScale(desktopDpi = 400f, awtScale = 1f), 0.001f)
    }

    @Test
    fun parsesGnomeAndXftDpiSources() {
        assertEquals(120f, LinuxDisplayScale.parseGnomeDpi(122880)!!, 0.01f)
        assertEquals(144f, LinuxDisplayScale.parseGnomeDpi(147456)!!, 0.01f)
        assertNull(LinuxDisplayScale.parseGnomeDpi(null))
        assertNull(LinuxDisplayScale.parseGnomeDpi(0))

        val resources = """
            *customization:	-color
            Xft.dpi:	120
            Xft.antialias:	1
        """.trimIndent()
        assertEquals(120f, LinuxDisplayScale.parseXftDpi(resources)!!, 0.01f)
        assertEquals(144.5f, LinuxDisplayScale.parseXftDpi("Xft.dpi: 144.5")!!, 0.01f)
        assertNull(LinuxDisplayScale.parseXftDpi("Xft.antialias: 1"))
    }
}
