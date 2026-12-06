package com.exo.musicplayer.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.data.sync.PartyAction
import com.exo.musicplayer.data.sync.PartyListener
import com.exo.musicplayer.desktop.data.DesktopController
import com.exo.musicplayer.util.asDuration
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.InetAddress

@Composable
internal fun PartyPanel(controller: DesktopController) {
    val guest by controller.partyClient.state.collectAsState()

    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when {
            controller.partyHosting -> HostingPartyContent(controller)
            guest.connected || guest.connecting -> GuestPartyContent(controller, guest)
            else -> IdlePartyContent(controller, guest.error, guest.statusNote)
        }
    }
}

@Composable
private fun HostingPartyContent(controller: DesktopController) {
    val status by controller.engine.collectNowPlaying()
    PartyBadge("HOSTING PARTY")

    Hint("Other PCs and Android phones on your Wi-Fi can join with the address and PIN below.")

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Palette.Raised.copy(alpha = 0.7f))
            .border(1.dp, Palette.Line, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Address", style = MaterialTheme.typography.labelSmall, color = Palette.TextDim)
                Text(
                    controller.lanSyncAddress.ifBlank { "Starting…" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = Palette.Text
                )
            }
            if (controller.lanSyncAddress.isNotBlank()) {
                IconButton(onClick = { copyToClipboard(controller.lanSyncAddress) }) {
                    Icon(Icons.Default.ContentCopy, "Copy address", Modifier.size(16.dp), tint = Palette.TextDim)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("6-digit PIN", style = MaterialTheme.typography.labelSmall, color = Palette.TextDim)
                Text(
                    controller.lanSyncPin.ifBlank { "------" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Palette.Accent
                )
            }
            if (controller.lanSyncPin.isNotBlank()) {
                IconButton(onClick = { copyToClipboard(controller.lanSyncPin) }) {
                    Icon(Icons.Default.ContentCopy, "Copy PIN", Modifier.size(16.dp), tint = Palette.TextDim)
                }
            }
        }
    }

    status.track?.let { current ->
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Palette.Hover.copy(alpha = 0.55f))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                if (status.playing) "BROADCASTING NOW" else "PAUSED",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.Accent,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                current.title,
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                current.displayArtist,
                style = MaterialTheme.typography.bodySmall,
                color = Palette.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "Allow guests to control playback",
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Text
            )
            Text(
                "Guests can play, pause, skip, and seek",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextDim
            )
        }
        Switch(
            checked = controller.partyAllowGuestControl,
            onCheckedChange = { controller.setPartyGuestControl(it) },
            colors = SwitchDefaults.colors(checkedThumbColor = Palette.OnAccent, checkedTrackColor = Palette.Accent)
        )
    }

    ListenersList(controller.partyHostListeners, emptyMessage = "Waiting for PCs or phones on local Wi-Fi…")

    GhostButton("Stop Hosting") { controller.stopPartyHosting() }
}

@Composable
private fun GuestPartyContent(
    controller: DesktopController,
    guest: com.exo.musicplayer.desktop.system.DesktopPartyState
) {
    PartyBadge("LISTENING PARTY")

    Text(
        "Host: ${guest.hostName.ifBlank { guest.hostAddress }}",
        style = MaterialTheme.typography.bodySmall,
        color = Palette.TextDim
    )

    val track = guest.track
    if (track != null) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Palette.Raised.copy(alpha = 0.7f))
                .border(1.dp, Palette.Line, RoundedCornerShape(10.dp))
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).background(Palette.Hover),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Headphones, null, Modifier.size(22.dp), tint = Palette.TextFaint)
                guest.cover?.let { bmp ->
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = Palette.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    track.artist.ifBlank { "Unknown artist" },
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                guest.statusNote?.let { note ->
                    Text(
                        note,
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.Accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        val duration = guest.durationMs.coerceAtLeast(track.durationMs)
        val progress = if (duration > 0L) (guest.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
        Column(Modifier.fillMaxWidth()) {
            LineSlider(
                value = progress,
                enabled = guest.allowGuestControl && duration > 0L,
                onSet = { fraction ->
                    if (guest.allowGuestControl && duration > 0L) {
                        controller.partyClient.sendCommand(PartyAction.SEEK, (duration * fraction).toLong())
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(guest.positionMs.asDuration(), style = MaterialTheme.typography.labelSmall, color = Palette.TextDim)
                Text(duration.asDuration(), style = MaterialTheme.typography.labelSmall, color = Palette.TextDim)
            }
        }

        if (guest.allowGuestControl) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { controller.partyClient.sendCommand(PartyAction.PREVIOUS) }) {
                    Icon(Icons.Default.SkipPrevious, "Previous", tint = Palette.Text)
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Palette.Accent)
                        .clickable { controller.partyClient.sendCommand(PartyAction.TOGGLE_PLAY) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (guest.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        if (guest.playing) "Pause" else "Play",
                        tint = Palette.OnAccent
                    )
                }
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = { controller.partyClient.sendCommand(PartyAction.NEXT) }) {
                    Icon(Icons.Default.SkipNext, "Next", tint = Palette.Text)
                }
            }
        } else {
            Hint("Host controls playback")
        }
    } else {
        Hint(guest.statusNote ?: "Connecting…")
    }

    ListenersList(guest.listeners, emptyMessage = "Only you so far")

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GhostButton("Resync", icon = Icons.Default.Refresh) { controller.partyClient.resyncNow() }
        GhostButton("Leave") { controller.leaveListeningParty() }
    }
}

@Composable
private fun IdlePartyContent(
    controller: DesktopController,
    error: String?,
    statusNote: String?
) {
    Text("Host a party", style = MaterialTheme.typography.titleSmall, color = Palette.Text)
    Hint("Stream your playback over local Wi-Fi so multiple PCs and Android phones listen in sync.")
    AccentButton("Host Listening Party", icon = Icons.Default.Groups) {
        controller.startPartyHosting()
    }

    HorizontalDivider(color = Palette.Line)

    Text("Join a party", style = MaterialTheme.typography.titleSmall, color = Palette.Text)

    var addr by remember { mutableStateOf(controller.lastPartyAddress) }
    var pin by remember { mutableStateOf("") }
    val defaultName = remember {
        runCatching { InetAddress.getLocalHost().hostName }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "Lucense Desktop"
    }
    var displayName by remember { mutableStateOf(defaultName) }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GhostButton(
            label = if (controller.partyScanning) "Scanning…" else "Scan Wi-Fi",
            enabled = !controller.partyScanning,
            icon = Icons.Default.WifiFind
        ) {
            controller.scanListeningParties()
        }
        if (controller.partyScanning) {
            CircularProgressIndicator(Modifier.size(16.dp), color = Palette.Accent, strokeWidth = 2.dp)
        }
    }

    if (controller.partyDiscovered.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            controller.partyDiscovered.forEach { party ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Palette.Hover.copy(alpha = 0.6f))
                        .border(
                            1.dp,
                            if (addr == party.address) Palette.Accent else Palette.Line,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable { addr = party.address }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Computer, null, Modifier.size(16.dp), tint = Palette.Accent)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            party.hostName,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = Palette.Text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val detail = buildString {
                            append(party.address)
                            append(" · ${party.listeners} listening")
                            if (party.nowPlaying.isNotBlank()) append(" · ${party.nowPlaying}")
                        }
                        Text(
                            detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = Palette.TextDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    TextInput(
        value = addr,
        onValueChange = { addr = it.trim() },
        placeholder = "Host PC (IP:port, e.g. 192.168.1.42:54321)",
        modifier = Modifier.fillMaxWidth()
    )
    TextInput(
        value = pin,
        onValueChange = { pin = it.filter { ch -> ch.isDigit() }.take(6) },
        placeholder = "6-digit PIN",
        modifier = Modifier.fillMaxWidth()
    )
    TextInput(
        value = displayName,
        onValueChange = { displayName = it.take(40) },
        placeholder = "Your name",
        modifier = Modifier.fillMaxWidth()
    )

    if (!error.isNullOrBlank()) {
        Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    } else if (!statusNote.isNullOrBlank()) {
        Hint(statusNote)
    }

    AccentButton(
        label = "Join Party",
        enabled = addr.contains(':') && pin.length == 6
    ) {
        controller.joinListeningParty(addr, pin, displayName)
    }
}

@Composable
private fun PartyBadge(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = Palette.Accent
    )
}

@Composable
private fun ListenersList(listeners: List<PartyListener>, emptyMessage: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "Listeners (${listeners.size})",
            style = MaterialTheme.typography.labelMedium,
            color = Palette.TextDim
        )
        if (listeners.isEmpty()) {
            Hint(emptyMessage)
        } else {
            listeners.forEach { listener ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Palette.Hover.copy(alpha = 0.45f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isPhone = listener.platform.equals("Android", ignoreCase = true)
                    Icon(
                        if (isPhone) Icons.Default.PhoneAndroid else Icons.Default.Computer,
                        null,
                        Modifier.size(15.dp),
                        tint = Palette.TextDim
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        listener.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = Palette.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        listener.platform,
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.TextFaint
                    )
                }
            }
        }
    }
}

/**
 * Compact corner card shown while connected to a Listening Party as a guest
 * and the Listening Party side panel is closed.
 */
@Composable
fun PartyFloatingCard(controller: DesktopController, modifier: Modifier = Modifier) {
    val guest by controller.partyClient.state.collectAsState()
    if (!guest.connected || controller.sidePanel == SidePanelKind.PARTY) return

    val shape = RoundedCornerShape(if (Glass.on) 20.dp else 12.dp)
    Box(
        modifier
            .width(340.dp)
            .shadow(if (Glass.on) 22.dp else 10.dp, shape)
            .clip(shape)
            .background(if (Glass.on) Palette.Raised.copy(alpha = 0.86f) else Palette.Raised)
            .border(1.dp, if (Glass.on) glassEdge(1.2f) else SolidColor(Palette.AccentSoft), shape)
            .clickable { controller.togglePanel(SidePanelKind.PARTY) }
    ) {
        Row(
            Modifier.padding(start = 10.dp, top = 10.dp, bottom = 10.dp, end = 30.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(7.dp)).background(Palette.Hover),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Groups, null, Modifier.size(20.dp), tint = Palette.TextFaint)
                guest.cover?.let { bmp ->
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "PARTY · ${guest.hostName}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Palette.Accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    guest.track?.title ?: "Waiting for track…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    guest.statusNote ?: "${guest.listeners.size} listening",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (guest.allowGuestControl) {
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Palette.Button)
                        .clickable { controller.partyClient.sendCommand(PartyAction.TOGGLE_PLAY) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (guest.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        if (guest.playing) "Pause" else "Play",
                        Modifier.size(17.dp),
                        tint = Palette.OnButton
                    )
                }
            }
        }

        val closeInteraction = remember { MutableInteractionSource() }
        val closeHovered by closeInteraction.collectIsHoveredAsState()
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(if (closeHovered) Palette.Line else Color.Transparent)
                .hoverable(closeInteraction)
                .clickable { controller.leaveListeningParty() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Close, "Leave party", Modifier.size(13.dp), tint = if (closeHovered) Palette.Text else Palette.TextDim)
        }
    }
}

private fun copyToClipboard(text: String) {
    runCatching {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
    }
}
