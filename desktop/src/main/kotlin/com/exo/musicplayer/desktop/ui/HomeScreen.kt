package com.exo.musicplayer.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.exo.musicplayer.data.library.AutoPlaylist
import com.exo.musicplayer.desktop.data.CollectionKind
import com.exo.musicplayer.desktop.data.DesktopController
import com.exo.musicplayer.desktop.data.TrackGroup
import com.exo.musicplayer.desktop.data.TrackGroups
import com.exo.musicplayer.desktop.library.DesktopTrack
import java.time.LocalTime

/** Time-of-day personalised greeting shown on the Home header and Settings profile preview. */
internal fun timeOfDayGreeting(hour: Int, name: String): String {
    val base = when (hour) {
        in 0..4 -> "Up late"
        in 5..11 -> "Good morning"
        in 12..17 -> "Good afternoon"
        else -> "Good evening"
    }
    val clean = name.trim()
    return if (clean.isEmpty()) base else "$base, $clean"
}

/**
 * Picks up to [limit] distinct tracks for the Home Speed Dial grid,
 * prioritising recent listens, then most played, favourites, and newest additions.
 */
internal fun buildSpeedDialTracks(
    history: List<DesktopTrack>,
    mostPlayed: List<DesktopTrack>,
    favourites: List<DesktopTrack>,
    recent: List<DesktopTrack>,
    limit: Int = 6
): List<DesktopTrack> {
    if (limit <= 0) return emptyList()
    val seen = HashSet<String>(limit * 2)
    val result = ArrayList<DesktopTrack>(limit)
    for (source in listOf(history, mostPlayed, favourites, recent)) {
        for (track in source) {
            if (seen.add(track.file.absolutePath)) {
                result += track
                if (result.size >= limit) return result
            }
        }
    }
    return result
}

/**
 * Kernl-inspired Home screen: personalised greeting hero, Speed Dial tile grid,
 * and horizontal quick-play shelves over the ambient accent glow.
 */
@Composable
fun HomeScreen(
    controller: DesktopController,
    nowPlaying: DesktopTrack?,
    onGoTo: (Destination) -> Unit,
    onOpenGroup: (CollectionKind, String) -> Unit,
    onAddFolder: () -> Unit
) {
    val status by controller.engine.collectNowPlaying()
    val tracks = controller.tracks
    val history = remember(tracks, controller.recentlyPlayed) {
        controller.autoPlaylist(AutoPlaylist.HISTORY).take(12)
    }
    val mostPlayed = remember(tracks, controller.playCounts) {
        controller.autoPlaylist(AutoPlaylist.MOST_PLAYED).take(12)
    }
    val recent = remember(tracks) {
        controller.autoPlaylist(AutoPlaylist.RECENT).take(12)
    }
    val favourites = remember(tracks, controller.favourites) {
        controller.autoPlaylist(AutoPlaylist.FAVOURITES).take(12)
    }
    val speedDial = remember(history, mostPlayed, favourites, recent) {
        buildSpeedDialTracks(history, mostPlayed, favourites, recent, limit = 6)
    }
    val albums = remember(tracks) {
        TrackGroups.albums(tracks).take(12)
    }

    val greeting = timeOfDayGreeting(LocalTime.now().hour, controller.userDisplayName)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 22.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    greeting,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 34.sp,
                        lineHeight = 40.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp
                    ),
                    color = Palette.Text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (tracks.isEmpty()) {
                        "Add a music folder or download a song to get started."
                    } else {
                        val plCount = controller.playlists.size
                        "${tracks.size} tracks · $plCount playlist${if (plCount == 1) "" else "s"}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (tracks.isEmpty()) {
                    AccentButton("Add folder", icon = Icons.Default.CreateNewFolder) { onAddFolder() }
                } else {
                    AccentButton("Shuffle", icon = Icons.Default.Shuffle) {
                        controller.shuffle = true
                        controller.play(tracks.random(), tracks)
                    }
                    GhostButton("Stats", icon = Icons.Default.BarChart) { onGoTo(Destination.STATS) }
                    GhostButton("Discover", icon = Icons.Default.Explore) { onGoTo(Destination.DISCOVER) }
                }
            }
        }

        if (tracks.isEmpty()) {
            Spacer(Modifier.height(22.dp))
            FirstRunCards(onGoTo)
            return@Column
        }

        if (speedDial.isNotEmpty()) {
            Spacer(Modifier.height(22.dp))
            ShelfHeader("Speed dial")
            Spacer(Modifier.height(10.dp))
            SpeedDialGrid(
                tracks = speedDial,
                nowPlaying = nowPlaying,
                isPlaying = status.playing,
                columns = if (LocalPaneWidth.current < 760.dp) 2 else 3,
                onPlay = { track ->
                    if (nowPlaying?.file == track.file) controller.togglePlay()
                    else controller.play(track, speedDial)
                }
            )
        }

        if (history.isNotEmpty()) {
            Spacer(Modifier.height(26.dp))
            TrackShelf(
                title = "Jump back in",
                tracks = history,
                nowPlaying = nowPlaying,
                isPlaying = status.playing,
                actionLabel = "See all",
                onAction = { onGoTo(Destination.LIBRARY) },
                onPlay = { track ->
                    if (nowPlaying?.file == track.file) controller.togglePlay()
                    else controller.play(track, history)
                }
            )
        }

        if (mostPlayed.isNotEmpty()) {
            Spacer(Modifier.height(26.dp))
            TrackShelf(
                title = "On repeat",
                tracks = mostPlayed,
                nowPlaying = nowPlaying,
                isPlaying = status.playing,
                actionLabel = "See all",
                onAction = { onGoTo(Destination.STATS) },
                onPlay = { track ->
                    if (nowPlaying?.file == track.file) controller.togglePlay()
                    else controller.play(track, mostPlayed)
                }
            )
        }

        if (recent.isNotEmpty()) {
            Spacer(Modifier.height(26.dp))
            TrackShelf(
                title = "Recently added",
                tracks = recent,
                nowPlaying = nowPlaying,
                isPlaying = status.playing,
                actionLabel = "See all",
                onAction = { onGoTo(Destination.LIBRARY) },
                onPlay = { track ->
                    if (nowPlaying?.file == track.file) controller.togglePlay()
                    else controller.play(track, recent)
                }
            )
        }

        if (albums.isNotEmpty()) {
            Spacer(Modifier.height(26.dp))
            AlbumShelf(
                albums = albums,
                onSeeAll = { onGoTo(Destination.ALBUMS) },
                onOpen = { album -> onOpenGroup(CollectionKind.ALBUMS, album.key) }
            )
        }

        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun ShelfHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = Palette.Text,
            modifier = Modifier.weight(1f)
        )
        if (actionLabel != null && onAction != null) {
            Text(
                actionLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = Palette.Accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun SpeedDialGrid(
    tracks: List<DesktopTrack>,
    nowPlaying: DesktopTrack?,
    isPlaying: Boolean,
    columns: Int,
    onPlay: (DesktopTrack) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (rowTracks in tracks.chunked(columns)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                for (track in rowTracks) {
                    val isCurrent = nowPlaying?.file == track.file
                    SpeedDialTile(
                        track = track,
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && isPlaying,
                        onClick = { onPlay(track) },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(columns - rowTracks.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SpeedDialTile(
    track: DesktopTrack,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val buttonAlpha by animateFloatAsState(if (hovered || isCurrent) 1f else 0f, Motion.quick(), label = "sd-play")
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .clip(shape)
            .background(
                when {
                    isCurrent -> Palette.Selected
                    hovered -> Palette.Hover
                    else -> Palette.Raised
                }
            )
            .border(
                1.dp,
                when {
                    isCurrent -> Palette.Accent.copy(alpha = 0.45f)
                    hovered -> Palette.Accent.copy(alpha = 0.30f)
                    else -> Palette.Line
                },
                shape
            )
            .dragOutFiles { listOf(track.file) }
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Artwork(track, 54.dp, corner = 9.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (isCurrent) Palette.Accent else Palette.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                track.displayArtist,
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(32.dp)
                .alpha(buttonAlpha)
                .clip(CircleShape)
                .background(Palette.Accent),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                modifier = Modifier.size(18.dp),
                tint = Palette.OnAccent
            )
        }
    }
}

@Composable
private fun TrackShelf(
    title: String,
    tracks: List<DesktopTrack>,
    nowPlaying: DesktopTrack?,
    isPlaying: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
    onPlay: (DesktopTrack) -> Unit
) {
    ShelfHeader(title, actionLabel, onAction)
    Spacer(Modifier.height(10.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(tracks, key = { it.file.absolutePath }) { track ->
            val isCurrent = nowPlaying?.file == track.file
            HomeShelfCard(
                coverTrack = track,
                title = track.title,
                subtitle = track.displayArtist,
                isCurrent = isCurrent,
                isPlaying = isCurrent && isPlaying,
                dragFile = track.file,
                onClick = { onPlay(track) }
            )
        }
    }
}

@Composable
private fun AlbumShelf(
    albums: List<TrackGroup>,
    onSeeAll: () -> Unit,
    onOpen: (TrackGroup) -> Unit
) {
    ShelfHeader("Your albums", "See all", onSeeAll)
    Spacer(Modifier.height(10.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(albums, key = { it.key }) { album ->
            val subtitle = album.artist.ifBlank { "${album.tracks.size} songs" }
            HomeShelfCard(
                coverTrack = album.tracks.firstOrNull(),
                title = album.name,
                subtitle = subtitle,
                isCurrent = false,
                isPlaying = false,
                dragFile = null,
                onClick = { onOpen(album) }
            )
        }
    }
}

@Composable
private fun HomeShelfCard(
    coverTrack: DesktopTrack?,
    title: String,
    subtitle: String,
    isCurrent: Boolean,
    isPlaying: Boolean,
    dragFile: java.io.File?,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val badgeAlpha by animateFloatAsState(if (hovered || isCurrent) 1f else 0f, Motion.quick(), label = "card-play")
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .width(156.dp)
            .clip(shape)
            .background(if (hovered) Palette.Hover else Palette.Raised.copy(alpha = 0.65f))
            .border(1.dp, if (hovered || isCurrent) Palette.Accent.copy(alpha = 0.30f) else Palette.Line, shape)
            .then(if (dragFile != null) Modifier.dragOutFiles { listOf(dragFile) } else Modifier)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(10.dp)
    ) {
        Box(Modifier.size(136.dp)) {
            Artwork(coverTrack, 136.dp, corner = 10.dp)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(34.dp)
                    .alpha(badgeAlpha)
                    .clip(CircleShape)
                    .background(Palette.Accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(18.dp),
                    tint = Palette.OnAccent
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (isCurrent) Palette.Accent else Palette.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = Palette.TextDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
