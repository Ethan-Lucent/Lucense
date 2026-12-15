package com.exo.musicplayer.ui.playlists

import android.annotation.SuppressLint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.exo.musicplayer.data.db.PlaylistSummary
import com.exo.musicplayer.data.db.SmartPlaylist
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.library.AutoPlaylist
import com.exo.musicplayer.ui.common.ArtworkLarge
import com.exo.musicplayer.ui.common.FastScrollBox
import com.exo.musicplayer.ui.common.TrackRow
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefEmptyState
import com.exo.musicplayer.ui.theme.RefGroupedSection
import com.exo.musicplayer.ui.theme.RefIconCircle
import com.exo.musicplayer.ui.theme.RefPillChip
import com.exo.musicplayer.ui.theme.RefPrimaryButton
import com.exo.musicplayer.ui.theme.RefSearchField
import com.exo.musicplayer.ui.theme.RefSecondaryButton
import com.exo.musicplayer.ui.theme.RefSettingDivider
import com.exo.musicplayer.ui.theme.glassTextFieldColors
import com.exo.musicplayer.util.asDuration
import com.exo.musicplayer.util.counted
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class PlaylistActions(
    val openPlaylist: (PlaylistSummary) -> Unit,
    val openAuto: (AutoPlaylist) -> Unit,
    val playPlaylist: (PlaylistSummary) -> Unit,
    val playAuto: (AutoPlaylist) -> Unit,
    val create: (String) -> Unit,
    val rename: (PlaylistSummary, String) -> Unit,
    val delete: (PlaylistSummary) -> Unit,
    val export: (PlaylistSummary) -> Unit,
    val zip: (PlaylistSummary) -> Unit,
    val import: () -> Unit,
    val setPrompt: (String) -> Unit,
    val playPrompt: () -> Unit,
    val savePrompt: () -> Unit,
    val keepAsRule: (name: String, rule: String) -> Unit,
    val countRule: suspend (rule: String) -> Int,
    val playSmart: (SmartPlaylist) -> Unit,
    val deleteSmart: (SmartPlaylist) -> Unit,
    val importLink: () -> Unit = {}
)

private fun AutoPlaylist.icon(): ImageVector = when (this) {
    AutoPlaylist.RECENT -> Icons.Rounded.NewReleases
    AutoPlaylist.HISTORY -> Icons.Rounded.History
    AutoPlaylist.MOST_PLAYED -> Icons.Rounded.TrendingUp
    AutoPlaylist.NEVER_PLAYED -> Icons.Rounded.VisibilityOff
    AutoPlaylist.TOP_RATED -> Icons.Rounded.Star
    AutoPlaylist.FAVOURITES -> Icons.Rounded.Favorite
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaylistsScreen(
    playlists: List<PlaylistSummary>,
    autoLists: Map<AutoPlaylist, List<Track>>,
    smartLists: List<SmartPlaylist>,
    smartCounts: Map<Long, Int>,
    prompt: String,
    promptCount: Int,
    genres: List<Pair<String, Int>>,
    actions: PlaylistActions,
    modifier: Modifier = Modifier
) {
    val tokens = LocalUiTokens.current
    var creating by remember { mutableStateOf(false) }
    var newRule by remember { mutableStateOf(false) }
    var smartToDelete by remember { mutableStateOf<SmartPlaylist?>(null) }

    smartToDelete?.let { list ->
        AlertDialog(
            onDismissRequest = { smartToDelete = null },
            title = { Text("Delete \"${list.name}\"?") },
            text = { Text("The rule goes; the songs stay in your library.") },
            confirmButton = {
                TextButton(onClick = { actions.deleteSmart(list); smartToDelete = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { smartToDelete = null }) { Text("Cancel") } }
        )
    }

    val favSongs = autoLists[AutoPlaylist.FAVOURITES].orEmpty()

    Box(modifier.fillMaxSize().background(tokens.canvas)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 84.dp)
        ) {
            // Actions bar + Signature Favorites Hero Card
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${playlists.size} ${if (playlists.size == 1) "playlist" else "playlists"}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = tokens.textTertiary,
                        modifier = Modifier.weight(1f)
                    )
                    RefPillChip(
                        label = "Import link",
                        selected = false,
                        icon = Icons.Rounded.Link,
                        onClick = actions.importLink
                    )
                    RefIconCircle(
                        icon = Icons.Rounded.FileDownload,
                        contentDescription = "Import file",
                        size = 34.dp,
                        onClick = actions.import
                    )
                }

                // Signature Liked Songs gradient row matching reference library
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(tokens.elevated)
                        .border(0.75.dp, tokens.hairline, RoundedCornerShape(14.dp))
                        .clickable { actions.openAuto(AutoPlaylist.FAVOURITES) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF6366F1), Color(0xFF8B5CF6), Color(0xFFE879F9))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Liked songs",
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.textPrimary
                        )
                        Text(
                            text = "${favSongs.size} ${if (favSongs.size == 1) "track" else "tracks"}",
                            fontSize = 13.sp,
                            color = tokens.textTertiary
                        )
                    }
                    RefIconCircle(
                        icon = Icons.Rounded.PlayArrow,
                        contentDescription = "Play Liked songs",
                        active = favSongs.isNotEmpty(),
                        enabled = favSongs.isNotEmpty(),
                        size = 36.dp,
                        onClick = { actions.playAuto(AutoPlaylist.FAVOURITES) }
                    )
                }
            }

            // ---- Made for you shelf -----------------------------------------
            item {
                SectionHeading("Made for you", "Auto-curated locally from your listening")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(AutoPlaylist.entries.filter { it != AutoPlaylist.FAVOURITES }) { kind ->
                        val songs = autoLists[kind].orEmpty()
                        AutoCard(
                            kind = kind,
                            songs = songs,
                            onOpen = { actions.openAuto(kind) },
                            onPlay = { actions.playAuto(kind) }
                        )
                    }
                }
            }

            // ---- Your playlists ---------------------------------------------
            item {
                SectionHeading("Your playlists", null)
            }
            if (playlists.isEmpty()) {
                item {
                    RefEmptyState(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        title = "No custom playlists yet",
                        description = "Create a playlist with +, import a file, or import a link."
                    )
                }
            } else {
                items(playlists, key = { it.id }) { playlist ->
                    PlaylistRow(playlist, actions)
                }
            }

            // ---- Smart lists ------------------------------------------------
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) {
                        SectionHeading("Smart lists", "Live rule-based collections")
                    }
                    RefPillChip(
                        label = "New rule",
                        selected = false,
                        icon = Icons.Rounded.Add,
                        onClick = { newRule = true }
                    )
                }
            }
            if (smartLists.isNotEmpty()) {
                item {
                    RefGroupedSection(
                        label = null,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    ) {
                        smartLists.forEachIndexed { idx, list ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { actions.playSmart(list) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Rule, null, tint = tokens.accent, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        list.name,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = tokens.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        (smartCounts[list.id] ?: 0).let { n -> "${list.rule} · $n ${if (n == 1) "song" else "songs"}" },
                                        fontSize = 12.5.sp,
                                        color = tokens.textTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { actions.playSmart(list) }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Rounded.PlayArrow, "Play ${list.name}", tint = tokens.textPrimary)
                                }
                                IconButton(onClick = { smartToDelete = list }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Rounded.Delete, "Delete ${list.name}", tint = tokens.textTertiary, modifier = Modifier.size(18.dp))
                                }
                            }
                            if (idx < smartLists.lastIndex) RefSettingDivider()
                        }
                    }
                }
            }

            // ---- Genres and instant mix -------------------------------------
            item {
                SectionHeading("Genres & instant mix", "Type a genre, artist, or rule like year:2020+")
                Column(Modifier.padding(horizontal = 16.dp)) {
                    RefSearchField(
                        value = prompt,
                        onValueChange = actions.setPrompt,
                        placeholder = "Genre, artist, or rating:4+ year:2020+",
                        leadingIcon = Icons.Rounded.Rule,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (prompt.isNotBlank()) {
                        Text(
                            text = if (promptCount == 1) "1 matching song" else "$promptCount matching songs",
                            fontSize = 12.sp,
                            color = tokens.accent,
                            modifier = Modifier.padding(top = 6.dp, start = 4.dp)
                        )
                    }
                    if (genres.isNotEmpty() && prompt.isBlank()) {
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            genres.take(12).forEach { (genre, count) ->
                                RefPillChip(
                                    label = "$genre · $count",
                                    selected = false,
                                    onClick = { actions.setPrompt(genre) }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RefPrimaryButton(
                            label = "Play",
                            icon = Icons.Rounded.PlayArrow,
                            enabled = prompt.isNotBlank() && promptCount > 0,
                            onClick = actions.playPrompt,
                            height = 38.dp
                        )
                        RefSecondaryButton(
                            label = "Save list",
                            enabled = prompt.isNotBlank() && promptCount > 0,
                            onClick = actions.savePrompt,
                            height = 38.dp
                        )
                        RefSecondaryButton(
                            label = "Keep rule",
                            enabled = prompt.isNotBlank(),
                            onClick = { actions.keepAsRule(prompt.replaceFirstChar { it.uppercase() }, prompt) },
                            height = 38.dp
                        )
                    }
                }
            }
        }

        // Stark white/black rounded-14dp FAB matching reference .kd-fab
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 18.dp)
                .size(46.dp)
                .shadow(12.dp, RoundedCornerShape(14.dp))
                .clip(RoundedCornerShape(14.dp))
                .background(tokens.btnPrimaryBg)
                .clickable { creating = true },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = "New playlist",
                tint = tokens.btnPrimaryText,
                modifier = Modifier.size(24.dp)
            )
        }
    }

    if (creating) {
        NameDialog(
            title = "New playlist",
            initial = "",
            confirm = "Create",
            onConfirm = { actions.create(it); creating = false },
            onDismiss = { creating = false }
        )
    }
    if (newRule) {
        var name by remember { mutableStateOf("") }
        var rule by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newRule = false },
            title = { Text("New smart list") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Name") },
                        singleLine = true,
                        colors = glassTextFieldColors()
                    )
                    OutlinedTextField(
                        value = rule,
                        onValueChange = { rule = it },
                        label = { Text("Rule") },
                        placeholder = { Text("rating:4+ year:2015-2020") },
                        singleLine = true,
                        colors = glassTextFieldColors()
                    )
                    @SuppressLint("ProduceStateDoesNotAssignValue")
                    val matching by produceState<Int?>(null, rule) {
                        value = if (rule.isBlank()) null else {
                            delay(250)
                            actions.countRule(rule)
                        }
                    }
                    Text(
                        matching?.let { if (it == 0) "No songs match yet" else "${counted(it, "song")} match" }
                            ?: "artist:  album:  genre:  fav:  rating:4+  year:2020+  plays:10+",
                        fontSize = 12.sp,
                        color = if (matching != null) tokens.accent else tokens.textTertiary
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { actions.keepAsRule(name, rule); newRule = false },
                    enabled = rule.isNotBlank()
                ) { Text("Keep") }
            },
            dismissButton = { TextButton(onClick = { newRule = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SectionHeading(title: String, note: String?) {
    val tokens = LocalUiTokens.current
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 10.dp)) {
        Text(
            text = title,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.3).sp,
            color = tokens.textPrimary
        )
        if (!note.isNullOrBlank()) {
            Text(
                text = note,
                fontSize = 13.sp,
                color = tokens.textTertiary
            )
        }
    }
}

@Composable
private fun AutoCard(kind: AutoPlaylist, songs: List<Track>, onOpen: () -> Unit, onPlay: () -> Unit) {
    val tokens = LocalUiTokens.current
    Column(
        modifier = Modifier
            .width(136.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = songs.isNotEmpty(), onClick = onOpen)
            .alpha(if (songs.isNotEmpty()) 1f else 0.55f)
    ) {
        Box {
            ArtworkLarge(
                track = songs.firstOrNull { it.artPath != null },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.aspectRatio(1f)
            )
            Box(
                modifier = Modifier
                    .padding(8.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .align(Alignment.TopStart),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    kind.icon(),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
            if (songs.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .padding(8.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(onClick = onPlay)
                        .align(Alignment.BottomEnd),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = "Play ${kind.label}",
                        tint = Color.Black,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            kind.label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = tokens.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            if (songs.size == 1) "1 song" else "${songs.size} songs",
            fontSize = 12.5.sp,
            color = tokens.textTertiary,
            maxLines = 1
        )
    }
}

@Composable
private fun PlaylistRow(playlist: PlaylistSummary, actions: PlaylistActions) {
    val tokens = LocalUiTokens.current
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { actions.openPlaylist(playlist) }
            .padding(start = 6.dp, end = 2.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(tokens.panel)
                .border(0.6.dp, tokens.hairline, RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = null,
                tint = tokens.textSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                playlist.name,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    append(playlist.trackCount)
                    append(if (playlist.trackCount == 1) " song" else " songs")
                    if (playlist.totalDurationMs > 0) {
                        append(" · ")
                        append(playlist.totalDurationMs.asDuration())
                    }
                },
                fontSize = 13.sp,
                color = tokens.textTertiary
            )
        }
        IconButton(onClick = { actions.playPlaylist(playlist) }, enabled = playlist.trackCount > 0) {
            Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = "Play ${playlist.name}",
                tint = if (playlist.trackCount > 0) tokens.textPrimary else tokens.textTertiary
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "More", tint = tokens.textTertiary)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Rename") },
                    leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
                    onClick = { menuOpen = false; renaming = true }
                )
                DropdownMenuItem(
                    text = { Text("Export file") },
                    leadingIcon = { Icon(Icons.Rounded.FileUpload, null) },
                    onClick = { menuOpen = false; actions.export(playlist) }
                )
                DropdownMenuItem(
                    text = { Text("Zip and ship") },
                    leadingIcon = { Icon(Icons.Rounded.Archive, null) },
                    onClick = { menuOpen = false; actions.zip(playlist) }
                )
                DropdownMenuItem(
                    text = { Text("Delete playlist") },
                    leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                    onClick = { menuOpen = false; confirmDelete = true }
                )
            }
        }
    }
    if (renaming) {
        NameDialog(
            title = "Rename playlist",
            initial = playlist.name,
            confirm = "Rename",
            onConfirm = { actions.rename(playlist, it); renaming = false },
            onDismiss = { renaming = false }
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete \"${playlist.name}\"?") },
            text = { Text("The playlist goes; the songs stay in your library.") },
            confirmButton = {
                TextButton(onClick = { actions.delete(playlist); confirmDelete = false }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                colors = glassTextFieldColors()
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank()) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun PlaylistDetailScreen(
    name: String,
    note: String?,
    tracks: List<Track>,
    currentTrackId: Long?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onPlayFrom: (Int) -> Unit,
    onShuffle: () -> Unit,
    onRemove: ((Track) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val tokens = LocalUiTokens.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val heroTrack = tracks.firstOrNull { !it.artPath.isNullOrBlank() }
    val playingIndex = remember(tracks, currentTrackId) {
        tracks.indexOfFirst { it.id == currentTrackId }
    }

    Box(modifier.fillMaxSize().background(tokens.canvas)) {
        FastScrollBox(listState = listState) {
            LazyColumn(Modifier.fillMaxSize(), state = listState) {
                item(key = "pl-hero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    0f to tokens.accent.copy(alpha = if (tokens.isDark) 0.16f else 0.10f),
                                    1f to tokens.canvas
                                )
                            )
                            .padding(start = 16.dp, end = 16.dp, top = 56.dp, bottom = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        ArtworkLarge(
                            track = heroTrack,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .widthIn(max = 220.dp)
                                .fillMaxWidth(0.58f)
                                .aspectRatio(1f)
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = name,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp,
                            color = tokens.textPrimary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = listOfNotNull(
                                if (tracks.size == 1) "1 song" else "${tracks.size} songs",
                                tracks.sumOf { it.durationMs }.takeIf { it > 0 }?.asDuration(),
                                note
                            ).joinToString(" · "),
                            fontSize = 13.sp,
                            color = tokens.textTertiary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RefPrimaryButton(
                                label = "Play",
                                icon = Icons.Rounded.PlayArrow,
                                enabled = tracks.isNotEmpty(),
                                onClick = { onPlayFrom(0) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            RefSecondaryButton(
                                label = "Shuffle",
                                icon = Icons.Rounded.Shuffle,
                                enabled = tracks.isNotEmpty(),
                                onClick = onShuffle,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (tracks.isEmpty()) {
                        RefEmptyState(
                            icon = Icons.AutoMirrored.Rounded.QueueMusic,
                            title = "Nothing here yet",
                            description = "Add songs to this playlist to listen here."
                        )
                    }
                }
                itemsIndexed(tracks, key = { index, t -> "$index-${t.id}" }) { index, track ->
                    TrackRow(
                        track = track,
                        isCurrent = track.id == currentTrackId,
                        isPlaying = isPlaying,
                        onClick = { onPlayFrom(index) },
                        number = index + 1,
                        onRemove = onRemove?.let { { it(track) } }
                    )
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(tokens.glassCircleBg)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = tokens.textPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            if (playingIndex >= 0) {
                RefIconCircle(
                    icon = Icons.Rounded.MyLocation,
                    contentDescription = "Jump to playing song",
                    size = 34.dp,
                    iconSize = 17.dp,
                    active = true,
                    onClick = {
                        scope.launch {
                            listState.animateScrollToItem((playingIndex + 1 - 2).coerceAtLeast(0))
                        }
                    }
                )
            }
        }
    }
}
