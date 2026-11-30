package com.exo.musicplayer.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.exo.musicplayer.data.db.Track
import kotlin.math.abs

/**
 * Subtle deterministic gradient for songs without embedded artwork so they look
 * intentional and luminous instead of dead flat grey squares.
 */
@Composable
private fun rememberArtworkPlaceholderBrush(track: Track?): Brush {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val seed = remember(track?.id, track?.title, track?.artist) {
        val raw = ((track?.title.orEmpty() + "|" + track?.artist.orEmpty()).hashCode())
        abs(raw) % PLACEHOLDER_TINTS.size
    }
    val tint = PLACEHOLDER_TINTS[seed]
    val blendedAccent = lerp(scheme.primary, tint, 0.55f)
    val top = if (isDark) {
        lerp(scheme.surfaceContainerHigh, blendedAccent, 0.30f)
    } else {
        lerp(scheme.surfaceVariant, blendedAccent, 0.24f)
    }
    val bottom = if (isDark) {
        lerp(scheme.surfaceContainerLowest, blendedAccent, 0.12f)
    } else {
        lerp(scheme.surfaceContainerLow, blendedAccent, 0.10f)
    }
    return Brush.linearGradient(colors = listOf(top, bottom))
}

private val PLACEHOLDER_TINTS = listOf(
    Color(0xFF7C6CF6), // indigo violet
    Color(0xFFEC5B9A), // rose
    Color(0xFF38BDF8), // sky
    Color(0xFF34D399), // emerald
    Color(0xFFF59E0B), // amber
    Color(0xFFA78BFA), // lavender
    Color(0xFFFB7185), // coral
    Color(0xFF2DD4BF)  // teal
)

/**
 * Cover art, with a softly tinted gradient note behind it.
 *
 * The placeholder is drawn unconditionally and the image composited over it,
 * rather than checking `File.exists()` first. That check was a synchronous
 * filesystem stat running on the main thread for every row that scrolled into
 * view, which is exactly the kind of per-frame I/O that makes a list feel
 * sticky. Coil already resolves the file on a background dispatcher and simply
 * draws nothing when it is missing, so the note shows through by itself.
 */
@Composable
fun Artwork(
    track: Track?,
    size: Dp,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp
) {
    val shape = RoundedCornerShape(cornerRadius)
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val placeholderBrush = rememberArtworkPlaceholderBrush(track)
    val rimColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(placeholderBrush),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.MusicNote,
            contentDescription = null,
            tint = if (isDark) Color.White.copy(alpha = 0.42f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.size((size / 2.3f).coerceAtMost(44.dp))
        )
        track?.artPath?.let { path ->
            AsyncImage(
                model = path,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        // Subtle hairline inner rim gives every album thumbnail crisp physical separation.
        Box(
            Modifier
                .fillMaxSize()
                .border(0.6.dp, rimColor, shape)
        )
    }
}

/** Large square variant used by the full player and album/artist cards. */
@Composable
fun ArtworkLarge(
    track: Track?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    elevated: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val placeholderBrush = rememberArtworkPlaceholderBrush(track)
    val rimBrush = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (isDark) 0.18f else 0.55f),
            Color.White.copy(alpha = if (isDark) 0.04f else 0.12f)
        )
    )
    val containerMod = if (elevated) {
        modifier
            .fillMaxWidth()
            .shadow(
                elevation = 24.dp,
                shape = shape,
                ambientColor = scheme.primary.copy(alpha = 0.45f),
                spotColor = scheme.primary.copy(alpha = 0.55f)
            )
    } else {
        modifier.fillMaxWidth()
    }
    Box(
        modifier = containerMod
            .clip(shape)
            .background(placeholderBrush),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.MusicNote,
            contentDescription = null,
            tint = if (isDark) Color.White.copy(alpha = 0.36f) else scheme.onSurfaceVariant.copy(alpha = 0.50f),
            modifier = Modifier.size(64.dp)
        )
        track?.artPath?.let { path ->
            AsyncImage(
                model = path,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .border(0.75.dp, rimBrush, shape)
        )
    }
}
