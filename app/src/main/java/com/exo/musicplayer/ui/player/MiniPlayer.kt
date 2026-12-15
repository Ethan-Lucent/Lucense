package com.exo.musicplayer.ui.player

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.playback.PlaybackState
import com.exo.musicplayer.ui.common.Artwork
import com.exo.musicplayer.ui.theme.LiveEqualizerBars
import com.exo.musicplayer.ui.theme.LocalUiTokens
import java.io.File

@Composable
fun MiniPlayer(
    track: Track?,
    state: PlaybackState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = track != null,
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
        modifier = modifier
    ) {
        val tokens = LocalUiTokens.current
        val shape = RoundedCornerShape(14.dp)
        val swipeUpPx = with(LocalDensity.current) { 30.dp.toPx() }
        val swipeSidePx = with(LocalDensity.current) { 48.dp.toPx() }
        var vertOffset by remember(track?.id) { mutableFloatStateOf(0f) }
        var horizAccum by remember(track?.id) { mutableFloatStateOf(0f) }
        var sideTriggered by remember(track?.id) { mutableFloatStateOf(0f) }

        val playScale by animateFloatAsState(
            targetValue = if (state.isPlaying) 1f else 0.92f,
            animationSpec = spring(dampingRatio = 0.65f, stiffness = 420f),
            label = "miniPlayScale"
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .graphicsLayer {
                    translationY = vertOffset
                }
                .shadow(
                    elevation = 14.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.55f),
                    spotColor = Color.Black.copy(alpha = 0.65f)
                )
                .height(56.dp)
                .clip(shape)
                .background(tokens.elevated, shape)
                .border(0.75.dp, tokens.hairline, shape)
                .clickable(onClick = onExpand)
                .pointerInput(track?.id) {
                    detectVerticalDragGestures(
                        onDragStart = { vertOffset = 0f },
                        onVerticalDrag = { _, dy ->
                            vertOffset = (vertOffset + dy * 0.45f).coerceIn(-36f, 0f)
                            if (vertOffset < -swipeUpPx) {
                                vertOffset = 0f
                                onExpand()
                            }
                        },
                        onDragEnd = { vertOffset = 0f },
                        onDragCancel = { vertOffset = 0f }
                    )
                }
                .pointerInput(track?.id) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            horizAccum = 0f
                            sideTriggered = 0f
                        },
                        onHorizontalDrag = { _, dx ->
                            horizAccum += dx
                            if (sideTriggered == 0f) {
                                if (horizAccum < -swipeSidePx && state.hasNext) {
                                    sideTriggered = 1f
                                    onNext()
                                } else if (horizAccum > swipeSidePx) {
                                    sideTriggered = 1f
                                    onPrevious()
                                }
                            }
                        }
                    )
                }
        ) {
            val artFile = track?.artPath?.let { File(it) }?.takeIf { it.isFile }
            if (artFile != null) {
                AsyncImage(
                    model = artFile,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        .scale(1.5f)
                        .let {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                it.blur(24.dp, BlurredEdgeTreatment.Rectangle)
                            } else {
                                it
                            }
                        }
                        .alpha(if (tokens.isDark) 0.36f else 0.20f)
                )
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            if (tokens.isDark) Color.Black.copy(alpha = 0.38f)
                            else tokens.elevated.copy(alpha = 0.62f)
                        )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 9.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .shadow(4.dp, RoundedCornerShape(8.dp))
                        .clip(RoundedCornerShape(8.dp))
                ) {
                    Artwork(track = track, size = 40.dp, cornerRadius = 8.dp)
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track?.title.orEmpty(),
                        color = tokens.textPrimary,
                        fontSize = 15.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.15).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.isPlaying) {
                            LiveEqualizerBars(
                                playing = true,
                                color = tokens.accent,
                                height = 9.dp,
                                modifier = Modifier.padding(end = 5.dp)
                            )
                        }
                        Text(
                            text = track?.artist?.takeIf { it.isNotBlank() } ?: "Unknown Artist",
                            color = tokens.textSecondary,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onPrevious),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous",
                        tint = tokens.textPrimary.copy(alpha = 0.88f),
                        modifier = Modifier.size(22.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onTogglePlayPause)
                        .graphicsLayer {
                            scaleX = playScale
                            scaleY = playScale
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                        tint = tokens.textPrimary,
                        modifier = Modifier.size(25.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(enabled = state.hasNext, onClick = onNext),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        tint = if (state.hasNext) tokens.textPrimary.copy(alpha = 0.88f) else tokens.textTertiary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Bottom inset progress strip matching reference mini-player
            val progress = state.progress.coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 1.5.dp)
                    .height(2.5.dp)
                    .clip(CircleShape)
                    .background(tokens.textPrimary.copy(alpha = 0.14f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(tokens.accent)
                )
            }
        }
    }
}
