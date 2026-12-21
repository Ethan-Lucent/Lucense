package com.exo.musicplayer.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.exo.musicplayer.data.db.Lyrics
import com.exo.musicplayer.data.lyrics.LrcParser
import com.exo.musicplayer.data.lyrics.LyricLine
import com.exo.musicplayer.ui.common.LineSlider
import com.exo.musicplayer.ui.theme.LocalLyricsColors
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefGlassPill
import com.exo.musicplayer.ui.theme.RefPrimaryButton
import com.exo.musicplayer.ui.theme.RefSecondaryButton
import kotlin.math.abs

/**
 * What the lyrics panel can do beyond showing them: move them in time, and
 * translate them. Both are Riff's (github.com/rootscripts/riff, MIT).
 */
class LyricsExtras(
    /** How far the lyrics are moved for this song; positive shows each line sooner. */
    val offsetMs: Long,
    /** A translation, one line per line of the lyrics, or null when none is showing. */
    val translation: List<String>?,
    val translating: Boolean,
    /** "Translated from Portuguese", or why it couldn't be. */
    val note: String?,
    val onNudge: (Long) -> Unit,
    val onResetOffset: () -> Unit,
    /** Translates, or hides the translation when one is showing. */
    val onTranslate: () -> Unit,
    /** Tries the next enabled lyrics service when the current match is wrong or unsynced. */
    val onTryAnotherSource: (() -> Unit)? = null,
    /** Searches under a custom title/artist without touching file tags. */
    val onSearchCustom: ((title: String, artist: String?) -> Unit)? = null,
    val initialSearchTitle: String = "",
    val initialSearchArtist: String = "",
    val speed: Float = LrcParser.DEFAULT_SPEED,
    val onSpeedChange: (Float) -> Unit = {},
    val onResetSpeed: () -> Unit = {},
    val availableProviders: List<String> = emptyList(),
    val onCheckProvider: ((String) -> Unit)? = null
)

/** How much one tap moves the lyrics. */
private const val NUDGE_MS = 250L

/** "0.5 s sooner", "1.25 s later" or "on time". */
internal fun offsetLabel(offsetMs: Long): String = when {
    offsetMs == 0L -> "on time"
    else -> {
        val seconds = abs(offsetMs) / 1000.0
        val text = if (seconds % 1.0 == 0.0) "${seconds.toInt()}" else "%.2f".format(seconds).trimEnd('0')
        "$text s ${if (offsetMs > 0) "sooner" else "later"}"
    }
}

@Composable
fun LyricsPanel(
    lyrics: Lyrics?,
    lines: List<LyricLine>,
    positionMs: Long,
    busy: Boolean,
    message: String?,
    extras: LyricsExtras,
    onFetch: () -> Unit,
    onSave: (String) -> Unit,
    onDelete: () -> Unit,
    onFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
    onSeekTo: ((Long) -> Unit)? = null
) {
    var editing by remember(lyrics?.trackId) { mutableStateOf(false) }
    var searchingCustom by remember(lyrics?.trackId) { mutableStateOf(false) }

    if (editing) {
        LyricsEditor(
            initial = lyrics?.syncedText?.takeIf { it.isNotBlank() } ?: lyrics?.plainText.orEmpty(),
            onSave = { onSave(it); editing = false },
            onDismiss = { editing = false }
        )
    }
    if (searchingCustom && extras.onSearchCustom != null) {
        CustomLyricsSearchDialog(
            initialTitle = extras.initialSearchTitle,
            initialArtist = extras.initialSearchArtist,
            onSearch = { title, artist ->
                searchingCustom = false
                extras.onSearchCustom.invoke(title, artist)
            },
            onDismiss = { searchingCustom = false }
        )
    }

    val hasWords = lines.isNotEmpty() || !lyrics?.plainText.isNullOrBlank()

    Column(modifier.fillMaxSize()) {
        if (hasWords && !busy) {
            LyricsTools(
                extras = extras,
                synced = lines.isNotEmpty(),
                canRefetch = lyrics != null && !lyrics.isManual,
                currentSource = lyrics?.source,
                onFetch = onFetch,
                onSearchCustomClick = extras.onSearchCustom?.let { { searchingCustom = true } },
                statusMessage = message,
                onFullscreen = onFullscreen
            )
        }

        when {
            busy -> Centered {
                CircularProgressIndicator()
                Spacer(Modifier.height(14.dp))
                Text(
                    "Looking for lyrics…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            lines.isNotEmpty() -> SyncedLyrics(
                lines = lines,
                positionMs = LrcParser.effectivePositionMs(positionMs, extras.offsetMs, extras.speed),
                translation = extras.translation,
                onSeekTo = onSeekTo?.let { seek ->
                    { lineTimeMs -> seek(LrcParser.audioPositionForLine(lineTimeMs, extras.offsetMs, extras.speed)) }
                },
                modifier = Modifier.weight(1f)
            )

            !lyrics?.plainText.isNullOrBlank() -> SelectionContainer(Modifier.weight(1f)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp, horizontal = 22.dp)
                ) {
                    val plain = lyrics?.plainText.orEmpty().lines()
                    val translation = extras.translation
                    if (translation == null) {
                        Text(
                            text = plain.joinToString("\n"),
                            color = Color.White.copy(alpha = 0.90f),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 30.sp
                        )
                    } else {
                        plain.forEachIndexed { i, line ->
                            Text(
                                text = line,
                                color = Color.White.copy(alpha = 0.92f),
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 28.sp
                            )
                            translation.getOrNull(i)?.takeIf { it.isNotBlank() }?.let {
                                Text(
                                    it,
                                    fontSize = 15.sp,
                                    fontStyle = FontStyle.Italic,
                                    color = Color.White.copy(alpha = 0.62f)
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                }
            }

            else -> Centered {
                Icon(
                    imageVector = Icons.Rounded.MusicOff,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.35f),
                    modifier = Modifier.size(44.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = message ?: "No lyrics found",
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(18.dp))
                RefPrimaryButton(
                    label = "Search for lyrics",
                    icon = Icons.Default.Search,
                    onClick = onFetch
                )
                if (extras.onSearchCustom != null) {
                    Spacer(Modifier.height(8.dp))
                    RefSecondaryButton(
                        label = "Search as…",
                        icon = Icons.Default.Search,
                        onClick = { searchingCustom = true }
                    )
                }
                Spacer(Modifier.height(8.dp))
                RefSecondaryButton(
                    label = "Type them in",
                    icon = Icons.Default.Edit,
                    onClick = { editing = true }
                )
                if (extras.availableProviders.size > 1 && extras.onCheckProvider != null) {
                    var serviceMenuOpen by remember { mutableStateOf(false) }
                    Spacer(Modifier.height(8.dp))
                    Box {
                        RefSecondaryButton(
                            label = "Check another service",
                            icon = Icons.Rounded.KeyboardArrowDown,
                            onClick = { serviceMenuOpen = true }
                        )
                        DropdownMenu(
                            expanded = serviceMenuOpen,
                            onDismissRequest = { serviceMenuOpen = false }
                        ) {
                            extras.availableProviders.forEach { provider ->
                                DropdownMenuItem(
                                    text = { Text(provider) },
                                    onClick = {
                                        serviceMenuOpen = false
                                        extras.onCheckProvider.invoke(provider)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (lyrics != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val sourceLabel = when {
                    lyrics.isManual -> "Added by you"
                    lyrics.source.isBlank() || lyrics.source == Lyrics.SOURCE_FETCHED -> "From lyrics service"
                    else -> "From ${lyrics.source}"
                }
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { editing = true }) {
                    Icon(Icons.Default.Edit, null, tint = Color.White.copy(alpha = 0.88f), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Edit", color = Color.White.copy(alpha = 0.88f))
                }
                TextButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, null, tint = Color.White.copy(alpha = 0.88f), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Remove", color = Color.White.copy(alpha = 0.88f))
                }
            }
        }
    }
}

/** Translate, move the lyrics in time when they're early or late, retry sources, and go fullscreen. */
@Composable
private fun LyricsTools(
    extras: LyricsExtras,
    synced: Boolean,
    canRefetch: Boolean,
    currentSource: String?,
    onFetch: () -> Unit,
    onSearchCustomClick: (() -> Unit)?,
    statusMessage: String?,
    onFullscreen: () -> Unit
) {
    val tokens = LocalUiTokens.current
    val hPad = Modifier.padding(horizontal = 16.dp)
    var serviceMenuOpen by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().then(hPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RefGlassPill(
                label = if (extras.translating) "Translating…" else if (extras.translation != null) "Hide translation" else "Translate",
                selected = extras.translation != null,
                icon = Icons.Default.Translate,
                onClick = { if (!extras.translating) extras.onTranslate() }
            )
            Spacer(Modifier.weight(1f))
            if (synced) {
                RefGlassPill(
                    label = "−",
                    selected = false,
                    onClick = { extras.onNudge(-NUDGE_MS) }
                )
                Text(
                    text = offsetLabel(extras.offsetMs),
                    fontSize = 11.5.sp,
                    color = Color.White.copy(alpha = 0.65f)
                )
                RefGlassPill(
                    label = "+",
                    selected = false,
                    onClick = { extras.onNudge(NUDGE_MS) }
                )
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.48f))
                    .clickable(onClick = onFullscreen),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Fullscreen, "Fullscreen lyrics", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
        if (synced) {
            Spacer(Modifier.height(6.dp))
            Column(modifier = Modifier.fillMaxWidth().then(hPad)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Speed",
                        fontSize = 11.5.sp,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                    RefGlassPill(
                        label = "−",
                        selected = false,
                        onClick = { extras.onSpeedChange(extras.speed - LrcParser.SPEED_STEP) }
                    )
                    RefGlassPill(
                        label = LrcParser.formatSpeed(extras.speed),
                        selected = extras.speed != LrcParser.DEFAULT_SPEED,
                        onClick = extras.onResetSpeed,
                        modifier = Modifier.widthIn(min = 56.dp)
                    )
                    RefGlassPill(
                        label = "+",
                        selected = false,
                        onClick = { extras.onSpeedChange(extras.speed + LrcParser.SPEED_STEP) }
                    )
                }
                Spacer(Modifier.height(4.dp))
                LineSlider(
                    value = LrcParser.speedToSliderPosition(extras.speed),
                    onValueChange = { frac ->
                        extras.onSpeedChange(LrcParser.sliderPositionToSpeed(frac))
                    },
                    from = 0.5f,
                    description = "Synced lyrics speed",
                    activeColor = if (extras.speed != LrcParser.DEFAULT_SPEED) LocalUiTokens.current.accent else Color.White,
                    trackColor = Color.White.copy(alpha = 0.22f),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .then(hPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (canRefetch) {
                RefGlassPill(
                    label = "Look again",
                    selected = false,
                    icon = Icons.Rounded.Refresh,
                    onClick = onFetch
                )
                if (extras.onTryAnotherSource != null) {
                    RefGlassPill(
                        label = "Next service",
                        selected = false,
                        icon = Icons.Default.SwapHoriz,
                        onClick = extras.onTryAnotherSource
                    )
                }
                if (extras.availableProviders.size > 1 && extras.onCheckProvider != null) {
                    Box {
                        RefGlassPill(
                            label = "Service",
                            selected = serviceMenuOpen,
                            icon = Icons.Rounded.KeyboardArrowDown,
                            onClick = { serviceMenuOpen = true }
                        )
                        DropdownMenu(
                            expanded = serviceMenuOpen,
                            onDismissRequest = { serviceMenuOpen = false }
                        ) {
                            extras.availableProviders.forEach { provider ->
                                val isCurrent = provider == currentSource
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (isCurrent) "$provider (current)" else provider,
                                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isCurrent) tokens.accent else tokens.textPrimary
                                        )
                                    },
                                    onClick = {
                                        serviceMenuOpen = false
                                        extras.onCheckProvider.invoke(provider)
                                    }
                                )
                            }
                        }
                    }
                }
            }
            if (onSearchCustomClick != null) {
                RefGlassPill(
                    label = "Search as…",
                    selected = false,
                    icon = Icons.Default.Search,
                    onClick = onSearchCustomClick
                )
            }
        }
        statusMessage?.let {
            Text(
                it,
                fontSize = 11.5.sp,
                color = Color.White.copy(alpha = 0.72f),
                modifier = Modifier.then(hPad).padding(top = 5.dp)
            )
        }
        extras.note?.let {
            Text(
                it,
                fontSize = 11.5.sp,
                color = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.then(hPad).padding(top = 4.dp)
            )
        }
    }
}

/** Highlights the active lyric line with crisp scale & opacity animation and supports tap-to-seek. */
@Composable
private fun SyncedLyrics(
    lines: List<LyricLine>,
    positionMs: Long,
    translation: List<String>?,
    onSeekTo: ((Long) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val active = LrcParser.activeIndex(lines, positionMs)
    val listState = rememberLazyListState()

    LaunchedEffect(active) {
        if (active >= 0) {
            runCatching { listState.animateScrollToItem(maxOf(0, active - 2)) }
        }
    }

    SelectionContainer(modifier.fillMaxWidth()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = 24.dp, bottom = 120.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            itemsIndexed(lines) { index, line ->
                val isActive = index == active
                val scale by animateFloatAsState(
                    targetValue = if (isActive) 1.03f else 0.95f,
                    animationSpec = tween(260),
                    label = "lyricScale"
                )
                val alpha by animateFloatAsState(
                    targetValue = if (isActive) 1f else 0.35f,
                    animationSpec = tween(260),
                    label = "lyricAlpha"
                )
                val activeColor = LocalLyricsColors.current.active ?: Color.White
                val inactiveColor = LocalLyricsColors.current.inactive ?: Color.White
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = onSeekTo != null) {
                            onSeekTo?.invoke(line.timeMs)
                        }
                        .padding(horizontal = 24.dp, vertical = 10.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            this.alpha = alpha
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        }
                ) {
                    Text(
                        text = line.text.ifBlank { "♪" },
                        fontSize = 25.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp,
                        color = if (isActive) activeColor else inactiveColor
                    )
                    translation?.getOrNull(index)?.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            it,
                            fontSize = 16.sp,
                            fontStyle = FontStyle.Italic,
                            fontWeight = FontWeight.Medium,
                            color = (if (isActive) activeColor else inactiveColor).copy(alpha = 0.78f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsEditor(
    initial: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lyrics") },
        text = {
            Column {
                Text(
                    "Paste or type the lyrics. If you paste an LRC file with " +
                        "[00:12.34] timestamps, they'll be kept and the lines will " +
                        "highlight in time with the music.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("Lyrics…") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 340.dp)
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun CustomLyricsSearchDialog(
    initialTitle: String,
    initialArtist: String,
    onSearch: (title: String, artist: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    var artist by remember(initialArtist) { mutableStateOf(initialArtist) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search lyrics as…") },
        text = {
            Column {
                Text(
                    "Look up lyrics using a cleaner title or artist without modifying your file's tags.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Song title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artist (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSearch(title.trim(), artist.trim().takeIf { it.isNotEmpty() }) },
                enabled = title.isNotBlank()
            ) { Text("Search") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) { content() }
    }
}
