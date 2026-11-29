package com.exo.musicplayer.data.theme

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ThemeSpecsTest {

    @Test
    fun `every desktop palette meets WCAG contrast rules from docs THEMES md`() {
        for (spec in ThemeSpecs.ALL) {
            val textContent = ThemeSpecs.contrast(spec.text.toInt(), spec.content.toInt())
            val textBase = ThemeSpecs.contrast(spec.text.toInt(), spec.base.toInt())
            val dimContent = ThemeSpecs.contrast(spec.textDim.toInt(), spec.content.toInt())
            val faintContent = ThemeSpecs.contrast(spec.textFaint.toInt(), spec.content.toInt())
            val accentContent = ThemeSpecs.contrast(spec.accent.toInt(), spec.content.toInt())
            val onAccent = ThemeSpecs.contrastingInk(spec.accent.toInt())
            val onAccentRatio = ThemeSpecs.contrast(onAccent, spec.accent.toInt())

            assertTrue(textContent >= 7.0, "${spec.id} text/content=$textContent < 7.0")
            assertTrue(textBase >= 7.0, "${spec.id} text/base=$textBase < 7.0")
            assertTrue(dimContent >= 6.0, "${spec.id} dim/content=$dimContent < 6.0")
            assertTrue(faintContent >= 4.5, "${spec.id} faint/content=$faintContent < 4.5")
            assertTrue(accentContent >= 3.5, "${spec.id} accent/content=$accentContent < 3.5")
            assertTrue(onAccentRatio >= 4.5, "${spec.id} onAccent=$onAccentRatio < 4.5")
        }
    }

    @Test
    fun `hex parse and roundtrip work cleanly`() {
        assertEquals(0xFFCBA6F7.toInt(), ThemeSpecs.parseHex("#CBA6F7"))
        assertEquals(0xFFCBA6F7.toInt(), ThemeSpecs.parseHex("cba6f7"))
        assertEquals("#CBA6F7", ThemeSpecs.formatHex(0xFFCBA6F7.toInt()))
        assertEquals(null, ThemeSpecs.parseHex("not-a-color"))
    }

    @Test
    fun `hsv roundtrip preserves colour`() {
        val original = 0xFF4CCCE6.toInt()
        val hsv = ThemeSpecs.rgbToHsv(original)
        val back = ThemeSpecs.hsvToArgb(hsv[0], hsv[1], hsv[2])
        assertEquals(original, back)
    }

    @Test
    fun `custom theme derivation keeps text strongly readable`() {
        val custom = ThemeSpecs.customFrom(
            primary = 0xFFEC5F87.toInt(),
            secondary = 0xFF884455.toInt(),
            tertiary = 0xFF332028.toInt(),
            button = 0xFFBB4466.toInt()
        )
        assertTrue(ThemeSpecs.contrast(custom.text, custom.content) >= 10.0)
        assertTrue(ThemeSpecs.contrast(custom.textDim, custom.content) >= 7.0)
    }
}
