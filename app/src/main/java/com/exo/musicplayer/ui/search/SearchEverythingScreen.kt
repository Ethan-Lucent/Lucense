package com.exo.musicplayer.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import com.exo.musicplayer.ui.theme.FrostedFieldBox
import com.exo.musicplayer.ui.theme.glassTextFieldColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

/** One row in Android's full-screen Search Everything page. */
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

/** Everything Search Everything can invoke across the app. */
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

/**
 * Full-screen Search Everything (Android equivalent of desktop's Ctrl+K palette).
 *
 * Sections appear in desktop's exact order: This link, Actions, Pages, Playlists,
 * Albums, Artists, Songs, Elsewhere. When the clipboard holds a URL, a "Paste link"
 * row sits right at the top.
 */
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
    BackHandler(onBack = onClose)

    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val clipboard = LocalClipboardManager.current
    val clipboardUrl = remember { PaletteLinkClassifier.urlOf(clipboard.getText()?.text) }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun runAndClose(item: SearchEntry) {
        if (text.isNotBlank() && PaletteLinkClassifier.urlOf(text) == null) {
            actions.onRememberSearch(text.trim())
        }
        onClose()
        item.run()
    }

    val staticItems = remember(shuffleEnabled, isDark, actions) {
        buildActionAndPageEntries(shuffleEnabled, isDark, actions)
    }
    val libraryItems = remember(tracks, albums, artists, playlists, smartPlaylists, actions) {
        lazy { buildLibraryEntries(tracks, albums, artists, playlists, smartPlaylists, actions) }
    }

    val results = remember(text, staticItems, libraryItems) {
        val url = PaletteLinkClassifier.urlOf(text)
        if (url != null) {
            buildLinkEntries(url, actions)
        } else {
            val ranked = PaletteRanker.rank(text, if (text.isBlank()) staticItems else staticItems + libraryItems.value)
            if (text.isBlank()) ranked else ranked + buildElsewhereEntries(text.trim(), actions)
        }
    }

    val isLink = PaletteLinkClassifier.urlOf(text) != null

    Surface(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime)),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                FrostedFieldBox(
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.large
                ) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = { Text("Songs, albums, pages, settings — or paste a link", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = if (text.isNotEmpty()) {
                            {
                                IconButton(onClick = { text = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                                }
                            }
                        } else null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            results.firstOrNull()?.let(::runAndClose)
                        }),
                        shape = MaterialTheme.shapes.large,
                        colors = glassTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focus)
                    )
                }
            }

            if (text.isBlank() && clipboardUrl != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable { text = clipboardUrl }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.ContentPaste,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Paste link",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            clipboardUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                HorizontalDivider()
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
                        AssistChip(
                            onClick = { text = recent },
                            label = { Text(recent, maxLines = 1) },
                            leadingIcon = { Icon(Icons.Default.History, null, Modifier.size(16.dp)) }
                        )
                    }
                    TextButton(onClick = actions.onForgetSearches) { Text("Clear") }
                }
            }

            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                itemsIndexed(results, key = { idx, item -> "${item.section.name}:${item.title}:$idx" }) { index, item ->
                    if (index == 0 || results[index - 1].section != item.section) {
                        Text(
                            text = item.section.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(
                                start = 20.dp,
                                end = 20.dp,
                                top = if (index == 0) 10.dp else 16.dp,
                                bottom = 4.dp
                            )
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable { runAndClose(item) }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            item.icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.title,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (item.subtitle.isNotEmpty()) {
                                Text(
                                    item.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }

            HorizontalDivider()
            Text(
                text = if (isLink) PaletteRanker.LINK_TIP else PaletteRanker.TIP,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
            )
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
        SearchEntry(a, "Play or pause", icon = Icons.Default.PlayArrow, words = "resume stop", run = actions.onTogglePlayPause),
        SearchEntry(a, "Next song", icon = Icons.Default.SkipNext, words = "skip", run = actions.onNext),
        SearchEntry(a, "Previous song", icon = Icons.Default.SkipPrevious, words = "back", run = actions.onPrevious),
        SearchEntry(
            a,
            if (shuffleEnabled) "Shuffle off" else "Shuffle on",
            subtitle = if (shuffleEnabled) "Shuffle is on" else "Shuffle is off",
            icon = Icons.Default.Shuffle,
            words = "shuffle random",
            run = actions.onToggleShuffle
        ),
        SearchEntry(a, "Repeat", "All, then one, then off", Icons.Default.Repeat, "loop", actions.onCycleRepeat),
        SearchEntry(a, "A-B loop", "A here, then B here and round, then off", Icons.Default.Repeat, "ab repeat section", actions.onCycleAbLoop),
        SearchEntry(a, "Library tools", "Change many songs at once", Icons.Default.AutoFixHigh, "bulk edit tags covers lyrics", actions.onOpenTools),
        SearchEntry(a, "Find duplicates", "Matched by how the songs sound", Icons.Default.FilterNone, "doubles copies", actions.onFindDuplicates),
        SearchEntry(
            a,
            if (isDark) "Switch to light theme" else "Switch to dark theme",
            subtitle = "Theme mode",
            icon = if (isDark) Icons.Default.LightMode else Icons.Default.DarkMode,
            words = "theme mode dark light night day colours",
            run = actions.onToggleDarkLight
        )
    )
    listOf(15, 30, 45, 60, 90).forEach { minutes ->
        list += SearchEntry(a, "Sleep in $minutes minutes", "Then pause", Icons.Default.Bedtime, "sleep timer") {
            actions.onSleepMinutes(minutes)
        }
    }
    list += SearchEntry(a, "Sleep when this song ends", icon = Icons.Default.Bedtime, words = "sleep timer stop after", run = actions.onSleepEndOfSong)
    list += SearchEntry(a, "Sleep timer off", icon = Icons.Default.Bedtime, words = "cancel sleep", run = actions.onCancelSleep)
    AutoPlaylist.entries.forEach { kind ->
        list += SearchEntry(a, "Play ${kind.label}", kind.note, Icons.AutoMirrored.Filled.PlaylistPlay, "made for you") {
            actions.onPlayAuto(kind)
        }
    }

    val p = PaletteSection.PAGES
    list += SearchEntry(p, "Library", "Page", Icons.Default.LibraryMusic, "go to songs", actions.onOpenLibrary)
    list += SearchEntry(p, "Playlists", "Page", Icons.AutoMirrored.Filled.QueueMusic, "go to lists", actions.onOpenPlaylists)
    list += SearchEntry(p, "Moods", "Page", Icons.Default.Spa, "go to weather", actions.onOpenMoods)
    list += SearchEntry(p, "Identify", "Page", Icons.Default.Fingerprint, "go to shazam recognize", actions.onOpenIdentify)
    list += SearchEntry(p, "Discover", "Page", Icons.Default.Explore, "go to youtube browse", actions.onOpenDiscover)
    list += SearchEntry(p, "Stats", "Page", Icons.Default.BarChart, "go to listening", actions.onOpenStats)
    list += SearchEntry(p, "Download", "Page", Icons.Default.Download, "go to yt-dlp", actions.onOpenDownload)
    list += SearchEntry(p, "Settings", "Page", Icons.Default.Settings, "preferences options", actions.onOpenSettings)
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
        list += SearchEntry(PaletteSection.PLAYLISTS, pl.name, "Playlist · ${pl.trackCount} songs", Icons.AutoMirrored.Filled.QueueMusic) {
            actions.onOpenPlaylist(pl.id)
        }
    }
    smartPlaylists.forEach { smart ->
        list += SearchEntry(PaletteSection.PLAYLISTS, smart.name, "Smart list · plays it", Icons.AutoMirrored.Filled.PlaylistPlay) {
            actions.onPlaySmart(smart)
        }
    }
    albums.forEach { album ->
        list += SearchEntry(PaletteSection.ALBUMS, album.name, album.artist.ifEmpty { "Album" }, Icons.Default.Album) {
            actions.onOpenAlbum(album.key)
        }
    }
    artists.forEach { artist ->
        list += SearchEntry(PaletteSection.ARTISTS, artist.name, "Artist · ${artist.tracks.size} songs", Icons.Default.Person) {
            actions.onOpenArtist(artist.key)
        }
    }
    tracks.forEach { track ->
        val by = listOfNotNull(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" · ")
        list += SearchEntry(PaletteSection.SONGS, track.title, by, Icons.Default.MusicNote) {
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
            LinkAction.DOWNLOAD -> SearchEntry(l, "Download it", where, Icons.Default.Download) {
                actions.onDownloadUrl(if (PaletteLinkClassifier.isVideoInList(url)) PaletteLinkClassifier.singleVideo(url) else url)
            }
            LinkAction.DOWNLOAD_PLAYLIST -> SearchEntry(
                l,
                "Download the whole playlist",
                "Every song in the list it was played from",
                Icons.Default.Download
            ) {
                actions.onDownloadPlaylistUrl(PaletteLinkClassifier.wholeList(url))
            }
            LinkAction.MAKE_PLAYLIST -> SearchEntry(
                l,
                "Make a playlist from it",
                "Matched against your library",
                Icons.AutoMirrored.Filled.QueueMusic
            ) {
                actions.onImportPlaylistUrl(url)
            }
            LinkAction.IDENTIFY -> SearchEntry(
                l,
                "Identify the song in it",
                "Listens to it, then throws it away",
                Icons.Default.Fingerprint
            ) {
                actions.onIdentifyUrl(url)
            }
        }
    }
}

private fun buildElsewhereEntries(text: String, actions: SearchEverythingActions): List<SearchEntry> {
    val s = PaletteSection.SEARCH
    return listOf(
        SearchEntry(s, "Search the library for \u201C$text\u201D", icon = Icons.Default.LibraryMusic) {
            actions.onFilterLibrary(text)
        },
        SearchEntry(s, "Identify \u201C$text\u201D", "Seven music catalogues", Icons.Default.Fingerprint) {
            actions.onIdentifyText(text)
        },
        SearchEntry(s, "Search YouTube for \u201C$text\u201D", icon = Icons.Default.SmartDisplay) {
            actions.onSearchYouTube(text)
        }
    )
}
