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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.data.art.CoverColour
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.library.GroupKeys
import com.exo.musicplayer.ui.OpenGroupPage
import com.exo.musicplayer.ui.TrackGroup
import com.exo.musicplayer.ui.common.ArtworkLarge
import com.exo.musicplayer.ui.common.FastScrollThumb
import com.exo.musicplayer.ui.common.TrackRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val BAR_HEIGHT = 56.dp
private val NEUTRAL_BANNER = Color(0xFF44444E)

private fun shade(colour: Color): Color = lerp(colour, Color.Black, 0.35f)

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
 * Full album or artist page matching desktop's GroupPage: cover-tinted banner,
 * circular cover for artists / rounded for albums, tappable artist credits,
 * Play/Pause + Shuffle + queue/playlist actions, artist's albums carousel,
 * and track list with tappable artist/album links.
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
    val group = page.group
    val isAlbum = page.isAlbum
    val songs = group.tracks
    val selecting = selectedIds.isNotEmpty()
    val listState = rememberLazyListState()
    val banner by animateColorAsState(rememberBannerColour(group), tween(400), label = "groupBanner")

    val playingHere = currentTrackId != null && songs.any { it.id == currentTrackId }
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

    Box(modifier.fillMaxSize()) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            item(key = "hero") {
                val coverShape = if (isAlbum) RoundedCornerShape(12.dp) else CircleShape
                Column(
                    Modifier
                        .fillMaxWidth()
                        .onSizeChanged { heroHeight = it.height }
                        .background(Brush.verticalGradient(listOf(banner, shade(banner))))
                        .padding(start = 20.dp, end = 20.dp, top = BAR_HEIGHT + 8.dp, bottom = 20.dp)
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        ArtworkLarge(
                            track = group.cover,
                            modifier = Modifier
                                .size(132.dp)
                                .clip(coverShape)
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (isAlbum) GroupKeys.releaseKind(group.name) else "Artist",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White.copy(alpha = 0.88f)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = group.name,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(6.dp))
                            if (isAlbum) {
                                val credits = page.credits.ifEmpty { listOf("Unknown artist" to null) }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    credits.forEachIndexed { idx, (name, key) ->
                                        if (idx > 0) {
                                            Text(", ", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                                        }
                                        Text(
                                            text = name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            textDecoration = if (key != null) TextDecoration.Underline else null,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = if (key != null) {
                                                Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .clickable { onOpenArtist(key) }
                                                    .padding(vertical = 2.dp)
                                            } else {
                                                Modifier
                                            }
                                        )
                                    }
                                }
                            }
                            val totalMs = songs.sumOf { it.durationMs }
                            val counts = buildList {
                                if (isAlbum) {
                                    group.year?.let { add(it.toString()) }
                                } else if (page.albums.isNotEmpty()) {
                                    add(count(page.albums.size, "album"))
                                }
                                add(count(songs.size, "song"))
                                if (totalMs > 0L) add(GroupKeys.lengthInWords(totalMs))
                            }.joinToString("  •  ")
                            Text(
                                text = counts,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            item(key = "actions") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(shade(banner).copy(alpha = 0.45f), Color.Transparent)))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onBigPlay,
                        contentPadding = PaddingValues(horizontal = 18.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(
                            if (playingHere && isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (playingHere && isPlaying) "Pause" else "Play")
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { onShuffle(songs) },
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Shuffle")
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { onPlayNext(songs) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = "Play next")
                    }
                    IconButton(onClick = { onAddToQueue(songs) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Add to queue")
                    }
                    IconButton(onClick = { onAddToPlaylist(songs) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Add to playlist")
                    }
                }
            }

            if (!isAlbum && page.albums.isNotEmpty()) {
                item(key = "albums-heading") {
                    Text(
                        text = "Albums",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)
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
                                    .width(136.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onOpenAlbum(album.key) }
                                    .padding(4.dp)
                            ) {
                                ArtworkLarge(track = album.cover, modifier = Modifier.aspectRatio(1f))
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = album.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = listOfNotNull(album.year?.toString(), count(album.tracks.size, "song"))
                                        .joinToString(" • "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp)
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
                    artSize = 44.dp,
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

        // Floating / sticky top bar matching desktop GroupPage.TopBar
        val topFill by animateColorAsState(
            if (barSolid) shade(banner) else Color.Transparent,
            tween(180),
            label = "groupTopBar"
        )
        Row(
            Modifier
                .fillMaxWidth()
                .height(BAR_HEIGHT)
                .background(topFill)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = if (barSolid) 0f else 0.35f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            AnimatedVisibility(
                visible = barSolid,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(120)),
                modifier = Modifier.weight(1f)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onBigPlay, modifier = Modifier.size(48.dp)) {
                        Icon(
                            if (playingHere && isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (playingHere && isPlaying) "Pause" else "Play",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

private fun count(n: Int, word: String) = "$n $word${if (n == 1) "" else "s"}"
