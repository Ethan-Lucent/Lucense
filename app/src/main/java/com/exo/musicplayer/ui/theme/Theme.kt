package com.exo.musicplayer.ui.theme

import android.annotation.SuppressLint
import com.exo.musicplayer.data.art.CoverColour
import coil.request.SuccessResult
import coil.request.ImageRequest
import coil.imageLoader
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.ColorScheme
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import com.exo.musicplayer.playback.Spectrum
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * True when the starfield is painted behind the app.
 *
 * Screens read this to drop their own opaque background — a Scaffold's default
 * container colour would otherwise cover the stars completely.
 */
val LocalStarfieldActive = staticCompositionLocalOf { false }

/** Whether the stars themselves are showing, which [LocalStarfieldActive] no longer says alone. */
val LocalStarsVisible = staticCompositionLocalOf { false }

/** The user's wallpaper, decoded, and how far it is dimmed; null for none. */
val LocalWallpaper = staticCompositionLocalOf<ImageBitmap?> { null }
val LocalWallpaperDim = staticCompositionLocalOf { 0.45f }

/** Lyric colours chosen in Appearance; null follows the theme. */
data class LyricsColors(val active: Color? = null, val inactive: Color? = null)

val LocalLyricsColors = staticCompositionLocalOf { LyricsColors() }

/** Slightly rounder than the Material default; softer without looking like a toy. */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/** Bold editorial typography scale matching the obsidian reference aesthetic. */
private val AppTypography = Typography(
    headlineLarge = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 30.sp,
        lineHeight = 34.sp,
        letterSpacing = (-1.0).sp
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 31.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.4).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 20.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.4).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.2).sp
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        letterSpacing = (-0.1).sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.1).sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.sp
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.1.sp
    )
)

@Composable
fun MusicPlayerTheme(
    theme: ThemeState = ThemeState(),
    /** The song playing, for the Waves background; null draws its idle ribbon. */
    song: SongShape? = null,
    /** The playing song's artwork, for colours from the cover. */
    coverArt: String? = null,
    content: @Composable () -> Unit
) {
    val effectivePalette = theme.effectivePalette

    // A published scheme is light or dark by design; the setting only steers
    // the palettes that have both, and Material You.
    val dark = effectivePalette.fixedDark?.takeUnless { theme.dynamicColor } ?: when (theme.mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current

    val baseScheme = when {
        theme.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        effectivePalette == AppPalette.CUSTOM ->
            customColorScheme(
                com.exo.musicplayer.data.theme.ThemeSpecs.customFrom(
                    primary = theme.customPrimary,
                    secondary = theme.customSecondary,
                    tertiary = theme.customTertiary,
                    button = theme.customButton
                )
            )

        dark -> effectivePalette.dark
        else -> effectivePalette.light
    }

    // Colours from the cover, after Riff (github.com/rootscripts/riff, MIT):
    // the palette stays and its accent follows the artwork, easing between songs.
    // The last song's colour holds while the next cover is read.
    // Lint misses the value set from an if expression; it is set.
    @SuppressLint("ProduceStateDoesNotAssignValue")
    val coverAccent by produceState<Color?>(null, theme.coverColours, coverArt, baseScheme.background) {
        value = if (theme.coverColours && coverArt != null) {
            accentFromCover(context, coverArt, baseScheme.background)
        } else {
            null
        }
    }
    val accent by animateColorAsState(coverAccent ?: baseScheme.primary, tween(500), label = "accent")
    val colorScheme = if (theme.coverColours) baseScheme.withAccent(accent) else baseScheme

    // Stars only in dark mode: on a light background they read as smudges.
    // The other backgrounds are drawn in the accent, so they hold up on both.
    val style = when {
        theme.backdrop == BackdropStyle.STARS && !dark -> BackdropStyle.NONE
        theme.isChristmasActive -> BackdropStyle.SNOW
        else -> theme.backdrop
    }
    val starsActive = style == BackdropStyle.STARS

    // Decoded off the main thread, and again only when a new picture is chosen.
    // Lint misses the value set from an if expression; it is set.
    @SuppressLint("ProduceStateDoesNotAssignValue")
    val wallpaper by produceState<ImageBitmap?>(null, theme.wallpaper) {
        value = if (theme.wallpaper == 0L) {
            null
        } else {
            withContext(Dispatchers.IO) { decodeWallpaper(File(context.filesDir, "wallpaper.img")) }
        }
    }
    val backdrop = style != BackdropStyle.NONE || wallpaper != null

    val uiTokens = uiTokensFrom(colorScheme, dark)

    MaterialTheme(colorScheme = colorScheme, typography = AppTypography, shapes = AppShapes) {
        CompositionLocalProvider(
            LocalUiTokens provides uiTokens,
            LocalStarfieldActive provides backdrop,
            LocalStarsVisible provides starsActive,
            LocalWallpaper provides wallpaper,
            LocalWallpaperDim provides theme.wallpaperDim,
            LocalBackdrop provides BackdropSpec(
                style = style,
                color = theme.backdropColor?.let { Color(it) }
                    ?: when {
                        theme.isChristmasActive && style == BackdropStyle.SNOW -> Color(0xFFEAF4FF)
                        style == BackdropStyle.STARS -> starTint(colorScheme.primary)
                        else -> colorScheme.primary
                    },
                reactiveMode = theme.reactiveMode,
                reactiveIntensity = theme.reactiveIntensity,
                song = song
            ),
            LocalLyricsColors provides LyricsColors(
                active = theme.lyricsActive?.let { Color(it) },
                inactive = theme.lyricsInactive?.let { Color(it) }
            )
        ) {
            if (backdrop) {
                Box(Modifier.fillMaxSize()) {
                    if (wallpaper == null) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(
                                    // Mixed solid: a see-through middle lets the black
                                    // window through, which greys out light themes.
                                    Brush.verticalGradient(
                                        listOf(
                                            colorScheme.background,
                                            lerp(colorScheme.background, colorScheme.surfaceVariant, 0.5f),
                                            colorScheme.background
                                        )
                                    )
                                )
                        )
                    }
                    ScreenBackdrop()
                    content()
                    if (theme.isChristmasActive) {
                        ChristmasCornerLights(
                            Modifier
                                .align(Alignment.TopEnd)
                                .windowInsetsPadding(WindowInsets.statusBars)
                                .size(185.dp, 108.dp)
                        )
                    }
                }
            } else {
                content()
            }
        }
    }
}

/**
 * The wallpaper, dimmed in the theme's background colour, with the stars over
 * it when they are on. Full-screen pages that cover the app draw this so they
 * keep the same backdrop.
 */
@Composable
fun ScreenBackdrop() {
    val wallpaper = LocalWallpaper.current
    Box(Modifier.fillMaxSize()) {
        if (wallpaper != null) {
            Image(
                wallpaper,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = LocalWallpaperDim.current))
            )
        }
        LocalBackdrop.current?.let { spec ->
            AppBackdrop(
                style = spec.style,
                color = spec.color,
                spectrum = Spectrum.analyser,
                reactiveMode = spec.reactiveMode,
                reactiveIntensity = spec.reactiveIntensity,
                song = spec.song,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/** The background in use, so every full-screen page can draw the same one. */
data class BackdropSpec(
    val style: BackdropStyle,
    val color: Color,
    val reactiveMode: ReactiveMode,
    val reactiveIntensity: ReactiveIntensity = ReactiveIntensity.BALANCED,
    val song: SongShape?
)

val LocalBackdrop = staticCompositionLocalOf<BackdropSpec?> { null }

/** A phone-screen-sized decode: the long edge at most 2400 px, whatever the photo's size. */
private fun decodeWallpaper(file: File): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2400) sample *= 2
    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()

/** Stars pick up a hint of the palette so they belong to the theme. */
private fun starTint(primary: Color): Color = Color(
    red = (primary.red * 0.35f + 0.65f).coerceIn(0f, 1f),
    green = (primary.green * 0.35f + 0.65f).coerceIn(0f, 1f),
    blue = (primary.blue * 0.35f + 0.68f).coerceIn(0f, 1f),
    alpha = 1f
)

/** The scheme with another accent, its container mixed cleanly from the raised surface. */
private fun ColorScheme.withAccent(accent: Color): ColorScheme {
    val isDark = background.luminance() < 0.5f
    val on = if (accent.luminance() > 0.4f) Color(0xFF15131A) else Color.White
    val container = lerp(surfaceContainerHigh, accent, if (isDark) 0.14f else 0.13f)
    val onContainer = if (isDark) lerp(onSurface, accent, 0.42f) else onSurface
    return copy(
        primary = accent,
        onPrimary = on,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        tertiary = accent,
        onTertiary = on,
        inversePrimary = accent,
        surfaceTint = accent
    )
}

/** The cover's accent, read from a small copy of it; null when it has no colour worth taking. */
private suspend fun accentFromCover(context: Context, art: String, background: Color): Color? =
    withContext(Dispatchers.IO) {
        runCatching {
            val request = ImageRequest.Builder(context).data(art).size(64).allowHardware(false).build()
            val drawable = (context.imageLoader.execute(request) as? SuccessResult)?.drawable ?: return@runCatching null
            val bitmap = drawable.toBitmap(64, 64)
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            CoverColour.accentFrom(pixels, background.toArgb())?.let { Color(it) }
        }.getOrNull()
    }
