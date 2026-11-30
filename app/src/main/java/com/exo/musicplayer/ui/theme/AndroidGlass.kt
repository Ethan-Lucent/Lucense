package com.exo.musicplayer.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp

/**
 * Android liquid-glass surface styling for library song tiles, settings cards,
 * and frosted input fields.
 *
 * Keeps text razor sharp while giving rows and fields strong visual separation
 * over animated backdrops (stars, waves, aurora, reactive shaders) and custom
 * wallpapers without stalling LazyColumn scroll performance.
 */
fun Modifier.liquidGlassSurface(
    shape: Shape = RoundedCornerShape(14.dp),
    highlighted: Boolean = false,
    selected: Boolean = false
): Modifier = composed {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val backdropActive = LocalStarfieldActive.current

    val baseFill = when {
        selected -> scheme.primary.copy(alpha = if (isDark) 0.24f else 0.18f)
        highlighted -> scheme.surfaceContainerHigh.copy(
            alpha = when {
                backdropActive && isDark -> 0.78f
                backdropActive -> 0.86f
                isDark -> 0.72f
                else -> 0.84f
            }
        )
        else -> scheme.surfaceContainerHigh.copy(
            alpha = when {
                backdropActive && isDark -> 0.64f
                backdropActive -> 0.78f
                isDark -> 0.46f
                else -> 0.66f
            }
        )
    }

    val topSheen = when {
        selected -> scheme.primary.copy(alpha = if (isDark) 0.18f else 0.12f)
        highlighted -> scheme.primary.copy(alpha = if (isDark) 0.16f else 0.10f)
        isDark -> Color.White.copy(alpha = if (backdropActive) 0.11f else 0.08f)
        else -> Color.White.copy(alpha = if (backdropActive) 0.48f else 0.36f)
    }
    val bottomShade = when {
        highlighted -> scheme.primary.copy(alpha = if (isDark) 0.06f else 0.04f)
        isDark -> Color.Black.copy(alpha = if (backdropActive) 0.16f else 0.08f)
        else -> scheme.surfaceVariant.copy(alpha = 0.14f)
    }

    val borderBrush = when {
        selected -> Brush.verticalGradient(
            listOf(scheme.primary.copy(alpha = 0.85f), scheme.primary.copy(alpha = 0.42f))
        )
        highlighted -> Brush.verticalGradient(
            listOf(scheme.primary.copy(alpha = 0.68f), scheme.primary.copy(alpha = 0.22f))
        )
        isDark -> Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (backdropActive) 0.24f else 0.16f),
                Color.White.copy(alpha = if (backdropActive) 0.07f else 0.05f)
            )
        )
        else -> Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.75f),
                scheme.outlineVariant.copy(alpha = 0.45f)
            )
        )
    }

    this
        .clip(shape)
        .background(baseFill, shape)
        .drawWithContent {
            // Soft directional specular glass sheen behind content.
            drawRect(
                Brush.verticalGradient(
                    0f to topSheen,
                    0.42f to Color.Transparent,
                    1f to bottomShade
                )
            )
            drawContent()
        }
        .border(width = if (highlighted || selected) 1.dp else 0.75.dp, brush = borderBrush, shape = shape)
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

    val unfocusedContainer = scheme.surfaceContainerHigh.copy(
        alpha = when {
            backdropActive && isDark -> 0.72f
            backdropActive -> 0.84f
            isDark -> 0.58f
            else -> 0.76f
        }
    )
    val focusedContainer = scheme.surfaceContainerHigh.copy(
        alpha = when {
            backdropActive && isDark -> 0.86f
            backdropActive -> 0.94f
            isDark -> 0.76f
            else -> 0.90f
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
