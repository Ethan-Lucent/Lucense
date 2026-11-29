package com.exo.musicplayer.ui.common

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Wraps a scrollable [LazyColumn] with a draggable right-edge fast-scroll thumb
 * once the list is long enough to benefit from jumping.
 *
 * Touch target width is 48dp while the visible pill stays slim and unobtrusive.
 */
@Composable
fun FastScrollBox(
    listState: LazyListState,
    modifier: Modifier = Modifier,
    minItems: Int = 15,
    labelForIndex: ((Int) -> String?)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    Box(modifier.fillMaxSize()) {
        content()
        FastScrollThumb(
            listState = listState,
            minItems = minItems,
            labelForIndex = labelForIndex,
            modifier = Modifier.align(Alignment.CenterEnd)
        )
    }
}

@Composable
fun FastScrollThumb(
    listState: LazyListState,
    modifier: Modifier = Modifier,
    minItems: Int = 15,
    labelForIndex: ((Int) -> String?)? = null
) {
    val totalItems by remember(listState) {
        derivedStateOf { listState.layoutInfo.totalItemsCount }
    }
    if (totalItems < minItems) return

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var trackHeightPx by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }

    val scrolling = listState.isScrollInProgress
    LaunchedEffect(scrolling, dragging) {
        if (scrolling || dragging) {
            visible = true
        } else {
            delay(1_400)
            visible = false
        }
    }

    val scrollFraction by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val visibleCount = info.visibleItemsInfo.size
            val maxFirst = (total - visibleCount).coerceAtLeast(1)
            (listState.firstVisibleItemIndex.toFloat() / maxFirst).coerceIn(0f, 1f)
        }
    }
    val fraction = if (dragging) dragFraction else scrollFraction

    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = if (visible) 120 else 320),
        label = "fastScrollAlpha"
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (dragging) 8.dp else 5.dp,
        animationSpec = tween(120),
        label = "fastScrollWidth"
    )
    val thumbHeightDp = 48.dp
    val thumbHeightPx = with(density) { thumbHeightDp.roundToPx() }
    val usablePx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1)
    val thumbOffsetY = (fraction * usablePx).roundToInt()

    fun jumpToY(yPx: Float) {
        val next = ((yPx - thumbHeightPx / 2f) / usablePx).coerceIn(0f, 1f)
        dragFraction = next
        val count = listState.layoutInfo.totalItemsCount
        if (count > 0) {
            val target = (next * (count - 1)).roundToInt().coerceIn(0, count - 1)
            scope.launch { listState.scrollToItem(target) }
        }
    }

    val bubbleText = if (dragging && labelForIndex != null) {
        val idx = (fraction * (totalItems - 1)).roundToInt().coerceIn(0, totalItems - 1)
        labelForIndex(idx)?.takeIf { it.isNotBlank() }
    } else null

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(48.dp)
            .padding(vertical = 8.dp)
            .onSizeChanged { trackHeightPx = it.height }
            .semantics { contentDescription = "Fast scroll" }
            .pointerInput(totalItems, trackHeightPx) {
                detectTapGestures { offset ->
                    dragging = true
                    jumpToY(offset.y)
                    dragging = false
                }
            }
            .pointerInput(totalItems, trackHeightPx) {
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        jumpToY(offset.y)
                    },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        jumpToY(change.position.y)
                    }
                )
            }
    ) {
        if (alpha > 0.01f) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, thumbOffsetY) }
                    .padding(end = 4.dp)
                    .width(thumbWidth)
                    .height(thumbHeightDp)
                    .alpha(alpha)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (dragging) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    )
            )
        }
        if (bubbleText != null) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(12.dp),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(-with(density) { 44.dp.roundToPx() }, thumbOffsetY) }
            ) {
                Text(
                    text = bubbleText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}
