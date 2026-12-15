package com.exo.musicplayer.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.sin

private data class AndroidGarlandBulb(
    val x: Float,
    val y: Float,
    val color: Color,
    val phase: Float
)

private val ANDROID_FESTIVE_BULBS = listOf(
    AndroidGarlandBulb(0.18f, 0.08f, Color(0xFFFF424E), 0.0f),
    AndroidGarlandBulb(0.36f, 0.19f, Color(0xFFFFD166), 1.1f),
    AndroidGarlandBulb(0.54f, 0.21f, Color(0xFF2CE58B), 2.2f),
    AndroidGarlandBulb(0.73f, 0.16f, Color(0xFF5CD6FF), 3.4f),
    AndroidGarlandBulb(0.90f, 0.29f, Color(0xFFFF9F43), 4.5f),
    AndroidGarlandBulb(0.46f, 0.07f, Color(0xFFFF424E), 1.8f),
    AndroidGarlandBulb(0.64f, 0.34f, Color(0xFFFFD166), 2.9f),
    AndroidGarlandBulb(0.79f, 0.45f, Color(0xFF2CE58B), 0.7f),
    AndroidGarlandBulb(0.92f, 0.56f, Color(0xFFFF424E), 3.9f),
    AndroidGarlandBulb(0.95f, 0.77f, Color(0xFF5CD6FF), 5.1f),
    AndroidGarlandBulb(0.54f, 0.45f, Color(0xFFFFD166), 2.6f),
    AndroidGarlandBulb(0.79f, 0.71f, Color(0xFFFF9F43), 4.1f)
)

/**
 * Festive twinkling fairy-light strings draped lightly across the top-right corner.
 * Purely visual Canvas overlay — consumes no pointer events.
 */
@Composable
internal fun ChristmasCornerLights(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "christmasLights")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "christmasLightsPhase"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val wireColor = Color(0xFF1E3B2B).copy(alpha = 0.85f)
        val wireWidth = 1.5f * density

        val upperStrand = Path().apply {
            moveTo(w * 0.06f, 0f)
            quadraticTo(w * 0.52f, h * 0.34f, w, h * 0.28f)
        }
        drawPath(upperStrand, color = wireColor, style = Stroke(width = wireWidth, cap = StrokeCap.Round))

        val lowerStrand = Path().apply {
            moveTo(w * 0.42f, 0f)
            quadraticTo(w * 0.68f, h * 0.52f, w, h * 0.78f)
        }
        drawPath(lowerStrand, color = wireColor, style = Stroke(width = wireWidth, cap = StrokeCap.Round))

        drawLine(wireColor, Offset(w * 0.54f, h * 0.21f), Offset(w * 0.54f, h * 0.45f), strokeWidth = wireWidth * 0.85f)
        drawLine(wireColor, Offset(w * 0.79f, h * 0.45f), Offset(w * 0.79f, h * 0.71f), strokeWidth = wireWidth * 0.85f)

        for (bulb in ANDROID_FESTIVE_BULBS) {
            drawFestiveBulb(
                center = Offset(w * bulb.x, h * bulb.y),
                color = bulb.color,
                twinkle = 0.55f + 0.45f * ((sin((phase + bulb.phase).toDouble()) + 1.0) * 0.5).toFloat()
            )
        }
    }
}

private fun DrawScope.drawFestiveBulb(center: Offset, color: Color, twinkle: Float) {
    val glowRadius = (12f + 4f * twinkle) * density
    val socketW = 4.0f * density
    val socketH = 3.0f * density
    val bulbR = 3.4f * density

    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                color.copy(alpha = 0.42f * twinkle),
                color.copy(alpha = 0.14f * twinkle),
                Color.Transparent
            ),
            center = center.copy(y = center.y + bulbR * 0.8f),
            radius = glowRadius
        ),
        radius = glowRadius,
        center = center.copy(y = center.y + bulbR * 0.8f)
    )

    drawRect(
        color = Color(0xFF203428),
        topLeft = Offset(center.x - socketW / 2f, center.y - socketH * 0.5f),
        size = Size(socketW, socketH)
    )

    val bulbCenter = Offset(center.x, center.y + bulbR * 1.1f)
    drawCircle(
        color = color.copy(alpha = 0.72f + 0.28f * twinkle),
        radius = bulbR,
        center = bulbCenter
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.45f + 0.35f * twinkle),
        radius = bulbR * 0.38f,
        center = Offset(bulbCenter.x - bulbR * 0.28f, bulbCenter.y - bulbR * 0.28f)
    )
}
