package com.exo.musicplayer

import com.exo.musicplayer.ui.settings.YouTubeSignInScreen
import com.exo.musicplayer.data.youtube.StreamQueue
import androidx.compose.material3.OutlinedTextField
import com.exo.musicplayer.ui.trim.TrimScreen
import com.exo.musicplayer.data.trim.TrackTrimmer
import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.exo.musicplayer.playback.BackgroundPlay
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.discover.DiscoverBrowser
import com.exo.musicplayer.data.download.DownloadFormat
import com.exo.musicplayer.data.youtube.PreviewLabel
import com.exo.musicplayer.data.library.AutoPlaylist
import com.exo.musicplayer.data.prefs.LibraryView
import com.exo.musicplayer.share.ShareTracks
import com.exo.musicplayer.ui.MainViewModel
import com.exo.musicplayer.ui.MobileNavHistory
import com.exo.musicplayer.ui.MoodState
import com.exo.musicplayer.ui.UpdateState
import com.exo.musicplayer.ui.bannerVersion
import com.exo.musicplayer.ui.common.AddToPlaylistDialog
import com.exo.musicplayer.ui.common.BulkImportDialog
import com.exo.musicplayer.ui.common.ConfirmDeleteDialog
import com.exo.musicplayer.ui.common.DuplicatesDialog
import com.exo.musicplayer.ui.common.EditManyDialog
import com.exo.musicplayer.ui.common.EditTrackDialog
import com.exo.musicplayer.ui.common.FixDialog
import com.exo.musicplayer.ui.common.FixTagsDialog
import com.exo.musicplayer.ui.common.LibraryToolsSheet
import com.exo.musicplayer.ui.common.ListeningPartyBar
import com.exo.musicplayer.ui.common.ListeningPartyDialog
import com.exo.musicplayer.ui.common.LocalTrackActions
import com.exo.musicplayer.ui.common.PreviewBar
import com.exo.musicplayer.ui.common.RateDialog
import com.exo.musicplayer.ui.common.TrackActions
import com.exo.musicplayer.ui.common.launchOrExplain
import com.exo.musicplayer.ui.discover.DiscoverActions
import com.exo.musicplayer.ui.discover.DiscoverScreen
import com.exo.musicplayer.ui.discover.DiscoverViewModel
import com.exo.musicplayer.ui.download.DownloadRequest
import com.exo.musicplayer.ui.download.DownloadScreen
import com.exo.musicplayer.ui.download.DownloadViewModel
import com.exo.musicplayer.ui.home.HomeScreen
import com.exo.musicplayer.ui.home.HomeShortcut
import com.exo.musicplayer.ui.library.LibraryScreen
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefIconCircle
import com.exo.musicplayer.ui.theme.RefPillChip
import com.exo.musicplayer.ui.library.SelectionActions
import com.exo.musicplayer.ui.moods.MoodsScreen
import com.exo.musicplayer.ui.player.FxControls
import com.exo.musicplayer.ui.player.LyricsExtras
import com.exo.musicplayer.ui.player.MiniPlayer
import com.exo.musicplayer.ui.player.PlayerScreen
import com.exo.musicplayer.ui.player.QueueControls
import com.exo.musicplayer.ui.playlists.PlaylistActions
import com.exo.musicplayer.ui.playlists.PlaylistDetailScreen
import com.exo.musicplayer.ui.playlists.PlaylistsScreen
import com.exo.musicplayer.ui.recognition.RecognitionScreen
import com.exo.musicplayer.ui.recognition.RecognitionViewModel
import com.exo.musicplayer.ui.recognition.SearchMode
import com.exo.musicplayer.ui.search.SearchEverythingActions
import com.exo.musicplayer.ui.search.SearchEverythingScreen
import com.exo.musicplayer.ui.settings.AppearanceScreen
import com.exo.musicplayer.ui.settings.SettingsActions
import com.exo.musicplayer.ui.settings.SettingsScreen
import com.exo.musicplayer.ui.settings.SettingsValues
import com.exo.musicplayer.ui.settings.SoundScreen
import com.exo.musicplayer.ui.stats.StatsScreen
import com.exo.musicplayer.ui.theme.LocalStarfieldActive
import com.exo.musicplayer.ui.theme.MusicPlayerTheme
import com.exo.musicplayer.ui.theme.ScreenBackdrop
import com.exo.musicplayer.ui.theme.ThemeSettings
import com.exo.musicplayer.ui.theme.ThemeState
import com.exo.musicplayer.util.counted

private enum class SettingsRoute { HOME, APPEARANCE, THEME_EDITOR, SOUND }

/** Opens the Telegram handle, falling back to the browser if Telegram isn't installed. */
private fun openTelegram(context: Context) = openUrl(context, "https://t.me/Eth4wn")

private fun openUrl(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "Couldn't open $url", Toast.LENGTH_SHORT).show() }
}

private enum class BottomTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    SEARCH("Search", Icons.Rounded.Search),
    LIBRARY("Library", Icons.Rounded.LibraryMusic),
    DISCOVER("Discover", Icons.Rounded.Explore),
    IDENTIFY("Identify", Icons.Rounded.GraphicEq),
    STATS("Stats", Icons.Rounded.BarChart),
    DOWNLOADS("Downloads", Icons.Rounded.Download)
}

private enum class LibrarySection(val label: String) {
    SONGS("Songs"),
    PLAYLISTS("Playlists"),
    ALBUMS("Albums"),
    ARTISTS("Artists")
}

private enum class StatsSection(val label: String) {
    STATS("Stats"),
    MOODS("Moods")
}

private sealed interface LaunchCommand {
    data object OpenPlayer : LaunchCommand
    data object ShuffleLibrary : LaunchCommand
    data object OpenIdentify : LaunchCommand
    data class OpenDownload(val url: String? = null) : LaunchCommand
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private val recognitionViewModel: RecognitionViewModel by viewModels()
    private val downloadViewModel: DownloadViewModel by viewModels()
    private val discoverViewModel: DiscoverViewModel by viewModels()

    private val pendingCommand = mutableStateOf<LaunchCommand?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        musicApp.playback.connect()
        val openPlayerOnLaunch = intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)
        handleIncomingIntent(intent)

        val themeSettings = musicApp.themeSettings
        setContent {
            val theme by themeSettings.state.collectAsStateWithLifecycle()
            // The Waves background draws the song playing; read only while it's chosen.
            val waves = theme.backdrop == com.exo.musicplayer.ui.theme.BackdropStyle.WAVES
            val current by viewModel.currentTrack.collectAsStateWithLifecycle()
            val song = remember(current?.id, waves) {
                if (waves) current?.let { com.exo.musicplayer.ui.theme.SongShape(it.id) } else null
            }
            LaunchedEffect(song) {
                val path = current?.filePath ?: return@LaunchedEffect
                song?.positionMs = { musicApp.playback.state.value.positionNow().toDouble() }
                song?.load(path)
            }
            MusicPlayerTheme(theme = theme, song = song, coverArt = current?.artPath) {
                StartupPermissionsGate(
                    prefs = musicApp.prefs,
                    onAudioPermissionResult = { granted ->
                        if (granted && musicApp.prefs.autoScanDownloads.value) {
                            viewModel.scanDeviceAudio(downloadsOnly = true, quiet = true)
                        }
                    }
                )
                AppScaffold(
                    viewModel = viewModel,
                    recognition = recognitionViewModel,
                    download = downloadViewModel,
                    discover = discoverViewModel,
                    theme = theme,
                    themeSettings = themeSettings,
                    openPlayerOnLaunch = openPlayerOnLaunch,
                    launchCommand = pendingCommand.value,
                    onLaunchCommandHandled = { pendingCommand.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)) {
            pendingCommand.value = LaunchCommand.OpenPlayer
            return
        }
        when (intent.getStringExtra(EXTRA_SHORTCUT)) {
            "shuffle" -> {
                pendingCommand.value = LaunchCommand.ShuffleLibrary
                return
            }
            "identify" -> {
                pendingCommand.value = LaunchCommand.OpenIdentify
                return
            }
            "download" -> {
                pendingCommand.value = LaunchCommand.OpenDownload()
                return
            }
        }
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            if (shared.isNotEmpty()) {
                val extractedUrl = Regex("https?://\\S+").find(shared)?.value ?: shared
                pendingCommand.value = LaunchCommand.OpenDownload(extractedUrl)
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_PLAYER = "open_player"
        const val EXTRA_SHORTCUT = "shortcut_action"
    }
}

/**
 * Asks once for notifications (Android 13+) and audio storage access
 * (READ_MEDIA_AUDIO on Android 13+, READ_EXTERNAL_STORAGE on Android 7–12)
 * so Lucense can show the media player notification and read audio in Downloads.
 */
@Composable
private fun StartupPermissionsGate(
    prefs: com.exo.musicplayer.data.prefs.AppPrefs,
    onAudioPermissionResult: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val audioPerm = com.exo.musicplayer.data.ingest.DeviceAudioScanner.requiredPermission()

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (audioPerm in results) {
            prefs.markStoragePermissionAsked()
            onAudioPermissionResult(results[audioPerm] == true)
        }
    }

    // Run once per Activity creation; avoids re-launching when markStoragePermissionAsked() flips state.
    LaunchedEffect(Unit) {
        val toAsk = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val notifGranted = androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (!notifGranted) add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (!prefs.storagePermissionAsked.value &&
                !com.exo.musicplayer.data.ingest.DeviceAudioScanner.hasAudioPermission(context)
            ) {
                add(audioPerm)
            }
        }
        if (toAsk.isNotEmpty()) {
            launcher.launch(toAsk.toTypedArray())
        }
    }
}

@Composable
private fun AppScaffold(
    viewModel: MainViewModel,
    recognition: RecognitionViewModel,
    download: DownloadViewModel,
    discover: DiscoverViewModel,
    theme: ThemeState,
    themeSettings: ThemeSettings,
    openPlayerOnLaunch: Boolean,
    launchCommand: LaunchCommand?,
    onLaunchCommandHandled: () -> Unit
) {
    val context = LocalContext.current
    var settingsRoute by rememberSaveable { mutableStateOf<SettingsRoute?>(null) }
    // With stars painted behind everything, opaque containers would hide them.
    val starry = LocalStarfieldActive.current
    val uiTokens = LocalUiTokens.current
    val containerColor = if (starry) Color.Transparent else uiTokens.canvas
    val onContainerColor = MaterialTheme.colorScheme.onBackground

    // Default to Home; remember active bottom tab and inner Library section cleanly.
    val savedTab by viewModel.savedTab.collectAsStateWithLifecycle()
    var tab by rememberSaveable {
        mutableStateOf(BottomTab.entries.firstOrNull { it.name == savedTab } ?: BottomTab.HOME)
    }
    var navHistoryEncoded by rememberSaveable { mutableStateOf(MobileNavHistory(listOf(tab.name)).encode()) }
    val tabStateHolder = rememberSaveableStateHolder()
    val librarySectionStateHolder = rememberSaveableStateHolder()
    val playlistStateHolder = rememberSaveableStateHolder()
    val statsStateHolder = rememberSaveableStateHolder()
    val settingsStateHolder = rememberSaveableStateHolder()
    fun navigateToTab(target: BottomTab) {
        tab = target
        navHistoryEncoded = MobileNavHistory.decode(navHistoryEncoded).visit(target.name).encode()
    }
    var librarySection by rememberSaveable { mutableStateOf(LibrarySection.SONGS) }
    var statsSection by rememberSaveable { mutableStateOf(StatsSection.STATS) }
    LaunchedEffect(tab) { viewModel.rememberTab(tab.name) }

    // Set when Discover's "Search on YouTube" opened Identify, so Back goes
    // back to the page it was pressed on rather than to the library.
    var returnToDiscover by rememberSaveable { mutableStateOf(false) }

    var playerOpen by rememberSaveable { mutableStateOf(openPlayerOnLaunch) }
    var addingToPlaylist by remember { mutableStateOf<List<Track>>(emptyList()) }
    var trimming by remember { mutableStateOf<Track?>(null) }
    var linkingPlaylist by remember { mutableStateOf(false) }
    var showLanSyncDialog by remember { mutableStateOf(false) }
    val lanSyncPrefs = remember { context.getSharedPreferences("lan_sync_prefs", android.content.Context.MODE_PRIVATE) }
    var lanSyncAddress by rememberSaveable { mutableStateOf(lanSyncPrefs.getString("last_address", "").orEmpty()) }
    var lanSyncPin by remember { mutableStateOf("") }
    var lanSyncBusy by remember { mutableStateOf(false) }
    var lanSyncStatus by remember { mutableStateOf<String?>(null) }
    val partyState by viewModel.partyState.collectAsStateWithLifecycle()
    var showPartyDialog by remember { mutableStateOf(false) }
    var partyDiscovered by remember { mutableStateOf<List<com.exo.musicplayer.data.sync.DiscoveredParty>>(emptyList()) }
    var partyScanning by remember { mutableStateOf(false) }
    var signingInToYouTube by remember { mutableStateOf(false) }
    val youtubeSignedIn by context.musicApp.youtubeCookies.signedIn.collectAsStateWithLifecycle()
    val dlScFallback by context.musicApp.prefs.soundCloudFallbackForYouTube.collectAsStateWithLifecycle()
    val watchedFolders by context.musicApp.watchedFolders.folders.collectAsStateWithLifecycle()
    var watchedScanBusy by remember { mutableStateOf(false) }
    val watchFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.musicApp.watchedFolders.addFolder(uri)
            watchedScanBusy = true
            context.musicApp.appScope.launch {
                val summary = context.musicApp.watchedFolders.scanAll(context.musicApp.importer)
                watchedScanBusy = false
                Toast.makeText(context, summary.describe(), Toast.LENGTH_LONG).show()
            }
        }
    }
    val advancedMode by context.musicApp.prefs.advancedMode.collectAsStateWithLifecycle()
    val updateNoticeEnabled by context.musicApp.prefs.updateNotice.collectAsStateWithLifecycle()
    val autoDownloadUpdates by context.musicApp.prefs.autoDownloadUpdates.collectAsStateWithLifecycle()
    val skippedUpdateVersion by context.musicApp.prefs.skippedUpdateVersion.collectAsStateWithLifecycle()
    val userDisplayName by context.musicApp.prefs.userDisplayName.collectAsStateWithLifecycle()
    val namePrompted by context.musicApp.prefs.namePrompted.collectAsStateWithLifecycle()
    val userAvatarVersion by context.musicApp.prefs.userAvatarVersion.collectAsStateWithLifecycle()
    val discoverArtistSafeguard by context.musicApp.prefs.discoverArtistSafeguard.collectAsStateWithLifecycle()
    val discoverHiddenArtists by context.musicApp.prefs.discoverHiddenArtists.collectAsStateWithLifecycle()
    val currentWeather by viewModel.currentWeather.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refreshWeatherQuiet() }
    var updateDismissedForSession by rememberSaveable { mutableStateOf(false) }
    // A cookies.txt exported from a browser, for when Google won't sign in inside the app.
    val cookieFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val problem = context.musicApp.youtubeCookies.saveFromFile(uri)
            Toast.makeText(context, problem ?: "Signed in to YouTube from that file.", Toast.LENGTH_LONG).show()
        }
    }
    var pendingDelete by remember { mutableStateOf<List<Track>>(emptyList()) }
    var deleteSelection by remember { mutableStateOf(false) }
    val deleteScope = rememberCoroutineScope()
    var pendingOsDelete by remember { mutableStateOf<PendingOsFileDelete?>(null) }
    var pendingLegacyDelete by remember { mutableStateOf<PendingOsFileDelete?>(null) }
    val deleteFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val req = pendingOsDelete
        pendingOsDelete = null
        if (req == null) return@rememberLauncherForActivityResult
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (result.resultCode == Activity.RESULT_OK) {
                viewModel.finalizeDeleteFromFiles(
                    tracks = req.tracks,
                    safUris = req.safUris,
                    externalDeletedCount = req.mediaStoreUris.size,
                    clearSelection = req.clearSelection
                )
            } else {
                viewModel.showNotice("Cancelled — files were not deleted.")
            }
        } else {
            if (result.resultCode == Activity.RESULT_OK && req.activeUri != null) {
                deleteScope.launch {
                    val rows = withContext(Dispatchers.IO) {
                        runCatching { context.contentResolver.delete(req.activeUri, null, null) }.getOrDefault(0)
                    }
                    pendingLegacyDelete = req.copy(
                        activeUri = null,
                        deletedMediaCount = req.deletedMediaCount + if (rows > 0) 1 else 0
                    )
                }
            } else {
                viewModel.showNotice("Cancelled — files were not deleted.")
            }
        }
    }
    LaunchedEffect(pendingLegacyDelete) {
        val req = pendingLegacyDelete ?: return@LaunchedEffect
        pendingLegacyDelete = null
        var deleted = req.deletedMediaCount
        val remaining = req.remainingMediaStoreUris.toMutableList()
        while (remaining.isNotEmpty()) {
            val uri = remaining.removeAt(0)
            var recoverableSender: android.content.IntentSender? = null
            val rows = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.delete(uri, null, null)
                } catch (sec: SecurityException) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                        recoverableSender = sec.userAction.actionIntent.intentSender
                    }
                    0
                } catch (_: Throwable) {
                    0
                }
            }
            val sender = recoverableSender
            if (sender != null) {
                pendingOsDelete = PendingOsFileDelete(
                    tracks = req.tracks,
                    activeUri = uri,
                    remainingMediaStoreUris = remaining.toList(),
                    safUris = req.safUris,
                    deletedMediaCount = deleted,
                    clearSelection = req.clearSelection
                )
                deleteFilesLauncher.launch(IntentSenderRequest.Builder(sender).build())
                return@LaunchedEffect
            }
            if (rows > 0) deleted++
        }
        viewModel.finalizeDeleteFromFiles(
            tracks = req.tracks,
            safUris = req.safUris,
            externalDeletedCount = deleted,
            clearSelection = req.clearSelection
        )
    }
    val startDeleteFromFiles: (List<Track>, Boolean) -> Unit = { targets, clearSel ->
        deleteScope.launch {
            val external = context.musicApp.removedTracks.resolveExternalUrisForDelete(targets)
            when {
                external.mediaStoreUris.isEmpty() -> {
                    viewModel.finalizeDeleteFromFiles(
                        tracks = targets,
                        safUris = external.safDocumentUris,
                        externalDeletedCount = 0,
                        clearSelection = clearSel
                    )
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                    val pendingIntent = runCatching {
                        MediaStore.createDeleteRequest(context.contentResolver, external.mediaStoreUris)
                    }.getOrNull()
                    if (pendingIntent != null) {
                        pendingOsDelete = PendingOsFileDelete(
                            tracks = targets,
                            mediaStoreUris = external.mediaStoreUris,
                            safUris = external.safDocumentUris,
                            clearSelection = clearSel
                        )
                        deleteFilesLauncher.launch(
                            IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                        )
                    } else {
                        viewModel.finalizeDeleteFromFiles(
                            tracks = targets,
                            safUris = external.safDocumentUris,
                            externalDeletedCount = 0,
                            clearSelection = clearSel
                        )
                    }
                }
                else -> {
                    pendingLegacyDelete = PendingOsFileDelete(
                        tracks = targets,
                        remainingMediaStoreUris = external.mediaStoreUris,
                        safUris = external.safDocumentUris,
                        clearSelection = clearSel
                    )
                }
            }
        }
    }
    var showTools by remember { mutableStateOf(false) }
    var showDuplicates by remember { mutableStateOf(false) }
    var openAuto by rememberSaveable { mutableStateOf<AutoPlaylist?>(null) }

    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    LaunchedEffect(launchCommand, tracks.isNotEmpty()) {
        when (val cmd = launchCommand) {
            null -> Unit
            LaunchCommand.OpenPlayer -> {
                playerOpen = true
                onLaunchCommandHandled()
            }
            LaunchCommand.ShuffleLibrary -> {
                if (tracks.isNotEmpty()) {
                    viewModel.shuffleAll()
                    playerOpen = true
                    onLaunchCommandHandled()
                }
            }
            LaunchCommand.OpenIdentify -> {
                settingsRoute = null
                playerOpen = false
                navigateToTab(BottomTab.IDENTIFY)
                onLaunchCommandHandled()
            }
            is LaunchCommand.OpenDownload -> {
                settingsRoute = null
                playerOpen = false
                cmd.url?.let { download.setUrl(it) }
                navigateToTab(BottomTab.DOWNLOADS)
                onLaunchCommandHandled()
            }
        }
    }
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val view by viewModel.view.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val artists by viewModel.artists.collectAsStateWithLifecycle()
    val albumSort by viewModel.albumSort.collectAsStateWithLifecycle()
    val artistSort by viewModel.artistSort.collectAsStateWithLifecycle()
    val openGroup by viewModel.openGroup.collectAsStateWithLifecycle()
    val openGroupPage by viewModel.openGroupPage.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val autoLists by viewModel.autoLists.collectAsStateWithLifecycle()
    val smartLists by viewModel.smartPlaylists.collectAsStateWithLifecycle()
    val smartCounts by viewModel.smartCounts.collectAsStateWithLifecycle()
    val genrePrompt by viewModel.genrePrompt.collectAsStateWithLifecycle()
    val promptCount by viewModel.promptCount.collectAsStateWithLifecycle()
    val genres by viewModel.genres.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedIds.collectAsStateWithLifecycle()
    val archiveState by viewModel.archive.collectAsStateWithLifecycle()
    val playlistImport by viewModel.importResult.collectAsStateWithLifecycle()
    val state by viewModel.playbackState.collectAsStateWithLifecycle()
    val currentTrackId by viewModel.currentTrackId.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    // Whether Android lets Lucense off battery saving; read again on coming back from its question.
    var backgroundAllowed by remember { mutableStateOf(BackgroundPlay.allowed(context)) }
    var hasAudioPermission by remember {
        mutableStateOf(com.exo.musicplayer.data.ingest.DeviceAudioScanner.hasAudioPermission(context))
    }
    val autoScanDownloads by context.musicApp.prefs.autoScanDownloads.collectAsStateWithLifecycle()
    var pendingScanDownloadsOnly by remember { mutableStateOf<Boolean?>(null) }
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        context.musicApp.prefs.markStoragePermissionAsked()
        hasAudioPermission = granted || com.exo.musicplayer.data.ingest.DeviceAudioScanner.hasAudioPermission(context)
        val pending = pendingScanDownloadsOnly
        pendingScanDownloadsOnly = null
        if (hasAudioPermission) {
            if (pending != null) {
                viewModel.scanDeviceAudio(downloadsOnly = pending)
            } else {
                Toast.makeText(context, "Storage permission granted.", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(
                context,
                "Allow 'Music and audio' permission in Android Settings -> Apps -> Lucense to scan Downloads.",
                Toast.LENGTH_LONG
            ).show()
        }
    }
    val triggerDeviceScan: (Boolean) -> Unit = { downloadsOnly ->
        val perm = com.exo.musicplayer.data.ingest.DeviceAudioScanner.requiredPermission()
        if (com.exo.musicplayer.data.ingest.DeviceAudioScanner.hasAudioPermission(context)) {
            hasAudioPermission = true
            viewModel.scanDeviceAudio(downloadsOnly = downloadsOnly)
        } else {
            val activity = context as? android.app.Activity
            val permanentlyDenied = context.musicApp.prefs.storagePermissionAsked.value &&
                activity != null &&
                !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)
            if (permanentlyDenied) {
                Toast.makeText(
                    context,
                    "Enable 'Music and audio' permission in App Settings to scan Downloads.",
                    Toast.LENGTH_LONG
                ).show()
                runCatching {
                    context.startActivity(
                        Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)
                        )
                    )
                }
            } else {
                pendingScanDownloadsOnly = downloadsOnly
                audioPermissionLauncher.launch(perm)
            }
        }
    }
    var diagnosticsReport by remember { mutableStateOf<com.exo.musicplayer.compat.SystemDiagnosticsReport?>(null) }
    fun handleInstallResult(result: MainViewModel.InstallResult?) {
        when (result) {
            MainViewModel.InstallResult.NEEDS_PERMISSION -> Toast.makeText(
                context,
                "Allow Lucense to install updates, then return here.",
                Toast.LENGTH_LONG
            ).show()
            MainViewModel.InstallResult.MISSING_FILE -> Toast.makeText(
                context,
                "Downloaded update expired — checking again.",
                Toast.LENGTH_SHORT
            ).show()
            MainViewModel.InstallResult.FAILED -> Toast.makeText(
                context,
                "Couldn't launch Android installer — open GitHub to install manually.",
                Toast.LENGTH_LONG
            ).show()
            MainViewModel.InstallResult.LAUNCHED, null -> Unit
        }
    }

    fun triggerInstallUpdate() {
        viewModel.installDownloadedUpdate(context) { handleInstallResult(it) }
    }

    LaunchedEffect(settingsRoute) {
        if (settingsRoute == SettingsRoute.HOME) {
            hasAudioPermission = com.exo.musicplayer.data.ingest.DeviceAudioScanner.hasAudioPermission(context)
            diagnosticsReport = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                context.musicApp.compat.diagnostics()
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        backgroundAllowed = BackgroundPlay.allowed(context)
        hasAudioPermission = com.exo.musicplayer.data.ingest.DeviceAudioScanner.hasAudioPermission(context)
        viewModel.resumePendingInstallIfPermitted(context) { handleInstallResult(it) }
        if (settingsRoute == SettingsRoute.HOME) {
            diagnosticsReport = context.musicApp.compat.diagnostics()
        }
    }
    val backgroundAsked by context.musicApp.prefs.backgroundAsked.collectAsStateWithLifecycle()
    val currentTrack by viewModel.currentTrack.collectAsStateWithLifecycle()
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.searchResults.collectAsStateWithLifecycle()
    val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()
    val openPlaylist by viewModel.openPlaylist.collectAsStateWithLifecycle()
    val openPlaylistTracks by viewModel.openPlaylistTracks.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val mood by viewModel.mood.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val editTarget by viewModel.editTarget.collectAsStateWithLifecycle()
    val editMany by viewModel.editMany.collectAsStateWithLifecycle()
    val rateTarget by viewModel.rateTarget.collectAsStateWithLifecycle()
    val fixTargets by viewModel.fixTargets.collectAsStateWithLifecycle()
    val tagTarget by viewModel.tagTarget.collectAsStateWithLifecycle()
    val tagBusy by viewModel.tagBusy.collectAsStateWithLifecycle()
    val tagResult by viewModel.tagResult.collectAsStateWithLifecycle()
    val bulk by viewModel.bulk.collectAsStateWithLifecycle()
    val job by viewModel.job.collectAsStateWithLifecycle()
    val toolCounts by viewModel.toolCounts.collectAsStateWithLifecycle()
    val duplicates by viewModel.duplicates.collectAsStateWithLifecycle()
    val duplicateScanning by viewModel.duplicateScanning.collectAsStateWithLifecycle()
    val duplicateListening by viewModel.duplicateListening.collectAsStateWithLifecycle()
    val audioFx by viewModel.audioFx.collectAsStateWithLifecycle()
    val fxRemembered by viewModel.fxRemembered.collectAsStateWithLifecycle()
    val audioOutputs by viewModel.audioOutputs.collectAsStateWithLifecycle()
    val selectedOutputs by viewModel.selectedOutputs.collectAsStateWithLifecycle()
    val mirrorOutputs by viewModel.mirrorOutputs.collectAsStateWithLifecycle()
    val interruption by viewModel.interruption.collectAsStateWithLifecycle()
    val lyrics by viewModel.currentLyrics.collectAsStateWithLifecycle()
    val lyricLines by viewModel.currentLyricLines.collectAsStateWithLifecycle()
    val lyricsBusy by viewModel.lyricsBusy.collectAsStateWithLifecycle()
    val lyricsMessage by viewModel.lyricsMessage.collectAsStateWithLifecycle()
    val lyricsOffset by viewModel.lyricsOffsetMs.collectAsStateWithLifecycle()
    val lyricsSpeed by viewModel.lyricsSpeed.collectAsStateWithLifecycle()
    val lyricsTranslation by viewModel.lyricsTranslation.collectAsStateWithLifecycle()
    val lyricsTranslating by viewModel.lyricsTranslating.collectAsStateWithLifecycle()
    val lyricsTranslationNote by viewModel.lyricsTranslationNote.collectAsStateWithLifecycle()
    val sleep by viewModel.sleep.collectAsStateWithLifecycle()
    val crossfade by viewModel.crossfadeSeconds.collectAsStateWithLifecycle()
    val levelling by viewModel.levelling.collectAsStateWithLifecycle()
    val sleepFade by viewModel.sleepFade.collectAsStateWithLifecycle()
    val stemSplitterEnabled by viewModel.stemSplitterEnabled.collectAsStateWithLifecycle()
    val lyricsTerm by viewModel.lyricsTerm.collectAsStateWithLifecycle()
    val lyricsPattern by viewModel.lyricsPattern.collectAsStateWithLifecycle()
    val coverProvider by viewModel.coverProvider.collectAsStateWithLifecycle()
    val lyricsProvidersOff by viewModel.lyricsProvidersOff.collectAsStateWithLifecycle()
    val musixmatchToken by viewModel.musixmatchToken.collectAsStateWithLifecycle()
    val coverProvidersOff by viewModel.coverProvidersOff.collectAsStateWithLifecycle()
    val downloadProxy by viewModel.downloadProxy.collectAsStateWithLifecycle()
    val update by viewModel.update.collectAsStateWithLifecycle()
    val discoverStack by discover.browser.stack.collectAsStateWithLifecycle()
    val previewNow by recognition.preview.state.collectAsStateWithLifecycle()
    val streaming by recognition.streamQueue.collectAsStateWithLifecycle()
    val queueFailure by download.queueFailure.collectAsStateWithLifecycle()

    // Selection actions work on what is on screen: an open album's songs, the
    // search results while a query is active, or the whole library.
    val visibleTracks = openGroup?.tracks ?: if (query.isNotBlank()) results else tracks

    // ---- Pickers -------------------------------------------------------------

    // Audio files chosen here go through the same import pipeline as a share.
    val audioImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> viewModel.importFromUris(uris) }

    val folderImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.importFolder(treeUri, treeUri.lastPathSegment?.substringAfterLast('/'))
        }
    }

    val identifyVideoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { recognition.identify(it, it.lastPathSegment) } }

    val identifyAudioLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { recognition.identify(it, it.lastPathSegment) } }

    // Playlists and backups go through the storage picker, so the file lands
    // wherever the user can actually find and share it from.
    var pendingText by remember { mutableStateOf<String?>(null) }
    val textExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val text = pendingText
        pendingText = null
        if (uri != null && text != null) {
            runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }
        }
    }
    fun readText(uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
    }.getOrNull()

    val playlistImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(::readText)?.let { viewModel.importPlaylist(it, "Imported playlist") } }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(::readText)?.let { viewModel.restore(it) } }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) viewModel.refreshMood(force = true) }

    val topTracks by viewModel.topTracks.collectAsStateWithLifecycle()
    val totalMs by viewModel.totalListenedMs.collectAsStateWithLifecycle()
    val totalPlays by viewModel.totalPlays.collectAsStateWithLifecycle()
    val distinctPlayed by viewModel.distinctTracksPlayed.collectAsStateWithLifecycle()
    val topThisWeek by viewModel.topThisWeek.collectAsStateWithLifecycle()
    val byHour by viewModel.listeningByHour.collectAsStateWithLifecycle()
    val byWeather by viewModel.listeningByWeather.collectAsStateWithLifecycle()

    LaunchedEffect(tab, statsSection) {
        if (tab == BottomTab.STATS && statsSection == StatsSection.MOODS) {
            viewModel.refreshMood()
        }
    }

    LaunchedEffect(notice) {
        notice?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeNotice()
        }
    }

    // A song queued from Discover fails out of sight of the Download page.
    LaunchedEffect(queueFailure) {
        queueFailure?.let {
            Toast.makeText(context, it.take(220), Toast.LENGTH_LONG).show()
            download.queueFailureShown()
        }
    }

    // Starting the library's own music stops a preview or leaves a Listening Party, rather than playing over it.
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            recognition.stopPreview()
            if (partyState.connected || partyState.connecting) {
                viewModel.leaveListeningParty()
            }
        }
    }

    fun share(songs: List<Track>) {
        val intent = ShareTracks.intentFor(context, songs)
        if (intent == null) {
            Toast.makeText(context, "Those files are missing from storage.", Toast.LENGTH_SHORT).show()
        } else {
            context.startActivity(
                Intent.createChooser(intent, ShareTracks.chooserTitle(songs))
            )
        }
    }

    // One menu for a song, wherever it's listed.
    val trackActions = remember(viewModel) {
        TrackActions(
            playNext = { viewModel.playNext(it) },
            addToQueue = { viewModel.addToQueue(it) },
            addToPlaylist = { addingToPlaylist = listOf(it) },
            toggleFavorite = { viewModel.toggleFavorite(it) },
            rate = { viewModel.rate(it) },
            fix = { viewModel.fixOne(it) },
            identify = { viewModel.startFixTags(it) },
            edit = { viewModel.editTrack(it) },
            trim = { trimming = it },
            revert = { viewModel.revertTrackToFile(it) },
            share = { share(listOf(it)) },
            delete = {
                deleteSelection = false
                pendingDelete = listOf(it)
            },
            goToAlbum = { track ->
                if (viewModel.openAlbumFor(track)) {
                    playerOpen = false
                    settingsRoute = null
                    navigateToTab(BottomTab.LIBRARY)
                    librarySection = LibrarySection.ALBUMS
                }
            },
            goToArtist = { track ->
                if (viewModel.openArtistFor(track)) {
                    playerOpen = false
                    settingsRoute = null
                    navigateToTab(BottomTab.LIBRARY)
                    librarySection = LibrarySection.ARTISTS
                }
            },
            openArtistKey = { key ->
                viewModel.openArtist(key)
                playerOpen = false
                settingsRoute = null
                navigateToTab(BottomTab.LIBRARY)
                librarySection = LibrarySection.ARTISTS
            },
            openAlbumKey = { key ->
                viewModel.openAlbum(key)
                playerOpen = false
                settingsRoute = null
                navigateToTab(BottomTab.LIBRARY)
                librarySection = LibrarySection.ALBUMS
            }
        )
    }

    CompositionLocalProvider(LocalTrackActions provides trackActions) {
        Scaffold(
            // The bars below handle their own insets; letting Scaffold consume the
            // status bar too would double-pad every screen.
            contentWindowInsets = WindowInsets.statusBars,
            containerColor = containerColor,
            contentColor = onContainerColor,
            bottomBar = {
                Column {
                    val updateVersion = update.bannerVersion
                    val showUpdateBanner = updateVersion != null &&
                        updateNoticeEnabled &&
                        updateVersion != skippedUpdateVersion &&
                        (
                            !updateDismissedForSession ||
                                update is UpdateState.Downloading ||
                                update is UpdateState.ReadyToInstall
                        )
                    com.exo.musicplayer.ui.common.UpdateNoticeCard(
                        state = update.takeIf { showUpdateBanner },
                        onDownload = {
                            updateDismissedForSession = false
                            viewModel.downloadUpdate()
                        },
                        onCancelDownload = viewModel::cancelUpdateDownload,
                        onInstall = ::triggerInstallUpdate,
                        onOpenReleasePage = { url -> openUrl(context, url) },
                        onLater = { updateDismissedForSession = true },
                        onSkip = { version ->
                            context.musicApp.prefs.setSkippedUpdateVersion(version)
                        }
                    )
                    // Whatever is being previewed, from Identify or Discover,
                    // with its pause and its X, on every page.
                    PreviewBar(
                        state = previewNow,
                        onPauseResume = { recognition.preview.pauseOrResume() },
                        onClose = recognition::stopPreview,
                        stream = streaming?.takeIf { it.owns(previewNow.videoId) },
                        onPrevious = recognition::streamPrevious,
                        onNext = recognition::streamNext,
                        onKeep = {
                            streaming?.current?.let { item ->
                                download.downloadMatch(item.link, item.artist, item.title, item.durationMs.takeIf { it > 0 })
                            }
                        }
                    )
                    ListeningPartyBar(
                        state = partyState,
                        onOpen = { showPartyDialog = true },
                        onTogglePlay = { viewModel.sendPartyCommand(com.exo.musicplayer.data.sync.PartyAction.TOGGLE_PLAY) },
                        onLeave = { viewModel.leaveListeningParty() }
                    )
                    MiniPlayer(
                        track = currentTrack,
                        state = state,
                        onExpand = { playerOpen = true },
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onNext = { viewModel.next() },
                        onPrevious = { viewModel.previous() }
                    )
                    LucenseBottomDock(
                        activeTab = tab,
                        translucent = starry,
                        onSelect = { entry ->
                            if (tab == entry) {
                                when (entry) {
                                    BottomTab.LIBRARY -> when (librarySection) {
                                        LibrarySection.PLAYLISTS -> {
                                            viewModel.showPlaylist(null)
                                            openAuto = null
                                        }
                                        else -> viewModel.clearGroups()
                                    }
                                    BottomTab.DISCOVER -> discover.browser.home()
                                    BottomTab.STATS -> statsSection = StatsSection.STATS
                                    else -> Unit
                                }
                            } else {
                                navigateToTab(entry)
                            }
                            returnToDiscover = false
                        }
                    )
                }
            }
        ) { padding ->
            Surface(
                color = containerColor,
                contentColor = onContainerColor,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                val darkNow = theme.effectivePalette.fixedDark?.takeUnless { theme.dynamicColor } ?: when (theme.mode) {
                    com.exo.musicplayer.ui.theme.ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
                    com.exo.musicplayer.ui.theme.ThemeMode.LIGHT -> false
                    com.exo.musicplayer.ui.theme.ThemeMode.DARK -> true
                }
                val navigateToLibrarySection: (LibrarySection) -> Unit = { sec ->
                    returnToDiscover = false
                    navigateToTab(BottomTab.LIBRARY)
                    librarySection = sec
                    when (sec) {
                        LibrarySection.SONGS -> {
                            viewModel.clearGroups()
                            viewModel.setView(LibraryView.SONGS)
                        }
                        LibrarySection.ALBUMS -> {
                            viewModel.clearGroups()
                            viewModel.setView(LibraryView.ALBUMS)
                        }
                        LibrarySection.ARTISTS -> {
                            viewModel.clearGroups()
                            viewModel.setView(LibraryView.ARTISTS)
                        }
                        LibrarySection.PLAYLISTS -> {
                            viewModel.showPlaylist(null)
                            openAuto = null
                        }
                        else -> Unit
                    }
                }

                tabStateHolder.SaveableStateProvider(tab.name) {
                when (tab) {
                    BottomTab.HOME -> HomeScreen(
                        currentTrack = currentTrack,
                        isPlaying = isPlaying,
                        tracks = tracks,
                        favorites = favorites,
                        topTracks = topTracks,
                        albums = albums,
                        artists = artists,
                        playlists = playlists,
                        autoLists = autoLists,
                        partyActive = partyState.connected,
                        onOpenPlayer = { playerOpen = true },
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onPlayTrack = { list, index -> viewModel.playFromIntoLibrary(list, index) },
                        onOpenAlbum = { key ->
                            viewModel.openAlbum(key)
                            librarySection = LibrarySection.ALBUMS
                            navigateToTab(BottomTab.LIBRARY)
                        },
                        onOpenArtist = { key ->
                            viewModel.openArtist(key)
                            librarySection = LibrarySection.ARTISTS
                            navigateToTab(BottomTab.LIBRARY)
                        },
                        onOpenPlaylist = { id ->
                            openAuto = null
                            viewModel.showPlaylist(id)
                            librarySection = LibrarySection.PLAYLISTS
                            navigateToTab(BottomTab.LIBRARY)
                        },
                        onOpenFavorites = {
                            viewModel.showPlaylist(null)
                            openAuto = AutoPlaylist.FAVOURITES
                            librarySection = LibrarySection.PLAYLISTS
                            navigateToTab(BottomTab.LIBRARY)
                        },
                        onOpenSection = { shortcut ->
                            returnToDiscover = false
                            when (shortcut) {
                                HomeShortcut.DISCOVER -> navigateToTab(BottomTab.DISCOVER)
                                HomeShortcut.IDENTIFY -> navigateToTab(BottomTab.IDENTIFY)
                                HomeShortcut.MOODS -> {
                                    statsSection = StatsSection.MOODS
                                    navigateToTab(BottomTab.STATS)
                                }
                                HomeShortcut.STATS -> {
                                    statsSection = StatsSection.STATS
                                    navigateToTab(BottomTab.STATS)
                                }
                                HomeShortcut.PLAYLISTS -> navigateToLibrarySection(LibrarySection.PLAYLISTS)
                            }
                        },
                        onOpenSettings = { settingsRoute = SettingsRoute.HOME },
                        onOpenParty = { showPartyDialog = true },
                        onImportFiles = { audioImportLauncher.launchOrExplain(AUDIO_MIME_TYPES, context) },
                        onScanDownloads = { triggerDeviceScan(true) },
                        userName = userDisplayName,
                        avatarFile = context.musicApp.prefs.userAvatarFile,
                        avatarVersion = userAvatarVersion,
                        weather = currentWeather
                    )

                    BottomTab.SEARCH -> SearchEverythingScreen(
                        tracks = tracks,
                        albums = albums,
                        artists = artists,
                        playlists = playlists,
                        smartPlaylists = smartLists,
                        recentSearches = recentSearches,
                        shuffleEnabled = state.shuffleEnabled,
                        isDark = darkNow,
                        actions = SearchEverythingActions(
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onNext = { viewModel.next() },
                            onPrevious = { viewModel.previous() },
                            onToggleShuffle = viewModel::toggleShuffle,
                            onCycleRepeat = viewModel::cycleRepeat,
                            onCycleAbLoop = viewModel::cycleAbLoop,
                            onSleepMinutes = viewModel::sleepIn,
                            onSleepEndOfSong = viewModel::sleepAtEndOfSong,
                            onCancelSleep = viewModel::cancelSleep,
                            onOpenLibrary = { navigateToLibrarySection(LibrarySection.SONGS) },
                            onOpenPlaylists = { navigateToLibrarySection(LibrarySection.PLAYLISTS) },
                            onOpenMoods = {
                                returnToDiscover = false
                                statsSection = StatsSection.MOODS
                                navigateToTab(BottomTab.STATS)
                            },
                            onOpenIdentify = {
                                returnToDiscover = false
                                navigateToTab(BottomTab.IDENTIFY)
                            },
                            onOpenDiscover = {
                                returnToDiscover = false
                                navigateToTab(BottomTab.DISCOVER)
                            },
                            onOpenStats = {
                                returnToDiscover = false
                                statsSection = StatsSection.STATS
                                navigateToTab(BottomTab.STATS)
                            },
                            onOpenDownload = { navigateToTab(BottomTab.DOWNLOADS) },
                            onOpenSettings = { settingsRoute = SettingsRoute.HOME },
                            onOpenTools = { showTools = true },
                            onFindDuplicates = { showDuplicates = true; viewModel.scanDuplicates() },
                            onToggleDarkLight = {
                                themeSettings.setMode(
                                    if (darkNow) com.exo.musicplayer.ui.theme.ThemeMode.LIGHT
                                    else com.exo.musicplayer.ui.theme.ThemeMode.DARK
                                )
                            },
                            onPlayAuto = { kind -> viewModel.playAuto(kind) },
                            onOpenPlaylist = { id ->
                                openAuto = null
                                viewModel.showPlaylist(id)
                                librarySection = LibrarySection.PLAYLISTS
                                navigateToTab(BottomTab.LIBRARY)
                            },
                            onPlaySmart = { smart -> viewModel.playSmartPlaylist(smart) },
                            onOpenAlbum = { key ->
                                viewModel.openAlbum(key)
                                librarySection = LibrarySection.ALBUMS
                                navigateToTab(BottomTab.LIBRARY)
                            },
                            onOpenArtist = { key ->
                                viewModel.openArtist(key)
                                librarySection = LibrarySection.ARTISTS
                                navigateToTab(BottomTab.LIBRARY)
                            },
                            onPlayTrack = { track ->
                                val idx = tracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                viewModel.playFrom(tracks, idx)
                            },
                            onDownloadUrl = { url ->
                                download.setUrl(url)
                                download.download()
                                navigateToTab(BottomTab.DOWNLOADS)
                            },
                            onDownloadPlaylistUrl = { url ->
                                download.setUrl(url)
                                download.download(forceWholePlaylist = true)
                                navigateToTab(BottomTab.DOWNLOADS)
                            },
                            onImportPlaylistUrl = { url ->
                                viewModel.showPlaylist(null)
                                librarySection = LibrarySection.PLAYLISTS
                                navigateToTab(BottomTab.LIBRARY)
                                viewModel.importPlaylistLink(url, download::readPlaylistLink)
                            },
                            onIdentifyUrl = { url ->
                                recognition.setMode(SearchMode.LINK)
                                recognition.setQuery(url)
                                recognition.identifyLink(url)
                                navigateToTab(BottomTab.IDENTIFY)
                            },
                            onFilterLibrary = { q ->
                                viewModel.clearGroups()
                                viewModel.setView(LibraryView.SONGS)
                                viewModel.setQuery(q)
                                librarySection = LibrarySection.SONGS
                                navigateToTab(BottomTab.LIBRARY)
                            },
                            onIdentifyText = { q ->
                                recognition.setMode(SearchMode.NAME)
                                recognition.setArtist("")
                                recognition.setTitle(q)
                                recognition.searchByName()
                                navigateToTab(BottomTab.IDENTIFY)
                            },
                            onSearchYouTube = { q ->
                                recognition.setMode(SearchMode.YOUTUBE)
                                recognition.setQuery(q)
                                recognition.searchYouTube()
                                navigateToTab(BottomTab.IDENTIFY)
                            },
                            onRememberSearch = { q ->
                                viewModel.setQuery(q)
                                viewModel.rememberSearch()
                                viewModel.setQuery("")
                            },
                            onForgetSearches = viewModel::forgetSearches
                        ),
                        onClose = {
                            val popped = MobileNavHistory.decode(navHistoryEncoded).pop()
                            navHistoryEncoded = popped.encode()
                            tab = BottomTab.entries.firstOrNull { it.name == popped.current } ?: BottomTab.HOME
                        }
                    )

                    BottomTab.LIBRARY -> {
                        val detailOpen = ((librarySection == LibrarySection.SONGS ||
                            librarySection == LibrarySection.ALBUMS ||
                            librarySection == LibrarySection.ARTISTS) && openGroupPage != null) ||
                            (librarySection == LibrarySection.PLAYLISTS && (openPlaylist != null || openAuto != null))
                        var showAddMenu by remember { mutableStateOf(false) }
                        var jumpToPlayingTick by remember { mutableStateOf(0) }

                        Column(Modifier.fillMaxSize()) {
                            if (!detailOpen) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color.Transparent)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Library",
                                            color = uiTokens.textPrimary,
                                            fontSize = 26.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = (-0.5).sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            RefIconCircle(
                                                icon = Icons.Rounded.MyLocation,
                                                contentDescription = "Jump to playing song",
                                                active = currentTrack != null,
                                                enabled = currentTrack != null,
                                                onClick = {
                                                    val playing = currentTrack ?: return@RefIconCircle
                                                    librarySection = LibrarySection.SONGS
                                                    viewModel.setView(LibraryView.SONGS)
                                                    if (query.isNotBlank() && results.none { it.id == playing.id }) {
                                                        viewModel.setQuery("")
                                                    }
                                                    jumpToPlayingTick++
                                                },
                                                size = 36.dp,
                                                iconSize = 18.dp
                                            )
                                            RefIconCircle(
                                                icon = Icons.Rounded.Build,
                                                contentDescription = "Library tools",
                                                onClick = { showTools = true },
                                                size = 36.dp,
                                                iconSize = 18.dp
                                            )
                                            Box {
                                                RefIconCircle(
                                                    icon = Icons.Rounded.Add,
                                                    contentDescription = "Add music",
                                                    onClick = { showAddMenu = true },
                                                    size = 36.dp,
                                                    iconSize = 20.dp
                                                )
                                                DropdownMenu(
                                                    expanded = showAddMenu,
                                                    onDismissRequest = { showAddMenu = false }
                                                ) {
                                                    DropdownMenuItem(
                                                        text = { Text("Add audio files") },
                                                        onClick = {
                                                            showAddMenu = false
                                                            audioImportLauncher.launchOrExplain(AUDIO_MIME_TYPES, context)
                                                        }
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text("Import folder") },
                                                        onClick = {
                                                            showAddMenu = false
                                                            folderImportLauncher.launchOrExplain(null, context)
                                                        }
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text("Scan Downloads folder") },
                                                        onClick = {
                                                            showAddMenu = false
                                                            triggerDeviceScan(true)
                                                        }
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text("Scan all device audio") },
                                                        onClick = {
                                                            showAddMenu = false
                                                            triggerDeviceScan(false)
                                                        }
                                                    )
                                                }
                                            }
                                            RefIconCircle(
                                                icon = Icons.Rounded.Settings,
                                                contentDescription = "Settings",
                                                onClick = { settingsRoute = SettingsRoute.HOME },
                                                size = 36.dp,
                                                iconSize = 19.dp
                                            )
                                        }
                                    }

                                    LazyRow(
                                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(LibrarySection.entries, key = { it.name }) { sec ->
                                            RefPillChip(
                                                label = sec.label,
                                                selected = librarySection == sec,
                                                onClick = { navigateToLibrarySection(sec) }
                                            )
                                        }
                                    }
                                }
                            }

                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                librarySectionStateHolder.SaveableStateProvider(librarySection.name) {
                                when (librarySection) {
                                    LibrarySection.SONGS, LibrarySection.ALBUMS, LibrarySection.ARTISTS -> LibraryScreen(
                                        view = when (librarySection) {
                                            LibrarySection.ALBUMS -> LibraryView.ALBUMS
                                            LibrarySection.ARTISTS -> LibraryView.ARTISTS
                                            else -> LibraryView.SONGS
                                        },
                                        onViewChange = { newView ->
                                            viewModel.setView(newView)
                                            librarySection = when (newView) {
                                                LibraryView.SONGS -> LibrarySection.SONGS
                                                LibraryView.ALBUMS -> LibrarySection.ALBUMS
                                                LibraryView.ARTISTS -> LibrarySection.ARTISTS
                                            }
                                        },
                                        tracks = tracks,
                                        searchResults = results,
                                        query = query,
                                        recentSearches = recentSearches,
                                        sort = sort,
                                        albums = albums,
                                        artists = artists,
                                        albumSort = albumSort,
                                        artistSort = artistSort,
                                        openGroupPage = openGroupPage,
                                        currentTrackId = currentTrackId,
                                        isPlaying = isPlaying,
                                        selectedIds = selectedIds,
                                        onQueryChange = viewModel::setQuery,
                                        onRememberSearch = viewModel::rememberSearch,
                                        onForgetSearches = viewModel::forgetSearches,
                                        onSortChange = viewModel::setSort,
                                        onAlbumSortChange = viewModel::setAlbumSort,
                                        onArtistSortChange = viewModel::setArtistSort,
                                        onOpenAlbum = viewModel::openAlbum,
                                        onOpenArtist = viewModel::openArtist,
                                        onCloseGroup = viewModel::popGroup,
                                        onTogglePlayPause = viewModel::togglePlayPause,
                                        onPlayNext = { viewModel.playNext(it) },
                                        onAddToQueue = { viewModel.addToQueue(it) },
                                        onAddToPlaylist = { addingToPlaylist = it },
                                        onMergeGroups = viewModel::mergeGroups,
                                        onClearDuplicates = { scopeTracks ->
                                            showDuplicates = true
                                            viewModel.scanDuplicates(scopeTracks)
                                        },
                                        onAddFiles = { audioImportLauncher.launchOrExplain(AUDIO_MIME_TYPES, context) },
                                        onAddFolder = { folderImportLauncher.launchOrExplain(null, context) },
                                        onScanDownloads = { triggerDeviceScan(true) },
                                        onScanAllAudio = { triggerDeviceScan(false) },
                                        onOpenSearchEverything = { navigateToTab(BottomTab.SEARCH) },
                                        onOpenDownload = { navigateToTab(BottomTab.DOWNLOADS) },
                                        onOpenTools = { showTools = true },
                                        onOpenSettings = { settingsRoute = SettingsRoute.HOME },
                                        partyActive = partyState.connected,
                                        onOpenListeningParty = { showPartyDialog = true },
                                        onPlayFrom = { list, index -> viewModel.playFrom(list, index) },
                                        onShuffle = { list -> if (list.isNotEmpty()) viewModel.playFrom(list.shuffled(), 0) },
                                        onToggleSelect = { viewModel.toggleSelected(it.id) },
                                        onClearSelection = viewModel::clearSelection,
                                        onSelectAll = { viewModel.selectAll(it) },
                                        selection = SelectionActions(
                                            play = { viewModel.playSelected(visibleTracks) },
                                            playNext = { viewModel.playNextSelected(visibleTracks) },
                                            queue = { viewModel.queueSelected(visibleTracks) },
                                            favourite = { viewModel.favoriteSelected(visibleTracks) },
                                            playlist = { addingToPlaylist = viewModel.selectedTracks(visibleTracks) },
                                            edit = { viewModel.editSelection(visibleTracks) },
                                            fix = { viewModel.fixSelection(visibleTracks) },
                                            revert = { viewModel.revertSelected(visibleTracks) },
                                            share = {
                                                share(viewModel.selectedTracks(visibleTracks))
                                                viewModel.clearSelection()
                                            },
                                            zip = { viewModel.zipSelected(visibleTracks) },
                                            delete = {
                                                pendingDelete = viewModel.selectedTracks(visibleTracks)
                                                deleteSelection = true
                                            }
                                        ),
                                        showHeader = false,
                                        jumpToPlayingTick = jumpToPlayingTick
                                    )

                                    LibrarySection.PLAYLISTS -> {
                                        val open = openPlaylist
                                        val auto = openAuto
                                        when {
                                            open != null -> playlistStateHolder.SaveableStateProvider("pl:${open.id}") {
                                                PlaylistDetailScreen(
                                                    name = open.name,
                                                    note = null,
                                                    tracks = openPlaylistTracks,
                                                    currentTrackId = currentTrackId,
                                                    isPlaying = isPlaying,
                                                    onBack = { viewModel.showPlaylist(null) },
                                                    onPlayFrom = { index -> viewModel.playFrom(openPlaylistTracks, index) },
                                                    onShuffle = { viewModel.playFrom(openPlaylistTracks.shuffled(), 0) },
                                                    onRemove = { viewModel.removeFromPlaylist(open.id, it.id) }
                                                )
                                            }
                                            auto != null -> playlistStateHolder.SaveableStateProvider("auto:${auto.name}") {
                                                val songs = autoLists[auto].orEmpty()
                                                PlaylistDetailScreen(
                                                    name = auto.label,
                                                    note = auto.note,
                                                    tracks = songs,
                                                    currentTrackId = currentTrackId,
                                                    isPlaying = isPlaying,
                                                    onBack = { openAuto = null },
                                                    onPlayFrom = { index -> viewModel.playFromIntoLibrary(songs, index) },
                                                    onShuffle = { viewModel.playAuto(auto, shuffled = true) },
                                                    onRemove = null
                                                )
                                            }
                                            else -> playlistStateHolder.SaveableStateProvider("playlists_home") {
                                                PlaylistsScreen(
                                                playlists = playlists,
                                                autoLists = autoLists,
                                                smartLists = smartLists,
                                                smartCounts = smartCounts,
                                                prompt = genrePrompt,
                                                promptCount = promptCount,
                                                genres = genres,
                                                actions = PlaylistActions(
                                                    openPlaylist = { viewModel.showPlaylist(it.id) },
                                                    openAuto = { openAuto = it },
                                                    playPlaylist = { viewModel.playPlaylist(it.id) },
                                                    playAuto = { viewModel.playAuto(it) },
                                                    create = { viewModel.createPlaylist(it) },
                                                    rename = { playlist, name -> viewModel.renamePlaylist(playlist.id, name) },
                                                    delete = { viewModel.deletePlaylist(it.id) },
                                                    export = { playlist ->
                                                        viewModel.exportPlaylist(playlist) { name, text ->
                                                            pendingText = text
                                                            textExportLauncher.launchOrExplain("$name.txt", context)
                                                            true
                                                        }
                                                    },
                                                    zip = { viewModel.zipPlaylist(it) },
                                                    import = { playlistImportLauncher.launchOrExplain(arrayOf("text/*"), context) },
                                                    importLink = { linkingPlaylist = true },
                                                    setPrompt = viewModel::setGenrePrompt,
                                                    playPrompt = viewModel::playPrompt,
                                                    savePrompt = viewModel::savePromptAsPlaylist,
                                                    keepAsRule = { name, rule -> viewModel.createSmartPlaylist(name, rule) },
                                                    countRule = viewModel::countRule,
                                                    playSmart = { viewModel.playSmartPlaylist(it) },
                                                    deleteSmart = { viewModel.deleteSmartPlaylist(it.id) }
                                                )
                                            )
                                            }
                                        }
                                    }

                                    else -> Unit
                                }
                                }
                            }
                        }
                    }

                    BottomTab.DISCOVER -> {
                        val preview by recognition.preview.state.collectAsStateWithLifecycle()
                        val queued by download.queued.collectAsStateWithLifecycle()
                        val dlState by download.state.collectAsStateWithLifecycle()

                        fun hear(
                            key: String,
                            label: PreviewLabel,
                            found: () -> PreviewLabel? = { null },
                            address: suspend (String) -> String?
                        ) {
                            if (recognition.preview.state.value.videoId != key && isPlaying) viewModel.togglePlayPause()
                            recognition.preview.toggle(key, label, found, resolve = address)
                        }

                        DiscoverScreen(
                            viewModel = discover.browser,
                            forYou = discover.forYou,
                            preview = preview,
                            queued = queued,
                            download = dlState,
                            actions = DiscoverActions(
                                onPreview = { track ->
                                    hear(
                                        DiscoverBrowser.previewKey(track),
                                        PreviewLabel(track.title, track.artist, track.coverUrl)
                                    ) { track.previewUrl }
                                },
                                onSample = { artist ->
                                    val key = DiscoverBrowser.sampleKey(artist)
                                    hear(
                                        key,
                                        PreviewLabel(artist.name, "Finding a song…", artist.pictureUrl),
                                        found = {
                                            discover.browser.samples.value[key]?.let {
                                                PreviewLabel(it.title, it.artist, it.coverUrl ?: artist.pictureUrl)
                                            }
                                        }
                                    ) { discover.browser.sample(artist) }
                                },
                                onSampleGenre = { genre ->
                                    val key = DiscoverBrowser.genreSampleKey(genre)
                                    hear(
                                        key,
                                        PreviewLabel(genre, "Finding a song…"),
                                        found = {
                                            discover.browser.samples.value[key]?.let {
                                                PreviewLabel(it.title, "${it.artist} · $genre", it.coverUrl)
                                            }
                                        }
                                    ) { discover.browser.sampleGenre(genre) }
                                },
                                onDownload = { track ->
                                    download.enqueue(
                                        DiscoverBrowser.previewKey(track),
                                        DownloadRequest(null, track.artist, track.title, track.durationMs)
                                    )
                                },
                                onPreviewYouTube = { video ->
                                    if (recognition.preview.state.value.videoId != video.id && isPlaying) {
                                        viewModel.togglePlayPause()
                                    }
                                    recognition.previewYouTube(video)
                                },
                                onDownloadYouTube = { video ->
                                    download.enqueue(
                                        "yt:${video.id}",
                                        DownloadRequest(video.watchUrl, null, video.title, null)
                                    )
                                },
                                onStreamYouTube = { title, videos ->
                                    recognition.stream(
                                        StreamQueue.ofVideos(title, videos),
                                        pauseLibrary = { if (isPlaying) viewModel.togglePlayPause() }
                                    )
                                },
                                onOpenYouTubeSignIn = { signingInToYouTube = true },
                                onYouTube = { text ->
                                    recognition.setMode(SearchMode.YOUTUBE)
                                    recognition.setQuery(text)
                                    recognition.searchYouTube()
                                    returnToDiscover = true
                                    navigateToTab(BottomTab.IDENTIFY)
                                },
                                onOpenDownloads = { navigateToTab(BottomTab.DOWNLOADS) }
                            ),
                            safeguardEnabled = discoverArtistSafeguard,
                            onToggleSafeguard = discover::setSafeguardEnabled,
                            onHideArtist = { release ->
                                discover.hideArtistFromFresh(release.artistId, release.artist)
                            }
                        )
                    }

                    BottomTab.IDENTIFY -> {
                        val rmode by recognition.mode.collectAsStateWithLifecycle()
                        val openTab = recognition.tab(rmode)
                        val stage by openTab.stage.collectAsStateWithLifecycle()
                        val result by openTab.result.collectAsStateWithLifecycle()
                        val rquery by openTab.query.collectAsStateWithLifecycle()
                        val label by openTab.sourceLabel.collectAsStateWithLifecycle()
                        val rartist by recognition.artist.collectAsStateWithLifecycle()
                        val rtitle by recognition.title.collectAsStateWithLifecycle()
                        val youtubeResults by recognition.youtubeResults.collectAsStateWithLifecycle()
                        val youtubeStatus by recognition.youtubeStatus.collectAsStateWithLifecycle()
                        val preview by recognition.preview.state.collectAsStateWithLifecycle()

                        RecognitionScreen(
                            stage = stage,
                            result = result,
                            query = rquery,
                            sourceLabel = label,
                            onQueryChange = recognition::setQuery,
                            artist = rartist,
                            onArtistChange = recognition::setArtist,
                            title = rtitle,
                            onTitleChange = recognition::setTitle,
                            onSearch = recognition::runSearch,
                            mode = rmode,
                            onModeChange = recognition::setMode,
                            onPickVideo = { identifyVideoLauncher.launchOrExplain(VIDEO_MIME_TYPES, context) },
                            onPickAudio = { identifyAudioLauncher.launchOrExplain(AUDIO_MIME_TYPES, context) },
                            onFindInLibrary = { match ->
                                viewModel.setQuery(match.title)
                                viewModel.setView(LibraryView.SONGS)
                                librarySection = LibrarySection.SONGS
                                navigateToTab(BottomTab.LIBRARY)
                            },
                            onDownload = { match ->
                                download.downloadMatch(
                                    downloadUrl = match.downloadUrl,
                                    artist = match.artist,
                                    title = match.title,
                                    durationMs = match.durationMs
                                )
                                navigateToTab(BottomTab.DOWNLOADS)
                            },
                            youtubeResults = youtubeResults,
                            youtubeStatus = youtubeStatus,
                            preview = preview,
                            onPreviewYouTube = recognition::previewYouTube,
                            onStreamAll = { recognition.streamResults { if (isPlaying) viewModel.togglePlayPause() } },
                            onDownloadYouTube = { video ->
                                download.downloadMatch(
                                    downloadUrl = video.watchUrl,
                                    artist = null,
                                    title = video.title,
                                    durationMs = null
                                )
                                recognition.stopPreview()
                                navigateToTab(BottomTab.DOWNLOADS)
                            },
                            onDownloadMany = { matches, videos ->
                                download.downloadAll(
                                    matches.map { DownloadRequest(it.downloadUrl, it.artist, it.title, it.durationMs) } +
                                        videos.map { DownloadRequest(it.watchUrl, null, it.title, null) }
                                )
                                recognition.stopPreview()
                                navigateToTab(BottomTab.DOWNLOADS)
                            },
                            onCopy = { match ->
                                copyToClipboard(context, match.display)
                                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }

                    BottomTab.STATS -> {
                        Column(Modifier.fillMaxSize()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StatsSection.entries.forEach { sec ->
                                    RefPillChip(
                                        label = sec.label,
                                        selected = statsSection == sec,
                                        onClick = { statsSection = sec }
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                RefIconCircle(
                                    icon = Icons.Rounded.Settings,
                                    contentDescription = "Settings",
                                    onClick = { settingsRoute = SettingsRoute.HOME },
                                    size = 36.dp,
                                    iconSize = 19.dp
                                )
                            }
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(0.6.dp)
                                    .background(uiTokens.hairline)
                            )
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                statsStateHolder.SaveableStateProvider(statsSection.name) {
                                when (statsSection) {
                                    StatsSection.STATS -> StatsScreen(
                                        totalListenedMs = totalMs,
                                        totalPlays = totalPlays,
                                        distinctTracks = distinctPlayed,
                                        topTracks = topTracks,
                                        topThisWeek = topThisWeek,
                                        favorites = favorites,
                                        byHour = byHour,
                                        byWeather = byWeather,
                                        currentTrackId = currentTrackId,
                                        onPlayTrack = { list, index -> viewModel.playFromIntoLibrary(list, index) }
                                    )
                                    StatsSection.MOODS -> MoodsScreen(
                                        state = mood,
                                        currentTrackId = currentTrackId,
                                        isPlaying = isPlaying,
                                        onRequestPermission = { locationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
                                        onRefresh = { viewModel.refreshMood(force = true) },
                                        onPlayMix = viewModel::playMood,
                                        onPlayFrom = { index ->
                                            (mood as? MoodState.Ready)?.let { viewModel.playFromIntoLibrary(it.tracks, index) }
                                        }
                                    )
                                }
                                }
                            }
                        }
                    }

                    BottomTab.DOWNLOADS -> {
                        val dlState by download.state.collectAsStateWithLifecycle()
                        val dlEntries by download.entries.collectAsStateWithLifecycle()
                        val dlUrl by download.url.collectAsStateWithLifecycle()
                        val dlQuality by download.quality.collectAsStateWithLifecycle()
                        val dlFormat by context.musicApp.prefs.downloadFormat.collectAsStateWithLifecycle()
                        val dlEmbedArt by context.musicApp.prefs.downloadEmbedArt.collectAsStateWithLifecycle()
                        val dlCutNonMusic by context.musicApp.prefs.cutNonMusic.collectAsStateWithLifecycle()
                        val dlPlaylist by context.musicApp.prefs.downloadPlaylist.collectAsStateWithLifecycle()

                        DownloadScreen(
                            state = dlState,
                            entries = dlEntries,
                            url = dlUrl,
                            onUrlChange = download::setUrl,
                            onDownload = { download.download() },
                            quality = dlQuality,
                            onQualityChange = download::setQuality,
                            format = DownloadFormat.fromName(dlFormat),
                            onFormatChange = { context.musicApp.prefs.setDownloadFormat(it.name) },
                            embedArt = dlEmbedArt,
                            onEmbedArtChange = context.musicApp.prefs::setDownloadEmbedArt,
                            cutNonMusic = dlCutNonMusic,
                            onCutNonMusicChange = context.musicApp.prefs::setCutNonMusic,
                            downloadPlaylist = dlPlaylist,
                            onDownloadPlaylistChange = context.musicApp.prefs::setDownloadPlaylist,
                            onRetryEntry = download::retryEntry,
                            onClearFinished = download::clearFinished,
                            onCancel = download::cancel,
                            onUpdate = download::update,
                            onBack = { tab = BottomTab.HOME },
                            showBack = false,
                            soundCloudFallback = dlScFallback,
                            onSoundCloudFallbackChange = context.musicApp.prefs::setSoundCloudFallbackForYouTube,
                            youtubeSignedIn = youtubeSignedIn,
                            onSignInToYouTube = { signingInToYouTube = true }
                        )
                    }
                }
                }
            }
        }

        // ---- Overlays ---------------------------------------------------------

        // Rendered above the Scaffold, so it applies system-bar insets itself.
        AnimatedVisibility(
            visible = playerOpen,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut()
        ) {
            PlayerScreen(
                track = currentTrack,
                state = state,
                queue = queue,
                lyrics = lyrics,
                lyricLines = lyricLines,
                lyricsBusy = lyricsBusy,
                lyricsMessage = lyricsMessage,
                fx = audioFx,
                fxRemembered = fxRemembered,
                outputs = audioOutputs,
                selectedOutputs = selectedOutputs,
                mirrorOutputs = mirrorOutputs,
                sleep = sleep,
                onCollapse = { playerOpen = false },
                onTogglePlayPause = viewModel::togglePlayPause,
                onNext = { viewModel.next() },
                onPrevious = { viewModel.previous() },
                onSeek = viewModel::seekToFraction,
                onToggleShuffle = viewModel::toggleShuffle,
                onCycleRepeat = viewModel::cycleRepeat,
                onCycleAbLoop = viewModel::cycleAbLoop,
                onToggleFavorite = { currentTrack?.let { viewModel.toggleFavorite(it) } },
                onRate = { stars -> currentTrack?.let { viewModel.setRating(it, stars) } },
                onSleep = viewModel::sleepIn,
                onSleepEndOfSong = viewModel::sleepAtEndOfSong,
                onCancelSleep = viewModel::cancelSleep,
                onFetchLyrics = { viewModel.fetchLyrics(force = true) },
                onSaveLyrics = { viewModel.saveLyrics(it) },
                onDeleteLyrics = { viewModel.deleteLyrics() },
                lyricsExtras = LyricsExtras(
                    offsetMs = lyricsOffset,
                    translation = lyricsTranslation,
                    translating = lyricsTranslating,
                    note = lyricsTranslationNote,
                    onNudge = viewModel::nudgeLyrics,
                    onResetOffset = viewModel::resetLyricsOffset,
                    onTranslate = viewModel::translateLyrics,
                    onTryAnotherSource = viewModel::tryAnotherLyricsSource,
                    onSearchCustom = viewModel::searchLyricsCustom,
                    initialSearchTitle = currentTrack?.title.orEmpty(),
                    initialSearchArtist = currentTrack?.artist.orEmpty(),
                    speed = lyricsSpeed,
                    onSpeedChange = viewModel::setLyricsSpeed,
                    onResetSpeed = viewModel::resetLyricsSpeed,
                    availableProviders = viewModel.lyricsProviders.filter {
                        it !in lyricsProvidersOff && (it != "Musixmatch" || musixmatchToken.isNotBlank())
                    },
                    onCheckProvider = viewModel::fetchLyricsFromProvider
                ),
                fxControls = FxControls(
                    onPreset = viewModel::applyFxPreset,
                    onSpeed = viewModel::setFxSpeed,
                    onPitch = viewModel::setFxPitch,
                    onReverbEnabled = viewModel::setReverbEnabled,
                    onReverbRoom = viewModel::setReverbRoom,
                    onReverbAmount = viewModel::setReverbAmount,
                    onDrive = viewModel::setFxDrive,
                    onCharacter = viewModel::setFxCharacter,
                    onStemMix = viewModel::setStemMix,
                    onEqEnabled = viewModel::setEqEnabled,
                    onEqBand = viewModel::setEqBand,
                    onEqFlat = viewModel::flattenEq,
                    onEqPreset = viewModel::applyEqPreset,
                    onReset = viewModel::resetFx,
                    onRemember = viewModel::rememberFxForSong,
                    onForget = viewModel::forgetFxForSong,
                    onPickOutput = viewModel::pickOutput,
                    onMirrorOutputs = viewModel::setMirrorOutputs
                ),
                queueControls = QueueControls(
                    onJump = viewModel::jumpToQueueIndex,
                    onMove = viewModel::moveInQueue,
                    onRemove = viewModel::removeFromQueue,
                    onClear = viewModel::clearQueue
                )
            )
        }

        // Settings overlay (full screen)

        AnimatedVisibility(
            visible = settingsRoute != null,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut()
        ) {
            Surface(
                color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.fillMaxSize()
            ) {
                Box(Modifier.fillMaxSize()) {
                    if (starry) ScreenBackdrop()
                    Box(Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime))) {
                        settingsStateHolder.SaveableStateProvider(settingsRoute?.name ?: "HOME") {
                        when (settingsRoute) {
                            SettingsRoute.APPEARANCE -> AppearanceScreen(
                                theme = theme,
                                onBack = { settingsRoute = SettingsRoute.HOME },
                                onPalette = themeSettings::setPalette,
                                onMode = themeSettings::setMode,
                                onDynamic = themeSettings::setDynamicColor,
                                onCoverColours = themeSettings::setCoverColours,
                                onBackdrop = themeSettings::setBackdrop,
                                onReactiveMode = themeSettings::setReactiveMode,
                                onReactiveIntensity = themeSettings::setReactiveIntensity,
                                onWallpaper = themeSettings::setWallpaper,
                                onClearWallpaper = themeSettings::clearWallpaper,
                                onWallpaperDim = themeSettings::setWallpaperDim,
                                onLyricsActive = themeSettings::setLyricsActive,
                                onLyricsInactive = themeSettings::setLyricsInactive,
                                onEditColours = { settingsRoute = SettingsRoute.THEME_EDITOR },
                                advancedMode = advancedMode,
                                userDisplayName = userDisplayName,
                                userAvatarFile = context.musicApp.prefs.userAvatarFile,
                                userAvatarVersion = userAvatarVersion,
                                onUserDisplayName = context.musicApp.prefs::setUserDisplayName,
                                onPickAvatar = context.musicApp.prefs::setUserAvatar,
                                onClearAvatar = context.musicApp.prefs::clearUserAvatar,
                                onChristmasThemeEnabled = themeSettings::setChristmasThemeEnabled
                            )

                            SettingsRoute.THEME_EDITOR -> com.exo.musicplayer.ui.settings.ThemeEditorScreen(
                                theme = theme,
                                onCustomTheme = themeSettings::setCustomTheme,
                                onBackdropColor = themeSettings::setBackdropColor,
                                onLyricsActive = themeSettings::setLyricsActive,
                                onLyricsInactive = themeSettings::setLyricsInactive,
                                onDone = { settingsRoute = SettingsRoute.APPEARANCE }
                            )

                            SettingsRoute.SOUND -> SoundScreen(
                                interruption = interruption,
                                onInterruption = viewModel::setInterruptionBehavior,
                                onPlayDuringCalls = viewModel::setPlayDuringCalls,
                                onDeviceConnect = viewModel::setDeviceConnect,
                                onDeviceDisconnect = viewModel::setDeviceDisconnect,
                                onBack = { settingsRoute = SettingsRoute.HOME }
                            )

                            else -> SettingsScreen(
                                values = SettingsValues(
                                    crossfadeSeconds = crossfade,
                                    levelling = levelling,
                                    sleepFade = sleepFade,
                                    stemSplitterEnabled = stemSplitterEnabled,
                                    lyricsTerm = lyricsTerm,
                                    lyricsPattern = lyricsPattern,
                                    coverProvider = coverProvider,
                                    coverProviders = viewModel.coverProviders,
                                    lyricsProviders = viewModel.lyricsProviders,
                                    lyricsProvidersOff = lyricsProvidersOff,
                                    musixmatchToken = musixmatchToken,
                                    coverProvidersOff = coverProvidersOff,
                                    downloadProxy = downloadProxy,
                                    youtubeSignedIn = youtubeSignedIn,
                                    soundCloudFallbackForYouTube = dlScFallback,
                                    update = update,
                                    backgroundAllowed = backgroundAllowed,
                                    oem = context.musicApp.compat.oem,
                                    diagnostics = diagnosticsReport,
                                    watchedFolders = watchedFolders,
                                    watchedScanBusy = watchedScanBusy,
                                    hasAudioPermission = hasAudioPermission,
                                    autoScanDownloads = autoScanDownloads,
                                    advancedMode = advancedMode,
                                    updateNotice = updateNoticeEnabled,
                                    autoDownloadUpdates = autoDownloadUpdates,
                                    discoverArtistSafeguard = discoverArtistSafeguard,
                                    hiddenDiscoverArtistsCount = discoverHiddenArtists.size
                                ),
                                actions = SettingsActions(
                                    onBack = { settingsRoute = null },
                                    onAppearance = { settingsRoute = SettingsRoute.APPEARANCE },
                                    onSound = { settingsRoute = SettingsRoute.SOUND },
                                    onOpenDownloads = {
                                        settingsRoute = null
                                        navigateToTab(BottomTab.DOWNLOADS)
                                    },
                                    onContact = { openTelegram(context) },
                                    onRiff = { openUrl(context, "https://github.com/rootscripts/riff") },
                                    onLucentAudio = { openUrl(context, "https://github.com/joshuadav86/Lucid") },
                                    onCrossfade = viewModel::setCrossfadeSeconds,
                                    onLevelling = viewModel::setLevelling,
                                    onSleepFade = viewModel::setSleepFade,
                                    onStemSplitterEnabled = viewModel::setStemSplitterEnabled,
                                    onLyricsTerm = viewModel::setLyricsTerm,
                                    onLyricsPattern = viewModel::setLyricsPattern,
                                    onCoverProvider = viewModel::setCoverProvider,
                                    onLyricsProviderOn = viewModel::setLyricsProviderOn,
                                    onMusixmatchToken = viewModel::setMusixmatchToken,
                                    onTestMusixmatchToken = viewModel::verifyMusixmatchToken,
                                    onCoverProviderOn = viewModel::setCoverProviderOn,
                                    onDownloadProxy = viewModel::setDownloadProxy,
                                    onYouTubeSignIn = { signingInToYouTube = true },
                                    onYouTubeCookieFile = { cookieFileLauncher.launchOrExplain(arrayOf("text/*", "*/*"), context) },
                                    onYouTubeSignOut = { context.musicApp.youtubeCookies.signOut() },
                                    onSoundCloudFallbackForYouTube = context.musicApp.prefs::setSoundCloudFallbackForYouTube,
                                    onAllowBackground = { BackgroundPlay.ask(context) },
                                    onOpenOemBattery = { context.musicApp.compat.openOemBatterySettings(context) },
                                    onRefreshDiagnostics = {
                                        backgroundAllowed = BackgroundPlay.allowed(context)
                                        diagnosticsReport = context.musicApp.compat.diagnostics()
                                    },
                                    onCopyDiagnostics = {
                                        val report = context.musicApp.compat.diagnostics()
                                        diagnosticsReport = report
                                        copyToClipboard(context, report.toPlainText())
                                        Toast.makeText(context, "System health report copied", Toast.LENGTH_SHORT).show()
                                    },
                                    onBackUp = {
                                        viewModel.backUp { text ->
                                            pendingText = text
                                            textExportLauncher.launchOrExplain("Lucense backup ${java.time.LocalDate.now()}.txt", context)
                                            true
                                        }
                                    },
                                    onRestore = { restoreLauncher.launchOrExplain(arrayOf("text/*"), context) },
                                    onSyncWithPc = {
                                        lanSyncStatus = null
                                        showLanSyncDialog = true
                                    },
                                    onOpenListeningParty = { showPartyDialog = true },
                                    onAddWatchedFolder = {
                                        watchFolderLauncher.launchOrExplain(null, context)
                                    },
                                    onRemoveWatchedFolder = { uri ->
                                        context.musicApp.watchedFolders.removeFolder(uri)
                                    },
                                    onScanWatchedFolders = {
                                        if (!watchedScanBusy) {
                                            watchedScanBusy = true
                                            context.musicApp.appScope.launch {
                                                val summary = context.musicApp.watchedFolders.scanAll(context.musicApp.importer)
                                                watchedScanBusy = false
                                                Toast.makeText(context, summary.describe(), Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    },
                                    onRequestAudioPermission = { triggerDeviceScan(true) },
                                    onScanDownloads = { triggerDeviceScan(true) },
                                    onScanAllAudio = { triggerDeviceScan(false) },
                                    onAutoScanDownloads = context.musicApp.prefs::setAutoScanDownloads,
                                    onCheckUpdate = { viewModel.checkForUpdate(manual = true) },
                                    onOpenUpdate = { openUrl(context, it) },
                                    onDownloadUpdate = {
                                        updateDismissedForSession = false
                                        viewModel.downloadUpdate()
                                    },
                                    onCancelUpdateDownload = viewModel::cancelUpdateDownload,
                                    onInstallUpdate = ::triggerInstallUpdate,
                                    onUpdateNotice = context.musicApp.prefs::setUpdateNotice,
                                    onAutoDownloadUpdates = context.musicApp.prefs::setAutoDownloadUpdates,
                                    onDiscoverArtistSafeguard = context.musicApp.prefs::setDiscoverArtistSafeguard,
                                    onClearHiddenDiscoverArtists = context.musicApp.prefs::clearHiddenDiscoverArtists,
                                    onAdvancedMode = context.musicApp.prefs::setAdvancedMode,
                                    onShareLogs = {
                                        if (!com.exo.musicplayer.util.AppLogs.share(context)) {
                                            Toast.makeText(context, "Couldn't export logs.", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            )
                        }
                        }
                    }
                }
            }
        }

        // ---- Dialogs ----------------------------------------------------------

        if (userDisplayName.isBlank() && !namePrompted) {
            var draftName by remember { mutableStateOf("") }
            val welcomeAvatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                if (uri != null) context.musicApp.prefs.setUserAvatar(uri)
            }
            AlertDialog(
                onDismissRequest = { context.musicApp.prefs.markNamePrompted() },
                title = { Text("Welcome to Lucense") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("What should we call you on Home? You can change your name or add a photo anytime in Appearance.")
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .clickable { welcomeAvatarPicker.launchOrExplain("image/*", context) },
                                contentAlignment = Alignment.Center
                            ) {
                                if (userAvatarVersion > 0L) {
                                    val req = remember(userAvatarVersion) {
                                        coil.request.ImageRequest.Builder(context)
                                            .data(context.musicApp.prefs.userAvatarFile)
                                            .memoryCacheKey("avatar-$userAvatarVersion")
                                            .diskCachePolicy(coil.request.CachePolicy.DISABLED)
                                            .build()
                                    }
                                    coil.compose.AsyncImage(
                                        model = req,
                                        contentDescription = "Profile photo",
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize().clip(androidx.compose.foundation.shape.CircleShape)
                                    )
                                } else {
                                    Icon(
                                        Icons.Rounded.Person,
                                        contentDescription = "Add photo",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            TextButton(onClick = { welcomeAvatarPicker.launchOrExplain("image/*", context) }) {
                                Text(if (userAvatarVersion > 0L) "Change photo" else "Add photo")
                            }
                        }
                        androidx.compose.material3.OutlinedTextField(
                            value = draftName,
                            onValueChange = { if (it.length <= 48) draftName = it },
                            singleLine = true,
                            label = { Text("Your name") },
                            placeholder = { Text("e.g. Ethan") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            context.musicApp.prefs.setUserDisplayName(draftName)
                            context.musicApp.prefs.markNamePrompted()
                        }
                    ) { Text("Continue") }
                },
                dismissButton = {
                    TextButton(onClick = { context.musicApp.prefs.markNamePrompted() }) { Text("Skip") }
                }
            )
        }

        // The first time music plays, once: battery saving is what stops it with the screen off.
        if (isPlaying && !backgroundAllowed && !backgroundAsked) {
            AlertDialog(
                onDismissRequest = { context.musicApp.prefs.setBackgroundAsked() },
                title = { Text("Keep the music playing?") },
                text = {
                    Text(
                        "To save battery, Android can stop Lucense once the screen is off, and on many phones " +
                            "that cuts the music off mid-song. Let Lucense run in the background and it won't. " +
                            "You can change this later in Settings."
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        context.musicApp.prefs.setBackgroundAsked()
                        BackgroundPlay.ask(context)
                    }) { Text("Allow") }
                },
                dismissButton = {
                    TextButton(onClick = { context.musicApp.prefs.setBackgroundAsked() }) { Text("Not now") }
                }
            )
        }

        // Riff's playlist migration: a list from another service, by its link.
        if (linkingPlaylist) {
            val reading by viewModel.readingLink.collectAsStateWithLifecycle()
            var link by remember { mutableStateOf("") }
            var asked by remember { mutableStateOf(false) }
            // Once it has been read, the review (or the reason it couldn't be) takes over.
            LaunchedEffect(reading) { if (asked && !reading) linkingPlaylist = false }
            AlertDialog(
                onDismissRequest = { if (!reading) linkingPlaylist = false },
                title = { Text("Playlist from a link") },
                text = {
                    Column {
                        Text(
                            "A Spotify, Apple Music, YouTube or SoundCloud playlist or album. Only the list " +
                                "is read; songs you have are linked up and the rest can be downloaded.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = link,
                            onValueChange = { link = it },
                            placeholder = { Text("Paste the share link") },
                            singleLine = true,
                            enabled = !reading,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (reading) {
                            Spacer(Modifier.height(12.dp))
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text("Reading the list…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            asked = true
                            viewModel.importPlaylistLink(link) { download.readPlaylistLink(it) }
                        },
                        enabled = link.isNotBlank() && !reading
                    ) { Text("Read it") }
                },
                dismissButton = {
                    TextButton(onClick = { linkingPlaylist = false }, enabled = !reading) { Text("Cancel") }
                }
            )
        }

        playlistImport?.let { pending ->
            AlertDialog(
                onDismissRequest = { viewModel.dismissImport() },
                title = { Text("\"${pending.name}\"") },
                text = {
                    Column {
                        Text(
                            "${pending.matched.size} of ${counted(pending.total, "track")} are already " +
                                "on this device, and are linked up. The missing ones can be downloaded: " +
                                "each is found on YouTube by its name, artist and length, and joins the " +
                                "playlist as it arrives."
                        )
                        if (pending.missing.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Text("Missing", style = MaterialTheme.typography.labelLarge)
                            pending.missing.take(6).forEach {
                                Text(it.display, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            }
                            if (pending.missing.size > 6) {
                                Text("and ${pending.missing.size - 6} more", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                },
                confirmButton = {
                    Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                        if (pending.missing.isNotEmpty()) {
                            TextButton(onClick = {
                                viewModel.confirmImport(pending) { playlistId ->
                                    download.downloadAll(
                                        pending.missing.map {
                                            DownloadRequest(null, it.artist, it.title, it.durationMs.takeIf { ms -> ms > 0 })
                                        },
                                        intoPlaylist = playlistId
                                    )
                                }
                            }) { Text("Add, and download the ${pending.missing.size} missing") }
                        }
                        TextButton(
                            onClick = { viewModel.confirmImport(pending) },
                            enabled = pending.matched.isNotEmpty()
                        ) { Text("Add ${pending.matched.size} ${if (pending.matched.size == 1) "track" else "tracks"}") }
                        // A list from a link can be played online as it is, without keeping anything.
                        viewModel.linkPlaylistFor(pending)?.let { playlist ->
                            TextButton(onClick = {
                                recognition.stream(StreamQueue.ofPlaylist(playlist)) { if (isPlaying) viewModel.togglePlayPause() }
                                viewModel.dismissImport()
                            }) { Text("Stream it") }
                        }
                    }
                },
                dismissButton = { TextButton(onClick = { viewModel.dismissImport() }) { Text("Cancel") } }
            )
        }

        if (archiveState.running || archiveState.note != null) {
            AlertDialog(
                onDismissRequest = { if (!archiveState.running) viewModel.dismissArchive() },
                title = { Text(if (archiveState.running) "Zipping" else "Zip and ship") },
                text = {
                    Column {
                        if (archiveState.running) {
                            LinearProgressIndicator(
                                progress = { archiveState.fraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(archiveState.current, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                        archiveState.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        // The path is the whole point, so it is spelled out rather
                        // than left for the user to hunt for.
                        archiveState.file?.let { file ->
                            Spacer(Modifier.height(10.dp))
                            Text("Saved to", style = MaterialTheme.typography.labelMedium)
                            Text(
                                file.parent ?: file.absolutePath,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(file.name, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    val file = archiveState.file
                    if (archiveState.running) {
                        TextButton(onClick = { viewModel.cancelArchive() }) { Text("Stop") }
                    } else if (file != null) {
                        TextButton(onClick = {
                            val uri = runCatching {
                                androidx.core.content.FileProvider.getUriForFile(
                                    context, context.packageName + ".shared", file
                                )
                            }.getOrNull()
                            if (uri == null) {
                                Toast.makeText(context, "Couldn't share that file.", Toast.LENGTH_SHORT).show()
                            } else {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/zip"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    putExtra(Intent.EXTRA_SUBJECT, file.name)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(send, "Send archive"))
                            }
                        }) { Text("Ship it") }
                    } else {
                        TextButton(onClick = { viewModel.dismissArchive() }) { Text("Close") }
                    }
                },
                dismissButton = if (archiveState.running) null else {
                    { TextButton(onClick = { viewModel.dismissArchive() }) { Text("Close") } }
                }
            )
        }

        if (addingToPlaylist.isNotEmpty()) {
            val chosen = addingToPlaylist
            AddToPlaylistDialog(
                playlists = playlists,
                onDismiss = { addingToPlaylist = emptyList() },
                onPick = { playlistId ->
                    if (chosen.size == 1) viewModel.addToPlaylist(playlistId, chosen.first().id)
                    else viewModel.addSelectedToPlaylist(playlistId, chosen)
                    addingToPlaylist = emptyList()
                },
                onCreate = { name ->
                    viewModel.createPlaylist(name, chosen.map { it.id })
                    viewModel.clearSelection()
                    addingToPlaylist = emptyList()
                }
            )
        }

        if (pendingDelete.isNotEmpty()) {
            val targets = pendingDelete
            val clearSel = deleteSelection
            ConfirmDeleteDialog(
                tracks = targets,
                onRemoveKeepFile = {
                    viewModel.removeFromLibraryExcluding(targets, clearSelection = clearSel)
                    pendingDelete = emptyList()
                    deleteSelection = false
                },
                onDeleteFromFiles = {
                    pendingDelete = emptyList()
                    deleteSelection = false
                    startDeleteFromFiles(targets, clearSel)
                },
                onDismiss = {
                    pendingDelete = emptyList()
                    deleteSelection = false
                }
            )
        }

        if (showTools) {
            LibraryToolsSheet(
                trackCount = tracks.size,
                counts = toolCounts,
                job = job?.takeIf { it.label != MainViewModel.FIX_LABEL },
                onRun = { tool, redo, names, tags -> viewModel.runTool(tool, redo, names, tags) },
                onStop = viewModel::cancelJob,
                onDismissJob = viewModel::dismissJob,
                onDuplicates = {
                    showTools = false
                    showDuplicates = true
                    viewModel.scanDuplicates()
                },
                onZip = {
                    showTools = false
                    viewModel.zipLibrary()
                },
                onDismiss = { showTools = false }
            )
        }

        if (fixTargets.isNotEmpty()) {
            FixDialog(
                targets = fixTargets,
                job = job,
                onRun = { tags, genresToo, lyricsToo -> viewModel.runFix(tags, genresToo, lyricsToo) },
                onStop = viewModel::cancelJob,
                onDismiss = {
                    // Closing after a run is done with those songs; Cancel
                    // before one keeps them picked, for a second go.
                    val ran = job != null
                    viewModel.dismissFix()
                    if (ran) viewModel.clearSelection()
                }
            )
        }

        if (showDuplicates) {
            DuplicatesDialog(
                groups = duplicates,
                scanning = duplicateScanning,
                listening = duplicateListening,
                onRemove = { chosen ->
                    viewModel.removeDuplicates(chosen)
                    showDuplicates = false
                },
                onDismiss = {
                    showDuplicates = false
                    viewModel.clearDuplicates()
                }
            )
        }

        bulk?.let { progress ->
            BulkImportDialog(progress = progress, onCancel = { viewModel.cancelBulkImport() })
        }

        if (showLanSyncDialog) {
            AlertDialog(
                onDismissRequest = { if (!lanSyncBusy) showLanSyncDialog = false },
                title = { Text("Sync with Lucense Desktop") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "On your PC, open Settings → About → Start LAN Sync, then enter the address and 6-digit PIN shown there.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = lanSyncAddress,
                            onValueChange = { lanSyncAddress = it.trim() },
                            label = { Text("PC Address (IP:port)") },
                            placeholder = { Text("192.168.1.42:54321") },
                            singleLine = true,
                            enabled = !lanSyncBusy
                        )
                        OutlinedTextField(
                            value = lanSyncPin,
                            onValueChange = { lanSyncPin = it.filter { ch -> ch.isDigit() }.take(6) },
                            label = { Text("6-digit PIN") },
                            placeholder = { Text("123456") },
                            singleLine = true,
                            enabled = !lanSyncBusy
                        )
                        lanSyncStatus?.let { status ->
                            Text(status, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !lanSyncBusy && lanSyncAddress.contains(':') && lanSyncPin.length == 6,
                        onClick = {
                            lanSyncPrefs.edit().putString("last_address", lanSyncAddress).apply()
                            lanSyncBusy = true
                            lanSyncStatus = "Syncing…"
                            viewModel.syncWithPc(lanSyncAddress, lanSyncPin) { res ->
                                lanSyncBusy = false
                                res.onSuccess { summary ->
                                    lanSyncStatus = summary.describe()
                                    Toast.makeText(context, summary.describe(), Toast.LENGTH_LONG).show()
                                }.onFailure { err ->
                                    lanSyncStatus = err.message ?: "Could not reach PC."
                                }
                            }
                        }
                    ) { Text(if (lanSyncBusy) "Syncing…" else "Sync") }
                },
                dismissButton = {
                    TextButton(
                        enabled = !lanSyncBusy,
                        onClick = { showLanSyncDialog = false }
                    ) { Text("Close") }
                }
            )
        }

        if (showPartyDialog) {
            val savedPartyAddr = remember {
                lanSyncPrefs.getString("last_party_address", "").orEmpty()
                    .ifBlank { lanSyncPrefs.getString("last_address", "").orEmpty() }
            }
            ListeningPartyDialog(
                state = partyState,
                initialAddress = savedPartyAddr,
                discovered = partyDiscovered,
                scanning = partyScanning,
                onScan = {
                    if (!partyScanning) {
                        partyScanning = true
                        viewModel.scanListeningParties { found ->
                            partyDiscovered = found
                            partyScanning = false
                        }
                    }
                },
                onJoin = { addr, pin, name ->
                    lanSyncPrefs.edit().putString("last_party_address", addr.trim()).apply()
                    viewModel.joinListeningParty(addr, pin, name)
                },
                onCommand = { action, posMs -> viewModel.sendPartyCommand(action, posMs) },
                onResync = { viewModel.resyncListeningParty() },
                onLeave = { viewModel.leaveListeningParty() },
                onDismiss = { showPartyDialog = false }
            )
        }

        if (signingInToYouTube) {
            YouTubeSignInScreen(context.musicApp.youtubeCookies) {
                signingInToYouTube = false
                if (context.musicApp.youtubeCookies.signedIn.value) {
                    discover.forYou.open()
                    Toast.makeText(context, "Signed in: downloads go as your YouTube account.", Toast.LENGTH_LONG).show()
                }
            }
        }

        trimming?.let { track ->
            val trimmer = remember { TrackTrimmer(context.applicationContext) }
            val activeFx = audioFx
            val hasActiveFx = !activeFx.isDefault
            TrimScreen(
                track = track,
                preview = recognition.preview,
                onPausePlayer = { if (isPlaying) viewModel.togglePlayPause() },
                effectsOn = hasActiveFx,
                effectsLabel = if (hasActiveFx) TrackTrimmer.describeFx(activeFx) else "",
                onSave = { start, end, bake ->
                    trimmer.save(track, start, end, fx = if (bake) activeFx else null)
                },
                onClose = { trimming = null }
            )
        }

        editTarget?.let { track ->
            EditTrackDialog(
                track = track,
                onSave = { title, artist, album, year, genre ->
                    viewModel.saveTrackDetails(track, title, artist, album, year, genre)
                },
                onRevert = { viewModel.revertTrackToFile(track) },
                onDismiss = { viewModel.dismissEdit() }
            )
        }

        if (editMany.isNotEmpty()) {
            EditManyDialog(
                targets = editMany,
                onApply = viewModel::applyToMany,
                onDismiss = viewModel::dismissEditMany
            )
        }

        rateTarget?.let { track ->
            RateDialog(
                track = track,
                onRate = { stars ->
                    viewModel.setRating(track, stars)
                    viewModel.rate(null)
                },
                onDismiss = { viewModel.rate(null) }
            )
        }

        tagTarget?.let { track ->
            FixTagsDialog(
                track = track,
                busy = tagBusy,
                result = tagResult,
                onApply = { viewModel.applyTagMatch(it) },
                onDismiss = { viewModel.dismissFixTags() }
            )
        }
    }

    // Of the handlers that are enabled, the one declared last gets the press.
    val navHistory = MobileNavHistory.decode(navHistoryEncoded)
    BackHandler(enabled = navHistory.canPop || tab != BottomTab.HOME) {
        if (returnToDiscover && tab == BottomTab.IDENTIFY) {
            returnToDiscover = false
            val popped = navHistory.pop()
            navHistoryEncoded = popped.encode()
            tab = BottomTab.DISCOVER
        } else if (navHistory.canPop) {
            val popped = navHistory.pop()
            navHistoryEncoded = popped.encode()
            tab = BottomTab.entries.firstOrNull { it.name == popped.current } ?: BottomTab.HOME
            returnToDiscover = false
        } else {
            tab = BottomTab.HOME
            navHistoryEncoded = MobileNavHistory().encode()
            returnToDiscover = false
        }
    }
    BackHandler(enabled = tab == BottomTab.LIBRARY && librarySection != LibrarySection.SONGS) {
        librarySection = LibrarySection.SONGS
        returnToDiscover = false
    }
    BackHandler(enabled = tab == BottomTab.STATS && statsSection != StatsSection.STATS) {
        statsSection = StatsSection.STATS
    }
    BackHandler(
        enabled = tab == BottomTab.LIBRARY &&
            librarySection == LibrarySection.PLAYLISTS &&
            (openPlaylist != null || openAuto != null)
    ) {
        viewModel.showPlaylist(null)
        openAuto = null
    }
    BackHandler(
        enabled = tab == BottomTab.DISCOVER &&
            discoverStack.size > 1
    ) { discover.browser.back() }
    BackHandler(enabled = playerOpen) { playerOpen = false }
    BackHandler(enabled = settingsRoute != null) {
        settingsRoute = when (settingsRoute) {
            SettingsRoute.HOME -> null
            SettingsRoute.THEME_EDITOR -> SettingsRoute.APPEARANCE
            else -> SettingsRoute.HOME
        }
    }
}

@Composable
private fun LucenseBottomDock(
    activeTab: BottomTab,
    translucent: Boolean,
    onSelect: (BottomTab) -> Unit
) {
    val tokens = LocalUiTokens.current
    val container = tokens.canvas.copy(
        alpha = if (translucent) 0.88f else 0.94f
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(container)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.6.dp)
                .background(tokens.hairline)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomTab.entries.forEach { entry ->
                val selected = activeTab == entry
                val contentColor by animateColorAsState(
                    targetValue = if (selected) {
                        tokens.accent
                    } else {
                        tokens.textPrimary.copy(alpha = 0.45f)
                    },
                    animationSpec = tween(160),
                    label = "dockFg"
                )
                val iconScale by animateFloatAsState(
                    targetValue = if (selected) 1.06f else 0.95f,
                    animationSpec = spring(dampingRatio = 0.58f, stiffness = 440f),
                    label = "dockIconScale"
                )
                val interaction = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = { onSelect(entry) }
                        )
                        .padding(top = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = entry.icon,
                        contentDescription = entry.label,
                        tint = contentColor,
                        modifier = Modifier
                            .size(21.dp)
                            .graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                            }
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = entry.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            lineHeight = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            letterSpacing = (-0.1).sp
                        ),
                        color = contentColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private data class PendingOsFileDelete(
    val tracks: List<Track>,
    val activeUri: Uri? = null,
    val mediaStoreUris: List<Uri> = emptyList(),
    val remainingMediaStoreUris: List<Uri> = emptyList(),
    val safUris: List<Uri> = emptyList(),
    val deletedMediaCount: Int = 0,
    val clearSelection: Boolean = false
)

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText("Song", text))
}

/**
 * Some providers report audio documents as octet-stream, so the picker asks for
 * that too; TrackImporter rejects anything that isn't really audio.
 */
private val AUDIO_MIME_TYPES = arrayOf("audio/*", "application/ogg", "application/octet-stream")
private val VIDEO_MIME_TYPES = arrayOf("video/*")
