package com.exo.musicplayer.ui.common

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.ui.theme.LocalUiTokens
import kotlin.math.roundToInt

/**
 * Minimal rounded bar slider that thickens while scrubbed and supports tap-to-seek,
 * bidirectional center marks, and A-B loop range markers.
 */
@Composable
fun LineSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    from: Float? = null,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
    description: String? = null,
    markA: Float? = null,
    markB: Float? = null,
    activeColor: Color? = null,
    trackColor: Color? = null
) {
    val tokens = LocalUiTokens.current
    val accent = activeColor ?: tokens.accent
    val rest = trackColor ?: tokens.textPrimary.copy(alpha = 0.16f)
    val mark = tokens.textPrimary.copy(alpha = 0.35f)
    val change by rememberUpdatedState(onValueChange)
    val finished by rememberUpdatedState(onValueChangeFinished)
    var held by remember { mutableStateOf(false) }
    var width by remember { mutableFloatStateOf(1f) }
    var dragX by remember { mutableFloatStateOf(0f) }
    val barThickness by animateDpAsState(if (held) 6.dp else 3.5.dp, label = "barThick")
    val handle by animateDpAsState(if (held) 7.dp else 0.dp, label = "handle")
    val inset = with(LocalDensity.current) { 7.dp.toPx() }
    val span = valueRange.endInclusive - valueRange.start

    fun snap(v: Float): Float {
        val f = ((v - valueRange.start) / span).coerceIn(0f, 1f)
        val stops = steps + 1
        val snapped = if (steps > 0) (f * stops).roundToInt() / stops.toFloat() else f
        return valueRange.start + snapped * span
    }

    fun at(x: Float) = snap(valueRange.start + ((x - inset) / (width - 2 * inset)) * span)

    val drag = rememberDraggableState { delta ->
        dragX += delta
        change(at(dragX))
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(34.dp)
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(2 * inset + 1f) }
            .semantics {
                description?.let { contentDescription = it }
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange, steps)
                if (enabled) {
                    setProgress { target ->
                        change(snap(target))
                        finished?.invoke()
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        held = true
                        tryAwaitRelease()
                        held = false
                    },
                    onTap = { position ->
                        change(at(position.x))
                        finished?.invoke()
                    }
                )
            }
            .draggable(
                state = drag,
                orientation = Orientation.Horizontal,
                enabled = enabled,
                onDragStarted = { position ->
                    held = true
                    dragX = position.x
                    change(at(position.x))
                },
                onDragStopped = {
                    held = false
                    finished?.invoke()
                }
            )
    ) {
        val y = size.height / 2f
        val stroke = barThickness.toPx()
        val left = inset
        val right = size.width - inset
        fun xOf(v: Float) = left + (right - left) * ((v - valueRange.start) / span).coerceIn(0f, 1f)
        val x = xOf(value)
        val start = xOf(from ?: valueRange.start)
        drawLine(rest, Offset(left, y), Offset(right, y), stroke, StrokeCap.Round)
        if (from != null) {
            drawLine(mark, Offset(start, y - 6.dp.toPx()), Offset(start, y + 6.dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round)
        }
        if (kotlin.math.abs(x - start) > 0.5f) {
            drawLine(accent.copy(alpha = if (enabled) 1f else 0.4f), Offset(start, y), Offset(x, y), stroke, StrokeCap.Round)
        }
        if (markA != null && markB != null) {
            val xa = xOf(markA)
            val xb = xOf(markB)
            drawLine(accent.copy(alpha = 0.45f), Offset(xa, y), Offset(xb, y), stroke * 1.8f, StrokeCap.Round)
        }
        markA?.let { a ->
            val xa = xOf(a)
            drawLine(accent, Offset(xa, y - 7.dp.toPx()), Offset(xa, y + 7.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
        }
        markB?.let { b ->
            val xb = xOf(b)
            drawLine(accent, Offset(xb, y - 7.dp.toPx()), Offset(xb, y + 7.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
        }
        if (enabled && handle.value > 0.2f) {
            drawCircle(accent, handle.toPx(), Offset(x, y))
        }
    }
}
