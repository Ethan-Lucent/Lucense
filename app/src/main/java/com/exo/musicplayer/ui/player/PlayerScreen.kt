package com.exo.musicplayer.ui.player

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BedtimeOff
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import java.io.File
import com.exo.musicplayer.data.db.Lyrics
import com.exo.musicplayer.data.db.Track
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
import com.exo.musicplayer.ui.theme.GlassCircleButton
import com.exo.musicplayer.ui.theme.LocalStarfieldActive
import com.exo.musicplayer.ui.theme.ScreenBackdrop
import com.exo.musicplayer.ui.theme.liquidGlassSurface
import com.exo.musicplayer.util.asDuration
import kotlinx.coroutines.delay

/** What the effects panel can change; one object rather than fourteen parameters. */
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
    val onEqPreset: (com.exo.musicplayer.data.audio.EqPreset) -> Unit = {},
    val onReset: () -> Unit,
    val onRemember: () -> Unit,
    val onForget: () -> Unit,
    val onPickOutput: (String) -> Unit,
    val onMirrorOutputs: (Boolean) -> Unit,
    /** Lo-fi, tremolo, 8D and echo. */
    val onCharacter: (com.exo.musicplayer.data.audio.CharacterEffect, Float) -> Unit = { _, _ -> }
)

/** What the Up next panel can do to the queue. Positions are in play order. */
class QueueControls(
    val onJump: (Int) -> Unit,
    val onMove: (Int, Int) -> Unit,
    val onRemove: (Int) -> Unit,
    val onClear: () -> Unit
)

private enum class Panel(val label: String, val icon: ImageVector) {
    QUEUE("Up next", Icons.AutoMirrored.Filled.QueueMusic),
    LYRICS("Lyrics", Icons.AutoMirrored.Filled.Article),
    EFFECTS("Effects", Icons.Default.GraphicEq)
}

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
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    var fullscreenLyrics by rememberSaveable { mutableStateOf(false) }
    // Back closes the open panel first, and only then the player.
    BackHandler(enabled = panel != null) { panel = null }

    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val artScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1f else 0.92f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 260f),
        label = "artScale"
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = scheme.background,
        contentColor = scheme.onBackground
    ) {
        val collapseThresholdPx = with(LocalDensity.current) { 60.dp.toPx() }
        var collapseDragAccum by remember { mutableFloatStateOf(0f) }
        var collapseTriggered by remember { mutableStateOf(false) }

        Box(Modifier.fillMaxSize()) {
            // Subtle blurred artwork atmospheric backdrop behind the gradient when artwork is present.
            val artFile = track?.artPath?.let { File(it) }?.takeIf { it.isFile }
            if (artFile != null) {
                AsyncImage(
                    model = artFile,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .let {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                it.blur(48.dp, BlurredEdgeTreatment.Rectangle)
                            } else {
                                it
                            }
                        }
                        .alpha(if (isDark) 0.28f else 0.14f)
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to scheme.background.copy(alpha = if (isDark) 0.56f else 0.72f),
                                0.55f to scheme.background.copy(alpha = if (isDark) 0.80f else 0.88f),
                                1f to scheme.background.copy(alpha = if (isDark) 0.94f else 0.96f)
                            )
                        )
                )
            }
            if (LocalStarfieldActive.current) ScreenBackdrop()
            // Subtle cover-accented atmospheric glow behind the artwork for flagship depth.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to scheme.primary.copy(alpha = if (isDark) 0.22f else 0.14f),
                            0.42f to scheme.primary.copy(alpha = if (isDark) 0.08f else 0.04f),
                            1f to Color.Transparent
                        )
                    )
            )
            Column(
                Modifier
                    .fillMaxSize()
                    // This screen sits above the Scaffold, so it gets no content
                    // padding from it: without this the header slides under the
                    // status bar and the controls under the gesture bar.
                    .windowInsetsPadding(WindowInsets.systemBars)
                    .padding(horizontal = 22.dp)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .pointerInput(panel) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    collapseDragAccum = 0f
                                    collapseTriggered = false
                                },
                                onVerticalDrag = { _, dragAmount ->
                                    if (panel == null) {
                                        collapseDragAccum += dragAmount
                                        if (collapseDragAccum > collapseThresholdPx && !collapseTriggered) {
                                            collapseTriggered = true
                                            onCollapse()
                                        }
                                    }
                                }
                            )
                        }
                        .padding(top = 6.dp, bottom = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(scheme.onSurfaceVariant.copy(alpha = 0.30f))
                    )
                }
                Box(
                    Modifier.pointerInput(panel) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                collapseDragAccum = 0f
                                collapseTriggered = false
                            },
                            onVerticalDrag = { _, dragAmount ->
                                if (panel == null) {
                                    collapseDragAccum += dragAmount
                                    if (collapseDragAccum > collapseThresholdPx && !collapseTriggered) {
                                        collapseTriggered = true
                                        onCollapse()
                                    }
                                }
                            }
                        )
                    }
                ) {
                    TopBar(
                        track = track,
                        title = panel?.label ?: "Now playing",
                        sleep = sleep,
                        onCollapse = onCollapse,
                        onSleep = onSleep,
                        onSleepEndOfSong = onSleepEndOfSong,
                        onCancelSleep = onCancelSleep
                    )
                }

                // Exactly one vertical scroller lives here at a time; nesting the
                // lyrics list inside the queue list would crash.
                Box(Modifier.weight(1f)) {
                    when (panel) {
                        Panel.EFFECTS -> EffectsSheet(
                            state = fx,
                            remembered = fxRemembered,
                            hasSong = track != null,
                            controls = fxControls,
                            outputs = outputs,
                            selectedOutputs = selectedOutputs,
                            mirrorOutputs = mirrorOutputs,
                            playing = state.isPlaying
                        )
                        Panel.LYRICS -> LyricsPanel(
                            lyrics = lyrics,
                            lines = lyricLines,
                            positionMs = state.positionMs,
                            busy = lyricsBusy,
                            message = lyricsMessage,
                            extras = lyricsExtras,
                            onFetch = onFetchLyrics,
                            onSave = onSaveLyrics,
                            onDelete = onDeleteLyrics,
                            onFullscreen = { fullscreenLyrics = true }
                        )
                        Panel.QUEUE -> QueuePanel(queue, state.queueIndex, queueControls)
                        null -> Box(
                            Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            collapseDragAccum = 0f
                                            collapseTriggered = false
                                        },
                                        onVerticalDrag = { _, dragAmount ->
                                            collapseDragAccum += dragAmount
                                            if (collapseDragAccum > collapseThresholdPx && !collapseTriggered) {
                                                collapseTriggered = true
                                                onCollapse()
                                            }
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            ArtworkLarge(
                                track = track,
                                shape = RoundedCornerShape(24.dp),
                                elevated = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .padding(horizontal = 4.dp, vertical = 10.dp)
                                    .graphicsLayer {
                                        scaleX = artScale
                                        scaleY = artScale
                                    }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = track?.title ?: "Nothing playing",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        val playerActions = LocalTrackActions.current
                        val hasArtist = !track?.artist.isNullOrBlank()
                        val hasAlbum = !track?.album.isNullOrBlank()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = track?.artist?.takeIf { it.isNotBlank() } ?: "Unknown artist",
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant.copy(alpha = 0.88f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .then(
                                        if (track != null && hasArtist) {
                                            Modifier.clickable {
                                                onCollapse()
                                                playerActions.goToArtist(track)
                                            }
                                        } else Modifier
                                    )
                            )
                            if (track != null && hasAlbum) {
                                Text(
                                    text = "  ·  ",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                                Text(
                                    text = track.album.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurfaceVariant.copy(alpha = 0.82f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .clickable {
                                            onCollapse()
                                            playerActions.goToAlbum(track)
                                        }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    GlassCircleButton(
                        icon = if (track?.isFavorite == true) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = if (track?.isFavorite == true) "Remove favourite" else "Favourite",
                        size = 42.dp,
                        iconSize = 21.dp,
                        active = track?.isFavorite == true,
                        enabled = track != null,
                        tint = if (track?.isFavorite == true) scheme.primary else scheme.onSurfaceVariant,
                        onClick = onToggleFavorite
                    )
                }
                if (track != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Stars(rating = track.rating, onRate = onRate)
                        val abOn = state.abStartMs != null
                        val abText = when {
                            state.abEndMs != null -> "A-B Loop"
                            state.abStartMs != null -> "A… set B"
                            else -> "A-B"
                        }
                        val abDescription = when {
                            state.abEndMs != null -> "A-B loop active, tap to turn off"
                            state.abStartMs != null -> "A set, tap to set B"
                            else -> "A-B loop off, tap to set A"
                        }
                        Box(
                            modifier = Modifier
                                .liquidGlassSurface(shape = RoundedCornerShape(999.dp), highlighted = abOn)
                                .clickable(enabled = state.durationMs > 0L, onClick = onCycleAbLoop)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .semantics { contentDescription = abDescription }
                        ) {
                            Text(
                                text = abText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (abOn) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (abOn) scheme.primary else scheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                Scrubber(state = state, onSeek = onSeek)
                Spacer(Modifier.height(6.dp))
                Controls(
                    state = state,
                    onTogglePlayPause = onTogglePlayPause,
                    onNext = onNext,
                    onPrevious = onPrevious,
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeat = onCycleRepeat
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassSurface(shape = RoundedCornerShape(999.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Panel.entries.forEach { entry ->
                        val on = panel == entry
                        val active = on || (entry == Panel.EFFECTS && !fx.isDefault)
                        val pillBg by animateColorAsState(
                            targetValue = if (on) scheme.primaryContainer else Color.Transparent,
                            animationSpec = tween(180),
                            label = "panelPill"
                        )
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(pillBg)
                                .then(
                                    if (on) {
                                        Modifier.border(
                                            0.6.dp,
                                            scheme.primary.copy(alpha = 0.38f),
                                            RoundedCornerShape(999.dp)
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable { panel = if (on) null else entry },
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                entry.icon,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = when {
                                    on -> scheme.onPrimaryContainer
                                    active -> scheme.primary
                                    else -> scheme.onSurfaceVariant
                                }
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                entry.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = when {
                                    on -> scheme.onPrimaryContainer
                                    active -> scheme.primary
                                    else -> scheme.onSurfaceVariant
                                },
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (fullscreenLyrics) {
                FullscreenLyrics(
                    track = track,
                    lines = lyricLines,
                    plainText = lyrics?.plainText,
                    positionMs = state.positionMs + lyricsExtras.offsetMs,
                    translation = lyricsExtras.translation,
                    playing = state.isPlaying,
                    onTogglePlayPause = onTogglePlayPause,
                    onClose = { fullscreenLyrics = false }
                )
            }
        }
    }
}

@Composable
private fun TopBar(
    track: Track?,
    title: String,
    sleep: Sleep,
    onCollapse: () -> Unit,
    onSleep: (Int) -> Unit,
    onSleepEndOfSong: () -> Unit,
    onCancelSleep: () -> Unit
) {
    val actions = LocalTrackActions.current
    var sleepMenu by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlassCircleButton(
            icon = Icons.Default.KeyboardArrowDown,
            contentDescription = "Close player",
            size = 38.dp,
            iconSize = 22.dp,
            onClick = onCollapse
        )
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                letterSpacing = 1.6.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f)
        )
        Box {
            Row(
                modifier = Modifier
                    .height(38.dp)
                    .liquidGlassSurface(shape = RoundedCornerShape(999.dp), highlighted = sleep != Sleep.Off)
                    .clickable { sleepMenu = true }
                    .padding(horizontal = if (sleep == Sleep.Off) 10.dp else 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (sleep == Sleep.Off) Icons.Default.BedtimeOff else Icons.Default.Bedtime,
                    contentDescription = "Sleep timer",
                    tint = if (sleep == Sleep.Off) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                SleepCountdown(sleep)
            }
            DropdownMenu(expanded = sleepMenu, onDismissRequest = { sleepMenu = false }) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(
                        "Sleep timer",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Stops the music after a while, or when this song ends.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SleepTimer.CHOICES.forEach { minutes ->
                    DropdownMenuItem(
                        text = { Text("$minutes minutes") },
                        onClick = { sleepMenu = false; onSleep(minutes) }
                    )
                }
                DropdownMenuItem(
                    text = {
                        Column {
                            Text("When this song ends")
                            Text(
                                "Stops the music when the song that's on now ends.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    onClick = { sleepMenu = false; onSleepEndOfSong() }
                )
                if (sleep != Sleep.Off) {
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text("Turn off")
                                Text(
                                    "Cancels the sleep timer.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        onClick = { sleepMenu = false; onCancelSleep() }
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Box {
            GlassCircleButton(
                icon = Icons.Default.MoreVert,
                contentDescription = "More for this song",
                size = 38.dp,
                iconSize = 20.dp,
                enabled = track != null,
                onClick = { more = true }
            )
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                if (track != null) {
                    if (!track.album.isNullOrBlank()) {
                        DropdownMenuItem(
                            text = { MenuItemLabel("Go to album", track.album) },
                            leadingIcon = { Icon(Icons.Default.Album, null) },
                            onClick = { more = false; onCollapse(); actions.goToAlbum(track) }
                        )
                    }
                    if (!track.artist.isNullOrBlank()) {
                        DropdownMenuItem(
                            text = { MenuItemLabel("Go to artist", track.artist) },
                            leadingIcon = { Icon(Icons.Default.Person, null) },
                            onClick = { more = false; onCollapse(); actions.goToArtist(track) }
                        )
                    }
                    DropdownMenuItem(
                        text = { MenuItemLabel("Add to playlist", "Pick a playlist to put the song in.") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) },
                        onClick = { more = false; actions.addToPlaylist(track) }
                    )
                    DropdownMenuItem(
                        text = { MenuItemLabel("Fix…", "Looks up the right title, artist and cover.") },
                        leadingIcon = { Icon(Icons.Default.AutoFixHigh, null) },
                        onClick = { more = false; actions.fix(track) }
                    )
                    DropdownMenuItem(
                        text = { MenuItemLabel("Edit details…", "Change the title, artist, album, year or genre.") },
                        leadingIcon = { Icon(Icons.Default.Edit, null) },
                        onClick = { more = false; actions.edit(track) }
                    )
                    DropdownMenuItem(
                        text = { MenuItemLabel("Share", "Send this audio file to another app.") },
                        leadingIcon = { Icon(Icons.Default.Share, null) },
                        onClick = { more = false; actions.share(track) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MenuItemLabel(title: String, note: String?) {
    Column {
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!note.isNullOrBlank()) {
            Text(
                note,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Minutes left, or "end", counted down live while the timer runs. */
@Composable
private fun SleepCountdown(sleep: Sleep) {
    when (sleep) {
        is Sleep.At -> {
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(sleep) {
                while (true) {
                    now = System.currentTimeMillis()
                    delay(1_000)
                }
            }
            val left = ((sleep.endsAtMs - now) / 1000).coerceAtLeast(0)
            Spacer(Modifier.width(4.dp))
            Text(
                "%d:%02d".format(left / 60, left % 60),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.primary
            )
        }
        Sleep.EndOfSong -> {
            Spacer(Modifier.width(4.dp))
            Text("End", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Sleep.Off -> Unit
    }
}

@Composable
private fun Stars(rating: Int, onRate: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        (1..5).forEach { star ->
            Icon(
                imageVector = if (star <= rating) Icons.Default.Star else Icons.Default.StarBorder,
                contentDescription = "$star of 5",
                tint = if (star <= rating) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    // Tapping the star already set clears the rating.
                    .clickable { onRate(if (star == rating) 0 else star) }
                    .padding(2.dp)
            )
        }
    }
}

@Composable
private fun Scrubber(state: PlaybackState, onSeek: (Float) -> Unit) {
    // While the thumb is held, show the finger position rather than the player's.
    var scrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }
    val shown = if (scrubbing) scrubValue else state.progress
    val markA = state.abStartMs?.takeIf { state.durationMs > 0L }?.let { (it.toFloat() / state.durationMs).coerceIn(0f, 1f) }
    val markB = state.abEndMs?.takeIf { state.durationMs > 0L }?.let { (it.toFloat() / state.durationMs).coerceIn(0f, 1f) }

    Column {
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
            markB = markB
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val tabular = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
            Text(
                text = (shown * state.durationMs).toLong().asDuration(),
                style = tabular,
                color = if (scrubbing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (state.abStartMs != null) {
                Text(
                    text = if (state.abEndMs != null) {
                        "A ${state.abStartMs.asDuration()} – B ${state.abEndMs.asDuration()}"
                    } else {
                        "A ${state.abStartMs.asDuration()} – B …"
                    },
                    style = tabular,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = state.durationMs.asDuration(),
                style = tabular,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Controls(
    state: PlaybackState,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onToggleShuffle, modifier = Modifier.size(44.dp)) {
            Icon(
                imageVector = Icons.Default.Shuffle,
                contentDescription = if (state.shuffleEnabled) "Shuffle on" else "Shuffle off",
                tint = if (state.shuffleEnabled) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.78f),
                modifier = Modifier.size(22.dp)
            )
        }
        IconButton(onClick = onPrevious, modifier = Modifier.size(54.dp)) {
            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(34.dp))
        }
        Box(
            modifier = Modifier
                .size(68.dp)
                .shadow(
                    elevation = 18.dp,
                    shape = CircleShape,
                    ambientColor = scheme.primary.copy(alpha = 0.50f),
                    spotColor = scheme.primary.copy(alpha = 0.65f)
                )
                .clip(CircleShape)
                .background(scheme.primary)
                .clickable(onClick = onTogglePlayPause),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (state.isPlaying) "Pause" else "Play",
                tint = scheme.onPrimary,
                modifier = Modifier.size(34.dp)
            )
        }
        IconButton(onClick = onNext, enabled = state.hasNext, modifier = Modifier.size(54.dp)) {
            Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(34.dp))
        }
        IconButton(onClick = onCycleRepeat, modifier = Modifier.size(44.dp)) {
            Icon(
                imageVector = if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                contentDescription = when (state.repeatMode) {
                    Player.REPEAT_MODE_ONE -> "Repeat one"
                    Player.REPEAT_MODE_ALL -> "Repeat all"
                    else -> "Repeat off"
                },
                tint = if (state.repeatMode == Player.REPEAT_MODE_OFF) scheme.onSurfaceVariant.copy(alpha = 0.78f) else scheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/**
 * What's coming, in the order it will play - the shuffled order with shuffle
 * on - with each song movable up or down, removable, and the lot clearable.
 */
@Composable
private fun QueuePanel(queue: List<Track>, currentIndex: Int, controls: QueueControls) {
    val upcoming = if (currentIndex >= 0) queue.drop(currentIndex + 1) else queue
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            queue.getOrNull(currentIndex)?.let { current ->
                Text(
                    "Playing now",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                )
                QueueRow(track = current, isCurrent = true, onClick = {}, onUp = null, onDown = null, onRemove = null)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                Text(
                    if (upcoming.isEmpty()) "Nothing after this" else "Up next · ${upcoming.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (upcoming.isNotEmpty()) TextButton(onClick = controls.onClear) { Text("Clear") }
            }
        }
        itemsIndexed(upcoming, key = { i, t -> "${currentIndex + 1 + i}-${t.id}" }) { offset, item ->
            val position = currentIndex + 1 + offset
            QueueRow(
                track = item,
                isCurrent = false,
                onClick = { controls.onJump(position) },
                onUp = if (offset > 0) ({ controls.onMove(position, position - 1) }) else null,
                onDown = if (offset < upcoming.lastIndex) ({ controls.onMove(position, position + 1) }) else null,
                onRemove = { controls.onRemove(position) }
            )
        }
        item { Spacer(Modifier.height(16.dp)) }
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = !isCurrent, onClick = onClick)
            .background(
                if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent
            )
            .padding(start = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Artwork(track = track, size = 40.dp, cornerRadius = 6.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = listOfNotNull(track.artist ?: "Unknown artist", track.durationMs.takeIf { it > 0 }?.asDuration())
                    .joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onUp != null || onDown != null) {
            IconButton(onClick = { onUp?.invoke() }, enabled = onUp != null, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.KeyboardArrowUp, "Move up")
            }
            IconButton(onClick = { onDown?.invoke() }, enabled = onDown != null, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.KeyboardArrowDown, "Move down")
            }
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Close, "Take out of the queue", Modifier.size(18.dp))
            }
        }
    }
}
