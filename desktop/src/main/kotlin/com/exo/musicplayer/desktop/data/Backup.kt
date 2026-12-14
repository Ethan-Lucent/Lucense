package com.exo.musicplayer.desktop.data

import com.exo.musicplayer.desktop.AppVersion
import com.exo.musicplayer.desktop.library.DesktopTrack
import com.exo.musicplayer.util.AudioTypes
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class MissingBackupTrack(
    val originalPath: String,
    val displayTitle: String,
    val displayArtist: String?,
    val plays: Int,
    val listenedMs: Long,
    val isFavourite: Boolean,
    val playlistNames: List<String>,
    val rating: Int
)

data class BackupMatchPlan(
    val resolved: Map<String, String>,
    val onDiskToAdd: List<File>,
    val missing: List<MissingBackupTrack>
)

data class BackupRestoreResult(
    val summary: String,
    val matchedCount: Int,
    val autoAddedFiles: List<File>,
    val missingTracks: List<MissingBackupTrack>,
    val settingsRestored: Boolean,
    val wallpaperRestored: Boolean
)

/**
 * Full-fidelity Lucense backup & cross-machine restore.
 *
 * Version 2 backups are `.zip` archives holding `backup.json` (play events with
 * exact timestamps/weather, favourites, ratings, playlists, smart playlists,
 * custom album orders, track effects, lyrics, original tags, cover URLs,
 * loudness levels, bulk marks, linked files, queue state, and all settings) plus
 * `wallpaper.img` and cached lyric translations.
 *
 * Legacy version 1 `.txt` backups (`lucense-backup\t1` / `resonate-backup\t1`)
 * remain fully readable so older Windows/Linux backups restore seamlessly.
 */
object Backup {

    private const val HEADER = "lucense-backup"
    private const val WAS = "resonate-backup"
    private const val FORMAT_V2 = 2
    private const val JSON_ENTRY = "backup.json"
    private const val WALLPAPER_ENTRY = "wallpaper.img"
    private const val TRANSLATIONS_PREFIX = "translations/"

    class SavedList(val name: String, val paths: List<String>, val createdAt: Long = 0L)

    class SavedSmartList(val name: String, val rule: String, val createdAt: Long = 0L)

    class SavedLevel(val dbfs: Float, val peak: Float)

    class SavedQueue(
        val lastTrack: String,
        val lastPosition: Long,
        val queuePaths: List<String>,
        val orderPaths: List<String>
    )

    class Snapshot(
        val takenAt: Long,
        val formatVersion: Int = 1,
        val favourites: List<String>,
        val favouriteTimestamps: Map<String, Long> = emptyMap(),
        val plays: Map<String, Int>,
        val listened: Map<String, Long>,
        val playEvents: List<PlayEventRow> = emptyList(),
        val ratings: Map<String, Int> = emptyMap(),
        val playlists: List<SavedList>,
        val smartPlaylists: List<SavedSmartList> = emptyList(),
        val albumOrders: Map<String, List<String>> = emptyMap(),
        val trackFx: Map<String, String> = emptyMap(),
        val lyrics: List<StoredLyricsRow> = emptyList(),
        val originalTags: List<StoredOriginalRow> = emptyList(),
        val coverUrls: Map<String, String> = emptyMap(),
        val levels: Map<String, SavedLevel> = emptyMap(),
        val marks: List<StoredMarkRow> = emptyList(),
        val linkedFiles: List<String> = emptyList(),
        val trackMeta: Map<String, BackupTrackMeta> = emptyMap(),
        val settings: Map<String, String>,
        val queue: SavedQueue? = null,
        val sourceZip: File? = null
    ) {
        val entries: Int
            get() = favourites.size +
                maxOf(plays.size, playEvents.size) +
                ratings.size +
                playlists.sumOf { it.paths.size } +
                smartPlaylists.size +
                trackFx.size +
                lyrics.size +
                settings.size

        fun referencedPaths(): Set<String> = buildSet {
            addAll(favourites)
            addAll(plays.keys)
            addAll(listened.keys)
            playEvents.forEach { add(it.path) }
            addAll(ratings.keys)
            playlists.forEach { addAll(it.paths) }
            albumOrders.values.forEach { addAll(it) }
            addAll(trackFx.keys)
            lyrics.forEach { add(it.path) }
            originalTags.forEach { add(it.path) }
            addAll(coverUrls.keys)
            addAll(levels.keys)
            marks.forEach { add(it.path) }
            addAll(linkedFiles)
            queue?.let { q ->
                if (q.lastTrack.isNotBlank()) add(q.lastTrack)
                addAll(q.queuePaths)
                addAll(q.orderPaths)
            }
        }
    }

    val folder: File by lazy { File(AppDirs.root, "backups").also { it.mkdirs() } }

    /** Newest first, including both `.zip` (v2) and legacy `.txt` (v1) backups. */
    fun existing(): List<File> =
        folder.listFiles()
            ?.filter { it.isFile && (it.extension.equals("zip", true) || it.extension.equals("txt", true)) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    fun take(
        store: DesktopStore,
        settings: DesktopSettings,
        tracks: List<DesktopTrack> = emptyList(),
        appRoot: File = AppDirs.root
    ): File {
        val stamp = SimpleDateFormat("yyyy-MM-dd HHmm", Locale.ROOT).format(Date())
        var file = File(folder, "backup $stamp.zip")
        var n = 2
        while (file.exists()) {
            file = File(folder, "backup $stamp ($n).zip")
            n++
        }
        val tmp = File(folder, "${file.name}.tmp")
        val now = System.currentTimeMillis()

        val playEvents = store.allPlayEvents()
        val favRows = store.allFavourites()
        val ratings = store.ratings()
        val playlists = store.allPlaylistsWithPaths()
        val smartPlaylists = store.allSmartPlaylists()
        val albumOrders = store.albumOrders()
        val trackFx = store.allTrackFx()
        val lyrics = store.allLyrics()
        val originals = store.allOriginals()
        val coverUrls = store.allCoverUrls()
        val levels = store.levels()
        val marks = store.allMarks()
        val linkedFiles = store.linkedFiles()
        val allSettings = settings.all()
        val savedQueue = DesktopQueueMemory.load(File(appRoot, "last-queue.txt"))

        val metaByPath = LinkedHashMap<String, BackupTrackMeta>()
        store.backupTrackMeta().forEach { (p, m) -> metaByPath[p] = m }
        store.libraryCache().forEach { (p, cached) ->
            cached.track?.let { t ->
                metaByPath[p] = BackupTrackMeta(p, t.title, t.artist, t.album, t.durationMs)
            }
        }
        tracks.forEach { t ->
            val p = t.file.absolutePath
            metaByPath[p] = BackupTrackMeta(p, t.title, t.artist, t.album, t.durationMs)
        }

        val root = JSONObject().apply {
            put("formatVersion", FORMAT_V2)
            put("takenAt", now)
            put("appVersion", AppVersion.name)
            put("os", System.getProperty("os.name").orEmpty())

            put("playEvents", JSONArray().apply {
                for (ev in playEvents) {
                    put(JSONObject().apply {
                        put("path", ev.path)
                        put("startedAt", ev.startedAt)
                        put("listenedMs", ev.listenedMs)
                        put("hourOfDay", ev.hourOfDay)
                        put("weatherGroup", ev.weatherGroup ?: JSONObject.NULL)
                    })
                }
            })

            put("favourites", JSONArray().apply {
                for (fav in favRows) {
                    put(JSONObject().apply {
                        put("path", fav.path)
                        put("addedAt", fav.addedAt)
                    })
                }
            })

            put("ratings", JSONObject().apply {
                ratings.forEach { (p, stars) -> put(p, stars) }
            })

            put("playlists", JSONArray().apply {
                for ((name, createdAt, paths) in playlists) {
                    put(JSONObject().apply {
                        put("name", name)
                        put("createdAt", createdAt)
                        put("paths", JSONArray(paths))
                    })
                }
            })

            put("smartPlaylists", JSONArray().apply {
                for ((name, rule, createdAt) in smartPlaylists) {
                    put(JSONObject().apply {
                        put("name", name)
                        put("rule", rule)
                        put("createdAt", createdAt)
                    })
                }
            })

            put("albumOrders", JSONObject().apply {
                albumOrders.forEach { (key, paths) -> put(key, JSONArray(paths)) }
            })

            put("trackFx", JSONObject().apply {
                trackFx.forEach { (p, fx) -> put(p, fx) }
            })

            put("lyrics", JSONArray().apply {
                for (row in lyrics) {
                    put(JSONObject().apply {
                        put("path", row.path)
                        put("plain", row.plain ?: JSONObject.NULL)
                        put("synced", row.synced ?: JSONObject.NULL)
                        put("source", row.source)
                        put("updatedAt", row.updatedAt)
                    })
                }
            })

            put("originalTags", JSONArray().apply {
                for (orig in originals) {
                    put(JSONObject().apply {
                        put("path", orig.path)
                        put("title", orig.title ?: JSONObject.NULL)
                        put("artist", orig.artist ?: JSONObject.NULL)
                        put("album", orig.album ?: JSONObject.NULL)
                        put("year", orig.year ?: JSONObject.NULL)
                        put("genre", orig.genre ?: JSONObject.NULL)
                        put("capturedAt", orig.capturedAt)
                    })
                }
            })

            put("coverUrls", JSONObject().apply {
                coverUrls.forEach { (p, url) -> put(p, url) }
            })

            put("levels", JSONObject().apply {
                levels.forEach { (p, pair) ->
                    put(p, JSONObject().apply {
                        put("dbfs", pair.first.toDouble())
                        put("peak", pair.second.toDouble())
                    })
                }
            })

            put("marks", JSONArray().apply {
                for (m in marks) {
                    put(JSONObject().apply {
                        put("path", m.path)
                        put("artCheckedAt", m.artCheckedAt ?: JSONObject.NULL)
                        put("identifiedAt", m.identifiedAt ?: JSONObject.NULL)
                        put("lyricsCheckedAt", m.lyricsCheckedAt ?: JSONObject.NULL)
                        put("fingerprintedAt", m.fingerprintedAt ?: JSONObject.NULL)
                    })
                }
            })

            put("linkedFiles", JSONArray(linkedFiles.toList()))

            put("trackMeta", JSONObject().apply {
                metaByPath.forEach { (p, m) ->
                    put(p, JSONObject().apply {
                        put("title", m.title ?: JSONObject.NULL)
                        put("artist", m.artist ?: JSONObject.NULL)
                        put("album", m.album ?: JSONObject.NULL)
                        put("durationMs", m.durationMs)
                    })
                }
            })

            put("settings", JSONObject().apply {
                allSettings.forEach { (k, v) -> put(k, v) }
            })

            put("queue", JSONObject().apply {
                put("lastTrack", settings.lastTrack)
                put("lastPosition", settings.lastPosition)
                put("queuePaths", JSONArray(savedQueue?.queuePaths.orEmpty()))
                put("orderPaths", JSONArray(savedQueue?.orderPaths.orEmpty()))
            })
        }

        try {
            ZipOutputStream(tmp.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(JSON_ENTRY))
                zip.write(root.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                val wallpaper = File(appRoot, WALLPAPER_ENTRY)
                if (wallpaper.isFile) {
                    zip.putNextEntry(ZipEntry(WALLPAPER_ENTRY))
                    wallpaper.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }

                val translationsDir = File(appRoot, "translations")
                if (translationsDir.isDirectory) {
                    translationsDir.walkTopDown().filter { it.isFile }.forEach { tr ->
                        val rel = translationsDir.toPath().relativize(tr.toPath()).toString().replace('\\', '/')
                        zip.putNextEntry(ZipEntry("$TRANSLATIONS_PREFIX$rel"))
                        tr.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            }

            try {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Throwable) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            throw t
        }
        return file
    }

    fun read(file: File): Snapshot? {
        if (!file.isFile) return null
        val isZip = file.extension.equals("zip", ignoreCase = true) || hasZipMagic(file)
        return if (isZip) readV2Zip(file) else readV1Text(file)
    }

    private fun hasZipMagic(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val buf = ByteArray(2)
            input.read(buf) == 2 && buf[0] == 'P'.code.toByte() && buf[1] == 'K'.code.toByte()
        }
    }.getOrDefault(false)

    private fun readV2Zip(file: File): Snapshot? = runCatching {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry(JSON_ENTRY) ?: return null
            val text = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
            val root = JSONObject(text)
            val takenAt = root.optLong("takenAt", file.lastModified())
            val formatVersion = root.optInt("formatVersion", FORMAT_V2)

            val playEvents = mutableListOf<PlayEventRow>()
            val plays = mutableMapOf<String, Int>()
            val listened = mutableMapOf<String, Long>()
            root.optJSONArray("playEvents")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val path = o.optString("path")
                    if (path.isBlank()) continue
                    val ms = o.optLong("listenedMs", 0L)
                    val ev = PlayEventRow(
                        path = path,
                        startedAt = o.optLong("startedAt", takenAt),
                        listenedMs = ms,
                        hourOfDay = o.optInt("hourOfDay", 0),
                        weatherGroup = o.optNullableString("weatherGroup")
                    )
                    playEvents += ev
                    listened[path] = (listened[path] ?: 0L) + ms
                    if (ms >= DesktopStore.QUALIFYING_MS) {
                        plays[path] = (plays[path] ?: 0) + 1
                    }
                }
            }

            val favourites = mutableListOf<String>()
            val favouriteTimestamps = mutableMapOf<String, Long>()
            root.optJSONArray("favourites")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val item = arr.get(i)
                    when (item) {
                        is JSONObject -> {
                            val p = item.optString("path")
                            if (p.isNotBlank()) {
                                favourites += p
                                favouriteTimestamps[p] = item.optLong("addedAt", takenAt)
                            }
                        }
                        is String -> if (item.isNotBlank()) favourites += item
                    }
                }
            }

            val ratings = mutableMapOf<String, Int>()
            root.optJSONObject("ratings")?.let { obj ->
                for (k in obj.keys()) ratings[k] = obj.optInt(k, 0)
            }

            val playlists = mutableListOf<SavedList>()
            root.optJSONArray("playlists")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val name = o.optString("name")
                    val createdAt = o.optLong("createdAt", takenAt)
                    val paths = o.optJSONArray("paths")?.toStringList().orEmpty()
                    if (name.isNotBlank()) playlists += SavedList(name, paths, createdAt)
                }
            }

            val smartPlaylists = mutableListOf<SavedSmartList>()
            root.optJSONArray("smartPlaylists")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val name = o.optString("name")
                    val rule = o.optString("rule")
                    val createdAt = o.optLong("createdAt", takenAt)
                    if (name.isNotBlank() && rule.isNotBlank()) smartPlaylists += SavedSmartList(name, rule, createdAt)
                }
            }

            val albumOrders = mutableMapOf<String, List<String>>()
            root.optJSONObject("albumOrders")?.let { obj ->
                for (k in obj.keys()) {
                    obj.optJSONArray(k)?.toStringList()?.let { albumOrders[k] = it }
                }
            }

            val trackFx = mutableMapOf<String, String>()
            root.optJSONObject("trackFx")?.let { obj ->
                for (k in obj.keys()) trackFx[k] = obj.optString(k)
            }

            val lyrics = mutableListOf<StoredLyricsRow>()
            root.optJSONArray("lyrics")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val p = o.optString("path")
                    if (p.isNotBlank()) {
                        lyrics += StoredLyricsRow(
                            path = p,
                            plain = o.optNullableString("plain"),
                            synced = o.optNullableString("synced"),
                            source = o.optString("source", "Backup"),
                            updatedAt = o.optLong("updatedAt", takenAt)
                        )
                    }
                }
            }

            val originalTags = mutableListOf<StoredOriginalRow>()
            root.optJSONArray("originalTags")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val p = o.optString("path")
                    if (p.isNotBlank()) {
                        originalTags += StoredOriginalRow(
                            path = p,
                            title = o.optNullableString("title"),
                            artist = o.optNullableString("artist"),
                            album = o.optNullableString("album"),
                            year = o.optNullableString("year"),
                            genre = o.optNullableString("genre"),
                            capturedAt = o.optLong("capturedAt", takenAt)
                        )
                    }
                }
            }

            val coverUrls = mutableMapOf<String, String>()
            root.optJSONObject("coverUrls")?.let { obj ->
                for (k in obj.keys()) coverUrls[k] = obj.optString(k)
            }

            val levels = mutableMapOf<String, SavedLevel>()
            root.optJSONObject("levels")?.let { obj ->
                for (k in obj.keys()) {
                    val l = obj.optJSONObject(k) ?: continue
                    levels[k] = SavedLevel(l.optDouble("dbfs", 0.0).toFloat(), l.optDouble("peak", 1.0).toFloat())
                }
            }

            val marks = mutableListOf<StoredMarkRow>()
            root.optJSONArray("marks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val p = o.optString("path")
                    if (p.isNotBlank()) {
                        marks += StoredMarkRow(
                            path = p,
                            artCheckedAt = o.optNullableLong("artCheckedAt"),
                            identifiedAt = o.optNullableLong("identifiedAt"),
                            lyricsCheckedAt = o.optNullableLong("lyricsCheckedAt"),
                            fingerprintedAt = o.optNullableLong("fingerprintedAt")
                        )
                    }
                }
            }

            val linkedFiles = root.optJSONArray("linkedFiles")?.toStringList().orEmpty()

            val trackMeta = mutableMapOf<String, BackupTrackMeta>()
            root.optJSONObject("trackMeta")?.let { obj ->
                for (k in obj.keys()) {
                    val m = obj.optJSONObject(k) ?: continue
                    trackMeta[k] = BackupTrackMeta(
                        path = k,
                        title = m.optNullableString("title"),
                        artist = m.optNullableString("artist"),
                        album = m.optNullableString("album"),
                        durationMs = m.optLong("durationMs", 0L)
                    )
                }
            }

            val settingsMap = mutableMapOf<String, String>()
            root.optJSONObject("settings")?.let { obj ->
                for (k in obj.keys()) settingsMap[k] = obj.optString(k)
            }

            val queue = root.optJSONObject("queue")?.let { q ->
                SavedQueue(
                    lastTrack = q.optString("lastTrack"),
                    lastPosition = q.optLong("lastPosition", 0L),
                    queuePaths = q.optJSONArray("queuePaths")?.toStringList().orEmpty(),
                    orderPaths = q.optJSONArray("orderPaths")?.toStringList().orEmpty()
                )
            }

            Snapshot(
                takenAt = takenAt,
                formatVersion = formatVersion,
                favourites = favourites,
                favouriteTimestamps = favouriteTimestamps,
                plays = plays,
                listened = listened,
                playEvents = playEvents,
                ratings = ratings,
                playlists = playlists,
                smartPlaylists = smartPlaylists,
                albumOrders = albumOrders,
                trackFx = trackFx,
                lyrics = lyrics,
                originalTags = originalTags,
                coverUrls = coverUrls,
                levels = levels,
                marks = marks,
                linkedFiles = linkedFiles,
                trackMeta = trackMeta,
                settings = settingsMap,
                queue = queue,
                sourceZip = file
            )
        }
    }.getOrNull()

    private fun readV1Text(file: File): Snapshot? = runCatching {
        val lines = file.readLines()
        val marker = lines.firstOrNull()
        if (marker?.startsWith(HEADER) != true && marker?.startsWith(WAS) != true) return null
        var takenAt = file.lastModified()
        val favourites = mutableListOf<String>()
        val plays = mutableMapOf<String, Int>()
        val listened = mutableMapOf<String, Long>()
        val playlists = mutableListOf<SavedList>()
        val settings = mutableMapOf<String, String>()
        var current: MutableList<String>? = null
        var currentName: String? = null

        fun closePlaylist() {
            val name = currentName ?: return
            playlists.add(SavedList(name, current.orEmpty().toList()))
            currentName = null
            current = null
        }

        for (line in lines.drop(1)) {
            val parts = line.split('\t')
            when (parts.firstOrNull()) {
                "taken" -> takenAt = parts.getOrNull(1)?.toLongOrNull() ?: takenAt
                "fav" -> parts.getOrNull(1)?.let { favourites.add(it) }
                "play" -> {
                    val path = parts.getOrNull(1)
                    val count = parts.getOrNull(2)?.toIntOrNull()
                    if (path != null && count != null) plays[path] = count
                }
                "listen" -> {
                    val path = parts.getOrNull(1)
                    val ms = parts.getOrNull(2)?.toLongOrNull()
                    if (path != null && ms != null) listened[path] = ms
                }
                "playlist" -> {
                    closePlaylist()
                    currentName = parts.getOrNull(1)
                    current = mutableListOf()
                }
                "track" -> parts.getOrNull(1)?.let { current?.add(it) }
                "setting" -> {
                    val key = parts.getOrNull(1)
                    val value = parts.getOrNull(2)
                    if (key != null && value != null) settings[key] = value
                }
            }
        }
        closePlaylist()
        Snapshot(
            takenAt = takenAt,
            formatVersion = 1,
            favourites = favourites,
            plays = plays,
            listened = listened,
            playlists = playlists,
            settings = settings
        )
    }.getOrNull()

    /**
     * Backwards-compatible v1 restore entrypoint (used when callers don't pass library tracks or settings).
     */
    fun restore(store: DesktopStore, snapshot: Snapshot): String =
        restore(
            store = store,
            settings = null,
            snapshot = snapshot,
            matchPlan = BackupMatchPlan(emptyMap(), emptyList(), emptyList())
        ).summary

    fun restore(
        store: DesktopStore,
        settings: DesktopSettings?,
        snapshot: Snapshot,
        matchPlan: BackupMatchPlan,
        appRoot: File = AppDirs.root,
        existingLibraryPaths: Set<String> = emptySet()
    ): BackupRestoreResult {
        fun remap(path: String): String = matchPlan.resolved[path] ?: path

        // Pre-resolve filesystem checks outside the SQLite transaction so disk stat/realpath
        // calls never run while holding the database lock.
        fun isInExistingLibrary(f: File): Boolean {
            if (existingLibraryPaths.isEmpty()) return false
            val canon = runCatching { f.canonicalPath }.getOrDefault(f.absolutePath)
            return canon in existingLibraryPaths || f.absolutePath in existingLibraryPaths
        }
        val onDiskLinked = mutableListOf<File>()
        snapshot.linkedFiles.forEach { raw ->
            val mapped = remap(raw)
            val f = File(mapped)
            if (f.isFile && AudioTypes.isProbablyAudio(null, f.name) && !isInExistingLibrary(f)) {
                onDiskLinked += f
            }
        }
        val filteredOnDiskToAdd = matchPlan.onDiskToAdd.filter { f -> !isInExistingLibrary(f) }
        val linkedToPersist = (onDiskLinked + filteredOnDiskToAdd).distinctBy { it.absolutePath }

        val staleToMerge = matchPlan.resolved.filter { (raw, target) -> raw != target }
        val missingPaths = matchPlan.missing.mapTo(HashSet()) { it.originalPath }
        val metaToSave = matchPlan.missing.map { m ->
            val snapshotMeta = snapshot.trackMeta[m.originalPath]
            BackupTrackMeta(
                path = m.originalPath,
                title = snapshotMeta?.title ?: m.displayTitle,
                artist = snapshotMeta?.artist ?: m.displayArtist,
                album = snapshotMeta?.album,
                durationMs = snapshotMeta?.durationMs ?: 0L
            )
        }
        val resolvedRawPaths = snapshot.referencedPaths().filter { it !in missingPaths }

        var listsCreated = 0
        var listsMerged = 0
        var playsRestored = 0

        store.inTransaction {
            // First collapse any pre-existing stale DB entries (e.g. from an earlier unmapped Windows/Linux
            // import) onto their matched local paths so restoring below cannot double songs or counts.
            if (staleToMerge.isNotEmpty()) {
                store.remapPaths(staleToMerge)
            }

            // Favourites
            snapshot.favourites.forEach { raw ->
                val path = remap(raw)
                val ts = snapshot.favouriteTimestamps[raw]
                if (ts != null) store.setFavouriteWithTime(path, ts) else store.setFavourite(path, true)
            }

            // Ratings
            snapshot.ratings.forEach { (raw, stars) ->
                if (stars > 0) store.setRating(remap(raw), stars)
            }

            // Playlists: create if new, or merge missing tracks if a playlist with that name already exists.
            val byName = store.playlists().associateBy { it.name }.toMutableMap()
            snapshot.playlists.forEach { saved ->
                val mappedPaths = saved.paths.map(::remap).distinct()
                if (mappedPaths.isEmpty()) return@forEach
                val existing = byName[saved.name]
                if (existing == null) {
                    val id = store.createPlaylist(saved.name)
                    store.addToPlaylist(id, mappedPaths)
                    byName[saved.name] = StoredPlaylist(id, saved.name, mappedPaths.size)
                    listsCreated++
                } else {
                    val alreadyIn = store.playlistPaths(existing.id).toSet()
                    val toAdd = mappedPaths.filter { it !in alreadyIn }
                    if (toAdd.isNotEmpty()) {
                        store.addToPlaylist(existing.id, toAdd)
                        listsMerged++
                    }
                }
            }

            // Smart playlists
            val existingSmart = store.smartPlaylists().mapTo(HashSet()) { it.name }
            snapshot.smartPlaylists.forEach { smart ->
                if (existingSmart.add(smart.name)) {
                    store.createSmart(smart.name, smart.rule)
                }
            }

            // Album orders
            val existingOrders = store.albumOrders()
            snapshot.albumOrders.forEach { (key, paths) ->
                if (key !in existingOrders && paths.isNotEmpty()) {
                    store.saveAlbumOrder(key, paths.map(::remap).distinct())
                }
            }

            // Track FX, lyrics, original tags, cover URLs, loudness levels, marks
            snapshot.trackFx.forEach { (raw, fx) ->
                val p = remap(raw)
                if (store.fxFor(p) == null) store.saveFx(p, fx)
            }
            snapshot.lyrics.forEach { row ->
                store.saveLyricsWithTime(row.copy(path = remap(row.path)))
            }
            snapshot.originalTags.forEach { row ->
                store.saveOriginalWithTime(row.copy(path = remap(row.path)))
            }
            snapshot.coverUrls.forEach { (raw, url) ->
                val p = remap(raw)
                if (store.coverUrl(p) == null) store.saveCoverUrl(p, url)
            }
            snapshot.levels.forEach { (raw, lvl) ->
                store.saveLevel(remap(raw), lvl.dbfs, lvl.peak)
            }
            snapshot.marks.forEach { m ->
                store.saveMark(m.copy(path = remap(m.path)))
            }

            linkedToPersist.forEach { f ->
                store.addLinkedFile(f.absolutePath)
            }

            // Play history & Most played stats
            playsRestored = if (snapshot.playEvents.isNotEmpty()) {
                val remappedEvents = snapshot.playEvents.map { ev ->
                    ev.copy(path = remap(ev.path))
                }
                store.insertPlayEvents(remappedEvents)
            } else {
                restoreV1PlayHistory(store, snapshot, ::remap)
            }

            // Cache metadata for unresolved paths so Stats / Missing dialog show clean names across restarts.
            if (metaToSave.isNotEmpty()) {
                store.saveBackupTrackMeta(metaToSave)
            }
            // Clean up any stale backup_track_meta for paths that were resolved.
            if (resolvedRawPaths.isNotEmpty()) {
                store.deleteBackupTrackMeta(resolvedRawPaths)
            }
        }

        // Settings
        var settingsRestored = false
        if (settings != null && snapshot.settings.isNotEmpty()) {
            settings.restoreAll(snapshot.settings, ::remap)
            settingsRestored = true
        }

        // Queue memory
        snapshot.queue?.let { q ->
            val remappedQueue = q.queuePaths.map(::remap)
            val remappedOrder = q.orderPaths.map(::remap)
            if (remappedQueue.isNotEmpty() || remappedOrder.isNotEmpty()) {
                DesktopQueueMemory.save(remappedQueue, remappedOrder, File(appRoot, "last-queue.txt"))
            }
        }

        // Wallpaper and cached translations from v2 zip
        var wallpaperRestored = false
        val zipFile = snapshot.sourceZip
        if (zipFile != null && zipFile.isFile) {
            runCatching {
                ZipFile(zipFile).use { zip ->
                    zip.getEntry(WALLPAPER_ENTRY)?.let { wpEntry ->
                        val target = File(appRoot, WALLPAPER_ENTRY)
                        val tmpWp = File(appRoot, "$WALLPAPER_ENTRY.tmp")
                        target.parentFile?.mkdirs()
                        try {
                            zip.getInputStream(wpEntry).use { input ->
                                tmpWp.outputStream().use { input.copyTo(it) }
                            }
                            try {
                                Files.move(tmpWp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                            } catch (_: Throwable) {
                                Files.move(tmpWp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                            }
                            wallpaperRestored = true
                        } finally {
                            if (tmpWp.exists()) runCatching { tmpWp.delete() }
                        }
                    }
                    val translationsRoot = File(appRoot, "translations").apply { mkdirs() }.canonicalFile
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (!entry.isDirectory && entry.name.startsWith(TRANSLATIONS_PREFIX)) {
                            val rel = entry.name.removePrefix(TRANSLATIONS_PREFIX)
                            if (rel.isBlank()) continue
                            val out = File(translationsRoot, rel).canonicalFile
                            if (!out.path.startsWith(translationsRoot.path + File.separator)) continue
                            out.parentFile?.mkdirs()
                            if (!out.exists()) {
                                zip.getInputStream(entry).use { input ->
                                    out.outputStream().use { input.copyTo(it) }
                                }
                            }
                        }
                    }
                }
            }
        }

        val autoFiles = (filteredOnDiskToAdd + onDiskLinked).distinctBy {
            runCatching { it.canonicalPath }.getOrDefault(it.absolutePath)
        }
        val parts = buildList {
            add("${snapshot.favourites.size} favourites")
            add("${listsCreated + listsMerged} playlists")
            add("$playsRestored plays")
            if (settingsRestored) add("settings")
            if (autoFiles.isNotEmpty()) add("${autoFiles.size} songs added")
            if (matchPlan.missing.isNotEmpty()) add("${matchPlan.missing.size} missing")
        }
        return BackupRestoreResult(
            summary = parts.joinToString(", "),
            matchedCount = matchPlan.resolved.size,
            autoAddedFiles = autoFiles,
            missingTracks = matchPlan.missing,
            settingsRestored = settingsRestored,
            wallpaperRestored = wallpaperRestored
        )
    }

    private fun restoreV1PlayHistory(
        store: DesktopStore,
        snapshot: Snapshot,
        remap: (String) -> String
    ): Int {
        val counted = store.playCountByPath().toMutableMap()
        val listenedExisting = store.listenTimeByPath().toMutableMap()
        val events = mutableListOf<PlayEventRow>()
        val allPaths = (snapshot.plays.keys + snapshot.listened.keys).distinct()
        val baseTime = snapshot.takenAt.takeIf { it > 0L } ?: System.currentTimeMillis()
        var seq = 0

        for (raw in allPaths) {
            val targetPath = remap(raw)
            val count = snapshot.plays[raw] ?: 0
            val totalMs = snapshot.listened[raw] ?: 0L
            val existingCount = counted[targetPath] ?: 0
            val missing = (count - existingCount).coerceAtLeast(0)

            if (missing > 0) {
                val existingMs = listenedExisting[targetPath] ?: 0L
                val remainingMs = (totalMs - existingMs).coerceAtLeast(0L)
                // Every restored play must reach QUALIFYING_MS (30s) so Stats / Most listened count it.
                val perPlayBase = if (remainingMs >= missing * DesktopStore.QUALIFYING_MS) {
                    remainingMs / missing
                } else {
                    DesktopStore.QUALIFYING_MS
                }
                val remainder = if (remainingMs >= missing * DesktopStore.QUALIFYING_MS) {
                    remainingMs % missing
                } else {
                    0L
                }
                var addedMs = 0L
                for (i in 0 until missing) {
                    val ms = if (i == 0) perPlayBase + remainder else perPlayBase
                    addedMs += ms
                    events += PlayEventRow(
                        path = targetPath,
                        startedAt = baseTime - ((seq++) * 1000L),
                        listenedMs = ms,
                        hourOfDay = 12,
                        weatherGroup = null
                    )
                }
                counted[targetPath] = existingCount + missing
                listenedExisting[targetPath] = existingMs + addedMs
            } else if (count == 0 && totalMs > 0L && (listenedExisting[targetPath] ?: 0L) == 0L) {
                events += PlayEventRow(
                    path = targetPath,
                    startedAt = baseTime - ((seq++) * 1000L),
                    listenedMs = totalMs,
                    hourOfDay = 12,
                    weatherGroup = null
                )
                listenedExisting[targetPath] = totalMs
            }
        }
        return store.insertPlayEvents(events)
    }

    /** Extracts just the filename across Windows (`\`) and Unix (`/`) paths. */
    fun crossPlatformFileName(path: String): String =
        path.substringAfterLast('/').substringAfterLast('\\')

    /** Extracts the immediate parent folder name across Windows (`\`) and Unix (`/`) paths. */
    fun crossPlatformParentName(path: String): String {
        val clean = path.trimEnd('/', '\\')
        val lastSep = maxOf(clean.lastIndexOf('/'), clean.lastIndexOf('\\'))
        if (lastSep <= 0) return ""
        val parent = clean.substring(0, lastSep)
        return crossPlatformFileName(parent)
    }

    /**
     * Normalizes a track filename or title for cross-OS matching (Windows `yt-dlp`
     * fullwidth substitutes like `｜` / `？` vs Linux UTF-8 punctuation, case, whitespace).
     */
    fun normalizeTrackName(name: String): String {
        val nfkc = Normalizer.normalize(name, Normalizer.Form.NFKC)
        val sb = StringBuilder(nfkc.length)
        var lastSpace = true
        for (ch in nfkc) {
            val mapped = when (ch) {
                '｜' -> '|'
                '？' -> '?'
                '／' -> '/'
                '：' -> ':'
                '＂' -> '"'
                '＊' -> '*'
                '＜' -> '<'
                '＞' -> '>'
                else -> ch
            }
            if (mapped.isLetterOrDigit()) {
                sb.append(mapped.lowercaseChar())
                lastSpace = false
            } else if (!lastSpace) {
                sb.append(' ')
                lastSpace = true
            }
        }
        val end = if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') sb.length - 1 else sb.length
        return sb.substring(0, end)
    }

    fun stripExtension(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) fileName.substring(0, dot) else fileName
    }

    private val TRAILING_DUP_REGEX = Regex("""(?i)\s*(?:\(\d+\)|\[\d+\]|\(\s*(?:copy|trimmed)\s*\)|\[\s*(?:copy|trimmed)\s*\])\s*$""")
    private val NOISE_TAG_REGEX = Regex(
        """(?i)\s*[\(\[]\s*(?:official\s+(?:(?:music|lyric|lyrics|audio)\s+)?video|official\s+(?:audio|visualizer)|lyric\s+video|lyrics?|audio\s+only|visualizer|music\s+video|full\s+hd|4k|hd|mv)\s*[\)\]]"""
    )

    /**
     * Strips download duplicate suffixes (`(2)`, `(trimmed)`) and video/upload
     * labels (`(Official Visualizer)`, `(LYRIC VIDEO)`, `[Lyrics]`) while keeping
     * musical variant tags (`slowed`, `reverb`, `sped up`, `remix`, `live`).
     */
    fun cleanTrackLabel(raw: String): String {
        var current = raw.trim()
        while (true) {
            val withoutNoise = NOISE_TAG_REGEX.replace(current, "").trim()
            val withoutDup = TRAILING_DUP_REGEX.replace(withoutNoise, "").trim()
            if (withoutDup == current) break
            current = withoutDup
        }
        return current
    }
}

/**
 * Matches paths stored inside a [Backup.Snapshot] against tracks in the current
 * library and files present on disk, surfacing any remaining unresolved songs
 * ordered with Most Listened first.
 */
object BackupTrackMatcher {

    fun matchSnapshot(snapshot: Backup.Snapshot, libraryTracks: List<DesktopTrack>): BackupMatchPlan {
        val index = TrackIndex(libraryTracks)
        val resolved = LinkedHashMap<String, String>()
        val onDiskToAdd = LinkedHashMap<String, File>()
        val missingList = mutableListOf<MissingBackupTrack>()

        val playlistNamesByPath = HashMap<String, MutableList<String>>()
        for (pl in snapshot.playlists) {
            for (p in pl.paths) {
                playlistNamesByPath.getOrPut(p) { mutableListOf() }.add(pl.name)
            }
        }
        val favSet = snapshot.favourites.toHashSet()

        for (raw in snapshot.referencedPaths()) {
            val meta = snapshot.trackMeta[raw]
            val matched = index.findBest(raw, meta)
            if (matched != null) {
                resolved[raw] = matched.file.absolutePath
                continue
            }
            val diskFile = File(raw)
            if (diskFile.isFile && AudioTypes.isProbablyAudio(null, diskFile.name)) {
                val abs = diskFile.absolutePath
                resolved[raw] = abs
                onDiskToAdd[abs] = diskFile
                continue
            }

            val fileName = Backup.crossPlatformFileName(raw)
            val fallbackTitle = Backup.stripExtension(fileName).ifBlank { raw }
            val plays = snapshot.plays[raw] ?: 0
            val listenedMs = snapshot.listened[raw] ?: 0L
            val isFav = raw in favSet
            val pls = playlistNamesByPath[raw].orEmpty().distinct()
            val rating = snapshot.ratings[raw] ?: 0
            missingList += MissingBackupTrack(
                originalPath = raw,
                displayTitle = meta?.title?.takeIf { it.isNotBlank() } ?: fallbackTitle,
                displayArtist = meta?.artist?.takeIf { it.isNotBlank() },
                plays = plays,
                listenedMs = listenedMs,
                isFavourite = isFav,
                playlistNames = pls,
                rating = rating
            )
        }

        missingList.sortWith(
            compareByDescending<MissingBackupTrack> { it.listenedMs }
                .thenByDescending { it.plays }
                .thenByDescending { it.isFavourite }
                .thenByDescending { it.playlistNames.size }
                .thenBy { it.displayTitle.lowercase(Locale.ROOT) }
        )
        return BackupMatchPlan(
            resolved = resolved,
            onDiskToAdd = onDiskToAdd.values.toList(),
            missing = missingList
        )
    }

    fun matchMissing(
        missing: List<MissingBackupTrack>,
        candidates: List<DesktopTrack>,
        metaByPath: Map<String, BackupTrackMeta> = emptyMap()
    ): Map<String, DesktopTrack> {
        if (missing.isEmpty() || candidates.isEmpty()) return emptyMap()
        val index = TrackIndex(candidates)
        return buildMap {
            for (item in missing) {
                val hit = index.findBest(item.originalPath, metaByPath[item.originalPath])
                if (hit != null) put(item.originalPath, hit)
            }
        }
    }

    /** Matches raw missing/stale DB paths against [candidates] using path + optional metadata. */
    fun matchPaths(
        paths: Collection<String>,
        candidates: List<DesktopTrack>,
        metaByPath: Map<String, BackupTrackMeta> = emptyMap()
    ): Map<String, DesktopTrack> {
        if (paths.isEmpty() || candidates.isEmpty()) return emptyMap()
        val index = TrackIndex(candidates)
        return buildMap {
            for (path in paths) {
                val hit = index.findBest(path, metaByPath[path])
                if (hit != null) put(path, hit)
            }
        }
    }

    private class TrackIndex(tracks: List<DesktopTrack>) {
        private val byExactPath = tracks.associateBy { it.file.absolutePath }
        private val byNameExact = tracks.groupBy { it.file.name }
        private val byNameLower = tracks.groupBy { it.file.name.lowercase(Locale.ROOT) }
        private val byNormName = tracks.groupBy { Backup.normalizeTrackName(it.file.name) }
        private val byNormStem = tracks.groupBy { Backup.normalizeTrackName(Backup.stripExtension(it.file.name)) }
        private val byCleanStem = tracks.groupBy {
            Backup.normalizeTrackName(Backup.cleanTrackLabel(Backup.stripExtension(it.file.name)))
        }
        private val byArtistTitle = HashMap<String, MutableList<DesktopTrack>>()
        private val byTitleArtist = HashMap<String, MutableList<DesktopTrack>>()
        private val byTitleOnly = HashMap<String, MutableList<DesktopTrack>>()

        init {
            for (t in tracks) {
                val rawTitle = t.title.trim()
                val cleanTitle = Backup.cleanTrackLabel(rawTitle)
                val artist = t.artist?.trim().orEmpty()
                for (titleForm in listOf(rawTitle, cleanTitle).distinct()) {
                    if (titleForm.isBlank()) continue
                    val nt = Backup.normalizeTrackName(titleForm)
                    if (nt.isNotBlank()) {
                        byTitleOnly.getOrPut(nt) { mutableListOf() }.addDistinct(t)
                    }
                    if (artist.isNotBlank()) {
                        val at = Backup.normalizeTrackName("$artist $titleForm")
                        val ta = Backup.normalizeTrackName("$titleForm $artist")
                        if (at.isNotBlank()) byArtistTitle.getOrPut(at) { mutableListOf() }.addDistinct(t)
                        if (ta.isNotBlank()) byTitleArtist.getOrPut(ta) { mutableListOf() }.addDistinct(t)
                    }
                }
            }
        }

        private fun MutableList<DesktopTrack>.addDistinct(track: DesktopTrack) {
            if (none { it.file.absolutePath == track.file.absolutePath }) add(track)
        }

        fun findBest(rawPath: String, meta: BackupTrackMeta?): DesktopTrack? {
            byExactPath[rawPath]?.let { return it }

            val fileName = Backup.crossPlatformFileName(rawPath)
            val parent = Backup.crossPlatformParentName(rawPath)
            var cleanStem = ""
            if (fileName.isNotBlank()) {
                pickCandidate(byNameExact[fileName], parent, meta)?.let { return it }
                pickCandidate(byNameLower[fileName.lowercase(Locale.ROOT)], parent, meta)?.let { return it }

                val normFull = Backup.normalizeTrackName(fileName)
                if (normFull.isNotBlank()) {
                    pickCandidate(byNormName[normFull], parent, meta)?.let { return it }
                }

                val rawStem = Backup.stripExtension(fileName)
                val normStem = Backup.normalizeTrackName(rawStem)
                if (normStem.isNotBlank()) {
                    val stemHits = byNormStem[normStem].orEmpty()
                    if (stemHits.size == 1) return stemHits.first()
                    pickCandidate(stemHits, parent, meta, requireTieBreak = true)?.let { return it }
                }

                val cleanedRawStem = Backup.cleanTrackLabel(rawStem)
                cleanStem = Backup.normalizeTrackName(cleanedRawStem)
                if (cleanStem.isNotBlank()) {
                    val cleanHits = byCleanStem[cleanStem].orEmpty()
                    if (cleanHits.size == 1) return cleanHits.first()
                    pickCandidate(cleanHits, parent, meta, requireTieBreak = true)?.let { return it }
                }
            }

            if (meta != null && !meta.title.isNullOrBlank()) {
                val cleanMetaTitle = Backup.cleanTrackLabel(meta.title)
                if (!meta.artist.isNullOrBlank()) {
                    for (tForm in listOf(meta.title, cleanMetaTitle).distinct()) {
                        val atKey = Backup.normalizeTrackName("${meta.artist} $tForm")
                        matchMetaList(byArtistTitle[atKey], parent, meta)?.let { return it }
                        val taKey = Backup.normalizeTrackName("$tForm ${meta.artist}")
                        matchMetaList(byTitleArtist[taKey], parent, meta)?.let { return it }
                    }
                } else {
                    for (tForm in listOf(meta.title, cleanMetaTitle).distinct()) {
                        val tKey = Backup.normalizeTrackName(tForm)
                        if (tKey.length >= 4) {
                            matchMetaList(byTitleOnly[tKey], parent, meta)?.let { return it }
                        }
                    }
                }
            }

            if (cleanStem.isNotBlank()) {
                matchMetaList(byArtistTitle[cleanStem], parent, meta)?.let { return it }
                matchMetaList(byTitleArtist[cleanStem], parent, meta)?.let { return it }
                if (cleanStem.length >= 4) {
                    matchMetaList(byTitleOnly[cleanStem], parent, meta)?.let { return it }
                }
            }
            return null
        }

        private fun artistCompatible(meta: BackupTrackMeta?, candidate: DesktopTrack): Boolean {
            val wanted = meta?.artist?.let(Backup::normalizeTrackName)?.takeIf { it.isNotBlank() } ?: return true
            val actual = candidate.artist?.let(Backup::normalizeTrackName)?.takeIf { it.isNotBlank() } ?: return true
            return wanted == actual || wanted in actual || actual in wanted
        }

        private fun matchMetaList(
            hits: List<DesktopTrack>?,
            parent: String,
            meta: BackupTrackMeta?
        ): DesktopTrack? {
            if (hits.isNullOrEmpty()) return null
            val compatible = hits.filter { artistCompatible(meta, it) }
            if (compatible.isEmpty()) return null
            if (compatible.size == 1) {
                val only = compatible.first()
                if (meta == null || meta.durationMs <= 0L || only.durationMs <= 0L ||
                    kotlin.math.abs(only.durationMs - meta.durationMs) <= 4_000L
                ) {
                    return only
                }
                return null
            }
            return pickCandidate(compatible, parent, meta, requireTieBreak = true)
        }

        private fun pickCandidate(
            candidates: List<DesktopTrack>?,
            parentName: String,
            meta: BackupTrackMeta?,
            requireTieBreak: Boolean = false
        ): DesktopTrack? {
            if (candidates.isNullOrEmpty()) return null
            if (candidates.size == 1) return candidates.first()

            if (parentName.isNotBlank()) {
                val sameParent = candidates.filter {
                    it.file.parentFile?.name.equals(parentName, ignoreCase = true)
                }
                if (sameParent.size == 1) return sameParent.first()
            }
            if (meta != null && meta.durationMs > 0L) {
                val closeDuration = candidates.filter {
                    it.durationMs > 0L && kotlin.math.abs(it.durationMs - meta.durationMs) <= 4_000L
                }
                if (closeDuration.size == 1) return closeDuration.first()
            }
            return if (requireTieBreak) null else candidates.first()
        }
    }
}

private fun JSONObject.optNullableString(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

private fun JSONObject.optNullableLong(key: String): Long? =
    if (!has(key) || isNull(key)) null else optLong(key)

private fun JSONArray.toStringList(): List<String> = buildList(length()) {
    for (i in 0 until length()) {
        val s = optString(i)
        if (s.isNotBlank()) add(s)
    }
}
