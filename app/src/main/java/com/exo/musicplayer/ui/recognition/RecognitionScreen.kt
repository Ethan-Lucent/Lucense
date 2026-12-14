package com.exo.musicplayer.ui.recognition

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefEmptyState
import com.exo.musicplayer.ui.theme.RefIconCircle
import com.exo.musicplayer.ui.theme.RefPillChip
import com.exo.musicplayer.ui.theme.RefPrimaryButton
import com.exo.musicplayer.ui.theme.RefSearchField
import com.exo.musicplayer.ui.theme.RefSecondaryButton
import com.exo.musicplayer.ui.theme.refCard
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.exo.musicplayer.data.recognition.MusicMatch
import com.exo.musicplayer.data.recognition.RecognitionResult
import com.exo.musicplayer.data.youtube.PreviewState
import com.exo.musicplayer.data.youtube.YouTubeVideo

/** The header, the mode chips and the search inputs: the items before any result. */
private const val HEADER_ITEMS = 3

/**
 * Identify.
 *
 * The whole screen is one scrolling list, header included. It used to be a
 * fixed header over a list of its own, and on a phone that header (title, a
 * paragraph of explanation, two file buttons, two search boxes, a hint and the
 * mode chips) took about four fifths of the screen, leaving room for one
 * result, sometimes two. Now the header scrolls away with the results, and when
 * a fresh set arrives the list moves to it, so the screen goes to results and
 * the search boxes are one short scroll back up.
 */
@Composable
fun RecognitionScreen(
    stage: RecognitionStage,
    result: RecognitionResult?,
    query: String,
    sourceLabel: String?,
    onQueryChange: (String) -> Unit,
    artist: String,
    onArtistChange: (String) -> Unit,
    title: String,
    onTitleChange: (String) -> Unit,
    onSearch: () -> Unit,
    mode: SearchMode,
    onModeChange: (SearchMode) -> Unit,
    onPickVideo: () -> Unit,
    onPickAudio: () -> Unit,
    onFindInLibrary: (MusicMatch) -> Unit,
    onCopy: (MusicMatch) -> Unit,
    onDownload: (MusicMatch) -> Unit,
    youtubeResults: List<YouTubeVideo>,
    youtubeStatus: String?,
    preview: PreviewState,
    onPreviewYouTube: (YouTubeVideo) -> Unit,
    onDownloadYouTube: (YouTubeVideo) -> Unit,
    /** Plays every result online, one after another. */
    onStreamAll: () -> Unit = {},
    /** Several picked results at once: catalogue matches or YouTube videos. */
    onDownloadMany: (matches: List<MusicMatch>, videos: List<YouTubeVideo>) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()

    // Identifies a set of results, so that arriving at a new one can be told
    // apart from recomposing the same one.
    val resultsKey: Any? = when {
        mode == SearchMode.YOUTUBE ->
            youtubeResults.takeIf { it.isNotEmpty() }?.let { it.first().id to it.size }
        result is RecognitionResult.Found ->
            result.matches.takeIf { it.isNotEmpty() }?.let { it.first().display to it.size }
        else -> null
    }
    LaunchedEffect(resultsKey) {
        if (resultsKey != null) listState.animateScrollToItem(HEADER_ITEMS)
    }

    // Results picked for downloading together, as positions in the current
    // result list, so a new search starts with nothing picked.
    var selectedMatches by remember(resultsKey) { mutableStateOf(emptySet<Int>()) }
    var selectedVideos by remember(resultsKey) { mutableStateOf(emptySet<Int>()) }
    val selectionCount = if (mode == SearchMode.YOUTUBE) selectedVideos.size else selectedMatches.size
    val clearSelection = {
        selectedMatches = emptySet()
        selectedVideos = emptySet()
    }
    BackHandler(enabled = selectionCount > 0) { clearSelection() }
    val tokens = LocalUiTokens.current

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(bottom = if (selectionCount > 0) 96.dp else 16.dp)
        ) {
            item(key = "header") {
                Header(
                    showBlurb = resultsKey == null,
                    onPickVideo = onPickVideo,
                    onPickAudio = onPickAudio
                )
            }
            item(key = "modes") { ModeChips(mode = mode, onModeChange = onModeChange) }
            item(key = "inputs") {
                SearchInputs(
                    mode = mode,
                    query = query,
                    onQueryChange = onQueryChange,
                    artist = artist,
                    onArtistChange = onArtistChange,
                    title = title,
                    onTitleChange = onTitleChange,
                    onSearch = onSearch
                )
            }

            when {
                // Checked before the busy state so the list stays on screen while a
                // second search runs: a phone search takes seconds, and blanking the
                // results people are reading is worse than a stale list.
                mode == SearchMode.YOUTUBE && youtubeResults.isNotEmpty() -> {
                    youtubeStatus?.let { status ->
                        item(key = "youtube-status") {
                            Text(
                                "$status · long-press to pick several",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.textTertiary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        }
                    }
                    // Riff's streaming: the whole list, online, one after another.
                    item(key = "youtube-stream") {
                        RefPrimaryButton(
                            label = "Stream all ${youtubeResults.size}",
                            icon = Icons.Default.PlayCircle,
                            height = 38.dp,
                            onClick = onStreamAll,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                    youTubeResults(
                        videos = youtubeResults,
                        preview = preview,
                        onPreview = onPreviewYouTube,
                        onDownload = onDownloadYouTube,
                        selected = selectedVideos,
                        selecting = selectionCount > 0,
                        onToggle = { selectedVideos = selectedVideos.toggled(it) }
                    )
                }

                stage != RecognitionStage.IDLE -> item(key = "busy") {
                    MessageBlock {
                        CircularProgressIndicator(color = tokens.accent)
                        Spacer(Modifier.height(16.dp))
                        Text(
                            stage.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textSecondary
                        )
                        sourceLabel?.let {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                it,
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                result is RecognitionResult.NoMatch -> item(key = "no-match") {
                    MessageBlock {
                        Text("No match", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Shazam heard the audio but didn't recognise it. Clips with " +
                                "talking over the music, very obscure tracks, and live or " +
                                "pitch-shifted versions often fail.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                result is RecognitionResult.Error -> item(key = "error") {
                    MessageBlock {
                        Text("Couldn't identify", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            result.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                result is RecognitionResult.Found -> {
                    // Grouped so the rows you can act on are the ones you land on.
                    // Streaming-only results are still worth keeping for their names,
                    // years and cover art, but they cannot be downloaded, and burying
                    // the downloadable ones under them just makes for scrolling.
                    matchSection(
                        label = "Ready to download",
                        matches = result.matches.withIndex().filterNot { it.value.drmProtected },
                        selected = selectedMatches,
                        selecting = selectionCount > 0,
                        onToggle = { selectedMatches = selectedMatches.toggled(it) },
                        onFindInLibrary = onFindInLibrary,
                        onCopy = onCopy,
                        onDownload = onDownload
                    )
                    matchSection(
                        label = "Details only — streaming services",
                        matches = result.matches.withIndex().filter { it.value.drmProtected },
                        // Streaming-only rows have no file to fetch, so none can be picked.
                        selected = emptySet(),
                        selecting = false,
                        onToggle = null,
                        onFindInLibrary = onFindInLibrary,
                        onCopy = onCopy,
                        onDownload = onDownload
                    )
                }

                else -> item(key = "empty") {
                    RefEmptyState(
                        icon = Icons.Default.MusicNote,
                        title = if (mode == SearchMode.YOUTUBE) "Search YouTube" else "Identify a song",
                        description = if (mode == SearchMode.YOUTUBE) {
                            "Type anything and press Go. Every result can be previewed before downloading as a tagged MP3."
                        } else {
                            "Search above, paste a link, or pick a video or audio file for Lucense to listen to."
                        },
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp)
                    )
                }
            }
        }

        if (selectionCount > 0) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp)
                    .refCard(shape = RoundedCornerShape(16.dp), bg = tokens.elevated, border = tokens.hairlineStrong)
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "$selectionCount selected",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = clearSelection) {
                    Text("Clear", color = tokens.textSecondary)
                }
                RefPrimaryButton(
                    label = "Download $selectionCount",
                    icon = Icons.Default.Download,
                    height = 38.dp,
                    onClick = {
                        val matches = (result as? RecognitionResult.Found)?.matches.orEmpty()
                        if (mode == SearchMode.YOUTUBE) {
                            onDownloadMany(
                                emptyList(),
                                selectedVideos.sorted().mapNotNull { youtubeResults.getOrNull(it) }
                            )
                        } else {
                            onDownloadMany(
                                selectedMatches.sorted().mapNotNull { matches.getOrNull(it) },
                                emptyList()
                            )
                        }
                        clearSelection()
                    }
                )
            }
        }
    }
}

/** A heading and its cards, skipped entirely when there are none. */
private fun LazyListScope.matchSection(
    label: String,
    matches: List<IndexedValue<MusicMatch>>,
    selected: Set<Int>,
    selecting: Boolean,
    /** Null where a row cannot be picked for downloading. */
    onToggle: ((Int) -> Unit)?,
    onFindInLibrary: (MusicMatch) -> Unit,
    onCopy: (MusicMatch) -> Unit,
    onDownload: (MusicMatch) -> Unit
) {
    if (matches.isEmpty()) return
    item(key = "heading-$label") {
        ResultHeading(label, matches.size, hint = if (onToggle != null) "long-press to pick several" else null)
    }
    // Keyed by position in the full result list: two services can return the
    // same artist, title and album, and a duplicate key crashes a lazy list.
    items(matches, key = { "$label-${it.index}" }) { (index, match) ->
        MatchCard(
            match = match,
            selected = index in selected,
            selecting = selecting,
            onToggle = onToggle?.let { toggle -> { toggle(index) } },
            onFindInLibrary = { onFindInLibrary(match) },
            onCopy = { onCopy(match) },
            onDownload = { onDownload(match) }
        )
    }
}

@Composable
private fun Header(showBlurb: Boolean, onPickVideo: () -> Unit, onPickAudio: () -> Unit) {
    val tokens = LocalUiTokens.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Identify",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = tokens.textPrimary,
                modifier = Modifier.weight(1f)
            )
            CompactTonalButton("Video", Icons.Default.Videocam, onPickVideo)
            Spacer(Modifier.width(8.dp))
            CompactTonalButton("Audio", Icons.Default.MusicNote, onPickAudio)
        }
        if (showBlurb) {
            Text(
                text = "Search by name or lyrics, paste a link, search YouTube, or let " +
                    "Lucense listen to a video or audio file.",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textTertiary,
                modifier = Modifier.padding(top = 4.dp, end = 4.dp)
            )
        }
    }
}

@Composable
private fun CompactTonalButton(label: String, icon: ImageVector, onClick: () -> Unit) {
    RefSecondaryButton(
        label = label,
        icon = icon,
        height = 34.dp,
        shape = RoundedCornerShape(999.dp),
        onClick = onClick
    )
}

@Composable
private fun ModeChips(mode: SearchMode, onModeChange: (SearchMode) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SearchMode.entries.forEach { option ->
            RefPillChip(
                label = option.label,
                selected = option == mode,
                onClick = { onModeChange(option) }
            )
        }
    }
}

@Composable
private fun SearchInputs(
    mode: SearchMode,
    query: String,
    onQueryChange: (String) -> Unit,
    artist: String,
    onArtistChange: (String) -> Unit,
    title: String,
    onTitleChange: (String) -> Unit,
    onSearch: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
    ) {
        if (mode == SearchMode.NAME) {
            RefSearchField(
                value = artist,
                onValueChange = onArtistChange,
                placeholder = "Artist name",
                leadingIcon = Icons.Default.Person,
                onSearch = onSearch,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                RefSearchField(
                    value = title,
                    onValueChange = onTitleChange,
                    placeholder = "Song name",
                    leadingIcon = Icons.Default.MusicNote,
                    onSearch = onSearch,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                RefPrimaryButton(
                    label = "Go",
                    height = 44.dp,
                    enabled = artist.isNotBlank() || title.isNotBlank() || query.isNotBlank(),
                    onClick = onSearch
                )
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RefSearchField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = mode.hint,
                    leadingIcon = Icons.Default.Search,
                    onSearch = onSearch,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                RefPrimaryButton(
                    label = "Go",
                    height = 44.dp,
                    enabled = query.isNotBlank(),
                    onClick = onSearch
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MatchCard(
    match: MusicMatch,
    selected: Boolean,
    selecting: Boolean,
    onToggle: (() -> Unit)?,
    onFindInLibrary: () -> Unit,
    onCopy: () -> Unit,
    onDownload: () -> Unit
) {
    val tokens = LocalUiTokens.current
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .refCard(
                shape = RoundedCornerShape(14.dp),
                bg = if (selected) tokens.accentSoft else tokens.elevated,
                border = if (selected) tokens.accent else tokens.hairline
            )
            .combinedClickable(
                enabled = onToggle != null,
                onClick = { if (selecting) onToggle?.invoke() },
                onLongClick = onToggle
            )
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(tokens.panel),
            contentAlignment = Alignment.Center
        ) {
            if (match.artworkUrl != null) {
                AsyncImage(
                    model = match.artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = tokens.textTertiary
                )
            }
            if (selected) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(tokens.accent.copy(alpha = 0.8f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Check, "Selected", tint = androidx.compose.ui.graphics.Color.White)
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = match.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = match.artist ?: "Unknown artist",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val detail = listOfNotNull(
                match.provider.takeIf { it.isNotBlank() },
                match.album,
                match.releaseYear?.toString(),
                match.confidence?.let { "$it% match" }
            ).joinToString(" · ")
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        if (match.drmProtected) {
            Text(
                "Streaming\nonly",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textTertiary,
                textAlign = TextAlign.End
            )
        } else {
            RefIconCircle(
                icon = Icons.Default.Download,
                contentDescription = "Download",
                onClick = onDownload,
                size = 36.dp,
                iconSize = 18.dp
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Default.MoreVert, contentDescription = "More", tint = tokens.textTertiary)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = tokens.sheetBg) {
                DropdownMenuItem(
                    text = { Text("Copy name", color = tokens.textPrimary) },
                    leadingIcon = { Icon(Icons.Default.ContentCopy, null, tint = tokens.textSecondary) },
                    onClick = { menuOpen = false; onCopy() }
                )
                DropdownMenuItem(
                    text = { Text("Find in library", color = tokens.textPrimary) },
                    leadingIcon = { Icon(Icons.Default.LibraryMusic, null, tint = tokens.textSecondary) },
                    onClick = { menuOpen = false; onFindInLibrary() }
                )
            }
        }
    }
}

/**
 * A message in place of results.
 *
 * Inside a lazy list there is no screen height to fill, so it is spaced away
 * from the header rather than centred on the page.
 */
@Composable
private fun MessageBlock(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) { content() }
}

/** Section divider above a group of results. */
@Composable
private fun ResultHeading(label: String, count: Int, hint: String? = null) {
    val tokens = LocalUiTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = tokens.accent
        )
        Spacer(Modifier.width(8.dp))
        Text(
            count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = tokens.textTertiary
        )
        hint?.let {
            Spacer(Modifier.width(8.dp))
            Text(
                "· $it",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textTertiary
            )
        }
    }
}

private fun Set<Int>.toggled(index: Int): Set<Int> = if (index in this) this - index else this + index
