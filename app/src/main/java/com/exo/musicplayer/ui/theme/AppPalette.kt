package com.exo.musicplayer.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.exo.musicplayer.data.theme.CustomThemeSpec
import com.exo.musicplayer.data.theme.ThemeSpec
import com.exo.musicplayer.data.theme.ThemeSpecs

/**
 * A named colour scheme pair.
 *
 * Every family defines both light and dark explicitly using the measured values
 * in [ThemeSpecs] (matching desktop's docs/THEMES.md), keeping all previous
 * Android enum names backward-compatible for saved preferences.
 */
enum class AppPalette(
    val label: String,
    /** Shown in the picker; roughly the palette's primary. */
    val swatch: Color,
    val accent: Color,
    /** Whether the starfield suits this palette by default. */
    val starsByDefault: Boolean,
    val light: ColorScheme,
    val dark: ColorScheme,
    /** Where a published scheme comes from; null for Lucense's own. */
    val credit: String? = null,
    /**
     * Non-null only for legacy fixed-mode aliases (`LATTE`, `DAYLIGHT`) kept so
     * existing saved preferences stay identical. All active families support both modes.
     */
    val fixedDark: Boolean? = null,
    /** Whether this palette sits in the Published schemes section of Appearance. */
    val publishedFamily: Boolean = false,
    /** False for legacy aliases superseded by a paired dark+light family. */
    val showInPicker: Boolean = true
) {
    // ---- Desktop Radix families (dark + light pairs) -------------------------------
    BLACK(
        label = "Black",
        swatch = Color(ThemeSpecs.BLACK.accent),
        accent = Color(ThemeSpecs.BLACK.accent),
        starsByDefault = true,
        light = schemeFrom(ThemeSpecs.WHITE),
        dark = schemeFrom(ThemeSpecs.BLACK)
    ),
    SLATE(
        label = "Slate",
        swatch = Color(ThemeSpecs.SLATE.accent),
        accent = Color(ThemeSpecs.SLATE.accent),
        starsByDefault = false,
        light = schemeFrom(ThemeSpecs.SLATE_LIGHT),
        dark = schemeFrom(ThemeSpecs.SLATE)
    ),
    OCEAN(
        label = "Ocean",
        swatch = Color(ThemeSpecs.OCEAN.accent),
        accent = Color(ThemeSpecs.OCEAN.accent),
        starsByDefault = true,
        light = schemeFrom(ThemeSpecs.OCEAN_LIGHT),
        dark = schemeFrom(ThemeSpecs.OCEAN)
    ),
    SUNSET(
        label = "Sunset",
        swatch = Color(ThemeSpecs.SUNSET.accent),
        accent = Color(ThemeSpecs.SUNSET.accent),
        starsByDefault = false,
        light = schemeFrom(ThemeSpecs.SUNSET_LIGHT),
        dark = schemeFrom(ThemeSpecs.SUNSET)
    ),

    // ---- Lucense Android originals -------------------------------------------------
    MIDNIGHT(
        label = "Midnight",
        swatch = Color(0xFF38BDF8),
        accent = Color(0xFF7DD3FC),
        starsByDefault = true,
        light = lightColorScheme(
            primary = Color(0xFF00668A),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFC5E7FF),
            onPrimaryContainer = Color(0xFF001E2C),
            secondary = Color(0xFF4D616C),
            onSecondary = Color.White,
            tertiary = Color(0xFF5D5B7D),
            background = Color(0xFFF6FAFE),
            onBackground = Color(0xFF171C1F),
            surface = Color(0xFFF6FAFE),
            onSurface = Color(0xFF171C1F),
            surfaceVariant = Color(0xFFDCE4E9),
            onSurfaceVariant = Color(0xFF40484C)
        ),
        dark = darkColorScheme(
            primary = Color(0xFF7DD3FC),
            onPrimary = Color(0xFF00344A),
            primaryContainer = Color(0xFF004C68),
            onPrimaryContainer = Color(0xFFC5E7FF),
            secondary = Color(0xFFB4CAD6),
            onSecondary = Color(0xFF1F333D),
            tertiary = Color(0xFFC6C2EA),
            background = Color(0xFF0E1417),
            onBackground = Color(0xFFFFFFFF),
            surface = Color(0xFF0E1417),
            onSurface = Color(0xFFFFFFFF),
            surfaceVariant = Color(0xFF283238),
            onSurfaceVariant = Color(0xFFDCDCE3)
        )
    ),
    AMETHYST(
        label = "Amethyst",
        swatch = Color(0xFF9D7BEA),
        accent = Color(0xFFD0BCFF),
        starsByDefault = true,
        light = lightColorScheme(
            primary = Color(0xFF6544B0),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFE9DDFF),
            onPrimaryContainer = Color(0xFF210F47),
            secondary = Color(0xFF635B70),
            onSecondary = Color.White,
            tertiary = Color(0xFF7E5260),
            background = Color(0xFFFDF7FF),
            onBackground = Color(0xFF1D1B20),
            surface = Color(0xFFFDF7FF),
            onSurface = Color(0xFF1D1B20),
            surfaceVariant = Color(0xFFE7DFEB),
            onSurfaceVariant = Color(0xFF49454E)
        ),
        dark = darkColorScheme(
            primary = Color(0xFFD0BCFF),
            onPrimary = Color(0xFF371E73),
            primaryContainer = Color(0xFF4D3283),
            onPrimaryContainer = Color(0xFFEADDFF),
            secondary = Color(0xFFCCC2DC),
            onSecondary = Color(0xFF332D41),
            tertiary = Color(0xFFEFB8C8),
            background = Color(0xFF120E1C),
            onBackground = Color(0xFFFFFFFF),
            surface = Color(0xFF120E1C),
            onSurface = Color(0xFFFFFFFF),
            surfaceVariant = Color(0xFF2B2536),
            onSurfaceVariant = Color(0xFFDCDCE3)
        )
    ),
    EMBER(
        label = "Ember",
        swatch = Color(0xFFFF7043),
        accent = Color(0xFFFFB59A),
        starsByDefault = false,
        light = lightColorScheme(
            primary = Color(0xFFA23F16),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFFFDBCF),
            onPrimaryContainer = Color(0xFF3A0B00),
            secondary = Color(0xFF77574C),
            onSecondary = Color.White,
            tertiary = Color(0xFF6C5D2F),
            background = Color(0xFFFFF8F6),
            onBackground = Color(0xFF231917),
            surface = Color(0xFFFFF8F6),
            onSurface = Color(0xFF231917),
            surfaceVariant = Color(0xFFF5DED7),
            onSurfaceVariant = Color(0xFF53433F)
        ),
        dark = darkColorScheme(
            primary = Color(0xFFFFB59A),
            onPrimary = Color(0xFF5E1A00),
            primaryContainer = Color(0xFF852B03),
            onPrimaryContainer = Color(0xFFFFDBCF),
            secondary = Color(0xFFE7BDB1),
            onSecondary = Color(0xFF442A21),
            tertiary = Color(0xFFD8C58D),
            background = Color(0xFF1A110F),
            onBackground = Color(0xFFFFFFFF),
            surface = Color(0xFF1A110F),
            onSurface = Color(0xFFFFFFFF),
            surfaceVariant = Color(0xFF33251F),
            onSurfaceVariant = Color(0xFFDCDCE3)
        )
    ),
    FOREST(
        label = "Forest",
        swatch = Color(0xFF4CAF7D),
        accent = Color(0xFF8FD8AE),
        starsByDefault = false,
        light = lightColorScheme(
            primary = Color(0xFF19653F),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFA5F2C0),
            onPrimaryContainer = Color(0xFF002110),
            secondary = Color(0xFF4E6355),
            onSecondary = Color.White,
            tertiary = Color(0xFF3B6470),
            background = Color(0xFFF5FBF5),
            onBackground = Color(0xFF171D19),
            surface = Color(0xFFF5FBF5),
            onSurface = Color(0xFF171D19),
            surfaceVariant = Color(0xFFDCE5DC),
            onSurfaceVariant = Color(0xFF414942)
        ),
        dark = darkColorScheme(
            primary = Color(0xFF8AD6A6),
            onPrimary = Color(0xFF00391E),
            primaryContainer = Color(0xFF00522F),
            onPrimaryContainer = Color(0xFFA5F2C0),
            secondary = Color(0xFFB4CCBA),
            onSecondary = Color(0xFF203527),
            tertiary = Color(0xFFA3CDDA),
            background = Color(0xFF0F1511),
            onBackground = Color(0xFFFFFFFF),
            surface = Color(0xFF0F1511),
            onSurface = Color(0xFFFFFFFF),
            surfaceVariant = Color(0xFF262E27),
            onSurfaceVariant = Color(0xFFDCDCE3)
        )
    ),
    ROSE(
        label = "Rose",
        swatch = Color(0xFFEC5F87),
        accent = Color(0xFFFFB1C6),
        starsByDefault = false,
        light = lightColorScheme(
            primary = Color(0xFFA53656),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFFFD9E0),
            onPrimaryContainer = Color(0xFF3E0016),
            secondary = Color(0xFF75565C),
            onSecondary = Color.White,
            tertiary = Color(0xFF7A5732),
            background = Color(0xFFFFF8F8),
            onBackground = Color(0xFF201A1B),
            surface = Color(0xFFFFF8F8),
            onSurface = Color(0xFF201A1B),
            surfaceVariant = Color(0xFFF3DDE0),
            onSurfaceVariant = Color(0xFF524345)
        ),
        dark = darkColorScheme(
            primary = Color(0xFFFFB1C6),
            onPrimary = Color(0xFF63012A),
            primaryContainer = Color(0xFF861F40),
            onPrimaryContainer = Color(0xFFFFD9E0),
            secondary = Color(0xFFE4BDC3),
            onSecondary = Color(0xFF43292E),
            tertiary = Color(0xFFECBE8F),
            background = Color(0xFF191113),
            onBackground = Color(0xFFFFFFFF),
            surface = Color(0xFF191113),
            onSurface = Color(0xFFFFFFFF),
            surfaceVariant = Color(0xFF322528),
            onSurfaceVariant = Color(0xFFDCDCE3)
        )
    ),

    // ---- Published families (paired dark + light, exact desktop values) ------------
    MOCHA(
        label = "Catppuccin",
        swatch = Color(ThemeSpecs.MOCHA.accent),
        accent = Color(ThemeSpecs.MOCHA.accent),
        starsByDefault = true,
        light = schemeFrom(ThemeSpecs.LATTE),
        dark = schemeFrom(ThemeSpecs.MOCHA),
        credit = "Catppuccin Mocha / Latte",
        publishedFamily = true
    ),
    DRACULA(
        label = "Dracula",
        swatch = Color(ThemeSpecs.DRACULA.accent),
        accent = Color(ThemeSpecs.DRACULA.accent),
        starsByDefault = true,
        light = schemeFrom(ThemeSpecs.ALUCARD),
        dark = schemeFrom(ThemeSpecs.DRACULA),
        credit = "Dracula / Alucard",
        publishedFamily = true
    ),
    TOKYO(
        label = "Tokyo Night",
        swatch = Color(ThemeSpecs.TOKYO.accent),
        accent = Color(ThemeSpecs.TOKYO.accent),
        starsByDefault = true,
        light = schemeFrom(ThemeSpecs.TOKYO_DAY),
        dark = schemeFrom(ThemeSpecs.TOKYO),
        credit = "Tokyo Night / Tokyo Day",
        publishedFamily = true
    ),
    ROSE_PINE(
        label = "Rosé Pine",
        swatch = Color(ThemeSpecs.ROSE_PINE.accent),
        accent = Color(ThemeSpecs.ROSE_PINE.accent),
        starsByDefault = true,
        light = schemeFrom(ThemeSpecs.DAWN),
        dark = schemeFrom(ThemeSpecs.ROSE_PINE),
        credit = "Rosé Pine / Dawn",
        publishedFamily = true
    ),
    NORD(
        label = "Nord",
        swatch = Color(ThemeSpecs.NORD.accent),
        accent = Color(ThemeSpecs.NORD.accent),
        starsByDefault = true,
        light = schemeFrom(ThemeSpecs.SNOW),
        dark = schemeFrom(ThemeSpecs.NORD),
        credit = "Nord / Snow Storm",
        publishedFamily = true
    ),
    GRUVBOX(
        label = "Gruvbox",
        swatch = Color(ThemeSpecs.GRUVBOX.accent),
        accent = Color(ThemeSpecs.GRUVBOX.accent),
        starsByDefault = true,
        light = schemeFrom(ThemeSpecs.GRUVBOX_LIGHT),
        dark = schemeFrom(ThemeSpecs.GRUVBOX),
        credit = "Gruvbox",
        publishedFamily = true
    ),
    EVERFOREST(
        label = "Everforest",
        swatch = Color(ThemeSpecs.EVERFOREST.accent),
        accent = Color(ThemeSpecs.EVERFOREST.accent),
        starsByDefault = true,
        light = schemeFrom(ThemeSpecs.EVERFOREST_LIGHT),
        dark = schemeFrom(ThemeSpecs.EVERFOREST),
        credit = "Everforest",
        publishedFamily = true
    ),
    SOLARIZED(
        label = "Solarized",
        swatch = Color(ThemeSpecs.SOLARIZED.accent),
        accent = Color(ThemeSpecs.SOLARIZED.accent),
        starsByDefault = true,
        light = schemeFrom(ThemeSpecs.DAYLIGHT),
        dark = schemeFrom(ThemeSpecs.SOLARIZED),
        credit = "Solarized",
        publishedFamily = true
    ),
    ONE_DARK(
        label = "One",
        swatch = Color(ThemeSpecs.ONE_DARK.accent),
        accent = Color(ThemeSpecs.ONE_DARK.accent),
        starsByDefault = true,
        light = schemeFrom(ThemeSpecs.ONE_LIGHT),
        dark = schemeFrom(ThemeSpecs.ONE_DARK),
        credit = "One Dark / One Light",
        publishedFamily = true
    ),
    AYU(
        label = "Ayu",
        swatch = Color(ThemeSpecs.AYU.accent),
        accent = Color(ThemeSpecs.AYU.accent),
        starsByDefault = true,
        light = schemeFrom(ThemeSpecs.AYU_LIGHT),
        dark = schemeFrom(ThemeSpecs.AYU),
        credit = "Ayu Mirage / Light",
        publishedFamily = true
    ),

    // ---- Custom theme (edited in ThemeEditorScreen) --------------------------------
    CUSTOM(
        label = "Custom",
        swatch = Color(ThemeSpecs.MOCHA.accent),
        accent = Color(ThemeSpecs.MOCHA.accent),
        starsByDefault = true,
        light = schemeFrom(ThemeSpecs.MOCHA),
        dark = schemeFrom(ThemeSpecs.MOCHA),
        credit = "Yours",
        fixedDark = true,
        showInPicker = false
    ),

    // ---- Legacy fixed-light aliases kept so saved preferences stay intact ----------
    LATTE(
        label = "Latte",
        swatch = Color(ThemeSpecs.LATTE.accent),
        accent = Color(ThemeSpecs.LATTE.accent),
        starsByDefault = false,
        light = schemeFrom(ThemeSpecs.LATTE),
        dark = schemeFrom(ThemeSpecs.LATTE),
        credit = "Catppuccin Latte",
        fixedDark = false,
        publishedFamily = true,
        showInPicker = false
    ),
    DAYLIGHT(
        label = "Daylight",
        swatch = Color(ThemeSpecs.DAYLIGHT.accent),
        accent = Color(ThemeSpecs.DAYLIGHT.accent),
        starsByDefault = false,
        light = schemeFrom(ThemeSpecs.DAYLIGHT),
        dark = schemeFrom(ThemeSpecs.DAYLIGHT),
        credit = "Solarized Light",
        fixedDark = false,
        publishedFamily = true,
        showInPicker = false
    );

    companion object {
        fun fromName(name: String?): AppPalette =
            entries.firstOrNull { it.name == name } ?: MIDNIGHT
    }
}

/** Light/dark preference, independent of palette. */
enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark");

    companion object {
        fun fromName(name: String?): ThemeMode =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

/** Builds a Material 3 [ColorScheme] from a verified [ThemeSpec]. */
internal fun schemeFrom(spec: ThemeSpec): ColorScheme {
    val a = Color(spec.accent)
    val page = Color(spec.content)
    val up = Color(spec.raised)
    val words = Color(spec.text)
    val container = Color(
        red = up.red * 0.72f + a.red * 0.28f,
        green = up.green * 0.72f + a.green * 0.28f,
        blue = up.blue * 0.72f + a.blue * 0.28f
    )
    val onAccent = Color(ThemeSpecs.contrastingInk(spec.accent.toInt()))
    return if (!spec.light) {
        darkColorScheme(
            primary = a, onPrimary = onAccent,
            primaryContainer = container, onPrimaryContainer = words,
            secondary = Color(spec.textDim), onSecondary = Color(spec.base),
            secondaryContainer = up, onSecondaryContainer = words,
            tertiary = a, onTertiary = onAccent,
            background = page, onBackground = words,
            surface = page, onSurface = words,
            surfaceVariant = up, onSurfaceVariant = Color(spec.textDim),
            surfaceContainerLowest = Color(spec.base), surfaceContainerLow = Color(spec.sidebar),
            surfaceContainer = Color(spec.sidebar), surfaceContainerHigh = up,
            surfaceContainerHighest = Color(spec.hover),
            outline = Color(spec.textFaint), outlineVariant = Color(spec.line),
            inverseSurface = words, inverseOnSurface = page, inversePrimary = a
        )
    } else {
        lightColorScheme(
            primary = a, onPrimary = onAccent,
            primaryContainer = container, onPrimaryContainer = words,
            secondary = Color(spec.textDim), onSecondary = Color.White,
            secondaryContainer = up, onSecondaryContainer = words,
            tertiary = a, onTertiary = onAccent,
            background = page, onBackground = words,
            surface = page, onSurface = words,
            surfaceVariant = up, onSurfaceVariant = Color(spec.textDim),
            surfaceContainerLowest = Color.White, surfaceContainerLow = Color(spec.sidebar),
            surfaceContainer = Color(spec.sidebar), surfaceContainerHigh = Color(spec.base),
            surfaceContainerHighest = Color(spec.hover),
            outline = Color(spec.textFaint), outlineVariant = Color(spec.line),
            inverseSurface = words, inverseOnSurface = page, inversePrimary = a
        )
    }
}

/** Builds a Material 3 [ColorScheme] from the user's custom 4-colour theme. */
internal fun customColorScheme(spec: CustomThemeSpec): ColorScheme {
    val words = Color(spec.text)
    val page = Color(spec.content)
    return darkColorScheme(
        primary = Color(spec.primary),
        onPrimary = Color(spec.onAccent),
        primaryContainer = Color(spec.button),
        onPrimaryContainer = Color(ThemeSpecs.contrastingInk(spec.button)),
        secondary = Color(spec.secondary),
        onSecondary = Color(ThemeSpecs.contrastingInk(spec.secondary)),
        secondaryContainer = Color(spec.tertiary),
        onSecondaryContainer = words,
        tertiary = Color(spec.tertiary),
        onTertiary = Color(ThemeSpecs.contrastingInk(spec.tertiary)),
        background = page,
        onBackground = words,
        surface = page,
        onSurface = words,
        surfaceVariant = Color(spec.raised),
        onSurfaceVariant = Color(spec.textDim),
        surfaceContainerLowest = Color(spec.base),
        surfaceContainerLow = Color(spec.sidebar),
        surfaceContainer = Color(spec.sidebar),
        surfaceContainerHigh = Color(spec.raised),
        surfaceContainerHighest = Color(spec.hover),
        outline = Color(spec.textFaint),
        outlineVariant = Color(spec.line),
        inverseSurface = words,
        inverseOnSurface = page,
        inversePrimary = Color(spec.primary)
    )
}
