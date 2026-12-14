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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.exo.musicplayer.data.download.DownloadEtaTracker
import com.exo.musicplayer.data.download.DownloadFormat
import com.exo.musicplayer.data.download.DownloadQuality
import com.exo.musicplayer.data.download.YouTubeTrouble
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefEmptyState
import com.exo.musicplayer.ui.theme.RefGroupedSection
import com.exo.musicplayer.ui.theme.RefIconCircle
import com.exo.musicplayer.ui.theme.RefPillChip
import com.exo.musicplayer.ui.theme.RefPrimaryButton
import com.exo.musicplayer.ui.theme.RefSearchField
import com.exo.musicplayer.ui.theme.RefSecondaryButton
import com.exo.musicplayer.ui.theme.RefSettingDivider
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
    modifier: Modifier = Modifier,
    showBack: Boolean = true,
    soundCloudFallback: Boolean = false,
    onSoundCloudFallbackChange: (Boolean) -> Unit = {},
    youtubeSignedIn: Boolean = false,
    onSignInToYouTube: () -> Unit = {}
) {
    val tokens = LocalUiTokens.current
    val clipboard = LocalClipboardManager.current
    var optionsOpen by remember { mutableStateOf(false) }

    val optionsSummary = remember(format, quality, embedArt, cutNonMusic, downloadPlaylist, soundCloudFallback) {
        listOfNotNull(
            format.label,
            if (!format.lossy) "lossless" else quality.label,
            "artwork".takeIf { embedArt },
            "skip non-music".takeIf { cutNonMusic },
            "full playlist".takeIf { downloadPlaylist },
            "SoundCloud fallback".takeIf { soundCloudFallback }
        ).joinToString(" · ")
    }

    Column(
        modifier
            .fillMaxSize()
            .background(tokens.canvas)
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = if (showBack) 12.dp else 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showBack) {
                RefIconCircle(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    onClick = onBack,
                    size = 36.dp
                )
                Spacer(Modifier.width(12.dp))
            }
            Text(
                text = "Downloads",
                color = tokens.textPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
                modifier = Modifier.weight(1f)
            )
            RefIconCircle(
                icon = Icons.Rounded.Update,
                contentDescription = "Update yt-dlp",
                enabled = !state.busy,
                onClick = onUpdate,
                size = 36.dp
            )
        }

        Text(
            text = "Paste a YouTube, SoundCloud, Spotify, Apple Music, Deezer or Bandcamp link, or search a song title.",
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = tokens.textTertiary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RefSearchField(
                value = url,
                onValueChange = onUrlChange,
                placeholder = "Link, or artist and song name…",
                leadingIcon = Icons.Rounded.Link,
                onSearch = { if (!state.busy && url.isNotBlank()) onDownload() },
                modifier = Modifier.weight(1f)
            )
            RefIconCircle(
                icon = Icons.Rounded.ContentPaste,
                contentDescription = "Paste",
                enabled = !state.busy,
                size = 42.dp,
                onClick = { clipboard.getText()?.text?.let(onUrlChange) }
            )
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
                RefPrimaryButton(
                    label = "Download",
                    icon = Icons.Rounded.Download,
                    enabled = !state.busy && url.isNotBlank(),
                    onClick = onDownload,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
                if (state.busy) {
                    RefSecondaryButton(
                        label = "Stop",
                        onClick = onCancel,
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            RefGroupedSection(label = null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { optionsOpen = !optionsOpen }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Download options",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.textPrimary
                        )
                        Text(
                            optionsSummary,
                            fontSize = 12.5.sp,
                            color = tokens.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        if (optionsOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (optionsOpen) "Hide options" else "Show options",
                        tint = tokens.textSecondary
                    )
                }

                AnimatedVisibility(visible = optionsOpen) {
                    Column(Modifier.padding(bottom = 10.dp)) {
                        RefSettingDivider()
                        Spacer(Modifier.height(10.dp))
                        Text("Quality", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = tokens.textSecondary)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DownloadQuality.entries.forEach { option ->
                                RefPillChip(
                                    label = option.label,
                                    selected = option == quality,
                                    onClick = { onQualityChange(option) }
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (format.lossy) quality.description else "Lossless format keeps full stream quality.",
                            fontSize = 11.5.sp,
                            color = tokens.textTertiary
                        )

                        Spacer(Modifier.height(12.dp))
                        Text("Format", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = tokens.textSecondary)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DownloadFormat.entries.forEach { option ->
                                RefPillChip(
                                    label = option.label,
                                    selected = option == format,
                                    onClick = { onFormatChange(option) }
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        RefSettingDivider()
                        OptionToggleRow(
                            title = "Embed cover art",
                            note = "Embeds artwork and fetches missing metadata automatically",
                            checked = embedArt,
                            onCheckedChange = onEmbedArtChange
                        )
                        RefSettingDivider()
                        OptionToggleRow(
                            title = "Cut non-music segments",
                            note = "Removes spoken intros and skits via SponsorBlock",
                            checked = cutNonMusic,
                            onCheckedChange = onCutNonMusicChange
                        )
                        RefSettingDivider()
                        OptionToggleRow(
                            title = "Download whole playlist",
                            note = "Fetch every item when pasting a track inside a playlist",
                            checked = downloadPlaylist,
                            onCheckedChange = onDownloadPlaylistChange
                        )
                        RefSettingDivider()
                        OptionToggleRow(
                            title = "SoundCloud fallback for YouTube",
                            note = "Automatically try SoundCloud if YouTube refuses a VPN or bot check",
                            checked = soundCloudFallback,
                            onCheckedChange = onSoundCloudFallbackChange
                        )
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
                    .clip(RoundedCornerShape(18.dp))
                    .background(tokens.panel)
                    .border(0.75.dp, tokens.hairlineStrong, RoundedCornerShape(18.dp))
                    .padding(16.dp)
            ) {
                if (state.queueSize > 1) {
                    Text(
                        "Song ${state.queuePosition} of ${state.queueSize}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.accent
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = tokens.accent
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = state.stage,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = tokens.textPrimary
                    )
                }
                if (state.percent > 0f) {
                    Spacer(Modifier.height(12.dp))
                    val frac = (state.percent / 100f).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(tokens.textPrimary.copy(alpha = 0.14f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(frac)
                                .height(5.dp)
                                .clip(CircleShape)
                                .background(tokens.accent)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = buildString {
                            append("${state.percent.roundToInt()}%")
                            val eta = state.etaLabel?.takeIf { it.isNotBlank() }
                                ?: DownloadEtaTracker.formatEta(state.etaSeconds).takeIf { it.isNotEmpty() }
                            if (eta != null) append(" · $eta")
                        },
                        fontSize = 12.sp,
                        color = tokens.textSecondary
                    )
                }
                state.title?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = it,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                state.note?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(text = it, fontSize = 12.sp, color = tokens.accent)
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        state.message?.let { message ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (state.isError) MaterialTheme.colorScheme.errorContainer else tokens.accentSoft
                    )
                    .border(
                        0.75.dp,
                        if (state.isError) MaterialTheme.colorScheme.error.copy(alpha = 0.4f) else tokens.accent.copy(alpha = 0.3f),
                        RoundedCornerShape(16.dp)
                    )
                    .padding(14.dp)
            ) {
                Text(
                    text = message,
                    fontSize = 13.5.sp,
                    color = if (state.isError) MaterialTheme.colorScheme.onErrorContainer else tokens.textPrimary
                )
                if (state.isError && state.offerUpdate) {
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = onUpdate) {
                        Icon(Icons.Rounded.Update, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Update yt-dlp & retry")
                    }
                }
                if (state.isError && !youtubeSignedIn && isYouTubeRefusal(message)) {
                    Spacer(Modifier.height(8.dp))
                    RefSecondaryButton(
                        label = "Sign in to YouTube",
                        height = 34.dp,
                        onClick = onSignInToYouTube
                    )
                }
            }
        }

        if (entries.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Queue",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = tokens.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (entries.any { it.done }) {
                    TextButton(onClick = onClearFinished) {
                        Text("Clear finished", color = tokens.textSecondary)
                    }
                }
            }
            entries.asReversed().forEach { entry ->
                DownloadQueueRow(
                    entry = entry,
                    canRetry = entry.failed && !state.busy,
                    onRetry = { onRetryEntry(entry.id) },
                    showSignIn = entry.failed && !youtubeSignedIn && isYouTubeRefusal(entry.status),
                    onSignInToYouTube = onSignInToYouTube
                )
            }
        } else if (!state.busy) {
            RefEmptyState(
                icon = Icons.Rounded.Download,
                title = "No downloads yet",
                description = "Paste any music link or track name above to download locally."
            )
        }

        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun OptionToggleRow(
    title: String,
    note: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val tokens = LocalUiTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = tokens.textPrimary)
            Text(note, fontSize = 12.sp, color = tokens.textTertiary)
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DownloadQueueRow(
    entry: DownloadQueueEntry,
    canRetry: Boolean,
    onRetry: () -> Unit,
    showSignIn: Boolean = false,
    onSignInToYouTube: () -> Unit = {}
) {
    val tokens = LocalUiTokens.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.elevated)
            .border(0.75.dp, if (!entry.done) tokens.hairlineStrong else tokens.hairline, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                !entry.done -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = tokens.accent)
                entry.failed -> Icon(
                    Icons.Rounded.ErrorOutline,
                    contentDescription = "Failed",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
                else -> Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = "Done",
                    tint = tokens.accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    entry.title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary,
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
                    fontSize = 12.5.sp,
                    color = if (entry.failed) MaterialTheme.colorScheme.error else tokens.textTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                entry.note?.let {
                    Text(
                        it,
                        fontSize = 12.sp,
                        color = tokens.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (showSignIn) {
                    Spacer(Modifier.height(8.dp))
                    RefSecondaryButton(
                        label = "Sign in to YouTube",
                        height = 34.dp,
                        onClick = onSignInToYouTube
                    )
                }
            }
            if (canRetry) {
                IconButton(onClick = onRetry, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Retry ${entry.title}", tint = tokens.textPrimary)
                }
            }
        }
        if (!entry.done && entry.percent > 0f) {
            Spacer(Modifier.height(8.dp))
            val frac = (entry.percent / 100f).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(tokens.textPrimary.copy(alpha = 0.14f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(frac)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(tokens.accent)
                )
            }
        }
    }
}

private fun isYouTubeRefusal(text: String): Boolean =
    YouTubeTrouble.refused(text) || text.contains("YouTube refused", ignoreCase = true)
