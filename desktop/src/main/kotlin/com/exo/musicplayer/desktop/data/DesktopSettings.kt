package com.exo.musicplayer.desktop.data

import com.exo.musicplayer.data.ProviderNotes
import com.exo.musicplayer.desktop.ui.AccentChoice
import java.io.File
import java.util.prefs.Preferences

/**
 * Where Lucense keeps its own files on Windows.
 *
 * `%LOCALAPPDATA%\Lucense` — the correct home for a per-user cache and
 * database on this platform, and specifically not next to the executable, which
 * is normally under Program Files and not writable.
 *
 * It was `\Resonate` before the app was renamed, and that folder holds every
 * play, rating, playlist and favourite anyone has ever accumulated. So the old
 * one is moved rather than abandoned, and if it cannot be moved it is used
 * where it stands — an inconsistent folder name is a far smaller problem than
 * a library that has forgotten everything about itself.
 */
object AppDirs {
    val root: File by lazy {
        val defaultParent = when {
            com.exo.musicplayer.desktop.system.Platform.isMac ->
                System.getProperty("user.home") + File.separator + "Library" + File.separator + "Application Support"
            else ->
                System.getProperty("user.home") + File.separator + ".local" + File.separator + "share"
        }
        home(
            File(
                // Windows' own place; XDG_DATA_HOME when overridden (including tests); macOS Application Support / Linux XDG.
                System.getenv("LOCALAPPDATA")
                    ?: System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }
                    ?: defaultParent
            )
        )
    }

    /**
     * Picks the folder, moving the old one over if that is what is there.
     *
     * Split out from [root] so the move can be exercised against a scratch
     * folder instead of against somebody's actual profile.
     */
    internal fun home(local: File): File {
        val home = File(local, "Lucense")
        val before = File(local, "Resonate")
        return when {
            home.isDirectory -> home
            !before.isDirectory -> home.also { it.mkdirs() }
            // A plain rename within the same parent, which is instant.
            before.renameTo(home) -> home
            // Windows may have a handle open somewhere in there; copying leaves
            // the original alone, so nothing is lost if this half-finishes.
            runCatching { before.copyRecursively(home, overwrite = false) }.getOrDefault(false) -> home
            else -> before
        }
    }

    val covers: File by lazy { File(root, "covers").also { it.mkdirs() } }

    /**
     * What is kept only to be quick, and is made again whenever it is missing:
     * the system's cache folder on Linux (~/.cache/Lucense), which backups skip
     * and cleaners may empty; a folder in Lucense's own on Windows.
     */
    val cache: File by lazy {
        val base = when {
            com.exo.musicplayer.desktop.system.Platform.isWindows -> File(root, "cache")
            com.exo.musicplayer.desktop.system.Platform.isMac -> {
                val parent = System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }
                    ?: (System.getProperty("user.home") + File.separator + "Library" + File.separator + "Caches")
                File(parent, "Lucense")
            }
            else -> {
                val xdg = System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }
                    ?: (System.getProperty("user.home") + File.separator + ".cache")
                File(xdg, "Lucense")
            }
        }
        base.also { it.mkdirs() }
    }
    val tools: File by lazy { File(root, "tools").also { it.mkdirs() } }
    val downloads: File by lazy { File(root, "downloads").also { it.mkdirs() } }
    val stems: File by lazy { File(root, "stems").also { it.mkdirs() } }
    val stemModels: File by lazy { File(root, "stem-models").also { it.mkdirs() } }
    /**
     * The database, carried over from its old name along with its journal
     * files - an orphaned -wal beside a renamed database is a corrupt database.
     */
    val database: File by lazy { databaseIn(root) }

    internal fun databaseIn(root: File): File {
        val now = File(root, "lucense.db")
        if (!now.exists()) {
            root.listFiles { file -> file.name.startsWith("resonate.db") }?.forEach { old ->
                val carried = File(root, old.name.replaceFirst("resonate.db", "lucense.db"))
                runCatching { old.renameTo(carried) }
            }
        }
        return now
    }
}

/** Small key/value settings, in the Windows registry via java.util.prefs. */
class DesktopSettings(
    // A parameter so a test can use a node of its own instead of the real one.
    private val prefs: Preferences = Preferences.userRoot().node("com/exo/musicplayer")
) {

    init {
        // Decided here, before the controller opens the database, so a fresh
        // install does not see the empty file it is about to create as a library.
        val hasLibrary = { folders.isNotEmpty() || AppDirs.database.exists() }
        resolveAdvanced(
            stored = prefs.get(KEY_ADVANCED_MODE, null),
            hasLibrary = hasLibrary,
            save = { prefs.putBoolean(KEY_ADVANCED_MODE, it) }
        )
        resolveTipsSeen(
            stored = prefs.get(KEY_TIPS_SEEN, null),
            hasLibrary = hasLibrary,
            save = { prefs.putBoolean(KEY_TIPS_SEEN, it) }
        )
        resolveTheme(
            stored = prefs.get(KEY_ACCENT, null),
            hasLibrary = hasLibrary,
            save = { prefs.put(KEY_ACCENT, it) }
        )
    }

    var folders: List<String>
        get() = prefs.get(KEY_FOLDERS, "").split('|').filter { it.isNotBlank() }
        set(value) = prefs.put(KEY_FOLDERS, value.joinToString("|"))

    var outputs: List<String>
        get() = prefs.get(KEY_OUTPUTS, "").split('|').filter { it.isNotBlank() }
        set(value) = prefs.put(KEY_OUTPUTS, value.joinToString("|"))

    var volume: Float
        get() = prefs.getFloat(KEY_VOLUME, 0.85f)
        set(value) = prefs.putFloat(KEY_VOLUME, value)

    /** The theme's enum name; always stored by the time anything reads it - see [resolveTheme]. */
    var accentName: String
        get() = prefs.get(KEY_ACCENT, AccentChoice.DEFAULT.name)
        set(value) = prefs.put(KEY_ACCENT, value)

    var downloadDir: String
        get() = prefs.get(KEY_DOWNLOAD_DIR, AppDirs.downloads.absolutePath)
        set(value) = prefs.put(KEY_DOWNLOAD_DIR, value)

    /** Blank means "work it out from the IP address". */
    var weatherPlace: String
        get() = prefs.get(KEY_WEATHER_PLACE, "")
        set(value) = prefs.put(KEY_WEATHER_PLACE, value)

    var weatherLatitude: Double
        get() = prefs.getDouble(KEY_WEATHER_LAT, Double.NaN)
        set(value) = prefs.putDouble(KEY_WEATHER_LAT, value)

    var weatherLongitude: Double
        get() = prefs.getDouble(KEY_WEATHER_LON, Double.NaN)
        set(value) = prefs.putDouble(KEY_WEATHER_LON, value)

    var downloadQualityName: String
        get() = prefs.get(KEY_DOWNLOAD_QUALITY, "MEDIUM")
        set(value) = prefs.put(KEY_DOWNLOAD_QUALITY, value)

    var downloadFormatName: String
        get() = prefs.get(KEY_DOWNLOAD_FORMAT, "MP3")
        set(value) = prefs.put(KEY_DOWNLOAD_FORMAT, value)

    var downloadCutNonMusic: Boolean
        get() = prefs.getBoolean(KEY_DOWNLOAD_CUT_NON_MUSIC, true)
        set(value) = prefs.putBoolean(KEY_DOWNLOAD_CUT_NON_MUSIC, value)

    /** Which sign-in yt-dlp downloads with: a browser's, a cookies file's, or none. */
    var youtubeSignIn: String
        get() = prefs.get(KEY_YOUTUBE_SIGN_IN, "OFF")
        set(value) = prefs.put(KEY_YOUTUBE_SIGN_IN, value)

    var youtubeCookieFile: String
        get() = prefs.get(KEY_YOUTUBE_COOKIE_FILE, "")
        set(value) = prefs.put(KEY_YOUTUBE_COOKIE_FILE, value)

    var downloadEmbedArt: Boolean
        get() = prefs.getBoolean(KEY_DOWNLOAD_EMBED_ART, true)
        set(value) = prefs.putBoolean(KEY_DOWNLOAD_EMBED_ART, value)

    /** Whether a video link that is part of a playlist downloads the whole playlist. */
    var downloadPlaylist: Boolean
        get() = prefs.getBoolean(KEY_DOWNLOAD_PLAYLIST, false)
        set(value) = prefs.putBoolean(KEY_DOWNLOAD_PLAYLIST, value)

    /** Whether fullscreen lyrics are shown over your own background rather than the song's cover. */
    var lyricsOwnBackground: Boolean
        get() = prefs.getBoolean(KEY_LYRICS_OWN_BACKGROUND, false)
        set(value) = prefs.putBoolean(KEY_LYRICS_OWN_BACKGROUND, value)

    /** Closing the window leaves Lucense playing in the tray instead of quitting. */
    var keepInTray: Boolean
        get() = prefs.getBoolean(KEY_KEEP_IN_TRAY, false)
        set(value) = prefs.putBoolean(KEY_KEEP_IN_TRAY, value)

    /** Going to the tray opens the mini player. */
    var trayMiniPlayer: Boolean
        get() = prefs.getBoolean(KEY_TRAY_MINI_PLAYER, true)
        set(value) = prefs.putBoolean(KEY_TRAY_MINI_PLAYER, value)

    /** Where the mini player was left, as "x,y" in dp; empty for its corner of the screen. */
    var miniPlayerAt: String
        get() = prefs.get(KEY_MINI_PLAYER_AT, "")
        set(value) = prefs.put(KEY_MINI_PLAYER_AT, value)

    /**
     * Where the Trim window was left, and how big: "x,y,width,height" in the units the
     * window system uses; empty for beside the main window's side panel. Checked against
     * the screens before it is used, so a monitor that has gone doesn't strand it.
     */
    var trimWindowAt: String
        get() = prefs.get(KEY_TRIM_WINDOW_AT, "")
        set(value) = prefs.put(KEY_TRIM_WINDOW_AT, value)

    /** Whether the window is drawn as liquid glass. */
    var glass: Boolean
        get() = prefs.getBoolean(KEY_GLASS, false)
        set(value) = prefs.putBoolean(KEY_GLASS, value)

    /** How see-through the glass panes are, 0 to 1; half is glass's own look. */
    var glassSeeThrough: Float
        get() = prefs.getFloat(KEY_GLASS_SEE_THROUGH, com.exo.musicplayer.desktop.ui.Glass.SEE_THROUGH_DEFAULT)
        set(value) = prefs.putFloat(KEY_GLASS_SEE_THROUGH, value)

    /** Whether the glass background drifts through several hues; off, it stays close to the theme's colour. */
    var glassRainbow: Boolean
        get() = prefs.getBoolean(KEY_GLASS_RAINBOW, false)
        set(value) = prefs.putBoolean(KEY_GLASS_RAINBOW, value)

    /** Scoped Hybrid Liquid Glass: optical SkSL refraction lens on floating controls. */
    var glassRefractive: Boolean
        get() = prefs.getBoolean(KEY_GLASS_REFRACTIVE, true)
        set(value) = prefs.putBoolean(KEY_GLASS_REFRACTIVE, value)

    /** Whether the accent follows the cover of the song playing. */
    var coverColours: Boolean
        get() = prefs.getBoolean(KEY_COVER_COLOURS, false)
        set(value) = prefs.putBoolean(KEY_COVER_COLOURS, value)

    var duckEnabled: Boolean
        get() = prefs.getBoolean(KEY_DUCK_ENABLED, false)
        set(value) = prefs.putBoolean(KEY_DUCK_ENABLED, value)

    var duckKeyName: String
        get() = prefs.get(KEY_DUCK_KEY, "F9")
        set(value) = prefs.put(KEY_DUCK_KEY, value)

    /** How far the volume drops while ducked, as a percentage. */
    var duckPercent: Int
        get() = prefs.getInt(KEY_DUCK_PERCENT, 70)
        set(value) = prefs.putInt(KEY_DUCK_PERCENT, value.coerceIn(10, 100))

    var writeTagsOnIdentify: Boolean
        get() = prefs.getBoolean(KEY_WRITE_TAGS, true)
        set(value) = prefs.putBoolean(KEY_WRITE_TAGS, value)

    /** On by default, as it is on the phone. */
    var starryBackground: Boolean
        get() = prefs.getBoolean(KEY_STARS, true)
        set(value) = prefs.putBoolean(KEY_STARS, value)

    /** A BackdropStyle name; until one is chosen, whatever the old starry switch said. */
    var backdrop: String
        get() = prefs.get(KEY_BACKDROP, null) ?: if (starryBackground) "STARS" else "NONE"
        set(value) = prefs.put(KEY_BACKDROP, value)

    /** What unfocused moving backgrounds do (Off / When visible / Always). */
    var unfocusedBackdrop: String
        get() = prefs.get(KEY_UNFOCUSED_BACKDROP, "OFF")
        set(value) = prefs.put(KEY_UNFOCUSED_BACKDROP, value)

    /** A ReactiveMode name. */
    var reactiveMode: String
        get() = prefs.get(KEY_REACTIVE_MODE, "BALL")
        set(value) = prefs.put(KEY_REACTIVE_MODE, value)

    /** A ReactiveIntensity name (SUBTLE / BALANCED / VIVID). */
    var reactiveIntensity: String
        get() = prefs.get(KEY_REACTIVE_INTENSITY, "BALANCED")
        set(value) = prefs.put(KEY_REACTIVE_INTENSITY, value)

    /** Whether the ball shows the playing song's cover, round, in its middle. */
    var ballCover: Boolean
        get() = prefs.getBoolean(KEY_BALL_COVER, false)
        set(value) = prefs.putBoolean(KEY_BALL_COVER, value)

    /** The Discord application this shows up as; blank turns it off. */
    /** Whether a song starting shows as a desktop notification (Linux). */
    var notifySongs: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_SONGS, false)
        set(value) = prefs.putBoolean(KEY_NOTIFY_SONGS, value)

    /** Whether resting the mouse on a menu item or a button shows a short note on it. */
    var hoverNotes: Boolean
        get() = prefs.getBoolean(KEY_HOVER_NOTES, true)
        set(value) = prefs.putBoolean(KEY_HOVER_NOTES, value)

    /**
     * Whether Lucense looks for a newer version when it starts and offers to
     * install it. Off means no lookup at launch at all: "Check now" still works.
     */
    var updateNotice: Boolean
        get() = prefs.getBoolean(KEY_UPDATE_NOTICE, true)
        set(value) = prefs.putBoolean(KEY_UPDATE_NOTICE, value)

    /** The version the user chose "Skip this version" for; a newer one is announced again. */
    var updateSkipped: String
        get() = prefs.get(KEY_UPDATE_SKIPPED, "")
        set(value) = prefs.put(KEY_UPDATE_SKIPPED, value)

    /** A MouseButtonsMode name: what the mouse's side buttons do in the main window. */
    var mouseButtons: String
        get() = prefs.get(KEY_MOUSE_BUTTONS, "NAVIGATE")
        set(value) = prefs.put(KEY_MOUSE_BUTTONS, value)

    /**
     * Whether the extra controls are shown (Settings > Appearance). Always
     * stored by the time anything reads it - see [resolveAdvanced].
     */
    var advancedMode: Boolean
        get() = prefs.getBoolean(KEY_ADVANCED_MODE, false)
        set(value) = prefs.putBoolean(KEY_ADVANCED_MODE, value)

    /** Whether the one-time tip at the top of the Library has been dismissed; see [resolveTipsSeen]. */
    var tipsSeen: Boolean
        get() = prefs.getBoolean(KEY_TIPS_SEEN, true)
        set(value) = prefs.putBoolean(KEY_TIPS_SEEN, value)

    /** How big everything is drawn, 1 being the normal size; see [UI_SCALES]. */
    var uiScale: Float
        get() = prefs.getFloat(KEY_UI_SCALE, 1f)
        set(value) = prefs.putFloat(KEY_UI_SCALE, value)

    /** Whether the sidebar's More group is left unfolded. */
    var railMoreOpen: Boolean
        get() = prefs.getBoolean(KEY_RAIL_MORE, false)
        set(value) = prefs.putBoolean(KEY_RAIL_MORE, value)

    /** Whether the song's own cover is shown on Discord rather than the app icon. */
    var discordCover: Boolean
        get() = prefs.getBoolean(KEY_DISCORD_COVER, true)
        set(value) = prefs.putBoolean(KEY_DISCORD_COVER, value)

    /** Milliseconds one song overlaps the next; 0 is a clean handover. */
    /** The rate playback runs at, 0 for the sound server's own; see AudioDevices.playbackRate. */
    var outputRate: Int
        get() = prefs.getInt(KEY_OUTPUT_RATE, 0)
        set(value) = prefs.putInt(KEY_OUTPUT_RATE, value)

    /** Experimental opt-in flag for the Stem Splitter UI and AI engines (off by default). */
    var stemSplitterEnabled: Boolean
        get() = prefs.getBoolean(KEY_STEM_SPLITTER_ENABLED, false)
        set(value) = prefs.putBoolean(KEY_STEM_SPLITTER_ENABLED, value)

    /** Selected stem separation backend (AUTO, BS_ROFORMER_ONNX, SCNET_ONNX). */
    var stemEngineMode: String
        get() = prefs.get(KEY_STEM_ENGINE_MODE, "AUTO") ?: "AUTO"
        set(value) = prefs.put(KEY_STEM_ENGINE_MODE, value)

    /** Cache compression format for separated AI stems (OPUS default, FLAC lossless). */
    var stemCacheFormat: String
        get() = prefs.get(KEY_STEM_CACHE_FORMAT, "OPUS") ?: "OPUS"
        set(value) = prefs.put(KEY_STEM_CACHE_FORMAT, value)

    /** Custom directory for cached AI stems (blank means default `AppDirs.stems`). */
    var stemCacheDir: String
        get() = prefs.get(KEY_STEM_CACHE_DIR, "") ?: ""
        set(value) = prefs.put(KEY_STEM_CACHE_DIR, value)

    var crossfadeMs: Int
        get() = prefs.getInt(KEY_CROSSFADE, 0)
        set(value) = prefs.putInt(KEY_CROSSFADE, value.coerceIn(0, 12_000))

    /** Fade the last half minute out rather than cutting off mid-bar. */
    var sleepFade: Boolean
        get() = prefs.getBoolean(KEY_SLEEP_FADE, true)
        set(value) = prefs.putBoolean(KEY_SLEEP_FADE, value)

    /** How the lyrics search term is put together; see LyricsTerm. */
    var lyricsTerm: String
        get() = prefs.get(KEY_LYRICS_TERM, "ARTIST_TITLE")
        set(value) = prefs.put(KEY_LYRICS_TERM, value)

    var lyricsTermCustom: String
        get() = prefs.get(KEY_LYRICS_CUSTOM, "{artist} {title}")
        set(value) = prefs.put(KEY_LYRICS_CUSTOM, value)

    /** The cover service to ask first; blank means try them all in order. */
    var coverProvider: String
        get() = prefs.get(KEY_COVER_PROVIDER, "")
        set(value) = prefs.put(KEY_COVER_PROVIDER, value)

    /** Lyrics services turned off in Settings, by name; a service added later starts on. */
    var lyricsProvidersOff: Set<String>
        get() = ProviderNotes.parse(prefs.get(KEY_LYRICS_OFF, ""))
        set(value) = prefs.put(KEY_LYRICS_OFF, ProviderNotes.write(value))

    /** Optional personal Musixmatch usertoken; blank keeps Musixmatch inactive. Uses macOS Keychain on Mac. */
    var musixmatchToken: String
        get() {
            if (useMacKeychain) {
                com.exo.musicplayer.desktop.system.macos.MacKeychain.get(KEY_MUSIXMATCH_TOKEN)?.let { return it }
            }
            return prefs.get(KEY_MUSIXMATCH_TOKEN, "")
        }
        set(value) {
            val clean = com.exo.musicplayer.data.lyrics.MusixmatchLyricsProvider.cleanToken(value)
            if (useMacKeychain) {
                val stored = if (clean.isEmpty()) {
                    com.exo.musicplayer.desktop.system.macos.MacKeychain.delete(KEY_MUSIXMATCH_TOKEN)
                } else {
                    com.exo.musicplayer.desktop.system.macos.MacKeychain.set(KEY_MUSIXMATCH_TOKEN, clean)
                }
                if (stored) {
                    // Keep plaintext prefs clear once Keychain holds the token.
                    prefs.remove(KEY_MUSIXMATCH_TOKEN)
                    return
                }
            }
            prefs.put(KEY_MUSIXMATCH_TOKEN, clean)
        }

    private val useMacKeychain: Boolean
        get() = com.exo.musicplayer.desktop.system.Platform.isMac && System.getenv("XDG_DATA_HOME").isNullOrBlank()

    /** Cover services turned off in Settings, by name. */
    var coverProvidersOff: Set<String>
        get() = ProviderNotes.parse(prefs.get(KEY_COVERS_OFF, ""))
        set(value) = prefs.put(KEY_COVERS_OFF, ProviderNotes.write(value))

    /** The last few library searches, newest first. */
    var searchHistory: List<String>
        get() = prefs.get(KEY_SEARCH_HISTORY, "").split('|').filter { it.isNotBlank() }
        set(value) = prefs.put(KEY_SEARCH_HISTORY, value.take(8).joinToString("|"))

    var discordId: String
        get() = prefs.get(KEY_DISCORD_ID, DEFAULT_DISCORD_ID)
        set(value) = prefs.put(KEY_DISCORD_ID, value.trim())

    var discord: Boolean
        get() = prefs.getBoolean(KEY_DISCORD, true)
        set(value) = prefs.putBoolean(KEY_DISCORD, value)

    var levelling: Boolean
        get() = prefs.getBoolean(KEY_LEVELLING, true)
        set(value) = prefs.putBoolean(KEY_LEVELLING, value)

    var mediaKeys: Boolean
        get() = prefs.getBoolean(KEY_MEDIA_KEYS, true)
        set(value) = prefs.putBoolean(KEY_MEDIA_KEYS, value)

    /** Linux: ignore external MPRIS Pause/Stop requests from notifications or other apps. */
    var ignoreExternalPause: Boolean
        get() = prefs.getBoolean(KEY_IGNORE_EXTERNAL_PAUSE, false)
        set(value) = prefs.putBoolean(KEY_IGNORE_EXTERNAL_PAUSE, value)

    /** What was playing when Lucense was last closed, and how far into it. */
    var lastTrack: String
        get() = prefs.get(KEY_LAST_TRACK, "")
        set(value) = prefs.put(KEY_LAST_TRACK, value)

    var lastPosition: Long
        get() = prefs.getLong(KEY_LAST_POSITION, 0L)
        set(value) = prefs.putLong(KEY_LAST_POSITION, value)

    var shuffle: Boolean
        get() = prefs.getBoolean(KEY_SHUFFLE, false)
        set(value) = prefs.putBoolean(KEY_SHUFFLE, value)

    /** A RepeatMode name. */
    var repeat: String
        get() = prefs.get(KEY_REPEAT, "OFF")
        set(value) = prefs.put(KEY_REPEAT, value)

    /** The Custom theme as ARGB hex, "primary,secondary,tertiary,button"; empty until edited. */
    var customTheme: String
        get() = prefs.get(KEY_CUSTOM_THEME, "")
        set(value) = prefs.put(KEY_CUSTOM_THEME, value)

    /** ARGB hex for the background effect, or empty to follow the theme. */
    var backdropColor: String
        get() = prefs.get(KEY_BACKDROP_COLOR, "")
        set(value) = prefs.put(KEY_BACKDROP_COLOR, value)

    /** Whether a wallpaper is set; the picture itself is kept in Lucense's own folder. */
    var hasWallpaper: Boolean
        get() = prefs.getBoolean(KEY_WALLPAPER, false)
        set(value) = prefs.putBoolean(KEY_WALLPAPER, value)

    var wallpaperDim: Float
        get() = prefs.getFloat(KEY_WALLPAPER_DIM, WALLPAPER_DIM_DEFAULT)
        set(value) = prefs.putFloat(KEY_WALLPAPER_DIM, value)

    /** ARGB hex for the lyric line being sung, or empty to follow the theme. */
    var lyricsActiveColor: String
        get() = prefs.get(KEY_LYRICS_ACTIVE, "")
        set(value) = prefs.put(KEY_LYRICS_ACTIVE, value)

    /** ARGB hex for the other lyric lines, or empty to follow the theme. */
    var lyricsInactiveColor: String
        get() = prefs.get(KEY_LYRICS_INACTIVE, "")
        set(value) = prefs.put(KEY_LYRICS_INACTIVE, value)

    /** A ProxyMode name. System by default, which is how Lucense behaved before there was a choice. */
    var proxyMode: String
        get() = prefs.get(KEY_PROXY_MODE, "SYSTEM")
        set(value) = prefs.put(KEY_PROXY_MODE, value)

    var proxyHost: String
        get() = prefs.get(KEY_PROXY_HOST, "")
        set(value) = prefs.put(KEY_PROXY_HOST, value)

    var proxyPort: Int
        get() = prefs.getInt(KEY_PROXY_PORT, 0)
        set(value) = prefs.putInt(KEY_PROXY_PORT, value)

    /** When true, bypasses all DSP (speed, pitch, EQ, character FX, reverb) in the desktop engine. */
    var dspBypass: Boolean
        get() = prefs.getBoolean(KEY_DSP_BYPASS, false)
        set(value) = prefs.putBoolean(KEY_DSP_BYPASS, value)

    /** An AudioDeviceConnectAction name: what happens when a new audio output device connects. */
    var deviceConnectAction: String
        get() = prefs.get(KEY_DEVICE_CONNECT, null) ?: prefs.get(KEY_BT_CONNECT, "SWITCH_ONLY")
        set(value) = prefs.put(KEY_DEVICE_CONNECT, value)

    /** An AudioDeviceDisconnectAction name: what happens when an audio output device disconnects. */
    var deviceDisconnectAction: String
        get() = prefs.get(KEY_DEVICE_DISCONNECT, null) ?: prefs.get(KEY_BT_DISCONNECT, "PAUSE")
        set(value) = prefs.put(KEY_DEVICE_DISCONNECT, value)

    /** Last detected Linux PipeWire/PulseAudio server rate, cached so startup avoids blocking on pactl. */
    var cachedServerRate: Int
        get() = prefs.getInt(KEY_CACHED_SERVER_RATE, 0)
        set(value) = prefs.putInt(KEY_CACHED_SERVER_RATE, value)

    var lastFmEnabled: Boolean
        get() = prefs.getBoolean(KEY_LASTFM_ENABLED, false)
        set(value) = prefs.putBoolean(KEY_LASTFM_ENABLED, value)

    var lastFmApiKey: String
        get() {
            val saved = prefs.get(KEY_LASTFM_API_KEY, "")
            return if (saved.isBlank() || saved == "5941764629373d954556bfa17fbdbc3e") {
                com.exo.musicplayer.data.scrobble.LastFmClient.DEFAULT_API_KEY
            } else saved
        }
        set(value) = prefs.put(KEY_LASTFM_API_KEY, value)

    var lastFmSecret: String
        get() = prefs.get(KEY_LASTFM_SECRET, "").ifBlank {
            com.exo.musicplayer.data.scrobble.LastFmClient.DEFAULT_SHARED_SECRET
        }
        set(value) = prefs.put(KEY_LASTFM_SECRET, value)

    var lastFmSessionKey: String
        get() = prefs.get(KEY_LASTFM_SESSION, "")
        set(value) = prefs.put(KEY_LASTFM_SESSION, value)

    var listenBrainzEnabled: Boolean
        get() = prefs.getBoolean(KEY_LB_ENABLED, false)
        set(value) = prefs.putBoolean(KEY_LB_ENABLED, value)

    var listenBrainzToken: String
        get() = prefs.get(KEY_LB_TOKEN, "")
        set(value) = prefs.put(KEY_LB_TOKEN, value)

    /**
     * How things were last ordered and laid out, by name. Kept as plain names
     * so an option renamed or removed later just falls back to the default
     * rather than failing to start.
     */
    var librarySort: String
        get() = prefs.get(KEY_LIBRARY_SORT, "")
        set(value) = prefs.put(KEY_LIBRARY_SORT, value)

    var albumSort: String
        get() = prefs.get(KEY_ALBUM_SORT, "")
        set(value) = prefs.put(KEY_ALBUM_SORT, value)

    var artistSort: String
        get() = prefs.get(KEY_ARTIST_SORT, "")
        set(value) = prefs.put(KEY_ARTIST_SORT, value)

    /** The docked panel, or blank for none. */
    var sidePanel: String
        get() = prefs.get(KEY_SIDE_PANEL, "")
        set(value) = prefs.put(KEY_SIDE_PANEL, value)

    /** The page the window was showing when it closed. */
    var screen: String
        get() = prefs.get(KEY_SCREEN, "")
        set(value) = prefs.put(KEY_SCREEN, value)

    /** Last Host PC address used to join a Listening Party. */
    var lastPartyAddress: String
        get() = prefs.get(KEY_LAST_PARTY_ADDRESS, "")
        set(value) = prefs.put(KEY_LAST_PARTY_ADDRESS, value)

    /** Windows Skiko renderer preference: AUTO, OPENGL, DIRECT3D, or SOFTWARE. */
    var graphicsRenderer: String
        get() = prefs.get(KEY_GRAPHICS_RENDERER, "AUTO")
        set(value) = prefs.put(KEY_GRAPHICS_RENDERER, value)

    /** User's chosen display name for greetings and profile badge. */
    var userDisplayName: String
        get() = prefs.get(KEY_USER_NAME, "").trim()
        set(value) = prefs.put(KEY_USER_NAME, value.trim())

    /** Whether the first-launch name prompt has already been answered or skipped. */
    var namePrompted: Boolean
        get() = prefs.getBoolean(KEY_NAME_PROMPTED, false)
        set(value) = prefs.putBoolean(KEY_NAME_PROMPTED, value)

    /** Seasonal Christmas theme in December through Jan 5; optional so the user can turn it off anytime. */
    var christmasThemeEnabled: Boolean
        get() = prefs.getBoolean(KEY_CHRISTMAS_THEME, true)
        set(value) = prefs.putBoolean(KEY_CHRISTMAS_THEME, value)

    /** Verifies Discover artists against library tracks and filters out AI/homonym spam releases. */
    var discoverArtistSafeguard: Boolean
        get() = prefs.getBoolean(KEY_DISCOVER_SAFEGUARD, true)
        set(value) = prefs.putBoolean(KEY_DISCOVER_SAFEGUARD, value)

    /** Artist keys manually hidden by the user from Discover's "New from your artists" feed. */
    var discoverHiddenArtists: Set<String>
        get() = prefs.get(KEY_DISCOVER_HIDDEN_ARTISTS, "")
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        set(value) = prefs.put(
            KEY_DISCOVER_HIDDEN_ARTISTS,
            value.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")
        )

    /** Every setting as it stands, for writing into a backup. */
    fun all(): Map<String, String> = runCatching {
        prefs.keys().associateWith { prefs.get(it, "") }
    }.getOrDefault(emptyMap())

    /**
     * Restores settings from a backup while keeping machine-specific paths and
     * audio hardware keys safe across Windows / Linux / macOS.
     */
    fun restoreAll(entries: Map<String, String>, pathMapper: (String) -> String = { it }) {
        if (entries.isEmpty()) return
        var lastTrackRestored = !entries.containsKey(KEY_LAST_TRACK)
        entries[KEY_LAST_TRACK]?.let { rawTrack ->
            val mapped = pathMapper(rawTrack)
            if (mapped.isNotBlank() && File(mapped).isFile) {
                prefs.put(KEY_LAST_TRACK, mapped)
                lastTrackRestored = true
            }
        }
        for ((key, value) in entries) {
            when (key) {
                KEY_FOLDERS -> {
                    val valid = value.split('|')
                        .map { it.trim() }
                        .filter { it.isNotBlank() && File(it).isDirectory }
                    if (valid.isNotEmpty()) {
                        folders = (folders + valid).distinct()
                    }
                }
                KEY_DOWNLOAD_DIR -> {
                    val dir = File(value)
                    val parent = dir.parentFile
                    val safeParent = parent != null && parent.parentFile != null && parent.isDirectory
                    if (dir.isAbsolute && (dir.isDirectory || safeParent)) {
                        prefs.put(key, value)
                    }
                }
                KEY_YOUTUBE_COOKIE_FILE -> {
                    if (value.isNotBlank() && File(value).isFile) {
                        prefs.put(key, value)
                    }
                }
                KEY_LAST_TRACK -> Unit
                KEY_LAST_POSITION -> {
                    if (lastTrackRestored) prefs.put(key, value)
                }
                KEY_MUSIXMATCH_TOKEN -> {
                    musixmatchToken = value
                }
                KEY_OUTPUTS, KEY_CACHED_SERVER_RATE -> Unit
                else -> prefs.put(key, value)
            }
        }
        runCatching { prefs.flush() }
    }

    private companion object {
        const val KEY_FOLDERS = "library_folders"
        const val KEY_OUTPUTS = "audio_outputs"
        const val KEY_VOLUME = "volume"
        const val KEY_ACCENT = "accent"
        const val KEY_DOWNLOAD_DIR = "download_dir"
        const val KEY_WEATHER_PLACE = "weather_place"
        const val KEY_WEATHER_LAT = "weather_lat"
        const val KEY_WEATHER_LON = "weather_lon"
        const val KEY_WRITE_TAGS = "write_tags_on_identify"
        const val KEY_DOWNLOAD_QUALITY = "download_quality"
        const val KEY_DOWNLOAD_FORMAT = "download_format"
        const val KEY_DOWNLOAD_CUT_NON_MUSIC = "download_cut_non_music"
        const val KEY_DOWNLOAD_EMBED_ART = "download_embed_art"
        const val KEY_YOUTUBE_SIGN_IN = "youtube_sign_in"
        const val KEY_YOUTUBE_COOKIE_FILE = "youtube_cookie_file"
        const val KEY_DOWNLOAD_PLAYLIST = "download_whole_playlist"
        const val KEY_COVER_COLOURS = "cover_colours"
        const val KEY_GLASS = "glass_ui"
        const val KEY_GLASS_SEE_THROUGH = "glass_see_through"
        const val KEY_GLASS_RAINBOW = "glass_rainbow"
        const val KEY_GLASS_REFRACTIVE = "glass_refractive"
        const val KEY_LYRICS_OWN_BACKGROUND = "lyrics_own_background"
        const val KEY_KEEP_IN_TRAY = "keep_in_tray"
        const val KEY_TRAY_MINI_PLAYER = "tray_mini_player"
        const val KEY_MINI_PLAYER_AT = "mini_player_at"
        const val KEY_TRIM_WINDOW_AT = "trim_window_at"
        const val KEY_DUCK_ENABLED = "duck_enabled"
        const val KEY_DUCK_KEY = "duck_key"
        const val KEY_DUCK_PERCENT = "duck_percent"
        const val KEY_STARS = "starry_background"
        const val KEY_BACKDROP = "backdrop_style"
        const val KEY_UNFOCUSED_BACKDROP = "unfocused_backdrop_mode"
        const val KEY_REACTIVE_MODE = "reactive_mode"
        const val KEY_REACTIVE_INTENSITY = "reactive_intensity"
        const val KEY_BALL_COVER = "ball_cover"
        const val KEY_SHUFFLE = "shuffle"
        const val KEY_MEDIA_KEYS = "media_keys"
        const val KEY_LEVELLING = "levelling"
        const val KEY_DISCORD_COVER = "discord_cover"
        const val KEY_NOTIFY_SONGS = "notify_songs"
        const val KEY_HOVER_NOTES = "hover_notes"
        const val KEY_UPDATE_NOTICE = "update_notice"
        const val KEY_UPDATE_SKIPPED = "update_skipped"
        const val KEY_MOUSE_BUTTONS = "mouse_buttons"
        const val KEY_ADVANCED_MODE = "advanced_mode"
        const val KEY_RAIL_MORE = "rail_more_open"
        const val KEY_TIPS_SEEN = "tips_seen"
        const val KEY_UI_SCALE = "ui_scale"
        const val KEY_CROSSFADE = "crossfade_ms"
        const val KEY_OUTPUT_RATE = "output_rate"
        const val KEY_STEM_SPLITTER_ENABLED = "stem_splitter_enabled"
        const val KEY_STEM_ENGINE_MODE = "stem_engine_mode"
        const val KEY_STEM_CACHE_FORMAT = "stem_cache_format"
        const val KEY_STEM_CACHE_DIR = "stem_cache_dir"
        const val KEY_LIBRARY_SORT = "library_sort"
        const val KEY_ALBUM_SORT = "album_sort"
        const val KEY_ARTIST_SORT = "artist_sort"
        const val KEY_SIDE_PANEL = "side_panel"
        const val KEY_SCREEN = "screen"
        const val KEY_SLEEP_FADE = "sleep_fade"
        const val KEY_LYRICS_TERM = "lyrics_term"
        const val KEY_LYRICS_CUSTOM = "lyrics_term_custom"
        const val KEY_COVER_PROVIDER = "cover_provider"
        const val KEY_LYRICS_OFF = "lyrics_providers_off"
        const val KEY_MUSIXMATCH_TOKEN = "musixmatch_token"
        const val KEY_COVERS_OFF = "cover_providers_off"
        const val KEY_SEARCH_HISTORY = "search_history"
        const val KEY_DISCORD = "discord"
        const val KEY_DISCORD_ID = "discord_id"

        /** Lucense's own Discord application. */
        const val DEFAULT_DISCORD_ID = "1552040009253523578"
        const val KEY_LAST_TRACK = "last_track"
        const val KEY_LAST_POSITION = "last_position"
        const val KEY_REPEAT = "repeat"
        const val KEY_CUSTOM_THEME = "custom_theme"
        const val KEY_BACKDROP_COLOR = "backdrop_color"
        const val KEY_WALLPAPER = "wallpaper"
        const val KEY_WALLPAPER_DIM = "wallpaper_dim"
        const val KEY_LYRICS_ACTIVE = "lyrics_active_color"
        const val KEY_LYRICS_INACTIVE = "lyrics_inactive_color"
        const val KEY_PROXY_MODE = "proxy_mode"
        const val KEY_PROXY_HOST = "proxy_host"
        const val KEY_PROXY_PORT = "proxy_port"
        const val KEY_IGNORE_EXTERNAL_PAUSE = "ignore_external_pause"
        const val KEY_DSP_BYPASS = "dsp_bypass"
        const val KEY_BT_CONNECT = "bluetooth_connect_action"
        const val KEY_BT_DISCONNECT = "bluetooth_disconnect_action"
        const val KEY_DEVICE_CONNECT = "audio_device_connect_action"
        const val KEY_DEVICE_DISCONNECT = "audio_device_disconnect_action"
        const val KEY_CACHED_SERVER_RATE = "cached_server_rate"
        const val KEY_LASTFM_ENABLED = "lastfm_enabled"
        const val KEY_LASTFM_API_KEY = "lastfm_api_key"
        const val KEY_LASTFM_SECRET = "lastfm_secret"
        const val KEY_LASTFM_SESSION = "lastfm_session_key"
        const val KEY_LB_ENABLED = "listenbrainz_enabled"
        const val KEY_LB_TOKEN = "listenbrainz_token"
        const val KEY_LAST_PARTY_ADDRESS = "last_party_address"
        const val KEY_GRAPHICS_RENDERER = "graphics_renderer"
        const val KEY_USER_NAME = "user_display_name"
        const val KEY_NAME_PROMPTED = "user_name_prompted"
        const val KEY_CHRISTMAS_THEME = "christmas_theme_enabled"
        const val KEY_DISCOVER_SAFEGUARD = "discover_artist_safeguard"
        const val KEY_DISCOVER_HIDDEN_ARTISTS = "discover_hidden_artists"
    }
}

/**
 * Whether the extra controls start shown. Off for someone new, who should see
 * a simple app; on for anyone who already has a library, so nobody loses a
 * button because of an update.
 */
internal fun advancedDefault(hasLibrary: Boolean): Boolean = hasLibrary

/**
 * Whether the first-run tip counts as already seen: yes for anyone who has a
 * library when this version first runs, who has no use for a welcome.
 */
internal fun tipsSeenDefault(hasLibrary: Boolean): Boolean = hasLibrary

/**
 * The theme a first start settles on. Someone new gets Black. Someone who
 * already has a library but never picked a theme has been looking at
 * [shownToday] - what the old default name "Amethyst" fell back to - and keeps
 * it, so an update does not repaint their window.
 */
internal fun themeDefault(hasLibrary: Boolean, shownToday: String): String =
    if (hasLibrary) shownToday else AccentChoice.DEFAULT.name

/** [resolveAdvanced] for the theme: a stored name is kept as it is; otherwise decided once and saved. */
internal fun resolveTheme(stored: String?, hasLibrary: () -> Boolean, save: (String) -> Unit): String {
    if (stored != null) return stored
    return themeDefault(hasLibrary(), AccentChoice.SHOWN_FOR_UNKNOWN.name).also(save)
}

/** How far a wallpaper is darkened until the slider is moved. */
internal const val WALLPAPER_DIM_DEFAULT = 0.55f

/**
 * The saved choice, or - the first time only - the default, saved on the spot.
 * Saving it is the point: without it, a new user who adds a music folder
 * would look like an existing one on the next start and the controls would
 * appear by themselves. [hasLibrary] is only asked when nothing is saved yet.
 */
internal fun resolveAdvanced(stored: String?, hasLibrary: () -> Boolean, save: (Boolean) -> Unit): Boolean {
    if (stored != null) return stored.toBoolean()
    return advancedDefault(hasLibrary()).also(save)
}

/** [resolveAdvanced] for the tip: decided the first time only, and saved on the spot for the same reason. */
internal fun resolveTipsSeen(stored: String?, hasLibrary: () -> Boolean, save: (Boolean) -> Unit): Boolean {
    if (stored != null) return stored.toBoolean()
    return tipsSeenDefault(hasLibrary()).also(save)
}

internal fun shouldPromptForName(savedName: String, alreadyPrompted: Boolean): Boolean =
    savedName.isBlank() && !alreadyPrompted
