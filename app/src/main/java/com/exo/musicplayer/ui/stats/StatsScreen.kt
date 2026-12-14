package com.exo.musicplayer.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.exo.musicplayer.data.db.HourBucket
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.db.TrackListenTime
import com.exo.musicplayer.data.db.WeatherBucket
import com.exo.musicplayer.data.weather.WeatherCondition
import com.exo.musicplayer.ui.common.Artwork
import com.exo.musicplayer.ui.theme.liquidGlassSurface

@Composable
fun StatsScreen(
    totalListenedMs: Long,
    totalPlays: Int,
    distinctTracks: Int,
    topTracks: List<Pair<Track, TrackListenTime>>,
    topThisWeek: List<Pair<Track, TrackListenTime>>,
    favorites: List<Track>,
    byHour: List<HourBucket>,
    byWeather: List<WeatherBucket>,
    currentTrackId: Long?,
    onPlayTrack: (List<Track>, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (totalPlays == 0 && favorites.isEmpty()) {
        Column(modifier.fillMaxSize()) {
            StatsTitle()
            Box(
                Modifier.fillMaxSize().padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "Play some music and your listening history will show up here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    LazyColumn(modifier.fillMaxSize()) {
        item { StatsTitle() }
        item {
            ListeningHeroCard(
                totalListenedMs = totalListenedMs,
                totalPlays = totalPlays,
                distinctTracks = distinctTracks
            )
        }

        if (topThisWeek.isNotEmpty()) {
            item { SectionHeader("This week") }
            itemsIndexed(topThisWeek, key = { _, p -> "week-${p.first.id}" }) { index, (track, row) ->
                RankedRow(
                    rank = index + 1,
                    track = track,
                    detail = "${humanDuration(row.totalMs)} · ${row.plays} ${if (row.plays == 1) "play" else "plays"}",
                    isCurrent = track.id == currentTrackId,
                    onClick = { onPlayTrack(topThisWeek.map { it.first }, index) }
                )
            }
        }

        if (byHour.isNotEmpty()) {
            item { SectionHeader("When you listen") }
            item { HourChart(byHour) }
        }

        if (byWeather.isNotEmpty()) {
            item { SectionHeader("Weather while listening") }
            item { WeatherChart(byWeather) }
        }

        if (topTracks.isNotEmpty()) {
            item { SectionHeader("Most played of all time") }
            itemsIndexed(topTracks, key = { _, p -> "all-${p.first.id}" }) { index, (track, row) ->
                RankedRow(
                    rank = index + 1,
                    track = track,
                    detail = "${humanDuration(row.totalMs)} · ${row.plays} ${if (row.plays == 1) "play" else "plays"}",
                    isCurrent = track.id == currentTrackId,
                    onClick = { onPlayTrack(topTracks.map { it.first }, index) }
                )
            }
        }

        if (favorites.isNotEmpty()) {
            item { SectionHeader("Favourites") }
            itemsIndexed(favorites, key = { _, t -> "fav-${t.id}" }) { index, track ->
                RankedRow(
                    rank = null,
                    track = track,
                    detail = track.artist ?: "Unknown artist",
                    isCurrent = track.id == currentTrackId,
                    onClick = { onPlayTrack(favorites, index) },
                    trailingFavorite = true
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun ListeningHeroCard(
    totalListenedMs: Long,
    totalPlays: Int,
    distinctTracks: Int
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .liquidGlassSurface(shape = shape, highlighted = true)
            .background(
                Brush.linearGradient(
                    listOf(
                        scheme.primary.copy(alpha = 0.22f),
                        scheme.surfaceContainerHigh.copy(alpha = 0.10f)
                    )
                )
            )
            .padding(18.dp)
    ) {
        Column {
            Text(
                text = "TOTAL LISTENING",
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 1.4.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = scheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = humanDuration(totalListenedMs),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = 38.sp,
                    lineHeight = 42.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.8).sp,
                    fontFeatureSettings = "tnum"
                ),
                color = scheme.onSurface,
                maxLines = 1
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HeroStatPill(label = "Plays", value = totalPlays.toString(), modifier = Modifier.weight(1f))
                HeroStatPill(label = "Songs", value = distinctTracks.toString(), modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun HeroStatPill(label: String, value: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(scheme.surfaceContainerLowest.copy(alpha = 0.45f))
            .border(0.6.dp, scheme.outlineVariant.copy(alpha = 0.35f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = scheme.primary
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp)
    )
}

@Composable
private fun RankedRow(
    rank: Int?,
    track: Track,
    detail: String,
    isCurrent: Boolean,
    onClick: () -> Unit,
    trailingFavorite: Boolean = false
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (rank != null) {
            Text(
                text = rank.toString(),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(24.dp)
            )
        }
        Artwork(track = track, size = 44.dp, cornerRadius = 8.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isCurrent) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailingFavorite) {
            androidx.compose.material3.Icon(
                Icons.Default.Favorite,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/** 24 bars, one per hour. Drawn with Boxes — a chart library isn't worth 2 MB. */
@Composable
private fun HourChart(buckets: List<HourBucket>) {
    val byHour = buckets.associate { it.hourOfDay to it.plays }
    val max = (byHour.values.maxOrNull() ?: 1).coerceAtLeast(1)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .liquidGlassSurface(shape = RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(90.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            for (hour in 0..23) {
                val plays = byHour[hour] ?: 0
                val fraction = plays.toFloat() / max
                Box(
                    Modifier
                        .weight(1f)
                        .height((6 + fraction * 78).dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(
                            if (plays > 0) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        )
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("00", "06", "12", "18", "23").forEach {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun WeatherChart(buckets: List<WeatherBucket>) {
    val total = buckets.sumOf { it.plays }.coerceAtLeast(1)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .liquidGlassSurface(shape = RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        buckets.forEach { bucket ->
            val condition = WeatherCondition.fromName(bucket.weatherGroup)
            val fraction = bucket.plays.toFloat() / total
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = condition?.emoji ?: "•",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.width(28.dp)
                )
                Text(
                    text = condition?.label ?: "Unknown",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.width(72.dp)
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(fraction)
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = bucket.plays.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(28.dp),
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

/** The same title the other tabs have, at the same height as theirs. */
@Composable
private fun StatsTitle() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp)
            .height(48.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            "Stats",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private fun humanDuration(ms: Long): String {
    val minutes = ms / 60_000
    val hours = minutes / 60
    return when {
        hours >= 24 -> "${hours / 24}d ${hours % 24}h"
        hours > 0 -> "${hours}h ${minutes % 60}m"
        // Under a minute reads as seconds rather than a bare "0m".
        minutes == 0L -> "${ms / 1000}s"
        else -> "${minutes}m"
    }
}
