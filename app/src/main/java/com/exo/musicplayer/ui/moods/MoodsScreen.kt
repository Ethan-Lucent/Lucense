package com.exo.musicplayer.ui.moods

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.exo.musicplayer.data.weather.Affinity
import com.exo.musicplayer.data.weather.WeatherSnapshot
import com.exo.musicplayer.ui.MoodState
import com.exo.musicplayer.ui.common.TrackRow
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefEmptyState
import com.exo.musicplayer.ui.theme.RefIconCircle
import com.exo.musicplayer.ui.theme.RefPrimaryButton
import com.exo.musicplayer.util.counted
import kotlin.math.roundToInt

@Composable
fun MoodsScreen(
    state: MoodState,
    currentTrackId: Long?,
    isPlaying: Boolean,
    onRequestPermission: () -> Unit,
    onRefresh: () -> Unit,
    onPlayMix: () -> Unit,
    onPlayFrom: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalUiTokens.current
    Column(modifier.fillMaxSize().background(tokens.canvas)) {
        when (state) {
            is MoodState.NeedsPermission -> RefEmptyState(
                icon = Icons.Rounded.LocationOff,
                title = "Match music to the weather",
                description = "Uses your coarse last-known location locally to check current weather and queue songs you tend to play in similar conditions.",
                action = {
                    RefPrimaryButton(label = "Allow location", onClick = onRequestPermission)
                }
            )

            is MoodState.Loading -> Centered {
                CircularProgressIndicator(color = tokens.accent)
                Spacer(Modifier.height(14.dp))
                Text("Checking weather…", fontSize = 14.sp, color = tokens.textSecondary)
            }

            is MoodState.Unavailable -> RefEmptyState(
                icon = Icons.Rounded.Cloud,
                title = "Weather unavailable",
                description = "No recent location fix or forecast unreachable right now.",
                action = {
                    RefPrimaryButton(label = "Try again", icon = Icons.Rounded.Refresh, onClick = onRefresh)
                }
            )

            is MoodState.Learning -> {
                WeatherHeader(state.weather, onRefresh)
                Centered {
                    Text(
                        "Still learning your taste",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = tokens.textPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Play a few more songs while conditions change so Lucense can map which songs fit each mood.",
                        fontSize = 13.5.sp,
                        color = tokens.textTertiary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(18.dp))
                    val frac = (state.playsRecorded.toFloat() / state.playsNeeded).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(tokens.textPrimary.copy(alpha = 0.14f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(frac)
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(tokens.accent)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${state.playsRecorded} of ${state.playsNeeded} plays recorded",
                        fontSize = 12.sp,
                        color = tokens.textSecondary
                    )
                }
            }

            is MoodState.Ready -> {
                WeatherHeader(state.weather, onRefresh)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RefPrimaryButton(
                        label = "Play mix",
                        icon = Icons.Rounded.PlayArrow,
                        onClick = onPlayMix,
                        height = 38.dp
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "${counted(state.tracks.size, "song")} for ${state.weather.condition.label.lowercase()}",
                        fontSize = 13.sp,
                        color = tokens.textTertiary
                    )
                }
                Spacer(Modifier.height(6.dp))
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(state.tracks, key = { _, t -> t.id }) { index, track ->
                        Column {
                            TrackRow(
                                track = track,
                                isCurrent = track.id == currentTrackId,
                                isPlaying = isPlaying,
                                onClick = { onPlayFrom(index) }
                            )
                            state.affinities[track.id]?.let { affinity ->
                                AffinityNote(affinity, state.weather)
                            }
                        }
                    }
                    item { Spacer(Modifier.height(20.dp)) }
                }
            }
        }
    }
}

@Composable
private fun AffinityNote(affinity: Affinity, weather: WeatherSnapshot) {
    val tokens = LocalUiTokens.current
    val percent = ((affinity.lift - 1.0) * 100).roundToInt()
    Text(
        text = "${affinity.playsInCondition} of ${counted(affinity.totalPlays, "play")} in " +
            "${weather.condition.label.lowercase()} · $percent% above average",
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Medium,
        color = tokens.accent,
        modifier = Modifier.padding(start = 76.dp, bottom = 6.dp, end = 16.dp)
    )
}

@Composable
private fun WeatherHeader(weather: WeatherSnapshot, onRefresh: () -> Unit) {
    val tokens = LocalUiTokens.current
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF0EA5E9).copy(alpha = 0.28f), Color(0xFF6366F1).copy(alpha = 0.24f), tokens.panel)
                )
            )
            .border(0.75.dp, tokens.hairline, shape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(weather.condition.emoji, fontSize = 38.sp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = weather.condition.label,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = tokens.textPrimary
            )
            if (!weather.temperatureC.isNaN()) {
                Text(
                    text = "${weather.temperatureC.roundToInt()}°C right now",
                    fontSize = 13.5.sp,
                    color = tokens.textSecondary
                )
            }
        }
        RefIconCircle(
            icon = Icons.Rounded.Refresh,
            contentDescription = "Refresh weather",
            onClick = onRefresh,
            size = 36.dp
        )
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) { content() }
    }
}
