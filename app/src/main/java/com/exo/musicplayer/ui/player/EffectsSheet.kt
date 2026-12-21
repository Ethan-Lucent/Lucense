package com.exo.musicplayer.ui.player

import androidx.media3.common.util.UnstableApi
import androidx.annotation.OptIn
import com.exo.musicplayer.data.audio.CharacterEffect
import com.exo.musicplayer.data.audio.CharacterFx
import com.exo.musicplayer.data.audio.EqPreset
import com.exo.musicplayer.data.audio.StemKind
import com.exo.musicplayer.data.audio.StemMixState
import com.exo.musicplayer.data.audio.matchingEqPreset
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.playback.AudioFxState
import com.exo.musicplayer.ui.common.LineSlider
import com.exo.musicplayer.ui.theme.RefGroupedSection
import com.exo.musicplayer.ui.theme.RefPillChip
import com.exo.musicplayer.ui.theme.RefSettingDivider
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.playback.AudioOutput
import com.exo.musicplayer.playback.ToneProcessor
import com.exo.musicplayer.playback.FxPreset
import com.exo.musicplayer.playback.ReverbRoom
import kotlin.math.roundToInt

// The band labels live on ToneProcessor, which media3 marks unstable; only the labels are read here.
@OptIn(markerClass = [UnstableApi::class])
@Composable
fun EffectsSheet(
    state: AudioFxState,
    /** True while the song playing has effects of its own. */
    remembered: Boolean,
    hasSong: Boolean,
    controls: FxControls,
    outputs: List<AudioOutput>,
    selectedOutputs: Set<String>,
    mirrorOutputs: Boolean,
    /** Drives the "live"/"idle" note on the meter. */
    playing: Boolean = false,
    modifier: Modifier = Modifier
) {
    val onPreset = controls.onPreset
    val onSpeed = controls.onSpeed
    val onPitch = controls.onPitch
    val onReverbEnabled = controls.onReverbEnabled
    val onReverbRoom = controls.onReverbRoom
    val onReverbAmount = controls.onReverbAmount
    val onDrive = controls.onDrive
    val onReset = controls.onReset
    val onPickOutput = controls.onPickOutput
    val onMirrorOutputs = controls.onMirrorOutputs
    val hPad = Modifier.padding(horizontal = 20.dp)
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(hPad)
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.GraphicEq,
                contentDescription = null,
                tint = LocalUiTokens.current.accent
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Effects",
                style = MaterialTheme.typography.titleLarge,
                color = LocalUiTokens.current.textPrimary,
                modifier = Modifier.weight(1f)
            )
            AnimatedVisibility(visible = !state.isDefault) {
                TextButton(onClick = onReset) {
                    Icon(Icons.Default.Restore, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reset")
                }
            }
        }
        SpectrumMeter(
            playing = playing,
            modifier = Modifier
                .fillMaxWidth()
                .then(hPad)
                .padding(bottom = 14.dp)
        )

        Spacer(Modifier.height(4.dp))
        Text(
            "Speed, pitch, distortion, reverb and the equalizer are independent — stack them however you like.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = hPad
        )

        // Effects kept for one song, as on Windows: they come back when that
        // song plays and give way to the usual ones when it ends.
        if (hasSong) {
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(hPad)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (remembered) "Kept for this song" else "Only for this song?",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Text(
                        if (remembered) "These come back whenever it plays." else
                            "Remember these effects and they come back whenever it plays.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                }
                if (remembered) {
                    TextButton(onClick = controls.onRemember) { Text("Update") }
                    TextButton(onClick = controls.onForget) { Text("Forget") }
                } else {
                    TextButton(onClick = controls.onRemember) { Text("Remember") }
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        Text(
            "Output",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = hPad
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = if (outputs.isEmpty()) {
                "No outputs detected."
            } else if (selectedOutputs.isEmpty()) {
                "Following the system. Tap a device to pin playback to it."
            } else {
                "Pinned. Tap again to go back to the system default."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = hPad
        )
        Spacer(Modifier.height(10.dp))
        outputs.forEach { output ->
            OutputRow(
                output = output,
                selected = output.key in selectedOutputs,
                onClick = { onPickOutput(output.key) }
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth().then(hPad),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Play on several at once", style = MaterialTheme.typography.bodyMedium)
                Text(
                    // Stated up front because the limitation is Android's, not a bug.
                    "Experimental. Android has no real multi-output API, so extra " +
                        "devices run as separate synced players — expect an echo on " +
                        "Bluetooth, and some phones will just double up on one device.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = mirrorOutputs, onCheckedChange = onMirrorOutputs)
        }

        Spacer(Modifier.height(20.dp))
        Text(
            "Effects",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = hPad
        )
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .then(hPad),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FxPreset.entries.forEach { preset ->
                PresetChip(
                    label = preset.label,
                    selected = matches(state, preset),
                    onClick = { onPreset(preset) }
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            // Says what the selected preset actually does. "Nightcore" and
            // "Deep" are not self-explanatory, and the chips have no room to be.
            text = FxPreset.entries.firstOrNull { matches(state, it) }?.note ?: "Custom",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = hPad
        )

        Spacer(Modifier.height(20.dp))
        Box(modifier = Modifier.fillMaxWidth().then(hPad), contentAlignment = Alignment.Center) {
            PitchMeter(semitones = state.pitchSemitones)
        }
        LineSlider(
            value = state.pitchSemitones,
            onValueChange = onPitch,
            valueRange = AudioFxState.MIN_SEMITONES..AudioFxState.MAX_SEMITONES,
            // 96 stops gives quarter-semitone resolution without free-running drift.
            steps = 95,
            from = 0f,
            description = "Pitch",
            modifier = hPad
        )
        TickRow(listOf("-12", "-6", "0", "+6", "+12"))
        LabelRow("Pitch", state.pitchLabel)

        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth().then(hPad),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Speed,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text("Speed", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.weight(1f))
            Text(
                text = "%.2f×".format(state.speed),
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.primary
            )
        }
        LineSlider(
            value = state.speed,
            onValueChange = onSpeed,
            valueRange = AudioFxState.MIN_SPEED..AudioFxState.MAX_SPEED,
            steps = 29,
            from = 1f,
            description = "Speed",
            modifier = hPad
        )
        Text(
            text = "Tempo only — pitch stays where you set it above.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = hPad
        )

        val context = LocalContext.current
        val stemSplitterEnabled by remember(context) {
            (context.applicationContext as com.exo.musicplayer.MusicApp).prefs.stemSplitterEnabled
        }.collectAsState()
        if (stemSplitterEnabled) {
            Spacer(Modifier.height(20.dp))
            StemSplitterSection(
                stemMix = state.stemMix,
                onStemMix = controls.onStemMix,
                hPad = hPad
            )
        }

        Spacer(Modifier.height(20.dp))
        Text("Distortion", style = MaterialTheme.typography.bodyMedium, modifier = hPad)
        Spacer(Modifier.height(6.dp))
        LineSlider(value = state.drive, onValueChange = onDrive, description = "Distortion", modifier = hPad)
        LabelRow(
            "Drive",
            when {
                !CharacterFx.on(state.drive) -> "off"
                state.drive < 0.3f -> "warm · ${(state.drive * 100).roundToInt()}%"
                state.drive < 0.7f -> "crunchy · ${(state.drive * 100).roundToInt()}%"
                else -> "fuzz · ${(state.drive * 100).roundToInt()}%"
            }
        )
        Text(
            text = "Grit without getting louder: the level is evened out to what went in.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = hPad
        )

        // More in the same spirit: each a slider, off at the left.
        CharacterEffect.entries.forEach { effect ->
            Spacer(Modifier.height(16.dp))
            Text(effect.label, style = MaterialTheme.typography.bodyMedium, modifier = hPad)
            Spacer(Modifier.height(4.dp))
            LineSlider(
                value = state.amount(effect),
                onValueChange = { controls.onCharacter(effect, it) },
                description = effect.label,
                modifier = hPad
            )
            LabelRow(effect.note, effect.describe(state.amount(effect)))
        }

        Spacer(Modifier.height(20.dp))
        Row(
            modifier = Modifier.fillMaxWidth().then(hPad),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Reverb",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Switch(checked = state.reverbEnabled, onCheckedChange = onReverbEnabled)
        }

        AnimatedVisibility(visible = state.reverbEnabled) {
            Column {
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .then(hPad),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReverbRoom.entries.forEach { room ->
                        PresetChip(
                            label = room.label,
                            selected = state.reverbRoom == room,
                            onClick = { onReverbRoom(room) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                LineSlider(
                    value = state.reverbAmount,
                    onValueChange = onReverbAmount,
                    description = "Reverb amount",
                    modifier = hPad
                )
                LabelRow("Amount", "${(state.reverbAmount * 100).roundToInt()}%")
            }
        }

        Spacer(Modifier.height(20.dp))
        Row(
            modifier = Modifier.fillMaxWidth().then(hPad),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Equalizer", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Ten bands, 31 Hz to 16 kHz, the same as on Windows.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = state.eqEnabled, onCheckedChange = controls.onEqEnabled)
        }
        Spacer(Modifier.height(8.dp))
        val matchedEq = matchingEqPreset(state.eqGains)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .then(hPad),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            EqPreset.entries.forEach { preset ->
                PresetChip(
                    label = preset.label,
                    selected = matchedEq == preset && (state.eqEnabled || preset == EqPreset.Flat),
                    onClick = { controls.onEqPreset(preset) }
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = matchedEq?.note ?: "Custom curve.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = hPad
        )
        AnimatedVisibility(visible = state.eqEnabled) {
            Column {
                Spacer(Modifier.height(8.dp))
                Text(
                    "AutoEQ headphone profiles",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = hPad
                )
                Spacer(Modifier.height(6.dp))
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .then(hPad),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    com.exo.musicplayer.data.audio.AutoEqPresets.builtIn.forEach { profile ->
                        PresetChip(
                            label = profile.name,
                            selected = false,
                            onClick = {
                                profile.gains.forEachIndexed { idx, gain -> controls.onEqBand(idx, gain) }
                            }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                ToneProcessor.LABELS.forEachIndexed { band, label ->
                    Row(
                        modifier = Modifier.fillMaxWidth().then(hPad),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(36.dp)
                        )
                        LineSlider(
                            value = state.eqGains.getOrElse(band) { 0f },
                            onValueChange = { controls.onEqBand(band, (it * 2).roundToInt() / 2f) },
                            valueRange = -12f..12f,
                            from = 0f,
                            description = "$label band",
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "%+.1f".format(state.eqGains.getOrElse(band) { 0f }),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            modifier = Modifier.width(44.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.End
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(36.dp))
    }
}

@Composable
private fun OutputRow(output: AudioOutput, selected: Boolean, onClick: () -> Unit) {
    val tokens = LocalUiTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) tokens.accentSoft else tokens.elevated)
            .border(
                width = 0.75.dp,
                color = if (selected) tokens.accent.copy(alpha = 0.40f) else tokens.hairline,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (output.isSpeaker) {
                Icons.Default.Speaker
            } else {
                Icons.Default.Headphones
            },
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = if (selected) tokens.accent else tokens.textSecondary
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = output.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = tokens.textPrimary,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Icon(
                Icons.Default.Check,
                contentDescription = "Selected",
                modifier = Modifier.size(18.dp),
                tint = tokens.accent
            )
        }
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun LabelRow(label: String, value: String) {
    val tokens = LocalUiTokens.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = tokens.textTertiary,
            modifier = Modifier.weight(1f)
        )
        Text(
            value,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = tokens.accent
        )
    }
}

@Composable
private fun PresetChip(label: String, selected: Boolean, onClick: () -> Unit) {
    RefPillChip(label = label, selected = selected, onClick = onClick)
}

@OptIn(markerClass = [UnstableApi::class])
@Composable
private fun StemSplitterSection(
    stemMix: StemMixState,
    onStemMix: (StemMixState) -> Unit,
    hPad: Modifier
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as com.exo.musicplayer.MusicApp }
    val aiStatus by app.aiStems.status.collectAsState()
    val pbState by app.playback.state.collectAsState()
    val activeTrack by androidx.compose.runtime.produceState<com.exo.musicplayer.data.db.Track?>(
        initialValue = null,
        pbState.currentTrackId
    ) {
        val id = pbState.currentTrackId
        value = if (id != null) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.exo.musicplayer.data.db.MusicDatabase.get(app).trackDao().findById(id)
            }
        } else {
            null
        }
    }
    val activeTrackPath = activeTrack?.filePath
    val cachedStems by androidx.compose.runtime.produceState<com.exo.musicplayer.playback.AndroidStemFiles?>(
        initialValue = null,
        activeTrackPath, aiStatus.selectedModel, aiStatus.cacheBytes, aiStatus.separatingTrackPath
    ) {
        value = activeTrackPath?.let { path ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                app.aiStems.cachedStems(path, aiStatus.selectedModel)
            }
        }
    }
    val usingAi = cachedStems != null && stemMix.preferAi

    Row(
        modifier = Modifier.fillMaxWidth().then(hPad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "Stem Splitter",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Box(
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (usingAi) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(
                if (usingAi) aiStatus.selectedModel.label else "Mid/Side DSP",
                style = MaterialTheme.typography.labelSmall,
                color = if (usingAi) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = stemMix.enabled,
            onCheckedChange = { onStemMix(stemMix.copy(enabled = it)) }
        )
    }
    AnimatedVisibility(visible = stemMix.enabled) {
        Column {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .then(hPad),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PresetChip(
                    label = "All",
                    selected = stemMix.isUnity,
                    onClick = { onStemMix(stemMix.resetLevels()) }
                )
                PresetChip(
                    label = "Instrumental",
                    selected = stemMix.solo == null && stemMix.muted == setOf(StemKind.VOCALS),
                    onClick = { onStemMix(stemMix.instrumental()) }
                )
                PresetChip(
                    label = "Vocals",
                    selected = stemMix.solo == StemKind.VOCALS && stemMix.muted.isEmpty(),
                    onClick = { onStemMix(stemMix.vocalsOnly()) }
                )
                PresetChip(
                    label = "No drums",
                    selected = stemMix.solo == null && stemMix.muted == setOf(StemKind.DRUMS),
                    onClick = { onStemMix(stemMix.noDrums()) }
                )
                PresetChip(
                    label = "Bass",
                    selected = stemMix.solo == StemKind.BASS && stemMix.muted.isEmpty(),
                    onClick = { onStemMix(stemMix.bassOnly()) }
                )
            }
            Spacer(Modifier.height(8.dp))
            val visibleStems = if (cachedStems?.hasExtendedStems == true) StemKind.SIX_STEMS else StemKind.FOUR_STEMS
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
                Row(
                    modifier = Modifier.fillMaxWidth().then(hPad),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        kind.label,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = if (effective > 0.001f) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        readout,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = if (isSolo) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(8.dp))
                    StemPill(
                        label = "M",
                        active = isMuted,
                        onClick = { onStemMix(stemMix.toggleMute(kind)) }
                    )
                    Spacer(Modifier.width(6.dp))
                    StemPill(
                        label = "S",
                        active = isSolo,
                        highlight = true,
                        onClick = { onStemMix(stemMix.toggleSolo(kind)) }
                    )
                }
                LineSlider(
                    value = stemMix.gain(kind),
                    onValueChange = { onStemMix(stemMix.withGain(kind, it)) },
                    valueRange = 0f..1.5f,
                    from = 1f,
                    description = kind.label,
                    modifier = hPad
                )
            }
            Spacer(Modifier.height(10.dp))
            val modelShort = when (aiStatus.selectedModel) {
                com.exo.musicplayer.data.audio.OnnxStemModel.SCNET_BASE -> "SCNet"
                com.exo.musicplayer.data.audio.OnnxStemModel.MDX_VOCALS -> "MDX"
                else -> aiStatus.selectedModel.label
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(hPad)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PresetChip(
                        label = "SCNet · Best 4-Stem",
                        selected = aiStatus.selectedModel == com.exo.musicplayer.data.audio.OnnxStemModel.SCNET_BASE,
                        onClick = { app.aiStems.selectModel(com.exo.musicplayer.data.audio.OnnxStemModel.SCNET_BASE) }
                    )
                    PresetChip(
                        label = "MDX · Fast Vocals",
                        selected = aiStatus.selectedModel == com.exo.musicplayer.data.audio.OnnxStemModel.MDX_VOCALS,
                        onClick = { app.aiStems.selectModel(com.exo.musicplayer.data.audio.OnnxStemModel.MDX_VOCALS) }
                    )
                }
                when {
                    cachedStems != null -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "ONNX AI stems ready ($modelShort)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            PresetChip(
                                label = if (stemMix.preferAi) "AI Stems" else "Mid/Side DSP",
                                selected = stemMix.preferAi,
                                onClick = { onStemMix(stemMix.copy(preferAi = !stemMix.preferAi)) }
                            )
                        }
                    }
                    aiStatus.downloading -> {
                        Text(
                            aiStatus.stageMessage.ifBlank { "Downloading ${aiStatus.selectedModel.label}…" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        LinearProgressIndicator(
                            progress = { aiStatus.downloadProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                        )
                        TextButton(onClick = { app.aiStems.cancel() }) { Text("Cancel") }
                    }
                    aiStatus.separatingTrackPath != null -> {
                        Text(
                            aiStatus.stageMessage.ifBlank { "Separating stems…" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        LinearProgressIndicator(
                            progress = { aiStatus.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                        )
                        TextButton(onClick = { app.aiStems.cancel() }) { Text("Cancel") }
                    }
                    aiStatus.modelReady -> {
                        Text(
                            "${aiStatus.selectedModel.label} (~${aiStatus.selectedModel.sizeMb.toInt()} MB) is ready on device.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            enabled = activeTrack != null,
                            onClick = {
                                activeTrack?.let { t ->
                                    app.aiStems.splitTrack(t) {
                                        onStemMix(stemMix.copy(enabled = true, preferAi = true))
                                    }
                                }
                            }
                        ) { Text("Split this song with AI ($modelShort)") }
                    }
                    else -> {
                        Text(
                            "Mid/Side DSP runs live with zero download. Download ${aiStatus.selectedModel.label} (~${aiStatus.selectedModel.sizeMb.toInt()} MB, MIT) for fast on-device AI stems.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = { app.aiStems.downloadModel() }) {
                            Text("Download $modelShort (~${aiStatus.selectedModel.sizeMb.toInt()} MB)")
                        }
                    }
                }
                aiStatus.error?.let { err ->
                    Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                if (cachedStems != null || aiStatus.cacheBytes > 0L) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (cachedStems != null && aiStatus.separatingTrackPath == null) {
                            TextButton(
                                enabled = activeTrack != null,
                                onClick = {
                                    activeTrack?.let { t ->
                                        app.aiStems.splitTrack(t, forceResplit = true) {
                                            onStemMix(stemMix.copy(enabled = true, preferAi = true))
                                        }
                                    }
                                }
                            ) { Text("Re-split") }
                        }
                        if (aiStatus.cacheBytes > 0L) {
                            val mb = aiStatus.cacheBytes / (1024.0 * 1024.0)
                            TextButton(onClick = { app.aiStems.clearCache() }) {
                                Text("Clear stem cache (%.1f MB)".format(mb))
                            }
                        }
                    }
                }
            }
        }
    }
    if (!stemMix.enabled) {
        Text(
            "Isolate vocals, drums, bass, and other with STFT HPSS DSP or on-device SCNet AI.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = hPad
        )
    }
}

@Composable
private fun StemPill(
    label: String,
    active: Boolean,
    highlight: Boolean = false,
    onClick: () -> Unit
) {
    val bg = when {
        active && highlight -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
        active -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        active && highlight -> MaterialTheme.colorScheme.primary
        active -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        Modifier
            .size(width = 28.dp, height = 22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg
        )
    }
}

/** A preset reads as selected only when every axis still matches it. */
private fun matches(state: AudioFxState, preset: FxPreset): Boolean {
    val p = preset.state
    return kotlin.math.abs(state.speed - p.speed) < 0.005f &&
        kotlin.math.abs(state.pitchSemitones - p.pitchSemitones) < 0.05f &&
        state.reverbEnabled == p.reverbEnabled &&
        (!p.reverbEnabled || state.reverbRoom == p.reverbRoom)
}

/**
 * Scale markings under a slider.
 *
 * A slider with no scale only tells you where the handle is, not what that
 * means, which matters most for pitch — where the useful information is how far
 * from centre you are.
 */
@Composable
private fun TickRow(labels: List<String>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        labels.forEachIndexed { index, label ->
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (index != labels.lastIndex) Spacer(Modifier.weight(1f))
        }
    }
}
