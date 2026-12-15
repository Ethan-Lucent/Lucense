package com.exo.musicplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.onClick
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.desktop.data.CollectionKind
import com.exo.musicplayer.desktop.data.DesktopController
import com.exo.musicplayer.desktop.data.SortMode
import kotlinx.coroutines.delay

@Composable
internal fun ContentHeader(
    controller: DesktopController,
    title: String,
    destination: Destination,
    showSettings: Boolean,
    shownCount: Int,
    onAddFolder: () -> Unit,
    onBulk: () -> Unit,
    onDuplicates: () -> Unit,
    onSelectDestination: (Destination) -> Unit = {},
    onToggleFavourites: () -> Unit = { controller.favouritesOnly = !controller.favouritesOnly }
) {
    val subtitle = when {
        showSettings -> "Folders, downloads and weather"
        controller.scanning -> "Scanning — ${controller.scanned} files"
        destination == Destination.LIBRARY && controller.tracks.isEmpty() ->
            "No folders added yet"
        destination == Destination.LIBRARY && controller.query.isNotBlank() ->
            "$shownCount of ${controller.tracks.size} tracks"
        destination == Destination.LIBRARY ->
            "${controller.tracks.size} tracks · ${controller.folders.size} folders"
        destination == Destination.DISCOVER -> "Genres to wander, artists to follow, and what's new"
        destination == Destination.IDENTIFY -> "Seven catalogues, plus fingerprinting"
        destination == Destination.DOWNLOAD -> "YouTube, SoundCloud, Bandcamp, Spotify"
        destination == Destination.MOODS -> "Songs that match the weather"
        destination == Destination.ALBUMS || destination == Destination.ARTISTS ->
            controller.mergeNote
                ?: if (controller.merging) {
                    "Merging…"
                } else {
                    "Ctrl+click to pick several, then merge them"
                }
        else -> "${controller.tracks.size} tracks"
    }
    // A page narrower than this has its header's buttons as icons.
    val narrowHeader = LocalPaneWidth.current < 860.dp

    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Palette.Text,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if ((destination == Destination.ALBUMS || destination == Destination.ARTISTS) && !showSettings) {
                val kind = if (destination == Destination.ALBUMS) CollectionKind.ALBUMS else CollectionKind.ARTISTS
                TextInput(
                    value = controller.collectionQuery(kind),
                    onValueChange = { controller.searchCollection(kind, it) },
                    placeholder = if (kind == CollectionKind.ALBUMS) "Search albums" else "Search artists",
                    search = true,
                    leading = Icons.Default.Search,
                    modifier = Modifier.width(if (narrowHeader) 170.dp else 240.dp)
                )
            }

            if (destination == Destination.LIBRARY && !showSettings) {
                TextInput(
                    value = controller.query,
                    onValueChange = { controller.query = it },
                    placeholder = if (narrowHeader) "Search" else "Search · artist: album: fav:",
                    search = true,
                    leading = Icons.Default.Search,
                    modifier = Modifier.width(if (narrowHeader) 170.dp else 240.dp)
                )
                Spacer(Modifier.width(10.dp))
                IconButton(onClick = { controller.jumpToNowPlaying() }) {
                    Icon(
                        Icons.Default.MyLocation, "Jump to the song playing",
                        tint = Palette.TextDim, modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = { controller.rescan() }) {
                    Icon(
                        Icons.Default.Refresh, "Rescan",
                        tint = Palette.TextDim, modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onAddFolder) {
                    Icon(
                        Icons.Default.CreateNewFolder, "Add folder",
                        tint = Palette.TextDim, modifier = Modifier.size(18.dp)
                    )
                }
                // Once the library has folders, the music folder is a thing for
                // Settings; until then it is the way in, so it stays.
                if (controller.folders.isEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    if (narrowHeader) {
                        IconGhostButton("Music folder", Icons.Default.FolderOpen) { controller.openMusicFolder() }
                    } else {
                        GhostButton("Music folder", icon = Icons.Default.FolderOpen) {
                            controller.openMusicFolder()
                        }
                    }
                }
            }
        }

        // Kept after a pause rather than on every keystroke, so the list
        // holds searches and not the first three letters of one.
        LaunchedEffect(controller.query) {
            val text = controller.query
            if (text.isNotBlank()) {
                delay(1_200)
                controller.rememberSearch(text)
            }
        }

        if (!showSettings && destination in LIBRARY_HUB_TABS) {
            Box(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 12.dp)) {
                SegmentedRow(
                    options = LIBRARY_HUB_TABS,
                    selected = destination,
                    label = ::libraryTabLabel,
                    onSelect = onSelectDestination,
                    scrollWhenTight = true
                )
            }
        }

        if (!showSettings && destination in STATS_HUB_TABS) {
            Box(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 12.dp)) {
                SegmentedRow(
                    options = STATS_HUB_TABS,
                    selected = destination,
                    label = ::statsTabLabel,
                    onSelect = onSelectDestination,
                    scrollWhenTight = true
                )
            }
        }

        if (destination == Destination.LIBRARY && !showSettings &&
            controller.query.isBlank() && controller.searchHistory.isNotEmpty()
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, bottom = 10.dp)
                    .fadingHorizontalScroll(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Searched before",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextFaint
                )
                Spacer(Modifier.width(8.dp))
                controller.searchHistory.forEach { past ->
                    GhostButton(past) { controller.query = past }
                    Spacer(Modifier.width(6.dp))
                }
                GhostButton("Forget") { controller.forgetSearches() }
            }
        }

        if (destination == Destination.LIBRARY && !showSettings && controller.tracks.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Seven sort options, a filter and two buttons do not fit
                // across the content pane once a side panel is open, and a Row
                // resolves that by crushing its children - which turned "Bulk
                // tools" into one letter per line. The sort chips scroll
                // instead, and the buttons sit outside the weighted region so
                // they keep their intrinsic width whatever else happens.
                Row(
                    Modifier.weight(1f).fadingHorizontalScroll(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Sort by:",
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.TextFaint
                    )
                    Spacer(Modifier.width(8.dp))
                    SegmentedRow(
                        options = SortMode.entries,
                        selected = controller.sort,
                        label = { it.label },
                        onSelect = { controller.sort = it }
                    )
                    Spacer(Modifier.width(10.dp))
                    FilterToggle(
                        label = "Favourites",
                        active = controller.favouritesOnly
                    ) { onToggleFavourites() }
                }
                // Outside the scrolling part, so a chip cut off by a narrow
                // window fades out short of the buttons instead of running
                // under the first of them.
                Spacer(Modifier.width(10.dp))

                // The tools for a whole library live under one button, so the
                // row is the sort, the filter and one more thing.
                MoreMenu(
                    label = "Tidy up",
                    items = tidyUpItems(
                        advanced = Advanced.on,
                        zipRunning = controller.archiveRunning,
                        onBulk = onBulk,
                        onDuplicates = onDuplicates,
                        onZip = { controller.zipLibrary() }
                    ),
                    iconOnly = narrowHeader
                )
            }
        }
    }
}

/**
 * What the library header's "Tidy up" button holds: bulk tools and the
 * duplicate finder always, and "Zip and ship" for those who asked for
 * advanced options - or while a zip is running, so a job under way is never
 * out of sight (the row is dimmed then, as the button was).
 */
internal fun tidyUpItems(
    advanced: Boolean,
    zipRunning: Boolean,
    onBulk: () -> Unit,
    onDuplicates: () -> Unit,
    onZip: () -> Unit
): List<MoreItem> = listOfNotNull(
    MoreItem("Bulk tools", Notes.BULK, onClick = onBulk),
    MoreItem("Find duplicates", Notes.DUPLICATES, onClick = onDuplicates),
    if (advanced || zipRunning) MoreItem("Zip and ship", Notes.ZIP_AND_SHIP, enabled = !zipRunning, onClick = onZip) else null
)

@Composable
private fun FilterToggle(label: String, active: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(7.dp)
    HitSlopBox(
        interactionSource = interaction,
        slopX = 3.dp,
        slopY = 3.dp,
        onClick = onClick
    ) {
        Row(
            Modifier
                .clip(shape)
                .background(
                    when {
                        active -> Palette.Accent
                        hovered -> Palette.Hover
                        else -> Palette.Well
                    }
                )
                .border(
                    width = 1.dp,
                    color = if (active) Palette.Accent else Palette.Line,
                    shape = shape
                )
                .heightIn(min = SEGMENT_ROW_HEIGHT)
                .padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (active) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                null,
                Modifier.size(13.dp),
                tint = if (active) Palette.OnAccent else Palette.TextDim
            )
            Spacer(Modifier.width(7.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (active) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal,
                color = if (active) Palette.OnAccent else Palette.TextDim
            )
            if (active) {
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(Palette.OnAccent.copy(alpha = 0.2f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        "ON",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = Palette.OnAccent
                    )
                }
            }
        }
    }
}
