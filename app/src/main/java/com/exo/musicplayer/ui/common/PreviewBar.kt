package com.exo.musicplayer.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.exo.musicplayer.data.youtube.PreviewState
import com.exo.musicplayer.data.youtube.StreamQueue
import com.exo.musicplayer.ui.theme.LocalUiTokens

@Composable
fun PreviewBar(
    state: PreviewState,
    onPauseResume: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    stream: StreamQueue? = null,
    onPrevious: () -> Unit = {},
    onNext: () -> Unit = {},
    onKeep: () -> Unit = {}
) {
    if (!state.active) return
    val tokens = LocalUiTokens.current
    val label = state.label
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(shape)
            .background(tokens.elevated, shape)
            .border(0.75.dp, tokens.hairlineStrong, shape)
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(tokens.panel),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Headphones,
                        contentDescription = null,
                        tint = tokens.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    label?.artworkUrl?.let {
                        AsyncImage(
                            model = it,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        label?.title ?: "Preview",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${if (stream != null) "Streaming" else "Preview"} · ${state.status}",
                        fontSize = 12.sp,
                        color = if (state.error != null) MaterialTheme.colorScheme.error else tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (stream != null) {
                    IconButton(onClick = onKeep, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.Download, "Download", tint = tokens.textPrimary, modifier = Modifier.size(19.dp))
                    }
                    IconButton(onClick = onPrevious, enabled = stream.hasPrevious, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, "Previous", tint = tokens.textPrimary, modifier = Modifier.size(20.dp))
                    }
                }
                when {
                    state.loading -> Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = tokens.accent)
                    }
                    state.error != null -> Unit
                    else -> IconButton(onClick = onPauseResume, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = when {
                                state.ended -> Icons.Rounded.Replay
                                state.paused -> Icons.Rounded.PlayArrow
                                else -> Icons.Rounded.Pause
                            },
                            contentDescription = "Play/Pause preview",
                            tint = tokens.textPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                if (stream != null) {
                    IconButton(onClick = onNext, enabled = stream.hasNext, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.SkipNext, "Next", tint = tokens.textPrimary, modifier = Modifier.size(20.dp))
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Rounded.Close, "Close preview", tint = tokens.textSecondary, modifier = Modifier.size(18.dp))
                }
            }
            if (state.loading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 3.dp)
                        .height(2.5.dp)
                        .clip(CircleShape),
                    color = tokens.accent,
                    trackColor = tokens.textPrimary.copy(alpha = 0.14f)
                )
            } else if (state.durationSeconds > 0 && state.error == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 3.dp)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(tokens.textPrimary.copy(alpha = 0.14f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(state.progress.coerceIn(0f, 1f))
                            .height(2.5.dp)
                            .clip(CircleShape)
                            .background(tokens.accent)
                    )
                }
            }
        }
    }
}
