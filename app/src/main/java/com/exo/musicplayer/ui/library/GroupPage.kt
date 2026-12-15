package com.exo.musicplayer.ui.library

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.exo.musicplayer.data.art.CoverColour
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.library.GroupKeys
import com.exo.musicplayer.ui.OpenGroupPage
import com.exo.musicplayer.ui.TrackGroup
import com.exo.musicplayer.ui.common.ArtworkLarge
import com.exo.musicplayer.ui.common.FastScrollThumb
import com.exo.musicplayer.ui.common.TrackRow
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefIconCircle
import com.exo.musicplayer.ui.theme.RefPrimaryButton
import com.exo.musicplayer.ui.theme.RefSecondaryButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val BAR_HEIGHT = 54.dp
private val NEUTRAL_BANNER = Color(0xFF282830)

private val bannerCache = object : LinkedHashMap<String, Color>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Color>?) = size > 200
}

@Composable
private fun rememberBannerColour(group: TrackGroup): Color {
    val artPath = group.cover?.artPath
    var colour by remember(artPath) { mutableStateOf(artPath?.let { bannerCache[it] }) }
    LaunchedEffect(artPath) {
        if (artPath == null) {
            colour = NEUTRAL_BANNER
            return@LaunchedEffect
        }
        bannerCache[artPath]?.let {
            colour = it
            return@LaunchedEffect
        }
        val computed = withContext(Dispatchers.Default) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(artPath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                val sample = (maxOf(bounds.outWidth, bounds.outHeight) / 96).coerceAtLeast(1)
                val bmp = BitmapFactory.decodeFile(artPath, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: return@runCatching null
                try {
                    val pixels = IntArray(bmp.width * bmp.height)
                    bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                    CoverColour.bannerFrom(pixels)?.let(::Color)
                } finally {
                    bmp.recycle()
                }
            }.getOrNull()
        } ?: NEUTRAL_BANNER
        bannerCache[artPath] = computed
        colour = computed
    }
    return colour ?: NEUTRAL_BANNER
}

/**
 * Album / Artist detail hero page matching the reference entity layout:
 * large centered artwork over ambient gradient, bold title, credits, Play & Shuffle
 * pill CTA row, optional albums carousel, and borderless track list.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupPage(
    page: OpenGroupPage,
    currentTrackId: Long?,
    isPlaying: Boolean,
    selectedIds: Set<Long>,
    onBack: () -> Unit,
    onPlayFrom: (List<Track>, Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onShuffle: (List<Track>) -> Unit,
    onPlayNext: (List<Track>) -> Unit,
    onAddToQueue: (List<Track>) -> Unit,
    onAddToPlaylist: (List<Track>) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onToggleSelect: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalUiTokens.current
    val group = page.group
    val isAlbum = page.isAlbum
    val songs = group.tracks
    val selecting = selectedIds.isNotEmpty()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val banner by animateColorAsState(rememberBannerColour(group), tween(400), label = "groupBanner")

    val playingIndex = remember(songs, currentTrackId) {
        songs.indexOfFirst { it.id == currentTrackId }
    }
    val headerItems = if (!isAlbum && page.albums.isNotEmpty()) 5 else 2
    val playingHere = playingIndex >= 0
    val onBigPlay = {
        if (playingHere) {
            onTogglePlayPause()
        } else if (songs.isNotEmpty()) {
            onPlayFrom(songs, 0)
        }
    }

    var heroHeight by remember { mutableIntStateOf(0) }
    val barPx = with(LocalDensity.current) { BAR_HEIGHT.roundToPx() }
    val barSolid by remember(barPx) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || (heroHeight > 0 && listState.firstVisibleItemScrollOffset > heroHeight - barPx)
        }
    }

    Box(modifier.fillMaxSize().background(tokens.canvas)) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            item(key = "hero") {
                val coverShape = if (isAlbum) RoundedCornerShape(14.dp) else CircleShape
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { heroHeight = it.height }
                        .background(
                            Brush.verticalGradient(
                                0f to banner.copy(alpha = if (tokens.isDark) 0.55f else 0.28f),
                                1f to tokens.canvas
                            )
                        )
                        .padding(start = 16.dp, end = 16.dp, top = BAR_HEIGHT + 8.dp, bottom = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ArtworkLarge(
                        track = group.cover,
                        shape = coverShape,
                        elevated = false,
                        modifier = Modifier
                            .widthIn(max = 240.dp)
                            .fillMaxWidth(0.64f)
                            .aspectRatio(1f)
                            .shadow(20.dp, coverShape, ambientColor = Color.Black.copy(alpha = 0.55f))
                    )
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = if (isAlbum) GroupKeys.releaseKind(group.name).uppercase() else "ARTIST",
                        color = tokens.textTertiary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = group.name,
                        color = tokens.textPrimary,
                        fontSize = 24.sp,
                        lineHeight = 29.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.5).sp,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isAlbum) {
                        Spacer(Modifier.height(4.dp))
                        val credits = page.credits.ifEmpty { listOf("Unknown Artist" to null) }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.Center
                        ) {
                            credits.forEachIndexed { idx, (name, key) ->
                                if (idx > 0) {
                                    Text(", ", fontSize = 14.sp, color = tokens.textSecondary)
                                }
                                Text(
                                    text = name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (key != null) tokens.accent else tokens.textSecondary,
                                    textDecoration = if (key != null) TextDecoration.Underline else null,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = if (key != null) {
                                        Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable { onOpenArtist(key) }
                                            .padding(horizontal = 2.dp, vertical = 2.dp)
                                    } else {
                                        Modifier
                                    }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    val totalMs = songs.sumOf { it.durationMs }
                    val counts = buildList {
                        if (isAlbum) {
                            group.year?.let { add(it.toString()) }
                        } else if (page.albums.isNotEmpty()) {
                            add(count(page.albums.size, "album"))
                        }
                        add(count(songs.size, "song"))
                        if (totalMs > 0L) add(GroupKeys.lengthInWords(totalMs))
                    }.joinToString(" · ")
                    Text(
                        text = counts,
                        fontSize = 13.sp,
                        color = tokens.textTertiary,
                        textAlign = TextAlign.Center
                    )
                }
            }

            item(key = "actions") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        RefPrimaryButton(
                            label = if (playingHere && isPlaying) "Pause" else "Play",
                            icon = if (playingHere && isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            onClick = onBigPlay,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        RefSecondaryButton(
                            label = "Shuffle",
                            icon = Icons.Rounded.Shuffle,
                            onClick = { onShuffle(songs) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        RefIconCircle(
                            icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                            contentDescription = "Play next",
                            onClick = { onPlayNext(songs) },
                            size = 36.dp
                        )
                        RefIconCircle(
                            icon = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = "Add to queue",
                            onClick = { onAddToQueue(songs) },
                            size = 36.dp
                        )
                        RefIconCircle(
                            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = "Add to playlist",
                            onClick = { onAddToPlaylist(songs) },
                            size = 36.dp
                        )
                    }
                }
            }

            if (!isAlbum && page.albums.isNotEmpty()) {
                item(key = "albums-heading") {
                    Text(
                        text = "Albums",
                        color = tokens.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)
                    )
                }
                item(key = "albums-row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(page.albums, key = { it.key }) { album ->
                            Column(
                                Modifier
                                    .width(132.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onOpenAlbum(album.key) }
                            ) {
                                ArtworkLarge(
                                    track = album.cover,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.aspectRatio(1f)
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = album.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = tokens.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = listOfNotNull(album.year?.toString(), count(album.tracks.size, "song"))
                                        .joinToString(" · "),
                                    fontSize = 12.5.sp,
                                    color = tokens.textTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                item(key = "songs-heading") {
                    Text(
                        text = "Songs",
                        color = tokens.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
                    )
                }
            }

            itemsIndexed(songs, key = { _, track -> track.id }) { index, track ->
                TrackRow(
                    track = track,
                    isCurrent = track.id == currentTrackId,
                    isPlaying = isPlaying,
                    onClick = { if (selecting) onToggleSelect(track) else onPlayFrom(songs, index) },
                    isSelected = track.id in selectedIds,
                    onLongPress = { onToggleSelect(track) },
                    number = if (isAlbum) track.trackNumber ?: (index + 1) else null,
                    artSize = 46.dp,
                    subtitleAlbum = !isAlbum
                )
            }
            item(key = "bottom-pad") { Spacer(Modifier.height(24.dp)) }
        }

        FastScrollThumb(
            listState = listState,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(top = BAR_HEIGHT)
        )

        val topFill by animateColorAsState(
            if (barSolid) tokens.surface.copy(alpha = 0.94f) else Color.Transparent,
            tween(180),
            label = "groupTopBar"
        )
        Row(
            Modifier
                .fillMaxWidth()
                .height(BAR_HEIGHT)
                .background(topFill)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (barSolid) tokens.glassCircleBg else Color.Black.copy(alpha = 0.45f))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = if (barSolid) tokens.textPrimary else Color.White,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                this@Row.AnimatedVisibility(
                    visible = barSolid,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(120))
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = group.name,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        RefIconCircle(
                            icon = if (playingHere && isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playingHere && isPlaying) "Pause" else "Play",
                            onClick = onBigPlay,
                            size = 34.dp
                        )
                    }
                }
            }
            if (playingIndex >= 0) {
                Spacer(Modifier.width(8.dp))
                RefIconCircle(
                    icon = Icons.Rounded.MyLocation,
                    contentDescription = "Jump to playing song",
                    size = 34.dp,
                    iconSize = 17.dp,
                    active = true,
                    onClick = {
                        scope.launch {
                            listState.animateScrollToItem((playingIndex + headerItems - 2).coerceAtLeast(0))
                        }
                    }
                )
            }
        }
    }
}

private fun count(n: Int, word: String) = "$n $word${if (n == 1) "" else "s"}"
