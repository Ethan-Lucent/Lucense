package com.exo.musicplayer.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeDialog
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindow
import com.exo.musicplayer.data.audio.Trim
import com.exo.musicplayer.data.audio.TrimMode
import com.exo.musicplayer.desktop.audio.Decoder
import com.exo.musicplayer.desktop.data.DesktopController
import com.exo.musicplayer.desktop.data.EffectTrim
import com.exo.musicplayer.desktop.library.DesktopTrack
import com.exo.musicplayer.desktop.system.Explorer
import java.awt.Dialog
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Bars across the waveform. */
private const val BARS = 240

/** Zoom levels offered in the waveform toolbar. */
private val ZOOM_LEVELS = listOf(1f, 2f, 4f, 8f)

/** Numbers that keep their width as they change, so a readout doesn't jitter while a handle is dragged. */
private const val TABULAR = "tnum"

/** Red enough to read as a problem / cut-out shade on both the dark and the light themes. */
private val Problem = Color(0xFFE5484D)

/**
 * What the Trim window lets its content do with keys and closing: the content
 * sets [onKey], [busy], and [editingText], the window reads them.
 */
internal class TrimHooks {
    var onKey: (KeyEvent) -> Boolean = { false }
    /** Saving: the window stays open until it is done, so the file isn't left half written. */
    var busy = false
    /** Inline timestamp input has focus, so Space/Arrows/Enter go to the text field instead of shortcuts. */
    var editingText = false
}

/**
 * Cut a song down — keeping a section or cutting out an unwanted stretch and
 * keeping the rest — with live zoomable waveform, click-to-listen, drag-to-select,
 * silence trim, and optional baked-in DSP effects.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrimWindow(controller: DesktopController, track: DesktopTrack, owner: Window?, onClose: () -> Unit) {
    val hooks = remember { TrimHooks() }
    val close by rememberUpdatedState(onClose)
    DialogWindow(
        onPreviewKeyEvent = { if (hooks.editingText) false else hooks.onKey(it) },
        create = {
            val screens = runCatching {
                GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map {
                    it.defaultConfiguration.bounds.let { b -> TrimBox(b.x, b.y, b.width, b.height) }
                }
            }.getOrDefault(emptyList())
            val box = trimPlacement(
                controller.settings.trimWindowAt,
                owner?.let { TrimBox(it.x, it.y, it.width, it.height) },
                screens
            )
            ComposeDialog(owner, Dialog.ModalityType.MODELESS).apply {
                title = "Trim · ${track.title}"
                defaultCloseOperation = javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE
                minimumSize = Dimension(TRIM_MIN_W, TRIM_MIN_H)
                setBounds(box.x, box.y, box.w, box.h)
                addWindowListener(object : WindowAdapter() {
                    override fun windowClosing(e: WindowEvent?) {
                        if (!hooks.busy) close()
                    }
                })
                addComponentListener(object : ComponentAdapter() {
                    private fun remember() {
                        if (isShowing) controller.settings.trimWindowAt = TrimBox(x, y, width, height).toString()
                    }
                    override fun componentMoved(e: ComponentEvent?) = remember()
                    override fun componentResized(e: ComponentEvent?) = remember()
                })
            }
        },
        dispose = { it.dispose() }
    ) {
        LucenseDesktopTheme {
            ScaledToWindow(designWidth = 760.dp, designHeight = 560.dp, minScale = 0.72f) {
                if (Glass.on) {
                    val backdrop = remember { GlassBackdrop() }
                    Box(Modifier.fillMaxSize()) {
                        GlassBackground(controller.wallpaper, controller.wallpaperDim, Modifier.matchParentSize(), backdrop)
                        Box(
                            Modifier.fillMaxSize().padding(Glass.GAP)
                                .glassPane(backdrop, RoundedCornerShape(Glass.PANE), Palette.Content, 0.45f)
                        ) { Trimmer(controller, track, onClose, hooks) }
                    }
                } else {
                    Trimmer(controller, track, onClose, hooks)
                }
            }
        }
    }
}

/** The Trim window's state and the preview and save it drives; [TrimPanel] draws it. */
@Composable
internal fun Trimmer(controller: DesktopController, track: DesktopTrack, onClose: () -> Unit, hooks: TrimHooks? = null) {
    val wave by rememberWave(track)
    val lengthMs = wave.lengthMs
    var mode by remember(track.file) { mutableStateOf(TrimMode.KEEP) }
    var startMs by remember(track.file) { mutableStateOf(0L) }
    // Null is "to the end" in KEEP mode, so it follows the decoded length once read.
    var endSet by remember(track.file) { mutableStateOf<Long?>(null) }
    val endMs = (endSet ?: lengthMs).coerceAtMost(lengthMs)

    var zoom by remember(track.file) { mutableStateOf(1f) }
    var panCenterMs by remember(track.file) { mutableStateOf(0L) }
    val viewRange = remember(lengthMs, zoom, panCenterMs) { zoomWindow(lengthMs, zoom, panCenterMs) }
    val visibleBars = remember(wave.slices, wave.filled, wave.bars, lengthMs, viewRange, zoom) {
        if (zoom <= 1.01f || wave.filled <= 0 || lengthMs <= 0L) {
            wave.bars
        } else {
            Trim.sliceBars(wave.slices, wave.filled, viewRange.first, viewRange.last, lengthMs, BARS)
        }
    }
    val silenceBounds = remember(wave.slices, wave.filled, lengthMs, wave.reading) {
        if (wave.reading || wave.filled <= 0) null
        else Trim.detectSilenceBounds(wave.slices.copyOf(wave.filled), lengthMs)
    }

    val effectsOn = !controller.fx.isDefault || !controller.stemMix.isUnity
    var saving by remember { mutableStateOf(false) }
    var withEffects by remember(track.file) { mutableStateOf(effectsOn) }
    var saved by remember { mutableStateOf<File?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val bakeEffects = effectsOn && withEffects
    val minGapMs = if (mode == TrimMode.KEEP) Trim.MIN_LENGTH_MS else Trim.MIN_CUT_OUT_MS

    fun changed() {
        saved = null
        problem = null
    }

    fun setStart(ms: Long) {
        startMs = clampStart(ms, endMs, minGapMs)
        changed()
    }

    fun setEnd(ms: Long) {
        val end = clampEnd(ms, startMs, lengthMs, minGapMs)
        endSet = if (mode == TrimMode.KEEP && end >= lengthMs) null else end
        changed()
    }

    fun setRange(from: Long, to: Long) {
        val a = min(from, to).coerceIn(0L, lengthMs)
        val b = max(from, to).coerceIn(0L, lengthMs)
        if (b - a < minGapMs) return
        startMs = a
        endSet = if (mode == TrimMode.KEEP && b >= lengthMs) null else b
        changed()
    }

    fun switchMode(next: TrimMode) {
        if (next == mode) return
        mode = next
        if (next == TrimMode.REMOVE) {
            // Leaving handles at both ends (0..len) cuts out the entire song; give
            // a sensible middle highlight so users can adjust or paint immediately.
            if (startMs <= 0L && endMs >= lengthMs && lengthMs > Trim.MIN_LENGTH_MS * 2) {
                startMs = (lengthMs * 0.40).roundToLong()
                endSet = (lengthMs * 0.60).roundToLong()
                    .coerceAtLeast(startMs + Trim.MIN_CUT_OUT_MS)
                    .coerceAtMost(lengthMs)
            }
        } else {
            if (endMs - startMs < Trim.MIN_LENGTH_MS && lengthMs >= Trim.MIN_LENGTH_MS) {
                endSet = clampEnd(startMs + Trim.MIN_LENGTH_MS, startMs, lengthMs, Trim.MIN_LENGTH_MS)
            }
        }
        changed()
    }

    // Track which segments the current preview is playing so the playhead maps back onto the waveform.
    val preview by controller.preview.state.collectAsState()
    val key = controller.trimKey(track)
    val mine = preview.videoId?.startsWith("$key#") == true
    val previewing = mine && !preview.ended
    var previewSegments by remember(track.file) { mutableStateOf<List<LongRange>>(emptyList()) }
    var playhead by remember { mutableStateOf<Long?>(null) }
    var cursor by remember(track.file) { mutableStateOf<Long?>(null) }

    LaunchedEffect(mine, preview.playing, previewSegments) {
        if (!mine || previewSegments.isEmpty() || preview.ended) {
            playhead = null
            return@LaunchedEffect
        }
        while (isActive && preview.playing) {
            withFrameMillis { }
            playhead = playheadForSegments(previewSegments, controller.preview.playedMs())
            if (playhead != null) cursor = playhead
        }
    }
    DisposableEffect(key) {
        onDispose { if (controller.preview.state.value.videoId?.startsWith("$key#") == true) controller.stopPreview() }
    }

    fun startSegmentsPreview(segments: List<LongRange>, tag: String) {
        val clean = segments.filter { it.last > it.first }
        if (clean.isEmpty()) return
        previewSegments = clean
        controller.previewTrimSegments(track, clean, tag)
    }

    fun playPrimary() {
        if (lengthMs <= 0L) return
        val kept = Trim.keptRanges(lengthMs, startMs, endMs, mode)
        startSegmentsPreview(kept, if (mode == TrimMode.KEEP) "keep" else "result")
    }

    fun playJoin() {
        if (lengthMs <= 0L) return
        val join = joinPreviewSegments(lengthMs, startMs, endMs)
        startSegmentsPreview(join, "join")
    }

    fun seekAndAudition(atMs: Long) {
        if (lengthMs <= 0L) return
        val clamped = atMs.coerceIn(0L, (lengthMs - 200L).coerceAtLeast(0L))
        cursor = clamped
        val segments = if (mode == TrimMode.REMOVE && clamped < startMs && endMs < lengthMs) {
            listOf(clamped..startMs, endMs..lengthMs)
        } else {
            listOf(clamped..lengthMs)
        }
        startSegmentsPreview(segments, "seek")
    }

    fun save() {
        if (!canSave(lengthMs, startMs, endMs, bakeEffects, saving, mode)) return
        saving = true
        problem = null
        scope.launch {
            controller.saveTrim(track, startMs, endMs, withEffects = bakeEffects, mode = mode, lengthMs = lengthMs)
                .onSuccess { saved = it }
                .onFailure { problem = "Couldn't save it: ${it.message}" }
            saving = false
        }
    }

    SideEffect {
        hooks?.busy = saving
        hooks?.onKey = onKey@{ event ->
            if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) {
                return@onKey false
            }
            when (trimKeyAction(event.key) ?: return@onKey false) {
                TrimKeyAction.PLAY -> {
                    if (previewing) controller.preview.pauseOrResume() else playPrimary()
                    true
                }
                TrimKeyAction.SET_START -> { setStart(markPosition(playhead, cursor, startMs)); true }
                TrimKeyAction.SET_END -> { setEnd(markPosition(playhead, cursor, endMs)); true }
                TrimKeyAction.EARLIER, TrimKeyAction.LATER -> {
                    val to = nudge(
                        markPosition(playhead, cursor, startMs),
                        if (trimKeyAction(event.key) == TrimKeyAction.EARLIER) -1 else 1,
                        event.isShiftPressed,
                        lengthMs
                    )
                    cursor = to
                    if (previewing) {
                        seekAndAudition(to)
                    }
                    true
                }
                TrimKeyAction.SAVE -> {
                    if (canSave(lengthMs, startMs, endMs, bakeEffects, saving, mode)) { save(); true } else false
                }
                TrimKeyAction.CLOSE -> { if (!saving) onClose(); true }
            }
        }
    }

    TrimPanel(
        title = track.title,
        artist = track.displayArtist,
        bars = visibleBars,
        lengthMs = lengthMs,
        reading = wave.reading,
        startMs = startMs,
        endMs = endMs,
        playheadMs = playhead ?: cursor,
        previewing = previewing,
        effectsOn = effectsOn,
        effectsLabel = if (effectsOn) {
            val base = EffectTrim.describe(controller.fx, controller.stemMix)
            val stemsActive = !controller.stemMix.isUnity
            val aiReady = controller.currentTrackAiStems?.let {
                it.trackPath == track.file.absolutePath && it.allExist && controller.stemMix.preferAi
            } == true
            val stemLabel = when {
                aiReady -> "AI stems"
                controller.aiSplitterStatus.liveNeuralActive -> "Live AI stems"
                else -> "Mid/Side DSP"
            }
            if (stemsActive) "$base · $stemLabel" else base
        } else {
            ""
        },
        withEffects = withEffects,
        saving = saving,
        saved = saved,
        problem = problem,
        onStart = ::setStart,
        onEnd = ::setEnd,
        onPlay = ::playPrimary,
        onHearEnd = { startSegmentsPreview(listOf((endMs - Trim.END_PREVIEW_MS).coerceAtLeast(startMs)..endMs), "end") },
        onStop = { controller.stopPreview() },
        onReset = {
            if (mode == TrimMode.KEEP) {
                startMs = 0L
                endSet = null
            } else {
                startMs = (lengthMs * 0.40).roundToLong()
                endSet = (lengthMs * 0.60).roundToLong().coerceAtLeast(startMs + Trim.MIN_CUT_OUT_MS)
            }
            changed()
        },
        onWithEffects = { withEffects = it },
        onSave = ::save,
        onClose = { if (!saving) onClose() },
        mode = mode,
        onModeChange = ::switchMode,
        zoom = zoom,
        viewStartMs = viewRange.first,
        viewEndMs = viewRange.last,
        onZoomChange = { nextZoom, anchorMs ->
            val clamped = nextZoom.coerceIn(1f, 8f)
            if (clamped != zoom) {
                zoom = clamped
                panCenterMs = anchorMs
            }
        },
        onPanCenter = { panCenterMs = it.coerceIn(0L, lengthMs) },
        onSelectRange = ::setRange,
        onSeekAndAudition = ::seekAndAudition,
        onPlayFull = { startSegmentsPreview(listOf(0L..lengthMs), "full") },
        onHearJoin = ::playJoin,
        onHearCutOut = { startSegmentsPreview(listOf(startMs..endMs), "cutout") },
        canTrimSilence = silenceBounds != null && mode == TrimMode.KEEP && !wave.reading,
        onTrimSilence = {
            silenceBounds?.let { (s, e) ->
                setRange(s, e)
            }
        },
        onEditingClockChange = { editing -> hooks?.editingText = editing }
    )
}

/**
 * The Trim window's content, from plain values: mode toggle, zoomable waveform with
 * click-to-listen & drag-to-select, editable Start/End readouts, context preview bar,
 * and keyboard shortcuts.
 */
@Composable
internal fun TrimPanel(
    title: String,
    artist: String,
    bars: FloatArray,
    lengthMs: Long,
    reading: Boolean,
    startMs: Long,
    endMs: Long,
    playheadMs: Long?,
    previewing: Boolean,
    effectsOn: Boolean,
    effectsLabel: String,
    withEffects: Boolean,
    saving: Boolean,
    saved: File?,
    problem: String?,
    onStart: (Long) -> Unit,
    onEnd: (Long) -> Unit,
    onPlay: () -> Unit,
    onHearEnd: () -> Unit,
    onStop: () -> Unit,
    onReset: () -> Unit,
    onWithEffects: (Boolean) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    mode: TrimMode = TrimMode.KEEP,
    onModeChange: (TrimMode) -> Unit = {},
    zoom: Float = 1f,
    viewStartMs: Long = 0L,
    viewEndMs: Long = lengthMs,
    onZoomChange: (Float, Long) -> Unit = { _, _ -> },
    onPanCenter: (Long) -> Unit = {},
    onSelectRange: (Long, Long) -> Unit = { s, e -> onStart(s); onEnd(e) },
    onSeekAndAudition: (Long) -> Unit = {},
    onPlayFull: () -> Unit = {},
    onHearJoin: () -> Unit = {},
    onHearCutOut: () -> Unit = {},
    canTrimSilence: Boolean = false,
    onTrimSilence: () -> Unit = {},
    onEditingClockChange: (Boolean) -> Unit = {}
) {
    val bake = effectsOn && withEffects
    val blocker = saveBlocker(lengthMs, startMs, endMs, bake, mode)
    val whole = mode == TrimMode.KEEP && startMs <= 0L && endMs >= lengthMs
    val keptDuration = Trim.keptDurationMs(lengthMs, startMs, endMs, mode)
    val minGapMs = if (mode == TrimMode.KEEP) Trim.MIN_LENGTH_MS else Trim.MIN_CUT_OUT_MS
    val effectiveViewEnd = if (viewEndMs > viewStartMs) viewEndMs else lengthMs

    Column(Modifier.fillMaxSize().background(if (Glass.on) Color.Transparent else Palette.Content).padding(16.dp)) {
        // Header: song title/artist + Keep vs Cut-out segmented mode switcher
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    color = Palette.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(artist, style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim, maxLines = 1)
            }
            Spacer(Modifier.width(12.dp))
            SegmentedRow(
                options = TrimMode.entries,
                selected = mode,
                label = { if (it == TrimMode.KEEP) "Keep selection" else "Cut out" },
                onSelect = onModeChange
            )
        }

        Spacer(Modifier.height(10.dp))

        // Waveform tools bar: Zoom chips + Trim silence + subtle gesture guide
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Noted(null, Notes.TRIM_ZOOM) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Zoom", style = MaterialTheme.typography.labelSmall, color = Palette.TextFaint)
                    Spacer(Modifier.width(2.dp))
                    val focusCenter = playheadMs ?: ((startMs + endMs) / 2)
                    ZOOM_LEVELS.forEach { z ->
                        val active = abs(zoom - z) < 0.1f
                        TrimPillChip(
                            text = "${z.toInt()}×",
                            selected = active,
                            onClick = { onZoomChange(z, focusCenter) }
                        )
                    }
                }
            }
            if (canTrimSilence) {
                Spacer(Modifier.width(10.dp))
                GhostButton("Trim silence", icon = Icons.Default.AutoFixHigh, note = Notes.TRIM_SILENCE) {
                    onTrimSilence()
                }
            }
            Spacer(Modifier.weight(1f))
            Noted(null, Notes.TRIM_HANDLES) {
                Text(
                    when {
                        reading -> "Reading waveform…"
                        mode == TrimMode.REMOVE -> "Drag handles or sweep across wave to mark section to remove"
                        else -> "Click wave to listen · drag handles or sweep to select"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        Waveform(
            bars = bars,
            lengthMs = lengthMs,
            viewStartMs = viewStartMs,
            viewEndMs = effectiveViewEnd,
            startMs = startMs,
            endMs = endMs,
            mode = mode,
            playheadMs = playheadMs,
            onStart = onStart,
            onEnd = onEnd,
            onSelectRange = onSelectRange,
            onSeekAndAudition = onSeekAndAudition,
            onWheelZoom = { factor, anchorMs ->
                val idx = ZOOM_LEVELS.indexOfFirst { abs(it - zoom) < 0.1f }.takeIf { it >= 0 } ?: 0
                val nextIdx = (idx + if (factor > 1f) 1 else -1).coerceIn(0, ZOOM_LEVELS.lastIndex)
                onZoomChange(ZOOM_LEVELS[nextIdx], anchorMs)
            },
            modifier = Modifier.fillMaxWidth().weight(1f).heightIn(min = 120.dp)
        )

        if (zoom > 1.01f && lengthMs > 0L) {
            val viewSpan = (effectiveViewEnd - viewStartMs).coerceAtLeast(1L)
            val center = (viewStartMs + viewSpan / 2).toFloat()
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Trim.clock(viewStartMs),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TABULAR),
                    color = Palette.TextFaint
                )
                Slider(
                    value = center,
                    onValueChange = { onPanCenter(it.roundToLong()) },
                    valueRange = 0f..lengthMs.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = Palette.Accent,
                        activeTrackColor = Palette.Line,
                        inactiveTrackColor = Palette.Line
                    ),
                    modifier = Modifier.weight(1f).height(20.dp).padding(horizontal = 8.dp)
                )
                Text(
                    Trim.clock(effectiveViewEnd),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TABULAR),
                    color = Palette.TextFaint
                )
            }
        } else {
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("0:00.0", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TABULAR), color = Palette.TextFaint)
                Text(Trim.clock(lengthMs), style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TABULAR), color = Palette.TextFaint)
            }
        }

        Spacer(Modifier.height(10.dp))

        // Start / End fields with coarse & fine nudge, editable clock, Set here button, and final length summary.
        Row(
            Modifier.fillMaxWidth().card(10.dp).padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CutField(
                label = if (mode == TrimMode.KEEP) "Start" else "Cut from",
                ms = startMs,
                maxMs = (endMs - minGapMs).coerceAtLeast(0L),
                minMs = 0L,
                canPinHere = playheadMs != null,
                onCommit = onStart,
                onSetHere = { playheadMs?.let(onStart) },
                onEditingChange = onEditingClockChange
            )
            Spacer(Modifier.width(14.dp))
            CutField(
                label = if (mode == TrimMode.KEEP) "End" else "Cut to",
                ms = endMs,
                maxMs = lengthMs,
                minMs = (startMs + minGapMs).coerceAtMost(lengthMs),
                canPinHere = playheadMs != null,
                onCommit = onEnd,
                onSetHere = { playheadMs?.let(onEnd) },
                onEditingChange = onEditingClockChange
            )
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    if (mode == TrimMode.KEEP) "Length" else "Kept length",
                    style = MaterialTheme.typography.labelMedium,
                    color = Palette.TextDim
                )
                Text(
                    Trim.clock(keptDuration),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = TABULAR),
                    color = Palette.Text
                )
                Text(
                    removedText(lengthMs, startMs, endMs, mode),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = TABULAR),
                    color = if (mode == TrimMode.REMOVE && blocker == null) Problem else Palette.TextDim
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Preview controls tailored to Keep vs Cut-out workflows.
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (mode == TrimMode.KEEP) {
                if (previewing) {
                    GhostButton("Stop", icon = Icons.Default.Stop, note = Notes.TRIM_STOP) { onStop() }
                } else {
                    GhostButton("Play cut", icon = Icons.Default.PlayArrow, enabled = lengthMs > 0, note = Notes.TRIM_PLAY) { onPlay() }
                }
                Spacer(Modifier.width(8.dp))
                GhostButton("Hear the end", icon = Icons.Default.SkipNext, enabled = lengthMs > 0, note = Notes.TRIM_HEAR_END) { onHearEnd() }
                Spacer(Modifier.width(8.dp))
                GhostButton("Play full", icon = Icons.Default.PlayArrow, enabled = lengthMs > 0) { onPlayFull() }
            } else {
                GhostButton("Hear the join", icon = Icons.Default.CompareArrows, enabled = lengthMs > 0 && blocker == null, note = Notes.TRIM_HEAR_JOIN) { onHearJoin() }
                Spacer(Modifier.width(8.dp))
                if (previewing) {
                    GhostButton("Stop", icon = Icons.Default.Stop, note = Notes.TRIM_STOP) { onStop() }
                } else {
                    GhostButton("Play result", icon = Icons.Default.PlayArrow, enabled = lengthMs > 0 && keptDuration >= Trim.MIN_LENGTH_MS, note = Notes.TRIM_PLAY) { onPlay() }
                }
                Spacer(Modifier.width(8.dp))
                GhostButton("Play cut-out", icon = Icons.Default.ContentCut, enabled = lengthMs > 0 && endMs > startMs, note = Notes.TRIM_HEAR_REMOVED) { onHearCutOut() }
            }
            Spacer(Modifier.weight(1f))
            GhostButton("Reset", icon = Icons.Default.Replay, enabled = !whole, note = Notes.TRIM_RESET) { onReset() }
        }

        Spacer(Modifier.height(10.dp))
        CheckRow(
            label = if (effectsOn) {
                "With the effects on now ($effectsLabel)"
            } else {
                "Bake active effects & stem splitter"
            },
            checked = effectsOn && withEffects,
            enabled = effectsOn,
            note = if (effectsOn) {
                "Speed, pitch, reverb, EQ, character FX, and stem splitter levels, exactly as you hear them. Reverb rings on past the cut."
            } else {
                "Turn on Effects or the Stem Splitter in the right-hand panel to bake them into the trimmed file."
            }
        ) { onWithEffects(it) }
        Spacer(Modifier.height(6.dp))
        Hint(
            when {
                bake -> "Rendered through the active effects into the original format with tags and cover. Original stays untouched."
                mode == TrimMode.REMOVE && startMs > 0L && endMs < lengthMs ->
                    "Removes the marked section and joins before + after with a smooth 15 ms splice, keeping tags & cover. Original stays untouched."
                else -> "Lossless stream cut (no re-encode, fast). Cut lands within a few hundredths of a second; original stays untouched."
            }
        )
        Spacer(Modifier.height(8.dp))

        Box(Modifier.fillMaxWidth().height(34.dp)) {
            when {
                problem != null -> Row(
                    Modifier.fillMaxSize().clipBox(Problem.copy(alpha = 0.12f)).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(problem, style = MaterialTheme.typography.bodySmall, color = Problem, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                saved != null -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Saved as “${saved.name}”, and added to your library.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Palette.Text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(8.dp))
                    GhostButton("Show in folder", icon = Icons.Default.FolderOpen) { Explorer.reveal(saved) }
                }
                saving -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                    Text("Saving the piece…", style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = Palette.Accent,
                        trackColor = Palette.Line
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            GhostButton("Close", enabled = !saving, note = Notes.TRIM_KEY_ESC) { onClose() }
            Spacer(Modifier.width(8.dp))
            AccentButton(
                if (saving) "Saving…" else "Save as new song",
                enabled = canSave(lengthMs, startMs, endMs, bake, saving, mode),
                icon = Icons.Default.ContentCut,
                note = if (saving) null else blocker ?: Notes.TRIM_SAVE
            ) { onSave() }
        }
        Spacer(Modifier.height(8.dp))
        KeyHints()
    }
}

private fun Modifier.clipBox(fill: Color): Modifier =
    this.then(Modifier.background(fill, RoundedCornerShape(8.dp)))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyHints() {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        KeyHint("Space", "play · pause", "Play", Notes.TRIM_KEY_SPACE)
        KeyHint("I  O", "set start · end", "Set the ends", Notes.TRIM_KEY_IO)
        KeyHint("←  →", "step (±0.1s / Shift ±1s)", "Move the playhead", Notes.TRIM_KEY_ARROWS)
        KeyHint("Enter", "save", "Save", Notes.TRIM_KEY_ENTER)
        KeyHint("Esc", "close", "Close", Notes.TRIM_KEY_ESC)
    }
}

@Composable
private fun KeyHint(keys: String, what: String, name: String, note: String) {
    Noted(name, note) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                keys,
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextFaint,
                modifier = Modifier
                    .border(1.dp, Palette.Line, RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(what, style = MaterialTheme.typography.labelSmall, color = Palette.TextFaint)
        }
    }
}

@Composable
private fun TrimPillChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bg = if (selected) Palette.Accent.copy(alpha = 0.22f) else Palette.Raised.copy(alpha = 0.55f)
    val border = if (selected) Palette.Accent else Palette.Line
    val fg = if (selected) Palette.Text else Palette.TextDim
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium), color = fg)
    }
}

@Composable
private fun CompactStepButton(
    label: String,
    enabled: Boolean = true,
    note: String? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Noted(null, note) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (hovered && enabled) Palette.Line else Palette.Raised.copy(alpha = 0.5f))
                .border(1.dp, Palette.Line, RoundedCornerShape(6.dp))
                .hoverable(interaction, enabled = enabled)
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TABULAR),
                color = if (!enabled) Palette.TextFaint else if (hovered) Palette.Text else Palette.TextDim
            )
        }
    }
}

@Composable
internal fun CutField(
    label: String,
    ms: Long,
    minMs: Long = 0L,
    maxMs: Long = Long.MAX_VALUE,
    canPinHere: Boolean = false,
    onCommit: (Long) -> Unit,
    onSetHere: () -> Unit = {},
    onEditingChange: (Boolean) -> Unit = {}
) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember(ms) { mutableStateOf(Trim.clock(ms)) }
    val focusRequester = remember { FocusRequester() }

    fun finishEdit(commit: Boolean) {
        if (!editing) return
        if (commit) {
            Trim.parseClock(draft)?.let { parsed ->
                onCommit(parsed.coerceIn(minMs, maxMs.coerceAtLeast(minMs)))
            }
        }
        editing = false
        onEditingChange(false)
    }

    LaunchedEffect(editing) {
        if (editing) {
            draft = Trim.clock(ms)
            focusRequester.requestFocus()
        }
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = Palette.TextDim)
            if (canPinHere) {
                Noted(null, Notes.TRIM_SET_HERE) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Palette.Accent.copy(alpha = 0.14f))
                            .clickable(onClick = onSetHere)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            androidx.compose.material3.Icon(
                                Icons.Default.MyLocation,
                                contentDescription = "Set here",
                                tint = Palette.Accent,
                                modifier = Modifier.size(10.dp)
                            )
                            Text("Here", fontSize = 10.sp, color = Palette.Accent, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CompactStepButton("−1s", note = "Moves it back one second.") { onCommit(ms - TRIM_BIG_STEP_MS) }
            CompactStepButton("−", note = Notes.TRIM_NUDGE) { onCommit(ms - Trim.NUDGE_MS) }
            if (editing) {
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(
                        fontFeatureSettings = TABULAR,
                        color = Palette.Text,
                        textAlign = TextAlign.Center
                    ),
                    cursorBrush = SolidColor(Palette.Accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { finishEdit(commit = true) }),
                    modifier = Modifier
                        .width(68.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Palette.Base.copy(alpha = 0.6f))
                        .border(1.dp, Palette.Accent, RoundedCornerShape(6.dp))
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                        .focusRequester(focusRequester)
                        .onFocusChanged { if (!it.isFocused && editing) finishEdit(commit = true) }
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                                finishEdit(commit = false)
                                true
                            } else if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                                finishEdit(commit = true)
                                true
                            } else {
                                false
                            }
                        }
                )
            } else {
                Text(
                    Trim.clock(ms),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = TABULAR),
                    color = Palette.Text,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .width(68.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            editing = true
                            onEditingChange(true)
                        }
                        .padding(vertical = 2.dp)
                )
            }
            CompactStepButton("+", note = Notes.TRIM_NUDGE) { onCommit(ms + Trim.NUDGE_MS) }
            CompactStepButton("+1s", note = "Moves it forward one second.") { onCommit(ms + TRIM_BIG_STEP_MS) }
        }
    }
}

/**
 * Interactive zoomable waveform with:
 * - Time ruler along the top
 * - Mode-aware visualization (`KEEP`: accent interior; `REMOVE`: accent kept outer halves + crimson hatched cut-out)
 * - Handle dragging (within 14 dp of either handle)
 * - Click empty region -> seek & audition there without disturbing handles
 * - Drag (> 6 dp) on empty region -> sweep out a fresh Start..End selection
 * - Mouse wheel -> zoom in/out anchored on cursor position
 */
@Composable
internal fun Waveform(
    bars: FloatArray,
    lengthMs: Long,
    viewStartMs: Long = 0L,
    viewEndMs: Long = lengthMs,
    startMs: Long,
    endMs: Long,
    mode: TrimMode = TrimMode.KEEP,
    playheadMs: Long?,
    onStart: (Long) -> Unit,
    onEnd: (Long) -> Unit,
    onSelectRange: (Long, Long) -> Unit = { s, e -> onStart(s); onEnd(e) },
    onSeekAndAudition: (Long) -> Unit = {},
    onWheelZoom: (Float, Long) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val accent = Palette.Accent
    val faint = Palette.TextFaint.copy(alpha = 0.28f)
    val shade = Palette.Base.copy(alpha = 0.62f)
    val cutFill = Problem.copy(alpha = 0.20f)
    val keepWash = accent.copy(alpha = 0.11f)
    val handle = Palette.Text
    val handleHighlight = if (mode == TrimMode.REMOVE) Problem else accent
    val raised = Palette.Raised
    val line = Palette.Line
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TABULAR, color = Palette.Text)
    val rulerStyle = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TABULAR, color = Palette.TextFaint)
    val cutBadgeStyle = MaterialTheme.typography.labelSmall.copy(color = Problem, fontWeight = FontWeight.Bold)

    val latest = remember {
        object {
            var start = 0L
            var end = 0L
            var length = 0L
            var viewStart = 0L
            var viewEnd = 0L
        }
    }
    latest.start = startMs
    latest.end = endMs
    latest.length = lengthMs
    latest.viewStart = viewStartMs
    latest.viewEnd = if (viewEndMs > viewStartMs) viewEndMs else lengthMs

    // 0 = none, 1 = start handle, 2 = end handle, 3 = sweeping new range
    var hover by remember { mutableStateOf(0) }
    var dragging by remember { mutableStateOf(0) }
    val hotStart by animateFloatAsState(if (hover == 1 || dragging == 1) 1f else 0f)
    val hotEnd by animateFloatAsState(if (hover == 2 || dragging == 2) 1f else 0f)

    Canvas(
        modifier
            .card(10.dp)
            .clipToBounds()
            .pointerHoverIcon(if (hover != 0 || dragging == 1 || dragging == 2) PointerIcon.Hand else PointerIcon.Crosshair)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val at = event.changes.firstOrNull()
                        val vStart = latest.viewStart
                        val vSpan = (latest.viewEnd - vStart).coerceAtLeast(1L)
                        val pad = 12.dp.toPx()
                        val spanPx = (size.width - 2 * pad).coerceAtLeast(1f)
                        if (event.type == PointerEventType.Scroll && at != null && latest.length > 0) {
                            val scrollY = at.scrollDelta.y
                            if (scrollY != 0f) {
                                val frac = ((at.position.x - pad) / spanPx).coerceIn(0f, 1f)
                                val anchor = vStart + (frac * vSpan).toLong()
                                onWheelZoom(if (scrollY < 0f) 2f else 0.5f, anchor)
                            }
                        }
                        hover = if (event.type == PointerEventType.Exit || at == null || latest.length <= 0) {
                            0
                        } else {
                            handleNear(
                                x = at.position.x,
                                pad = pad,
                                span = spanPx,
                                startMs = latest.start - vStart,
                                endMs = latest.end - vStart,
                                lengthMs = vSpan,
                                grab = 13.dp.toPx()
                            )
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (latest.length <= 0) return@awaitEachGesture
                    val pad = 12.dp.toPx()
                    val spanPx = (size.width - 2 * pad).coerceAtLeast(1f)
                    val vStart = latest.viewStart
                    val vSpan = (latest.viewEnd - vStart).coerceAtLeast(1L)
                    fun msAt(x: Float): Long =
                        (vStart + ((x - pad) / spanPx * vSpan).toLong()).coerceIn(0L, latest.length)

                    val nearHandle = handleNear(
                        x = down.position.x,
                        pad = pad,
                        span = spanPx,
                        startMs = latest.start - vStart,
                        endMs = latest.end - vStart,
                        lengthMs = vSpan,
                        grab = 14.dp.toPx()
                    )

                    if (nearHandle == 1 || nearHandle == 2) {
                        dragging = nearHandle
                        val initial = msAt(down.position.x)
                        if (nearHandle == 1) onStart(initial) else onEnd(initial)
                        drag(down.id) { change ->
                            change.consume()
                            val ms = msAt(change.position.x)
                            if (nearHandle == 1) onStart(ms) else onEnd(ms)
                        }
                        dragging = 0
                    } else {
                        val anchorX = down.position.x
                        val anchorMs = msAt(anchorX)
                        var swept = false
                        val sweepThreshold = 6.dp.toPx()
                        drag(down.id) { change ->
                            change.consume()
                            if (!swept && abs(change.position.x - anchorX) > sweepThreshold) {
                                swept = true
                                dragging = 3
                            }
                            if (swept) {
                                onSelectRange(anchorMs, msAt(change.position.x))
                            }
                        }
                        dragging = 0
                        if (!swept) {
                            onSeekAndAudition(anchorMs)
                        }
                    }
                }
            }
    ) {
        val vStart = viewStartMs.coerceAtLeast(0L)
        val vEnd = (if (viewEndMs > vStart) viewEndMs else lengthMs).coerceAtMost(lengthMs)
        val vSpan = (vEnd - vStart).coerceAtLeast(1L)
        if (lengthMs <= 0L) return@Canvas

        val pad = 12.dp.toPx()
        val span = (size.width - 2 * pad).coerceAtLeast(1f)
        val rulerH = 20.dp.toPx()
        val waveTop = rulerH + 2f
        val waveBottom = size.height - 4f
        val waveH = (waveBottom - waveTop).coerceAtLeast(24f)
        val middle = waveTop + waveH / 2f

        fun xOf(ms: Long): Float = pad + ((ms - vStart).toFloat() / vSpan * span)

        val startX = xOf(startMs).coerceIn(0f, size.width)
        val endX = xOf(endMs).coerceIn(0f, size.width)

        // Subtle time ruler ticks
        val stepMs = when {
            vSpan <= 10_000L -> 1_000L
            vSpan <= 30_000L -> 5_000L
            vSpan <= 90_000L -> 10_000L
            else -> 30_000L
        }
        val firstTick = ((vStart + stepMs - 1) / stepMs) * stepMs
        var tick = firstTick
        var lastLabelEnd = -100f
        drawLine(line.copy(alpha = 0.65f), Offset(0f, rulerH), Offset(size.width, rulerH), strokeWidth = 1f)
        while (tick < vEnd) {
            val tx = xOf(tick)
            drawLine(Palette.TextFaint.copy(alpha = 0.45f), Offset(tx, rulerH - 5f), Offset(tx, rulerH), strokeWidth = 1f)
            val txt = measurer.measure(Trim.clock(tick), rulerStyle)
            if (tx - txt.size.width / 2f > lastLabelEnd + 8f && tx + txt.size.width / 2f < size.width - 4f) {
                drawText(txt, topLeft = Offset(tx - txt.size.width / 2f, 2f))
                lastLabelEnd = tx + txt.size.width / 2f
            }
            tick += stepMs
        }

        // Waveform bars
        val step = span / BARS
        bars.forEachIndexed { i, value ->
            val x = pad + i * step + step / 2f
            val height = (value * (waveH - 12f)).coerceAtLeast(2f)
            val inSelection = x in startX..endX
            val isKept = if (mode == TrimMode.KEEP) inSelection else !inSelection
            val color = when {
                isKept -> accent
                mode == TrimMode.REMOVE && inSelection -> Problem.copy(alpha = 0.55f)
                else -> faint
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(x - step * 0.32f, middle - height / 2f),
                size = Size(step * 0.64f, height),
                cornerRadius = CornerRadius(step * 0.3f)
            )
        }

        // Shading & zone overlays
        if (mode == TrimMode.KEEP) {
            drawRect(keepWash, Offset(startX, waveTop), Size((endX - startX).coerceAtLeast(0f), waveH))
            if (startX > 0f) drawRect(shade, Offset(0f, waveTop), Size(startX, waveH))
            if (endX < size.width) drawRect(shade, Offset(endX, waveTop), Size(size.width - endX, waveH))
        } else {
            if (startX > 0f) drawRect(keepWash, Offset(0f, waveTop), Size(startX, waveH))
            if (endX < size.width) drawRect(keepWash, Offset(endX, waveTop), Size(size.width - endX, waveH))
            val cutW = (endX - startX).coerceAtLeast(0f)
            if (cutW > 0f) {
                drawRect(cutFill, Offset(startX, waveTop), Size(cutW, waveH))
                // Subtle dashed cut-out boundary highlight + badge if wide enough
                if (cutW > 76f) {
                    val badge = measurer.measure("CUT OUT", cutBadgeStyle)
                    val bx = startX + (cutW - badge.size.width) / 2f
                    val by = waveTop + 8f
                    drawRoundRect(
                        raised.copy(alpha = 0.85f),
                        Offset(bx - 6f, by - 2f),
                        Size(badge.size.width + 12f, badge.size.height + 4f),
                        CornerRadius(4f)
                    )
                    drawText(badge, topLeft = Offset(bx, by))
                }
            }
        }

        // Playhead
        playheadMs?.let {
            if (it in vStart..vEnd) {
                val x = xOf(it)
                drawRect(handle.copy(alpha = 0.90f), Offset(x - 0.75f, waveTop), Size(1.5f, waveH))
                drawPath(
                    Path().apply {
                        moveTo(x - 5f, waveTop)
                        lineTo(x + 5f, waveTop)
                        lineTo(x, waveTop + 7f)
                        close()
                    },
                    handle
                )
            }
        }

        // Handles (drawn if within the zoomed viewport)
        val handles = listOf(Triple(startX, hotStart, startMs in vStart..vEnd), Triple(endX, hotEnd, endMs in vStart..vEnd))
        for ((x, hot, visible) in handles) {
            if (!visible) continue
            if (hot > 0f) drawRect(handleHighlight.copy(alpha = 0.24f * hot), Offset(x - 9f, waveTop), Size(18f, waveH))
            val colour = lerp(if (mode == TrimMode.REMOVE) Problem.copy(alpha = 0.9f) else handle.copy(alpha = 0.85f), handleHighlight, hot * 0.6f)
            val bar = 3f + 2f * hot
            drawRect(colour, Offset(x - bar / 2f, waveTop), Size(bar, waveH))
            val gripW = 12f + 5f * hot
            val gripH = 28f + 8f * hot
            drawRoundRect(colour, Offset(x - gripW / 2f, middle - gripH / 2f), Size(gripW, gripH), CornerRadius(gripW / 2f))
            for (dy in listOf(-4f, 0f, 4f)) {
                drawRect(shade.copy(alpha = 0.75f), Offset(x - gripW / 4f, middle + dy - 0.5f), Size(gripW / 2f, 1f))
            }
        }

        // Time badge above active hovered/dragged handle
        for ((x, at, hot) in listOf(Triple(startX, startMs, hotStart), Triple(endX, endMs, hotEnd))) {
            if (hot < 0.5f || at !in vStart..vEnd) continue
            val text = measurer.measure(Trim.clock(at), labelStyle)
            val w = text.size.width + 14f
            val h = text.size.height + 6f
            val left = (x - w / 2f).coerceIn(2f, (size.width - w - 2f).coerceAtLeast(2f))
            drawRoundRect(raised, Offset(left, waveTop + 8f), Size(w, h), CornerRadius(5f))
            drawRoundRect(line, Offset(left, waveTop + 8f), Size(w, h), CornerRadius(5f), style = Stroke(1f))
            drawText(text, topLeft = Offset(left + 7f, waveTop + 11f))
        }

        // Dashed vertical guide line on splice seam when in REMOVE mode
        if (mode == TrimMode.REMOVE && startX < endX) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
            drawLine(Problem.copy(alpha = 0.55f), Offset(startX, waveTop), Offset(endX, waveTop), strokeWidth = 1.5f, pathEffect = dash)
        }
    }
}

/** The handle within [grab] pixels of [x]: 1 the start, 2 the end, 0 neither; the nearer one if both are. */
internal fun handleNear(x: Float, pad: Float, span: Float, startMs: Long, endMs: Long, lengthMs: Long, grab: Float): Int {
    if (lengthMs <= 0 || span <= 0f) return 0
    val toStart = abs(x - (pad + startMs.toFloat() / lengthMs * span))
    val toEnd = abs(x - (pad + endMs.toFloat() / lengthMs * span))
    return when {
        minOf(toStart, toEnd) > grab -> 0
        toStart <= toEnd -> 1
        else -> 2
    }
}

private class Wave(
    val bars: FloatArray,
    val slices: FloatArray,
    val filled: Int,
    val lengthMs: Long,
    val reading: Boolean
)

/**
 * The song's loudness, read once in the background: a value per 10 ms, kept in
 * [Wave.slices] so zooming in recalculates full-detail bars cleanly and
 * silence trimming can scan the real RMS envelope.
 */
@Composable
private fun rememberWave(track: DesktopTrack): State<Wave> {
    val state = remember(track.file) {
        mutableStateOf(Wave(FloatArray(BARS), FloatArray(0), 0, track.durationMs, reading = true))
    }
    LaunchedEffect(track.file) {
        withContext(Dispatchers.IO) {
            val slices = FloatArray(((track.durationMs.coerceAtLeast(1_000L)) / 10 + 200).toInt())
            var filled = 0
            var published = 0L
            runCatching {
                Decoder.open(track.file).use { decoder ->
                    var sum = 0.0
                    var count = 0
                    while (isActive && filled < slices.size) {
                        val chunk = decoder.read(4_410) ?: break
                        var i = 0
                        while (i + 1 < chunk.size) {
                            val mono = (chunk[i] + chunk[i + 1]) * 0.5f
                            sum += mono * mono
                            if (++count == 441) {
                                if (filled < slices.size) slices[filled++] = sqrt(sum / count).toFloat()
                                sum = 0.0
                                count = 0
                            }
                            i += 2
                        }
                        val now = System.currentTimeMillis()
                        if (now - published > 120) {
                            published = now
                            state.value = Wave(
                                Trim.bars(slices, filled, BARS),
                                slices,
                                filled,
                                track.durationMs,
                                reading = true
                            )
                        }
                    }
                }
            }
            state.value = if (filled > 0) {
                val trimmedSlices = slices.copyOf(filled)
                Wave(Trim.bars(trimmedSlices, filled, BARS), trimmedSlices, filled, filled * 10L, reading = false)
            } else {
                Wave(FloatArray(BARS), FloatArray(0), 0, track.durationMs, reading = false)
            }
        }
    }
    return state
}
