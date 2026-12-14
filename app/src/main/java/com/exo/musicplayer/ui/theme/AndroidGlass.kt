package com.exo.musicplayer.ui.theme

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Android liquid-glass surface styling for cards, capsules, floating bars,
 * and controls.
 *
 * Uses precision 0.6dp specular rim highlights and softly layered translucent
 * fills so surfaces feel crafted and weightless rather than boxy.
 */
fun Modifier.liquidGlassSurface(
    shape: Shape = RoundedCornerShape(16.dp),
    highlighted: Boolean = false,
    selected: Boolean = false
): Modifier = composed {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val backdropActive = LocalStarfieldActive.current

    val baseFill = when {
        selected -> scheme.primary.copy(alpha = if (isDark) 0.14f else 0.13f)
        highlighted -> scheme.surfaceContainerHigh.copy(
            alpha = when {
                backdropActive && isDark -> 0.88f
                backdropActive -> 0.92f
                isDark -> 0.92f
                else -> 0.95f
            }
        )
        else -> scheme.surfaceContainerLow.copy(
            alpha = when {
                backdropActive && isDark -> 0.78f
                backdropActive -> 0.86f
                isDark -> 0.86f
                else -> 0.90f
            }
        )
    }

    val topSheen = when {
        selected -> scheme.primary.copy(alpha = if (isDark) 0.10f else 0.08f)
        highlighted -> scheme.primary.copy(alpha = if (isDark) 0.09f else 0.06f)
        isDark -> Color.White.copy(alpha = if (backdropActive) 0.055f else 0.04f)
        else -> Color.White.copy(alpha = if (backdropActive) 0.44f else 0.34f)
    }
    val bottomShade = when {
        highlighted -> Color.Black.copy(alpha = if (isDark) 0.12f else 0.03f)
        isDark -> Color.Black.copy(alpha = if (backdropActive) 0.14f else 0.06f)
        else -> scheme.surfaceVariant.copy(alpha = 0.10f)
    }

    val borderBrush = when {
        selected -> Brush.verticalGradient(
            listOf(scheme.primary.copy(alpha = 0.42f), scheme.primary.copy(alpha = 0.22f))
        )
        highlighted -> Brush.verticalGradient(
            listOf(scheme.primary.copy(alpha = 0.36f), Color.White.copy(alpha = if (isDark) 0.08f else 0.18f))
        )
        isDark -> Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (backdropActive) 0.11f else 0.085f),
                Color.White.copy(alpha = if (backdropActive) 0.04f else 0.03f)
            )
        )
        else -> Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.65f),
                scheme.outlineVariant.copy(alpha = 0.30f)
            )
        )
    }

    this
        .clip(shape)
        .background(baseFill, shape)
        .drawWithContent {
            drawRect(
                Brush.verticalGradient(
                    0f to topSheen,
                    0.38f to Color.Transparent,
                    1f to bottomShade
                )
            )
            drawContent()
        }
        .border(width = if (highlighted || selected) 0.85.dp else 0.6.dp, brush = borderBrush, shape = shape)
}

/**
 * Airy, borderless-feel row styling for long song lists:
 *  - Normal rows avoid heavy boxed borders so artwork and typography breathe
 *    (adding only a quiet frosted veil when an animated backdrop/wallpaper is on).
 *  - Playing (`highlighted`) and `selected` rows elevate into luminous Liquid Glass pills.
 */
fun Modifier.liquidGlassRow(
    shape: Shape = RoundedCornerShape(14.dp),
    highlighted: Boolean = false,
    selected: Boolean = false
): Modifier = composed {
    if (highlighted || selected) {
        return@composed liquidGlassSurface(shape = shape, highlighted = highlighted, selected = selected)
    }
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val backdropActive = LocalStarfieldActive.current
    if (!backdropActive) {
        return@composed this.clip(shape)
    }
    val veil = scheme.surfaceContainerLowest.copy(alpha = if (isDark) 0.54f else 0.72f)
    val rim = if (isDark) {
        Color.White.copy(alpha = 0.06f)
    } else {
        scheme.outlineVariant.copy(alpha = 0.22f)
    }
    this
        .clip(shape)
        .background(veil, shape)
        .border(width = 0.5.dp, color = rim, shape = shape)
}

/**
 * Sleek circular frosted icon button used in top bars (Library, Playlists, Player)
 * for a cohesive, custom-crafted glass aesthetic.
 */
@Composable
fun GlassCircleButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    iconSize: Dp = 20.dp,
    active: Boolean = false,
    enabled: Boolean = true,
    tint: Color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
) {
    Box(
        modifier = modifier
            .size(size)
            .liquidGlassSurface(shape = CircleShape, highlighted = active)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.38f),
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Frosted glass container colors for Material3 [androidx.compose.material3.OutlinedTextField]s
 * so labels, typed text, and placeholders stay crisp over busy moving backdrops and wallpapers.
 */
@Composable
fun glassTextFieldColors(): TextFieldColors {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val backdropActive = LocalStarfieldActive.current

    val unfocusedContainer = scheme.surfaceContainerLow.copy(
        alpha = when {
            backdropActive && isDark -> 0.82f
            backdropActive -> 0.90f
            isDark -> 0.70f
            else -> 0.82f
        }
    )
    val focusedContainer = scheme.surfaceContainerLow.copy(
        alpha = when {
            backdropActive && isDark -> 0.92f
            backdropActive -> 0.96f
            isDark -> 0.84f
            else -> 0.94f
        }
    )
    val unfocusedBorder = if (isDark) {
        Color.White.copy(alpha = if (backdropActive) 0.24f else 0.18f)
    } else {
        scheme.outline.copy(alpha = 0.42f)
    }

    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = focusedContainer,
        unfocusedContainerColor = unfocusedContainer,
        disabledContainerColor = unfocusedContainer.copy(alpha = unfocusedContainer.alpha * 0.75f),
        errorContainerColor = unfocusedContainer,
        focusedBorderColor = scheme.primary,
        unfocusedBorderColor = unfocusedBorder,
        disabledBorderColor = unfocusedBorder.copy(alpha = 0.5f),
        focusedLeadingIconColor = scheme.primary,
        unfocusedLeadingIconColor = scheme.onSurfaceVariant,
        focusedTrailingIconColor = scheme.onSurface,
        unfocusedTrailingIconColor = scheme.onSurfaceVariant,
        focusedPlaceholderColor = scheme.onSurfaceVariant.copy(alpha = 0.85f),
        unfocusedPlaceholderColor = scheme.onSurfaceVariant.copy(alpha = 0.80f)
    )
}

/**
 * Wraps an input field with a soft blurred frosted glass backing layer (API 31+
 * RenderEffect blur applied strictly to the under-layer so text stays sharp).
 */
@Composable
fun FrostedFieldBox(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    content: @Composable BoxScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val backdropActive = LocalStarfieldActive.current

    Box(modifier = modifier) {
        val underLayerModifier = Modifier
            .matchParentSize()
            .clip(shape)
            .let { base ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    base.blur(12.dp, BlurredEdgeTreatment.Rectangle)
                } else {
                    base
                }
            }
            .background(
                Brush.verticalGradient(
                    listOf(
                        if (isDark) {
                            Color.White.copy(alpha = if (backdropActive) 0.14f else 0.08f)
                        } else {
                            Color.White.copy(alpha = if (backdropActive) 0.65f else 0.48f)
                        },
                        scheme.surface.copy(alpha = if (backdropActive) 0.55f else 0.35f)
                    )
                )
            )
        Box(underLayerModifier)
        content()
    }
}

/**
 * Animated 3-bar live equalizer indicator for active track rows and the floating mini-player.
 * Animates smoothly while [playing] is true and rests cleanly at low height when paused.
 */
@Composable
fun LiveEqualizerBars(
    playing: Boolean,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    height: Dp = 12.dp
) {
    val transition = rememberInfiniteTransition(label = "eqBars")
    val bar1 by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar1"
    )
    val bar2 by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 0.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 360, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar2"
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 510, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar3"
    )
    val fractions = if (playing) floatArrayOf(bar1, bar2, bar3) else floatArrayOf(0.32f, 0.52f, 0.36f)
    Row(
        modifier = modifier.height(height),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        for (f in fractions) {
            Box(
                Modifier
                    .width(2.5.dp)
                    .fillMaxHeight(f)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(color)
            )
        }
    }
}
