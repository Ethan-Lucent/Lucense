package com.exo.musicplayer.ui.common

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.exo.musicplayer.data.sync.AndroidPartyState
import com.exo.musicplayer.data.sync.DiscoveredParty
import com.exo.musicplayer.data.sync.LanSyncProtocol
import com.exo.musicplayer.data.sync.PartyAction
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefSecondaryButton
import com.exo.musicplayer.ui.theme.glassTextFieldColors
import com.exo.musicplayer.ui.theme.refCard
import com.exo.musicplayer.util.asDuration

/**
 * Compact bar above the mini player while connected to a LAN Listening Party.
 */
@Composable
fun ListeningPartyBar(
    state: AndroidPartyState,
    onOpen: () -> Unit,
    onTogglePlay: () -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!state.connected && !state.connecting) return
    val context = LocalContext.current
    val tokens = LocalUiTokens.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .refCard(shape = RoundedCornerShape(14.dp), bg = tokens.elevated, border = tokens.hairlineStrong)
            .clickable(onClick = onOpen)
            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(tokens.panel),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Groups,
                contentDescription = null,
                tint = tokens.accent,
                modifier = Modifier.size(20.dp)
            )
            state.coverUrl?.let { url ->
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(url)
                        .addHeader(LanSyncProtocol.HEADER_PIN, state.hostPin)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = state.track?.title ?: if (state.connecting) "Connecting to party…" else "Listening Party",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = buildString {
                append("Party")
                if (state.hostName.isNotBlank()) append(" · ${state.hostName}")
                state.statusNote?.let { append(" · $it") }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (state.allowGuestControl && state.track != null) {
            IconButton(onClick = onTogglePlay) {
                Icon(
                    if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (state.playing) "Pause party" else "Play party",
                    tint = tokens.textPrimary
                )
            }
        }
        IconButton(onClick = onLeave) {
            Icon(Icons.Default.Close, contentDescription = "Leave party", tint = tokens.textSecondary)
        }
    }
}

@Composable
fun ListeningPartyDialog(
    state: AndroidPartyState,
    initialAddress: String,
    discovered: List<DiscoveredParty>,
    scanning: Boolean,
    onScan: () -> Unit,
    onJoin: (address: String, pin: String, deviceName: String) -> Unit,
    onCommand: (PartyAction, Long) -> Unit,
    onResync: () -> Unit,
    onLeave: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var address by rememberSaveable(initialAddress) { mutableStateOf(initialAddress) }
    var pin by remember { mutableStateOf("") }
    val defaultName = remember {
        "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" }
    }
    var deviceName by rememberSaveable { mutableStateOf(defaultName) }

    val tokens = LocalUiTokens.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.sheetBg,
        titleContentColor = tokens.textPrimary,
        textContentColor = tokens.textSecondary,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Groups, contentDescription = null)
                Text("LAN Listening Party")
            }
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.connected || state.connecting) {
                    Text(
                        "Connected to ${state.hostName.ifBlank { state.hostAddress }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val track = state.track
                    if (track != null) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Headphones, contentDescription = null)
                                state.coverUrl?.let { url ->
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(url)
                                            .addHeader(LanSyncProtocol.HEADER_PIN, state.hostPin)
                                            .build(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    track.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    track.artist.ifBlank { "Unknown artist" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                state.statusNote?.let { note ->
                                    Text(
                                        note,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        val duration = state.durationMs.coerceAtLeast(track.durationMs)
                        val progress = if (duration > 0L) (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
                        if (state.allowGuestControl && duration > 0L) {
                            var scrub by remember(state.positionMs) { mutableStateOf(progress) }
                            var scrubbing by remember { mutableStateOf(false) }
                            Slider(
                                value = if (scrubbing) scrub else progress,
                                onValueChange = {
                                    scrubbing = true
                                    scrub = it
                                },
                                onValueChangeFinished = {
                                    scrubbing = false
                                    onCommand(PartyAction.SEEK, (duration * scrub).toLong())
                                }
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(state.positionMs.asDuration(), style = MaterialTheme.typography.labelSmall)
                            Text(duration.asDuration(), style = MaterialTheme.typography.labelSmall)
                        }

                        if (state.allowGuestControl) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { onCommand(PartyAction.PREVIOUS, 0L) }) {
                                    Icon(Icons.Default.SkipPrevious, contentDescription = "Previous")
                                }
                                IconButton(onClick = { onCommand(PartyAction.TOGGLE_PLAY, 0L) }) {
                                    Icon(
                                        if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = if (state.playing) "Pause" else "Play"
                                    )
                                }
                                IconButton(onClick = { onCommand(PartyAction.NEXT, 0L) }) {
                                    Icon(Icons.Default.SkipNext, contentDescription = "Next")
                                }
                            }
                        } else {
                            Text(
                                "Host controls playback",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(
                            state.statusNote ?: "Waiting for host…",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    Text(
                        "Listeners (${state.listeners.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.listeners.isEmpty()) {
                        Text("Only you so far", style = MaterialTheme.typography.bodySmall)
                    } else {
                        state.listeners.forEach { listener ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (listener.platform.equals("Android", ignoreCase = true)) {
                                        Icons.Default.PhoneAndroid
                                    } else {
                                        Icons.Default.Computer
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    listener.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    listener.platform,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        "On your host PC, open the Listening Party panel and tap Host Listening Party, then scan Wi-Fi or enter its address and 6-digit PIN.",
                        style = MaterialTheme.typography.bodySmall
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = onScan, enabled = !scanning) {
                            Icon(Icons.Default.WifiFind, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (scanning) "Scanning…" else "Scan Wi-Fi")
                        }
                        if (scanning) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        }
                    }

                    if (discovered.isNotEmpty()) {
                        discovered.forEach { party ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(
                                        1.dp,
                                        if (address == party.address) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable { address = party.address }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Computer, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(party.hostName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                    val detail = buildString {
                                        append(party.address)
                                        append(" · ${party.listeners} listening")
                                        if (party.nowPlaying.isNotBlank()) append(" · ${party.nowPlaying}")
                                    }
                                    Text(
                                        detail,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it.trim() },
                        label = { Text("Host PC Address (IP:port)") },
                        placeholder = { Text("192.168.1.42:54321") },
                        singleLine = true,
                        colors = glassTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { pin = it.filter { ch -> ch.isDigit() }.take(6) },
                        label = { Text("6-digit PIN") },
                        placeholder = { Text("123456") },
                        singleLine = true,
                        colors = glassTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = deviceName,
                        onValueChange = { deviceName = it.take(40) },
                        label = { Text("Your name") },
                        singleLine = true,
                        colors = glassTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    state.error?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            if (state.connected || state.connecting) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onResync) {
                        Icon(Icons.Default.Refresh, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Resync")
                    }
                    TextButton(onClick = onLeave) { Text("Leave") }
                }
            } else {
                TextButton(
                    enabled = address.contains(':') && pin.length == 6,
                    onClick = { onJoin(address, pin, deviceName) }
                ) { Text("Join") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
