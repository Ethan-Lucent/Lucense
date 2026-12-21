@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.exo.musicplayer.desktop.ui

import com.exo.musicplayer.data.audio.CharacterEffect
import com.exo.musicplayer.data.audio.CharacterFx
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import com.exo.musicplayer.data.audio.SpectrumAnalyser
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.data.audio.EffectPreset
import com.exo.musicplayer.desktop.audio.AiSplitterStatus
import com.exo.musicplayer.desktop.audio.DesktopAudioOutput
import com.exo.musicplayer.data.audio.StemEngineMode
import com.exo.musicplayer.desktop.audio.StemKind
import com.exo.musicplayer.desktop.audio.StemMixState
import com.exo.musicplayer.desktop.data.DesktopController
import com.exo.musicplayer.desktop.data.RepeatMode
import com.exo.musicplayer.desktop.library.DesktopTrack
import com.exo.musicplayer.util.asDuration
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.FlowRow

/** Which side panel is showing, if any. */
enum class SidePanelKind { EFFECTS, OUTPUT, LYRICS, QUEUE, PARTY }

data class DesktopFxState(
    val speed: Float = 1f,
    val pitchSemitones: Float = 0f,
    val reverbEnabled: Boolean = false,
    val reverbMix: Float = 0.35f,
    val reverbDecay: Float = 0.82f,
    val eqEnabled: Boolean = false,
    val eqGains: List<Float> = List(10) { 0f },
    /** Distortion, 0 (off) to 1. */
    val drive: Float = 0f,
    val lofi: Float = 0f,
    val tremolo: Float = 0f,
    val rotate: Float = 0f,
    val echo: Float = 0f
) {
    val isDefault: Boolean
        get() = abs(speed - 1f) < 0.005f && abs(pitchSemitones) < 0.05f && !reverbEnabled && !eqEnabled &&
            listOf(drive, lofi, tremolo, rotate, echo).none { CharacterFx.on(it) }

    fun amount(effect: CharacterEffect): Float = when (effect) {
        CharacterEffect.LOFI -> lofi
        CharacterEffect.TREMOLO -> tremolo
        CharacterEffect.ROTATE -> rotate
        CharacterEffect.ECHO -> echo
    }

    fun with(effect: CharacterEffect, value: Float): DesktopFxState = when (effect) {
        CharacterEffect.LOFI -> copy(lofi = value)
        CharacterEffect.TREMOLO -> copy(tremolo = value)
        CharacterEffect.ROTATE -> copy(rotate = value)
        CharacterEffect.ECHO -> copy(echo = value)
    }

    /**
     * Maps a shared preset onto this platform's reverb model.
     *
     * The shared definition gives room size abstractly, 0..1; here that becomes
     * the Room size slider's 0.40..0.94, which the reverb maps onto its own
     * feedback (Reverb.feedbackFor). Kept as it was, so saved settings and the
     * presets still mean the same size of room.
     */
    fun applying(preset: EffectPreset) = copy(
        speed = preset.speed,
        pitchSemitones = preset.pitchSemitones,
        reverbEnabled = preset.reverb,
        reverbMix = preset.reverbAmount,
        reverbDecay = 0.40f + preset.roomSize * 0.54f
    )

    /** Whether these settings are still the ones [preset] would set. */
    fun matches(preset: EffectPreset): Boolean {
        if (reverbEnabled != preset.reverb) return false
        if (abs(speed - preset.speed) > 0.005f) return false
        if (abs(pitchSemitones - preset.pitchSemitones) > 0.05f) return false
        if (!reverbEnabled) return true
        return abs(reverbMix - preset.reverbAmount) < 0.02f &&
            abs(reverbDecay - (0.40f + preset.roomSize * 0.54f)) < 0.02f
    }
}

/**
 * Docked right-hand panel.
 *
 * A panel rather than a modal sheet: on a 1180px window there is room to leave
 * the controls open while browsing the library, and adjusting speed while a
 * track plays is exactly when you want to see the list too. The phone build had
 * to take over the screen; here that would be a regression.
 */
@Composable
fun SidePanel(
    kind: SidePanelKind,
    /** A narrow window's panel, so the page beside it keeps some room. */
    narrow: Boolean = false,
    controller: DesktopController,
    track: DesktopTrack?,
    onClose: () -> Unit,
    exiting: Boolean = false
) {
    val nowPlaying by controller.engine.collectNowPlaying()
    Box(
        Modifier
            .width(
                when {
                    kind == SidePanelKind.OUTPUT -> if (narrow) 260.dp else 288.dp
                    kind == SidePanelKind.PARTY -> if (narrow) 290.dp else 330.dp
                    narrow -> 296.dp
                    else -> 348.dp
                }
            )
            .fillMaxHeight()
            .clipToBounds()
            .then(
                if (Glass.on) {
                    Modifier.glassPane(LocalGlass.current, RoundedCornerShape(Glass.PANE), Palette.Sidebar, 0.4f)
                } else {
                    Modifier.background(Palette.Sidebar.copy(alpha = if (controller.wallpaper != null) 0.75f else 1f))
                }
            )
    ) {
    if (kind == SidePanelKind.LYRICS && !exiting) {
        Backdrop(
            style = controller.backdrop,
            color = Palette.Stars,
            spectrum = controller.engine.spectrum,
            graph = controller.songGraph,
            beat = controller.engine.beat,
            reactiveMode = controller.reactiveMode,
            reactiveIntensity = controller.reactiveIntensity,
            modifier = Modifier.matchParentSize(),
            count = 50,
            centerpiece = false
        )
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when (kind) {
                    SidePanelKind.EFFECTS -> "Effects"
                    SidePanelKind.OUTPUT -> "Output"
                    SidePanelKind.LYRICS -> "Lyrics"
                    SidePanelKind.QUEUE -> "Up next"
                    SidePanelKind.PARTY -> "Listening Party"
                },
                style = MaterialTheme.typography.titleLarge,
                color = Palette.Text,
                modifier = Modifier.weight(1f)
            )
            if (kind == SidePanelKind.LYRICS) {
                IconButton(onClick = { controller.lyricsDetached = true; onClose() }) {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew, "Open lyrics in their own window",
                        Modifier.size(16.dp), tint = Palette.TextDim
                    )
                }
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, "Close panel", Modifier.size(16.dp), tint = Palette.TextDim)
            }
        }
        Spacer(Modifier.height(10.dp))

        // The title and close button sit outside the scroll region: the
        // effects panel is taller than the window on a short display, and
        // scrolling the header away takes the way out with it.
        // Keyed by kind so switching between Lyrics/Queue and scrollable panels
        // gives each panel a clean scroll container and stops stale modifiers lingering.
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            key(kind) {
                if (kind == SidePanelKind.LYRICS || kind == SidePanelKind.QUEUE) {
                    Column(Modifier.fillMaxSize()) {
                        when (kind) {
                            SidePanelKind.QUEUE -> QueueList(controller)
                            SidePanelKind.LYRICS -> LyricsAtPosition(controller, track)
                            else -> Unit
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        when (kind) {
                            SidePanelKind.EFFECTS -> {
                                val activeStems = controller.currentTrackAiStems?.takeIf {
                                    track != null && it.trackPath == track.file.absolutePath && it.allExist
                                }
                                val aiReady = activeStems != null
                                EffectsControls(
                                    fx = controller.fx,
                                    dspBypass = controller.dspBypass,
                                    onDspBypass = { controller.dspBypass = it },
                                    spectrum = controller.engine.spectrum,
                                    playing = nowPlaying.playing,
                                    remembered = controller.fxRemembered,
                                    onRemember = { controller.rememberFxForCurrent() },
                                    onForget = { controller.forgetFxForCurrent() },
                                    onFx = { controller.fx = it },
                                    stemSplitterEnabled = controller.stemSplitterEnabled,
                                    stemMix = controller.stemMix,
                                    onStemMix = { controller.stemMix = it },
                                    hasTrack = track != null,
                                    aiStemsReady = aiReady,
                                    activeStemsHaveExtended = activeStems?.hasExtendedStems == true,
                                    activeStemBackendLabel = activeStems?.backendLabel.orEmpty(),
                                    activeStemBackendShortLabel = activeStems?.backendShortLabel.orEmpty(),
                                    aiStatus = controller.aiSplitterStatus,
                                    onSelectEngineMode = { controller.stemEngineMode = it },
                                    onSplitAi = { controller.splitCurrentTrackWithAi() },
                                    onResplitAi = { controller.splitCurrentTrackWithAi(forceResplit = true) },
                                    onCancelAi = { controller.cancelAiSplitter() },
                                    onClearStemCache = { controller.clearStemCache() }
                                )
                            }
                            SidePanelKind.OUTPUT -> OutputControls(
                                outputs = controller.outputs,
                                selected = controller.selectedOutputs,
                                signalSummary = controller.compat.formatStatus().summary(),
                                onRefresh = { controller.refreshOutputs(reopenDefaultIfPlaying = false) },
                                onToggle = controller::toggleOutput
                            )
                            SidePanelKind.PARTY -> PartyPanel(controller)
                            else -> Unit
                        }
                    }
                }
            }
        }
    }
    }
}

/** Whether the equaliser or any of the character effects is doing something. */
private fun extrasActive(fx: DesktopFxState): Boolean =
    fx.eqEnabled || listOf(fx.drive, fx.lofi, fx.tremolo, fx.rotate, fx.echo).any { CharacterFx.on(it) }

/**
 * Whether "Fine-tune" starts open. It is folded away to keep the panel simple,
 * but never over something that is on: the sound would have a cause the user
 * cannot see. Always open for someone who asked for the advanced controls.
 */
internal fun fineTuneOpen(state: DesktopFxState, advanced: Boolean): Boolean =
    advanced || state.reverbEnabled || extrasActive(state)

/**
 * The one line that says what the sound is doing: the preset the sliders match,
 * "Custom" when they match none, and "+ tweaks" when fine-tune effects sit on top.
 */
internal fun fxSummary(fx: DesktopFxState, stemMix: StemMixState = StemMixState()): String {
    val base = if (fx.isDefault && !stemMix.isUnity) {
        stemMix.describe().replaceFirstChar { it.uppercase() }
    } else {
        val preset = EffectPreset.entries.firstOrNull { fx.matches(it) }
        val main = if (preset == null) "Custom" else if (extrasActive(fx)) "${preset.label} + tweaks" else preset.label
        val stemDesc = stemMix.describe()
        if (stemDesc.isNotEmpty()) "$main · $stemDesc" else main
    }
    return base
}

@Composable
private fun EffectsControls(
    fx: DesktopFxState,
    dspBypass: Boolean,
    onDspBypass: (Boolean) -> Unit,
    spectrum: SpectrumAnalyser,
    playing: Boolean,
    remembered: Boolean,
    onRemember: () -> Unit,
    onForget: () -> Unit,
    onFx: (DesktopFxState) -> Unit,
    stemSplitterEnabled: Boolean,
    stemMix: StemMixState,
    onStemMix: (StemMixState) -> Unit,
    hasTrack: Boolean,
    aiStemsReady: Boolean,
    activeStemsHaveExtended: Boolean,
    activeStemBackendLabel: String,
    activeStemBackendShortLabel: String,
    aiStatus: AiSplitterStatus,
    onSelectEngineMode: (StemEngineMode) -> Unit,
    onSplitAi: () -> Unit,
    onResplitAi: () -> Unit,
    onCancelAi: () -> Unit,
    onClearStemCache: () -> Unit
) {
    if (Advanced.on || dspBypass) {
        CheckRow(
            label = "Bypass all DSP",
            checked = dspBypass,
            note = "Skips speed, pitch, EQ, character FX, and reverb so decoded audio passes through untouched."
        ) { onDspBypass(it) }
        Spacer(Modifier.height(12.dp))
    }
    Text(
        "PRESETS",
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = Palette.TextFaint
    )
    Spacer(Modifier.height(8.dp))
    // Two rows: seven presets do not fit across the panel, and shrinking them
    // to fit would make them unreadable rather than compact.
    val presets = EffectPreset.entries
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // As many to a line as fit, each label on one line: three to a row put
        // "Slowed + reverb" on two lines in a narrow panel.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            presets.forEach { preset ->
                Noted(null, preset.note) {
                    Preset(preset.label, fx.matches(preset)) { onFx(fx.applying(preset)) }
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Readout("Sound", fxSummary(fx, stemMix), presets.firstOrNull { fx.matches(it) }?.note ?: "your own settings")
    Spacer(Modifier.height(6.dp))
    Text(
        if (remembered) "Saved against this song" else "These apply to everything",
        style = MaterialTheme.typography.labelSmall,
        color = if (remembered) Palette.Accent else Palette.TextFaint
    )
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (remembered) {
            GhostButton("Forget", note = Notes.FX_FORGET) { onForget() }
        } else {
            GhostButton("Remember for this song", note = Notes.FX_REMEMBER) { onRemember() }
        }
        if (!fx.isDefault || !stemMix.isUnity) {
            Spacer(Modifier.width(8.dp))
            GhostButton("Clear", note = Notes.FX_CLEAR) {
                onFx(DesktopFxState())
                onStemMix(StemMixState())
            }
        }
    }

    Spacer(Modifier.height(20.dp))
    Readout("Speed", "%.2f×".format(fx.speed), "this slider moves tempo alone")
    Slider(
        value = fx.speed,
        onValueChange = { onFx(fx.copy(speed = it)) },
        valueRange = 0.5f..2f,
        steps = 29,
        colors = sliderColours()
    )
    TickRow(listOf("0.5", "1.0", "1.5", "2.0"))

    Spacer(Modifier.height(18.dp))
    Readout("Pitch", formatSemitones(fx.pitchSemitones), intervalName(fx.pitchSemitones, fx.speed))
    PitchBar(fx.pitchSemitones)
    Slider(
        value = fx.pitchSemitones,
        onValueChange = { onFx(fx.copy(pitchSemitones = it)) },
        valueRange = -12f..12f,
        steps = 95,
        colors = sliderColours()
    )
    TickRow(listOf("-12", "-6", "0", "+6", "+12"))
    Text(
        "×%.3f frequency".format(2f.pow(fx.pitchSemitones / 12f)),
        style = MaterialTheme.typography.labelSmall,
        color = Palette.TextFaint
    )

    if (stemSplitterEnabled) {
        Spacer(Modifier.height(20.dp))
        StemSplitterSection(
            stemMix = stemMix,
            onStemMix = onStemMix,
            hasTrack = hasTrack,
            aiStemsReady = aiStemsReady,
            activeStemsHaveExtended = activeStemsHaveExtended,
            activeStemBackendLabel = activeStemBackendLabel,
            activeStemBackendShortLabel = activeStemBackendShortLabel,
            aiStatus = aiStatus,
            onSelectEngineMode = onSelectEngineMode,
            onSplitAi = onSplitAi,
            onResplitAi = onResplitAi,
            onCancelAi = onCancelAi,
            onClearStemCache = onClearStemCache
        )
    }

    // Speed and pitch are what most people reach for; the rest is folded away,
    // open whenever something in it is on.
    Spacer(Modifier.height(14.dp))
    Collapsible("Fine-tune", startOpen = fineTuneOpen(fx, Advanced.on), note = Notes.FX_FINE_TUNE) {
        FineTuneControls(fx, onFx)
    }

    if (Advanced.on) {
        Spacer(Modifier.height(18.dp))
        Spectrum(spectrum, playing)
    }
    Spacer(Modifier.height(24.dp))
}

@Composable
private fun StemSplitterSection(
    stemMix: StemMixState,
    onStemMix: (StemMixState) -> Unit,
    hasTrack: Boolean,
    aiStemsReady: Boolean,
    activeStemsHaveExtended: Boolean,
    activeStemBackendLabel: String,
    activeStemBackendShortLabel: String,
    aiStatus: AiSplitterStatus,
    onSelectEngineMode: (StemEngineMode) -> Unit,
    onSplitAi: () -> Unit,
    onResplitAi: () -> Unit,
    onCancelAi: () -> Unit,
    onClearStemCache: () -> Unit
) {
    val usingAi = aiStemsReady && stemMix.preferAi
    val showExtended = (usingAi && activeStemsHaveExtended) || aiStatus.engineMode.supportsSixStems
    val visibleStems = if (showExtended) StemKind.SIX_STEMS else StemKind.FOUR_STEMS
    val engineBadge = when {
        usingAi -> activeStemBackendShortLabel.ifBlank { aiStatus.engineMode.shortLabel }
        aiStatus.liveNeuralActive -> "Live AI (CPU)"
        else -> "Mid/Side DSP"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Stem Splitter",
            style = MaterialTheme.typography.titleMedium,
            color = Palette.Text,
            modifier = Modifier.weight(1f)
        )
        Box(
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (usingAi || aiStatus.liveNeuralActive) Palette.Accent.copy(alpha = 0.18f) else Palette.Hover)
                .padding(horizontal = 7.dp, vertical = 3.dp)
        ) {
            Text(
                engineBadge,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = if (usingAi || aiStatus.liveNeuralActive) Palette.Accent else Palette.TextDim
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = stemMix.enabled,
            onCheckedChange = { onStemMix(stemMix.copy(enabled = it)) },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Palette.Base,
                checkedTrackColor = Palette.Accent,
                uncheckedTrackColor = Palette.Hover,
                uncheckedThumbColor = Palette.TextDim,
                uncheckedBorderColor = Palette.Line
            )
        )
    }
    if (!stemMix.enabled) {
        Spacer(Modifier.height(4.dp))
        Text(
            "Isolate vocals, drums, bass, and other. Active separator: " +
                "${aiStatus.activeBackendLabel.ifBlank { aiStatus.engineMode.label }} (instant Mid/Side DSP fallback).",
            style = MaterialTheme.typography.bodySmall,
            color = Palette.TextDim
        )
        return
    }

    Spacer(Modifier.height(10.dp))
    Text(
        "Separator",
        style = MaterialTheme.typography.labelSmall,
        color = Palette.TextFaint
    )
    Spacer(Modifier.height(4.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StemEngineMode.entries.forEach { mode ->
            Noted(mode.label, mode.tooltip) {
                Preset(mode.shortLabel, aiStatus.engineMode == mode) {
                    onSelectEngineMode(mode)
                }
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Preset("All", stemMix.isUnityFor(showExtended)) { onStemMix(stemMix.resetLevels()) }
        Preset("Instrumental", stemMix.solo == null && stemMix.muted == setOf(StemKind.VOCALS)) {
            onStemMix(stemMix.instrumental())
        }
        Preset("Vocals", stemMix.solo == StemKind.VOCALS && stemMix.muted.isEmpty()) {
            onStemMix(stemMix.vocalsOnly())
        }
        Preset("No drums", stemMix.solo == null && stemMix.muted == setOf(StemKind.DRUMS)) {
            onStemMix(stemMix.noDrums())
        }
        Preset("Bass", stemMix.solo == StemKind.BASS && stemMix.muted.isEmpty()) {
            onStemMix(stemMix.bassOnly())
        }
        if (showExtended) {
            Preset("Guitar", stemMix.solo == StemKind.GUITAR && stemMix.muted.isEmpty()) {
                onStemMix(stemMix.guitarOnly())
            }
            Preset("Piano", stemMix.solo == StemKind.PIANO && stemMix.muted.isEmpty()) {
                onStemMix(stemMix.pianoOnly())
            }
        }
    }

    if (showExtended && !activeStemsHaveExtended) {
        Spacer(Modifier.height(6.dp))
        Text(
            "Guitar & Piano sliders take effect once split with ${aiStatus.engineMode.shortLabel}.",
            style = MaterialTheme.typography.labelSmall,
            color = Palette.TextFaint
        )
    }

    Spacer(Modifier.height(10.dp))
    visibleStems.forEach { kind ->
        val isMuted = kind in stemMix.muted
        val isSolo = stemMix.solo == kind
        val effective = stemMix.effectiveGain(kind)
        val readout = when {
            isMuted -> "Muted"
            stemMix.solo != null && !isSolo -> "0%"
            else -> "${(effective * 100).roundToInt()}%"
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                kind.label,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = if (effective > 0.001f) Palette.Text else Palette.TextFaint,
                modifier = Modifier.weight(1f)
            )
            Text(
                readout,
                style = MaterialTheme.typography.labelSmall,
                color = if (isSolo) Palette.Accent else Palette.TextDim
            )
            Spacer(Modifier.width(8.dp))
            StemTogglePill("M", active = isMuted, activeColor = Palette.Text) {
                onStemMix(stemMix.toggleMute(kind))
            }
            Spacer(Modifier.width(4.dp))
            StemTogglePill("S", active = isSolo, activeColor = Palette.Accent) {
                onStemMix(stemMix.toggleSolo(kind))
            }
        }
        Slider(
            value = stemMix.gain(kind),
            onValueChange = { onStemMix(stemMix.withGain(kind, it)) },
            valueRange = 0f..1.5f,
            colors = sliderColours()
        )
    }

    Spacer(Modifier.height(10.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Palette.Hover.copy(alpha = 0.6f))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when {
            aiStemsReady -> {
                val readyLabel = activeStemBackendLabel.ifBlank { aiStatus.engineMode.label }
                val aiToggleLabel = activeStemBackendShortLabel.ifBlank { aiStatus.engineMode.shortLabel }
                val fallbackToggleLabel = if (aiStatus.liveNeuralActive) "Live AI" else "Mid/Side DSP"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "$readyLabel stems ready",
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.Accent,
                        modifier = Modifier.weight(1f)
                    )
                    Preset(if (stemMix.preferAi) aiToggleLabel else fallbackToggleLabel, stemMix.preferAi) {
                        onStemMix(stemMix.copy(preferAi = !stemMix.preferAi))
                    }
                }
            }
            aiStatus.separatingTrackPath != null -> {
                Text(
                    aiStatus.stageMessage.ifBlank { "Separating stems…" },
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                LinearProgressIndicator(
                    progress = { aiStatus.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = Palette.Accent,
                    trackColor = Palette.Line
                )
                GhostButton("Cancel") { onCancelAi() }
            }
            aiStatus.downloadingModel != null -> {
                Text(
                    aiStatus.stageMessage.ifBlank { "Downloading ${aiStatus.downloadingModel.label}…" },
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                LinearProgressIndicator(
                    progress = { aiStatus.downloadProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = Palette.Accent,
                    trackColor = Palette.Line
                )
                GhostButton("Cancel") { onCancelAi() }
            }
            else -> {
                val mode = aiStatus.engineMode
                if (mode == com.exo.musicplayer.data.audio.StemEngineMode.STEMGEN_RT_LIVE && aiStatus.stemgenRtReady) {
                    Text(
                        "Live CPU neural separation active (5.8 ms · 0% GPU).",
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.Accent
                    )
                }
                val label = when {
                    mode == com.exo.musicplayer.data.audio.StemEngineMode.STEMGEN_RT_LIVE && !aiStatus.stemgenRtReady ->
                        "Download StemgenRT (~31 MB)"
                    mode == com.exo.musicplayer.data.audio.StemEngineMode.STEMGEN_RT_LIVE ->
                        "Cache AI Stems (StemgenRT)"
                    mode == com.exo.musicplayer.data.audio.StemEngineMode.MDX_VOCALS_ONNX && !aiStatus.mdxReady ->
                        "Download & Split (MDX-Net ~56 MB)"
                    mode == com.exo.musicplayer.data.audio.StemEngineMode.MDX_VOCALS_ONNX ->
                        "Split Vocals (MDX-Net)"
                    mode == com.exo.musicplayer.data.audio.StemEngineMode.BS_ROFORMER_ONNX && !aiStatus.roformerReady ->
                        "Download & Split (BS-RoFormer ~336 MB)"
                    mode == com.exo.musicplayer.data.audio.StemEngineMode.BS_ROFORMER_ONNX ->
                        "Split with AI (BS-RoFormer)"
                    mode == com.exo.musicplayer.data.audio.StemEngineMode.SCNET_ONNX && !aiStatus.scnetReady ->
                        "Download & Split (SCNet ~41 MB)"
                    mode == com.exo.musicplayer.data.audio.StemEngineMode.SCNET_ONNX ->
                        "Split with AI (SCNet)"
                    mode == com.exo.musicplayer.data.audio.StemEngineMode.PYTHON_LEGACY && !aiStatus.pythonDemucsInstalled ->
                        "Install Python Demucs in Settings"
                    mode == com.exo.musicplayer.data.audio.StemEngineMode.PYTHON_LEGACY ->
                        "Split with Python Demucs"
                    else -> "Split with AI (SCNet)"
                }
                val canClick = hasTrack && !(mode == com.exo.musicplayer.data.audio.StemEngineMode.PYTHON_LEGACY && !aiStatus.pythonDemucsInstalled)
                GhostButton(label, enabled = canClick) { onSplitAi() }
                Text(
                    if (aiStatus.activeBackendLabel.isNotBlank()) aiStatus.activeBackendLabel
                    else "Default: fast low-VRAM SCNet ONNX. Switch to Live CPU (StemgenRT), MDX Vocals, BS-RoFormer, or Python Demucs in Settings.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextFaint
                )
            }
        }
        aiStatus.error?.let { err ->
            Text(
                err,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (aiStemsReady && aiStatus.separatingTrackPath == null) {
                GhostButton("Re-split", enabled = hasTrack) { onResplitAi() }
            }
            if (aiStatus.cacheBytes > 0L) {
                val mb = aiStatus.cacheBytes / (1024.0 * 1024.0)
                GhostButton("Clear stem cache (%.1f MB)".format(mb)) { onClearStemCache() }
            }
        }
    }
}

@Composable
private fun StemTogglePill(
    label: String,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(width = 24.dp, height = 20.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(if (active) activeColor.copy(alpha = 0.22f) else Palette.Base.copy(alpha = 0.5f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (active) activeColor else Palette.TextFaint
        )
    }
}

/** Distortion, the character effects, reverb and the equaliser. */
@Composable
private fun FineTuneControls(fx: DesktopFxState, onFx: (DesktopFxState) -> Unit) {
    Spacer(Modifier.height(12.dp))
    Text("Distortion", style = MaterialTheme.typography.titleMedium, color = Palette.Text)
    Readout(
        "Drive",
        if (CharacterFx.on(fx.drive)) "${(fx.drive * 100).roundToInt()}%" else "off",
        when {
            !CharacterFx.on(fx.drive) -> "clean"
            fx.drive < 0.3f -> "warm"
            fx.drive < 0.7f -> "crunchy"
            else -> "fuzz"
        }
    )
    Slider(
        value = fx.drive,
        onValueChange = { onFx(fx.copy(drive = it)) },
        valueRange = 0f..1f,
        colors = sliderColours()
    )
    Text(
        "Grit without getting louder: the level is evened out to what went in.",
        style = MaterialTheme.typography.labelSmall,
        color = Palette.TextFaint
    )

    // More in the same spirit: each a slider, off at the left.
    CharacterEffect.entries.forEach { effect ->
        Spacer(Modifier.height(14.dp))
        Readout(effect.label, effect.describe(fx.amount(effect)), effect.note)
        Slider(
            value = fx.amount(effect),
            onValueChange = { onFx(fx.with(effect, it)) },
            valueRange = 0f..1f,
            colors = sliderColours()
        )
    }

    Spacer(Modifier.height(20.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Reverb",
            style = MaterialTheme.typography.titleMedium,
            color = Palette.Text,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = fx.reverbEnabled,
            onCheckedChange = { onFx(fx.copy(reverbEnabled = it)) },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Palette.Base,
                checkedTrackColor = Palette.Accent,
                uncheckedTrackColor = Palette.Hover,
                uncheckedThumbColor = Palette.TextDim,
                uncheckedBorderColor = Palette.Line
            )
        )
    }
    if (fx.reverbEnabled) {
        Spacer(Modifier.height(8.dp))
        Readout("Amount", "${(fx.reverbMix * 100).roundToInt()}%", "dry against wet")
        Slider(
            value = fx.reverbMix,
            onValueChange = { onFx(fx.copy(reverbMix = it)) },
            valueRange = 0f..1f,
            colors = sliderColours()
        )
        Spacer(Modifier.height(6.dp))
        Readout(
            "Room size",
            "${(fx.reverbDecay * 100).roundToInt()}%",
            if (fx.reverbDecay > 0.9f) "an enormous space" else "how long it takes to die away"
        )
        Slider(
            value = fx.reverbDecay,
            onValueChange = { onFx(fx.copy(reverbDecay = it)) },
            // The range the presets' room sizes are mapped onto; the reverb turns it
            // into a tail of under a second at the bottom to about six at the top.
            valueRange = 0.4f..0.94f,
            colors = sliderColours()
        )
        DecayCurve(fx.reverbDecay, fx.reverbMix)
    } else {
        Spacer(Modifier.height(6.dp))
        Text(
            "Off. Speed and pitch still apply.",
            style = MaterialTheme.typography.bodySmall,
            color = Palette.TextDim
        )
    }

    Spacer(Modifier.height(20.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Equalizer",
            style = MaterialTheme.typography.titleMedium,
            color = Palette.Text,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = fx.eqEnabled,
            onCheckedChange = { onFx(fx.copy(eqEnabled = it)) },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Palette.Base,
                checkedTrackColor = Palette.Accent,
                uncheckedTrackColor = Palette.Hover,
                uncheckedThumbColor = Palette.TextDim,
                uncheckedBorderColor = Palette.Line
            )
        )
    }
    if (fx.eqEnabled) {
        Spacer(Modifier.height(10.dp))
        // Selected follows the gains, so dragging a band off a preset deselects it.
        val current = matchingEqPreset(fx.eqGains)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            EqPreset.entries.forEach { preset ->
                Noted(null, preset.note) {
                    Preset(preset.label, current == preset) { onFx(fx.applyingEq(preset)) }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        EqualizerBands(fx.eqGains) { band, db ->
            onFx(fx.copy(eqGains = fx.eqGains.toMutableList().also { it[band] = db }))
        }
        Spacer(Modifier.height(12.dp))
        val matchedHeadphone = com.exo.musicplayer.data.audio.AutoEqPresets.matching(fx.eqGains)
        Collapsible("Headphones (AutoEQ)", startOpen = matchedHeadphone != null) {
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                com.exo.musicplayer.data.audio.AutoEqPresets.builtIn.forEach { profile ->
                    Noted(null, profile.note) {
                        Preset(profile.name, matchedHeadphone?.name == profile.name) {
                            onFx(fx.copy(eqEnabled = true, eqGains = profile.gains))
                        }
                    }
                }
            }
        }
    } else {
        Spacer(Modifier.height(6.dp))
        Text(
            "Off. Ten bands from 31 Hz to 16 kHz, up to 12 dB either way.",
            style = MaterialTheme.typography.bodySmall,
            color = Palette.TextDim
        )
    }

}

/**
 * Band levels of what is currently playing.
 *
 * Measured after the effect chain, so slowing a track down or opening the
 * reverb visibly changes the bars. Polled about sixteen times a second while
 * this panel is on screen and not computed at all while it is not — the
 * analyser is switched off on the way out.
 */
@Composable
private fun Spectrum(spectrum: SpectrumAnalyser, playing: Boolean) {
    var levels by remember { mutableStateOf(FloatArray(spectrum.bands())) }

    DisposableEffect(spectrum) {
        AnalyserDemand.acquire(spectrum, null)
        onDispose { AnalyserDemand.release(spectrum, null) }
    }

    LaunchedEffect(spectrum) {
        val buffer = FloatArray(spectrum.bands())
        while (true) {
            val now = spectrum.snapshot(buffer)
            // Only a change is drawn: an idle meter, all at nothing, redraws nothing,
            // and is looked at less often.
            if (!now.contentEquals(levels)) levels = now.copyOf()
            kotlinx.coroutines.delay(if (levels.all { it == 0f }) 200 else 60)
        }
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "OUTPUT",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = Palette.TextFaint,
                modifier = Modifier.weight(1f)
            )
            Text(
                if (playing) "live" else "idle",
                style = MaterialTheme.typography.labelSmall,
                color = if (playing) Palette.Accent else Palette.TextFaint
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .height(84.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Palette.Well)
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            for (level in levels) {
                val height = (4f + level * 66f).dp
                Box(
                    Modifier
                        .weight(1f)
                        .height(height)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (level > 0.02f) Palette.Accent else Palette.Line)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            Text("40 Hz", style = MaterialTheme.typography.labelSmall, color = Palette.TextFaint)
            Spacer(Modifier.weight(1f))
            Text("22 kHz", style = MaterialTheme.typography.labelSmall, color = Palette.TextFaint)
        }
    }
}

/** Label, value and a line of explanation, on one row. */
@Composable
private fun Readout(label: String, value: String, note: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = Palette.Text)
            Text(note, style = MaterialTheme.typography.labelSmall, color = Palette.TextFaint)
        }
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = Palette.Accent
        )
    }
}

/** Scale markings under a slider, so the range is legible without dragging it. */
@Composable
private fun TickRow(labels: List<String>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
        labels.forEachIndexed { index, label ->
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextFaint
            )
            if (index != labels.lastIndex) Spacer(Modifier.weight(1f))
        }
    }
}

/** The lyrics, the one part of the panel that follows the position. */
@Composable
private fun LyricsAtPosition(controller: DesktopController, track: DesktopTrack?) {
    val positionMs by controller.engine.collectPositionMs()
    LyricsPanel(controller, track, positionMs)
}

/** Sketch of the reverb tail, so "room size" means something before you hear it. */
@Composable
private fun DecayCurve(decay: Float, mix: Float) {
    Spacer(Modifier.height(8.dp))
    Row(
        Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Palette.Well)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // Each bar is one reflection, falling off at the decay coefficient.
        var amplitude = mix.coerceIn(0.05f, 1f)
        repeat(22) {
            Box(
                Modifier
                    .weight(1f)
                    .height((2f + amplitude * 22f).dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(Palette.AccentSoft)
            )
            amplitude *= decay
        }
    }
}

@Composable
private fun OutputControls(
    outputs: List<DesktopAudioOutput>,
    selected: List<String>,
    signalSummary: String,
    onRefresh: () -> Unit,
    onToggle: (DesktopAudioOutput) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Tick more than one to play through several devices at once.",
            style = MaterialTheme.typography.bodySmall,
            color = Palette.TextDim,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        GhostButton("Refresh") { onRefresh() }
    }
    Spacer(Modifier.height(8.dp))
    Text(
        signalSummary,
        style = MaterialTheme.typography.labelSmall,
        color = Palette.Accent
    )
    Spacer(Modifier.height(10.dp))

    outputs.forEach { output ->
        val index = selected.indexOf(output.name)
        OutputRow(
            output = output,
            position = index,
            onClick = { onToggle(output) }
        )
    }

    Spacer(Modifier.height(14.dp))
    Text(
        // Worth stating: this is the capability Android could not give properly.
        "One decode feeds every device, so they stay sample-identical. Each " +
            "endpoint still has its own hardware latency, so mixing a Bluetooth " +
            "speaker with a wired one can sound offset.",
        style = MaterialTheme.typography.labelSmall,
        color = Palette.TextFaint
    )
}

@Composable
private fun OutputRow(output: DesktopAudioOutput, position: Int, onClick: () -> Unit) {
    val selected = position >= 0
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) Palette.Selected else Palette.Hover)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (output.isDefault) Icons.Default.Speaker else Icons.Default.Headphones,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = if (selected) Palette.Accent else Palette.TextDim
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                output.name,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) Palette.Text else Palette.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (position == 0) {
                Text("primary", style = MaterialTheme.typography.labelSmall, color = Palette.Accent)
            } else if (position > 0) {
                Text("mirror", style = MaterialTheme.typography.labelSmall, color = Palette.TextFaint)
            }
        }
        if (selected) {
            Icon(Icons.Default.Check, null, Modifier.size(15.dp), tint = Palette.Accent)
        }
    }
}

/** Fills outward from centre so "no shift" reads as neutral. */
@Composable
private fun PitchBar(semitones: Float) {
    val fraction = ((semitones + 12f) / 24f).coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Palette.Line)
    ) {
        val from = minOf(fraction, 0.5f)
        val to = maxOf(fraction, 0.5f)
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .padding(start = 0.dp)
        ) {
            Box(
                Modifier
                    .fillMaxWidth(to)
                    .height(4.dp)
                    .background(Color.Transparent)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(if (to > 0f) (to - from) / to else 0f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Palette.Accent)
                )
            }
        }
    }
}

@Composable
private fun Preset(label: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    HitSlopBox(
        interactionSource = interaction,
        slopX = 2.dp,
        slopY = 2.dp,
        onClick = onClick
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(
                    when {
                        selected -> Palette.Accent
                        hovered -> lerp(Palette.Hover, Palette.Accent, 0.22f)
                        else -> Palette.Hover
                    }
                )
                .padding(horizontal = 12.dp, vertical = 7.dp)
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
                fontWeight = FontWeight.SemiBold,
                color = when {
                    selected -> Palette.Base
                    hovered -> Palette.Text
                    else -> Palette.TextDim
                }
            )
        }
    }
}

@Composable
private fun sliderColours() = SliderDefaults.colors(
    thumbColor = Palette.Accent,
    activeTrackColor = Palette.Accent,
    inactiveTrackColor = Palette.Line,
    // The steps are still there to snap to; drawn, they filled the track with dots.
    activeTickColor = Color.Transparent,
    inactiveTickColor = Color.Transparent
)

private fun formatSemitones(value: Float): String {
    val rounded = (value * 10).roundToInt() / 10f
    val text = if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString()
    return if (rounded > 0f) "+$text st" else "$text st"
}

/**
 * Names the interval a pitch shift amounts to.
 *
 * A number of semitones is precise and means nothing to most people; "a fifth
 * up" is what they were actually reaching for. Only whole semitones get a name,
 * because anything between them is not an interval.
 */
private fun intervalName(semitones: Float, speed: Float = 1f): String {
    if (abs(semitones) < 0.05f) return "unchanged"

    // A preset imitating a resample pairs pitch to tempo exactly, which lands
    // between semitones by definition. Saying so beats calling it a near miss.
    if (abs(semitones - EffectPreset.resamplePitch(speed)) < 0.1f) {
        return "tracks the tempo exactly"
    }

    val rounded = semitones.roundToInt()
    if (abs(semitones - rounded) > 0.06f) return "between semitones"
    val names = listOf(
        "unchanged", "a semitone", "a whole tone", "a minor third", "a major third",
        "a fourth", "a tritone", "a fifth", "a minor sixth", "a major sixth",
        "a minor seventh", "a major seventh", "an octave"
    )
    val name = names.getOrNull(abs(rounded)) ?: "$rounded semitones"
    return if (rounded > 0) "$name up" else "$name down"
}

private val EQ_LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

/** Ten vertical faders. Click or drag anywhere on one; the middle line is 0 dB. */
@Composable
private fun EqualizerBands(gains: List<Float>, onChange: (Int, Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val accent = Palette.Accent
    val track = Palette.Line
    val zero = Palette.TextFaint
    Row(Modifier.fillMaxWidth().height(160.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        EQ_LABELS.forEachIndexed { band, label ->
            val db = gains.getOrElse(band) { 0f }
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (abs(db) < 0.25f) "0" else "%+.0f".format(db),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (abs(db) < 0.25f) Palette.TextFaint else Palette.Accent
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .pointerInput(band) {
                            detectTapGestures { change(band, dbAt(it.y, size.height)) }
                        }
                        .pointerInput(band) {
                            detectVerticalDragGestures(
                                onDragStart = { change(band, dbAt(it.y, size.height)) }
                            ) { pointer, _ ->
                                change(band, dbAt(pointer.position.y, size.height))
                            }
                        }
                        .drawBehind {
                            val x = size.width / 2f
                            val width = 3.dp.toPx()
                            val mid = size.height / 2f
                            val y = mid - (db / 12f) * mid
                            drawRoundRect(track, Offset(x - width / 2f, 0f), Size(width, size.height), CornerRadius(width))
                            drawLine(zero, Offset(x - 6.dp.toPx(), mid), Offset(x + 6.dp.toPx(), mid), 1.dp.toPx())
                            drawRect(accent, Offset(x - width / 2f, minOf(mid, y)), Size(width, abs(y - mid)))
                            drawCircle(accent, 6.dp.toPx(), Offset(x, y))
                        }
                )
                Text(label, style = MaterialTheme.typography.labelSmall, color = Palette.TextFaint)
            }
        }
    }
}

/** Half-decibel steps from -12 to +12 for a pointer at [y] on a fader [height] tall. */
private fun dbAt(y: Float, height: Int): Float {
    val fraction = 1f - (y / height).coerceIn(0f, 1f)
    return ((fraction * 24f - 12f) * 2f).roundToInt() / 2f
}


/**
 * What is coming next, in the order it will actually play - so with shuffle on
 * it is the shuffled order, not the list on screen.
 */
@Composable
private fun QueueList(controller: DesktopController) {
    val status by controller.engine.collectNowPlaying()
    // Worked out again when the song or the queue changes, not at every look.
    val coming by remember(status.track) { derivedStateOf { controller.upNext } }
    when {
        status.track == null -> Hint("Nothing is playing. Start a song and whatever follows it shows up here.")

        coming.isEmpty() -> Hint(
            if (controller.repeat == RepeatMode.ALL) {
                "Last one in the queue — repeat will take it back to the top."
            } else {
                "Last one in the queue."
            }
        )

        else -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${coming.size} to go" + if (controller.shuffle) " · shuffled" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextFaint,
                    modifier = Modifier.weight(1f)
                )
                GhostButton("Clear") { controller.clearQueue() }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(coming, key = { index, track -> "$index:${track.file.absolutePath}" }) { index, track ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .clickable { controller.playFromQueue(track) }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${index + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Palette.TextFaint,
                            modifier = Modifier.width(22.dp)
                        )
                        Artwork(track, 30.dp, corner = 5.dp)
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                track.title,
                                style = MaterialTheme.typography.bodySmall,
                                color = Palette.Text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                track.displayArtist,
                                style = MaterialTheme.typography.labelSmall,
                                color = Palette.TextDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            track.durationMs.asDuration(),
                            style = MaterialTheme.typography.labelSmall,
                            color = Palette.TextFaint
                        )
                        QueueButton(Icons.Default.KeyboardArrowUp, "Move up", index > 0) {
                            controller.moveInQueue(index, index - 1)
                        }
                        QueueButton(
                            Icons.Default.KeyboardArrowDown,
                            "Move down",
                            index < coming.lastIndex
                        ) {
                            controller.moveInQueue(index, index + 1)
                        }
                        QueueButton(Icons.Default.Close, "Take out of the queue", true) {
                            controller.removeFromQueue(track)
                        }
                    }
                }
            }
        }
    }
}

/** The small up, down and remove controls on a song that is waiting. */
@Composable
private fun QueueButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(24.dp)) {
        Icon(
            icon,
            description,
            tint = if (enabled) Palette.TextDim else Palette.Line,
            modifier = Modifier.size(15.dp)
        )
    }
}
