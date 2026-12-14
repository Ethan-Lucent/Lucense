package com.exo.musicplayer.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Compatibility surface modifier backed by the flat obsidian design tokens.
 */
fun Modifier.liquidGlassSurface(
    shape: Shape = RoundedCornerShape(16.dp),
    highlighted: Boolean = false,
    selected: Boolean = false
): Modifier = composed {
    val tokens = LocalUiTokens.current
    val fill = when {
        selected -> tokens.accentSoft
        highlighted -> tokens.panel
        else -> tokens.elevated
    }
    val borderColor = when {
        selected -> tokens.accent.copy(alpha = 0.40f)
        highlighted -> tokens.hairlineStrong
        else -> tokens.hairline
    }
    this
        .clip(shape)
        .background(fill, shape)
        .border(width = 0.75.dp, color = borderColor, shape = shape)
}

/**
 * Clean borderless row styling for long song lists; elevates softly with a subtle
 * tint only when active ([highlighted]) or multi-selected ([selected]).
 */
fun Modifier.liquidGlassRow(
    shape: Shape = RoundedCornerShape(12.dp),
    highlighted: Boolean = false,
    selected: Boolean = false
): Modifier = composed {
    val tokens = LocalUiTokens.current
    val backdropActive = LocalStarfieldActive.current
    when {
        selected -> this
            .clip(shape)
            .background(tokens.accentSoft, shape)
            .border(0.75.dp, tokens.accent.copy(alpha = 0.35f), shape)
        highlighted -> this
            .clip(shape)
            .background(tokens.textPrimary.copy(alpha = if (tokens.isDark) 0.07f else 0.06f), shape)
        backdropActive -> this
            .clip(shape)
            .background(tokens.surface.copy(alpha = 0.68f), shape)
        else -> this.clip(shape)
    }
}

/**
 * Circular action icon button in the obsidian design language.
 */
@Composable
fun GlassCircleButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    iconSize: Dp = 19.dp,
    active: Boolean = false,
    enabled: Boolean = true,
    tint: Color = if (active) LocalUiTokens.current.accent else LocalUiTokens.current.textPrimary
) {
    RefIconCircle(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        size = size,
        iconSize = iconSize,
        active = active,
        enabled = enabled,
        tint = tint
    )
}

/**
 * Clean flat elevated text-field colors for Material3 [androidx.compose.material3.OutlinedTextField]s.
 */
@Composable
fun glassTextFieldColors(): TextFieldColors {
    val tokens = LocalUiTokens.current
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = tokens.elevated,
        unfocusedContainerColor = tokens.elevated,
        disabledContainerColor = tokens.elevated.copy(alpha = 0.6f),
        errorContainerColor = tokens.elevated,
        focusedBorderColor = tokens.hairlineStrong,
        unfocusedBorderColor = tokens.hairline,
        disabledBorderColor = tokens.hairline.copy(alpha = 0.5f),
        focusedLeadingIconColor = tokens.textPrimary,
        unfocusedLeadingIconColor = tokens.textTertiary,
        focusedTrailingIconColor = tokens.textPrimary,
        unfocusedTrailingIconColor = tokens.textTertiary,
        focusedPlaceholderColor = tokens.textTertiary,
        unfocusedPlaceholderColor = tokens.textTertiary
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
    Box(
        modifier = modifier.refCard(shape = shape),
        content = content
    )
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
