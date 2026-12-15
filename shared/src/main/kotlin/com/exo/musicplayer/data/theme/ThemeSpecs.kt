package com.exo.musicplayer.data.theme

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure colour scheme specification matching docs/THEMES.md, shared so both apps
 * and JVM unit tests verify exact WCAG contrast and custom-theme derivation.
 */
data class ThemeSpec(
    val id: String,
    val name: String,
    val family: String,
    val light: Boolean,
    val credit: String,
    val accent: Long,
    val base: Long,
    val sidebar: Long,
    val content: Long,
    val raised: Long,
    val hover: Long,
    val line: Long,
    val text: Long,
    val textDim: Long,
    val textFaint: Long
)

/** Derived surfaces and accents for a user's custom 4-colour theme. */
data class CustomThemeSpec(
    val primary: Int,
    val secondary: Int,
    val tertiary: Int,
    val button: Int,
    val onAccent: Int,
    val base: Int,
    val sidebar: Int,
    val content: Int,
    val raised: Int,
    val hover: Int,
    val line: Int,
    val text: Int,
    val textDim: Int,
    val textFaint: Int
)

/**
 * Every published and Radix theme from docs/THEMES.md, plus pure WCAG 2.1
 * contrast math, hex parsing, and HSL/HSV conversions with zero UI dependencies.
 */
object ThemeSpecs {

    val BLACK = ThemeSpec(
        "BLACK", "Black", "Black", false, "Lucense Black: pure obsidian and vivid violet",
        0xFFB078FF, 0xFF000000, 0xFF0A0A0A, 0xFF101010, 0xFF191919, 0xFF232323, 0xFF353535,
        0xFFF5F5F5, 0xFFB4B4B4, 0xFF828282
    )
    val WHITE = ThemeSpec(
        "WHITE", "White", "Black", true, "Lucense White: Radix gray and violet",
        0xFF5F38BF, 0xFFF0F0F0, 0xFFF9F9F9, 0xFFFFFFFF, 0xFFF0F0F0, 0xFFE8E8E8, 0xFFD9D9D9,
        0xFF202020, 0xFF626262, 0xFF757575
    )
    val SLATE = ThemeSpec(
        "SLATE", "Slate", "Slate", false, "Radix slate and electric blue",
        0xFF2E9BFF, 0xFF0A0D12, 0xFF0F131B, 0xFF121720, 0xFF1A212D, 0xFF242C3B, 0xFF343F51,
        0xFFEEF4FC, 0xFFAEB9CA, 0xFF7E8A9E
    )
    val SLATE_LIGHT = ThemeSpec(
        "SLATE_LIGHT", "Slate Light", "Slate", true, "Radix slate and blue",
        0xFF006DCF, 0xFFF0F0F3, 0xFFF9F9FB, 0xFFFCFCFD, 0xFFF0F0F3, 0xFFE8E8EC, 0xFFD9D9E0,
        0xFF1C2024, 0xFF5D6169, 0xFF71747D
    )
    val OCEAN = ThemeSpec(
        "OCEAN", "Ocean", "Ocean", false, "Radix cyan over a slate ladder",
        0xFF00E2FF, 0xFF0B161A, 0xFF101B20, 0xFF101B20, 0xFF17242B, 0xFF1E2C32, 0xFF2E3C43,
        0xFFE6F5FC, 0xFFA6B7BF, 0xFF74858C
    )
    val OCEAN_LIGHT = ThemeSpec(
        "OCEAN_LIGHT", "Ocean Light", "Ocean", true, "Radix cyan over a slate ladder",
        0xFF027892, 0xFFE6F3F5, 0xFFF2FAFB, 0xFFFAFDFE, 0xFFE6F3F5, 0xFFDEEBED, 0xFFD0DDDE,
        0xFF0D3C48, 0xFF586365, 0xFF6A7677
    )
    val SUNSET = ThemeSpec(
        "SUNSET", "Sunset", "Sunset", false, "Radix orange over a sand ladder",
        0xFFFF881A, 0xFF17120E, 0xFF1E160F, 0xFF1E160F, 0xFF28201A, 0xFF302822, 0xFF403832,
        0xFFF8EEE6, 0xFFBBB1A9, 0xFF897F77
    )
    val SUNSET_LIGHT = ThemeSpec(
        "SUNSET_LIGHT", "Sunset Light", "Sunset", true, "Radix orange over a sand ladder",
        0xFFBA4900, 0xFFF7EFE5, 0xFFFFF7ED, 0xFFFEFCFB, 0xFFF7EFE5, 0xFFEFE7DD, 0xFFE0D8CE,
        0xFF251F18, 0xFF676058, 0xFF7B736A
    )
    val MOCHA = ThemeSpec(
        "MOCHA", "Mocha", "Catppuccin", false, "Catppuccin Mocha",
        0xFFC87DFF, 0xFF0E0C15, 0xFF14121D, 0xFF171422, 0xFF211E2E, 0xFF2B273A, 0xFF3C384E,
        0xFFECE8FF, 0xFFBDB6DC, 0xFF8E86B4
    )
    val LATTE = ThemeSpec(
        "LATTE", "Latte", "Catppuccin", true, "Catppuccin Latte",
        0xFF8250D4, 0xFFDCE0E8, 0xFFE6E9EF, 0xFFEFF1F5, 0xFFE6E9EF, 0xFFDCE0E8, 0xFFCCD0DA,
        0xFF42455F, 0xFF565971, 0xFF696C82
    )
    val DRACULA = ThemeSpec(
        "DRACULA", "Dracula", "Dracula", false, "Dracula",
        0xFFBE74FF, 0xFF0E0D15, 0xFF14131D, 0xFF171622, 0xFF21202F, 0xFF2B293C, 0xFF3C3A50,
        0xFFF8F6FF, 0xFFC3BDD8, 0xFF9089B0
    )
    val ALUCARD = ThemeSpec(
        "ALUCARD", "Alucard", "Dracula", true, "Alucard, Dracula's light",
        0xFF644AC9, 0xFFDEDCCF, 0xFFECE9DF, 0xFFFFFBEB, 0xFFEFEDDC, 0xFFDEDCCF, 0xFFCECCC0,
        0xFF1F1F1F, 0xFF4D4A39, 0xFF6C664B
    )
    val TOKYO = ThemeSpec(
        "TOKYO", "Tokyo Night", "Tokyo Night", false, "Tokyo Night",
        0xFF559AFF, 0xFF0A0D14, 0xFF0F131D, 0xFF121723, 0xFF1A2131, 0xFF242C40, 0xFF353E53,
        0xFFE4ECFF, 0xFFA8B5D8, 0xFF7C8AB4
    )
    val TOKYO_DAY = ThemeSpec(
        "TOKYO_DAY", "Tokyo Day", "Tokyo Night", true, "Tokyo Night Light",
        0xFF2959AA, 0xFFD6D8DF, 0xFFD6D8DF, 0xFFE6E7ED, 0xFFE0E0E6, 0xFFD6D8DF, 0xFFC1C2C7,
        0xFF343B59, 0xFF4F5369, 0xFF646674
    )
    val ROSE_PINE = ThemeSpec(
        "ROSE_PINE", "Rosé Pine", "Rosé Pine", false, "Rosé Pine",
        0xFFCF7EFF, 0xFF110D16, 0xFF17121D, 0xFF1A1521, 0xFF241E2D, 0xFF2F273A, 0xFF41384E,
        0xFFF3ECFF, 0xFFC3B5D4, 0xFF9585AC
    )
    val DAWN = ThemeSpec(
        "DAWN", "Rosé Pine Dawn", "Rosé Pine", true, "Rosé Pine Dawn",
        0xFF907AA9, 0xFFF2E9E1, 0xFFFAF4ED, 0xFFFFFAF3, 0xFFF4EDE8, 0xFFDFDAD9, 0xFFCECACD,
        0xFF464261, 0xFF605C79, 0xFF757182
    )
    val NORD = ThemeSpec(
        "NORD", "Nord", "Nord", false, "Nord: Polar Night and Frost",
        0xFF3CCDF2, 0xFF0C1219, 0xFF111922, 0xFF141D27, 0xFF1D2835, 0xFF263443, 0xFF374759,
        0xFFECF5FC, 0xFFB2C4D6, 0xFF8095AA
    )
    val SNOW = ThemeSpec(
        "SNOW", "Snow Storm", "Nord", true, "Nord: Snow Storm and Frost",
        0xFF5C7FAA, 0xFFD8DEE9, 0xFFE5E9F0, 0xFFECEFF4, 0xFFE5E8F0, 0xFFD8DEE9, 0xFFCED3DE,
        0xFF2E3440, 0xFF4C566A, 0xFF5F6C86
    )
    val GRUVBOX = ThemeSpec(
        "GRUVBOX", "Gruvbox", "Gruvbox", false, "Gruvbox dark",
        0xFFFFC830, 0xFF12100C, 0xFF1A1711, 0xFF1D1A13, 0xFF27231A, 0xFF322D22, 0xFF453E30,
        0xFFFCF2D2, 0xFFD4C6A4, 0xFF9E9172
    )
    val GRUVBOX_LIGHT = ThemeSpec(
        "GRUVBOX_LIGHT", "Gruvbox Light", "Gruvbox", true, "Gruvbox light",
        0xFFB07108, 0xFFE6DBC0, 0xFFEEE5C9, 0xFFF8F1D4, 0xFFEEE5C9, 0xFFE6DBC0, 0xFFD1C4AA,
        0xFF3C3836, 0xFF504945, 0xFF786B60
    )
    val EVERFOREST = ThemeSpec(
        "EVERFOREST", "Everforest", "Everforest", false, "Everforest dark",
        0xFF6EE655, 0xFF0A120D, 0xFF0F1A13, 0xFF121E17, 0xFF1B2A20, 0xFF24362A, 0xFF354A3C,
        0xFFEBF7EC, 0xFFAAC4B0, 0xFF7D9A84
    )
    val EVERFOREST_LIGHT = ThemeSpec(
        "EVERFOREST_LIGHT", "Everforest Light", "Everforest", true, "Everforest light",
        0xFF7B8D07, 0xFFF2EFDF, 0xFFF8F5E4, 0xFFFFFBEF, 0xFFF8F5E4, 0xFFEDEADA, 0xFFBEC5B2,
        0xFF445159, 0xFF566455, 0xFF6B7669
    )
    val SOLARIZED = ThemeSpec(
        "SOLARIZED", "Solarized", "Solarized", false, "Solarized dark",
        0xFF229EF0, 0xFF05252D, 0xFF0B2A33, 0xFF0B2A33, 0xFF17353E, 0xFF1D3B44, 0xFF4B6167,
        0xFFEEE8D5, 0xFF99A7A7, 0xFF839496
    )
    val DAYLIGHT = ThemeSpec(
        "DAYLIGHT", "Solarized Light", "Solarized", true, "Solarized light",
        0xFF2187CE, 0xFFEEE8D5, 0xFFEEE8D5, 0xFFFDF6E3, 0xFFEEE8D5, 0xFFE7E2CF, 0xFFD2CCB9,
        0xFF073642, 0xFF4C6168, 0xFF5E747C
    )
    val ONE_DARK = ThemeSpec(
        "ONE_DARK", "One Dark", "One", false, "Atom One Dark",
        0xFF3BA8FF, 0xFF0B0F15, 0xFF11161E, 0xFF141A24, 0xFF1D2532, 0xFF273040, 0xFF374254,
        0xFFEAF1FA, 0xFFAAB7CB, 0xFF7D8CA3
    )
    val ONE_LIGHT = ThemeSpec(
        "ONE_LIGHT", "One Light", "One", true, "Atom One Light",
        0xFF4078F2, 0xFFEAEAEB, 0xFFEAEAEB, 0xFFFAFAFA, 0xFFF0F0F1, 0xFFE5E5E6, 0xFFDBDBDC,
        0xFF383A42, 0xFF5D5F6A, 0xFF717278
    )
    val AYU = ThemeSpec(
        "AYU", "Ayu Mirage", "Ayu", false, "Ayu Mirage",
        0xFFFFCA38, 0xFF0C0F16, 0xFF121620, 0xFF151A25, 0xFF1E2433, 0xFF272F41, 0xFF384257,
        0xFFF2EFE4, 0xFFAEB8CC, 0xFF828DA6
    )
    val AYU_LIGHT = ThemeSpec(
        "AYU_LIGHT", "Ayu Light", "Ayu", true, "Ayu Light",
        0xFFBF7507, 0xFFEBEEF0, 0xFFF8F9FA, 0xFFFCFCFC, 0xFFF6F5F6, 0xFFEDEFF1, 0xFFDCDFE3,
        0xFF4A4F54, 0xFF536175, 0xFF6A7585
    )
    val CHRISTMAS = ThemeSpec(
        "CHRISTMAS", "Christmas", "Christmas", false, "Lucense Festive: Pine evergreen and holly crimson",
        0xFFEC404A, 0xFF07120C, 0xFF0D1D13, 0xFF102217, 0xFF1A2F22, 0xFF243C2E, 0xFF364D3F,
        0xFFFFFBF2, 0xFFC0D4C5, 0xFF8CA593
    )
    val CHRISTMAS_LIGHT = ThemeSpec(
        "CHRISTMAS_LIGHT", "Christmas Light", "Christmas", true, "Lucense Festive (light): Warm candlelight snow and cranberry",
        0xFFC42030, 0xFFECE9E0, 0xFFF5F2EA, 0xFFFDFBF5, 0xFFF1EEE6, 0xFFE5E1D7, 0xFFD2CEC3,
        0xFF14291D, 0xFF435D4E, 0xFF5A7364
    )

    val ALL: List<ThemeSpec> = listOf(
        BLACK, WHITE, SLATE, SLATE_LIGHT, OCEAN, OCEAN_LIGHT, SUNSET, SUNSET_LIGHT,
        MOCHA, LATTE, DRACULA, ALUCARD, TOKYO, TOKYO_DAY, ROSE_PINE, DAWN,
        NORD, SNOW, GRUVBOX, GRUVBOX_LIGHT, EVERFOREST, EVERFOREST_LIGHT,
        SOLARIZED, DAYLIGHT, ONE_DARK, ONE_LIGHT, AYU, AYU_LIGHT,
        CHRISTMAS, CHRISTMAS_LIGHT
    )

    private const val INK_DARK: Int = 0xFF10101A.toInt()
    private const val INK_LIGHT: Int = 0xFFF6F6FB.toInt()

    /** Relative luminance per WCAG 2.1. */
    fun relativeLuminance(argb: Int): Double {
        fun channel(v: Int): Double {
            val s = (v and 0xFF) / 255.0
            return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = channel(argb shr 16)
        val g = channel(argb shr 8)
        val b = channel(argb)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** WCAG 2.1 contrast ratio between two opaque ARGB colours (1.0 to 21.0). */
    fun contrast(a: Int, b: Int): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        val hi = max(la, lb)
        val lo = min(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    /** Whichever of near-black or near-white reads better on [backgroundArgb]. */
    fun contrastingInk(backgroundArgb: Int): Int =
        if (contrast(INK_DARK, backgroundArgb) >= contrast(INK_LIGHT, backgroundArgb)) INK_DARK else INK_LIGHT

    fun parseHex(text: String?): Int? {
        val digits = text?.trim()?.removePrefix("#") ?: return null
        val value = digits.toLongOrNull(16) ?: return null
        return when (digits.length) {
            6 -> (0xFF000000L or value).toInt()
            8 -> value.toInt()
            else -> null
        }
    }

    fun formatHex(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)

    /** RGB -> HSV (hue 0..360, sat 0..1, val 0..1). */
    fun rgbToHsv(argb: Int): FloatArray {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val h = when {
            delta < 1e-6f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        val s = if (maxC < 1e-6f) 0f else delta / maxC
        return floatArrayOf(h, s, maxC)
    }

    /** HSV (hue 0..360, sat 0..1, val 0..1) -> opaque ARGB. */
    fun hsvToArgb(h: Float, s: Float, v: Float): Int {
        val hh = ((h % 360f) + 360f) % 360f
        val ss = s.coerceIn(0f, 1f)
        val vv = v.coerceIn(0f, 1f)
        val c = vv * ss
        val x = c * (1f - abs((hh / 60f) % 2f - 1f))
        val m = vv - c
        val (r1, g1, b1) = when {
            hh < 60f -> Triple(c, x, 0f)
            hh < 120f -> Triple(x, c, 0f)
            hh < 180f -> Triple(0f, c, x)
            hh < 240f -> Triple(0f, x, c)
            hh < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** HSL (hue 0..360, sat 0..1, lightness 0..1) -> opaque ARGB. */
    fun hslToArgb(h: Float, s: Float, l: Float): Int {
        val hh = ((h % 360f) + 360f) % 360f
        val ss = s.coerceIn(0f, 1f)
        val ll = l.coerceIn(0f, 1f)
        val c = (1f - abs(2f * ll - 1f)) * ss
        val x = c * (1f - abs((hh / 60f) % 2f - 1f))
        val m = ll - c / 2f
        val (r1, g1, b1) = when {
            hh < 60f -> Triple(c, x, 0f)
            hh < 120f -> Triple(x, c, 0f)
            hh < 180f -> Triple(0f, c, x)
            hh < 240f -> Triple(0f, x, c)
            hh < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * Derives the full set of dark surfaces and high-contrast text tones from
     * the user's 4 chosen colours, matching desktop's ThemeColors.from().
     */
    fun customFrom(primary: Int, secondary: Int, tertiary: Int, button: Int): CustomThemeSpec {
        val hsv = rgbToHsv(primary)
        val hue = hsv[0]
        val tint = hsv[1].coerceIn(0.08f, 0.75f)
        fun surface(saturation: Float, lightness: Float): Int =
            hslToArgb(hue, (saturation * tint).coerceIn(0f, 1f), lightness)

        return CustomThemeSpec(
            primary = primary,
            secondary = secondary,
            tertiary = tertiary,
            button = button,
            onAccent = contrastingInk(primary),
            base = surface(0.30f, 0.061f),
            sidebar = surface(0.33f, 0.094f),
            content = surface(0.24f, 0.098f),
            raised = surface(0.24f, 0.129f),
            hover = surface(0.26f, 0.169f),
            line = surface(0.22f, 0.180f),
            text = surface(0.18f, 0.967f),
            textDim = surface(0.13f, 0.820f),
            textFaint = surface(0.10f, 0.660f)
        )
    }
}
