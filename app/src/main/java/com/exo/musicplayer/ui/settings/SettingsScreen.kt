package com.exo.musicplayer.ui.settings

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.BuildConfig
import com.exo.musicplayer.compat.AndroidOem
import com.exo.musicplayer.compat.HealthStatus
import com.exo.musicplayer.compat.SystemDiagnosticsReport
import com.exo.musicplayer.data.NameSearch
import com.exo.musicplayer.data.ProviderNotes
import com.exo.musicplayer.data.download.DownloadProxy
import com.exo.musicplayer.data.ingest.WatchedFolder
import com.exo.musicplayer.data.lyrics.LyricsTerm
import com.exo.musicplayer.ui.UpdateState
import com.exo.musicplayer.ui.theme.FrostedFieldBox
import com.exo.musicplayer.ui.theme.glassTextFieldColors
import com.exo.musicplayer.ui.theme.liquidGlassSurface
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The Settings page's tabs, matching desktop's grouping for mobile-applicable sections. */
enum class SettingsTab(val label: String) {
    LIBRARY("Library"),
    PLAYBACK("Playback"),
    APPEARANCE("Appearance"),
    DOWNLOADS("Downloads"),
    ABOUT("About")
}

/** Whether a tuning setting is shown: when advanced options are on, or when it is already changed. */
internal fun advancedRowShown(advanced: Boolean, nonDefault: Boolean): Boolean = advanced || nonDefault

/** The values the settings page shows. */
class SettingsValues(
    val crossfadeSeconds: Int,
    val levelling: Boolean,
    val sleepFade: Boolean,
    val lyricsTerm: LyricsTerm,
    val lyricsPattern: String,
    val coverProvider: String,
    val coverProviders: List<String>,
    val lyricsProviders: List<String> = emptyList(),
    val lyricsProvidersOff: Set<String> = emptySet(),
    val musixmatchToken: String = "",
    val coverProvidersOff: Set<String> = emptySet(),
    val downloadProxy: String,
    val update: UpdateState,
    val youtubeSignedIn: Boolean = false,
    /** Whether Android lets Lucense run in the background, off battery saving. */
    val backgroundAllowed: Boolean = true,
    val oem: AndroidOem = AndroidOem.GENERIC,
    val diagnostics: SystemDiagnosticsReport? = null,
    val watchedFolders: List<WatchedFolder> = emptyList(),
    val watchedScanBusy: Boolean = false,
    val hasAudioPermission: Boolean = false,
    val autoScanDownloads: Boolean = true,
    /** Shows extra tuning options across Settings and Appearance. */
    val advancedMode: Boolean = false,
    /** Shows the slim update card on the main screen when a newer version is available. */
    val updateNotice: Boolean = true
) {
    val lyricsOrCoversChanged: Boolean
        get() = lyricsTerm != LyricsTerm.ARTIST_TITLE ||
            lyricsProvidersOff.isNotEmpty() ||
            musixmatchToken.isNotBlank() ||
            coverProvidersOff.isNotEmpty() ||
            coverProvider.isNotBlank()

    val proxyChanged: Boolean
        get() = downloadProxy.isNotBlank()
}

/** What the settings page can change. */
class SettingsActions(
    val onBack: () -> Unit,
    val onAppearance: () -> Unit,
    val onSound: () -> Unit,
    val onOpenDownloads: () -> Unit = {},
    val onContact: () -> Unit,
    /** Opens Riff's page, credited for the features adapted from it. */
    val onRiff: () -> Unit,
    /** Opens Lucent Audio's GitHub page, credited for its MIT-licensed colour themes. */
    val onLucentAudio: () -> Unit = {},
    val onCrossfade: (Int) -> Unit,
    val onLevelling: (Boolean) -> Unit,
    val onSleepFade: (Boolean) -> Unit,
    val onLyricsTerm: (LyricsTerm) -> Unit,
    val onLyricsPattern: (String) -> Unit,
    val onCoverProvider: (String) -> Unit,
    val onLyricsProviderOn: (String, Boolean) -> Unit = { _, _ -> },
    val onMusixmatchToken: (String) -> Unit = {},
    val onCoverProviderOn: (String, Boolean) -> Unit = { _, _ -> },
    val onDownloadProxy: (String) -> Unit,
    val onBackUp: () -> Unit,
    val onRestore: () -> Unit,
    val onSyncWithPc: () -> Unit = {},
    val onOpenListeningParty: () -> Unit = {},
    val onAddWatchedFolder: () -> Unit = {},
    val onRemoveWatchedFolder: (String) -> Unit = {},
    val onScanWatchedFolders: () -> Unit = {},
    val onRequestAudioPermission: () -> Unit = {},
    val onScanDownloads: () -> Unit = {},
    val onScanAllAudio: () -> Unit = {},
    val onAutoScanDownloads: (Boolean) -> Unit = {},
    val onCheckUpdate: () -> Unit,
    val onOpenUpdate: (String) -> Unit,
    val onUpdateNotice: (Boolean) -> Unit = {},
    val onAdvancedMode: (Boolean) -> Unit = {},
    val onShareLogs: () -> Unit = {},
    val onYouTubeSignIn: () -> Unit = {},
    val onYouTubeCookieFile: () -> Unit = {},
    val onYouTubeSignOut: () -> Unit = {},
    val onAllowBackground: () -> Unit = {},
    val onOpenOemBattery: () -> Unit = {},
    val onRefreshDiagnostics: () -> Unit = {},
    val onCopyDiagnostics: () -> Unit = {}
)

private data class SettingIndexEntry(
    val label: String,
    val hint: String,
    val tab: SettingsTab,
    val advanced: Boolean = false,
    val inUse: ((SettingsValues) -> Boolean)? = null
)

private val ANDROID_SETTINGS_INDEX: List<SettingIndexEntry> = listOf(
    SettingIndexEntry("Downloads folder & storage", "downloads folder storage permission scan device music", SettingsTab.LIBRARY),
    SettingIndexEntry("Watched folders", "auto import saf folder scan new music", SettingsTab.LIBRARY),
    SettingIndexEntry("Lyrics search", "which words are used to look up lyrics", SettingsTab.LIBRARY, true) { it.lyricsOrCoversChanged },
    SettingIndexEntry("Lyrics services", "which sites are asked for lyrics lrclib kugou netease genius qq music musixmatch", SettingsTab.LIBRARY, true) { it.lyricsOrCoversChanged },
    SettingIndexEntry("Musixmatch user token", "musixmatch token lyrics auth", SettingsTab.LIBRARY, true) { it.musixmatchToken.isNotBlank() },
    SettingIndexEntry("Cover art services", "where covers come from", SettingsTab.LIBRARY, true) { it.lyricsOrCoversChanged },
    SettingIndexEntry("Sound", "calls, interruptions, bluetooth usb headphones connect disconnect", SettingsTab.PLAYBACK),
    SettingIndexEntry("Crossfade", "overlap one song into the next", SettingsTab.PLAYBACK),
    SettingIndexEntry("Even out volumes", "same loudness for every song, normalise, levelling, replaygain", SettingsTab.PLAYBACK),
    SettingIndexEntry("Fade out the sleep timer", "gentle ending", SettingsTab.PLAYBACK),
    SettingIndexEntry("Keep playing with the screen off", "background battery saving oem", SettingsTab.PLAYBACK),
    SettingIndexEntry("Appearance", "theme, colour scheme, backgrounds, wallpaper, lyric colours", SettingsTab.APPEARANCE),
    SettingIndexEntry("Show advanced options", "expert extra controls", SettingsTab.APPEARANCE),
    SettingIndexEntry("Download options", "format, quality, embed cover art, SponsorBlock, playlist", SettingsTab.DOWNLOADS),
    SettingIndexEntry("YouTube account", "sign in, cookies, confirm you're not a bot", SettingsTab.DOWNLOADS),
    SettingIndexEntry("Proxy for downloads", "socks, http, vpn proxy", SettingsTab.DOWNLOADS, true) { it.proxyChanged },
    SettingIndexEntry("Updates", "check for a new version", SettingsTab.ABOUT),
    SettingIndexEntry("Tell me when an update is available", "update notice, banner, notification", SettingsTab.ABOUT),
    SettingIndexEntry("Backups & LAN Sync", "back up favourites, ratings, plays and playlists, restore, sync with pc wifi", SettingsTab.ABOUT),
    SettingIndexEntry("Listening Party", "listen together host join pc wifi multi device", SettingsTab.ABOUT),
    SettingIndexEntry("System health", "diagnostics audio hardware compatibility permissions", SettingsTab.ABOUT),
    SettingIndexEntry("Logs", "log files for bug reports", SettingsTab.ABOUT, true),
    SettingIndexEntry("Contact me", "telegram, bugs, requests", SettingsTab.ABOUT),
    SettingIndexEntry("Thanks to Riff", "credits, open source", SettingsTab.ABOUT),
    SettingIndexEntry("Thanks to Lucent Audio", "credits, themes, open source", SettingsTab.ABOUT)
)

@Composable
fun SettingsScreen(values: SettingsValues, actions: SettingsActions, modifier: Modifier = Modifier) {
    var tab by rememberSaveable { mutableStateOf(SettingsTab.LIBRARY) }
    var query by rememberSaveable { mutableStateOf("") }
    var pendingAdvanced by remember { mutableStateOf<SettingIndexEntry?>(null) }
    val tabStates = rememberSaveableStateHolder()

    Column(modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 20.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = actions.onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(text = "Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        }

        FrostedFieldBox(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = MaterialTheme.shapes.large
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    pendingAdvanced = null
                },
                placeholder = { Text("Search settings") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = ""; pendingAdvanced = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                colors = glassTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        }

        pendingAdvanced?.let { entry ->
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Turn on Show advanced options in Appearance to see this.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            actions.onAdvancedMode(true)
                            tab = entry.tab
                            query = ""
                            pendingAdvanced = null
                        }
                    ) { Text("Turn on") }
                }
            }
        }
        if (query.isNotBlank()) {
            val found = remember(query) {
                ANDROID_SETTINGS_INDEX
                    .filter { NameSearch.matches(query, it.label, it.hint, it.tab.label) }
                    .sortedBy { if (NameSearch.matches(query, it.label)) 0 else 1 }
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (found.isEmpty()) {
                    Text(
                        "No setting matches that. Try another word.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                    )
                }
                found.forEach { entry ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                if (entry.advanced && !values.advancedMode && entry.inUse?.invoke(values) != true) {
                                    pendingAdvanced = entry
                                } else {
                                    tab = entry.tab
                                    query = ""
                                    pendingAdvanced = null
                                }
                            }
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(entry.label, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    entry.hint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                if (entry.advanced) "${entry.tab.label} · Advanced" else entry.tab.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
            return@Column
        }

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SettingsTab.entries.forEach { entry ->
                FilterChip(
                    selected = tab == entry,
                    onClick = { tab = entry },
                    label = { Text(entry.label) }
                )
            }
        }
        HorizontalDivider()

        Crossfade(targetState = tab, modifier = Modifier.weight(1f), label = "settings_tab") { shown ->
            tabStates.SaveableStateProvider(shown.name) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    when (shown) {
                        SettingsTab.LIBRARY -> LibrarySettingsTab(values, actions)
                        SettingsTab.PLAYBACK -> PlaybackSettingsTab(values, actions)
                        SettingsTab.APPEARANCE -> AppearanceSettingsTab(values, actions)
                        SettingsTab.DOWNLOADS -> DownloadsSettingsTab(values, actions)
                        SettingsTab.ABOUT -> AboutSettingsTab(values, actions)
                    }
                    Spacer(Modifier.height(28.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibrarySettingsTab(values: SettingsValues, actions: SettingsActions) {
    Section("Downloads folder & device music")
    Setting(
        "Access audio in Downloads",
        if (values.hasAudioPermission) {
            "Storage permission granted. Lucense can scan your Downloads folder and device music library."
        } else {
            "Android requires storage permission for apps to read audio saved in your Downloads folder."
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!values.hasAudioPermission) {
                Button(onClick = actions.onRequestAudioPermission) {
                    Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Allow storage access")
                }
            } else {
                Button(onClick = actions.onScanDownloads) {
                    Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Scan Downloads")
                }
                OutlinedButton(onClick = actions.onScanAllAudio) {
                    Text("Scan all music")
                }
            }
        }
    }
    SwitchSetting(
        title = "Auto-scan Downloads on startup",
        note = "Automatically import newly downloaded songs from your Downloads folder when permission is granted.",
        checked = values.autoScanDownloads,
        onChange = actions.onAutoScanDownloads
    )

    Section("Watched folders")
    Setting(
        "Auto-import new music from other folders",
        "Pick any other folder via Android's folder picker. (Android blocks picking the root Downloads folder here — use Downloads access above instead.)"
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = actions.onAddWatchedFolder) {
                Icon(Icons.Default.FolderOpen, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add folder…")
            }
            if (values.watchedFolders.isNotEmpty()) {
                OutlinedButton(
                    onClick = actions.onScanWatchedFolders,
                    enabled = !values.watchedScanBusy
                ) {
                    Text(if (values.watchedScanBusy) "Scanning…" else "Scan now")
                }
            }
        }
        if (values.watchedFolders.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                values.watchedFolders.forEach { folder ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            folder.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { actions.onRemoveWatchedFolder(folder.uri) }) {
                            Icon(Icons.Default.Close, contentDescription = "Remove folder", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    val showLyricsAndCovers = advancedRowShown(values.advancedMode, values.lyricsOrCoversChanged)
    if (showLyricsAndCovers) {
        Section("Lyrics and artwork")
        Setting("Lyrics search", values.lyricsTerm.note) {
            Picker(
                current = values.lyricsTerm.label,
                options = LyricsTerm.entries.map { it.label to { actions.onLyricsTerm(it) } }
            )
            if (values.lyricsTerm == LyricsTerm.CUSTOM) {
                Spacer(Modifier.height(8.dp))
                var pattern by remember(values.lyricsPattern) { mutableStateOf(values.lyricsPattern) }
                val bringIntoView = remember { BringIntoViewRequester() }
                val scope = rememberCoroutineScope()
                FrostedFieldBox(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(bringIntoView),
                    shape = MaterialTheme.shapes.medium
                ) {
                    OutlinedTextField(
                        value = pattern,
                        onValueChange = { pattern = it; actions.onLyricsPattern(it) },
                        label = { Text("Pattern") },
                        supportingText = { Text("{artist}  {title}  {album}  {file}") },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        colors = glassTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { state ->
                                if (state.isFocused) {
                                    scope.launch {
                                        delay(220)
                                        bringIntoView.bringIntoView()
                                    }
                                }
                            }
                    )
                }
            }
        }
        Setting(
            "Lyrics services",
            "Asked in this order until one has the song's words. One that's off is never asked."
        ) {}
        for (label in values.lyricsProviders) {
            SwitchSetting(label, ProviderNotes.lyrics(label), label !in values.lyricsProvidersOff) {
                actions.onLyricsProviderOn(label, it)
            }
        }
        Setting(
            "Musixmatch user token",
            "Optional. Musixmatch stays skipped until you paste your personal usertoken here " +
                "(anonymous tokens return fake gibberish)."
        ) {
            val scope = rememberCoroutineScope()
            val bringIntoView = remember { BringIntoViewRequester() }
            var token by remember(values.musixmatchToken) { mutableStateOf(values.musixmatchToken) }
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = token,
                    onValueChange = {
                        token = it
                        actions.onMusixmatchToken(it)
                    },
                    singleLine = true,
                    placeholder = { Text("Paste Musixmatch usertoken…") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(bringIntoView)
                        .onFocusChanged { state ->
                            if (state.isFocused) {
                                scope.launch {
                                    delay(150)
                                    bringIntoView.bringIntoView()
                                }
                            }
                        }
                )
                if (token.isNotBlank()) {
                    TextButton(onClick = {
                        token = ""
                        actions.onMusixmatchToken("")
                    }) { Text("Clear token") }
                }
            }
        }

        Setting(
            "Cover art services",
            "Where covers come from, in bulk, by Fix and from Identify. One that's off never gives a song " +
                "its cover; tags still come from all of them."
        ) {}
        for (label in values.coverProviders) {
            SwitchSetting(label, ProviderNotes.cover(label), label !in values.coverProvidersOff) {
                actions.onCoverProviderOn(label, it)
            }
        }
        val coversOn = values.coverProviders.filter { it !in values.coverProvidersOff }
        if (coversOn.size > 1) {
            Setting(
                "Asked first",
                "The others that are on are still tried when it has nothing."
            ) {
                Picker(
                    current = values.coverProvider.takeIf { it in coversOn }.orEmpty().ifBlank { "Any, in the usual order" },
                    options = listOf("Any, in the usual order" to { actions.onCoverProvider("") }) +
                        coversOn.map { it to { actions.onCoverProvider(it) } }
                )
            }
        }
    } else {
        Section("Lyrics and artwork")
        Setting(
            "Lyrics and cover services",
            "All lyrics and cover art services are on in their default order. Turn on Show advanced options in Appearance to pick individual services or change the lyrics search pattern."
        ) {
            OutlinedButton(onClick = { actions.onAdvancedMode(true) }) {
                Text("Show advanced options")
            }
        }
    }
}

@Composable
private fun PlaybackSettingsTab(values: SettingsValues, actions: SettingsActions) {
    LinkRow(Icons.AutoMirrored.Filled.VolumeUp, "Sound", "Calls and interruptions", actions.onSound)

    Section("Playback")
    Setting("Crossfade", "One song runs into the next. Off still means gapless - no silence between songs.") {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(0, 2, 4, 6, 8, 12).forEach { seconds ->
                FilterChip(
                    selected = values.crossfadeSeconds == seconds,
                    onClick = { actions.onCrossfade(seconds) },
                    label = { Text(if (seconds == 0) "Off" else "$seconds s") }
                )
            }
        }
    }
    SwitchSetting(
        "Even out volumes",
        "Songs measured with Level volumes in Library tools all play at the same loudness. Nothing is written to the files.",
        values.levelling,
        actions.onLevelling
    )
    SwitchSetting(
        "Fade out the sleep timer",
        "The last half minute fades down instead of stopping mid-bar.",
        values.sleepFade,
        actions.onSleepFade
    )
    Setting(
        "Keep playing with the screen off",
        if (values.backgroundAllowed) {
            if (values.oem.aggressiveBackgroundKiller) {
                "Android battery saving is off for Lucense. On ${values.oem.skinName}: ${values.oem.guidance}"
            } else {
                "Lucense may run in the background, so Android won't stop the music to save battery."
            }
        } else {
            "To save battery, Android can stop Lucense once the screen is off. ${values.oem.guidance}"
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!values.backgroundAllowed) {
                OutlinedButton(onClick = actions.onAllowBackground) { Text("Allow") }
            }
            if (values.oem.aggressiveBackgroundKiller) {
                OutlinedButton(onClick = actions.onOpenOemBattery) {
                    Text("${values.oem.label} settings")
                }
            }
        }
    }
}

@Composable
private fun AppearanceSettingsTab(values: SettingsValues, actions: SettingsActions) {
    LinkRow(
        Icons.Default.Palette,
        "Appearance",
        "Colour scheme, backgrounds, wallpaper, lyric colours",
        actions.onAppearance
    )

    Section("Options")
    SwitchSetting(
        "Show advanced options",
        "Shows lyrics and cover service switches, download proxy, custom colour editor, wallpaper dim, and logs. Anything already changed stays visible.",
        values.advancedMode,
        actions.onAdvancedMode
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadsSettingsTab(values: SettingsValues, actions: SettingsActions) {
    LinkRow(
        Icons.Default.Download,
        "Download options",
        "Format, quality, cover art, SponsorBlock, and playlist downloads",
        actions.onOpenDownloads
    )

    Section("YouTube")
    Setting(
        "YouTube account",
        if (values.youtubeSignedIn) {
            "Signed in: downloads go as your YouTube account, which gets past \"confirm you're not a bot\" " +
                "on VPN addresses YouTube refuses."
        } else {
            "Optional. If YouTube refuses downloads with \"confirm you're not a bot\", sign in and yt-dlp " +
                "downloads as your account instead of as the VPN's address. The sign-in stays on this phone. " +
                "YouTube can flag accounts that download a lot, so a spare account is safer."
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (values.youtubeSignedIn) {
                OutlinedButton(onClick = actions.onYouTubeSignOut) { Text("Sign out") }
            } else {
                Button(onClick = actions.onYouTubeSignIn) { Text("Sign in to YouTube") }
                OutlinedButton(onClick = actions.onYouTubeCookieFile) { Text("cookies.txt…") }
            }
        }
    }

    if (advancedRowShown(values.advancedMode, values.proxyChanged)) {
        Section("Network")
        Setting(
            "Proxy for downloads",
            "YouTube refuses many cheap VPN servers. If your VPN app also offers a local proxy " +
                "(v2rayNG and Hiddify use 127.0.0.1:10808), point it at a cleaner server and put " +
                "it here: only downloads go through it."
        ) {
            // Seeded once: following the saved, trimmed value would fight the typing.
            var proxy by remember { mutableStateOf(values.downloadProxy) }
            val valid = proxy.isBlank() || DownloadProxy.normalize(proxy) != null
            val bringIntoView = remember { BringIntoViewRequester() }
            val scope = rememberCoroutineScope()
            FrostedFieldBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(bringIntoView),
                shape = MaterialTheme.shapes.medium
            ) {
                OutlinedTextField(
                    value = proxy,
                    onValueChange = { proxy = it; actions.onDownloadProxy(it.trim()) },
                    label = { Text("Proxy") },
                    placeholder = { Text("socks5://127.0.0.1:10808") },
                    supportingText = {
                        Text(
                            when {
                                proxy.isBlank() -> "Empty: downloads go the way everything else does."
                                valid -> "Downloads go through ${DownloadProxy.normalize(proxy)}"
                                else -> "Not a proxy: socks5, socks4 or http, with host:port. Ignored until fixed."
                            }
                        )
                    },
                    isError = !valid,
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    colors = glassTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { state ->
                            if (state.isFocused) {
                                scope.launch {
                                    delay(220)
                                    bringIntoView.bringIntoView()
                                }
                            }
                        }
                )
            }
        }
    }
}

@Composable
private fun AboutSettingsTab(values: SettingsValues, actions: SettingsActions) {
    Section("Updates")
    Setting(
        title = when (val update = values.update) {
            is UpdateState.Available -> "Version ${update.version} is out"
            is UpdateState.UpToDate -> "This is the newest version"
            UpdateState.Checking -> "Checking…"
            UpdateState.Failed -> "Couldn't reach GitHub"
            UpdateState.Idle -> "Updates"
        },
        note = "You're on ${BuildConfig.VERSION_NAME}. New versions are published on GitHub."
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val update = values.update
            if (update is UpdateState.Available) {
                Button(onClick = { actions.onOpenUpdate(update.url) }) {
                    Icon(Icons.Default.SystemUpdate, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Get it")
                }
            }
            OutlinedButton(onClick = actions.onCheckUpdate, enabled = values.update != UpdateState.Checking) {
                Text("Check now")
            }
        }
    }
    SwitchSetting(
        "Tell me when an update is available",
        "Shows a slim banner above the player bar when a new version is published.",
        values.updateNotice,
        actions.onUpdateNotice
    )

    Section("Backups")
    Setting(
        "Favourites, ratings, plays and playlists",
        "Saved as a plain text file wherever you choose. Restoring adds back what's missing and never deletes anything."
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = actions.onBackUp) {
                Icon(Icons.Default.Backup, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Back up…")
            }
            OutlinedButton(onClick = actions.onRestore) {
                Icon(Icons.Default.Restore, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Restore…")
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = actions.onSyncWithPc) {
                Text("Sync with PC over Wi-Fi…")
            }
            OutlinedButton(onClick = actions.onOpenListeningParty) {
                Text("Listening Party…")
            }
        }
    }

    Section("System health")
    Setting(
        title = values.diagnostics?.environmentDetail?.takeIf { it.isNotBlank() } ?: "Device compatibility",
        note = values.diagnostics?.osDetail ?: "Audio hardware, permissions, and background playback health."
    ) {
        val report = values.diagnostics
        if (report != null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                report.checks.forEach { item ->
                    val dotColor = when (item.status) {
                        HealthStatus.OK -> MaterialTheme.colorScheme.primary
                        HealthStatus.WARNING -> Color(0xFFE5A93B)
                        HealthStatus.UNAVAILABLE -> MaterialTheme.colorScheme.error
                    }
                    Row(verticalAlignment = Alignment.Top) {
                        Box(
                            Modifier
                                .padding(top = 6.dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.name, style = MaterialTheme.typography.labelLarge)
                            Text(
                                item.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = actions.onRefreshDiagnostics) { Text("Refresh") }
            OutlinedButton(onClick = actions.onCopyDiagnostics) { Text("Copy report") }
        }
    }

    if (values.advancedMode) {
        Section("Diagnostics")
        LinkRow(
            Icons.Default.Description,
            "Logs",
            "Share a recent log file for bug reports",
            actions.onShareLogs
        )
    }

    Section("About")
    LinkRow(Icons.AutoMirrored.Filled.Send, "Contact me", "t.me/Eth4wn — bugs, requests, or to say it broke", actions.onContact)
    LinkRow(
        Icons.Default.Favorite,
        "Thanks to Riff",
        "Several features are adapted from Riff by rootscripts, a free desktop music player (MIT)",
        actions.onRiff
    )
    LinkRow(
        Icons.Default.Favorite,
        "Thanks to Lucent Audio",
        "Ultraviolet, Emerald, Velvet and Ivory themes and Enso, Eclipse, Hex Grid & Neon Horizon shaders are adapted from Lucent by Joshua Davidson (MIT)",
        actions.onLucentAudio
    )

    Spacer(Modifier.height(24.dp))
    Text(
        text = "Lucense ${BuildConfig.VERSION_NAME}\nmade by lucent",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(12.dp))
    HorizontalDivider(Modifier.padding(horizontal = 20.dp))
    Text(
        title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun Setting(title: String, note: String?, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .liquidGlassSurface(shape = RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        note?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun SwitchSetting(title: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .liquidGlassSurface(shape = RoundedCornerShape(14.dp))
            .clickable { onChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Picker(current: String, options: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Text(current)
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Default.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (label, pick) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            label,
                            fontWeight = if (label == current) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (label == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = { open = false; pick() }
                )
            }
        }
    }
}

@Composable
private fun LinkRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .liquidGlassSurface(shape = RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
