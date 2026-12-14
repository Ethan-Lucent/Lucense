package com.exo.musicplayer.ui.common

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.unit.sp
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.library.GroupKeys
import com.exo.musicplayer.ui.theme.LiveEqualizerBars
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefSettingDivider
import com.exo.musicplayer.util.asDuration

class TrackActions(
    val playNext: (Track) -> Unit = {},
    val addToQueue: (Track) -> Unit = {},
    val addToPlaylist: (Track) -> Unit = {},
    val toggleFavorite: (Track) -> Unit = {},
    val rate: (Track) -> Unit = {},
    val fix: (Track) -> Unit = {},
    val identify: (Track) -> Unit = {},
    val edit: (Track) -> Unit = {},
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
@OptIn(ExperimentalFoundationApi::class)
fun TrackRow(
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    removeLabel: String = "Remove from playlist",
    number: Int? = null,
    artSize: Dp = 48.dp,
    subtitleAlbum: Boolean = false
) {
    val tokens = LocalUiTokens.current
    val actions = LocalTrackActions.current
    var sheetOpen by remember { mutableStateOf(false) }

    val rowShape = RoundedCornerShape(10.dp)
    val rowBg = when {
        isSelected -> tokens.accentSoft
        isCurrent -> tokens.textPrimary.copy(alpha = if (tokens.isDark) 0.07f else 0.06f)
        else -> Color.Transparent
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 14.dp, top = 1.dp, bottom = 1.dp)
            .clip(rowShape)
            .background(rowBg, rowShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { if (onLongPress != null) onLongPress() else sheetOpen = true }
            )
            .padding(start = 6.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (number != null) {
            Text(
                text = number.toString(),
                fontSize = 13.sp,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                color = if (isCurrent) tokens.accent else tokens.textTertiary,
                modifier = Modifier.width(26.dp)
            )
        }
        Box(
            modifier = Modifier.size(artSize),
            contentAlignment = Alignment.Center
        ) {
            Artwork(track = track, size = artSize, cornerRadius = 7.dp)
            if (isCurrent && !isSelected) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color.Black.copy(alpha = 0.52f)),
                    contentAlignment = Alignment.Center
                ) {
                    LiveEqualizerBars(
                        playing = isPlaying,
                        color = Color.White,
                        height = 13.dp
                    )
                }
            }
            if (isSelected) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(7.dp))
                        .background(tokens.accent.copy(alpha = 0.85f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = if (isCurrent) tokens.accent else tokens.textPrimary,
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
                            track.artist?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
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
                    fontSize = 13.sp,
                    color = tokens.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (track.rating > 0) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Rounded.Star,
                        contentDescription = null,
                        tint = tokens.accent,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = track.rating.toString(),
                        fontSize = 11.5.sp,
                        color = tokens.textTertiary
                    )
                }
            }
        }

        if (track.isFavorite) {
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = "Favourite",
                tint = tokens.accent.copy(alpha = 0.90f),
                modifier = Modifier
                    .padding(start = 6.dp)
                    .size(15.dp)
            )
        }

        IconButton(onClick = { sheetOpen = true }, modifier = Modifier.size(40.dp)) {
            Icon(
                Icons.Rounded.MoreVert,
                contentDescription = "More for ${track.title}",
                tint = tokens.textTertiary,
                modifier = Modifier.size(19.dp)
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
    val tokens = LocalUiTokens.current
    val artists = remember(track.artist) { GroupKeys.splitArtists(track.artist) }
    val hasAlbum = !track.album.isNullOrBlank()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = tokens.sheetBg,
        contentColor = tokens.textPrimary,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    ) {
        LazyColumn(Modifier.padding(bottom = 24.dp)) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Artwork(track = track, size = 48.dp, cornerRadius = 8.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            track.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            listOfNotNull(track.artist?.takeIf(String::isNotBlank), track.album?.takeIf(String::isNotBlank))
                                .ifEmpty { listOf("Unknown Artist") }
                                .joinToString(" · "),
                            fontSize = 13.sp,
                            color = tokens.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                RefSettingDivider(Modifier.padding(vertical = 4.dp))
            }

            if (onRemove != null) {
                item {
                    SheetActionRow(removeLabel, null, Icons.Rounded.PlaylistRemove) { onDismiss(); onRemove() }
                    RefSettingDivider(Modifier.padding(vertical = 4.dp))
                }
            }

            item {
                SheetActionRow("Play next", "Plays right after the current song", Icons.Rounded.QueuePlayNext) {
                    onDismiss(); actions.playNext(track)
                }
                SheetActionRow("Add to queue", "Appends to the end of your queue", Icons.AutoMirrored.Rounded.QueueMusic) {
                    onDismiss(); actions.addToQueue(track)
                }
                SheetActionRow("Add to playlist", null, Icons.AutoMirrored.Rounded.PlaylistAdd) {
                    onDismiss(); actions.addToPlaylist(track)
                }
                SheetActionRow(
                    if (track.isFavorite) "Remove from favourites" else "Add to favourites",
                    null,
                    if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder
                ) { onDismiss(); actions.toggleFavorite(track) }
                SheetActionRow(
                    if (track.rating > 0) "Rated ${track.rating} of 5" else "Rate song",
                    null,
                    if (track.rating > 0) Icons.Rounded.Star else Icons.Rounded.StarBorder
                ) { onDismiss(); actions.rate(track) }
            }

            if (hasAlbum || artists.isNotEmpty()) {
                item {
                    RefSettingDivider(Modifier.padding(vertical = 4.dp))
                    if (hasAlbum) {
                        SheetActionRow("Go to album", track.album, Icons.Rounded.Album) {
                            onDismiss()
                            actions.goToAlbum(track)
                        }
                    }
                    artists.forEach { artistName ->
                        SheetActionRow("Go to artist", artistName, Icons.Rounded.Person) {
                            onDismiss()
                            actions.openArtistKey(GroupKeys.artistGroupKey(artistName))
                        }
                    }
                }
            }

            item {
                RefSettingDivider(Modifier.padding(vertical = 4.dp))
                SheetActionRow("Fix tags & cover", "Look up metadata, artwork and lyrics", Icons.Rounded.AutoFixHigh) {
                    onDismiss(); actions.fix(track)
                }
                SheetActionRow("Identify by sound", null, Icons.Rounded.Fingerprint) {
                    onDismiss(); actions.identify(track)
                }
                SheetActionRow("Edit details", null, Icons.Rounded.Edit) {
                    onDismiss(); actions.edit(track)
                }
                SheetActionRow("Trim audio", null, Icons.Rounded.ContentCut) {
                    onDismiss(); actions.trim(track)
                }
                SheetActionRow("Revert to file tags", null, Icons.Rounded.Undo) {
                    onDismiss(); actions.revert(track)
                }
                RefSettingDivider(Modifier.padding(vertical = 4.dp))
                SheetActionRow("Share", null, Icons.Rounded.Share) {
                    onDismiss(); actions.share(track)
                }
                SheetActionRow(
                    "Remove or delete",
                    null,
                    Icons.Rounded.Delete,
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
    tint: Color = LocalUiTokens.current.textPrimary,
    onClick: () -> Unit
) {
    val tokens = LocalUiTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(15.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = tint
            )
            if (!note.isNullOrBlank()) {
                Text(
                    note,
                    fontSize = 12.5.sp,
                    color = tokens.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
