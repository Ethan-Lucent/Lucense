package com.exo.musicplayer.ui.trim

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefIconCircle
import com.exo.musicplayer.ui.theme.RefPrimaryButton
import com.exo.musicplayer.ui.theme.RefSecondaryButton
import com.exo.musicplayer.ui.theme.refCard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.exo.musicplayer.data.audio.Trim
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.youtube.PreviewLabel
import com.exo.musicplayer.data.youtube.YouTubePreviewPlayer
import com.exo.musicplayer.ui.theme.SongShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Bars across the waveform. */
private const val BARS = 120

/**
 * Cut a song down and keep the piece as a new song: Riff's trimmer
 * (github.com/rootscripts/riff, MIT). The song is drawn as its loudness; the
 * two handles mark what is kept, and the preview plays just that stretch in
 * the small player, leaving the queue alone.
 */
@Composable
fun TrimScreen(
    track: Track,
    preview: YouTubePreviewPlayer,
    /** Pauses the library's music, so the preview isn't played over it. */
    onPausePlayer: () -> Unit,
    onSave: suspend (startMs: Long, endMs: Long, withEffects: Boolean) -> Result<Track>,
    onClose: () -> Unit,
    effectsOn: Boolean = false,
    effectsLabel: String = ""
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val tokens = LocalUiTokens.current
        Surface(Modifier.fillMaxSize(), color = tokens.canvas) {
            Trimmer(track, preview, onPausePlayer, onSave, onClose, effectsOn, effectsLabel)
        }
    }
}

private class Wave(val bars: FloatArray, val lengthMs: Long, val reading: Boolean)

@Composable
private fun Trimmer(
    track: Track,
    preview: YouTubePreviewPlayer,
    onPausePlayer: () -> Unit,
    onSave: suspend (Long, Long, Boolean) -> Result<Track>,
    onClose: () -> Unit,
    effectsOn: Boolean,
    effectsLabel: String
) {
    // The song's loudness, read once: a value every 10 ms, shown as it fills in.
    // Its length comes from what was read, which beats a tag that has it wrong.
    var wave by remember(track.id) { mutableStateOf(Wave(FloatArray(BARS), track.durationMs, reading = true)) }
    LaunchedEffect(track.id) {
        val shape = SongShape(track.id)
        val poll = launch {
            while (isActive) {
                delay(150)
                wave = Wave(Trim.bars(shape.slices, shape.filled, BARS), track.durationMs, reading = true)
            }
        }
        shape.load(track.filePath)
        poll.cancel()
        val filled = shape.filled
        wave = if (filled > 0) {
            Wave(Trim.bars(shape.slices.copyOf(filled), filled, BARS), filled * 10L, reading = false)
        } else {
            Wave(FloatArray(BARS), track.durationMs, reading = false)
        }
    }
    val lengthMs = wave.lengthMs

    var startMs by remember(track.id) { mutableStateOf(0L) }
    // Null is "to the end", so it follows the length once the whole song is read.
    var endSet by remember(track.id) { mutableStateOf<Long?>(null) }
    val endMs = (endSet ?: lengthMs).coerceAtMost(lengthMs)
    var saving by remember { mutableStateOf(false) }
    var withEffects by remember(track.id) { mutableStateOf(effectsOn) }
    val bakeEffects = effectsOn && withEffects
    var saved by remember { mutableStateOf<Track?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun setStart(ms: Long) {
        startMs = ms.coerceIn(0L, (endMs - Trim.MIN_LENGTH_MS).coerceAtLeast(0L))
        saved = null
    }

    fun setEnd(ms: Long) {
        val end = ms.coerceIn((startMs + Trim.MIN_LENGTH_MS).coerceAtMost(lengthMs), lengthMs)
        endSet = if (end >= lengthMs) null else end
        saved = null
    }

    val key = "trim:${track.id}"
    val state by preview.state.collectAsState()
    val mine = state.videoId?.startsWith("$key#") == true
    val previewFrom = if (mine) state.videoId?.substringAfterLast('#')?.substringBefore('-')?.toLongOrNull() else null
    var playhead by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(mine, state.playing, previewFrom) {
        if (!mine || previewFrom == null || state.ended) {
            playhead = null
            return@LaunchedEffect
        }
        while (isActive && state.playing) {
            withFrameMillis { }
            playhead = previewFrom + preview.positionMs()
        }
    }
    DisposableEffect(key) {
        onDispose { if (preview.state.value.videoId?.startsWith("$key#") == true) preview.stop() }
    }

    fun hear(from: Long, to: Long) {
        onPausePlayer()
        // A new key for every stretch, so asking for another starts it rather than stopping this one.
        preview.toggle(
            "$key#$from-$to",
            PreviewLabel("Trim: ${track.title}", track.artist, track.artPath),
            clip = from..to
        ) { track.filePath }
    }

    val tokens = LocalUiTokens.current
    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("TRIM", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = tokens.accent)
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    track.artist.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary,
                    maxLines = 1
                )
            }
            RefIconCircle(icon = Icons.Default.Close, contentDescription = "Close", onClick = onClose, size = 36.dp)
        }
        Spacer(Modifier.height(18.dp))

        Waveform(
            bars = wave.bars,
            lengthMs = lengthMs,
            startMs = startMs,
            endMs = endMs,
            playheadMs = playhead,
            onStart = ::setStart,
            onEnd = ::setEnd,
            modifier = Modifier.fillMaxWidth().height(140.dp)
        )
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0:00.0", style = MaterialTheme.typography.labelSmall, color = tokens.textTertiary)
            if (wave.reading) {
                Text("Reading the song…", style = MaterialTheme.typography.labelSmall, color = tokens.textTertiary)
            }
            Text(Trim.clock(lengthMs), style = MaterialTheme.typography.labelSmall, color = tokens.textTertiary)
        }
        Text(
            "Drag a handle, or tap near one to move it there.",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.textTertiary,
            modifier = Modifier.padding(top = 6.dp)
        )

        Spacer(Modifier.height(16.dp))
        CutRow("Start", startMs, { setStart(startMs - Trim.NUDGE_MS) }, { setStart(startMs + Trim.NUDGE_MS) })
        CutRow("End", endMs, { setEnd(endMs - Trim.NUDGE_MS) }, { setEnd(endMs + Trim.NUDGE_MS) })
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Kept", style = MaterialTheme.typography.bodyLarge, color = tokens.textSecondary, modifier = Modifier.width(64.dp))
            Text(Trim.clock(endMs - startMs), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = tokens.textPrimary)
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RefSecondaryButton(
                label = "Play the cut",
                icon = Icons.Default.PlayArrow,
                enabled = lengthMs > 0,
                onClick = { hear(startMs, endMs) },
                modifier = Modifier.weight(1f)
            )
            RefSecondaryButton(
                label = "Hear the end",
                icon = Icons.Default.SkipNext,
                enabled = lengthMs > 0,
                onClick = { hear((endMs - Trim.END_PREVIEW_MS).coerceAtLeast(startMs), endMs) },
                modifier = Modifier.weight(1f)
            )
        }
        if (mine && !state.ended) {
            RefSecondaryButton(
                label = "Stop",
                icon = Icons.Default.Stop,
                onClick = { preview.stop() },
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        Spacer(Modifier.height(14.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .refCard(shape = RoundedCornerShape(12.dp), bg = tokens.elevated, border = tokens.hairline)
                .clickable(enabled = effectsOn) { withEffects = !withEffects }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (effectsOn) "With active effects ($effectsLabel)" else "Bake active effects & stem splitter",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (effectsOn) tokens.textPrimary else tokens.textTertiary
                )
                Text(
                    if (effectsOn) "Renders speed, pitch, reverb, EQ, character FX, and stem splitter levels into the new song."
                    else "Turn on Effects or Stem Splitter first to bake them into the trimmed song.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textTertiary
                )
            }
            androidx.compose.material3.Switch(
                checked = bakeEffects,
                onCheckedChange = { withEffects = it },
                enabled = effectsOn
            )
        }

        Spacer(Modifier.height(12.dp))
        Text(
            if (bakeEffects) {
                "Rendered through your active effects and stem splitter into a new song. The original stays untouched."
            } else {
                "Lossless: the audio is cut, not encoded again, so it sounds exactly as before. A cut lands within " +
                    "a few hundredths of a second. The piece is added to your library as a new song; the original stays."
            },
            style = MaterialTheme.typography.bodySmall,
            color = tokens.textTertiary
        )
        Spacer(Modifier.height(14.dp))
        RefPrimaryButton(
            label = if (saving) "Saving…" else "Save as a new song",
            icon = Icons.Default.ContentCut,
            enabled = !saving && lengthMs > 0 && endMs - startMs >= Trim.MIN_LENGTH_MS && (startMs > 0 || endMs < lengthMs || bakeEffects),
            onClick = {
                saving = true
                problem = null
                scope.launch {
                    onSave(startMs, endMs, bakeEffects)
                        .onSuccess { saved = it }
                        .onFailure { problem = "Couldn't save it: ${it.message}" }
                    saving = false
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        problem?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
        }
        saved?.let {
            Text(
                "Saved as “${it.title}”, and added to your library.",
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.accent,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
private fun CutRow(label: String, ms: Long, onEarlier: () -> Unit, onLater: () -> Unit) {
    val tokens = LocalUiTokens.current
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = tokens.textSecondary, modifier = Modifier.width(64.dp))
        Box(
            Modifier
                .size(38.dp)
                .refCard(shape = RoundedCornerShape(10.dp), bg = tokens.elevated, border = tokens.hairline)
                .clickable(onClick = onEarlier),
            contentAlignment = Alignment.Center
        ) { Text("−", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary) }
        Text(
            Trim.clock(ms),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = tokens.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(96.dp)
        )
        Box(
            Modifier
                .size(38.dp)
                .refCard(shape = RoundedCornerShape(10.dp), bg = tokens.elevated, border = tokens.hairline)
                .clickable(onClick = onLater),
            contentAlignment = Alignment.Center
        ) { Text("+", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary) }
    }
}

/**
 * The song's loudness as bars, the kept stretch bright and the rest faint,
 * with a handle at each end. A touch moves whichever handle is nearer, and a
 * drag carries on from there.
 */
@Composable
private fun Waveform(
    bars: FloatArray,
    lengthMs: Long,
    startMs: Long,
    endMs: Long,
    playheadMs: Long?,
    onStart: (Long) -> Unit,
    onEnd: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalUiTokens.current
    val accent = tokens.accent
    val faint = tokens.textTertiary.copy(alpha = 0.35f)
    val shade = tokens.canvas.copy(alpha = 0.55f)
    val handle = tokens.textPrimary
    val latest = remember { object { var start = 0L; var end = 0L; var length = 0L } }
    latest.start = startMs
    latest.end = endMs
    latest.length = lengthMs

    Canvas(
        modifier
            .refCard(shape = RoundedCornerShape(14.dp), bg = tokens.elevated, border = tokens.hairline)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (latest.length <= 0) return@awaitEachGesture
                    // Inset, so a handle at either end is drawn whole.
                    val pad = 12.dp.toPx()
                    fun at(x: Float): Long =
                        ((x - pad) / (size.width - 2 * pad) * latest.length).toLong().coerceIn(0L, latest.length)
                    val pressed = at(down.position.x)
                    val moveStart = abs(pressed - latest.start) <= abs(pressed - latest.end)
                    if (moveStart) onStart(pressed) else onEnd(pressed)
                    drag(down.id) { change ->
                        change.consume()
                        val ms = at(change.position.x)
                        if (moveStart) onStart(ms) else onEnd(ms)
                    }
                }
            }
    ) {
        if (lengthMs <= 0) return@Canvas
        val pad = 12.dp.toPx()
        val span = size.width - 2 * pad
        val step = span / BARS
        val middle = size.height / 2
        val startX = pad + startMs.toFloat() / lengthMs * span
        val endX = pad + endMs.toFloat() / lengthMs * span
        bars.forEachIndexed { i, value ->
            val x = pad + i * step + step / 2
            val height = (value * (size.height - 24f)).coerceAtLeast(3f)
            drawRoundRect(
                color = if (x in startX..endX) accent else faint,
                topLeft = Offset(x - step * 0.32f, middle - height / 2),
                size = Size(step * 0.64f, height),
                cornerRadius = CornerRadius(step * 0.3f)
            )
        }
        drawRect(shade, Offset.Zero, Size(startX, size.height))
        drawRect(shade, Offset(endX, 0f), Size(size.width - endX, size.height))
        val knob = 8.dp.toPx()
        for (x in listOf(startX, endX)) {
            drawRect(handle, Offset(x - 2f, 0f), Size(4f, size.height))
            drawRoundRect(handle, Offset(x - knob, middle - knob * 2.2f), Size(knob * 2, knob * 4.4f), CornerRadius(knob))
        }
        playheadMs?.let {
            val x = pad + it.toFloat() / lengthMs * span
            drawRect(accent, Offset(x - 1.5f, 0f), Size(3f, size.height))
        }
    }
}
