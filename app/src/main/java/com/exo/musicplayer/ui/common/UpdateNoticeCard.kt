package com.exo.musicplayer.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.exo.musicplayer.BuildConfig
import com.exo.musicplayer.data.update.AndroidAppUpdater
import com.exo.musicplayer.ui.UpdateState
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefPrimaryButton

@Composable
fun UpdateNoticeCard(
    state: UpdateState?,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: () -> Unit,
    onOpenReleasePage: (String) -> Unit,
    onLater: () -> Unit,
    onSkip: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalUiTokens.current
    val visible = state is UpdateState.Available ||
        state is UpdateState.Downloading ||
        state is UpdateState.ReadyToInstall ||
        (state is UpdateState.Error && state.version != null)

    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier
    ) {
        if (state == null || !visible) return@AnimatedVisibility
        val shape = RoundedCornerShape(14.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .clip(shape)
                .background(tokens.panel, shape)
                .border(0.75.dp, tokens.hairlineStrong, shape)
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            when (state) {
                is UpdateState.Available -> {
                    val sizeLabel = state.asset?.size
                        ?.takeIf { it > 0L }
                        ?.let { " · ${AndroidAppUpdater.formatMegabytes(it)}" }
                        .orEmpty()
                    Text(
                        text = "Lucense ${state.version} is available",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Installed: ${BuildConfig.VERSION_NAME}$sizeLabel",
                        fontSize = 12.5.sp,
                        color = tokens.textTertiary
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RefPrimaryButton(
                            label = if (state.asset != null) "Update" else "Get update",
                            icon = Icons.Rounded.SystemUpdate,
                            onClick = {
                                if (state.asset != null) onDownload() else onOpenReleasePage(state.url)
                            },
                            height = 36.dp
                        )
                        TextButton(onClick = onLater) { Text("Later", color = tokens.textSecondary) }
                        TextButton(onClick = { onSkip(state.version) }) {
                            Text("Skip", color = tokens.textTertiary)
                        }
                    }
                }

                is UpdateState.Downloading -> {
                    val fraction = state.progress
                    val progressText = buildString {
                        val done = AndroidAppUpdater.formatMegabytes(state.downloadedBytes)
                        if (done.isNotEmpty()) append(done)
                        val total = AndroidAppUpdater.formatMegabytes(state.totalBytes)
                        if (total.isNotEmpty()) {
                            if (isNotEmpty()) append(" / ")
                            append(total)
                        }
                        fraction?.let { pct ->
                            val percent = (pct * 100f).toInt()
                            if (isNotEmpty()) append(" · ")
                            append("$percent%")
                        }
                    }.ifEmpty { "Starting download…" }

                    Text(
                        text = "Downloading Lucense ${state.version}…",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = progressText,
                        fontSize = 12.5.sp,
                        color = tokens.textTertiary
                    )
                    Spacer(Modifier.height(8.dp))
                    if (fraction != null) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                            color = tokens.accent,
                            trackColor = tokens.surface
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                            color = tokens.accent,
                            trackColor = tokens.surface
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TextButton(onClick = onCancelDownload) {
                            Text("Cancel", color = tokens.textSecondary)
                        }
                    }
                }

                is UpdateState.ReadyToInstall -> {
                    val sizeLabel = AndroidAppUpdater.formatMegabytes(state.apkSizeBytes)
                        .takeIf { it.isNotEmpty() }
                        ?.let { " ($it)" }
                        .orEmpty()
                    Text(
                        text = "Lucense ${state.version} is ready",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Verified APK$sizeLabel · Ready to install",
                        fontSize = 12.5.sp,
                        color = tokens.textTertiary
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RefPrimaryButton(
                            label = "Install now",
                            icon = Icons.Rounded.InstallMobile,
                            onClick = onInstall,
                            height = 36.dp
                        )
                        TextButton(onClick = onLater) { Text("Later", color = tokens.textSecondary) }
                        TextButton(onClick = { onSkip(state.version) }) {
                            Text("Skip", color = tokens.textTertiary)
                        }
                    }
                }

                is UpdateState.Error -> {
                    Text(
                        text = "Update failed",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = state.message,
                        fontSize = 12.5.sp,
                        color = tokens.textTertiary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.asset != null) {
                            RefPrimaryButton(
                                label = "Retry",
                                icon = Icons.Rounded.Refresh,
                                onClick = onDownload,
                                height = 36.dp
                            )
                        }
                        state.url?.let { releaseUrl ->
                            TextButton(onClick = { onOpenReleasePage(releaseUrl) }) {
                                Text("GitHub", color = tokens.textSecondary)
                            }
                        }
                        TextButton(onClick = onLater) { Text("Later", color = tokens.textTertiary) }
                    }
                }

                else -> Unit
            }
        }
    }
}
