package com.exo.musicplayer.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowScope
import com.exo.musicplayer.desktop.audio.PlaybackStatus
import com.exo.musicplayer.desktop.data.DesktopController
import com.exo.musicplayer.desktop.system.Platform
import com.exo.musicplayer.util.asDuration
import java.awt.MouseInfo
import java.awt.Rectangle
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The small window that stays on top of everything: what is playing, how far
 * through, and the buttons - for while working in something else, or with the
 * main window away in the tray.
 *
 * It has no frame of its own: drag it anywhere to move it. Under the mouse it
 * shows a button back to the main window and one to close it. The song can
 * be dragged out of it, by its cover, as its file.
 */
@Composable
fun WindowScope.MiniPlayer(
    controller: DesktopController,
    onExpand: () -> Unit,
    onClose: () -> Unit,
    transparentWindow: Boolean = true
) {
    val status by controller.engine.status.collectAsState()
    val card: @Composable () -> Unit = {
        MiniPlayerCard(
            status = status,
            onSeek = { controller.seekFraction(it) },
            onPrevious = { controller.previous() },
            onPlayPause = { controller.togglePlay() },
            onNext = { controller.next() },
            onExpand = onExpand,
            onClose = onClose,
            transparentWindow = transparentWindow
        )
    }
    if (Platform.isLinux) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(window) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        if (currentEvent.buttons.isSecondaryPressed) {
                            if (LinuxFrame.showWindowMenu(window)) {
                                down.consume()
                                return@awaitEachGesture
                            }
                        }
                        val start = MouseInfo.getPointerInfo()?.location ?: return@awaitEachGesture
                        var from = window.location
                        var draggingManually = false
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.none { it.pressed }) break
                            if (event.changes.any { it.isConsumed }) break
                            val at = MouseInfo.getPointerInfo()?.location ?: break
                            if (!draggingManually && (abs(at.x - start.x) > 4 || abs(at.y - start.y) > 4)) {
                                if (LinuxFrame.available && LinuxFrame.startMove(window)) {
                                    event.changes.forEach { it.consume() }
                                    return@awaitEachGesture
                                }
                                draggingManually = true
                                from = window.location
                            }
                            if (draggingManually) {
                                window.setLocation(from.x + at.x - start.x, from.y + at.y - start.y)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
        ) {
            card()
        }
    } else {
        WindowDraggableArea(Modifier.fillMaxSize()) {
            card()
        }
    }
}

/** What the mini player shows, apart from the window it is in. */
@Composable
fun MiniPlayerCard(
    status: PlaybackStatus,
    onSeek: (Float) -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onExpand: () -> Unit,
    onClose: () -> Unit,
    transparentWindow: Boolean = true
) {
    val track = status.track
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = if (transparentWindow) MINI_CARD_ROUNDED_SHAPE else MINI_CARD_SQUARE_SHAPE
    val actionAlpha by animateFloatAsState(if (hovered) 1f else 0.45f)
    val borderColor by animateColorAsState(
        lerp(Palette.Line, Palette.Accent, if (hovered) 0.35f else 0.12f),
        Motion.quick(),
        label = "mini-border"
    )
    val wash = Palette.Accent.copy(alpha = if (Palette.isLight) 0.07f else 0.11f)
    val coverRim = if (Palette.isLight) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.14f)
    val halo = Palette.Accent.copy(alpha = if (hovered) 0.28f else 0.18f)

    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(Palette.Base)
            .drawWithCache {
                val washBrush = Brush.verticalGradient(0f to wash, 1f to Color.Transparent)
                onDrawBehind { drawRect(washBrush) }
            }
            .border(1.dp, borderColor, shape)
            .hoverable(interaction)
    ) {
        Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(
                track,
                78.dp,
                corner = 10.dp,
                modifier = Modifier
                    .border(1.dp, coverRim, MINI_ART_SHAPE)
                    .dragOutFiles(label = { track?.title }) { listOfNotNull(track?.file) }
            )
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            track?.title ?: "Nothing playing",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Palette.Text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            track?.displayArtist ?: "Start a song in Lucense",
                            style = MaterialTheme.typography.labelSmall,
                            color = Palette.TextDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(Modifier.alpha(actionAlpha)) {
                        Small(Icons.Default.OpenInFull, "Open Lucense", 14.dp, onExpand)
                        Small(Icons.Default.Close, "Close the mini player", 15.dp, onClose)
                    }
                }
                Spacer(Modifier.height(4.dp))
                LineSlider(
                    value = status.progress,
                    onSet = onSeek,
                    enabled = track != null,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        status.positionMs.asDuration() + " / " + status.durationMs.asDuration(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.TextFaint,
                        modifier = Modifier.weight(1f)
                    )
                    Round(Icons.Default.SkipPrevious, "Previous", 30.dp, Palette.TextDim, onPrevious)
                    Box(
                        Modifier
                            .padding(horizontal = 4.dp)
                            .size(32.dp)
                            .drawWithCache {
                                val haloBrush = Brush.radialGradient(
                                    listOf(halo, Color.Transparent),
                                    radius = size.maxDimension * 0.85f
                                )
                                onDrawBehind {
                                    drawCircle(haloBrush, radius = size.maxDimension * 0.85f)
                                }
                            }
                            .clip(CircleShape)
                            .background(Palette.Accent)
                            .background(MINI_PLAY_SHEEN)
                            .testTag("mini:play")
                            .clickable(onClick = onPlayPause),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (status.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                            if (status.playing) "Pause" else "Play",
                            Modifier.size(19.dp),
                            tint = Palette.OnAccent
                        )
                    }
                    Round(Icons.Default.SkipNext, "Next", 30.dp, Palette.TextDim, onNext, Modifier.testTag("mini:next"))
                }
            }
        }
    }
}

@Composable
private fun Round(icon: ImageVector, label: String, size: Dp, tint: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, label, Modifier.size(size * 0.62f), tint = tint)
    }
}

@Composable
private fun Small(icon: ImageVector, label: String, size: Dp, onClick: () -> Unit) {
    Box(
        Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, label, Modifier.size(size), tint = Palette.TextDim)
    }
}

private val MINI_CARD_ROUNDED_SHAPE = RoundedCornerShape(16.dp)
private val MINI_CARD_SQUARE_SHAPE = RoundedCornerShape(0.dp)
private val MINI_ART_SHAPE = RoundedCornerShape(10.dp)
private val MINI_PLAY_SHEEN = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent))

/**
 * Resolves the mini player's initial window position from [saved] (`"x,y"` in dp),
 * clamping to the visible display when valid and otherwise tucking it cleanly into
 * the bottom-right corner of [workingArea] (above panels/taskbars like KDE Plasma's).
 */
internal fun resolveMiniPlayerPosition(
    saved: String,
    widthDp: Int,
    heightDp: Int,
    screens: List<Rectangle>,
    workingArea: Rectangle,
    marginDp: Int = 16
): WindowPosition {
    val parsed = saved.split(',')
        .mapNotNull { it.trim().toFloatOrNull() }
        .takeIf { it.size == 2 }
    if (parsed != null && screens.isNotEmpty()) {
        val x = parsed[0].roundToInt()
        val y = parsed[1].roundToInt()
        val rect = Rectangle(x, y, widthDp, heightDp)
        val host = screens.firstOrNull { screen ->
            val intersection = screen.intersection(rect)
            intersection.width >= 48 && intersection.height >= 48
        }
        if (host != null) {
            val maxX = (host.x + host.width - widthDp).coerceAtLeast(host.x)
            val maxY = (host.y + host.height - heightDp).coerceAtLeast(host.y)
            return WindowPosition(x.coerceIn(host.x, maxX).dp, y.coerceIn(host.y, maxY).dp)
        }
    }
    val x = (workingArea.x + workingArea.width - widthDp - marginDp).coerceAtLeast(workingArea.x)
    val y = (workingArea.y + workingArea.height - heightDp - marginDp).coerceAtLeast(workingArea.y)
    return WindowPosition(x.dp, y.dp)
}
