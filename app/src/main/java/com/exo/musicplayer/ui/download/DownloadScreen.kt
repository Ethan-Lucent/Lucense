package com.exo.musicplayer.ui.download

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.data.download.DownloadFormat
import com.exo.musicplayer.data.download.DownloadQuality
import com.exo.musicplayer.ui.theme.FrostedFieldBox
import com.exo.musicplayer.ui.theme.glassTextFieldColors
import com.exo.musicplayer.ui.theme.liquidGlassSurface
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadScreen(
    state: DownloadUiState,
    entries: List<DownloadQueueEntry>,
    url: String,
    onUrlChange: (String) -> Unit,
    onDownload: () -> Unit,
    quality: DownloadQuality,
    onQualityChange: (DownloadQuality) -> Unit,
    format: DownloadFormat,
    onFormatChange: (DownloadFormat) -> Unit,
    embedArt: Boolean,
    onEmbedArtChange: (Boolean) -> Unit,
    cutNonMusic: Boolean,
    onCutNonMusicChange: (Boolean) -> Unit,
    downloadPlaylist: Boolean,
    onDownloadPlaylistChange: (Boolean) -> Unit,
    onRetryEntry: (Long) -> Unit,
    onClearFinished: () -> Unit,
    onCancel: () -> Unit,
    onUpdate: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var optionsOpen by remember { mutableStateOf(false) }

    val optionsSummary = remember(format, quality, embedArt, cutNonMusic, downloadPlaylist) {
        listOfNotNull(
            format.label,
            if (!format.lossy) "lossless" else "${quality.label} quality",
            "cover art".takeIf { embedArt },
            "non-music cut".takeIf { cutNonMusic },
            "whole playlist".takeIf { downloadPlaylist }
        ).joinToString(" · ")
    }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 20.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = "Download",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onUpdate, enabled = !state.busy) {
                Icon(Icons.Default.Update, contentDescription = "Update yt-dlp")
            }
        }

        Text(
            text = "Paste a track, album, playlist, or artist profile link from YouTube, SoundCloud, Bandcamp, Spotify, Apple Music or Deezer, " +
                "or type an artist and song name. Tracks already in your library are skipped automatically.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FrostedFieldBox(
                modifier = Modifier.weight(1f),
                shape = MaterialTheme.shapes.large
            ) {
                OutlinedTextField(
                    value = url,
                    onValueChange = onUrlChange,
                    placeholder = { Text("Link, or artist and song name") },
                    singleLine = true,
                    enabled = !state.busy,
                    shape = MaterialTheme.shapes.large,
                    colors = glassTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = { clipboard.getText()?.text?.let(onUrlChange) },
                enabled = !state.busy
            ) {
                Icon(Icons.Default.ContentPaste, contentDescription = "Paste")
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onDownload,
                    enabled = !state.busy && url.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Download")
                }
                if (state.busy) {
                    OutlinedButton(onClick = onCancel) { Text("Stop") }
                }
            }

            Spacer(Modifier.height(10.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(shape = RoundedCornerShape(14.dp))
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { optionsOpen = !optionsOpen }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Options", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                optionsSummary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            if (optionsOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (optionsOpen) "Hide options" else "Show options"
                        )
                    }

                    AnimatedVisibility(visible = optionsOpen) {
                        Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Quality", style = MaterialTheme.typography.bodySmall)
                                DownloadQuality.entries.forEach { option ->
                                    DownloadOptionPill(
                                        label = option.label,
                                        selected = option == quality,
                                        onClick = { onQualityChange(option) }
                                    )
                                }
                            }
                            Text(
                                if (format.lossy) quality.description else "Doesn't apply to ${format.label}, which keeps everything",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(0.dp)
                            ) {
                                Text(
                                    "Format",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                )
                                DownloadFormat.entries.forEach { option ->
                                    DownloadOptionPill(
                                        label = option.label,
                                        selected = option == format,
                                        onClick = { onFormatChange(option) }
                                    )
                                }
                            }
                            Text(
                                format.note,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            OptionToggleRow(
                                title = "Embed cover art",
                                note = "Embeds the thumbnail into the file and looks up missing covers automatically",
                                checked = embedArt,
                                onCheckedChange = onEmbedArtChange
                            )
                            OptionToggleRow(
                                title = "Cut the non-music parts of music videos",
                                note = "Spoken intros and skits that SponsorBlock's listeners have marked",
                                checked = cutNonMusic,
                                onCheckedChange = onCutNonMusicChange
                            )
                            OptionToggleRow(
                                title = "Download the whole playlist",
                                note = "When a YouTube link comes from inside a playlist, download every song in it",
                                checked = downloadPlaylist,
                                onCheckedChange = onDownloadPlaylistChange
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        if (state.busy) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .liquidGlassSurface(shape = RoundedCornerShape(18.dp), highlighted = true)
                    .padding(16.dp)
            ) {
                if (state.queueSize > 1) {
                    Text(
                        "Song ${state.queuePosition} of ${state.queueSize}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(text = state.stage, style = MaterialTheme.typography.bodyMedium)
                }
                if (state.percent > 0f) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { (state.percent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = buildString {
                            append("${state.percent.roundToInt()}%")
                            val eta = state.etaLabel?.takeIf { it.isNotBlank() }
                                ?: com.exo.musicplayer.data.download.DownloadEtaTracker.formatEta(state.etaSeconds)
                                    .takeIf { it.isNotEmpty() }
                            if (eta != null) append("  ·  $eta")
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                state.title?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                state.note?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        state.message?.let { message ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (state.isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    if (state.isError && state.offerUpdate) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = onUpdate) {
                            Icon(Icons.Default.Update, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Update yt-dlp and retry")
                        }
                    }
                }
            }
        }

        if (entries.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Queue",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (entries.any { it.done }) {
                    TextButton(onClick = onClearFinished) { Text("Clear finished") }
                }
            }
            entries.asReversed().forEach { entry ->
                DownloadQueueRow(
                    entry = entry,
                    canRetry = entry.failed && !state.busy,
                    onRetry = { onRetryEntry(entry.id) }
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "A song name is found on YouTube before anything downloads: the " +
                "original upload is picked over sped-up, slowed, cover and live " +
                "versions, and if none of the results is the song, nothing is saved. " +
                "Spotify links are matched the same way, since Spotify's own audio is " +
                "DRM protected.\n\n" +
                "yt-dlp is bundled and runs entirely on your phone — nothing is " +
                "sent to a server. YouTube changes often break it; the update button " +
                "above fetches a newer yt-dlp without reinstalling the app.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun DownloadOptionPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(if (selected) scheme.primaryContainer else scheme.surfaceContainerLow)
            .border(
                width = if (selected) 0.7.dp else 0.6.dp,
                color = if (selected) scheme.primary.copy(alpha = 0.40f) else scheme.outlineVariant.copy(alpha = 0.30f),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant
        )
    }
}

@Composable
private fun OptionToggleRow(
    title: String,
    note: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DownloadQueueRow(
    entry: DownloadQueueEntry,
    canRetry: Boolean,
    onRetry: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .liquidGlassSurface(shape = RoundedCornerShape(14.dp), highlighted = !entry.done)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    !entry.done -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    entry.failed -> Icon(
                        Icons.Default.ErrorOutline,
                        contentDescription = "Failed",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                    else -> Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = "Done",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        buildString {
                            append(entry.status)
                            if (!entry.done && entry.percent > 0f && entry.percent < 100f) {
                                append(" · ${entry.percent.roundToInt()}%")
                            }
                            if (!entry.done && !entry.etaLabel.isNullOrBlank()) {
                                append(" · ${entry.etaLabel}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = if (entry.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    entry.note?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (canRetry) {
                    IconButton(onClick = onRetry, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = "Retry ${entry.title}")
                    }
                }
            }
            if (!entry.done && entry.percent > 0f) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (entry.percent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
}
