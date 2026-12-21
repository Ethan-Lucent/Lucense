package com.exo.musicplayer.ui.settings

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.sp
import com.exo.musicplayer.BuildConfig
import com.exo.musicplayer.compat.AndroidOem
import com.exo.musicplayer.compat.HealthStatus
import com.exo.musicplayer.compat.SystemDiagnosticsReport
import com.exo.musicplayer.data.NameSearch
import com.exo.musicplayer.data.ProviderNotes
import com.exo.musicplayer.data.download.DownloadProxy
import com.exo.musicplayer.data.ingest.WatchedFolder
import com.exo.musicplayer.data.lyrics.LyricsTerm
import com.exo.musicplayer.data.lyrics.MusixmatchLyricsProvider
import com.exo.musicplayer.data.update.AndroidAppUpdater
import com.exo.musicplayer.ui.UpdateState
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefGroupedSection
import com.exo.musicplayer.ui.theme.RefIconCircle
import com.exo.musicplayer.ui.theme.RefPillChip
import com.exo.musicplayer.ui.theme.RefPrimaryButton
import com.exo.musicplayer.ui.theme.RefSearchField
import com.exo.musicplayer.ui.theme.RefSecondaryButton
import com.exo.musicplayer.ui.theme.RefSettingDivider
import com.exo.musicplayer.ui.theme.glassTextFieldColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class SettingsTab(val label: String) {
    LIBRARY("Library"),
    PLAYBACK("Playback"),
    APPEARANCE("Appearance"),
    DOWNLOADS("Downloads"),
    ABOUT("About")
}

internal fun advancedRowShown(advanced: Boolean, nonDefault: Boolean): Boolean = advanced || nonDefault

class SettingsValues(
    val crossfadeSeconds: Int,
    val levelling: Boolean,
    val sleepFade: Boolean,
    val stemSplitterEnabled: Boolean = false,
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
    val soundCloudFallbackForYouTube: Boolean = false,
    val backgroundAllowed: Boolean = true,
    val oem: AndroidOem = AndroidOem.GENERIC,
    val diagnostics: SystemDiagnosticsReport? = null,
    val watchedFolders: List<WatchedFolder> = emptyList(),
    val watchedScanBusy: Boolean = false,
    val hasAudioPermission: Boolean = false,
    val autoScanDownloads: Boolean = true,
    val advancedMode: Boolean = false,
    val updateNotice: Boolean = true,
    val autoDownloadUpdates: Boolean = true,
    val discoverArtistSafeguard: Boolean = true,
    val hiddenDiscoverArtistsCount: Int = 0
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

class SettingsActions(
    val onBack: () -> Unit,
    val onAppearance: () -> Unit,
    val onSound: () -> Unit,
    val onOpenDownloads: () -> Unit = {},
    val onContact: () -> Unit,
    val onRiff: () -> Unit,
    val onLucentAudio: () -> Unit = {},
    val onCrossfade: (Int) -> Unit,
    val onLevelling: (Boolean) -> Unit,
    val onSleepFade: (Boolean) -> Unit,
    val onStemSplitterEnabled: (Boolean) -> Unit = {},
    val onLyricsTerm: (LyricsTerm) -> Unit,
    val onLyricsPattern: (String) -> Unit,
    val onCoverProvider: (String) -> Unit,
    val onLyricsProviderOn: (String, Boolean) -> Unit = { _, _ -> },
    val onMusixmatchToken: (String) -> Unit = {},
    val onTestMusixmatchToken: suspend (String) -> MusixmatchLyricsProvider.TokenCheckResult = {
        MusixmatchLyricsProvider(tokenProvider = { it }).verifyToken(it)
    },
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
    val onDownloadUpdate: () -> Unit = {},
    val onCancelUpdateDownload: () -> Unit = {},
    val onInstallUpdate: () -> Unit = {},
    val onUpdateNotice: (Boolean) -> Unit = {},
    val onAutoDownloadUpdates: (Boolean) -> Unit = {},
    val onDiscoverArtistSafeguard: (Boolean) -> Unit = {},
    val onClearHiddenDiscoverArtists: () -> Unit = {},
    val onAdvancedMode: (Boolean) -> Unit = {},
    val onShareLogs: () -> Unit = {},
    val onYouTubeSignIn: () -> Unit = {},
    val onYouTubeCookieFile: () -> Unit = {},
    val onYouTubeSignOut: () -> Unit = {},
    val onSoundCloudFallbackForYouTube: (Boolean) -> Unit = {},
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
    SettingIndexEntry("Discover artist safeguard", "filter mismatched ai lookalike artists new releases", SettingsTab.LIBRARY),
    SettingIndexEntry("Lyrics search", "which words are used to look up lyrics", SettingsTab.LIBRARY, true) { it.lyricsOrCoversChanged },
    SettingIndexEntry("Lyrics services", "which sites are asked for lyrics lrclib kugou netease genius qq music musixmatch", SettingsTab.LIBRARY, true) { it.lyricsOrCoversChanged },
    SettingIndexEntry("Musixmatch user token", "musixmatch token lyrics auth", SettingsTab.LIBRARY, true) { it.musixmatchToken.isNotBlank() },
    SettingIndexEntry("Cover art services", "where covers come from", SettingsTab.LIBRARY, true) { it.lyricsOrCoversChanged },
    SettingIndexEntry("Sound", "calls, interruptions, bluetooth usb headphones connect disconnect", SettingsTab.PLAYBACK),
    SettingIndexEntry("Crossfade", "overlap one song into the next", SettingsTab.PLAYBACK),
    SettingIndexEntry("Even out volumes", "same loudness for every song, normalise, levelling, replaygain", SettingsTab.PLAYBACK),
    SettingIndexEntry("Fade out the sleep timer", "gentle ending", SettingsTab.PLAYBACK),
    SettingIndexEntry("Stem Splitter (Experimental)", "vocal drums bass isolation opt in experimental", SettingsTab.PLAYBACK),
    SettingIndexEntry("Keep playing with the screen off", "background battery saving oem", SettingsTab.PLAYBACK),
    SettingIndexEntry("Appearance", "theme, colour scheme, backgrounds, wallpaper, lyric colours", SettingsTab.APPEARANCE),
    SettingIndexEntry("Show advanced options", "expert extra controls", SettingsTab.APPEARANCE),
    SettingIndexEntry("Download options", "format, quality, embed cover art, SponsorBlock, playlist", SettingsTab.DOWNLOADS),
    SettingIndexEntry("YouTube account", "sign in, cookies, confirm you're not a bot", SettingsTab.DOWNLOADS),
    SettingIndexEntry("Proxy for downloads", "socks, http, vpn proxy", SettingsTab.DOWNLOADS, true) { it.proxyChanged },
    SettingIndexEntry("Updates", "check for a new version download install apk", SettingsTab.ABOUT),
    SettingIndexEntry("Auto-download updates on Wi-Fi", "wifi auto download verify apk updates", SettingsTab.ABOUT),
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
    val tokens = LocalUiTokens.current
    var tab by rememberSaveable { mutableStateOf(SettingsTab.LIBRARY) }
    var query by rememberSaveable { mutableStateOf("") }
    var pendingAdvanced by remember { mutableStateOf<SettingIndexEntry?>(null) }
    val tabStates = rememberSaveableStateHolder()

    Column(
        modifier
            .fillMaxSize()
            .background(tokens.canvas)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RefIconCircle(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                onClick = actions.onBack,
                size = 36.dp
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Settings",
                color = tokens.textPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp
            )
        }

        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            RefSearchField(
                value = query,
                onValueChange = {
                    query = it
                    pendingAdvanced = null
                },
                placeholder = "Search settings…",
                onClear = {
                    query = ""
                    pendingAdvanced = null
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        pendingAdvanced?.let { entry ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(tokens.panel)
                    .border(0.75.dp, tokens.hairline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Enable Show advanced options in Appearance to view this.",
                    fontSize = 12.5.sp,
                    color = tokens.textSecondary,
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
                ) { Text("Turn on", color = tokens.accent) }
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
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (found.isEmpty()) {
                    Text(
                        "No matching settings found.",
                        fontSize = 14.sp,
                        color = tokens.textTertiary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                    )
                } else {
                    RefGroupedSection(label = "Matches (${found.size})") {
                        found.forEachIndexed { idx, entry ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (entry.advanced && !values.advancedMode && entry.inUse?.invoke(values) != true) {
                                            pendingAdvanced = entry
                                        } else {
                                            tab = entry.tab
                                            query = ""
                                            pendingAdvanced = null
                                        }
                                    }
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        entry.label,
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = tokens.textPrimary
                                    )
                                    Text(
                                        entry.hint,
                                        fontSize = 12.5.sp,
                                        color = tokens.textTertiary
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    if (entry.advanced) "${entry.tab.label} · Advanced" else entry.tab.label,
                                    fontSize = 11.5.sp,
                                    color = tokens.textTertiary
                                )
                            }
                            if (idx < found.lastIndex) RefSettingDivider()
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
            return@Column
        }

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SettingsTab.entries.forEach { entry ->
                RefPillChip(
                    label = entry.label,
                    selected = tab == entry,
                    onClick = { tab = entry }
                )
            }
        }
        RefSettingDivider()

        Crossfade(targetState = tab, modifier = Modifier.weight(1f), label = "settings_tab") { shown ->
            tabStates.SaveableStateProvider(shown.name) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    when (shown) {
                        SettingsTab.LIBRARY -> LibrarySettingsTab(values, actions)
                        SettingsTab.PLAYBACK -> PlaybackSettingsTab(values, actions)
                        SettingsTab.APPEARANCE -> AppearanceSettingsTab(values, actions)
                        SettingsTab.DOWNLOADS -> DownloadsSettingsTab(values, actions)
                        SettingsTab.ABOUT -> AboutSettingsTab(values, actions)
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibrarySettingsTab(values: SettingsValues, actions: SettingsActions) {
    val tokens = LocalUiTokens.current
    RefGroupedSection(label = "Downloads folder & device music") {
        GroupedSettingBlock(
            title = "Access audio in Downloads",
            note = if (values.hasAudioPermission) {
                "Storage permission granted. Scan Downloads or all device audio."
            } else {
                "Android requires audio permission to read songs saved in Downloads."
            }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!values.hasAudioPermission) {
                    RefPrimaryButton(
                        label = "Allow storage access",
                        icon = Icons.Rounded.Download,
                        onClick = actions.onRequestAudioPermission,
                        height = 38.dp
                    )
                } else {
                    RefPrimaryButton(
                        label = "Scan Downloads",
                        icon = Icons.Rounded.Download,
                        onClick = actions.onScanDownloads,
                        height = 38.dp
                    )
                    RefSecondaryButton(
                        label = "Scan all music",
                        onClick = actions.onScanAllAudio,
                        height = 38.dp
                    )
                }
            }
        }
        RefSettingDivider()
        GroupedSwitchRow(
            title = "Auto-scan Downloads on startup",
            note = "Automatically imports newly downloaded files on launch",
            checked = values.autoScanDownloads,
            onChange = actions.onAutoScanDownloads
        )
    }

    RefGroupedSection(label = "Watched folders") {
        GroupedSettingBlock(
            title = "Auto-import custom folders",
            note = "Pick any folder outside the root Downloads folder."
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RefPrimaryButton(
                    label = "Add folder",
                    icon = Icons.Rounded.FolderOpen,
                    onClick = actions.onAddWatchedFolder,
                    height = 38.dp
                )
                if (values.watchedFolders.isNotEmpty()) {
                    RefSecondaryButton(
                        label = if (values.watchedScanBusy) "Scanning…" else "Scan now",
                        enabled = !values.watchedScanBusy,
                        onClick = actions.onScanWatchedFolders,
                        height = 38.dp
                    )
                }
            }
            if (values.watchedFolders.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    values.watchedFolders.forEach { folder ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                folder.label,
                                fontSize = 13.sp,
                                color = tokens.textSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { actions.onRemoveWatchedFolder(folder.uri) }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = tokens.textTertiary, modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    RefGroupedSection(label = "Discover") {
        GroupedSwitchRow(
            "Filter mismatched & AI lookalike artists",
            "On by default. Keeps unrelated artists sharing a name out of New from your artists.",
            values.discoverArtistSafeguard,
            actions.onDiscoverArtistSafeguard
        )
        if (values.hiddenDiscoverArtistsCount > 0) {
            RefSettingDivider()
            GroupedSettingBlock(
                "Hidden artists",
                "${values.hiddenDiscoverArtistsCount} artist${if (values.hiddenDiscoverArtistsCount == 1) "" else "s"} hidden from New from your artists."
            ) {
                RefSecondaryButton(
                    label = "Show ${values.hiddenDiscoverArtistsCount} hidden artist${if (values.hiddenDiscoverArtistsCount == 1) "" else "s"} again",
                    onClick = actions.onClearHiddenDiscoverArtists,
                    height = 38.dp
                )
            }
        }
    }

    val showLyricsAndCovers = advancedRowShown(values.advancedMode, values.lyricsOrCoversChanged)
    if (showLyricsAndCovers) {
        RefGroupedSection(label = "Lyrics & artwork") {
            GroupedSettingBlock("Lyrics search", values.lyricsTerm.note) {
                Picker(
                    current = values.lyricsTerm.label,
                    options = LyricsTerm.entries.map { it.label to { actions.onLyricsTerm(it) } }
                )
                if (values.lyricsTerm == LyricsTerm.CUSTOM) {
                    Spacer(Modifier.height(8.dp))
                    var pattern by remember(values.lyricsPattern) { mutableStateOf(values.lyricsPattern) }
                    val bringIntoView = remember { BringIntoViewRequester() }
                    val scope = rememberCoroutineScope()
                    OutlinedTextField(
                        value = pattern,
                        onValueChange = { pattern = it; actions.onLyricsPattern(it) },
                        label = { Text("Pattern") },
                        supportingText = { Text("{artist}  {title}  {album}  {file}") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = glassTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(bringIntoView)
                            .onFocusChanged { state ->
                                if (state.isFocused) scope.launch { delay(220); bringIntoView.bringIntoView() }
                            }
                    )
                }
            }
            for (label in values.lyricsProviders) {
                RefSettingDivider()
                GroupedSwitchRow(label, ProviderNotes.lyrics(label), label !in values.lyricsProvidersOff) {
                    actions.onLyricsProviderOn(label, it)
                }
            }
            RefSettingDivider()
            GroupedSettingBlock(
                "Musixmatch user token",
                "Optional personal mxm-com-v1.0 usertoken from musixmatch.com (kept off until pasted)."
            ) {
                val scope = rememberCoroutineScope()
                val bringIntoView = remember { BringIntoViewRequester() }
                var token by remember(values.musixmatchToken) { mutableStateOf(values.musixmatchToken) }
                var testing by remember { mutableStateOf(false) }
                var testStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
                OutlinedTextField(
                    value = token,
                    onValueChange = {
                        token = it
                        testStatus = null
                        actions.onMusixmatchToken(it)
                    },
                    singleLine = true,
                    placeholder = { Text("Paste mxm-com-v1.0 usertoken…") },
                    shape = RoundedCornerShape(12.dp),
                    colors = glassTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(bringIntoView)
                        .onFocusChanged { state ->
                            if (state.isFocused) scope.launch { delay(150); bringIntoView.bringIntoView() }
                        }
                )
                if (token.isNotBlank() || testStatus != null) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (token.isNotBlank()) {
                            TextButton(
                                enabled = !testing,
                                onClick = {
                                    testing = true
                                    testStatus = null
                                    val candidate = token
                                    scope.launch {
                                        val res = actions.onTestMusixmatchToken(candidate)
                                        testing = false
                                        testStatus = when (res) {
                                            MusixmatchLyricsProvider.TokenCheckResult.Valid ->
                                                true to "Verified — Musixmatch is ready."
                                            is MusixmatchLyricsProvider.TokenCheckResult.Invalid ->
                                                false to res.reason
                                            is MusixmatchLyricsProvider.TokenCheckResult.NetworkError ->
                                                false to res.reason
                                        }
                                    }
                                }
                            ) {
                                Text(if (testing) "Testing…" else "Test token")
                            }
                            TextButton(
                                enabled = !testing,
                                onClick = {
                                    token = ""
                                    testStatus = null
                                    actions.onMusixmatchToken("")
                                }
                            ) { Text("Clear token") }
                        }
                    }
                    testStatus?.let { (ok, msg) ->
                        Text(
                            msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (ok) LocalUiTokens.current.accent else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            for (label in values.coverProviders) {
                RefSettingDivider()
                GroupedSwitchRow(label, ProviderNotes.cover(label), label !in values.coverProvidersOff) {
                    actions.onCoverProviderOn(label, it)
                }
            }
            val coversOn = values.coverProviders.filter { it !in values.coverProvidersOff }
            if (coversOn.size > 1) {
                RefSettingDivider()
                GroupedSettingBlock("Preferred cover source", "Tried first when multiple sources are active.") {
                    Picker(
                        current = values.coverProvider.takeIf { it in coversOn }.orEmpty().ifBlank { "Default order" },
                        options = listOf("Default order" to { actions.onCoverProvider("") }) +
                            coversOn.map { it to { actions.onCoverProvider(it) } }
                    )
                }
            }
        }
    } else {
        RefGroupedSection(label = "Lyrics & artwork") {
            GroupedSettingBlock(
                "Lyrics and cover services",
                "All sources are active in default order. Enable Show advanced options in Appearance to customize them."
            ) {
                RefSecondaryButton(
                    label = "Show advanced options",
                    onClick = { actions.onAdvancedMode(true) },
                    height = 38.dp
                )
            }
        }
    }
}

@Composable
private fun PlaybackSettingsTab(values: SettingsValues, actions: SettingsActions) {
    RefGroupedSection(label = "Audio routing") {
        GroupedLinkRow(Icons.AutoMirrored.Rounded.VolumeUp, "Sound & interruptions", "Calls and headphone events", actions.onSound)
    }

    RefGroupedSection(label = "Playback") {
        GroupedSettingBlock("Crossfade", "Blends the end of one song into the next; 0s stays gapless.") {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0, 2, 4, 6, 8, 12).forEach { seconds ->
                    RefPillChip(
                        label = if (seconds == 0) "Off" else "$seconds s",
                        selected = values.crossfadeSeconds == seconds,
                        onClick = { actions.onCrossfade(seconds) }
                    )
                }
            }
        }
        RefSettingDivider()
        GroupedSwitchRow(
            "Even out volumes",
            "Matches loudness across songs measured by Level volumes.",
            values.levelling,
            actions.onLevelling
        )
        RefSettingDivider()
        GroupedSwitchRow(
            "Fade out sleep timer",
            "Gently fades volume down over the final 30 seconds.",
            values.sleepFade,
            actions.onSleepFade
        )
        RefSettingDivider()
        GroupedSwitchRow(
            "Stem Splitter (Experimental)",
            "Opt-in vocal/instrument isolation in the Effects sheet. Off by default while quality is being improved.",
            values.stemSplitterEnabled,
            actions.onStemSplitterEnabled
        )
        RefSettingDivider()
        GroupedSettingBlock(
            "Background playback",
            if (values.backgroundAllowed) {
                if (values.oem.aggressiveBackgroundKiller) {
                    "Unrestricted battery enabled. On ${values.oem.skinName}: ${values.oem.guidance}"
                } else {
                    "Unrestricted background execution is active."
                }
            } else {
                "Android may stop playback when the screen turns off. ${values.oem.guidance}"
            }
        ) {
            if (!values.backgroundAllowed || values.oem.aggressiveBackgroundKiller) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!values.backgroundAllowed) {
                        RefPrimaryButton(label = "Allow", onClick = actions.onAllowBackground, height = 38.dp)
                    }
                    if (values.oem.aggressiveBackgroundKiller) {
                        RefSecondaryButton(label = "${values.oem.label} settings", onClick = actions.onOpenOemBattery, height = 38.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceSettingsTab(values: SettingsValues, actions: SettingsActions) {
    RefGroupedSection(label = "Look & theme") {
        GroupedLinkRow(
            Icons.Rounded.Palette,
            "Appearance",
            "Theme palettes, dark/light mode, backgrounds, wallpaper",
            actions.onAppearance
        )
        RefSettingDivider()
        GroupedSwitchRow(
            "Show advanced options",
            "Exposes source switches, proxy settings, custom colors, and logs.",
            values.advancedMode,
            actions.onAdvancedMode
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadsSettingsTab(values: SettingsValues, actions: SettingsActions) {
    RefGroupedSection(label = "Downloader") {
        GroupedLinkRow(
            Icons.Rounded.Download,
            "Download queue & format",
            "Audio format, quality, artwork embedding, SponsorBlock",
            actions.onOpenDownloads
        )
    }

    RefGroupedSection(label = "YouTube") {
        GroupedSettingBlock(
            "YouTube account",
            if (values.youtubeSignedIn) {
                "Signed in — downloads authenticate with your YouTube session."
            } else {
                "Optional sign-in if YouTube rejects VPN requests with bot checks."
            }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (values.youtubeSignedIn) {
                    RefSecondaryButton(label = "Sign out", onClick = actions.onYouTubeSignOut, height = 38.dp)
                } else {
                    RefPrimaryButton(label = "Sign in", onClick = actions.onYouTubeSignIn, height = 38.dp)
                    RefSecondaryButton(label = "cookies.txt", onClick = actions.onYouTubeCookieFile, height = 38.dp)
                }
            }
        }
        RefSettingDivider()
        GroupedSwitchRow(
            "SoundCloud fallback for YouTube",
            "Try SoundCloud automatically when YouTube refuses a download",
            values.soundCloudFallbackForYouTube,
            actions.onSoundCloudFallbackForYouTube
        )
    }

    if (advancedRowShown(values.advancedMode, values.proxyChanged)) {
        RefGroupedSection(label = "Network") {
            GroupedSettingBlock(
                "Download proxy",
                "Optional SOCKS5 / HTTP proxy used strictly for downloads."
            ) {
                var proxy by remember { mutableStateOf(values.downloadProxy) }
                val valid = proxy.isBlank() || DownloadProxy.normalize(proxy) != null
                val bringIntoView = remember { BringIntoViewRequester() }
                val scope = rememberCoroutineScope()
                OutlinedTextField(
                    value = proxy,
                    onValueChange = { proxy = it; actions.onDownloadProxy(it.trim()) },
                    label = { Text("Proxy") },
                    placeholder = { Text("socks5://127.0.0.1:10808") },
                    supportingText = {
                        Text(
                            when {
                                proxy.isBlank() -> "Direct connection"
                                valid -> "Using ${DownloadProxy.normalize(proxy)}"
                                else -> "Use socks5://, socks4:// or http:// with host:port"
                            }
                        )
                    },
                    isError = !valid,
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = glassTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(bringIntoView)
                        .onFocusChanged { state ->
                            if (state.isFocused) scope.launch { delay(220); bringIntoView.bringIntoView() }
                        }
                )
            }
        }
    }
}

@Composable
private fun AboutSettingsTab(values: SettingsValues, actions: SettingsActions) {
    val tokens = LocalUiTokens.current
    RefGroupedSection(label = "Updates") {
        val update = values.update
        val noteText = when (update) {
            is UpdateState.Available -> buildString {
                append("Installed: ${BuildConfig.VERSION_NAME}")
                update.asset?.size?.takeIf { it > 0L }?.let {
                    append(" · APK: ${AndroidAppUpdater.formatMegabytes(it)}")
                }
            }
            is UpdateState.Downloading -> buildString {
                val done = AndroidAppUpdater.formatMegabytes(update.downloadedBytes)
                val total = AndroidAppUpdater.formatMegabytes(update.totalBytes)
                if (done.isNotEmpty() && total.isNotEmpty()) append("$done / $total")
                else if (done.isNotEmpty()) append(done)
                else append("Downloading APK…")
                update.progress?.let { append(" (${(it * 100f).toInt()}%)") }
            }
            is UpdateState.ReadyToInstall -> buildString {
                append("Verified APK")
                AndroidAppUpdater.formatMegabytes(update.apkSizeBytes)
                    .takeIf { it.isNotEmpty() }
                    ?.let { append(" ($it)") }
                append(" · Ready to install")
            }
            is UpdateState.Error -> update.message
            else -> "Installed: ${BuildConfig.VERSION_NAME}"
        }
        GroupedSettingBlock(
            title = when (update) {
                is UpdateState.Available -> "Version ${update.version} available"
                is UpdateState.Downloading -> "Downloading version ${update.version}…"
                is UpdateState.ReadyToInstall -> "Version ${update.version} ready to install"
                is UpdateState.Error -> "Update failed"
                is UpdateState.UpToDate -> "Up to date"
                UpdateState.Checking -> "Checking for updates…"
                UpdateState.Failed -> "Could not reach GitHub"
                UpdateState.Idle -> "Check for updates"
            },
            note = noteText
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (update is UpdateState.Downloading) {
                    val pct = update.progress
                    if (pct != null) {
                        LinearProgressIndicator(
                            progress = { pct },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                            color = tokens.accent,
                            trackColor = tokens.hairlineStrong
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                            color = tokens.accent,
                            trackColor = tokens.hairlineStrong
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (update) {
                        is UpdateState.Available -> {
                            RefPrimaryButton(
                                label = if (update.asset != null) "Download & install" else "Get update",
                                icon = Icons.Rounded.SystemUpdate,
                                onClick = {
                                    if (update.asset != null) actions.onDownloadUpdate()
                                    else actions.onOpenUpdate(update.url)
                                },
                                height = 38.dp
                            )
                        }
                        is UpdateState.Downloading -> {
                            RefSecondaryButton(
                                label = "Cancel",
                                onClick = actions.onCancelUpdateDownload,
                                height = 38.dp
                            )
                        }
                        is UpdateState.ReadyToInstall -> {
                            RefPrimaryButton(
                                label = "Install now",
                                icon = Icons.Rounded.InstallMobile,
                                onClick = actions.onInstallUpdate,
                                height = 38.dp
                            )
                        }
                        is UpdateState.Error -> {
                            if (update.asset != null) {
                                RefPrimaryButton(
                                    label = "Retry",
                                    icon = Icons.Rounded.Refresh,
                                    onClick = actions.onDownloadUpdate,
                                    height = 38.dp
                                )
                            }
                            update.url?.let { url ->
                                RefSecondaryButton(
                                    label = "Open GitHub",
                                    onClick = { actions.onOpenUpdate(url) },
                                    height = 38.dp
                                )
                            }
                        }
                        else -> Unit
                    }
                    if (update !is UpdateState.Downloading) {
                        RefSecondaryButton(
                            label = "Check now",
                            enabled = update != UpdateState.Checking,
                            onClick = actions.onCheckUpdate,
                            height = 38.dp
                        )
                    }
                }
            }
        }
        RefSettingDivider()
        GroupedSwitchRow(
            "Auto-download updates on Wi-Fi",
            "Downloads and verifies new APKs automatically on unmetered Wi-Fi so you can install in one tap.",
            values.autoDownloadUpdates,
            actions.onAutoDownloadUpdates
        )
        RefSettingDivider()
        GroupedSwitchRow(
            "Show update notice",
            "Displays a compact banner above the mini-player when an update ships.",
            values.updateNotice,
            actions.onUpdateNotice
        )
    }

    RefGroupedSection(label = "Backups & sync") {
        GroupedSettingBlock(
            "Backups, LAN Sync & Listening Party",
            "Export/restore favourites, play history and playlists, or sync with Lucense Desktop over Wi-Fi."
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RefPrimaryButton(label = "Back up", icon = Icons.Rounded.Backup, onClick = actions.onBackUp, height = 38.dp)
                    RefSecondaryButton(label = "Restore", icon = Icons.Rounded.Restore, onClick = actions.onRestore, height = 38.dp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RefSecondaryButton(label = "Sync with PC", onClick = actions.onSyncWithPc, height = 38.dp)
                    RefSecondaryButton(label = "Listening Party", onClick = actions.onOpenListeningParty, height = 38.dp)
                }
            }
        }
    }

    RefGroupedSection(label = "System health") {
        GroupedSettingBlock(
            title = values.diagnostics?.environmentDetail?.takeIf { it.isNotBlank() } ?: "Device compatibility",
            note = values.diagnostics?.osDetail ?: "Audio hardware, permissions, and background health."
        ) {
            val report = values.diagnostics
            if (report != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(tokens.elevated)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    report.checks.forEach { item ->
                        val dotColor = when (item.status) {
                            HealthStatus.OK -> tokens.accent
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
                                Text(item.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary)
                                Text(item.detail, fontSize = 12.sp, color = tokens.textTertiary)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RefSecondaryButton(label = "Refresh", onClick = actions.onRefreshDiagnostics, height = 36.dp)
                RefSecondaryButton(label = "Copy report", onClick = actions.onCopyDiagnostics, height = 36.dp)
            }
        }
    }

    if (values.advancedMode) {
        RefGroupedSection(label = "Diagnostics") {
            GroupedLinkRow(Icons.Rounded.Description, "Export logs", "Share diagnostic log file", actions.onShareLogs)
        }
    }

    RefGroupedSection(label = "About") {
        GroupedLinkRow(Icons.AutoMirrored.Rounded.Send, "Contact developer", "t.me/Eth4wn — feedback and bug reports", actions.onContact)
        RefSettingDivider()
        GroupedLinkRow(Icons.Rounded.Favorite, "Riff (MIT)", "Original inspiration for lyrics & tag tools", actions.onRiff)
        RefSettingDivider()
        GroupedLinkRow(Icons.Rounded.Favorite, "Lucent Audio (MIT)", "Adapted color themes & shaders", actions.onLucentAudio)
    }

    Text(
        text = "Lucense ${BuildConfig.VERSION_NAME}",
        fontSize = 12.sp,
        color = tokens.textTertiary,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
    )
}

@Composable
private fun GroupedSettingBlock(title: String, note: String?, content: @Composable () -> Unit) {
    val tokens = LocalUiTokens.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
    ) {
        Text(title, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, color = tokens.textPrimary)
        if (!note.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(note, fontSize = 13.sp, lineHeight = 18.sp, color = tokens.textTertiary)
        }
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun GroupedSwitchRow(title: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val tokens = LocalUiTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable { onChange(!checked) }
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, color = tokens.textPrimary)
            Spacer(Modifier.height(2.dp))
            Text(note, fontSize = 13.sp, lineHeight = 18.sp, color = tokens.textTertiary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Picker(current: String, options: List<Pair<String, () -> Unit>>) {
    val tokens = LocalUiTokens.current
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(tokens.elevated)
                .border(0.75.dp, tokens.hairline, RoundedCornerShape(10.dp))
                .clickable { open = true }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(current, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = tokens.textPrimary)
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Rounded.ArrowDropDown, null, tint = tokens.textSecondary, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (label, pick) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            label,
                            fontWeight = if (label == current) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (label == current) tokens.accent else tokens.textPrimary
                        )
                    },
                    onClick = { open = false; pick() }
                )
            }
        }
    }
}

@Composable
private fun GroupedLinkRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val tokens = LocalUiTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tokens.textSecondary, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, color = tokens.textPrimary)
            Text(subtitle, fontSize = 13.sp, color = tokens.textTertiary)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = tokens.textTertiary)
    }
}
