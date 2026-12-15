package com.exo.musicplayer.ui.theme

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class ThemeState(
    val palette: AppPalette = AppPalette.OBSIDIAN,
    val mode: ThemeMode = ThemeMode.DARK,
    val dynamicColor: Boolean = false,
    val stars: Boolean = false,
    /** The moving background, off by default in the obsidian UI. */
    val backdrop: BackdropStyle = BackdropStyle.NONE,
    val reactiveMode: ReactiveMode = ReactiveMode.BALL,
    val reactiveIntensity: ReactiveIntensity = ReactiveIntensity.BALANCED,
    /** When the wallpaper was last set, so a new picture reloads; 0 for none. */
    val wallpaper: Long = 0L,
    val wallpaperDim: Float = 0.45f,
    /** ARGB colours for the lyric line being sung and the others; null follows the theme. */
    val lyricsActive: Int? = null,
    val lyricsInactive: Int? = null,
    /** The accent follows the cover of the song playing. */
    val coverColours: Boolean = false,
    /** Custom 4-colour theme (used when [palette] == [AppPalette.CUSTOM]). */
    val customPrimary: Int = DEFAULT_CUSTOM_PRIMARY,
    val customSecondary: Int = DEFAULT_CUSTOM_SECONDARY,
    val customTertiary: Int = DEFAULT_CUSTOM_TERTIARY,
    val customButton: Int = DEFAULT_CUSTOM_BUTTON,
    /** Custom colour for the animated background effect; null follows the theme. */
    val backdropColor: Int? = null,
    /** Automatically applies the seasonal Christmas palette between Dec 1 and Jan 5. */
    val christmasThemeEnabled: Boolean = true
) {
    /** Runtime palette accounting for the seasonal Christmas theme toggle. */
    val effectivePalette: AppPalette
        get() = if (christmasThemeEnabled && com.exo.musicplayer.data.HomeGreetings.isChristmasSeason()) {
            AppPalette.CHRISTMAS
        } else {
            palette
        }

    /** True whenever Christmas visuals (snow & corner lights) should render on Android. */
    val isChristmasActive: Boolean
        get() = effectivePalette == AppPalette.CHRISTMAS && !dynamicColor

    /** Whether any custom colour override is currently in use (so Edit colours stays visible). */
    val hasCustomColours: Boolean
        get() = palette == AppPalette.CUSTOM ||
            backdropColor != null ||
            lyricsActive != null ||
            lyricsInactive != null

    companion object {
        const val DEFAULT_CUSTOM_PRIMARY: Int = 0xFFCBA6F7.toInt()
        const val DEFAULT_CUSTOM_SECONDARY: Int = 0xFF7D6B99.toInt()
        const val DEFAULT_CUSTOM_TERTIARY: Int = 0xFF3E3852.toInt()
        const val DEFAULT_CUSTOM_BUTTON: Int = 0xFF8A71B0.toInt()
    }
}

/**
 * Appearance preferences.
 *
 * Kept in SharedPreferences and mirrored into a StateFlow so the whole UI
 * recomposes the moment a palette is tapped — a theme picker that only takes
 * effect after a restart is a bad theme picker.
 */
class ThemeSettings(context: Context) {

    private val appContext = context.applicationContext

    private val prefs =
        appContext.getSharedPreferences("appearance", Context.MODE_PRIVATE).also { p ->
            if (!p.getBoolean(KEY_UI_V2_MIGRATED, false)) {
                val savedPalette = p.getString(KEY_PALETTE, null)
                val savedBackdrop = p.getString(KEY_BACKDROP, null)
                val isLegacyDefault = savedPalette == null || savedPalette == AppPalette.MIDNIGHT.name
                p.edit().apply {
                    putBoolean(KEY_UI_V2_MIGRATED, true)
                    if (isLegacyDefault) {
                        putString(KEY_PALETTE, AppPalette.OBSIDIAN.name)
                        if (!p.contains(KEY_MODE)) putString(KEY_MODE, ThemeMode.DARK.name)
                        if (savedBackdrop == null || savedBackdrop == BackdropStyle.STARS.name) {
                            putString(KEY_BACKDROP, BackdropStyle.NONE.name)
                            putBoolean(KEY_STARS, false)
                        }
                    }
                }.apply()
            }
        }

    /** Lucense's own copy of the wallpaper, so moving or deleting the original doesn't lose it. */
    val wallpaperFile: File get() = File(appContext.filesDir, "wallpaper.img")

    private val _state = MutableStateFlow(
        ThemeState(
            palette = AppPalette.fromName(prefs.getString(KEY_PALETTE, null)),
            mode = prefs.getString(KEY_MODE, null)?.let { ThemeMode.fromName(it) } ?: ThemeMode.DARK,
            dynamicColor = prefs.getBoolean(KEY_DYNAMIC, false),
            stars = prefs.getBoolean(
                KEY_STARS,
                AppPalette.fromName(prefs.getString(KEY_PALETTE, null)).starsByDefault
            ),
            backdrop = BackdropStyle.fromName(prefs.getString(KEY_BACKDROP, null))
                ?: if (prefs.getBoolean(KEY_STARS, AppPalette.fromName(prefs.getString(KEY_PALETTE, null)).starsByDefault)) {
                    BackdropStyle.STARS
                } else {
                    BackdropStyle.NONE
                },
            reactiveMode = ReactiveMode.fromName(prefs.getString(KEY_REACTIVE, null)),
            reactiveIntensity = ReactiveIntensity.fromName(prefs.getString(KEY_REACTIVE_INTENSITY, null)),
            wallpaper = prefs.getLong(KEY_WALLPAPER, 0L),
            wallpaperDim = prefs.getFloat(KEY_WALLPAPER_DIM, 0.45f),
            lyricsActive = if (prefs.contains(KEY_LYRICS_ACTIVE)) prefs.getInt(KEY_LYRICS_ACTIVE, 0) else null,
            lyricsInactive = if (prefs.contains(KEY_LYRICS_INACTIVE)) prefs.getInt(KEY_LYRICS_INACTIVE, 0) else null,
            coverColours = prefs.getBoolean(KEY_COVER, false),
            customPrimary = prefs.getInt(KEY_CUSTOM_PRIMARY, ThemeState.DEFAULT_CUSTOM_PRIMARY),
            customSecondary = prefs.getInt(KEY_CUSTOM_SECONDARY, ThemeState.DEFAULT_CUSTOM_SECONDARY),
            customTertiary = prefs.getInt(KEY_CUSTOM_TERTIARY, ThemeState.DEFAULT_CUSTOM_TERTIARY),
            customButton = prefs.getInt(KEY_CUSTOM_BUTTON, ThemeState.DEFAULT_CUSTOM_BUTTON),
            backdropColor = if (prefs.contains(KEY_BACKDROP_COLOR)) prefs.getInt(KEY_BACKDROP_COLOR, 0) else null,
            christmasThemeEnabled = prefs.getBoolean(KEY_CHRISTMAS_THEME, true)
        )
    )
    val state: StateFlow<ThemeState> = _state.asStateFlow()

    fun setPalette(palette: AppPalette) {
        val starsTouched = prefs.contains(KEY_STARS)
        val stars = if (starsTouched) _state.value.stars else palette.starsByDefault
        val disableSeasonal = palette != AppPalette.CHRISTMAS &&
            _state.value.christmasThemeEnabled &&
            com.exo.musicplayer.data.HomeGreetings.isChristmasSeason()
        prefs.edit().apply {
            putString(KEY_PALETTE, palette.name)
            putBoolean(KEY_DYNAMIC, false)
            if (disableSeasonal) putBoolean(KEY_CHRISTMAS_THEME, false)
        }.apply()
        _state.value = _state.value.copy(
            palette = palette,
            stars = stars,
            dynamicColor = false,
            christmasThemeEnabled = if (disableSeasonal) false else _state.value.christmasThemeEnabled
        )
    }

    fun setMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_MODE, mode.name).apply()
        _state.value = _state.value.copy(mode = mode)
    }

    fun setDynamicColor(enabled: Boolean) {
        val disableSeasonal = enabled &&
            _state.value.christmasThemeEnabled &&
            com.exo.musicplayer.data.HomeGreetings.isChristmasSeason()
        prefs.edit().apply {
            putBoolean(KEY_DYNAMIC, enabled)
            if (disableSeasonal) putBoolean(KEY_CHRISTMAS_THEME, false)
        }.apply()
        _state.value = _state.value.copy(
            dynamicColor = enabled,
            christmasThemeEnabled = if (disableSeasonal) false else _state.value.christmasThemeEnabled
        )
    }

    fun setCoverColours(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_COVER, enabled).apply()
        _state.value = _state.value.copy(coverColours = enabled)
    }

    fun setBackdrop(style: BackdropStyle) {
        prefs.edit().putString(KEY_BACKDROP, style.name).putBoolean(KEY_STARS, style == BackdropStyle.STARS).apply()
        _state.value = _state.value.copy(backdrop = style, stars = style == BackdropStyle.STARS)
    }

    fun setReactiveMode(mode: ReactiveMode) {
        prefs.edit().putString(KEY_REACTIVE, mode.name).apply()
        _state.value = _state.value.copy(reactiveMode = mode)
    }

    fun setReactiveIntensity(intensity: ReactiveIntensity) {
        prefs.edit().putString(KEY_REACTIVE_INTENSITY, intensity.name).apply()
        _state.value = _state.value.copy(reactiveIntensity = intensity)
    }

    fun setStars(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_STARS, enabled).apply()
        _state.value = _state.value.copy(stars = enabled)
    }

    /** Copies the picture in on a background thread, then shows it. */
    fun setWallpaper(uri: Uri) {
        Thread {
            val copied = runCatching {
                appContext.contentResolver.openInputStream(uri)!!.use { input ->
                    wallpaperFile.outputStream().use { input.copyTo(it) }
                }
            }.isSuccess
            if (copied) {
                val stamp = System.currentTimeMillis()
                prefs.edit().putLong(KEY_WALLPAPER, stamp).apply()
                _state.value = _state.value.copy(wallpaper = stamp)
            }
        }.apply { isDaemon = true }.start()
    }

    fun clearWallpaper() {
        runCatching { wallpaperFile.delete() }
        prefs.edit().remove(KEY_WALLPAPER).apply()
        _state.value = _state.value.copy(wallpaper = 0L)
    }

    fun setWallpaperDim(dim: Float) {
        val clamped = dim.coerceIn(0f, 0.9f)
        prefs.edit().putFloat(KEY_WALLPAPER_DIM, clamped).apply()
        _state.value = _state.value.copy(wallpaperDim = clamped)
    }

    fun setLyricsActive(argb: Int?) {
        prefs.edit().apply { if (argb == null) remove(KEY_LYRICS_ACTIVE) else putInt(KEY_LYRICS_ACTIVE, argb) }.apply()
        _state.value = _state.value.copy(lyricsActive = argb)
    }

    fun setLyricsInactive(argb: Int?) {
        prefs.edit().apply { if (argb == null) remove(KEY_LYRICS_INACTIVE) else putInt(KEY_LYRICS_INACTIVE, argb) }.apply()
        _state.value = _state.value.copy(lyricsInactive = argb)
    }

    fun setCustomTheme(primary: Int, secondary: Int, tertiary: Int, button: Int) {
        val disableSeasonal = _state.value.christmasThemeEnabled &&
            com.exo.musicplayer.data.HomeGreetings.isChristmasSeason()
        prefs.edit().apply {
            putString(KEY_PALETTE, AppPalette.CUSTOM.name)
            putBoolean(KEY_DYNAMIC, false)
            putInt(KEY_CUSTOM_PRIMARY, primary)
            putInt(KEY_CUSTOM_SECONDARY, secondary)
            putInt(KEY_CUSTOM_TERTIARY, tertiary)
            putInt(KEY_CUSTOM_BUTTON, button)
            if (disableSeasonal) putBoolean(KEY_CHRISTMAS_THEME, false)
        }.apply()
        _state.value = _state.value.copy(
            palette = AppPalette.CUSTOM,
            dynamicColor = false,
            christmasThemeEnabled = if (disableSeasonal) false else _state.value.christmasThemeEnabled,
            customPrimary = primary,
            customSecondary = secondary,
            customTertiary = tertiary,
            customButton = button
        )
    }

    fun setBackdropColor(argb: Int?) {
        prefs.edit().apply { if (argb == null) remove(KEY_BACKDROP_COLOR) else putInt(KEY_BACKDROP_COLOR, argb) }.apply()
        _state.value = _state.value.copy(backdropColor = argb)
    }

    fun setChristmasThemeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CHRISTMAS_THEME, enabled).apply()
        _state.value = _state.value.copy(christmasThemeEnabled = enabled)
    }

    private companion object {
        const val KEY_WALLPAPER = "wallpaper"
        const val KEY_WALLPAPER_DIM = "wallpaper_dim"
        const val KEY_LYRICS_ACTIVE = "lyrics_active"
        const val KEY_LYRICS_INACTIVE = "lyrics_inactive"
        const val KEY_PALETTE = "palette"
        const val KEY_MODE = "mode"
        const val KEY_DYNAMIC = "dynamic"
        const val KEY_COVER = "cover_colours"
        const val KEY_STARS = "stars"
        const val KEY_BACKDROP = "backdrop"
        const val KEY_REACTIVE = "reactive_mode"
        const val KEY_REACTIVE_INTENSITY = "reactive_intensity"
        const val KEY_CUSTOM_PRIMARY = "custom_primary"
        const val KEY_CUSTOM_SECONDARY = "custom_secondary"
        const val KEY_CUSTOM_TERTIARY = "custom_tertiary"
        const val KEY_CUSTOM_BUTTON = "custom_button"
        const val KEY_BACKDROP_COLOR = "backdrop_color"
        const val KEY_CHRISTMAS_THEME = "christmas_theme_enabled"
        const val KEY_UI_V2_MIGRATED = "ui_v2_obsidian_migrated"
    }
}
