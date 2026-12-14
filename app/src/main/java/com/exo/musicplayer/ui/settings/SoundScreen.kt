package com.exo.musicplayer.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.exo.musicplayer.compat.AudioDeviceConnectAction
import com.exo.musicplayer.compat.AudioDeviceDisconnectAction
import com.exo.musicplayer.playback.InterruptionBehavior
import com.exo.musicplayer.playback.InterruptionState
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefGroupedSection
import com.exo.musicplayer.ui.theme.RefIconCircle
import com.exo.musicplayer.ui.theme.RefPillChip

@Composable
fun SoundScreen(
    interruption: InterruptionState,
    onInterruption: (InterruptionBehavior) -> Unit,
    onPlayDuringCalls: (Boolean) -> Unit,
    onDeviceConnect: (AudioDeviceConnectAction) -> Unit = {},
    onDeviceDisconnect: (AudioDeviceDisconnectAction) -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalUiTokens.current
    Column(
        modifier
            .fillMaxSize()
            .background(tokens.canvas)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RefIconCircle(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                onClick = onBack,
                size = 36.dp
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Sound",
                color = tokens.textPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp
            )
        }

        RefGroupedSection(label = "When other audio plays") {
            Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InterruptionBehavior.entries.forEach { behavior ->
                        RefPillChip(
                            label = behavior.label,
                            selected = interruption.behavior == behavior,
                            onClick = { onInterruption(behavior) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(interruption.behavior.description, fontSize = 13.sp, color = tokens.textTertiary)
            }
        }

        Spacer(Modifier.height(18.dp))
        RefGroupedSection(label = "Calls") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPlayDuringCalls(!interruption.playDuringCalls) }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Play during calls", fontSize = 15.5.sp, fontWeight = FontWeight.Medium, color = tokens.textPrimary)
                    Text(
                        "Allows resuming quietly while already in a call.",
                        fontSize = 13.sp,
                        color = tokens.textTertiary
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = interruption.playDuringCalls, onCheckedChange = onPlayDuringCalls)
            }
        }

        Spacer(Modifier.height(18.dp))
        RefGroupedSection(label = "When a device connects") {
            Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioDeviceConnectAction.entries.forEach { action ->
                        RefPillChip(
                            label = action.label,
                            selected = interruption.deviceConnect == action,
                            onClick = { onDeviceConnect(action) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(interruption.deviceConnect.description, fontSize = 13.sp, color = tokens.textTertiary)
            }
        }

        Spacer(Modifier.height(18.dp))
        RefGroupedSection(label = "When a device disconnects") {
            Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioDeviceDisconnectAction.entries.forEach { action ->
                        RefPillChip(
                            label = action.label,
                            selected = interruption.deviceDisconnect == action,
                            onClick = { onDeviceDisconnect(action) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(interruption.deviceDisconnect.description, fontSize = 13.sp, color = tokens.textTertiary)
            }
        }

        Spacer(Modifier.height(28.dp))
    }
}
