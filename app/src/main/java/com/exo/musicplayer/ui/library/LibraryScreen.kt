package com.exo.musicplayer.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.exo.musicplayer.data.NameSearch
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.prefs.GroupSort
import com.exo.musicplayer.data.prefs.LibrarySort
import com.exo.musicplayer.data.prefs.LibraryView
import com.exo.musicplayer.ui.GroupMergePlan
import com.exo.musicplayer.ui.OpenGroupPage
import com.exo.musicplayer.ui.Sorting
import com.exo.musicplayer.ui.TrackGroup
import com.exo.musicplayer.ui.common.Artwork
import com.exo.musicplayer.ui.common.ArtworkLarge
import com.exo.musicplayer.ui.common.FastScrollBox
import com.exo.musicplayer.ui.common.TrackRow
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefEmptyState
import com.exo.musicplayer.ui.theme.RefIconCircle
import com.exo.musicplayer.ui.theme.RefPillChip
import com.exo.musicplayer.ui.theme.RefPrimaryButton
import com.exo.musicplayer.ui.theme.RefSearchField
import com.exo.musicplayer.ui.theme.RefSecondaryButton
import kotlinx.coroutines.launch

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
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    jumpToPlayingTick: Int = 0
) {
    val tokens = LocalUiTokens.current
    val searching = query.isNotBlank()
    val shown = if (searching) searchResults else tracks
    val selecting = selectedIds.isNotEmpty()

    if (tracks.isEmpty() && !searching) {
        Column(modifier.fillMaxSize().background(tokens.canvas)) {
            if (showHeader) {
                Header(
                    countLabel = null,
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
            }
            RefEmptyState(
                icon = Icons.Rounded.LibraryMusic,
                title = "No songs yet",
                description = "Scan Downloads, import audio files, or share a song into Lucense.",
                action = {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        RefPrimaryButton(
                            label = "Scan Downloads folder",
                            icon = Icons.Rounded.Download,
                            onClick = onScanDownloads
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            RefSecondaryButton(
                                label = "Add files",
                                icon = Icons.Rounded.Add,
                                onClick = onAddFiles
                            )
                            RefSecondaryButton(
                                label = "Import folder",
                                icon = Icons.Rounded.FolderOpen,
                                onClick = onAddFolder
                            )
                        }
                    }
                }
            )
        }
        return
    }

    val openGroup = openGroupPage?.group
    BackHandler(enabled = selecting, onBack = onClearSelection)
    BackHandler(enabled = !selecting && openGroupPage != null) { onCloseGroup() }
    BackHandler(enabled = !selecting && openGroupPage == null && searching) { onQueryChange("") }

    var headerHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val libraryStateHolder = rememberSaveableStateHolder()

    Box(modifier.fillMaxSize().background(tokens.canvas)) {
        Column(Modifier.fillMaxSize()) {
            if (showHeader && openGroupPage == null) {
                Column(Modifier.onSizeChanged { headerHeight = it.height }) {
                    Header(
                        countLabel = when (view) {
                            LibraryView.SONGS -> "${tracks.size}"
                            LibraryView.ALBUMS -> "${albums.size}"
                            LibraryView.ARTISTS -> "${artists.size}"
                        },
                        onSearch = onOpenSearchEverything,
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
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LibraryView.entries.forEach { entry ->
                            RefPillChip(
                                label = entry.label,
                                selected = view == entry,
                                onClick = { onViewChange(entry) }
                            )
                        }
                    }
                }
            }

            if (openGroupPage != null) {
                libraryStateHolder.SaveableStateProvider("group:${openGroupPage.group.key}") {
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
                }
                return@Column
            }

            libraryStateHolder.SaveableStateProvider("view:${view.name}") {
                when (view) {
                    LibraryView.SONGS -> SongsView(
                        tracks = tracks,
                        shown = shown,
                        searching = searching,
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
                        onToggleSelect = onToggleSelect,
                        jumpToPlayingTick = jumpToPlayingTick
                    )

                    LibraryView.ALBUMS -> GroupGrid(
                        groups = albums,
                        query = query,
                        onQueryChange = onQueryChange,
                        isAlbum = true,
                        sort = albumSort,
                        onSortChange = onAlbumSortChange,
                        onOpen = { onOpenAlbum(it.key) },
                        onMergeGroups = onMergeGroups,
                        onClearDuplicates = onClearDuplicates,
                        emptyNote = "No albums yet. Songs with an album tag gather here."
                    )

                    LibraryView.ARTISTS -> GroupGrid(
                        groups = artists,
                        query = query,
                        onQueryChange = onQueryChange,
                        isAlbum = false,
                        sort = artistSort,
                        onSortChange = onArtistSortChange,
                        onOpen = { onOpenArtist(it.key) },
                        onMergeGroups = onMergeGroups,
                        onClearDuplicates = onClearDuplicates,
                        emptyNote = "No artists yet. Songs with an artist tag gather here."
                    )
                }
            }
        }

        if (selecting) {
            SelectionBar(
                count = selectedIds.size,
                total = (openGroup?.tracks ?: shown).size,
                onClear = onClearSelection,
                onSelectAll = { onSelectAll(openGroup?.tracks ?: shown) },
                actions = selection,
                minHeight = with(density) { (if (openGroup == null && showHeader) headerHeight else 0).toDp() },
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    }
}

@Composable
private fun Header(
    countLabel: String?,
    onSearch: (() -> Unit)?,
    onAddFiles: () -> Unit,
    onAddFolder: () -> Unit,
    onScanDownloads: () -> Unit,
    onScanAllAudio: () -> Unit,
    onOpenDownload: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenSettings: () -> Unit,
    partyActive: Boolean,
    onOpenListeningParty: (() -> Unit)?
) {
    val tokens = LocalUiTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Library",
                color = tokens.textPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp
            )
            if (!countLabel.isNullOrBlank()) {
                Text(
                    text = countLabel,
                    color = tokens.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(tokens.glassCircleBg)
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onSearch != null) {
                RefIconCircle(icon = Icons.Rounded.Search, contentDescription = "Search", onClick = onSearch)
            }
            AddMenu(onAddFiles, onAddFolder, onScanDownloads, onScanAllAudio, onOpenDownload, onOpenTools)
            if (onOpenListeningParty != null) {
                RefIconCircle(
                    icon = Icons.Rounded.Groups,
                    contentDescription = "Listening Party",
                    active = partyActive,
                    onClick = onOpenListeningParty
                )
            }
            RefIconCircle(icon = Icons.Rounded.Settings, contentDescription = "Settings", onClick = onOpenSettings)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongsView(
    tracks: List<Track>,
    shown: List<Track>,
    searching: Boolean,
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
    onToggleSelect: (Track) -> Unit,
    jumpToPlayingTick: Int = 0
) {
    val tokens = LocalUiTokens.current
    val selecting = selectedIds.isNotEmpty()
    val listState = rememberLazyListState()
    var searchFocused by remember { mutableStateOf(false) }

    val headerItems = 2
    LaunchedEffect(jumpToPlayingTick, shown) {
        if (jumpToPlayingTick > 0) {
            val idx = shown.indexOfFirst { it.id == currentTrackId }
            if (idx >= 0) {
                listState.animateScrollToItem((idx + headerItems - 2).coerceAtLeast(0))
            }
        }
    }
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
            item(key = "songs_search") {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp)) {
                    RefSearchField(
                        value = query,
                        onValueChange = onQueryChange,
                        placeholder = "Search songs, artists, albums, genres",
                        onSearch = onRememberSearch,
                        onFocusChanged = { searchFocused = it },
                        modifier = Modifier.fillMaxWidth()
                    )
                    AnimatedVisibility(visible = searchFocused && query.isBlank() && recentSearches.isNotEmpty()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            recentSearches.forEach { recent ->
                                RefPillChip(
                                    label = recent,
                                    selected = false,
                                    onClick = { onQueryChange(recent) }
                                )
                            }
                            TextButton(onClick = onForgetSearches) { Text("Clear") }
                        }
                    }
                }
            }

            item(key = "songs_cta_toolbar") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!searching) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RefPrimaryButton(
                                label = "Play",
                                icon = Icons.Rounded.PlayArrow,
                                onClick = { if (tracks.isNotEmpty()) onPlayFrom(tracks, 0) },
                                shape = RoundedCornerShape(10.dp),
                                height = 38.dp,
                                modifier = Modifier.weight(1f)
                            )
                            RefSecondaryButton(
                                label = "Shuffle",
                                icon = Icons.Rounded.Shuffle,
                                onClick = { onShuffle(tracks) },
                                shape = RoundedCornerShape(10.dp),
                                height = 38.dp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (searching) {
                                if (shown.isEmpty()) "No matches for \"$query\""
                                else "${shown.size} ${if (shown.size == 1) "match" else "matches"}"
                            } else {
                                "${tracks.size} ${if (tracks.size == 1) "song" else "songs"}"
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = tokens.textTertiary,
                            modifier = Modifier.weight(1f)
                        )
                        if (!searching) {
                            SortChip(sort.label, LibrarySort.entries.map { it to it.label }, sort, onSortChange)
                        }
                    }
                }
            }

            itemsIndexed(shown, key = { _, track -> track.id }) { index, track ->
                TrackRow(
                    track = track,
                    isCurrent = track.id == currentTrackId,
                    isPlaying = isPlaying,
                    onClick = { if (selecting) onToggleSelect(track) else onPlayFrom(shown, index) },
                    isSelected = track.id in selectedIds,
                    onLongPress = { onToggleSelect(track) },
                    modifier = Modifier.animateItem()
                )
            }
            item { Spacer(Modifier.height(24.dp)) }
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
    val tokens = LocalUiTokens.current
    var open by remember { mutableStateOf(false) }
    Box {
        RefPillChip(
            label = "Sort by: $label",
            selected = false,
            icon = Icons.AutoMirrored.Rounded.Sort,
            onClick = { open = true }
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(
                "Sort by",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textTertiary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            options.forEach { (value, name) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = name,
                            fontWeight = if (value == current) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (value == current) tokens.accent else tokens.textPrimary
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
    onQueryChange: (String) -> Unit,
    isAlbum: Boolean,
    sort: GroupSort,
    onSortChange: (GroupSort) -> Unit,
    onOpen: (TrackGroup) -> Unit,
    onMergeGroups: (List<GroupMergePlan>) -> Unit,
    onClearDuplicates: (List<Track>) -> Unit,
    emptyNote: String
) {
    val tokens = LocalUiTokens.current
    val all = groups
    val shown = remember(all, query) {
        if (query.isBlank()) all else all.filter { NameSearch.matches(query, it.name, it.subtitle) }
    }
    var pickedKeys by remember(isAlbum) { mutableStateOf(setOf<String>()) }
    var pickedMergePlan by remember { mutableStateOf<GroupMergePlan?>(null) }
    var duplicateMergePlans by remember { mutableStateOf<List<GroupMergePlan>?>(null) }
    var gridView by rememberSaveable(isAlbum) { mutableStateOf(true) }

    BackHandler(enabled = pickedKeys.isNotEmpty()) { pickedKeys = emptySet() }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp)) {
            RefSearchField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = if (isAlbum) "Filter albums" else "Filter artists",
                modifier = Modifier.fillMaxWidth()
            )
        }

        @Suppress("NAME_SHADOWING") val groups = shown
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val noun = if (isAlbum) {
                if (all.size == 1) "album" else "albums"
            } else {
                if (all.size == 1) "artist" else "artists"
            }
            Text(
                text = when {
                    pickedKeys.isNotEmpty() -> "${pickedKeys.size} picked"
                    query.isBlank() -> "${all.size} $noun"
                    else -> "${groups.size} of ${all.size} $noun"
                },
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = tokens.textTertiary,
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
            Spacer(Modifier.width(8.dp))
            RefIconCircle(
                icon = if (gridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                contentDescription = if (gridView) "Switch to list" else "Switch to grid",
                size = 34.dp,
                iconSize = 18.dp,
                onClick = { gridView = !gridView }
            )
        }

        if (groups.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pickedKeys.size >= 2) {
                    RefPrimaryButton(
                        label = "Merge ${pickedKeys.size}",
                        icon = Icons.AutoMirrored.Rounded.CallMerge,
                        height = 34.dp,
                        shape = CircleShape,
                        onClick = {
                            val selected = groups.filter { it.key in pickedKeys }
                            if (selected.size >= 2) pickedMergePlan = Sorting.mergePlan(isAlbum, selected)
                        }
                    )
                }
                RefPillChip(
                    label = "Merge duplicates",
                    selected = false,
                    icon = Icons.AutoMirrored.Rounded.CallMerge,
                    onClick = { duplicateMergePlans = Sorting.duplicateMergePlans(isAlbum, groups) }
                )
                RefPillChip(
                    label = "Clear duplicates",
                    selected = false,
                    icon = Icons.Rounded.ContentCopy,
                    onClick = {
                        val scope = groups
                            .filter { pickedKeys.isEmpty() || it.key in pickedKeys }
                            .flatMap { it.tracks }
                            .distinctBy { it.id }
                        onClearDuplicates(scope)
                    }
                )
            }
        }

        if (groups.isEmpty()) {
            RefEmptyState(
                icon = Icons.Rounded.LibraryMusic,
                title = if (all.isNotEmpty()) "No matches" else "Nothing here yet",
                description = if (all.isNotEmpty()) "Nothing matches \"$query\"." else emptyNote
            )
            return
        }

        if (gridView) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(groups, key = { it.key }) { group ->
                    val picked = group.key in pickedKeys
                    Column(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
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
                            .padding(2.dp),
                        horizontalAlignment = if (isAlbum) Alignment.Start else Alignment.CenterHorizontally
                    ) {
                        Box {
                            ArtworkLarge(
                                track = group.cover,
                                shape = if (isAlbum) RoundedCornerShape(10.dp) else CircleShape,
                                modifier = Modifier.aspectRatio(1f)
                            )
                            if (picked) {
                                Box(
                                    Modifier
                                        .padding(8.dp)
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(tokens.accent)
                                        .align(Alignment.TopStart),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Check, "Selected", tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(7.dp))
                        Text(
                            group.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = tokens.textPrimary,
                            textAlign = if (isAlbum) TextAlign.Start else TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            listOfNotNull(
                                group.subtitle,
                                "${group.tracks.size} ${if (group.tracks.size == 1) "song" else "songs"}"
                            ).joinToString(" · "),
                            fontSize = 12.5.sp,
                            color = tokens.textTertiary,
                            textAlign = if (isAlbum) TextAlign.Start else TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(groups, key = { it.key }) { group ->
                    val picked = group.key in pickedKeys
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (picked) tokens.accentSoft else Color.Transparent)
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
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(if (isAlbum) RoundedCornerShape(7.dp) else CircleShape)
                        ) {
                            Artwork(track = group.cover, size = 50.dp, cornerRadius = if (isAlbum) 7.dp else 25.dp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                group.name,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = tokens.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                listOfNotNull(
                                    group.subtitle,
                                    "${group.tracks.size} ${if (group.tracks.size == 1) "song" else "songs"}"
                                ).joinToString(" · "),
                                fontSize = 13.sp,
                                color = tokens.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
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
        RefIconCircle(
            icon = Icons.Rounded.Add,
            contentDescription = "Add or manage songs",
            active = open,
            onClick = { open = true }
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Download from link") },
                leadingIcon = { Icon(Icons.Rounded.Download, null) },
                onClick = { open = false; onOpenDownload() }
            )
            DropdownMenuItem(
                text = { Text("Scan Downloads folder") },
                leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) },
                onClick = { open = false; onScanDownloads() }
            )
            DropdownMenuItem(
                text = { Text("Scan all device audio") },
                leadingIcon = { Icon(Icons.Rounded.LibraryMusic, null) },
                onClick = { open = false; onScanAllAudio() }
            )
            DropdownMenuItem(
                text = { Text("Add files") },
                leadingIcon = { Icon(Icons.Rounded.Add, null) },
                onClick = { open = false; onAddFiles() }
            )
            DropdownMenuItem(
                text = { Text("Import folder") },
                leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) },
                onClick = { open = false; onAddFolder() }
            )
            DropdownMenuItem(
                text = { Text("Library tools") },
                leadingIcon = { Icon(Icons.Rounded.Build, null) },
                onClick = { open = false; onOpenTools() }
            )
        }
    }
}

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
    val tokens = LocalUiTokens.current
    var more by remember { mutableStateOf(false) }
    Surface(
        color = tokens.panel,
        contentColor = tokens.textPrimary,
        modifier = modifier
            .fillMaxWidth()
            .border(0.75.dp, tokens.hairline)
    ) {
        Column(
            Modifier
                .heightIn(min = minHeight)
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                Modifier.padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClear) {
                    Icon(Icons.Rounded.Close, contentDescription = "Cancel selection", tint = tokens.textPrimary)
                }
                Text(
                    text = "$count selected",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = tokens.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (count < total) {
                    TextButton(onClick = onSelectAll) { Text("All $total") }
                }
                Box {
                    IconButton(onClick = { more = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "More actions", tint = tokens.textPrimary)
                    }
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        DropdownMenuItem(
                            text = { Text("Edit details") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                            onClick = { more = false; actions.edit() }
                        )
                        DropdownMenuItem(
                            text = { Text("Fix tags") },
                            leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, null) },
                            onClick = { more = false; actions.fix() }
                        )
                        DropdownMenuItem(
                            text = { Text("Revert to file tags") },
                            leadingIcon = { Icon(Icons.Rounded.Undo, null) },
                            onClick = { more = false; actions.revert() }
                        )
                        DropdownMenuItem(
                            text = { Text("Share") },
                            leadingIcon = { Icon(Icons.Rounded.Share, null) },
                            onClick = { more = false; actions.share() }
                        )
                        DropdownMenuItem(
                            text = { Text("Zip and ship") },
                            leadingIcon = { Icon(Icons.Rounded.Archive, null) },
                            onClick = { more = false; actions.zip() }
                        )
                        DropdownMenuItem(
                            text = { Text("Remove or delete") },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                            onClick = { more = false; actions.delete() }
                        )
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RefPillChip("Play", selected = true, icon = Icons.Rounded.PlayArrow, onClick = actions.play)
                RefPillChip("Play next", selected = false, icon = Icons.Rounded.QueuePlayNext, onClick = actions.playNext)
                RefPillChip("Queue", selected = false, icon = Icons.AutoMirrored.Rounded.QueueMusic, onClick = actions.queue)
                RefPillChip("Favourite", selected = false, icon = Icons.Rounded.FavoriteBorder, onClick = actions.favourite)
                RefPillChip("Playlist", selected = false, icon = Icons.AutoMirrored.Rounded.PlaylistAdd, onClick = actions.playlist)
                RefPillChip("Fix", selected = false, icon = Icons.Rounded.AutoFixHigh, onClick = actions.fix)
            }
        }
    }
}
