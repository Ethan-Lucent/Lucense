package com.exo.musicplayer.data.prefs

import android.content.Context
import android.net.Uri
import com.exo.musicplayer.data.ProviderNotes
import com.exo.musicplayer.data.lyrics.MusixmatchLyricsProvider
import com.exo.musicplayer.data.lyrics.LyricsTerm
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** How the song list is ordered. The same nine, in the same directions, as on Windows. */
enum class LibrarySort(val label: String) {
    ARTIST("Artist"),
    TITLE("Title"),
    ALBUM("Album"),
    DURATION("Duration"),
    PLAYS("Times played"),
    LISTEN_TIME("Time listened"),
    ADDED("Date added"),
    RATING("Rating"),
    YEAR("Year");

    companion object {
        fun of(name: String?): LibrarySort = entries.firstOrNull { it.name == name } ?: TITLE
    }
}

/** What the Library tab shows: every song, or them gathered into albums or artists. */
enum class LibraryView(val label: String) {
    SONGS("Songs"),
    ALBUMS("Albums"),
    ARTISTS("Artists");

    companion object {
        fun of(name: String?): LibraryView = entries.firstOrNull { it.name == name } ?: SONGS
    }
}

/** How album and artist cards are ordered, as on Windows. */
enum class GroupSort(val label: String, val albums: Boolean = true, val artists: Boolean = true) {
    NAME("Name"),
    ARTIST("Artist", artists = false),
    TRACKS("Most songs"),
    YEAR("Newest", artists = false),
    ADDED("Recently added");

    companion object {
        fun of(name: String?, forAlbums: Boolean): GroupSort =
            entries.firstOrNull { it.name == name && (if (forAlbums) it.albums else it.artists) } ?: NAME
    }
}

/**
 * Everything the app remembers that isn't a song, a list, a theme or an
 * effect: how things are ordered, what was searched for, and how playback
 * behaves.
 *
 * Each value is written the moment it changes and read back by name on the
 * way in, so an option renamed later falls back to its default rather than
 * stopping the app from starting.
 */
class AppPrefs(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("lucense", Context.MODE_PRIVATE)

    private val _sort = MutableStateFlow(LibrarySort.of(prefs.getString(KEY_SORT, null)))
    val sort: StateFlow<LibrarySort> = _sort.asStateFlow()
    fun setSort(value: LibrarySort) = put(_sort, value) { putString(KEY_SORT, value.name) }

    private val _view = MutableStateFlow(LibraryView.of(prefs.getString(KEY_VIEW, null)))
    val view: StateFlow<LibraryView> = _view.asStateFlow()
    fun setView(value: LibraryView) = put(_view, value) { putString(KEY_VIEW, value.name) }

    private val _albumSort = MutableStateFlow(GroupSort.of(prefs.getString(KEY_ALBUM_SORT, null), true))
    val albumSort: StateFlow<GroupSort> = _albumSort.asStateFlow()
    fun setAlbumSort(value: GroupSort) = put(_albumSort, value) { putString(KEY_ALBUM_SORT, value.name) }

    private val _artistSort = MutableStateFlow(GroupSort.of(prefs.getString(KEY_ARTIST_SORT, null), false))
    val artistSort: StateFlow<GroupSort> = _artistSort.asStateFlow()
    fun setArtistSort(value: GroupSort) = put(_artistSort, value) { putString(KEY_ARTIST_SORT, value.name) }

    /** The bottom tab the app was on, by name. */
    private val _tab = MutableStateFlow(prefs.getString(KEY_TAB, null).orEmpty())
    val tab: StateFlow<String> = _tab.asStateFlow()
    fun setTab(value: String) = put(_tab, value) { putString(KEY_TAB, value) }

    /** The last eight things typed into the search box, newest first. */
    private val _searches = MutableStateFlow(
        prefs.getString(KEY_SEARCHES, null).orEmpty().split('\n').filter { it.isNotBlank() }
    )
    val searches: StateFlow<List<String>> = _searches.asStateFlow()

    fun rememberSearch(text: String) {
        val clean = text.trim()
        if (clean.length < 2) return
        val next = (listOf(clean) + _searches.value.filterNot { it.equals(clean, ignoreCase = true) })
            .take(MAX_SEARCHES)
        put(_searches, next) { putString(KEY_SEARCHES, next.joinToString("\n")) }
    }

    fun forgetSearches() = put(_searches, emptyList()) { remove(KEY_SEARCHES) }

    /** Seconds of overlap between songs; 0 is gapless with no overlap. */
    private val _crossfade = MutableStateFlow(prefs.getInt(KEY_CROSSFADE, 0))
    val crossfadeSeconds: StateFlow<Int> = _crossfade.asStateFlow()
    fun setCrossfadeSeconds(value: Int) =
        put(_crossfade, value.coerceIn(0, 12)) { putInt(KEY_CROSSFADE, value.coerceIn(0, 12)) }

    /** Whether measured songs are brought to the same loudness. */
    private val _levelling = MutableStateFlow(prefs.getBoolean(KEY_LEVELLING, true))
    val levelling: StateFlow<Boolean> = _levelling.asStateFlow()
    fun setLevelling(value: Boolean) = put(_levelling, value) { putBoolean(KEY_LEVELLING, value) }

    /** Fade the last half minute out when the sleep timer runs down. */
    private val _sleepFade = MutableStateFlow(prefs.getBoolean(KEY_SLEEP_FADE, true))
    val sleepFade: StateFlow<Boolean> = _sleepFade.asStateFlow()
    fun setSleepFade(value: Boolean) = put(_sleepFade, value) { putBoolean(KEY_SLEEP_FADE, value) }

    /** Experimental opt-in flag for the Stem Splitter in Effects (off by default). */
    private val _stemSplitterEnabled = MutableStateFlow(prefs.getBoolean(KEY_STEM_SPLITTER_ENABLED, false))
    val stemSplitterEnabled: StateFlow<Boolean> = _stemSplitterEnabled.asStateFlow()
    fun setStemSplitterEnabled(value: Boolean) = put(_stemSplitterEnabled, value) { putBoolean(KEY_STEM_SPLITTER_ENABLED, value) }

    /** Whether Lucense has asked once to be let off battery saving; it doesn't ask again. */
    private val _backgroundAsked = MutableStateFlow(prefs.getBoolean(KEY_BACKGROUND_ASKED, false))
    val backgroundAsked: StateFlow<Boolean> = _backgroundAsked.asStateFlow()
    fun setBackgroundAsked() = put(_backgroundAsked, true) { putBoolean(KEY_BACKGROUND_ASKED, true) }

    private val _lyricsTerm = MutableStateFlow(LyricsTerm.of(prefs.getString(KEY_LYRICS_TERM, null)))
    val lyricsTerm: StateFlow<LyricsTerm> = _lyricsTerm.asStateFlow()
    fun setLyricsTerm(value: LyricsTerm) = put(_lyricsTerm, value) { putString(KEY_LYRICS_TERM, value.name) }

    private val _lyricsPattern = MutableStateFlow(prefs.getString(KEY_LYRICS_PATTERN, null) ?: "{artist} {title}")
    val lyricsPattern: StateFlow<String> = _lyricsPattern.asStateFlow()
    fun setLyricsPattern(value: String) = put(_lyricsPattern, value) { putString(KEY_LYRICS_PATTERN, value) }

    /** The cover service asked first in bulk; blank asks them all in their usual order. */
    private val _coverProvider = MutableStateFlow(prefs.getString(KEY_COVER_PROVIDER, null).orEmpty())
    val coverProvider: StateFlow<String> = _coverProvider.asStateFlow()
    fun setCoverProvider(value: String) = put(_coverProvider, value) { putString(KEY_COVER_PROVIDER, value) }

    /** Lyrics services turned off in Settings, by name; one added later starts on. */
    private val _lyricsProvidersOff = MutableStateFlow(ProviderNotes.parse(prefs.getString(KEY_LYRICS_OFF, null)))
    val lyricsProvidersOff: StateFlow<Set<String>> = _lyricsProvidersOff.asStateFlow()
    fun setLyricsProvidersOff(value: Set<String>) =
        put(_lyricsProvidersOff, value) { putString(KEY_LYRICS_OFF, ProviderNotes.write(value)) }

    /** Optional personal Musixmatch usertoken; blank keeps Musixmatch inactive. */
    private val _musixmatchToken = MutableStateFlow(prefs.getString(KEY_MUSIXMATCH_TOKEN, null).orEmpty())
    val musixmatchToken: StateFlow<String> = _musixmatchToken.asStateFlow()
    fun setMusixmatchToken(value: String) {
        val clean = MusixmatchLyricsProvider.cleanToken(value)
        put(_musixmatchToken, clean) { putString(KEY_MUSIXMATCH_TOKEN, clean) }
    }

    /** One-shot guard so stale anonymous Musixmatch gibberish is purged once without wiping future user-token rows. */
    val musixmatchPurged: Boolean get() = prefs.getBoolean(KEY_MUSIXMATCH_PURGED, false)
    fun markMusixmatchPurged() = prefs.edit().putBoolean(KEY_MUSIXMATCH_PURGED, true).apply()

    /** Cover services turned off in Settings, by name. */
    private val _coverProvidersOff = MutableStateFlow(ProviderNotes.parse(prefs.getString(KEY_COVERS_OFF, null)))
    val coverProvidersOff: StateFlow<Set<String>> = _coverProvidersOff.asStateFlow()
    fun setCoverProvidersOff(value: Set<String>) =
        put(_coverProvidersOff, value) { putString(KEY_COVERS_OFF, ProviderNotes.write(value)) }

    /** A proxy for downloads only, as typed; blank sends them the way everything else goes. */
    private val _downloadProxy = MutableStateFlow(prefs.getString(KEY_DOWNLOAD_PROXY, null).orEmpty())
    val downloadProxy: StateFlow<String> = _downloadProxy.asStateFlow()
    fun setDownloadProxy(value: String) = put(_downloadProxy, value) { putString(KEY_DOWNLOAD_PROXY, value) }

    /** What downloads are saved as; see DownloadFormat. */
    private val _downloadFormat = MutableStateFlow(prefs.getString(KEY_DOWNLOAD_FORMAT, null) ?: "MP3")
    val downloadFormat: StateFlow<String> = _downloadFormat.asStateFlow()
    fun setDownloadFormat(value: String) = put(_downloadFormat, value) { putString(KEY_DOWNLOAD_FORMAT, value) }

    /** Whether SponsorBlock's non-music parts of music videos are cut from downloads. */
    private val _cutNonMusic = MutableStateFlow(prefs.getBoolean(KEY_CUT_NON_MUSIC, true))
    val cutNonMusic: StateFlow<Boolean> = _cutNonMusic.asStateFlow()
    fun setCutNonMusic(value: Boolean) = put(_cutNonMusic, value) { putBoolean(KEY_CUT_NON_MUSIC, value) }

    /** Whether cover art is embedded and looked up after download. */
    private val _downloadEmbedArt = MutableStateFlow(prefs.getBoolean(KEY_DOWNLOAD_EMBED_ART, true))
    val downloadEmbedArt: StateFlow<Boolean> = _downloadEmbedArt.asStateFlow()
    fun setDownloadEmbedArt(value: Boolean) = put(_downloadEmbedArt, value) { putBoolean(KEY_DOWNLOAD_EMBED_ART, value) }

    /** When a YouTube link comes from inside a playlist, download the whole playlist instead of one song. */
    private val _downloadPlaylist = MutableStateFlow(prefs.getBoolean(KEY_DOWNLOAD_PLAYLIST, false))
    val downloadPlaylist: StateFlow<Boolean> = _downloadPlaylist.asStateFlow()
    fun setDownloadPlaylist(value: Boolean) = put(_downloadPlaylist, value) { putBoolean(KEY_DOWNLOAD_PLAYLIST, value) }

    /** When YouTube refuses a download (VPN/bot check), automatically search & download from SoundCloud instead. */
    private val _soundCloudFallbackForYouTube = MutableStateFlow(prefs.getBoolean(KEY_SC_FALLBACK_FOR_YT, false))
    val soundCloudFallbackForYouTube: StateFlow<Boolean> = _soundCloudFallbackForYouTube.asStateFlow()
    fun setSoundCloudFallbackForYouTube(value: Boolean) =
        put(_soundCloudFallbackForYouTube, value) { putBoolean(KEY_SC_FALLBACK_FOR_YT, value) }

    /** Fullscreen lyrics over your own background (wallpaper, moving background) rather than the cover. */
    private val _lyricsOwnBackground = MutableStateFlow(prefs.getBoolean(KEY_LYRICS_OWN_BACKGROUND, false))
    val lyricsOwnBackground: StateFlow<Boolean> = _lyricsOwnBackground.asStateFlow()
    fun setLyricsOwnBackground(value: Boolean) = put(_lyricsOwnBackground, value) { putBoolean(KEY_LYRICS_OWN_BACKGROUND, value) }

    /** The download quality's name, kept like the format so it is there next time. */
    private val _downloadQuality = MutableStateFlow(prefs.getString(KEY_DOWNLOAD_QUALITY, null).orEmpty())
    val downloadQuality: StateFlow<String> = _downloadQuality.asStateFlow()
    fun setDownloadQuality(value: String) = put(_downloadQuality, value) { putString(KEY_DOWNLOAD_QUALITY, value) }

    /** Shows extra tuning options in Settings and Appearance; non-default values always stay visible. */
    private val _advancedMode = MutableStateFlow(prefs.getBoolean(KEY_ADVANCED_MODE, false))
    val advancedMode: StateFlow<Boolean> = _advancedMode.asStateFlow()
    fun setAdvancedMode(value: Boolean) = put(_advancedMode, value) { putBoolean(KEY_ADVANCED_MODE, value) }

    /** Whether a slim update card appears on the main screen when a newer version is published. */
    private val _updateNotice = MutableStateFlow(prefs.getBoolean(KEY_UPDATE_NOTICE, true))
    val updateNotice: StateFlow<Boolean> = _updateNotice.asStateFlow()
    fun setUpdateNotice(value: Boolean) = put(_updateNotice, value) { putBoolean(KEY_UPDATE_NOTICE, value) }

    /** A release version the user chose "Skip this version" on; never offered on the main card again. */
    private val _skippedUpdateVersion = MutableStateFlow(prefs.getString(KEY_SKIPPED_UPDATE, null).orEmpty())
    val skippedUpdateVersion: StateFlow<String> = _skippedUpdateVersion.asStateFlow()
    fun setSkippedUpdateVersion(value: String) =
        put(_skippedUpdateVersion, value) { putString(KEY_SKIPPED_UPDATE, value) }

    /** Whether Lucense quietly downloads and verifies new APKs on unmetered Wi-Fi. */
    private val _autoDownloadUpdates = MutableStateFlow(prefs.getBoolean(KEY_AUTO_DOWNLOAD_UPDATES, true))
    val autoDownloadUpdates: StateFlow<Boolean> = _autoDownloadUpdates.asStateFlow()
    fun setAutoDownloadUpdates(value: Boolean) =
        put(_autoDownloadUpdates, value) { putBoolean(KEY_AUTO_DOWNLOAD_UPDATES, value) }

    /** Whether we already ran the startup storage/audio permission prompt once. */
    private val _storagePermissionAsked = MutableStateFlow(prefs.getBoolean(KEY_STORAGE_ASKED, false))
    val storagePermissionAsked: StateFlow<Boolean> = _storagePermissionAsked.asStateFlow()
    fun markStoragePermissionAsked() = put(_storagePermissionAsked, true) { putBoolean(KEY_STORAGE_ASKED, true) }

    /** Automatically scan new audio files in Downloads on startup once storage permission is granted. */
    private val _autoScanDownloads = MutableStateFlow(prefs.getBoolean(KEY_AUTO_SCAN_DOWNLOADS, true))
    val autoScanDownloads: StateFlow<Boolean> = _autoScanDownloads.asStateFlow()
    fun setAutoScanDownloads(value: Boolean) =
        put(_autoScanDownloads, value) { putBoolean(KEY_AUTO_SCAN_DOWNLOADS, value) }

    /** Personalised name shown on Home ("Good morning, <name>") and optional first-launch prompt flag. */
    private val _userDisplayName = MutableStateFlow(prefs.getString(KEY_USER_DISPLAY_NAME, null).orEmpty())
    val userDisplayName: StateFlow<String> = _userDisplayName.asStateFlow()
    fun setUserDisplayName(value: String) {
        val clean = value.trim().take(48)
        put(_userDisplayName, clean) { putString(KEY_USER_DISPLAY_NAME, clean) }
    }

    private val _namePrompted = MutableStateFlow(prefs.getBoolean(KEY_NAME_PROMPTED, false))
    val namePrompted: StateFlow<Boolean> = _namePrompted.asStateFlow()
    fun markNamePrompted() = put(_namePrompted, true) { putBoolean(KEY_NAME_PROMPTED, true) }

    /** Optional user profile picture stored in app-private filesDir, version-stamped for cache busting. */
    val userAvatarFile: File get() = File(appContext.filesDir, "profile-avatar.img")
    private val _userAvatarVersion = MutableStateFlow(prefs.getLong(KEY_USER_AVATAR, 0L))
    val userAvatarVersion: StateFlow<Long> = _userAvatarVersion.asStateFlow()

    fun setUserAvatar(uri: Uri) {
        Thread {
            val tmp = File(appContext.filesDir, "profile-avatar.tmp")
            val copied = runCatching {
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { input.copyTo(it) }
                    true
                } ?: false
            }.getOrDefault(false)
            if (copied) {
                if (!tmp.renameTo(userAvatarFile)) {
                    runCatching { tmp.copyTo(userAvatarFile, overwrite = true) }
                    runCatching { tmp.delete() }
                }
                val stamp = System.currentTimeMillis()
                put(_userAvatarVersion, stamp) { putLong(KEY_USER_AVATAR, stamp) }
            } else {
                runCatching { tmp.delete() }
            }
        }.apply { isDaemon = true }.start()
    }

    fun clearUserAvatar() {
        Thread { runCatching { userAvatarFile.delete() } }.apply { isDaemon = true }.start()
        put(_userAvatarVersion, 0L) { remove(KEY_USER_AVATAR) }
    }

    /** Filters mismatched/AI-spam releases sharing an artist name in Discover's New from your artists. */
    private val _discoverArtistSafeguard = MutableStateFlow(prefs.getBoolean(KEY_DISCOVER_ARTIST_SAFEGUARD, true))
    val discoverArtistSafeguard: StateFlow<Boolean> = _discoverArtistSafeguard.asStateFlow()
    fun setDiscoverArtistSafeguard(enabled: Boolean) =
        put(_discoverArtistSafeguard, enabled) { putBoolean(KEY_DISCOVER_ARTIST_SAFEGUARD, enabled) }

    /** Normalised artist keys hidden by the user from Discover's Fresh Releases feed. */
    private val _discoverHiddenArtists = MutableStateFlow(
        prefs.getStringSet(KEY_DISCOVER_HIDDEN_ARTISTS, emptySet())?.toSet() ?: emptySet()
    )
    val discoverHiddenArtists: StateFlow<Set<String>> = _discoverHiddenArtists.asStateFlow()

    fun hideDiscoverArtist(key: String) {
        val clean = key.trim().lowercase()
        if (clean.isEmpty()) return
        val next = _discoverHiddenArtists.value + clean
        put(_discoverHiddenArtists, next) { putStringSet(KEY_DISCOVER_HIDDEN_ARTISTS, next) }
    }

    fun clearHiddenDiscoverArtists() =
        put(_discoverHiddenArtists, emptySet()) { remove(KEY_DISCOVER_HIDDEN_ARTISTS) }

    private inline fun <T> put(
        flow: MutableStateFlow<T>,
        value: T,
        crossinline write: android.content.SharedPreferences.Editor.() -> Unit
    ) {
        flow.value = value
        prefs.edit().apply { write() }.apply()
    }

    private companion object {
        const val MAX_SEARCHES = 8
        const val KEY_SORT = "library_sort"
        const val KEY_VIEW = "library_view"
        const val KEY_ALBUM_SORT = "album_sort"
        const val KEY_ARTIST_SORT = "artist_sort"
        const val KEY_TAB = "tab"
        const val KEY_SEARCHES = "search_history"
        const val KEY_CROSSFADE = "crossfade_seconds"
        const val KEY_LEVELLING = "levelling"
        const val KEY_SLEEP_FADE = "sleep_fade"
        const val KEY_STEM_SPLITTER_ENABLED = "stem_splitter_enabled"
        const val KEY_BACKGROUND_ASKED = "background_asked"
        const val KEY_LYRICS_TERM = "lyrics_term"
        const val KEY_LYRICS_PATTERN = "lyrics_term_custom"
        const val KEY_COVER_PROVIDER = "cover_provider"
        const val KEY_LYRICS_OFF = "lyrics_providers_off"
        const val KEY_MUSIXMATCH_TOKEN = "musixmatch_token"
        const val KEY_MUSIXMATCH_PURGED = "musixmatch_gibberish_purged"
        const val KEY_COVERS_OFF = "cover_providers_off"
        const val KEY_DOWNLOAD_PROXY = "download_proxy"
        const val KEY_DOWNLOAD_FORMAT = "download_format"
        const val KEY_DOWNLOAD_QUALITY = "download_quality"
        const val KEY_LYRICS_OWN_BACKGROUND = "lyrics_own_background"
        const val KEY_CUT_NON_MUSIC = "download_cut_non_music"
        const val KEY_DOWNLOAD_EMBED_ART = "download_embed_art"
        const val KEY_DOWNLOAD_PLAYLIST = "download_playlist"
        const val KEY_SC_FALLBACK_FOR_YT = "download_sc_fallback_for_yt"
        const val KEY_ADVANCED_MODE = "advanced_mode"
        const val KEY_UPDATE_NOTICE = "update_notice"
        const val KEY_SKIPPED_UPDATE = "skipped_update_version"
        const val KEY_AUTO_DOWNLOAD_UPDATES = "auto_download_updates"
        const val KEY_STORAGE_ASKED = "storage_permission_asked"
        const val KEY_AUTO_SCAN_DOWNLOADS = "auto_scan_downloads"
        const val KEY_USER_DISPLAY_NAME = "user_display_name"
        const val KEY_NAME_PROMPTED = "name_prompted"
        const val KEY_USER_AVATAR = "user_avatar_version"
        const val KEY_DISCOVER_ARTIST_SAFEGUARD = "discover_artist_safeguard"
        const val KEY_DISCOVER_HIDDEN_ARTISTS = "discover_hidden_artists"
    }
}
