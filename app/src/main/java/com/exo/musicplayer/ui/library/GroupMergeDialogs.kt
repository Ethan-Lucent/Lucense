package com.exo.musicplayer.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.data.library.GroupKeys
import com.exo.musicplayer.ui.GroupMergePlan

/** Review and merge two or more user-selected album or artist cards into one. */
@Composable
fun PickedMergeDialog(
    plan: GroupMergePlan,
    onMerge: (GroupMergePlan) -> Unit,
    onDismiss: () -> Unit
) {
    val albums = plan.isAlbum
    val plural = if (albums) "albums" else "artists"
    var name by remember(plan) { mutableStateOf(plan.name) }
    var artist by remember(plan) { mutableStateOf(plan.artist) }
    val songCount = plan.groups.sumOf { it.tracks.size }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Merge ${plan.groups.size} $plural") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Pick the name to keep, or type your own. ${count(songCount, "song")} will be updated.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyColumn(Modifier.heightIn(max = 220.dp)) {
                    items(plan.groups, key = { it.key }) { group ->
                        val chosen = GroupKeys.caseKey(group.name) == GroupKeys.caseKey(name) &&
                            (!albums || GroupKeys.caseKey(group.artist) == GroupKeys.caseKey(artist))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (chosen) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                )
                                .clickable {
                                    name = group.name
                                    if (albums) artist = group.artist
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = chosen,
                                onClick = {
                                    name = group.name
                                    if (albums) artist = group.artist
                                }
                            )
                            Spacer(Modifier.width(4.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    group.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    (if (albums) "${group.artist.ifEmpty { "Unknown artist" }} · " else "") +
                                        count(group.tracks.size, "song"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(if (albums) "Album name" else "Artist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (albums) {
                    OutlinedTextField(
                        value = artist,
                        onValueChange = { artist = it },
                        label = { Text("Album artist") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onMerge(plan.copy(name = name.trim(), artist = artist.trim())) },
                enabled = name.isNotBlank()
            ) { Text("Merge") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/** Review and merge duplicate album or artist spellings detected automatically. */
@Composable
fun DuplicateMergesDialog(
    isAlbum: Boolean,
    plans: List<GroupMergePlan>,
    onMerge: (List<GroupMergePlan>) -> Unit,
    onDismiss: () -> Unit
) {
    val plural = if (isAlbum) "albums" else "artists"
    val singular = if (isAlbum) "album" else "artist"
    var excluded by remember(plans) { mutableStateOf(setOf<Int>()) }
    val chosen = plans.filterIndexed { idx, _ -> idx !in excluded }
    val songs = chosen.sumOf { p -> p.groups.sumOf { it.tracks.size } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Merge duplicate $plural") },
        text = {
            if (plans.isEmpty()) {
                Text(
                    if (isAlbum) {
                        "No two albums look like the same one: the same name give or take case, accents, " +
                            "punctuation or a \"Deluxe\" or \"- Single\", with an artist in common. " +
                            "To merge others, long-press them and tap Merge."
                    } else {
                        "No two artists look like the same one: the same name give or take case, accents " +
                            "and punctuation. To merge ones spelled differently, long-press them and tap Merge."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Each set is one $singular spelled more than one way. The spelling with the most " +
                            "songs is kept. Untick a set to leave it alone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyColumn(Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(plans) { index, plan ->
                            val included = index !in excluded
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        excluded = if (included) excluded + index else excluded - index
                                    }
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(
                                            checked = included,
                                            onCheckedChange = {
                                                excluded = if (it) excluded - index else excluded + index
                                            }
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                "Keep “${plan.name}”",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (isAlbum && plan.artist.isNotBlank()) {
                                                Text(
                                                    plan.artist,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    plan.groups.forEach { group ->
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(start = 12.dp, top = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                group.name + if (isAlbum) " — ${group.artist.ifEmpty { "Unknown artist" }}" else "",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                count(group.tracks.size, "song"),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        "${count(songs, "song")} will be updated",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            if (plans.isEmpty()) {
                TextButton(onClick = onDismiss) { Text("Close") }
            } else {
                TextButton(
                    onClick = { onMerge(chosen) },
                    enabled = chosen.isNotEmpty()
                ) { Text("Merge ${count(chosen.size, "set")}") }
            }
        },
        dismissButton = if (plans.isEmpty()) null else {
            { TextButton(onClick = onDismiss) { Text("Cancel") } }
        }
    )
}

private fun count(n: Int, word: String) = "$n $word${if (n == 1) "" else "s"}"
