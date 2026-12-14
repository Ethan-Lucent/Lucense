package com.exo.musicplayer.ui.player

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import com.exo.musicplayer.data.audio.CharacterEffect
import com.exo.musicplayer.data.audio.EqPreset
import com.exo.musicplayer.data.db.Lyrics
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.lyrics.LrcParser
import com.exo.musicplayer.data.lyrics.LyricLine
import com.exo.musicplayer.playback.AudioFxState
import com.exo.musicplayer.playback.AudioOutput
import com.exo.musicplayer.playback.FxPreset
import com.exo.musicplayer.playback.PlaybackState
import com.exo.musicplayer.playback.ReverbRoom
import com.exo.musicplayer.playback.Sleep
import com.exo.musicplayer.playback.SleepTimer
import com.exo.musicplayer.ui.common.Artwork
import com.exo.musicplayer.ui.common.ArtworkLarge
import com.exo.musicplayer.ui.common.LineSlider
import com.exo.musicplayer.ui.common.LocalTrackActions
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefGlassPill
import com.exo.musicplayer.util.asDuration
import kotlinx.coroutines.delay
import java.io.File

/** What the effects panel can change. */
class FxControls(
    val onPreset: (FxPreset) -> Unit,
    val onSpeed: (Float) -> Unit,
    val onPitch: (Float) -> Unit,
    val onReverbEnabled: (Boolean) -> Unit,
    val onReverbRoom: (ReverbRoom) -> Unit,
    val onReverbAmount: (Float) -> Unit,
    val onDrive: (Float) -> Unit,
    val onEqEnabled: (Boolean) -> Unit,
    val onEqBand: (Int, Float) -> Unit,
    val onEqFlat: () -> Unit,
    val onEqPreset: (EqPreset) -> Unit = {},
    val onReset: () -> Unit,
    val onRemember: () -> Unit,
    val onForget: () -> Unit,
    val onPickOutput: (String) -> Unit,
    val onMirrorOutputs: (Boolean) -> Unit,
    val onCharacter: (CharacterEffect, Float) -> Unit = { _, _ -> }
)

/** What the Up next panel can do to the queue. */
class QueueControls(
    val onJump: (Int) -> Unit,
    val onMove: (Int, Int) -> Unit,
    val onRemove: (Int) -> Unit,
    val onClear: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    track: Track?,
    state: PlaybackState,
    queue: List<Track>,
    lyrics: Lyrics?,
    lyricLines: List<LyricLine>,
    lyricsBusy: Boolean,
    lyricsMessage: String?,
    fx: AudioFxState,
    fxRemembered: Boolean,
    outputs: List<AudioOutput>,
    selectedOutputs: Set<String>,
    mirrorOutputs: Boolean,
    sleep: Sleep,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Float) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onCycleAbLoop: () -> Unit = {},
    onToggleFavorite: () -> Unit,
    onRate: (Int) -> Unit,
    onSleep: (Int) -> Unit,
    onSleepEndOfSong: () -> Unit,
    onCancelSleep: () -> Unit,
    onFetchLyrics: () -> Unit,
    onSaveLyrics: (String) -> Unit,
    onDeleteLyrics: () -> Unit,
    lyricsExtras: LyricsExtras,
    fxControls: FxControls,
    queueControls: QueueControls
) {
    val tokens = LocalUiTokens.current
    val actions = LocalTrackActions.current

    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var showQueueSheet by rememberSaveable { mutableStateOf(false) }
    var showEffectsSheet by rememberSaveable { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var fullscreenLyrics by rememberSaveable { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }

    BackHandler(enabled = fullscreenLyrics) { fullscreenLyrics = false }
    BackHandler(enabled = showQueueSheet) { showQueueSheet = false }
    BackHandler(enabled = showEffectsSheet) { showEffectsSheet = false }
    BackHandler(enabled = showLyrics && !fullscreenLyrics) { showLyrics = false }

    val artScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1f else 0.90f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 260f),
        label = "artScale"
    )
    val collapseThresholdPx = with(LocalDensity.current) { 72.dp.toPx() }
    val skipThresholdPx = with(LocalDensity.current) { 64.dp.toPx() }
    var collapseDrag by remember { mutableFloatStateOf(0f) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color.Black,
        contentColor = Color.White
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(showLyrics, showQueueSheet, showEffectsSheet) {
                    if (!showLyrics && !showQueueSheet && !showEffectsSheet) {
                        detectVerticalDragGestures(
                            onDragStart = { collapseDrag = 0f },
                            onVerticalDrag = { _, dy ->
                                collapseDrag = (collapseDrag + dy).coerceAtLeast(-collapseThresholdPx)
                                if (collapseDrag > collapseThresholdPx) {
                                    collapseDrag = 0f
                                    onCollapse()
                                } else if (collapseDrag < -collapseThresholdPx) {
                                    collapseDrag = 0f
                                    showQueueSheet = true
                                }
                            },
                            onDragEnd = { collapseDrag = 0f },
                            onDragCancel = { collapseDrag = 0f }
                        )
                    }
                }
        ) {
            // Full-bleed obsidian ambient blurred artwork layer
            val artFile = track?.artPath?.let { File(it) }?.takeIf { it.isFile }
            if (artFile != null) {
                AsyncImage(
                    model = artFile,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(1.15f)
                        .let {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                it.blur(64.dp, BlurredEdgeTreatment.Rectangle)
                            } else {
                                it.alpha(0.45f)
                            }
                        }
                        .alpha(0.68f)
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                listOf(tokens.accent.copy(alpha = 0.25f), Color.Black)
                            )
                        )
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.44f))
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Top Bar: Close circle, Queue/Effects/Lyrics glass pills, More menu
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlayerCircleButton(
                        icon = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Close player",
                        onClick = onCollapse
                    )

                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RefGlassPill(
                            label = "Queue",
                            selected = showQueueSheet,
                            onClick = { showQueueSheet = true }
                        )
                        RefGlassPill(
                            label = if (!fx.isDefault) "Effects · On" else "Effects",
                            selected = showEffectsSheet || !fx.isDefault,
                            onClick = { showEffectsSheet = true }
                        )
                        RefGlassPill(
                            label = "Lyrics",
                            selected = showLyrics,
                            onClick = { showLyrics = !showLyrics }
                        )
                    }

                    Box {
                        PlayerCircleButton(
                            icon = Icons.Rounded.MoreVert,
                            contentDescription = "More options",
                            enabled = track != null,
                            onClick = { showMoreMenu = true }
                        )
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            if (track != null) {
                                DropdownMenuItem(
                                    text = { Text(if (sleep == Sleep.Off) "Sleep timer" else "Sleep timer (active)") },
                                    leadingIcon = { Icon(Icons.Rounded.Bedtime, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showSleepDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            when {
                                                state.abStartMs == null -> "Set A-B loop start"
                                                state.abEndMs == null -> "Set A-B loop end"
                                                else -> "Clear A-B loop"
                                            }
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onCycleAbLoop()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Rate song (${if (track.rating > 0) "${track.rating}/5" else "unrated"})") },
                                    leadingIcon = { Icon(Icons.Rounded.Star, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        actions.rate(track)
                                    }
                                )
                                if (!track.album.isNullOrBlank()) {
                                    DropdownMenuItem(
                                        text = { Text("Go to album") },
                                        leadingIcon = { Icon(Icons.Rounded.Album, null) },
                                        onClick = {
                                            showMoreMenu = false
                                            onCollapse()
                                            actions.goToAlbum(track)
                                        }
                                    )
                                }
                                if (!track.artist.isNullOrBlank()) {
                                    DropdownMenuItem(
                                        text = { Text("Go to artist") },
                                        leadingIcon = { Icon(Icons.Rounded.Person, null) },
                                        onClick = {
                                            showMoreMenu = false
                                            onCollapse()
                                            actions.goToArtist(track)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Add to playlist") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        actions.addToPlaylist(track)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Trim audio") },
                                    leadingIcon = { Icon(Icons.Rounded.ContentCut, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        actions.trim(track)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Fix tags & cover") },
                                    leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        actions.fix(track)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Edit details") },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        actions.edit(track)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Share") },
                                    leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        actions.share(track)
                                    }
                                )
                            }
                        }
                    }
                }

                if (showLyrics) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        LyricsPanel(
                            lyrics = lyrics,
                            lines = lyricLines,
                            positionMs = state.positionMs,
                            busy = lyricsBusy,
                            message = lyricsMessage,
                            extras = lyricsExtras,
                            onFetch = onFetchLyrics,
                            onSave = onSaveLyrics,
                            onDelete = onDeleteLyrics,
                            onFullscreen = { fullscreenLyrics = true },
                            onSeekTo = { targetMs ->
                                if (state.durationMs > 0) {
                                    onSeek((targetMs.toFloat() / state.durationMs).coerceIn(0f, 1f))
                                }
                            }
                        )
                    }
                } else {
                    // Main Player Column
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(Modifier.weight(0.5f))

                        // Artwork with swipe-left/right to skip
                        var artDrag by remember(track?.id) { mutableFloatStateOf(0f) }
                        var artSkipped by remember(track?.id) { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .widthIn(max = 360.dp)
                                .fillMaxWidth(0.90f)
                                .aspectRatio(1f)
                                .graphicsLayer {
                                    scaleX = artScale
                                    scaleY = artScale
                                    translationX = artDrag * 0.25f
                                }
                                .shadow(24.dp, RoundedCornerShape(14.dp), ambientColor = Color.Black)
                                .clip(RoundedCornerShape(14.dp))
                                .pointerInput(track?.id) {
                                    detectHorizontalDragGestures(
                                        onDragStart = {
                                            artDrag = 0f
                                            artSkipped = false
                                        },
                                        onHorizontalDrag = { _, dx ->
                                            artDrag += dx
                                            if (!artSkipped) {
                                                if (artDrag < -skipThresholdPx && state.hasNext) {
                                                    artSkipped = true
                                                    onNext()
                                                } else if (artDrag > skipThresholdPx) {
                                                    artSkipped = true
                                                    onPrevious()
                                                }
                                            }
                                        },
                                        onDragEnd = { artDrag = 0f },
                                        onDragCancel = { artDrag = 0f }
                                    )
                                }
                        ) {
                            ArtworkLarge(
                                track = track,
                                shape = RoundedCornerShape(14.dp),
                                elevated = false,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Spacer(Modifier.height(24.dp))

                        // Title + Artist + Add to Playlist + Favorite Heart
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track?.title ?: "Nothing playing",
                                    color = Color.White,
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.4).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = track?.artist?.takeIf { it.isNotBlank() } ?: "Unknown Artist",
                                    color = Color.White.copy(alpha = 0.62f),
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable(enabled = track != null && !track.artist.isNullOrBlank()) {
                                        track?.let {
                                            onCollapse()
                                            actions.goToArtist(it)
                                        }
                                    }
                                )
                            }
                            if (track != null) {
                                IconButton(
                                    onClick = { actions.addToPlaylist(track) },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                        contentDescription = "Add to playlist",
                                        tint = Color.White.copy(alpha = 0.78f),
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                val favScale by animateFloatAsState(
                                    targetValue = if (track.isFavorite) 1.12f else 1f,
                                    animationSpec = spring(dampingRatio = 0.5f, stiffness = 500f),
                                    label = "favScale"
                                )
                                IconButton(
                                    onClick = onToggleFavorite,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .graphicsLayer {
                                            scaleX = favScale
                                            scaleY = favScale
                                        }
                                ) {
                                    Icon(
                                        imageVector = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        contentDescription = "Like",
                                        tint = if (track.isFavorite) tokens.accent else Color.White.copy(alpha = 0.78f),
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }

                        // Compact status badges ONLY when Sleep Timer or A-B Loop is active
                        if (sleep != Sleep.Off || state.abStartMs != null) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (sleep != Sleep.Off) {
                                    SleepBadgePill(sleep = sleep, onClick = { showSleepDialog = true })
                                }
                                if (state.abStartMs != null) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(tokens.glassPillBg)
                                            .clickable(onClick = onCycleAbLoop)
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = if (state.abEndMs != null) {
                                                "A–B ${state.abStartMs.asDuration()}–${state.abEndMs.asDuration()}"
                                            } else {
                                                "A ${state.abStartMs.asDuration()} · Tap for B"
                                            },
                                            color = tokens.accent,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        // Scrubber
                        Scrubber(state = state, onSeek = onSeek)

                        Spacer(Modifier.height(12.dp))

                        // 7-control Transport Row (Shuffle · -10s · Prev · 64dp White Play · Next · +10s · Repeat)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(onClick = onToggleShuffle, modifier = Modifier.size(36.dp)) {
                                    Icon(
                                        imageVector = Icons.Rounded.Shuffle,
                                        contentDescription = "Shuffle",
                                        tint = if (state.shuffleEnabled) tokens.accent else Color.White.copy(alpha = 0.62f),
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                                if (state.shuffleEnabled) {
                                    Box(Modifier.size(4.dp).clip(CircleShape).background(tokens.accent))
                                } else {
                                    Spacer(Modifier.height(4.dp))
                                }
                            }

                            IconButton(
                                onClick = {
                                    if (state.durationMs > 0) {
                                        val nextPos = (state.positionMs - 10_000L).coerceAtLeast(0L)
                                        onSeek(nextPos.toFloat() / state.durationMs)
                                    }
                                },
                                enabled = state.durationMs > 0,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Replay10,
                                    contentDescription = "Rewind 10 seconds",
                                    tint = Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            IconButton(onClick = onPrevious, modifier = Modifier.size(46.dp)) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Previous",
                                    tint = Color.White,
                                    modifier = Modifier.size(34.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .shadow(16.dp, CircleShape, ambientColor = Color.Black)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .clickable(onClick = onTogglePlayPause),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                                    tint = Color.Black,
                                    modifier = Modifier.size(32.dp)
                                )
                            }

                            IconButton(
                                onClick = onNext,
                                enabled = state.hasNext,
                                modifier = Modifier.size(46.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "Next",
                                    tint = if (state.hasNext) Color.White else Color.White.copy(alpha = 0.35f),
                                    modifier = Modifier.size(34.dp)
                                )
                            }

                            IconButton(
                                onClick = {
                                    if (state.durationMs > 0) {
                                        val nextPos = (state.positionMs + 10_000L).coerceAtMost(state.durationMs)
                                        onSeek(nextPos.toFloat() / state.durationMs)
                                    }
                                },
                                enabled = state.durationMs > 0,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Forward10,
                                    contentDescription = "Forward 10 seconds",
                                    tint = Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(onClick = onCycleRepeat, modifier = Modifier.size(36.dp)) {
                                    val active = state.repeatMode != Player.REPEAT_MODE_OFF
                                    Icon(
                                        imageVector = if (state.repeatMode == Player.REPEAT_MODE_ONE) {
                                            Icons.Rounded.RepeatOne
                                        } else {
                                            Icons.Rounded.Repeat
                                        },
                                        contentDescription = "Repeat",
                                        tint = if (active) tokens.accent else Color.White.copy(alpha = 0.62f),
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                                if (state.repeatMode != Player.REPEAT_MODE_OFF) {
                                    Box(Modifier.size(4.dp).clip(CircleShape).background(tokens.accent))
                                } else {
                                    Spacer(Modifier.height(4.dp))
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        // Symmetrical 23-bar spectrum visualizer
                        SpectrumMeter(playing = state.isPlaying)

                        Spacer(Modifier.weight(1f))
                    }

                    // Bottom Pull-Up Queue Handle
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showQueueSheet = true }
                            .padding(top = 4.dp, bottom = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(40.dp)
                                .height(5.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.38f))
                        )
                        Text(
                            text = "Queue",
                            color = Color.White.copy(alpha = 0.50f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            if (fullscreenLyrics) {
                FullscreenLyrics(
                    track = track,
                    lines = lyricLines,
                    plainText = lyrics?.plainText,
                    positionMs = LrcParser.effectivePositionMs(state.positionMs, lyricsExtras.offsetMs, lyricsExtras.speed),
                    translation = lyricsExtras.translation,
                    playing = state.isPlaying,
                    onTogglePlayPause = onTogglePlayPause,
                    onClose = { fullscreenLyrics = false }
                )
            }
        }
    }

    // Queue Modal Bottom Sheet (reference eL)
    if (showQueueSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val currentIndex = queue.indexOfFirst { it.id == track?.id }
        val upcoming = if (currentIndex >= 0) queue.drop(currentIndex + 1) else queue
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            sheetState = sheetState,
            containerColor = Color(0xF5121214),
            contentColor = Color.White,
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
            dragHandle = {
                Box(
                    Modifier
                        .padding(top = 10.dp, bottom = 6.dp)
                        .width(40.dp)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.30f))
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(540.dp)
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Queue",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    if (upcoming.isNotEmpty()) {
                        RefGlassPill(
                            label = "Clear",
                            selected = false,
                            onClick = queueControls.onClear
                        )
                    }
                }
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    queue.getOrNull(currentIndex)?.let { current ->
                        item(key = "q-now-label") {
                            Text(
                                text = "NOW PLAYING",
                                color = Color.White.copy(alpha = 0.50f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.6.sp,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
                            )
                        }
                        item(key = "q-now-${current.id}") {
                            QueueRow(
                                track = current,
                                isCurrent = true,
                                onClick = {},
                                onUp = null,
                                onDown = null,
                                onRemove = null
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                    item(key = "q-up-label") {
                        Text(
                            text = if (upcoming.isEmpty()) "NOTHING ELSE LINED UP" else "UP NEXT · ${upcoming.size}",
                            color = Color.White.copy(alpha = 0.50f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
                        )
                    }
                    itemsIndexed(upcoming, key = { i, t -> "${currentIndex + 1 + i}-${t.id}" }) { offset, item ->
                        val position = currentIndex + 1 + offset
                        QueueRow(
                            track = item,
                            isCurrent = false,
                            onClick = { queueControls.onJump(position) },
                            onUp = if (offset > 0) ({ queueControls.onMove(position, position - 1) }) else null,
                            onDown = if (offset < upcoming.lastIndex) ({ queueControls.onMove(position, position + 1) }) else null,
                            onRemove = { queueControls.onRemove(position) }
                        )
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }

    // Effects & EQ Modal Bottom Sheet
    if (showEffectsSheet) {
        val fxSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showEffectsSheet = false },
            sheetState = fxSheetState,
            containerColor = Color(0xF5121214),
            contentColor = Color.White,
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
            dragHandle = {
                Box(
                    Modifier
                        .padding(top = 10.dp, bottom = 6.dp)
                        .width(40.dp)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.30f))
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(560.dp)
                    .padding(horizontal = 16.dp)
            ) {
                EffectsSheet(
                    state = fx,
                    remembered = fxRemembered,
                    hasSong = track != null,
                    controls = fxControls,
                    outputs = outputs,
                    selectedOutputs = selectedOutputs,
                    mirrorOutputs = mirrorOutputs,
                    playing = state.isPlaying
                )
            }
        }
    }

    if (showSleepDialog) {
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("Sleep timer") },
            text = {
                Column {
                    SleepTimer.CHOICES.forEach { minutes ->
                        DropdownMenuItem(
                            text = { Text("$minutes minutes") },
                            onClick = {
                                showSleepDialog = false
                                onSleep(minutes)
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("When this song ends") },
                        onClick = {
                            showSleepDialog = false
                            onSleepEndOfSong()
                        }
                    )
                    if (sleep != Sleep.Off) {
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Turn off sleep timer") },
                            onClick = {
                                showSleepDialog = false
                                onCancelSleep()
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun PlayerCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String?,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.48f), CircleShape)
            .border(0.6.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) Color.White else Color.White.copy(alpha = 0.4f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SleepBadgePill(sleep: Sleep, onClick: () -> Unit) {
    val tokens = LocalUiTokens.current
    val label = when (sleep) {
        is Sleep.At -> {
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(sleep) {
                while (true) {
                    now = System.currentTimeMillis()
                    delay(1_000)
                }
            }
            val left = ((sleep.endsAtMs - now) / 1000).coerceAtLeast(0)
            "Sleep %d:%02d".format(left / 60, left % 60)
        }
        Sleep.EndOfSong -> "Sleep · End of song"
        Sleep.Off -> ""
    }
    if (label.isNotEmpty()) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.48f))
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(Icons.Rounded.Bedtime, null, tint = tokens.accent, modifier = Modifier.size(13.dp))
            Text(label, color = tokens.accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Scrubber(state: PlaybackState, onSeek: (Float) -> Unit) {
    var scrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }
    val shown = if (scrubbing) scrubValue else state.progress
    val markA = state.abStartMs?.takeIf { state.durationMs > 0L }?.let { (it.toFloat() / state.durationMs).coerceIn(0f, 1f) }
    val markB = state.abEndMs?.takeIf { state.durationMs > 0L }?.let { (it.toFloat() / state.durationMs).coerceIn(0f, 1f) }

    Column(modifier = Modifier.fillMaxWidth()) {
        LineSlider(
            value = shown,
            onValueChange = {
                scrubbing = true
                scrubValue = it
            },
            onValueChangeFinished = {
                if (scrubbing) onSeek(scrubValue)
                scrubbing = false
            },
            enabled = state.durationMs > 0,
            description = "Seek",
            markA = markA,
            markB = markB,
            activeColor = Color.White,
            trackColor = Color.White.copy(alpha = 0.22f)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val tabular = MaterialTheme.typography.labelSmall.copy(
                fontSize = 12.sp,
                fontFeatureSettings = "tnum"
            )
            Text(
                text = (shown * state.durationMs).toLong().asDuration(),
                style = tabular,
                color = if (scrubbing) Color.White else Color.White.copy(alpha = 0.65f)
            )
            Text(
                text = state.durationMs.asDuration(),
                style = tabular,
                color = Color.White.copy(alpha = 0.65f)
            )
        }
    }
}

@Composable
private fun QueueRow(
    track: Track,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onUp: (() -> Unit)?,
    onDown: (() -> Unit)?,
    onRemove: (() -> Unit)?
) {
    val tokens = LocalUiTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isCurrent) Color.White.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(enabled = !isCurrent, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Artwork(track = track, size = 44.dp, cornerRadius = 7.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = if (isCurrent) tokens.accent else Color.White,
                fontSize = 14.5.sp,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = listOfNotNull(track.artist ?: "Unknown Artist", track.durationMs.takeIf { it > 0 }?.asDuration())
                    .joinToString(" · "),
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onUp != null || onDown != null) {
            IconButton(onClick = { onUp?.invoke() }, enabled = onUp != null, modifier = Modifier.size(34.dp)) {
                Icon(
                    Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "Move up",
                    tint = if (onUp != null) Color.White.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.25f)
                )
            }
            IconButton(onClick = { onDown?.invoke() }, enabled = onDown != null, modifier = Modifier.size(34.dp)) {
                Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Move down",
                    tint = if (onDown != null) Color.White.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.25f)
                )
            }
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove, modifier = Modifier.size(34.dp)) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Remove",
                    tint = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
