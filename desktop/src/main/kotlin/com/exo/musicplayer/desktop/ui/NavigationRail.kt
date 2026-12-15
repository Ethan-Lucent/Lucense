package com.exo.musicplayer.desktop.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.onClick
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.material.icons.filled.Person
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.desktop.data.DesktopController
import com.exo.musicplayer.desktop.data.DownloadEntry
import com.exo.musicplayer.desktop.data.StoredPlaylist
import com.exo.musicplayer.desktop.data.bulkChipText

/**
 * One run of sidebar pages. [label] is the tiny heading over it (null for the
 * main pages, and never shown in the narrow icon-only rail); a [foldable] group
 * can be tucked away behind its heading.
 */
internal class RailGroup(val label: String?, val pages: List<Destination>, val foldable: Boolean = false)

/**
 * The sidebar's pages in groups, in order: what you play, where you find new
 * music, and the rarely-needed pages tucked under More. Settings sits apart
 * at the bottom. Every page is still one click (or Ctrl+K) away.
 */
/**
 * Primary left-sidebar items: Home, Library, Discover, Downloads, Identify, Stats.
 * Albums, Artists, Playlists live in the Library hub tabs and "Your playlists" quick list;
 * Moods lives inside Stats.
 */
internal fun railGroups(): List<RailGroup> = listOf(
    RailGroup(
        null,
        listOf(
            Destination.HOME,
            Destination.LIBRARY,
            Destination.DISCOVER,
            Destination.DOWNLOAD,
            Destination.IDENTIFY,
            Destination.STATS
        )
    )
)

internal fun sidebarLabel(page: Destination): String =
    if (page == Destination.DOWNLOAD) "Downloads" else page.label

@Composable
internal fun NavigationRail(
    controller: DesktopController,
    compact: Boolean,
    current: Destination?,
    settingsOpen: Boolean,
    likedOnlyActive: Boolean = false,
    onSelect: (Destination) -> Unit,
    onOpenLiked: () -> Unit = {
        controller.favouritesOnly = true
        onSelect(Destination.LIBRARY)
    },
    onSettings: () -> Unit,
    onOpenPlaylist: (StoredPlaylist) -> Unit = { playlist ->
        controller.show(playlist)
        onSelect(Destination.PLAYLISTS)
    },
    onCreatePlaylist: () -> Unit = {
        controller.show(null)
        onSelect(Destination.PLAYLISTS)
    },
    /** Whether the Bulk tools dialog is showing (it shows the progress itself, so no chip). */
    bulkOpen: Boolean = false,
    onOpenBulk: () -> Unit = {}
) {
    // How tightly to set the rail, from its own height: a short window tightens the
    // spacing so every page and Settings still fit, and only then does it scroll.
    val density = LocalDensity.current
    var fit by remember { mutableStateOf(RailFit.ROOMY) }
    Box(
        Modifier
            .width(if (compact) 60.dp else 212.dp)
            .fillMaxHeight()
            .onSizeChanged { fit = railFit(with(density) { it.height.toDp() }, compact) }
            .then(
                if (Glass.on) {
                    Modifier.glassPane(LocalGlass.current, RoundedCornerShape(Glass.PANE), Palette.Sidebar, 0.4f)
                } else {
                    Modifier.background(Palette.Sidebar.copy(alpha = if (controller.wallpaper != null) 0.6f else 1f))
                }
            )
    ) {
        Backdrop(
            style = controller.effectiveBackdrop,
            color = if (controller.isChristmasVisualActive && controller.effectiveBackdrop == BackdropStyle.SNOW) {
                Color(0xFFEAF4FF)
            } else {
                Palette.Stars
            },
            spectrum = controller.engine.spectrum,
            graph = controller.songGraph,
            beat = controller.engine.beat,
            reactiveMode = controller.reactiveMode,
            reactiveIntensity = controller.reactiveIntensity,
            modifier = Modifier.matchParentSize(),
            count = 40,
            centerpiece = false
        )
        RailColumn(
            compact = compact,
            fit = fit,
            current = current,
            settingsOpen = settingsOpen,
            moreOpen = controller.railMoreOpen,
            onMoreOpen = { controller.railMoreOpen = it },
            downloads = controller.downloads,
            shineDownloads = controller.unseenFinishedDownloads > 0,
            onSearch = { controller.openPalette() },
            onSelect = onSelect,
            onSettings = onSettings,
            bulk = { RailBulk(controller, compact, bulkOpen, onOpenBulk) },
            userName = controller.userDisplayName,
            userAvatar = controller.userAvatar,
            likedCount = controller.favourites.size,
            likedOnlyActive = likedOnlyActive,
            playlists = controller.playlists,
            onOpenLiked = onOpenLiked,
            onOpenPlaylist = onOpenPlaylist,
            onCreatePlaylist = onCreatePlaylist
        )
    }
}

/**
 * The rail's contents, with nothing from the controller in it so it can be set
 * up with made-up state and looked at. The pages scroll on their own so a short
 * window never pushes Settings off the bottom; [RailScroll] says so when they do.
 */
@Composable
internal fun RailColumn(
    compact: Boolean,
    fit: RailFit,
    current: Destination?,
    settingsOpen: Boolean,
    moreOpen: Boolean,
    onMoreOpen: (Boolean) -> Unit,
    downloads: List<DownloadEntry>,
    shineDownloads: Boolean,
    onSearch: () -> Unit,
    onSelect: (Destination) -> Unit,
    onSettings: () -> Unit,
    bulk: @Composable () -> Unit = {},
    /** Off only to picture the rail as it was, before it had a cue. */
    scrollCue: Boolean = true,
    showSearch: Boolean = false,
    userName: String = "",
    userAvatar: ImageBitmap? = null,
    likedCount: Int = 0,
    likedOnlyActive: Boolean = false,
    playlists: List<StoredPlaylist> = emptyList(),
    onOpenLiked: () -> Unit = {},
    onOpenPlaylist: (StoredPlaylist) -> Unit = {},
    onCreatePlaylist: () -> Unit = {}
) {
    Column(Modifier.fillMaxSize().padding(top = fit.top, bottom = fit.bottom)) {
        Row(
            Modifier.padding(horizontal = if (compact) 25.dp else 18.dp, vertical = fit.titleGap).height(fit.titleHeight),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(Palette.Accent))
            if (!compact) {
                Spacer(Modifier.width(10.dp))
                Text(
                    "Lucense",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Palette.Text
                )
            }
        }

        Spacer(Modifier.height(fit.afterTitle))
        if (showSearch) {
            RailSearch(compact, fit, onSearch)
            Spacer(Modifier.height(fit.afterSearch))
        }
        RailScroll(rememberScrollState(), Modifier.weight(1f), cue = scrollCue) {
            railGroups().forEach { group ->
                group.pages.forEach { entry ->
                    val selected = when (entry) {
                        Destination.LIBRARY -> current != null && current in LIBRARY_HUB_TABS &&
                            !(current == Destination.LIBRARY && likedOnlyActive)
                        Destination.STATS -> current != null && current in STATS_HUB_TABS
                        else -> entry == current
                    }
                    val label = sidebarLabel(entry)
                    if (entry == Destination.DOWNLOAD) {
                        RailItem(
                            label = label,
                            icon = entry.icon,
                            selected = selected,
                            badge = downloads.count { !it.done },
                            shine = shineDownloads,
                            compact = compact,
                            pad = fit.item,
                            note = railNote(entry)
                        ) { onSelect(entry) }
                        if (!compact) RailDownloads(downloads) { onSelect(Destination.DOWNLOAD) }
                    } else {
                        RailItem(
                            label = label,
                            icon = entry.icon,
                            selected = selected,
                            compact = compact,
                            pad = fit.item,
                            note = railNote(entry)
                        ) { onSelect(entry) }
                    }
                }
            }

            if (!compact) {
                RailDivider(fit)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 12.dp, top = 2.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Your playlists",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Palette.TextFaint,
                        modifier = Modifier.weight(1f)
                    )
                    Noted("New playlist", Notes.PL_NEW, iconOnly = true) {
                        Box(
                            Modifier
                                .size(24.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(role = Role.Button, onClick = onCreatePlaylist),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Add, "New playlist", Modifier.size(14.dp), tint = Palette.TextDim)
                        }
                    }
                }
                RailQuickPlaylistRow(
                    title = "Liked songs",
                    subtitle = if (likedCount > 0) "$likedCount song${if (likedCount == 1) "" else "s"}" else null,
                    liked = true,
                    selected = current == Destination.LIBRARY && likedOnlyActive,
                    onClick = onOpenLiked
                )
                playlists.forEach { playlist ->
                    RailQuickPlaylistRow(
                        title = playlist.name,
                        subtitle = "${playlist.size} song${if (playlist.size == 1) "" else "s"}",
                        liked = false,
                        onClick = { onOpenPlaylist(playlist) }
                    )
                }
            }
        }
        bulk()
        RailDivider(fit)
        RailSettingsFooter(
            userName = userName,
            userAvatar = userAvatar,
            selected = settingsOpen,
            compact = compact,
            pad = fit.item,
            onClick = onSettings
        )
    }
}

/**
 * How tightly the rail is set: the spacing that can give when the window is
 * short. [ROOMY] is the rail as it has always looked; the others only trim
 * the gaps (never the icons or the text), so nothing about a normal window changes.
 */
internal enum class RailFit(
    val top: Dp, val titleGap: Dp, val titleHeight: Dp, val afterTitle: Dp, val afterSearch: Dp,
    val item: Dp, val search: Dp, val divider: Dp, val bottom: Dp
) {
    ROOMY(14.dp, 8.dp, 28.dp, 10.dp, 8.dp, 9.dp, 7.dp, 6.dp, 10.dp),
    DENSE(8.dp, 4.dp, 26.dp, 4.dp, 4.dp, 6.dp, 5.dp, 3.dp, 6.dp),
    TIGHT(4.dp, 2.dp, 24.dp, 2.dp, 2.dp, 4.dp, 3.dp, 2.dp, 4.dp)
}

/**
 * Which [RailFit] a rail [height] gets. The limits are the heights at which each
 * setting's pages plus Settings just fit (see UiPolishTest); a window shorter than
 * the tightest one scrolls, with the cue.
 */
internal fun railFit(height: Dp, compact: Boolean): RailFit {
    val roomy = if (compact) RAIL_ROOMY_COMPACT else RAIL_ROOMY_WIDE
    val dense = if (compact) RAIL_DENSE_COMPACT else RAIL_DENSE_WIDE
    return when {
        height >= roomy -> RailFit.ROOMY
        height >= dense -> RailFit.DENSE
        else -> RailFit.TIGHT
    }
}

// The heights each setting needs with every page showing (measured in UiPolishTest: 555 / 445
// compact, 580 / 470 wide with More open), plus a little room for a download or two.
private val RAIL_ROOMY_COMPACT = 560.dp
private val RAIL_DENSE_COMPACT = 455.dp
private val RAIL_ROOMY_WIDE = 590.dp
private val RAIL_DENSE_WIDE = 480.dp

/** Where the scroll thumb sits and how long it is, both as fractions of the track (0..1). */
internal class RailThumb(val offset: Float, val size: Float)

/**
 * The thumb for a list scrolled to [value] of at most [max] in a viewport of
 * [viewport] pixels: its length is the share of the content that is showing (never
 * under [minSize], so it stays something to see), and it travels the rest of the
 * track as the list does. Null when nothing scrolls.
 */
internal fun railThumb(value: Int, max: Int, viewport: Int, minSize: Float = 0.12f): RailThumb? {
    if (max <= 0 || viewport <= 0) return null
    val size = (viewport.toFloat() / (viewport + max)).coerceIn(minSize, 1f)
    val offset = (value.toFloat() / max).coerceIn(0f, 1f) * (1f - size)
    return RailThumb(offset, size)
}

private val RAIL_FADE = 24.dp

/**
 * The rail's scrolling area, with the signs that it scrolls: the pages fade out
 * at an edge that has more behind it (so a half-hidden icon reads as "more this way"),
 * and a slim thumb sits on the right edge - faint whenever the list overflows,
 * clearer while it is being scrolled or hovered. The mouse wheel scrolls it (the
 * plain vertical scroll takes it) over any part of the rail.
 */
@Composable
internal fun RailScroll(
    state: ScrollState,
    modifier: Modifier = Modifier,
    cue: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    // Lit for a moment after the list moves, then back to faint.
    var recent by remember { mutableStateOf(false) }
    LaunchedEffect(state.value) {
        recent = true
        delay(900)
        recent = false
    }
    val up by animateFloatAsState(if (cue && state.canScrollBackward) 1f else 0f, tween(160), label = "rail-fade-up")
    val down by animateFloatAsState(if (cue && state.canScrollForward) 1f else 0f, tween(160), label = "rail-fade-down")
    val lit by animateFloatAsState(if (hovered || recent || state.isScrollInProgress) 1f else 0f, tween(200), label = "rail-thumb")
    var viewport by remember { mutableStateOf(0) }
    val faint = Palette.TextFaint
    val accent = Palette.Accent

    Box(modifier.hoverable(hover).onSizeChanged { viewport = it.height }.testTag("rail-scroll")) {
        Column(
            Modifier
                .fillMaxSize()
                // Fades the pages themselves to nothing at the edge, so it works on a
                // plain, wallpaper or glass sidebar alike (a painted-on gradient would not).
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    if (up > 0f || down > 0f) {
                        val edge = (RAIL_FADE.toPx() / size.height).coerceAtMost(0.5f)
                        drawRect(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 1f - up),
                                edge to Color.Black,
                                1f - edge to Color.Black,
                                1f to Color.Black.copy(alpha = 1f - down)
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
                }
                .verticalScroll(state),
            content = content
        )
        val thumb = if (cue) railThumb(state.value, state.maxValue, viewport) else null
        if (thumb != null) {
            Canvas(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp).testTag("rail-thumb")) {
                val inset = 4.dp.toPx()
                val track = size.height - inset * 2
                val width = 3.dp.toPx()
                drawRoundRect(
                    color = lerp(faint, accent, lit).copy(alpha = 0.35f + 0.45f * lit),
                    topLeft = Offset(size.width - width - 1.dp.toPx(), inset + thumb.offset * track),
                    size = Size(width, thumb.size * track),
                    cornerRadius = CornerRadius(width / 2)
                )
            }
        }
    }
}

/**
 * The bulk run's status, for when its dialog is closed: the run keeps going
 * without it, and this is how it stays visible and stoppable.
 *
 * Shows "Lyrics 120 / 400" with a thin bar and a stop button while it runs;
 * clicking opens the Bulk tools dialog. When the run ends with the dialog
 * closed it keeps the result for ten seconds, or until clicked or dismissed.
 */
@Composable
private fun RailBulk(controller: DesktopController, compact: Boolean, dialogOpen: Boolean, onOpen: () -> Unit) {
    val job = controller.bulk
    val dialogNow by rememberUpdatedState(dialogOpen)
    var finished by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(job.running) {
        if (job.running) {
            finished = null
        } else if (job.finishedNote != null && !dialogNow) {
            finished = bulkChipText(job)
            delay(10_000)
            finished = null
        }
    }
    if (dialogOpen || !(job.running || finished != null)) return
    val text = if (job.running) bulkChipText(job) else finished.orEmpty()
    val open = { finished = null; onOpen() }

    if (compact) {
        // No room for words: a small ring, the same text in its tooltip.
        Noted(text, "Click to open Bulk tools", iconOnly = true) {
            Box(
                Modifier.fillMaxWidth().padding(vertical = 6.dp).clickable(onClick = open),
                contentAlignment = Alignment.Center
            ) {
                if (job.running) {
                    CircularProgressIndicator(
                        progress = { job.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.size(18.dp),
                        color = Palette.Accent,
                        strokeWidth = 2.dp,
                        trackColor = Palette.Line
                    )
                } else {
                    Icon(Icons.Default.Check, text, Modifier.size(16.dp), tint = Palette.Accent)
                }
            }
        }
        return
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Palette.Well)
            .clickable(onClick = open)
            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text,
                style = MaterialTheme.typography.labelMedium,
                color = if (job.running) Palette.TextDim else Palette.Accent,
                maxLines = if (job.running) 1 else 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Noted("Stop".takeIf { job.running } ?: "Dismiss", null, iconOnly = true) {
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .clickable { if (job.running) controller.cancelBulk() else finished = null },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.Close, if (job.running) "Stop" else "Dismiss", Modifier.size(14.dp), tint = Palette.TextFaint) }
            }
        }
        if (job.running) {
            Spacer(Modifier.height(5.dp))
            ThinProgress(job.progress, Modifier.padding(end = 6.dp))
        }
    }
}

/** A thin line between groups of pages. */
@Composable
private fun RailDivider(fit: RailFit) {
    Box(Modifier.padding(horizontal = 16.dp, vertical = fit.divider).fillMaxWidth().height(1.dp).background(Palette.Line))
}

/** The tiny heading over a group of pages. */
@Composable
private fun RailLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = Palette.TextFaint,
        modifier = Modifier.padding(start = 20.dp, top = 2.dp, bottom = 2.dp)
    )
}

/** A heading that folds its group away, with a small arrow that turns when open. */
@Composable
private fun RailFold(text: String, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 10.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.ChevronRight, if (open) "Fold $text" else "Unfold $text",
            Modifier.size(14.dp).rotate(if (open) 90f else 0f),
            tint = Palette.TextFaint
        )
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = Palette.TextFaint)
    }
}

/** The line the hover note gives for each page in the sidebar (Settings has its own, [Notes.RAIL_SETTINGS]). */
internal fun railNote(page: Destination): String = when (page) {
    Destination.HOME -> Notes.RAIL_HOME
    Destination.LIBRARY -> Notes.RAIL_LIBRARY
    Destination.ALBUMS -> Notes.RAIL_ALBUMS
    Destination.ARTISTS -> Notes.RAIL_ARTISTS
    Destination.PLAYLISTS -> Notes.RAIL_PLAYLISTS
    Destination.DISCOVER -> Notes.RAIL_DISCOVER
    Destination.IDENTIFY -> Notes.RAIL_IDENTIFY
    Destination.DOWNLOAD -> Notes.RAIL_DOWNLOAD
    Destination.MOODS -> Notes.RAIL_MOODS
    Destination.STATS -> Notes.RAIL_STATS
}

@Composable
private fun RailItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    /** A count at the top right; for the Download item, how many are running. */
    badge: Int = 0,
    /** A band of light sweeping across, while there is something new to look at. */
    shine: Boolean = false,
    /** Just the icon, centred, its name in a tooltip: the sidebar of a narrow window. */
    compact: Boolean = false,
    /** The row's own vertical padding, which [RailFit] trims in a short window. */
    pad: Dp = 9.dp,
    /** A line on what the page is for, in the hover note; see [Noted]. */
    note: String? = null,
    onClick: () -> Unit
) = Noted(if (compact) label else null, note, iconOnly = compact) {
    RailRow(label, icon, selected, badge, shine, compact, pad, onClick)
}

@Composable
private fun RailRow(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badge: Int,
    shine: Boolean,
    compact: Boolean,
    pad: Dp,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val background by animateColorAsState(
        when {
            selected -> Palette.Selected
            hovered -> Palette.Hover
            else -> Color.Transparent
        },
        Motion.quick(),
        label = "rail-row-bg"
    )
    // Only animated while shining, so an idle rail costs no frames. The sweep is
    // read inside the draw call, which repaints the item without recomposing it.
    val sweep = if (shine) {
        rememberInfiniteTransition(label = "rail-shine").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing)),
            label = "sweep"
        )
    } else {
        null
    }
    val shape = RoundedCornerShape(9.dp)
    val accent = Palette.Accent
    val iconTint by animateColorAsState(
        if (selected || shine) accent else if (hovered) Palette.Text else Palette.TextDim,
        Motion.quick(),
        label = "rail-icon-tint"
    )

    Box(
        Modifier
            .padding(horizontal = 10.dp, vertical = 1.dp)
            .fillMaxWidth()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(background)
                .then(
                    when {
                        shine -> Modifier.border(1.dp, accent.copy(alpha = 0.65f), shape)
                        selected -> Modifier.border(1.dp, accent.copy(alpha = 0.24f), shape)
                        else -> Modifier
                    }
                )
                .drawWithContent {
                    drawContent()
                    if (selected) {
                        val barW = 2.5.dp.toPx()
                        val barH = minOf(size.height * 0.48f, 15.dp.toPx())
                        drawRoundRect(
                            color = accent,
                            topLeft = Offset(2.dp.toPx(), (size.height - barH) * 0.5f),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(barW * 0.5f)
                        )
                    }
                    val progress = sweep?.value ?: return@drawWithContent
                    val band = size.width * 0.45f
                    val x = -band + (size.width + band) * progress
                    drawRect(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                accent.copy(alpha = 0.30f),
                                Color.Transparent
                            ),
                            startX = x,
                            endX = x + band
                        )
                    )
                }
                .hoverable(interaction)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = pad),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (compact) {
                Spacer(Modifier.weight(1f))
                Icon(
                    icon,
                    contentDescription = label,
                    tint = iconTint,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.weight(1f))
            } else {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(11.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    color = when {
                        selected -> Palette.SelectedText
                        hovered -> Palette.Text
                        else -> Palette.TextDim
                    }
                )
            }
        }
        if (badge > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 3.dp, end = 6.dp)
                    .clip(CircleShape)
                    .background(Palette.Accent)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    badge.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Palette.OnAccent
                )
            }
        }
    }
}

/**
 * The latest few downloads, under the Download item.
 *
 * A glance rather than the list: newest first, four at most, each one a click
 * away from the full Download page.
 */
@Composable
private fun RailDownloads(downloads: List<DownloadEntry>, onOpen: () -> Unit) {
    if (downloads.isEmpty()) return
    val recent = downloads.asReversed().take(4)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 26.dp, end = 12.dp, top = 2.dp, bottom = 6.dp)
    ) {
        recent.forEach { entry ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(5.dp))
                    .clickable(onClick = onOpen)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(12.dp), contentAlignment = Alignment.Center) {
                    when {
                        entry.failed -> Icon(
                            Icons.Default.ErrorOutline, "Failed",
                            Modifier.size(12.dp), tint = Palette.TextFaint
                        )
                        entry.done -> Icon(
                            Icons.Default.Check, "Done",
                            Modifier.size(12.dp), tint = Palette.Accent
                        )
                        else -> CircularProgressIndicator(
                            Modifier.size(10.dp),
                            color = Palette.Accent,
                            strokeWidth = 1.5.dp,
                            trackColor = Palette.Line
                        )
                    }
                }
                Spacer(Modifier.width(7.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.display,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (entry.done) Palette.TextFaint else Palette.TextDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!entry.done) {
                        Spacer(Modifier.height(3.dp))
                        LinearProgressIndicator(
                            progress = { entry.percent.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(2.dp),
                            color = Palette.Accent,
                            trackColor = Palette.Line
                        )
                    }
                }
            }
        }
        if (downloads.size > recent.size) {
            Text(
                "+${downloads.size - recent.size} more",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextFaint,
                modifier = Modifier.padding(start = 25.dp, top = 2.dp)
            )
        }
    }
}

/**
 * Ctrl+K for the mouse: shaped like a search box, and opens the palette. In a
 * narrow window just its icon, with the key in its tooltip like the others.
 */
@Composable
private fun RailSearch(compact: Boolean, fit: RailFit, onClick: () -> Unit) {
    if (compact) {
        RailItem("Search everything  Ctrl+K", Icons.Default.Search, selected = false, compact = true, pad = fit.item, onClick = onClick)
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(if (Glass.on) 12.dp else 7.dp)
    Row(
        Modifier
            .padding(horizontal = 10.dp)
            .fillMaxWidth()
            .then(
                if (Glass.on) {
                    Modifier.glassChip(shape, fill = if (hovered) 0.1f else 0.05f)
                } else {
                    Modifier.clip(shape).background(if (hovered) Palette.Hover else Palette.Content).border(1.dp, Palette.Line, shape)
                }
            )
            .hoverable(interaction)
            .clickable(onClick = onClick)
            // The hint gets the same clear margin from the border as the icon (a little more: its
            // letters are spaced out), and the words give way to it, not the other way round.
            // The vertical gap follows the window's height (see RailFit).
            .padding(start = 10.dp, end = 12.dp, top = fit.search, bottom = fit.search),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Search, null, Modifier.size(15.dp), tint = Palette.TextFaint)
        Spacer(Modifier.width(8.dp))
        Text(
            "Search everything",
            style = MaterialTheme.typography.bodySmall,
            color = Palette.TextDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "Ctrl+K",
            style = MaterialTheme.typography.labelSmall,
            color = Palette.TextFaint,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
internal fun UserAvatar(
    bitmap: ImageBitmap?,
    name: String,
    size: Dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Palette.AccentSoft)
            .border(1.dp, Palette.Accent.copy(alpha = 0.42f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = name.ifBlank { "Profile photo" },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val initial = name.trim().firstOrNull()?.uppercaseChar()
            if (initial != null) {
                Text(
                    initial.toString(),
                    style = if (size >= 40.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Palette.Accent
                )
            } else {
                Icon(
                    Icons.Default.Person,
                    contentDescription = null,
                    modifier = Modifier.size((size.value * 0.52f).dp),
                    tint = Palette.Accent
                )
            }
        }
    }
}

@Composable
private fun RailQuickPlaylistRow(
    title: String,
    subtitle: String?,
    liked: Boolean,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .padding(horizontal = 10.dp, vertical = 1.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(
                when {
                    selected -> Palette.Selected
                    hovered -> Palette.Hover
                    else -> Color.Transparent
                }
            )
            .then(if (selected) Modifier.border(1.dp, Palette.SelectedBorder, shape) else Modifier)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (liked) {
            Box(
                Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (selected) Palette.Accent else Palette.AccentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Favorite,
                    null,
                    Modifier.size(13.dp),
                    tint = if (selected) Palette.OnAccent else Palette.Accent
                )
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                color = if (selected) Palette.SelectedText else if (hovered) Palette.Text else Palette.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RailSettingsFooter(
    userName: String,
    userAvatar: ImageBitmap?,
    selected: Boolean,
    compact: Boolean,
    pad: Dp,
    onClick: () -> Unit
) {
    val clean = userName.trim()
    if (compact) {
        RailItem("Settings", Icons.Default.Settings, selected, compact = true, pad = pad, note = Notes.RAIL_SETTINGS, onClick = onClick)
        return
    }
    val gearInteraction = remember { MutableInteractionSource() }
    val gearHovered by gearInteraction.collectIsHoveredAsState()
    val gearShape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .padding(horizontal = 12.dp, vertical = (pad - 1.dp).coerceAtLeast(3.dp))
            .fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        UserAvatar(bitmap = userAvatar, name = clean, size = 28.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            clean.ifEmpty { "Profile" },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = Palette.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(6.dp))
        Noted("Settings", Notes.RAIL_SETTINGS) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(gearShape)
                    .background(
                        when {
                            selected -> Palette.Selected
                            gearHovered -> Palette.Hover
                            else -> Color.Transparent
                        }
                    )
                    .then(if (selected) Modifier.border(1.dp, Palette.SelectedBorder, gearShape) else Modifier)
                    .hoverable(gearInteraction)
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Settings,
                    contentDescription = "Settings",
                    modifier = Modifier.size(18.dp),
                    tint = if (selected) Palette.SelectedText else if (gearHovered) Palette.Text else Palette.TextDim
                )
            }
        }
    }
}
