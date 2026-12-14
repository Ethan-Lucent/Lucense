package com.exo.musicplayer.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.exo.musicplayer.data.db.HourBucket
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.db.TrackListenTime
import com.exo.musicplayer.data.db.WeatherBucket
import com.exo.musicplayer.data.weather.WeatherCondition
import com.exo.musicplayer.ui.common.Artwork
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefEmptyState
import com.exo.musicplayer.ui.theme.RefPillChip

private enum class StatsRange(val label: String) {
    ALL("All time"),
    WEEK("This week")
}

private data class ArtistRankItem(
    val name: String,
    val totalMs: Long,
    val plays: Int,
    val sampleTrack: Track
)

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
    val tokens = LocalUiTokens.current
    var range by remember { mutableStateOf(StatsRange.ALL) }

    if (totalPlays == 0 && favorites.isEmpty()) {
        Column(modifier.fillMaxSize().background(tokens.canvas)) {
            Text(
                text = "Your stats",
                color = tokens.textPrimary,
                fontSize = 32.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.8).sp,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
            )
            RefEmptyState(
                icon = Icons.Rounded.BarChart,
                title = "Nothing played yet",
                description = "Play some music and your listening history will show up here."
            )
        }
        return
    }

    val activeList = if (range == StatsRange.WEEK && topThisWeek.isNotEmpty()) topThisWeek else topTracks
    val activeTracks = remember(activeList) { activeList.map { it.first } }
    val periodMs = remember(range, totalListenedMs, activeList) {
        if (range == StatsRange.ALL) totalListenedMs else activeList.sumOf { it.second.totalMs }
    }
    val periodPlays = remember(range, totalPlays, activeList) {
        if (range == StatsRange.ALL) totalPlays else activeList.sumOf { it.second.plays }
    }

    val peakHourBucket = remember(byHour) { byHour.maxByOrNull { it.plays } }

    val topArtists = remember(activeList) {
        val map = LinkedHashMap<String, ArtistRankItem>()
        for ((track, stats) in activeList) {
            val raw = track.artist?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val existing = map[raw]
            if (existing == null) {
                map[raw] = ArtistRankItem(raw, stats.totalMs, stats.plays, track)
            } else {
                map[raw] = existing.copy(
                    totalMs = existing.totalMs + stats.totalMs,
                    plays = existing.plays + stats.plays
                )
            }
        }
        map.values.sortedByDescending { it.totalMs }.take(12)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.canvas),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        // 1. Header + Time-range pill switcher
        item(key = "stats-head") {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp)) {
                Text(
                    text = "Your stats",
                    color = tokens.textPrimary,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.8).sp
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(tokens.panel)
                        .border(0.6.dp, tokens.hairline, CircleShape)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    StatsRange.entries.forEach { item ->
                        val selected = range == item
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(CircleShape)
                                .background(if (selected) tokens.btnPrimaryBg else Color.Transparent)
                                .clickable { range = item },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = item.label,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) tokens.btnPrimaryText else tokens.textSecondary
                            )
                        }
                    }
                }
            }
        }

        // 2. Aurora Listening Hero Card
        item(key = "stats-hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(0xFF4F46E5),
                                Color(0xFF6D28D9),
                                Color(0xFFDB2777),
                                Color(0xFFF43F5E)
                            )
                        )
                    )
                    .padding(22.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (range == StatsRange.WEEK) "THIS WEEK" else "LISTENING TIME",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.1.sp
                    )
                    Text(
                        text = heroDuration(periodMs),
                        color = Color.White,
                        fontSize = 52.sp,
                        lineHeight = 54.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-1.6).sp
                    )
                    Text(
                        text = "of music played on this device",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.25f))
                            .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = Color(0xFFFDE047),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "$periodPlays plays across $distinctTracks unique songs",
                            color = Color.White.copy(alpha = 0.90f),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        // 3. 2x2 Bento Stat Grid
        item(key = "stats-bento") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BentoCard(
                        icon = Icons.Rounded.PlayArrow,
                        tint = Color(0xFFF43F5E),
                        value = periodPlays.toString(),
                        label = "Total plays",
                        modifier = Modifier.weight(1f)
                    )
                    BentoCard(
                        icon = Icons.Rounded.MusicNote,
                        tint = Color(0xFF0EA5E9),
                        value = distinctTracks.toString(),
                        label = "Unique songs",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BentoCard(
                        icon = Icons.Rounded.Favorite,
                        tint = Color(0xFFA855F7),
                        value = favorites.size.toString(),
                        label = "Liked songs",
                        modifier = Modifier.weight(1f)
                    )
                    BentoCard(
                        icon = Icons.Rounded.Schedule,
                        tint = Color(0xFF10B981),
                        value = peakHourBucket?.let { formatHour(it.hourOfDay) } ?: "—",
                        label = "Peak hour",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        // 4. Your #1 Song Hero Card
        activeList.firstOrNull()?.let { (topTrack, topStats) ->
            item(key = "stats-top1") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(176.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(tokens.panel)
                        .border(0.75.dp, tokens.hairline, RoundedCornerShape(24.dp))
                        .clickable { onPlayTrack(activeTracks, 0) }
                ) {
                    if (!topTrack.artPath.isNullOrBlank()) {
                        AsyncImage(
                            model = topTrack.artPath,
                            contentDescription = topTrack.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.14f),
                                    0.5f to Color.Black.copy(alpha = 0.48f),
                                    1f to Color.Black.copy(alpha = 0.88f)
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "YOUR #1 SONG",
                            color = Color(0xFFFCD34D),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        )
                        Text(
                            text = topTrack.title,
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = (-0.4).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${topTrack.artist ?: "Unknown Artist"} · ${topStats.plays} plays · ${humanDuration(topStats.totalMs)}",
                            color = Color.White.copy(alpha = 0.82f),
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }

        // 5. Top Artists Horizontal Rail
        if (topArtists.isNotEmpty()) {
            item(key = "stats-artists-head") {
                SectionLabel("Top artists")
            }
            item(key = "stats-artists-rail") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(topArtists, key = { _, a -> a.name }) { idx, artist ->
                        Column(
                            modifier = Modifier
                                .width(84.dp)
                                .clickable {
                                    val idxInList = activeTracks.indexOfFirst { it.id == artist.sampleTrack.id }.coerceAtLeast(0)
                                    onPlayTrack(activeTracks, idxInList)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(modifier = Modifier.size(76.dp)) {
                                Artwork(
                                    track = artist.sampleTrack,
                                    size = 76.dp,
                                    cornerRadius = 38.dp
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(2.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.78f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                            Text(
                                text = artist.name,
                                color = tokens.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }

        // 6. Interactive When You Listen Hourly Chart
        if (byHour.isNotEmpty()) {
            item(key = "stats-hours") {
                HourChartCard(byHour)
                Spacer(Modifier.height(16.dp))
            }
        }

        // 7. Weather Chart
        if (byWeather.isNotEmpty()) {
            item(key = "stats-weather") {
                WeatherChartCard(byWeather)
                Spacer(Modifier.height(20.dp))
            }
        }

        // 8. Full Scrollable Top Songs List
        if (activeList.isNotEmpty()) {
            item(key = "stats-top-songs-head") {
                SectionLabel(if (range == StatsRange.WEEK) "Top songs this week" else "Top songs")
            }
            itemsIndexed(activeList, key = { idx, p -> "rank-${range.name}-$idx-${p.first.id}" }) { index, (track, row) ->
                val isCurrent = track.id == currentTrackId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isCurrent) tokens.accentSoft else Color.Transparent)
                        .clickable { onPlayTrack(activeTracks, index) }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${index + 1}",
                        fontSize = if (index < 3) 16.sp else 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = when {
                            index == 0 -> Color(0xFFE879F9)
                            isCurrent -> tokens.accent
                            else -> tokens.textTertiary
                        },
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(26.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Artwork(track = track, size = 44.dp, cornerRadius = 8.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isCurrent) tokens.accent else tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.artist ?: "Unknown Artist",
                            fontSize = 12.5.sp,
                            color = tokens.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(tokens.glassCircleBg)
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "${row.plays} · ${humanDuration(row.totalMs)}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.textSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    val tokens = LocalUiTokens.current
    Text(
        text = text,
        color = tokens.textPrimary,
        fontSize = 20.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.3).sp,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
    )
}

@Composable
private fun BentoCard(
    icon: ImageVector,
    tint: Color,
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    val tokens = LocalUiTokens.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(tokens.panel)
            .border(0.75.dp, tokens.hairline, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        Text(
            text = value,
            color = tokens.textPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            text = label,
            color = tokens.textSecondary,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun HourChartCard(buckets: List<HourBucket>) {
    val tokens = LocalUiTokens.current
    val byHourMap = remember(buckets) { buckets.associate { it.hourOfDay to it.plays } }
    val values = remember(byHourMap) { (0..23).map { byHourMap[it] ?: 0 } }
    val peakPlays = remember(values) { values.maxOrNull()?.coerceAtLeast(1) ?: 1 }
    val peakHour = remember(values) { values.indices.maxByOrNull { values[it] } ?: 0 }
    var selectedHour by remember { mutableIntStateOf(peakHour) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(tokens.panel)
            .border(0.75.dp, tokens.hairline, RoundedCornerShape(24.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "When you listen",
                color = tokens.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            val selPlays = values[selectedHour]
            Text(
                text = "${formatHour(selectedHour)}: $selPlays ${if (selPlays == 1) "play" else "plays"}" +
                    if (selectedHour == peakHour && selPlays > 0) " (peak)" else "",
                color = tokens.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            values.forEachIndexed { hour, count ->
                val frac = (count.toFloat() / peakPlays).coerceIn(0f, 1f)
                val active = hour == selectedHour
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable { selectedHour = hour },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(frac.coerceAtLeast(0.05f))
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(
                                if (active) {
                                    Brush.verticalGradient(listOf(Color(0xFFFCD34D), Color(0xFFD946EF)))
                                } else {
                                    Brush.verticalGradient(
                                        listOf(
                                            Color(0xFFD946EF).copy(alpha = 0.65f),
                                            Color(0xFF8B5CF6).copy(alpha = 0.45f)
                                        )
                                    )
                                }
                            )
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("12am", "6am", "12pm", "6pm", "11pm").forEach { lbl ->
                Text(lbl, fontSize = 10.5.sp, color = tokens.textTertiary)
            }
        }
    }
}

@Composable
private fun WeatherChartCard(buckets: List<WeatherBucket>) {
    val tokens = LocalUiTokens.current
    val total = buckets.sumOf { it.plays }.coerceAtLeast(1)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(tokens.panel)
            .border(0.75.dp, tokens.hairline, RoundedCornerShape(24.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Weather while listening",
            color = tokens.textPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
        buckets.forEach { bucket ->
            val condition = WeatherCondition.fromName(bucket.weatherGroup)
            val fraction = bucket.plays.toFloat() / total
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = condition?.emoji ?: "•", fontSize = 15.sp, modifier = Modifier.width(26.dp))
                Text(
                    text = condition?.label ?: "Unknown",
                    fontSize = 13.sp,
                    color = tokens.textSecondary,
                    modifier = Modifier.width(74.dp)
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(tokens.textPrimary.copy(alpha = 0.10f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(fraction)
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(Brush.horizontalGradient(listOf(Color(0xFF0EA5E9), Color(0xFF34D399))))
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = bucket.plays.toString(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textTertiary,
                    modifier = Modifier.width(28.dp),
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

private fun formatHour(hour: Int): String {
    val h12 = if (hour % 12 == 0) 12 else hour % 12
    val suffix = if (hour < 12) "am" else "pm"
    return "$h12$suffix"
}

private fun heroDuration(ms: Long): String {
    val minutes = ms / 60_000
    val hours = minutes / 60
    return when {
        hours >= 10 -> "${hours}h"
        hours > 0 -> "${hours}h ${minutes % 60}m"
        else -> "${minutes}m"
    }
}

private fun humanDuration(ms: Long): String {
    val minutes = ms / 60_000
    val hours = minutes / 60
    return when {
        hours >= 24 -> "${hours / 24}d ${hours % 24}h"
        hours > 0 -> "${hours}h ${minutes % 60}m"
        minutes == 0L -> "${ms / 1000}s"
        else -> "${minutes}m"
    }
}
