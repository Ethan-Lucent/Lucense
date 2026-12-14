package com.exo.musicplayer.ui.common

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlaylistRemove
import androidx.compose.material.icons.filled.QueuePlayNext
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.library.GroupKeys
import com.exo.musicplayer.ui.theme.LiveEqualizerBars
import com.exo.musicplayer.ui.theme.liquidGlassRow
import com.exo.musicplayer.util.asDuration

/**
 * What can be done to one song from its sheet, wherever the song is listed.
 *
 * Provided once at the top of the app rather than threaded through every
 * screen: a list of songs on the Moods tab offers exactly what one in the
 * library does, and a screen that grows a new list doesn't have to grow nine
 * new parameters to go with it.
 */
class TrackActions(
    val playNext: (Track) -> Unit = {},
    val addToQueue: (Track) -> Unit = {},
    val addToPlaylist: (Track) -> Unit = {},
    val toggleFavorite: (Track) -> Unit = {},
    val rate: (Track) -> Unit = {},
    /** Tags, genres and lyrics for this one song, as Fix does for a selection. */
    val fix: (Track) -> Unit = {},
    /** Listen to it and choose from what comes back. */
    val identify: (Track) -> Unit = {},
    val edit: (Track) -> Unit = {},
    /** Cut it down and keep the piece as a new song. */
    val trim: (Track) -> Unit = {},
    val revert: (Track) -> Unit = {},
    val share: (Track) -> Unit = {},
    val delete: (Track) -> Unit = {},
    val goToAlbum: (Track) -> Unit = {},
    val goToArtist: (Track) -> Unit = {},
    val openArtistKey: (String) -> Unit = {},
    val openAlbumKey: (String) -> Unit = {}
)

val LocalTrackActions = staticCompositionLocalOf { TrackActions() }

@Composable
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
fun TrackRow(
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Ticked, and tinted, while this row is part of a selection. */
    isSelected: Boolean = false,
    /** Long press, for screens that can select several songs. */
    onLongPress: (() -> Unit)? = null,
    /** Taking it out of a list, offered first - in a playlist that's the usual intent. */
    onRemove: (() -> Unit)? = null,
    removeLabel: String = "Remove from playlist",
    /** Leading position number, for album and playlist views. */
    number: Int? = null,
    artSize: Dp = 50.dp,
    /** When true (on an artist page), shows the song's album name in the subtitle. */
    subtitleAlbum: Boolean = false
) {
    val actions = LocalTrackActions.current
    var sheetOpen by remember { mutableStateOf(false) }

    val rowShape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            // Right margin keeps the 3-dot menu completely clear of the right-edge drag scrollbar.
            .padding(start = 10.dp, end = 20.dp, top = 2.dp, bottom = 2.dp)
            .liquidGlassRow(
                shape = rowShape,
                highlighted = isCurrent,
                selected = isSelected
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = { if (onLongPress != null) onLongPress() else sheetOpen = true }
            )
            .padding(start = 8.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isCurrent) {
            Box(
                Modifier
                    .padding(end = 8.dp)
                    .width(3.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        if (number != null) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(24.dp)
            )
        }
        Box {
            Artwork(track = track, size = artSize, cornerRadius = 9.dp)
            Box(
                Modifier
                    .matchParentSize()
                    .border(0.5.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(9.dp))
            )
            if (isSelected) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(9.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.80f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
        Spacer(Modifier.width(13.dp))

        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(1.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val secondary = remember(track.artist, track.album, track.durationMs, subtitleAlbum) {
                    buildString {
                        val lead = if (subtitleAlbum && !track.album.isNullOrBlank()) {
                            track.album
                        } else {
                            track.artist?.takeIf { it.isNotBlank() } ?: "Unknown artist"
                        }
                        append(lead)
                        if (track.durationMs > 0) {
                            append(" · ")
                            append(track.durationMs.asDuration())
                        }
                    }
                }
                Text(
                    text = secondary,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (track.rating > 0) {
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.Default.Star,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = track.rating.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (isCurrent) {
            LiveEqualizerBars(
                playing = isPlaying,
                color = MaterialTheme.colorScheme.primary,
                height = 13.dp,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
        if (track.isFavorite) {
            Icon(
                imageVector = Icons.Default.Favorite,
                contentDescription = "Favourite",
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.90f),
                modifier = Modifier
                    .padding(start = 6.dp)
                    .size(15.dp)
            )
        }

        IconButton(onClick = { sheetOpen = true }, modifier = Modifier.size(44.dp)) {
            Icon(
                Icons.Default.MoreVert,
                contentDescription = "More for ${track.title}",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(20.dp)
            )
        }
    }

    if (sheetOpen) {
        TrackActionSheet(
            track = track,
            actions = actions,
            onRemove = onRemove,
            removeLabel = removeLabel,
            onDismiss = { sheetOpen = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackActionSheet(
    track: Track,
    actions: TrackActions,
    onRemove: (() -> Unit)? = null,
    removeLabel: String = "Remove from playlist",
    onDismiss: () -> Unit
) {
    val artists = remember(track.artist) { GroupKeys.splitArtists(track.artist) }
    val hasAlbum = !track.album.isNullOrBlank()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        LazyColumn(Modifier.padding(bottom = 24.dp)) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Artwork(track = track, size = 48.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            track.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            listOfNotNull(track.artist?.takeIf(String::isNotBlank), track.album?.takeIf(String::isNotBlank))
                                .ifEmpty { listOf("Unknown artist") }
                                .joinToString("  ·  "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
            }

            if (onRemove != null) {
                item {
                    SheetActionRow(removeLabel, null, Icons.Default.PlaylistRemove) { onDismiss(); onRemove() }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                }
            }

            item {
                SheetActionRow(
                    "Play next",
                    "Plays right after the song that's on now.",
                    Icons.Default.QueuePlayNext
                ) { onDismiss(); actions.playNext(track) }
                SheetActionRow(
                    "Add to queue",
                    "Puts the song at the end of what's coming up.",
                    Icons.AutoMirrored.Filled.QueueMusic
                ) { onDismiss(); actions.addToQueue(track) }
                SheetActionRow(
                    "Add to playlist",
                    "Pick a playlist to put the song in.",
                    Icons.AutoMirrored.Filled.PlaylistAdd
                ) { onDismiss(); actions.addToPlaylist(track) }
                SheetActionRow(
                    if (track.isFavorite) "Remove from favourites" else "Add to favourites",
                    "Adds the song to your favourites, or takes it out.",
                    if (track.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder
                ) { onDismiss(); actions.toggleFavorite(track) }
                SheetActionRow(
                    if (track.rating > 0) "Rated ${track.rating} of 5" else "Rate",
                    "Give this song a star rating.",
                    if (track.rating > 0) Icons.Default.Star else Icons.Default.StarBorder
                ) { onDismiss(); actions.rate(track) }
            }

            if (hasAlbum || artists.isNotEmpty()) {
                item {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    if (hasAlbum) {
                        SheetActionRow("Go to album", track.album, Icons.Default.Album) {
                            onDismiss()
                            actions.goToAlbum(track)
                        }
                    }
                    if (artists.size == 1) {
                        SheetActionRow("Go to artist", artists.first(), Icons.Default.Person) {
                            onDismiss()
                            actions.openArtistKey(GroupKeys.artistGroupKey(artists.first()))
                        }
                    } else if (artists.size > 1) {
                        artists.forEach { artistName ->
                            SheetActionRow("Go to artist", artistName, Icons.Default.Person) {
                                onDismiss()
                                actions.openArtistKey(GroupKeys.artistGroupKey(artistName))
                            }
                        }
                    }
                }
            }

            item {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SheetActionRow(
                    "Fix…",
                    "Looks up the right title, artist, cover and lyrics for this song.",
                    Icons.Default.AutoFixHigh
                ) { onDismiss(); actions.fix(track) }
                SheetActionRow(
                    "Identify by listening…",
                    "Find the real name and details of this song by its name or sound.",
                    Icons.Default.Fingerprint
                ) { onDismiss(); actions.identify(track) }
                SheetActionRow(
                    "Edit details…",
                    "Change the title, artist, album, year or genre.",
                    Icons.Default.Edit
                ) { onDismiss(); actions.edit(track) }
                SheetActionRow(
                    "Trim…",
                    "Cut the song down and save the cut as a new song.",
                    Icons.Default.ContentCut
                ) { onDismiss(); actions.trim(track) }
                SheetActionRow(
                    "Revert to the file's own details",
                    "Undo what Lucense changed and use what the file said.",
                    Icons.Default.Undo
                ) { onDismiss(); actions.revert(track) }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SheetActionRow(
                    "Share",
                    "Send this audio file to another app.",
                    Icons.Default.Share
                ) { onDismiss(); actions.share(track) }
                SheetActionRow(
                    "Remove or delete…",
                    "Remove from Lucense or permanently delete the audio file from storage.",
                    Icons.Default.Delete,
                    tint = MaterialTheme.colorScheme.error
                ) { onDismiss(); actions.delete(track) }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    label: String,
    note: String?,
    icon: ImageVector,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
            if (!note.isNullOrBlank()) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
