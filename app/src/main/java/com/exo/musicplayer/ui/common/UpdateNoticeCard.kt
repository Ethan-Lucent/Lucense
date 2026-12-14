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
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.exo.musicplayer.BuildConfig
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefPrimaryButton

@Composable
fun UpdateNoticeCard(
    version: String?,
    onGetIt: () -> Unit,
    onLater: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalUiTokens.current
    AnimatedVisibility(
        visible = version != null,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier
    ) {
        if (version == null) return@AnimatedVisibility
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
            Text(
                text = "Lucense $version is available",
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Installed: ${BuildConfig.VERSION_NAME}",
                fontSize = 12.5.sp,
                color = tokens.textTertiary
            )
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RefPrimaryButton(
                    label = "Get update",
                    icon = Icons.Rounded.SystemUpdate,
                    onClick = onGetIt,
                    height = 36.dp
                )
                TextButton(onClick = onLater) { Text("Later", color = tokens.textSecondary) }
                TextButton(onClick = onSkip) { Text("Skip", color = tokens.textTertiary) }
            }
        }
    }
}
