package com.exo.musicplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.data.weather.WeatherCondition
import com.exo.musicplayer.desktop.data.DesktopController
import com.exo.musicplayer.desktop.data.ListenRow
import com.exo.musicplayer.desktop.library.DesktopTrack
import java.io.File
import java.util.Locale

/**
 * Listening statistics.
 *
 * Ranked by time listened rather than play count, which is the honest measure:
 * thirty seconds of a track you skipped is not a play in any sense that matters,
 * and the store only counts one past that threshold anyway.
 */
@Composable
fun StatsScreen(
    controller: DesktopController,
    onLocateFile: (suggestedName: String) -> File? = { null }
) {
    LaunchedEffect(controller.tracks) { controller.refreshStats() }

    val listState = rememberLazyListState()
    var filter by remember { mutableStateOf("") }
    val top = controller.statsTop
    val shown = remember(top, filter) {
        val ranked = top.mapIndexed { index, entry -> (index + 1) to entry }
        val q = filter.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) ranked else ranked.filter { (_, entry) ->
            entry.displayTitle.lowercase(Locale.ROOT).contains(q) ||
                entry.displayArtist?.lowercase(Locale.ROOT)?.contains(q) == true
        }
    }
    val longest = top.firstOrNull()?.row?.totalMs?.coerceAtLeast(1L) ?: 1L
    val playableQueue = remember(top) { top.mapNotNull { it.track } }

    ScrollingList(listState, Modifier.fillMaxSize()) { mod ->
        LazyColumn(
            state = listState,
            modifier = mod,
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp)
        ) {
            item(key = "cards") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCard("Time listened", humanDuration(controller.statsTotalMs), Modifier.weight(1f), accent = true)
                    StatCard("Plays", controller.statsPlays.toString(), Modifier.weight(1f))
                    StatCard("Tracks played", controller.statsTracks.toString(), Modifier.weight(1f))
                    StatCard(
                        "In library",
                        controller.tracks.size.toString(),
                        Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(16.dp))
            }

            if (controller.statsPlays == 0) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.Default.BarChart,
                        title = "Nothing recorded yet",
                        body = "Play something for half a minute and it starts counting.\n" +
                            "Anything shorter is a skip, not a listen."
                    )
                }
                return@LazyColumn
            }

            item(key = "charts") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Panel(Modifier.weight(1f)) {
                        SectionTitle("When you listen")
                        Spacer(Modifier.height(14.dp))
                        HourChart(controller.statsByHour)
                    }
                    Panel(Modifier.width(300.dp)) {
                        SectionTitle("Weather while playing")
                        Spacer(Modifier.height(12.dp))
                        WeatherBreakdown(controller.statsByWeather)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            item(key = "top-header") {
                Panel(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val heading = when {
                            top.isEmpty() -> "Most listened"
                            shown.size != top.size -> "Most listened (${shown.size} of ${top.size})"
                            else -> "Most listened (${top.size})"
                        }
                        Text(
                            heading,
                            style = MaterialTheme.typography.titleMedium,
                            color = Palette.Text,
                            modifier = Modifier.weight(1f)
                        )
                        if (top.size > 15 || filter.isNotEmpty()) {
                            TextInput(
                                value = filter,
                                onValueChange = { filter = it },
                                placeholder = "Filter songs",
                                leading = Icons.Default.Search,
                                search = true,
                                modifier = Modifier.width(240.dp)
                            )
                        }
                    }
                    if (top.isEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Hint("Nothing yet.")
                    } else if (shown.isEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Hint("No songs match \"$filter\".")
                    }
                }
                if (shown.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                }
            }

            items(shown, key = { (_, entry) -> entry.row.path }) { (position, entry) ->
                val rowSurface = if (Glass.on) {
                    Modifier.glassChip(STATS_GLASS_ROW_SHAPE, fill = 0.04f)
                } else {
                    Modifier
                        .clip(STATS_ROW_SHAPE)
                        .background(Palette.Raised)
                        .border(1.dp, Palette.Line.copy(alpha = 0.55f), STATS_ROW_SHAPE)
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .then(rowSurface)
                        .padding(horizontal = 10.dp, vertical = 2.dp)
                ) {
                    val track = entry.track
                    if (track != null) {
                        TopRow(position, track, entry.row, longest) {
                            controller.play(track, playableQueue)
                        }
                    } else {
                        MissingTopRow(
                            position = position,
                            entry = entry,
                            longest = longest,
                            onLocate = {
                                onLocateFile(entry.displayTitle)?.let { file ->
                                    controller.relinkMissingTrack(entry.row.path, file)
                                }
                            },
                            onRemove = { controller.removeMissingTrack(entry.row.path) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier, accent: Boolean = false) {
    Panel(modifier) {
        Text(
            value,
            style = MaterialTheme.typography.headlineMedium,
            color = if (accent) Palette.Accent else Palette.Text
        )
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
    }
}

/** Twenty-four columns; the shape matters more than the exact values. */
@Composable
private fun HourChart(byHour: Map<Int, Int>) {
    val peak = (byHour.values.maxOrNull() ?: 0).coerceAtLeast(1)
    val accent = Palette.Accent
    val accentSoft = Palette.AccentSoft
    val barBrush = remember(accent, accentSoft) { Brush.verticalGradient(listOf(accent, accentSoft)) }
    Row(
        Modifier.fillMaxWidth().height(110.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        for (hour in 0..23) {
            val plays = byHour[hour] ?: 0
            val fraction = (plays.toFloat() / peak).coerceIn(0f, 1f)
            Column(
                Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height((6 + fraction * 78).dp)
                        .clip(STATS_HOUR_BAR_SHAPE)
                        .then(
                            if (plays > 0) {
                                Modifier.background(barBrush)
                            } else {
                                Modifier.background(Palette.Line)
                            }
                        )
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    if (hour % 6 == 0) hour.toString().padStart(2, '0') else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextFaint
                )
            }
        }
    }
}

@Composable
private fun WeatherBreakdown(byWeather: Map<String, Int>) {
    if (byWeather.isEmpty()) {
        Hint("No weather recorded yet. Moods needs this too.")
        return
    }
    val total = byWeather.values.sum().coerceAtLeast(1)
    val accent = Palette.Accent
    val accentSoft = Palette.AccentSoft
    val barBrush = remember(accent, accentSoft) { Brush.horizontalGradient(listOf(accentSoft, accent)) }
    byWeather.entries
        .sortedByDescending { it.value }
        .forEach { (name, plays) ->
            val condition = WeatherCondition.fromName(name)
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WeatherGlyph(condition, Palette.TextDim)
                Spacer(Modifier.width(9.dp))
                Text(
                    condition?.label ?: name,
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.TextDim,
                    modifier = Modifier.width(70.dp)
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(STATS_BAR_SHAPE)
                        .background(Palette.Line)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth((plays.toFloat() / total).coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(STATS_BAR_SHAPE)
                            .background(barBrush)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "${plays * 100 / total}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextFaint,
                    modifier = Modifier.width(30.dp)
                )
            }
        }
}

@Composable
private fun TopRow(
    position: Int,
    track: DesktopTrack,
    row: ListenRow,
    longest: Long,
    onPlay: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(if (hovered) Palette.Hover else Color.Transparent)
            .hoverable(interaction)
            .clickable(onClick = onPlay)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(40.dp)) {
            if (hovered) {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(14.dp), tint = Palette.Text)
            } else {
                Text(
                    position.toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (position <= 3) Palette.Accent else Palette.TextFaint,
                    fontWeight = if (position <= 3) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
        Artwork(track, 34.dp)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                track.displayArtist,
                style = MaterialTheme.typography.bodySmall,
                color = Palette.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(12.dp))
        val accent = Palette.Accent
        val accentSoft = Palette.AccentSoft
        val barBrush = remember(accent, accentSoft) { Brush.horizontalGradient(listOf(accentSoft, accent)) }
        Box(
            Modifier
                .width(120.dp)
                .height(4.dp)
                .clip(STATS_BAR_SHAPE)
                .background(Palette.Line)
        ) {
            Box(
                Modifier
                    .fillMaxWidth((row.totalMs.toFloat() / longest).coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(STATS_BAR_SHAPE)
                    .background(barBrush)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(92.dp)) {
            Text(
                humanDuration(row.totalMs),
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Accent
            )
            Text(
                "${row.plays} play${if (row.plays == 1) "" else "s"}",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextFaint
            )
        }
    }
}

@Composable
private fun MissingTopRow(
    position: Int,
    entry: DesktopController.TopListenEntry,
    longest: Long,
    onLocate: () -> Unit,
    onRemove: () -> Unit
) {
    val deleteInteraction = remember { MutableInteractionSource() }
    val deleteHovered by deleteInteraction.collectIsHoveredAsState()

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(40.dp)) {
            Text(
                position.toString(),
                style = MaterialTheme.typography.bodySmall,
                color = if (position <= 3) Palette.Accent else Palette.TextFaint,
                fontWeight = if (position <= 3) FontWeight.SemiBold else FontWeight.Normal
            )
        }
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Palette.Line),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.MusicNote, null, Modifier.size(16.dp), tint = Palette.TextFaint)
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                entry.displayTitle,
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOfNotNull(entry.displayArtist, "File not found").joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = Palette.TextFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        GhostButton("Locate file", icon = Icons.Default.FolderOpen, onClick = onLocate)
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (deleteHovered) Palette.Hover else Color.Transparent)
                .hoverable(deleteInteraction)
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.DeleteOutline,
                contentDescription = "Delete from stats",
                modifier = Modifier.size(16.dp),
                tint = if (deleteHovered) Color(0xFFE05A5A) else Palette.TextFaint
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .width(120.dp)
                .height(4.dp)
                .clip(STATS_BAR_SHAPE)
                .background(Palette.Line)
        ) {
            Box(
                Modifier
                    .fillMaxWidth((entry.row.totalMs.toFloat() / longest).coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(STATS_BAR_SHAPE)
                    .background(Palette.Accent.copy(alpha = 0.6f))
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(92.dp)) {
            Text(
                humanDuration(entry.row.totalMs),
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Accent
            )
            Text(
                "${entry.row.plays} play${if (entry.row.plays == 1) "" else "s"}",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextFaint
            )
        }
    }
}

private val STATS_ROW_SHAPE = RoundedCornerShape(8.dp)
private val STATS_GLASS_ROW_SHAPE = RoundedCornerShape(10.dp)
private val STATS_HOUR_BAR_SHAPE = RoundedCornerShape(4.dp)
private val STATS_BAR_SHAPE = RoundedCornerShape(2.dp)

/** "3h 12m" rather than "3:12:45" — a total, not a position. */
private fun humanDuration(ms: Long): String {
    if (ms <= 0) return "0m"
    val minutes = ms / 60_000
    val hours = minutes / 60
    return when {
        hours >= 24 -> String.format(Locale.US, "%dd %dh", hours / 24, hours % 24)
        hours > 0 -> String.format(Locale.US, "%dh %dm", hours, minutes % 60)
        else -> "${minutes}m"
    }
}
