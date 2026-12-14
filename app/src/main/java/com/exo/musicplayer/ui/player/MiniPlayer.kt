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
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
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
import com.exo.musicplayer.ui.theme.AndroidReactiveShaders
import com.exo.musicplayer.ui.theme.LiveEqualizerBars
import com.exo.musicplayer.ui.theme.liquidGlassSurface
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
        val scheme = MaterialTheme.colorScheme
        val accent = scheme.primary
        val isDark = scheme.surface.luminance() < 0.5f
        val shape = RoundedCornerShape(14.dp)
        val swipeThresholdPx = with(LocalDensity.current) { 28.dp.toPx() }
        var dragAccum by remember(track?.id) { mutableFloatStateOf(0f) }
        var triggered by remember(track?.id) { mutableFloatStateOf(0f) }

        val playScale by animateFloatAsState(
            targetValue = if (state.isPlaying) 1f else 0.94f,
            animationSpec = spring(dampingRatio = 0.65f, stiffness = 400f),
            label = "miniPlayScale"
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 5.dp)
                .shadow(
                    elevation = 12.dp,
                    shape = shape,
                    ambientColor = accent.copy(alpha = if (isDark) 0.28f else 0.16f),
                    spotColor = accent.copy(alpha = if (isDark) 0.34f else 0.18f)
                )
                .height(IntrinsicSize.Min)
                .liquidGlassSurface(shape = shape, highlighted = true)
                .pointerInput(track?.id) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            dragAccum = 0f
                            triggered = 0f
                        },
                        onVerticalDrag = { _, dragAmount ->
                            dragAccum += dragAmount
                            if (dragAccum < -swipeThresholdPx && triggered == 0f) {
                                triggered = 1f
                                onExpand()
                            }
                        }
                    )
                }
        ) {
            // Subtle cover-art ambient glow behind the content (strictly Lucense artwork).
            val artFile = track?.artPath?.let { File(it) }?.takeIf { it.isFile }
            if (artFile != null) {
                AsyncImage(
                    model = artFile,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        .clip(shape)
                        .let {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                it.blur(24.dp, BlurredEdgeTreatment.Rectangle)
                            } else {
                                it
                            }
                        }
                        .alpha(if (isDark) 0.24f else 0.14f)
                )
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            (if (isDark) Color.Black else scheme.surface).copy(alpha = if (isDark) 0.42f else 0.58f)
                        )
                )
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .drawWithContent {
                        drawContent()
                        drawRect(AndroidReactiveShaders.miniPlayerRefractiveBrush(size.width, size.height, accent, isDark))
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onExpand)
                        .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(
                                0.5.dp,
                                Color.White.copy(alpha = if (isDark) 0.10f else 0.35f),
                                RoundedCornerShape(8.dp)
                            )
                    ) {
                        Artwork(track = track, size = 42.dp, cornerRadius = 8.dp)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = track?.title.orEmpty(),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.15).sp
                            ),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(1.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (state.isPlaying) {
                                LiveEqualizerBars(
                                    playing = true,
                                    color = accent,
                                    height = 10.dp,
                                    modifier = Modifier.padding(end = 5.dp)
                                )
                            }
                            Text(
                                text = track?.artist?.takeIf { it.isNotBlank() } ?: "Unknown artist",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = onPrevious,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            Icons.Default.SkipPrevious,
                            contentDescription = "Previous",
                            tint = scheme.onSurface.copy(alpha = 0.85f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier
                            .size(42.dp)
                            .graphicsLayer {
                                scaleX = playScale
                                scaleY = playScale
                            }
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            tint = accent,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    IconButton(
                        onClick = onNext,
                        enabled = state.hasNext,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            Icons.Default.SkipNext,
                            contentDescription = "Next",
                            tint = scheme.onSurface.copy(alpha = if (state.hasNext) 0.88f else 0.32f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 4.dp)
                        .height(2.5.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = accent,
                    trackColor = scheme.onSurface.copy(alpha = 0.12f),
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {}
                )
            }
        }
    }
}
