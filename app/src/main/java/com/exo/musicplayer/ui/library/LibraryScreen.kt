package com.exo.musicplayer.ui.library

import com.exo.musicplayer.data.NameSearch
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueuePlayNext
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.prefs.GroupSort
import com.exo.musicplayer.data.prefs.LibrarySort
import com.exo.musicplayer.data.prefs.LibraryView
import com.exo.musicplayer.ui.GroupMergePlan
import com.exo.musicplayer.ui.OpenGroupPage
import com.exo.musicplayer.ui.Sorting
import com.exo.musicplayer.ui.TrackGroup
import com.exo.musicplayer.ui.common.ArtworkLarge
import com.exo.musicplayer.ui.common.FastScrollBox
import com.exo.musicplayer.ui.common.TrackRow
import com.exo.musicplayer.ui.theme.FrostedFieldBox
import com.exo.musicplayer.ui.theme.GlassCircleButton
import com.exo.musicplayer.ui.theme.glassTextFieldColors
import com.exo.musicplayer.ui.theme.liquidGlassSurface
import com.exo.musicplayer.util.asDuration
import kotlinx.coroutines.launch

/** Everything the selection bar can do with the songs picked out. */
class SelectionActions(
    val play: () -> Unit,
    val playNext: () -> Unit,
    val queue: () -> Unit,
    val favourite: () -> Unit,
    val playlist: () -> Unit,
    val edit: () -> Unit,
    val fix: () -> Unit,
    val revert: () -> Unit,
    val share: () -> Unit,
    val zip: () -> Unit,
    val delete: () -> Unit
)

@Composable
fun LibraryScreen(
    view: LibraryView,
    onViewChange: (LibraryView) -> Unit,
    tracks: List<Track>,
    searchResults: List<Track>,
    query: String,
    recentSearches: List<String>,
    sort: LibrarySort,
    albums: List<TrackGroup>,
    artists: List<TrackGroup>,
    albumSort: GroupSort,
    artistSort: GroupSort,
    openGroupPage: OpenGroupPage?,
    currentTrackId: Long?,
    isPlaying: Boolean,
    selectedIds: Set<Long>,
    onQueryChange: (String) -> Unit,
    onRememberSearch: () -> Unit,
    onForgetSearches: () -> Unit,
    onSortChange: (LibrarySort) -> Unit,
    onAlbumSortChange: (GroupSort) -> Unit,
    onArtistSortChange: (GroupSort) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onCloseGroup: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPlayNext: (List<Track>) -> Unit,
    onAddToQueue: (List<Track>) -> Unit,
    onAddToPlaylist: (List<Track>) -> Unit,
    onMergeGroups: (List<GroupMergePlan>) -> Unit = {},
    onClearDuplicates: (List<Track>) -> Unit = {},
    onAddFiles: () -> Unit,
    onAddFolder: () -> Unit,
    onScanDownloads: () -> Unit = {},
    onScanAllAudio: () -> Unit = {},
    onOpenSearchEverything: (() -> Unit)? = null,
    onOpenDownload: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenSettings: () -> Unit,
    partyActive: Boolean = false,
    onOpenListeningParty: (() -> Unit)? = null,
    onPlayFrom: (List<Track>, Int) -> Unit,
    onShuffle: (List<Track>) -> Unit,
    onToggleSelect: (Track) -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: (List<Track>) -> Unit,
    selection: SelectionActions,
    modifier: Modifier = Modifier
) {
    var searchOpen by rememberSaveable { mutableStateOf(query.isNotBlank()) }
    LaunchedEffect(query) { if (query.isNotBlank()) searchOpen = true }
    val searching = query.isNotBlank()
    val shown = if (searching) searchResults else tracks
    val selecting = selectedIds.isNotEmpty()

    if (tracks.isEmpty() && !searching) {
        Column(modifier.fillMaxSize()) {
            Header(
                onSearch = null,
                onAddFiles = onAddFiles,
                onAddFolder = onAddFolder,
                onScanDownloads = onScanDownloads,
                onScanAllAudio = onScanAllAudio,
                onOpenDownload = onOpenDownload,
                onOpenTools = onOpenTools,
                onOpenSettings = onOpenSettings,
                partyActive = partyActive,
                onOpenListeningParty = onOpenListeningParty
            )
            EmptyLibrary(onAddFiles, onAddFolder, onScanDownloads)
        }
        return
    }

    // Leaving selection, an open album/artist page, or the search, with the back gesture,
    // which is what the gesture is for.
    val openGroup = openGroupPage?.group
    BackHandler(enabled = selecting, onBack = onClearSelection)
    BackHandler(enabled = !selecting && openGroupPage != null) { onCloseGroup() }
    BackHandler(enabled = !selecting && openGroupPage == null && searchOpen) {
        searchOpen = false
        onQueryChange("")
    }

    // The selection bar floats over the header, at the header's height, rather
    // than taking its place: a taller bar pushed the whole list down the
    // moment a song was long-pressed, so the next tap landed on another song.
    var headerHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (openGroupPage == null) Column(Modifier.onSizeChanged { headerHeight = it.height }) {
                Header(
                    // Opens full-screen Search Everything when provided (Ctrl+K equivalent); falls back to inline filter.
                    countLabel = when (view) {
                        LibraryView.SONGS -> "${tracks.size}"
                        LibraryView.ALBUMS -> "${albums.size}"
                        LibraryView.ARTISTS -> "${artists.size}"
                    },
                    onSearch = {
                        if (onOpenSearchEverything != null && !searchOpen && query.isBlank()) {
                            onOpenSearchEverything()
                        } else {
                            searchOpen = !searchOpen
                            if (!searchOpen) onQueryChange("")
                        }
                    },
                    searchOpen = searchOpen || query.isNotBlank(),
                    onAddFiles = onAddFiles,
                    onAddFolder = onAddFolder,
                    onScanDownloads = onScanDownloads,
                    onScanAllAudio = onScanAllAudio,
                    onOpenDownload = onOpenDownload,
                    onOpenTools = onOpenTools,
                    onOpenSettings = onOpenSettings,
                    partyActive = partyActive,
                    onOpenListeningParty = onOpenListeningParty
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .liquidGlassSurface(shape = RoundedCornerShape(999.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    LibraryView.entries.forEach { entry ->
                        val active = view == entry
                        val bg by animateColorAsState(
                            targetValue = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.Transparent,
                            animationSpec = tween(180),
                            label = "viewTabBg"
                        )
                        val fg by animateColorAsState(
                            targetValue = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            animationSpec = tween(180),
                            label = "viewTabFg"
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(bg)
                                .then(
                                    if (active) {
                                        Modifier.border(
                                            0.6.dp,
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.40f),
                                            RoundedCornerShape(999.dp)
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable { onViewChange(entry) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = entry.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = fg,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (openGroupPage != null) {
                GroupPage(
                    page = openGroupPage,
                    currentTrackId = currentTrackId,
                    isPlaying = isPlaying,
                    selectedIds = selectedIds,
                    onBack = onCloseGroup,
                    onPlayFrom = onPlayFrom,
                    onTogglePlayPause = onTogglePlayPause,
                    onShuffle = onShuffle,
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    onAddToPlaylist = onAddToPlaylist,
                    onOpenAlbum = onOpenAlbum,
                    onOpenArtist = onOpenArtist,
                    onToggleSelect = onToggleSelect
                )
                return@Column
            }

            when {
                view == LibraryView.SONGS -> SongsView(
                    tracks = tracks,
                    shown = shown,
                    searching = searching,
                    searchOpen = searchOpen,
                    query = query,
                    recentSearches = recentSearches,
                    sort = sort,
                    currentTrackId = currentTrackId,
                    isPlaying = isPlaying,
                    selectedIds = selectedIds,
                    onQueryChange = onQueryChange,
                    onRememberSearch = onRememberSearch,
                    onForgetSearches = onForgetSearches,
                    onSortChange = onSortChange,
                    onPlayFrom = onPlayFrom,
                    onShuffle = onShuffle,
                    onToggleSelect = onToggleSelect
                )

                view == LibraryView.ALBUMS -> GroupGrid(
                    groups = albums,
                    query = query.takeIf { searchOpen }.orEmpty(),
                    searchOpen = searchOpen,
                    onQueryChange = onQueryChange,
                    isAlbum = true,
                    sort = albumSort,
                    onSortChange = onAlbumSortChange,
                    onOpen = { onOpenAlbum(it.key) },
                    onMergeGroups = onMergeGroups,
                    onClearDuplicates = onClearDuplicates,
                    emptyNote = "No albums yet. Songs with an album in their details gather here."
                )

                else -> GroupGrid(
                    groups = artists,
                    query = query.takeIf { searchOpen }.orEmpty(),
                    searchOpen = searchOpen,
                    onQueryChange = onQueryChange,
                    isAlbum = false,
                    sort = artistSort,
                    onSortChange = onArtistSortChange,
                    onOpen = { onOpenArtist(it.key) },
                    onMergeGroups = onMergeGroups,
                    onClearDuplicates = onClearDuplicates,
                    emptyNote = "No artists yet. Songs with an artist in their details gather here."
                )
            }
        }
        if (selecting) {
            SelectionBar(
                count = selectedIds.size,
                total = (openGroup?.tracks ?: shown).size,
                onClear = onClearSelection,
                onSelectAll = { onSelectAll(openGroup?.tracks ?: shown) },
                actions = selection,
                minHeight = with(density) { (if (openGroup == null) headerHeight else 0).toDp() },
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    }
}

@Composable
private fun Header(
    countLabel: String? = null,
    onSearch: (() -> Unit)?,
    searchOpen: Boolean = false,
    onAddFiles: () -> Unit,
    onAddFolder: () -> Unit,
    onScanDownloads: () -> Unit,
    onScanAllAudio: () -> Unit,
    onOpenDownload: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenSettings: () -> Unit,
    partyActive: Boolean = false,
    onOpenListeningParty: (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Library",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            if (!countLabel.isNullOrBlank()) {
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .liquidGlassSurface(shape = RoundedCornerShape(999.dp))
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onSearch != null) {
                GlassCircleButton(
                    icon = if (searchOpen) Icons.Default.Clear else Icons.Default.Search,
                    contentDescription = if (searchOpen) "Close search" else "Search",
                    active = searchOpen,
                    onClick = onSearch
                )
            }
            AddMenu(onAddFiles, onAddFolder, onScanDownloads, onScanAllAudio, onOpenDownload, onOpenTools)
            if (onOpenListeningParty != null) {
                GlassCircleButton(
                    icon = Icons.Default.Groups,
                    contentDescription = "Listening Party",
                    active = partyActive,
                    onClick = onOpenListeningParty
                )
            }
            GlassCircleButton(
                icon = Icons.Default.Settings,
                contentDescription = "Settings",
                onClick = onOpenSettings
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongsView(
    tracks: List<Track>,
    shown: List<Track>,
    searching: Boolean,
    searchOpen: Boolean,
    query: String,
    recentSearches: List<String>,
    sort: LibrarySort,
    currentTrackId: Long?,
    isPlaying: Boolean,
    selectedIds: Set<Long>,
    onQueryChange: (String) -> Unit,
    onRememberSearch: () -> Unit,
    onForgetSearches: () -> Unit,
    onSortChange: (LibrarySort) -> Unit,
    onPlayFrom: (List<Track>, Int) -> Unit,
    onShuffle: (List<Track>) -> Unit,
    onToggleSelect: (Track) -> Unit
) {
    val selecting = selectedIds.isNotEmpty()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val playingIndex = shown.indexOfFirst { it.id == currentTrackId }

    AnimatedVisibility(visible = searchOpen) {
        Column {
            FrostedFieldBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = MaterialTheme.shapes.large
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = { Text("Songs, artists, albums, or artist:… genre:…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        { IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Default.Close, "Clear search") } }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onRememberSearch() }),
                    shape = MaterialTheme.shapes.large,
                    colors = glassTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus)
                )
            }
            if (query.isBlank()) {
                if (recentSearches.isNotEmpty()) {
                    Row(
                        Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        recentSearches.forEach { recent ->
                            AssistChip(
                                onClick = { onQueryChange(recent) },
                                label = { Text(recent, maxLines = 1) },
                                leadingIcon = { Icon(Icons.Default.History, null, Modifier.size(16.dp)) }
                            )
                        }
                        TextButton(onClick = onForgetSearches) { Text("Clear") }
                    }
                }
                Text(
                    "Filters work as on Windows: artist:  album:  title:  genre:  fav:  unplayed:  " +
                        "rating:4+  year:2015-2020  plays:0  added:30d  \"quoted phrases\"",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                )
            }
        }
    }
    LaunchedEffect(searchOpen) { if (searchOpen) runCatching { focus.requestFocus() } }

    // Scroll-away controls live inside LazyColumn so browsing songs uses the full viewport.
    val headerItems = 1
    FastScrollBox(
        listState = listState,
        labelForIndex = { idx ->
            val trackIdx = (idx - headerItems).coerceAtLeast(0)
            val t = shown.getOrNull(trackIdx) ?: return@FastScrollBox null
            val key = when (sort) {
                LibrarySort.ARTIST -> t.artist.orEmpty()
                LibrarySort.ALBUM -> t.album.orEmpty()
                LibrarySort.YEAR -> t.year?.toString().orEmpty()
                else -> t.title
            }.trim()
            if (sort == LibrarySort.YEAR) key.take(4) else key.firstOrNull()?.uppercase()
        }
    ) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            item(key = "songs_toolbar") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 20.dp, top = 6.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!searching) {
                        val pillShape = RoundedCornerShape(999.dp)
                        Row(
                            modifier = Modifier
                                .height(36.dp)
                                .shadow(
                                    elevation = 10.dp,
                                    shape = pillShape,
                                    ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                    spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                )
                                .clip(pillShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable { onShuffle(tracks) }
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.Shuffle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                "Shuffle",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                        Row(
                            modifier = Modifier
                                .height(36.dp)
                                .liquidGlassSurface(shape = pillShape)
                                .clickable { onPlayFrom(tracks, 0) }
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                "Play",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    } else {
                        Text(
                            text = when {
                                shown.isEmpty() -> "No matches for \"$query\""
                                else -> "${shown.size} ${if (shown.size == 1) "match" else "matches"}"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 2.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (!searching) {
                        SortChip(sort.label, LibrarySort.entries.map { it to it.label }, sort, onSortChange)
                    }
                    if (playingIndex >= 0) {
                        GlassCircleButton(
                            icon = Icons.Default.MyLocation,
                            contentDescription = "Jump to playing song",
                            size = 36.dp,
                            iconSize = 17.dp,
                            active = true,
                            onClick = { scope.launch { listState.animateScrollToItem(playingIndex + headerItems) } }
                        )
                    }
                }
            }
            itemsIndexed(shown, key = { _, track -> track.id }) { index, track ->
                TrackRow(
                    track = track,
                    isCurrent = track.id == currentTrackId,
                    isPlaying = isPlaying,
                    // Once a selection exists, tapping extends it rather than
                    // starting playback - otherwise picking a second song would
                    // throw the first away.
                    onClick = { if (selecting) onToggleSelect(track) else onPlayFrom(shown, index) },
                    isSelected = track.id in selectedIds,
                    onLongPress = { onToggleSelect(track) },
                    modifier = Modifier.animateItem()
                )
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun <T> SortChip(
    label: String,
    options: List<Pair<T, String>>,
    current: T,
    onChange: (T) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    val chipShape = RoundedCornerShape(999.dp)
    Box {
        Row(
            modifier = Modifier
                .height(36.dp)
                .liquidGlassSurface(shape = chipShape)
                .clickable { open = true }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                Icons.AutoMirrored.Filled.Sort,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(
                "Sort by",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            options.forEach { (value, name) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = name,
                            fontWeight = if (value == current) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (value == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = { onChange(value); open = false }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupGrid(
    groups: List<TrackGroup>,
    query: String,
    searchOpen: Boolean,
    onQueryChange: (String) -> Unit,
    isAlbum: Boolean,
    sort: GroupSort,
    onSortChange: (GroupSort) -> Unit,
    onOpen: (TrackGroup) -> Unit,
    onMergeGroups: (List<GroupMergePlan>) -> Unit,
    onClearDuplicates: (List<Track>) -> Unit,
    emptyNote: String
) {
    val all = groups
    // An album by its name or who it's by; an artist by name.
    val shown = remember(all, query) { if (query.isBlank()) all else all.filter { NameSearch.matches(query, it.name, it.subtitle) } }
    val focus = remember { FocusRequester() }
    var pickedKeys by remember(isAlbum) { mutableStateOf(setOf<String>()) }
    var pickedMergePlan by remember { mutableStateOf<GroupMergePlan?>(null) }
    var duplicateMergePlans by remember { mutableStateOf<List<GroupMergePlan>?>(null) }

    BackHandler(enabled = pickedKeys.isNotEmpty()) { pickedKeys = emptySet() }

    AnimatedVisibility(visible = searchOpen) {
        FrostedFieldBox(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            shape = MaterialTheme.shapes.large
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text(if (isAlbum) "Albums, or who they're by" else "Artists") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    { IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Default.Close, "Clear search") } }
                } else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                shape = MaterialTheme.shapes.large,
                colors = glassTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
            )
        }
    }
    LaunchedEffect(searchOpen) { if (searchOpen) runCatching { focus.requestFocus() } }
    @Suppress("NAME_SHADOWING") val groups = shown
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val noun = if (isAlbum) (if (all.size == 1) "album" else "albums") else (if (all.size == 1) "artist" else "artists")
        Text(
            text = when {
                pickedKeys.isNotEmpty() -> "${pickedKeys.size} picked"
                query.isBlank() -> "${all.size} $noun"
                else -> "${groups.size} of ${all.size} $noun"
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        if (pickedKeys.isNotEmpty()) {
            TextButton(onClick = { pickedKeys = emptySet() }) { Text("Unpick") }
        }
        SortChip(
            sort.label,
            GroupSort.entries.filter { if (isAlbum) it.albums else it.artists }.map { it to it.label },
            sort,
            onSortChange
        )
    }
    if (groups.isNotEmpty()) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (pickedKeys.size >= 2) {
                Button(
                    onClick = {
                        val selected = groups.filter { it.key in pickedKeys }
                        if (selected.size >= 2) pickedMergePlan = Sorting.mergePlan(isAlbum, selected)
                    },
                    contentPadding = PaddingValues(horizontal = 14.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.CallMerge, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Merge ${pickedKeys.size}")
                }
            }
            AssistChip(
                onClick = { duplicateMergePlans = Sorting.duplicateMergePlans(isAlbum, groups) },
                label = { Text("Merge duplicates") },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.CallMerge, null, Modifier.size(16.dp)) }
            )
            AssistChip(
                onClick = {
                    val scope = groups
                        .filter { pickedKeys.isEmpty() || it.key in pickedKeys }
                        .flatMap { it.tracks }
                        .distinctBy { it.id }
                    onClearDuplicates(scope)
                },
                label = { Text("Clear duplicates") },
                leadingIcon = { Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp)) }
            )
        }
    }
    if (groups.isEmpty()) {
        Text(
            if (all.isNotEmpty()) "Nothing matches \"$query\"." else emptyNote,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp)
        )
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 150.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(groups, key = { it.key }) { group ->
            val picked = group.key in pickedKeys
            val cardShape = RoundedCornerShape(16.dp)
            Column(
                Modifier
                    .liquidGlassSurface(shape = cardShape, selected = picked)
                    .combinedClickable(
                        onClick = {
                            if (pickedKeys.isNotEmpty()) {
                                pickedKeys = if (picked) pickedKeys - group.key else pickedKeys + group.key
                            } else {
                                onOpen(group)
                            }
                        },
                        onLongClick = {
                            pickedKeys = if (picked) pickedKeys - group.key else pickedKeys + group.key
                        }
                    )
                    .padding(10.dp),
                horizontalAlignment = if (isAlbum) Alignment.Start else Alignment.CenterHorizontally
            ) {
                Box {
                    ArtworkLarge(
                        track = group.cover,
                        shape = if (isAlbum) RoundedCornerShape(12.dp) else CircleShape,
                        modifier = Modifier.aspectRatio(1f)
                    )
                    if (picked) {
                        Box(
                            Modifier
                                .padding(8.dp)
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .align(Alignment.TopStart),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    group.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    listOfNotNull(
                        group.subtitle,
                        "${group.tracks.size} ${if (group.tracks.size == 1) "song" else "songs"}"
                    ).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    pickedMergePlan?.let { plan ->
        PickedMergeDialog(
            plan = plan,
            onMerge = { confirmed ->
                pickedMergePlan = null
                pickedKeys = emptySet()
                onMergeGroups(listOf(confirmed))
            },
            onDismiss = { pickedMergePlan = null }
        )
    }

    duplicateMergePlans?.let { plans ->
        DuplicateMergesDialog(
            isAlbum = isAlbum,
            plans = plans,
            onMerge = { chosen ->
                duplicateMergePlans = null
                onMergeGroups(chosen)
            },
            onDismiss = { duplicateMergePlans = null }
        )
    }
}

@Composable
private fun AddMenu(
    onAddFiles: () -> Unit,
    onAddFolder: () -> Unit,
    onScanDownloads: () -> Unit,
    onScanAllAudio: () -> Unit,
    onOpenDownload: () -> Unit,
    onOpenTools: () -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        GlassCircleButton(
            icon = Icons.Default.Add,
            contentDescription = "Add or manage songs",
            active = open,
            onClick = { open = true }
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Download from a link…") },
                leadingIcon = { Icon(Icons.Default.Download, null) },
                onClick = { open = false; onOpenDownload() }
            )
            DropdownMenuItem(
                text = { Text("Scan Downloads folder") },
                leadingIcon = { Icon(Icons.Default.FolderOpen, null) },
                onClick = { open = false; onScanDownloads() }
            )
            DropdownMenuItem(
                text = { Text("Scan all device audio") },
                leadingIcon = { Icon(Icons.Default.LibraryMusic, null) },
                onClick = { open = false; onScanAllAudio() }
            )
            DropdownMenuItem(
                text = { Text("Add files…") },
                leadingIcon = { Icon(Icons.Default.Add, null) },
                onClick = { open = false; onAddFiles() }
            )
            DropdownMenuItem(
                text = { Text("Import a folder…") },
                leadingIcon = { Icon(Icons.Default.FolderOpen, null) },
                onClick = { open = false; onAddFolder() }
            )
            DropdownMenuItem(
                text = { Text("Library tools…") },
                leadingIcon = { Icon(Icons.Default.Build, null) },
                onClick = { open = false; onOpenTools() }
            )
        }
    }
}

@Composable
private fun EmptyLibrary(
    onAddFiles: () -> Unit,
    onAddFolder: () -> Unit,
    onScanDownloads: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Default.LibraryMusic,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(64.dp)
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = "No songs yet",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Scan your Downloads folder, pick files or a folder, " +
                "or share a song from Telegram or a browser straight to Lucense.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onScanDownloads) {
            Icon(Icons.Default.Download, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Scan Downloads folder")
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onAddFiles) {
                Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add files")
            }
            OutlinedButton(onClick = onAddFolder) {
                Icon(Icons.Default.FolderOpen, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Import folder")
            }
        }
    }
}

/**
 * Actions for a multi-track selection: the five used most as buttons, the
 * rest under More, so nothing is squeezed to fit a phone's width.
 */
@Composable
private fun SelectionBar(
    count: Int,
    total: Int,
    onClear: () -> Unit,
    onSelectAll: () -> Unit,
    actions: SelectionActions,
    minHeight: Dp,
    modifier: Modifier = Modifier
) {
    var more by remember { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            Modifier
                .heightIn(min = minHeight)
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                Modifier.padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClear) {
                    Icon(Icons.Default.Close, contentDescription = "Cancel selection")
                }
                Text(
                    text = "$count selected",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (count < total) {
                    TextButton(onClick = onSelectAll) { Text("All $total") }
                }
                Box {
                    IconButton(onClick = { more = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More for the selection")
                    }
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        DropdownMenuItem(
                            text = { Text("Edit details…") },
                            leadingIcon = { Icon(Icons.Default.Edit, null) },
                            onClick = { more = false; actions.edit() }
                        )
                        DropdownMenuItem(
                            text = { Text("Fix…") },
                            leadingIcon = { Icon(Icons.Default.AutoFixHigh, null) },
                            onClick = { more = false; actions.fix() }
                        )
                        DropdownMenuItem(
                            text = { Text("Revert to the files' own details") },
                            leadingIcon = { Icon(Icons.Default.Undo, null) },
                            onClick = { more = false; actions.revert() }
                        )
                        DropdownMenuItem(
                            text = { Text("Share") },
                            leadingIcon = { Icon(Icons.Default.Share, null) },
                            onClick = { more = false; actions.share() }
                        )
                        DropdownMenuItem(
                            text = { Text("Zip and ship") },
                            leadingIcon = { Icon(Icons.Default.Archive, null) },
                            onClick = { more = false; actions.zip() }
                        )
                        DropdownMenuItem(
                            text = { Text("Remove or delete…") },
                            leadingIcon = { Icon(Icons.Default.Delete, null) },
                            onClick = { more = false; actions.delete() }
                        )
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BarButton("Play", Icons.Default.PlayArrow, actions.play)
                BarButton("Play next", Icons.Default.QueuePlayNext, actions.playNext)
                BarButton("Queue", Icons.AutoMirrored.Filled.QueueMusic, actions.queue)
                BarButton("Favourite", Icons.Default.FavoriteBorder, actions.favourite)
                BarButton("Playlist", Icons.AutoMirrored.Filled.PlaylistAdd, actions.playlist)
                BarButton("Fix", Icons.Default.AutoFixHigh, actions.fix)
            }
        }
    }
}

@Composable
private fun BarButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
        Icon(icon, null, Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}
