package com.exo.musicplayer.ui.common

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.exo.musicplayer.data.youtube.PreviewState
import com.exo.musicplayer.data.youtube.StreamQueue
import com.exo.musicplayer.ui.theme.liquidGlassSurface

/**
 * The small player for whatever is being previewed: a YouTube result from
 * Identify, a song's clip from Discover, or the song an artist or a genre is
 * heard by.
 *
 * It sits above the tabs on every page, because a preview used to be stoppable
 * only from the row that started it, and that row is gone the moment you
 * scroll or change page. It says what is playing, pauses it, and the X closes
 * it. Nothing is drawn when nothing is being previewed.
 */
@Composable
fun PreviewBar(
    state: PreviewState,
    onPauseResume: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** The list being streamed, when this is one of its songs: adds previous, next and download. */
    stream: StreamQueue? = null,
    onPrevious: () -> Unit = {},
    onNext: () -> Unit = {},
    onKeep: () -> Unit = {}
) {
    if (!state.active) return
    val label = state.label
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .liquidGlassSurface(shape = shape, highlighted = true)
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
                        .background(scheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Headphones,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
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
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${if (stream != null) "Streaming" else "Preview"} · ${state.status}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = if (state.error != null) scheme.error else scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (stream != null) {
                    IconButton(onClick = onKeep, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.Download, "Download this one", Modifier.size(20.dp))
                    }
                    IconButton(onClick = onPrevious, enabled = stream.hasPrevious, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(20.dp))
                    }
                }
                when {
                    state.loading -> Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = scheme.primary)
                    }
                    state.error != null -> Unit
                    else -> IconButton(onClick = onPauseResume, modifier = Modifier.size(42.dp)) {
                        Icon(
                            imageVector = when {
                                state.ended -> Icons.Default.Replay
                                state.paused -> Icons.Default.PlayArrow
                                else -> Icons.Default.Pause
                            },
                            contentDescription = when {
                                state.ended -> "Play it again"
                                state.paused -> "Carry on"
                                else -> "Pause the preview"
                            },
                            tint = scheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                if (stream != null) {
                    IconButton(onClick = onNext, enabled = stream.hasNext, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.SkipNext, "Next", Modifier.size(20.dp))
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Close, "Close the preview", Modifier.size(18.dp))
                }
            }
            if (state.loading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 4.dp)
                        .height(2.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = scheme.primary,
                    trackColor = scheme.onSurface.copy(alpha = 0.12f)
                )
            } else if (state.durationSeconds > 0 && state.error == null) {
                LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 4.dp)
                        .height(2.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = scheme.primary,
                    trackColor = scheme.onSurface.copy(alpha = 0.12f),
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {}
                )
            }
        }
    }
}
