package com.exo.musicplayer.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FilterNone
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.exo.musicplayer.data.NameSearch
import com.exo.musicplayer.data.db.PlaylistSummary
import com.exo.musicplayer.data.db.SmartPlaylist
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.library.AutoPlaylist
import com.exo.musicplayer.data.search.LinkAction
import com.exo.musicplayer.data.search.PaletteLinkClassifier
import com.exo.musicplayer.data.search.PaletteRankable
import com.exo.musicplayer.data.search.PaletteRanker
import com.exo.musicplayer.data.search.PaletteSection
import com.exo.musicplayer.ui.TrackGroup
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefEmptyState
import com.exo.musicplayer.ui.theme.RefPillChip
import com.exo.musicplayer.ui.theme.RefSearchField

class SearchEntry(
    override val section: PaletteSection,
    override val title: String,
    val subtitle: String = "",
    val icon: ImageVector,
    val words: String = "",
    val run: () -> Unit
) : PaletteRankable {
    override val foldedTitle: String by lazy { NameSearch.fold(title) }
    override val foldedAll: String by lazy { foldedTitle + " " + NameSearch.fold("$subtitle $words") }
}

class SearchEverythingActions(
    val onTogglePlayPause: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
    val onToggleShuffle: () -> Unit,
    val onCycleRepeat: () -> Unit,
    val onCycleAbLoop: () -> Unit = {},
    val onSleepMinutes: (Int) -> Unit,
    val onSleepEndOfSong: () -> Unit,
    val onCancelSleep: () -> Unit,
    val onOpenLibrary: () -> Unit,
    val onOpenPlaylists: () -> Unit,
    val onOpenMoods: () -> Unit,
    val onOpenIdentify: () -> Unit,
    val onOpenDiscover: () -> Unit,
    val onOpenStats: () -> Unit,
    val onOpenDownload: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onOpenTools: () -> Unit,
    val onFindDuplicates: () -> Unit,
    val onToggleDarkLight: () -> Unit,
    val onPlayAuto: (AutoPlaylist) -> Unit,
    val onOpenPlaylist: (Long) -> Unit,
    val onPlaySmart: (SmartPlaylist) -> Unit,
    val onOpenAlbum: (String) -> Unit,
    val onOpenArtist: (String) -> Unit,
    val onPlayTrack: (Track) -> Unit,
    val onDownloadUrl: (String) -> Unit,
    val onDownloadPlaylistUrl: (String) -> Unit,
    val onImportPlaylistUrl: (String) -> Unit,
    val onIdentifyUrl: (String) -> Unit,
    val onFilterLibrary: (String) -> Unit,
    val onIdentifyText: (String) -> Unit,
    val onSearchYouTube: (String) -> Unit,
    val onRememberSearch: (String) -> Unit,
    val onForgetSearches: () -> Unit
)

private enum class SearchFilter(val label: String, val section: PaletteSection?) {
    ALL("All", null),
    SONGS("Songs", PaletteSection.SONGS),
    ALBUMS("Albums", PaletteSection.ALBUMS),
    ARTISTS("Artists", PaletteSection.ARTISTS),
    PLAYLISTS("Playlists", PaletteSection.PLAYLISTS),
    COMMANDS("Actions", PaletteSection.ACTIONS)
}

@Composable
fun SearchEverythingScreen(
    tracks: List<Track>,
    albums: List<TrackGroup>,
    artists: List<TrackGroup>,
    playlists: List<PlaylistSummary>,
    smartPlaylists: List<SmartPlaylist>,
    recentSearches: List<String>,
    shuffleEnabled: Boolean,
    isDark: Boolean,
    actions: SearchEverythingActions,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalUiTokens.current
    var text by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(SearchFilter.ALL) }
    val clipboard = LocalClipboardManager.current
    val clipboardUrl = remember { PaletteLinkClassifier.urlOf(clipboard.getText()?.text) }

    BackHandler(enabled = text.isNotEmpty()) { text = "" }

    fun runEntry(item: SearchEntry) {
        if (text.isNotBlank() && PaletteLinkClassifier.urlOf(text) == null) {
            actions.onRememberSearch(text.trim())
        }
        item.run()
    }

    val staticItems = remember(shuffleEnabled, isDark, actions) {
        buildActionAndPageEntries(shuffleEnabled, isDark, actions)
    }
    val libraryItems = remember(tracks, albums, artists, playlists, smartPlaylists, actions) {
        lazy { buildLibraryEntries(tracks, albums, artists, playlists, smartPlaylists, actions) }
    }

    val allResults = remember(text, staticItems, libraryItems) {
        val url = PaletteLinkClassifier.urlOf(text)
        if (url != null) {
            buildLinkEntries(url, actions)
        } else {
            val ranked = PaletteRanker.rank(text, if (text.isBlank()) staticItems else staticItems + libraryItems.value)
            if (text.isBlank()) ranked else ranked + buildElsewhereEntries(text.trim(), actions)
        }
    }

    val results = remember(allResults, filter) {
        val target = filter.section
        if (target == null) allResults else allResults.filter { it.section == target }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.canvas)
    ) {
        // Header + Search Bar (matching reference pw)
        Text(
            text = "Search",
            color = tokens.textPrimary,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RefSearchField(
                value = text,
                onValueChange = { text = it },
                placeholder = "Songs, artists, commands, or paste a link…",
                onSearch = { results.firstOrNull()?.let(::runEntry) },
                modifier = Modifier.weight(1f)
            )
            if (text.isNotEmpty()) {
                TextButton(onClick = { text = "" }) {
                    Text("Cancel", color = tokens.textSecondary, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SearchFilter.entries.forEach { item ->
                RefPillChip(
                    label = item.label,
                    selected = filter == item,
                    onClick = { filter = item }
                )
            }
        }

        if (text.isBlank() && clipboardUrl != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tokens.elevated)
                    .border(0.75.dp, tokens.hairline, RoundedCornerShape(12.dp))
                    .clickable { text = clipboardUrl }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.ContentPaste, null, tint = tokens.accent, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Paste link from clipboard",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.accent
                    )
                    Text(
                        clipboardUrl,
                        fontSize = 12.5.sp,
                        color = tokens.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (text.isBlank() && recentSearches.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                recentSearches.forEach { recent ->
                    RefPillChip(
                        label = recent,
                        selected = false,
                        onClick = { text = recent }
                    )
                }
                TextButton(onClick = actions.onForgetSearches) {
                    Text("Clear", color = tokens.textTertiary)
                }
            }
        }

        if (results.isEmpty()) {
            RefEmptyState(
                icon = Icons.Rounded.Search,
                title = "No results found",
                description = "Try another keyword or switch filters."
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                itemsIndexed(results, key = { idx, item -> "${item.section.name}:${item.title}:$idx" }) { index, item ->
                    if (index == 0 || results[index - 1].section != item.section) {
                        Text(
                            text = item.section.label.uppercase(),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp,
                            color = tokens.textTertiary,
                            modifier = Modifier.padding(
                                start = 18.dp,
                                end = 18.dp,
                                top = if (index == 0) 8.dp else 18.dp,
                                bottom = 6.dp
                            )
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 1.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { runEntry(item) }
                            .heightIn(min = 50.dp)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(tokens.elevated),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                item.icon,
                                contentDescription = null,
                                tint = tokens.textSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.title,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = tokens.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (item.subtitle.isNotEmpty()) {
                                Text(
                                    item.subtitle,
                                    fontSize = 13.sp,
                                    color = tokens.textTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

private fun buildActionAndPageEntries(
    shuffleEnabled: Boolean,
    isDark: Boolean,
    actions: SearchEverythingActions
): List<SearchEntry> {
    val a = PaletteSection.ACTIONS
    val list = mutableListOf(
        SearchEntry(a, "Play or pause", icon = Icons.Rounded.PlayArrow, words = "resume stop", run = actions.onTogglePlayPause),
        SearchEntry(a, "Next song", icon = Icons.Rounded.SkipNext, words = "skip", run = actions.onNext),
        SearchEntry(a, "Previous song", icon = Icons.Rounded.SkipPrevious, words = "back", run = actions.onPrevious),
        SearchEntry(
            a,
            if (shuffleEnabled) "Shuffle off" else "Shuffle on",
            subtitle = if (shuffleEnabled) "Shuffle is on" else "Shuffle is off",
            icon = Icons.Rounded.Shuffle,
            words = "shuffle random",
            run = actions.onToggleShuffle
        ),
        SearchEntry(a, "Repeat", "All, one, or off", Icons.Rounded.Repeat, "loop", actions.onCycleRepeat),
        SearchEntry(a, "A-B loop", "Set or clear loop points", Icons.Rounded.Repeat, "ab repeat section", actions.onCycleAbLoop),
        SearchEntry(a, "Library tools", "Bulk edit, covers, lyrics, levels", Icons.Rounded.AutoFixHigh, "bulk edit tags covers lyrics", actions.onOpenTools),
        SearchEntry(a, "Find duplicates", "Matched by audio fingerprint", Icons.Rounded.FilterNone, "doubles copies", actions.onFindDuplicates),
        SearchEntry(
            a,
            if (isDark) "Switch to light theme" else "Switch to dark theme",
            subtitle = "Appearance",
            icon = if (isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
            words = "theme mode dark light night day colours",
            run = actions.onToggleDarkLight
        )
    )
    listOf(15, 30, 45, 60, 90).forEach { minutes ->
        list += SearchEntry(a, "Sleep in $minutes minutes", "Then pause playback", Icons.Rounded.Bedtime, "sleep timer") {
            actions.onSleepMinutes(minutes)
        }
    }
    list += SearchEntry(a, "Sleep when song ends", icon = Icons.Rounded.Bedtime, words = "sleep timer stop after", run = actions.onSleepEndOfSong)
    list += SearchEntry(a, "Sleep timer off", icon = Icons.Rounded.Bedtime, words = "cancel sleep", run = actions.onCancelSleep)
    AutoPlaylist.entries.forEach { kind ->
        list += SearchEntry(a, "Play ${kind.label}", kind.note, Icons.AutoMirrored.Rounded.PlaylistPlay, "made for you") {
            actions.onPlayAuto(kind)
        }
    }

    val p = PaletteSection.PAGES
    list += SearchEntry(p, "Library", "Songs, albums and artists", Icons.Rounded.LibraryMusic, "go to songs", actions.onOpenLibrary)
    list += SearchEntry(p, "Playlists", "Custom, smart & mixes", Icons.AutoMirrored.Rounded.QueueMusic, "go to lists", actions.onOpenPlaylists)
    list += SearchEntry(p, "Discover", "Charts, genres & YouTube", Icons.Rounded.Explore, "go to youtube browse", actions.onOpenDiscover)
    list += SearchEntry(p, "Identify", "Audio fingerprint & search", Icons.Rounded.Fingerprint, "go to shazam recognize", actions.onOpenIdentify)
    list += SearchEntry(p, "Moods", "Weather-matched mixes", Icons.Rounded.Spa, "go to weather", actions.onOpenMoods)
    list += SearchEntry(p, "Stats", "Listening time & charts", Icons.Rounded.BarChart, "go to listening", actions.onOpenStats)
    list += SearchEntry(p, "Downloads", "yt-dlp queue & formats", Icons.Rounded.Download, "go to yt-dlp", actions.onOpenDownload)
    list += SearchEntry(p, "Settings", "Preferences & appearance", Icons.Rounded.Settings, "preferences options", actions.onOpenSettings)
    return list
}

private fun buildLibraryEntries(
    tracks: List<Track>,
    albums: List<TrackGroup>,
    artists: List<TrackGroup>,
    playlists: List<PlaylistSummary>,
    smartPlaylists: List<SmartPlaylist>,
    actions: SearchEverythingActions
): List<SearchEntry> {
    val list = ArrayList<SearchEntry>(tracks.size + albums.size + artists.size + playlists.size + smartPlaylists.size)
    playlists.forEach { pl ->
        list += SearchEntry(PaletteSection.PLAYLISTS, pl.name, "Playlist · ${pl.trackCount} songs", Icons.AutoMirrored.Rounded.QueueMusic) {
            actions.onOpenPlaylist(pl.id)
        }
    }
    smartPlaylists.forEach { smart ->
        list += SearchEntry(PaletteSection.PLAYLISTS, smart.name, "Smart list · ${smart.rule}", Icons.AutoMirrored.Rounded.PlaylistPlay) {
            actions.onPlaySmart(smart)
        }
    }
    albums.forEach { album ->
        list += SearchEntry(PaletteSection.ALBUMS, album.name, album.artist.ifEmpty { "Album" }, Icons.Rounded.Album) {
            actions.onOpenAlbum(album.key)
        }
    }
    artists.forEach { artist ->
        list += SearchEntry(PaletteSection.ARTISTS, artist.name, "Artist · ${artist.tracks.size} songs", Icons.Rounded.Person) {
            actions.onOpenArtist(artist.key)
        }
    }
    tracks.forEach { track ->
        val by = listOfNotNull(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" · ")
        list += SearchEntry(PaletteSection.SONGS, track.title, by, Icons.Rounded.MusicNote) {
            actions.onPlayTrack(track)
        }
    }
    return list
}

private fun buildLinkEntries(url: String, actions: SearchEverythingActions): List<SearchEntry> {
    val where = PaletteLinkClassifier.hostOf(url)
    val l = PaletteSection.LINK
    return PaletteLinkClassifier.actionsFor(url).map { action ->
        when (action) {
            LinkAction.DOWNLOAD -> SearchEntry(l, "Download song", where, Icons.Rounded.Download) {
                actions.onDownloadUrl(if (PaletteLinkClassifier.isVideoInList(url)) PaletteLinkClassifier.singleVideo(url) else url)
            }
            LinkAction.DOWNLOAD_PLAYLIST -> SearchEntry(
                l,
                "Download whole playlist",
                "Queue every track from this link",
                Icons.Rounded.Download
            ) {
                actions.onDownloadPlaylistUrl(PaletteLinkClassifier.wholeList(url))
            }
            LinkAction.MAKE_PLAYLIST -> SearchEntry(
                l,
                "Import as playlist",
                "Match against your library",
                Icons.AutoMirrored.Rounded.QueueMusic
            ) {
                actions.onImportPlaylistUrl(url)
            }
            LinkAction.IDENTIFY -> SearchEntry(
                l,
                "Identify song in link",
                "Fingerprint audio stream",
                Icons.Rounded.Fingerprint
            ) {
                actions.onIdentifyUrl(url)
            }
        }
    }
}

private fun buildElsewhereEntries(text: String, actions: SearchEverythingActions): List<SearchEntry> {
    val s = PaletteSection.SEARCH
    return listOf(
        SearchEntry(s, "Filter library for \u201C$text\u201D", icon = Icons.Rounded.LibraryMusic) {
            actions.onFilterLibrary(text)
        },
        SearchEntry(s, "Identify \u201C$text\u201D", "Match song details", Icons.Rounded.Fingerprint) {
            actions.onIdentifyText(text)
        },
        SearchEntry(s, "Search YouTube for \u201C$text\u201D", icon = Icons.Rounded.SmartDisplay) {
            actions.onSearchYouTube(text)
        }
    )
}
