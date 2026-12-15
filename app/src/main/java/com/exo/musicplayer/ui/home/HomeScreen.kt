package com.exo.musicplayer.ui.home

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.exo.musicplayer.data.HomeGreetings
import com.exo.musicplayer.data.db.PlaylistSummary
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.db.TrackListenTime
import com.exo.musicplayer.data.library.AutoPlaylist
import com.exo.musicplayer.data.weather.WeatherSnapshot
import com.exo.musicplayer.ui.TrackGroup
import com.exo.musicplayer.ui.common.Artwork
import com.exo.musicplayer.ui.theme.LiveEqualizerBars
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefEmptyState
import com.exo.musicplayer.ui.theme.RefIconCircle
import com.exo.musicplayer.ui.theme.RefPillChip
import com.exo.musicplayer.ui.theme.RefPrimaryButton
import com.exo.musicplayer.ui.theme.RefSecondaryButton
import java.io.File
import java.time.LocalDateTime

enum class HomeShortcut(val label: String, val icon: ImageVector) {
    DISCOVER("Discover", Icons.Rounded.Explore),
    IDENTIFY("Identify", Icons.Rounded.GraphicEq),
    MOODS("Moods", Icons.Rounded.Cloud),
    STATS("Stats", Icons.Rounded.BarChart),
    PLAYLISTS("Playlists", Icons.AutoMirrored.Rounded.QueueMusic)
}

@Composable
fun HomeScreen(
    currentTrack: Track?,
    isPlaying: Boolean,
    tracks: List<Track>,
    favorites: List<Track>,
    topTracks: List<Pair<Track, TrackListenTime>>,
    albums: List<TrackGroup>,
    artists: List<TrackGroup>,
    playlists: List<PlaylistSummary>,
    autoLists: Map<AutoPlaylist, List<Track>>,
    partyActive: Boolean,
    onOpenPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPlayTrack: (List<Track>, Int) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenSection: (HomeShortcut) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenParty: () -> Unit,
    onImportFiles: () -> Unit,
    onScanDownloads: () -> Unit,
    userName: String = "",
    avatarFile: File? = null,
    avatarVersion: Long = 0L,
    weather: WeatherSnapshot? = null,
    modifier: Modifier = Modifier
) {
    val tokens = LocalUiTokens.current
    val context = LocalContext.current
    val now = remember(currentTrack?.id, weather) { LocalDateTime.now() }
    val greeting = remember(now.hour, userName) {
        HomeGreetings.timeOfDayGreeting(now.hour, userName)
    }
    val subtitleNote = remember(now.month, now.dayOfMonth, now.hour, now.minute, weather) {
        HomeGreetings.homeSubtitleLine(now, weather)
    }

    val topTrackList = remember(topTracks) { topTracks.map { it.first } }
    val heroTrack = currentTrack ?: topTrackList.firstOrNull() ?: tracks.firstOrNull()
    val heroIsCurrent = heroTrack != null && currentTrack?.id == heroTrack.id

    // Speed dial circular bubbles (up to 12 unique tracks prioritizing most played + recent)
    val bubbleTracks = remember(topTrackList, tracks) {
        val seen = LinkedHashSet<Long>()
        val out = ArrayList<Track>(12)
        for (t in topTrackList) {
            if (seen.add(t.id)) {
                out.add(t)
                if (out.size >= 12) break
            }
        }
        if (out.size < 12) {
            for (t in tracks) {
                if (seen.add(t.id)) {
                    out.add(t)
                    if (out.size >= 12) break
                }
            }
        }
        out
    }

    // 2-column Speed-dial rectangular tiles (up to 6 tracks)
    val quickPickTracks = remember(topTrackList, tracks) {
        val source = if (topTrackList.isNotEmpty()) topTrackList else tracks
        source.take(6)
    }

    val likedCover = favorites.firstOrNull { !it.artPath.isNullOrBlank() }?.artPath

    Box(modifier = modifier.fillMaxSize().background(tokens.canvas)) {
        // Subtle ambient glow behind header matching reference mobile canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            tokens.accent.copy(alpha = if (tokens.isDark) 0.14f else 0.08f),
                            tokens.canvas
                        )
                    )
                )
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            // 1. Header (Brand mark + quick actions above full-width greeting)
            item(key = "home-header") {
                var greetingSize by remember(greeting) { mutableStateOf(28.sp) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "LUCENSE",
                            color = tokens.textTertiary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.6.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(tokens.accentSoft)
                                    .border(0.75.dp, tokens.hairlineStrong, CircleShape)
                                    .clickable(onClick = onOpenSettings),
                                contentAlignment = Alignment.Center
                            ) {
                                if (avatarVersion > 0L && avatarFile != null) {
                                    val req = remember(avatarFile, avatarVersion) {
                                        ImageRequest.Builder(context)
                                            .data(avatarFile)
                                            .memoryCacheKey("avatar-$avatarVersion")
                                            .diskCachePolicy(CachePolicy.DISABLED)
                                            .build()
                                    }
                                    AsyncImage(
                                        model = req,
                                        contentDescription = "Profile",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize().clip(CircleShape)
                                    )
                                } else {
                                    val initial = userName.trim().firstOrNull()?.uppercaseChar()
                                    if (initial != null) {
                                        Text(
                                            initial.toString(),
                                            color = tokens.accent,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    } else {
                                        Icon(
                                            Icons.Rounded.Person,
                                            contentDescription = "Profile",
                                            tint = tokens.accent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            RefIconCircle(
                                icon = Icons.Rounded.GraphicEq,
                                contentDescription = "Identify",
                                onClick = { onOpenSection(HomeShortcut.IDENTIFY) },
                                size = 36.dp,
                                iconSize = 19.dp
                            )
                            if (partyActive) {
                                RefIconCircle(
                                    icon = Icons.Rounded.Group,
                                    contentDescription = "Listening Party",
                                    onClick = onOpenParty,
                                    size = 36.dp,
                                    iconSize = 19.dp,
                                    active = true
                                )
                            }
                            RefIconCircle(
                                icon = Icons.Rounded.Settings,
                                contentDescription = "Settings",
                                onClick = onOpenSettings,
                                size = 36.dp,
                                iconSize = 19.dp
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = greeting,
                        color = tokens.textPrimary,
                        fontSize = greetingSize,
                        lineHeight = greetingSize * 1.15f,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.8).sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { layout ->
                            if (layout.didOverflowWidth && greetingSize.value > 18f) {
                                greetingSize = (greetingSize.value - 1.5f).coerceAtLeast(18f).sp
                            }
                        }
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = subtitleNote,
                        color = tokens.textSecondary,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 2. Hero Jump Back In / Now Playing Card
            if (heroTrack != null) {
                item(key = "home-hero") {
                    HeroPlaybackCard(
                        track = heroTrack,
                        isCurrentAndPlaying = heroIsCurrent && isPlaying,
                        isCurrent = heroIsCurrent,
                        onOpen = {
                            if (heroIsCurrent) {
                                onOpenPlayer()
                            } else {
                                val source = if (topTrackList.contains(heroTrack)) topTrackList else tracks
                                val idx = source.indexOfFirst { it.id == heroTrack.id }.coerceAtLeast(0)
                                onPlayTrack(source, idx)
                                onOpenPlayer()
                            }
                        },
                        onPlayToggle = {
                            if (heroIsCurrent) {
                                onTogglePlayPause()
                            } else {
                                val source = if (topTrackList.contains(heroTrack)) topTrackList else tracks
                                val idx = source.indexOfFirst { it.id == heroTrack.id }.coerceAtLeast(0)
                                onPlayTrack(source, idx)
                            }
                        },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
            }

            // 3. Speed Dial Circular Bubble Rail
            if (tracks.isNotEmpty()) {
                item(key = "home-speed-dial-title") {
                    Text(
                        text = "Speed dial",
                        color = tokens.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 10.dp)
                    )
                }
                item(key = "home-speed-dial-bubbles") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item(key = "bubble-liked") {
                            LikedBubble(
                                label = "Liked songs",
                                onClick = onOpenFavorites
                            )
                        }
                        items(bubbleTracks, key = { "bubble-${it.id}" }) { track ->
                            val active = currentTrack?.id == track.id
                            TrackBubble(
                                track = track,
                                current = active,
                                playing = active && isPlaying,
                                onClick = {
                                    if (active) {
                                        onTogglePlayPause()
                                    } else {
                                        val idx = bubbleTracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                        onPlayTrack(bubbleTracks, idx)
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // 4. Quick Explore Pill Strip
            item(key = "home-explore-pills") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(HomeShortcut.entries, key = { it.name }) { shortcut ->
                        RefPillChip(
                            label = shortcut.label,
                            selected = false,
                            icon = shortcut.icon,
                            onClick = { onOpenSection(shortcut) }
                        )
                    }
                }
            }

            // 5. Most Listened 2-Column Compact Tiles (matching reference .speed-dial grid)
            if (quickPickTracks.isNotEmpty()) {
                item(key = "home-quick-picks-title") {
                    Text(
                        text = if (topTrackList.isNotEmpty()) "Most listened" else "Quick picks",
                        color = tokens.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp)
                    )
                }
                item(key = "home-quick-picks-grid") {
                    val rows = quickPickTracks.chunked(2)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rows.forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { track ->
                                    val source = if (topTrackList.isNotEmpty()) topTrackList else tracks
                                    SpeedDialTile(
                                        track = track,
                                        isCurrent = currentTrack?.id == track.id,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            val idx = source.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                            onPlayTrack(source, idx)
                                        }
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // 6. Horizontal Card Shelves (132.dp cards)
            if (albums.isNotEmpty()) {
                item(key = "home-albums-title") {
                    Text(
                        text = "Albums",
                        color = tokens.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 10.dp)
                    )
                }
                item(key = "home-albums-shelf") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(albums.take(14), key = { "album-${it.key}" }) { group ->
                            ShelfSquareCard(
                                title = group.name,
                                subtitle = group.subtitle ?: "${group.tracks.size} tracks",
                                track = group.cover,
                                onClick = { onOpenAlbum(group.key) }
                            )
                        }
                    }
                }
            }

            if (playlists.isNotEmpty() || favorites.isNotEmpty() || autoLists.isNotEmpty()) {
                item(key = "home-playlists-title") {
                    Text(
                        text = "Your playlists",
                        color = tokens.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 10.dp)
                    )
                }
                item(key = "home-playlists-shelf") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item(key = "shelf-liked") {
                            LikedShelfCard(
                                count = favorites.size,
                                coverPath = likedCover,
                                onClick = onOpenFavorites
                            )
                        }
                        items(playlists.take(12), key = { "pl-${it.id}" }) { pl ->
                            ShelfSquareCard(
                                title = pl.name,
                                subtitle = "${pl.trackCount} ${if (pl.trackCount == 1) "track" else "tracks"}",
                                track = null,
                                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                onClick = { onOpenPlaylist(pl.id) }
                            )
                        }
                    }
                }
            }

            if (artists.isNotEmpty()) {
                item(key = "home-artists-title") {
                    Text(
                        text = "Artists",
                        color = tokens.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 10.dp)
                    )
                }
                item(key = "home-artists-shelf") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(artists.take(14), key = { "artist-${it.key}" }) { group ->
                            ShelfArtistCard(
                                name = group.name,
                                subtitle = "${group.tracks.size} ${if (group.tracks.size == 1) "song" else "songs"}",
                                track = group.cover,
                                onClick = { onOpenArtist(group.key) }
                            )
                        }
                    }
                }
            }

            // 7. Empty Library Onboarding
            if (tracks.isEmpty()) {
                item(key = "home-empty") {
                    RefEmptyState(
                        icon = Icons.Rounded.LibraryMusic,
                        title = "Your library is empty",
                        description = "Scan your Downloads folder or import audio files to start listening.",
                        action = {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                RefPrimaryButton(
                                    label = "Scan Downloads",
                                    icon = Icons.Rounded.FolderOpen,
                                    onClick = onScanDownloads
                                )
                                RefSecondaryButton(
                                    label = "Import files",
                                    onClick = onImportFiles
                                )
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroPlaybackCard(
    track: Track,
    isCurrentAndPlaying: Boolean,
    isCurrent: Boolean,
    onOpen: () -> Unit,
    onPlayToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalUiTokens.current
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(16.dp, shape, ambientColor = Color.Black.copy(alpha = 0.65f))
            .clip(shape)
            .background(Color(0xFF141418))
            .clickable(onClick = onOpen)
    ) {
        if (!track.artPath.isNullOrBlank()) {
            val artMod = Modifier
                .matchParentSize()
                .scale(1.25f)
                .let {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        it.blur(28.dp, BlurredEdgeTreatment.Rectangle)
                    } else {
                        it.alpha(0.55f)
                    }
                }
            AsyncImage(
                model = track.artPath,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = artMod
            )
        } else {
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                tokens.accent.copy(alpha = 0.32f),
                                Color(0xFF18181D)
                            )
                        )
                    )
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .background(Color.Black.copy(alpha = 0.44f))
        )
        Box(
            Modifier
                .matchParentSize()
                .border(0.75.dp, Color.White.copy(alpha = 0.12f), shape)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Artwork(
                track = track,
                size = 76.dp,
                cornerRadius = 11.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = if (isCurrent) "NOW PLAYING" else "JUMP BACK IN",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp
                )
                Text(
                    text = track.title,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.artist ?: "Unknown Artist",
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 13.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .shadow(8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Color.White)
                    .clickable(onClick = onPlayToggle),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isCurrentAndPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isCurrentAndPlaying) "Pause" else "Play",
                    tint = Color.Black,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
private fun LikedBubble(
    label: String,
    onClick: () -> Unit
) {
    val tokens = LocalUiTokens.current
    Column(
        modifier = Modifier
            .width(72.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(tokens.hairline),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(65.dp)
                    .border(3.dp, tokens.canvas, CircleShape)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(0xFF6366F1),
                                Color(0xFF8B5CF6),
                                Color(0xFFE879F9)
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = label,
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        Text(
            text = label,
            color = tokens.textPrimary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 14.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TrackBubble(
    track: Track,
    current: Boolean,
    playing: Boolean,
    onClick: () -> Unit
) {
    val tokens = LocalUiTokens.current
    val spinTransition = rememberInfiniteTransition(label = "haloSpin")
    val angle by spinTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(3200, easing = LinearEasing), RepeatMode.Restart),
        label = "angle"
    )
    Column(
        modifier = Modifier
            .width(72.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier.size(72.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .rotate(if (current && playing) angle else 0f)
                    .clip(CircleShape)
                    .background(
                        if (current) {
                            Brush.sweepGradient(
                                listOf(
                                    tokens.accent,
                                    Color(0xFFF59E0B),
                                    Color(0xFFD946EF),
                                    tokens.accent
                                )
                            )
                        } else {
                            Brush.linearGradient(listOf(tokens.hairline, tokens.hairline))
                        }
                    )
            )
            Box(
                modifier = Modifier
                    .size(65.dp)
                    .clip(CircleShape)
                    .background(tokens.canvas)
                    .padding(2.5.dp)
                    .clip(CircleShape)
                    .background(tokens.elevated),
                contentAlignment = Alignment.Center
            ) {
                if (!track.artPath.isNullOrBlank()) {
                    AsyncImage(
                        model = track.artPath,
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = tokens.textTertiary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            if (current) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .offset(y = 2.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.85f))
                        .border(1.5.dp, tokens.canvas, CircleShape)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    LiveEqualizerBars(playing = playing, color = Color.White, height = 9.dp)
                }
            }
        }
        Text(
            text = track.title,
            color = if (current) tokens.accent else tokens.textPrimary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 14.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SpeedDialTile(
    track: Track,
    isCurrent: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val tokens = LocalUiTokens.current
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier = modifier
            .height(56.dp)
            .clip(shape)
            .background(if (isCurrent) tokens.accentSoft else tokens.elevated, shape)
            .border(0.6.dp, if (isCurrent) tokens.accent.copy(alpha = 0.4f) else tokens.hairline, shape)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Artwork(
            track = track,
            size = 56.dp,
            cornerRadius = 0.dp
        )
        Text(
            text = track.title,
            color = if (isCurrent) tokens.accent else tokens.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp)
        )
    }
}

@Composable
private fun ShelfSquareCard(
    title: String,
    subtitle: String,
    track: Track?,
    icon: ImageVector = Icons.Rounded.MusicNote,
    onClick: () -> Unit
) {
    val tokens = LocalUiTokens.current
    Column(
        modifier = Modifier
            .width(132.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(tokens.elevated)
                .border(0.6.dp, tokens.hairline, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (track?.artPath != null) {
                AsyncImage(
                    model = track.artPath,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tokens.textTertiary,
                    modifier = Modifier.size(36.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            color = tokens.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            color = tokens.textTertiary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LikedShelfCard(
    count: Int,
    coverPath: String?,
    onClick: () -> Unit
) {
    val tokens = LocalUiTokens.current
    Column(
        modifier = Modifier
            .width(132.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF6366F1), Color(0xFF8B5CF6), Color(0xFFE879F9))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            if (!coverPath.isNullOrBlank()) {
                AsyncImage(
                    model = coverPath,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(0.32f)
                )
            }
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(40.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Liked songs",
            color = tokens.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "$count ${if (count == 1) "track" else "tracks"}",
            color = tokens.textTertiary,
            fontSize = 13.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun ShelfArtistCard(
    name: String,
    subtitle: String,
    track: Track?,
    onClick: () -> Unit
) {
    val tokens = LocalUiTokens.current
    Column(
        modifier = Modifier
            .width(132.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(CircleShape)
                .background(tokens.elevated)
                .border(0.6.dp, tokens.hairline, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (track?.artPath != null) {
                AsyncImage(
                    model = track.artPath,
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = name.firstOrNull()?.uppercase() ?: "?",
                    color = tokens.textSecondary,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = name,
            color = tokens.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            color = tokens.textTertiary,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}
