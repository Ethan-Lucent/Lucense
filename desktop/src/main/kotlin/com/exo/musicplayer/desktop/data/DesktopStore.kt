package com.exo.musicplayer.desktop.data

import com.exo.musicplayer.data.model.TrackPlayCount
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import org.sqlite.SQLiteConnection
import java.util.Calendar
import com.exo.musicplayer.desktop.library.DesktopTrack
import com.exo.musicplayer.desktop.library.FolderLibrary

data class StoredLyrics(
    val plain: String?,
    val synced: String?,
    val source: String
)

data class ListenRow(val path: String, val totalMs: Long, val plays: Int)

/** What a song's own file said, before the app wrote over it. */
data class StoredOriginal(
    val title: String?,
    val artist: String?,
    val album: String?,
    val year: String?,
    val genre: String?
)

/** A list written as a rule rather than as a set of songs. */
data class StoredSmartPlaylist(val id: Long, val name: String, val rule: String)

data class StoredPlaylist(val id: Long, val name: String, val size: Int)

data class PlayEventRow(
    val path: String,
    val startedAt: Long,
    val listenedMs: Long,
    val hourOfDay: Int,
    val weatherGroup: String?
)

data class FavouriteRow(val path: String, val addedAt: Long)

data class StoredLyricsRow(
    val path: String,
    val plain: String?,
    val synced: String?,
    val source: String,
    val updatedAt: Long
)

data class StoredOriginalRow(
    val path: String,
    val title: String?,
    val artist: String?,
    val album: String?,
    val year: String?,
    val genre: String?,
    val capturedAt: Long
)

data class StoredMarkRow(
    val path: String,
    val artCheckedAt: Long?,
    val identifiedAt: Long?,
    val lyricsCheckedAt: Long?,
    val fingerprintedAt: Long?
)

data class BackupTrackMeta(
    val path: String,
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationMs: Long
)

/**
 * Desktop persistence: listening history, lyrics and bulk-job bookkeeping.
 *
 * Plain SQLite over JDBC rather than Room, which is Android-only. Rows are keyed
 * by absolute file path instead of a generated id: the desktop library is read
 * straight off disk and has no row identity of its own, and a path survives
 * rescans where an index would not.
 */
class DesktopStore(databaseFile: File) {

    private val connection: Connection

    init {
        databaseFile.parentFile?.mkdirs()
        Class.forName("org.sqlite.JDBC")
        connection = DriverManager.getConnection("jdbc:sqlite:${databaseFile.absolutePath}")
        connection.createStatement().use { st ->
            // Wait briefly if a previous instance is still finishing a WAL checkpoint on relaunch.
            st.execute("PRAGMA busy_timeout=2000")
            st.execute("PRAGMA journal_mode=WAL")
            st.execute("PRAGMA synchronous=NORMAL")
        }
        val currentVersion = queryLong("PRAGMA user_version").toInt()
        if (currentVersion < SCHEMA_VERSION) {
            createSchema()
            connection.createStatement().use { st -> st.execute("PRAGMA user_version=$SCHEMA_VERSION") }
        }
        once(FALSE_MARKS_CLEARED) { forgetFalseMarks() }
        once(MUSIXMATCH_PURGED) { purgeMusixmatchLyrics() }
    }

    private fun createSchema() {
        connection.createStatement().use { st ->
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS play_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    path TEXT NOT NULL,
                    startedAt INTEGER NOT NULL,
                    listenedMs INTEGER NOT NULL,
                    hourOfDay INTEGER NOT NULL,
                    weatherGroup TEXT
                )
                """.trimIndent()
            )
            st.executeUpdate("CREATE INDEX IF NOT EXISTS ix_events_path ON play_events(path)")
            // What the last scan read from each file, so the next one only reads
            // what changed; see FolderLibrary.scan. isTrack 0 is a file that
            // turned out not to be a song.
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS library_cache (
                    path TEXT PRIMARY KEY,
                    size INTEGER NOT NULL,
                    modified INTEGER NOT NULL,
                    isTrack INTEGER NOT NULL,
                    title TEXT, artist TEXT, album TEXT, durationMs INTEGER,
                    trackNumber INTEGER, year INTEGER, albumArtist TEXT, genre TEXT
                )
                """.trimIndent()
            )
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS smart_playlists (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    rule TEXT NOT NULL,
                    createdAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS original_tags (
                    path TEXT PRIMARY KEY,
                    title TEXT,
                    artist TEXT,
                    album TEXT,
                    year TEXT,
                    genre TEXT,
                    capturedAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS cover_urls (
                    path TEXT PRIMARY KEY,
                    url TEXT NOT NULL
                )
                """.trimIndent()
            )
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS track_fx (
                    path TEXT PRIMARY KEY,
                    settings TEXT NOT NULL
                )
                """.trimIndent()
            )
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS lyrics (
                    path TEXT PRIMARY KEY,
                    plain TEXT,
                    synced TEXT,
                    source TEXT NOT NULL,
                    updatedAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            // A song's sound print, kept so duplicates by sound only ever
            // listen to new or changed files. Size and modified time say
            // whether the file is still the one that was printed.
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS prints (
                    path TEXT PRIMARY KEY,
                    size INTEGER NOT NULL,
                    modified INTEGER NOT NULL,
                    print TEXT NOT NULL
                )
                """.trimIndent()
            )
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS levels (
                    path TEXT PRIMARY KEY,
                    dbfs REAL NOT NULL,
                    peak REAL NOT NULL
                )
                """.trimIndent()
            )
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS ratings (
                    path TEXT PRIMARY KEY,
                    stars INTEGER NOT NULL
                )
                """.trimIndent()
            )
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS marks (
                    path TEXT PRIMARY KEY,
                    artCheckedAt INTEGER,
                    identifiedAt INTEGER,
                    lyricsCheckedAt INTEGER,
                    fingerprintedAt INTEGER
                )
                """.trimIndent()
            )
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS playlists (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    createdAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS playlist_items (
                    playlistId INTEGER NOT NULL,
                    path TEXT NOT NULL,
                    position INTEGER NOT NULL,
                    PRIMARY KEY (playlistId, path)
                )
                """.trimIndent()
            )
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS favourites (
                    path TEXT PRIMARY KEY,
                    addedAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            // Albums whose songs were dragged into an order of their own: the files' paths, one per line.
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS album_orders (
                    album TEXT PRIMARY KEY,
                    paths TEXT NOT NULL
                )
                """.trimIndent()
            )
            // Explicitly linked files (e.g. user-located missing backup songs outside library folders).
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS linked_files (
                    path TEXT PRIMARY KEY,
                    addedAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            // Display metadata cached for unresolved backup tracks so Stats / Most listened remain readable.
            st.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS backup_track_meta (
                    path TEXT PRIMARY KEY,
                    title TEXT,
                    artist TEXT,
                    album TEXT,
                    durationMs INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            // Things done to the database once, by name, so they are never done twice.
            st.executeUpdate("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT)")
        }
    }

    /**
     * Runs [block] the first time this database sees [key], and never again.
     * The work and the record of it go in one transaction, so a crash between
     * them can't leave it done but unrecorded.
     */
    internal fun once(key: String, block: () -> Unit) = synchronized(connection) {
        val seen = connection.prepareStatement("SELECT 1 FROM meta WHERE key = ?").use { ps ->
            ps.setString(1, key)
            ps.executeQuery().use { it.next() }
        }
        if (seen) return@synchronized
        connection.autoCommit = false
        try {
            block()
            connection.prepareStatement("INSERT INTO meta(key, value) VALUES (?, ?)").use { ps ->
                ps.setString(1, key); ps.setString(2, System.currentTimeMillis().toString()); ps.executeUpdate()
            }
            connection.commit()
        } catch (failure: Exception) {
            connection.rollback()
            throw failure
        } finally {
            connection.autoCommit = true
        }
    }

    /**
     * Until now Lyrics and Covers marked every song they visited, including
     * those whose lookup failed because there was no connection, so a first run
     * made offline left the whole library "checked" and every later run did
     * nothing. A lyrics mark on a song with no lyrics, or any cover mark, can't
     * be told apart from such a failure, so they are dropped and those songs are
     * looked at once more. A song that has art is passed over at once, and from
     * now on only a real answer marks a song.
     */
    private fun forgetFalseMarks() {
        connection.createStatement().use { st ->
            st.executeUpdate(
                "UPDATE marks SET lyricsCheckedAt = NULL WHERE lyricsCheckedAt IS NOT NULL " +
                    "AND path NOT IN (SELECT path FROM lyrics)"
            )
            st.executeUpdate("UPDATE marks SET artCheckedAt = NULL WHERE artCheckedAt IS NOT NULL")
        }
    }

    /**
     * Musixmatch's anonymous API began returning fake gibberish placeholders
     * with HTTP 200. Purge any stored rows saved from it and unmark those tracks
     * so they get clean lyrics from LRCLIB/KuGou/NetEase/Genius instead.
     */
    private fun purgeMusixmatchLyrics() {
        connection.createStatement().use { st ->
            st.executeUpdate(
                "UPDATE marks SET lyricsCheckedAt = NULL WHERE path IN " +
                    "(SELECT path FROM lyrics WHERE source = 'Musixmatch')"
            )
            st.executeUpdate("DELETE FROM lyrics WHERE source = 'Musixmatch'")
        }
    }

    // ---- Albums in an order of their own ----

    // An album's key holds a NUL between its name and artist, which SQLite's
    // text would cut short; a line break stands in for it, as no tag holds one.
    private fun albumColumn(key: String) = key.replace('\u0000', '\n')

    fun albumOrders(): Map<String, List<String>> = buildMap {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT album, paths FROM album_orders").use { rs ->
                while (rs.next()) {
                    put(rs.getString(1).replace('\n', '\u0000'), rs.getString(2).split('\n').filter { it.isNotEmpty() })
                }
            }
        }
    }

    fun saveAlbumOrder(key: String, paths: List<String>) {
        connection.prepareStatement(
            "INSERT INTO album_orders(album, paths) VALUES (?,?) ON CONFLICT(album) DO UPDATE SET paths=excluded.paths"
        ).use {
            it.setString(1, albumColumn(key))
            it.setString(2, paths.joinToString("\n"))
            it.executeUpdate()
        }
    }

    fun deleteAlbumOrder(key: String) {
        connection.prepareStatement("DELETE FROM album_orders WHERE album = ?").use {
            it.setString(1, albumColumn(key))
            it.executeUpdate()
        }
    }

    // ---- Listening history ----

    /** Opens an event; returns its id so the duration can be filled in later. */
    fun startPlay(path: String, weatherGroup: String?): Long {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return insertReturningId(
            "INSERT INTO play_events(path, startedAt, listenedMs, hourOfDay, weatherGroup) " +
                "VALUES (?,?,?,?,?)",
            none = -1L
        ) { ps ->
            ps.setString(1, path)
            ps.setLong(2, System.currentTimeMillis())
            ps.setLong(3, 0)
            ps.setInt(4, hour)
            ps.setString(5, weatherGroup)
        }
    }

    fun updateListened(id: Long, listenedMs: Long) {
        connection.prepareStatement("UPDATE play_events SET listenedMs=? WHERE id=?").use {
            it.setLong(1, listenedMs); it.setLong(2, id); it.executeUpdate()
        }
    }

    fun totalListenedMs(): Long = queryLong("SELECT COALESCE(SUM(listenedMs),0) FROM play_events")

    fun playCount(): Int =
        queryLong("SELECT COUNT(*) FROM play_events WHERE listenedMs >= $QUALIFYING_MS").toInt()

    fun distinctTracks(): Int =
        queryLong(
            "SELECT COUNT(DISTINCT path) FROM play_events WHERE listenedMs >= $QUALIFYING_MS"
        ).toInt()

    fun topByListenTime(limit: Int = 0): List<ListenRow> = buildList {
        val limitClause = if (limit > 0) " LIMIT $limit" else ""
        connection.createStatement().use { st ->
            st.executeQuery(
                "SELECT path, SUM(listenedMs) t, COUNT(*) c FROM play_events " +
                    "WHERE listenedMs >= $QUALIFYING_MS GROUP BY path ORDER BY t DESC$limitClause"
            ).use { rs ->
                while (rs.next()) add(ListenRow(rs.getString(1), rs.getLong(2), rs.getInt(3)))
            }
        }
    }

    fun playsByHour(): Map<Int, Int> = buildMap {
        connection.createStatement().use { st ->
            st.executeQuery(
                "SELECT hourOfDay, COUNT(*) FROM play_events " +
                    "WHERE listenedMs >= $QUALIFYING_MS GROUP BY hourOfDay"
            ).use { rs -> while (rs.next()) put(rs.getInt(1), rs.getInt(2)) }
        }
    }

    fun playsByWeather(): Map<String, Int> = buildMap {
        connection.createStatement().use { st ->
            st.executeQuery(
                "SELECT weatherGroup, COUNT(*) FROM play_events WHERE weatherGroup IS NOT NULL " +
                    "AND listenedMs >= $QUALIFYING_MS GROUP BY weatherGroup"
            ).use { rs -> while (rs.next()) put(rs.getString(1), rs.getInt(2)) }
        }
    }

    // ---- Weather affinity inputs ----
    //
    // Returned as raw aggregates so the shared WeatherAffinity scorer, the same
    // one Android uses, can apply the smoothing and lift calculation.

    fun playsPerTrackInCondition(group: String): List<TrackPlayCount> =
        aggregate(
            "SELECT path, COUNT(*) FROM play_events WHERE weatherGroup = ? " +
                "AND listenedMs >= $QUALIFYING_MS GROUP BY path",
            group
        )

    fun playsPerTrackWithWeather(): List<TrackPlayCount> =
        aggregate(
            "SELECT path, COUNT(*) FROM play_events WHERE weatherGroup IS NOT NULL " +
                "AND listenedMs >= $QUALIFYING_MS GROUP BY path",
            null
        )

    fun totalPlaysInCondition(group: String): Int {
        connection.prepareStatement(
            "SELECT COUNT(*) FROM play_events WHERE weatherGroup = ? " +
                "AND listenedMs >= $QUALIFYING_MS"
        ).use { ps ->
            ps.setString(1, group)
            ps.executeQuery().use { rs -> return if (rs.next()) rs.getInt(1) else 0 }
        }
    }

    fun totalPlaysWithWeather(): Int = queryLong(
        "SELECT COUNT(*) FROM play_events WHERE weatherGroup IS NOT NULL " +
            "AND listenedMs >= $QUALIFYING_MS"
    ).toInt()

    /**
     * Paths are hashed to the Long ids the shared scorer expects, and mapped
     * back afterwards. Stable within a run, which is all the scoring needs.
     */
    private fun aggregate(sql: String, arg: String?): List<TrackPlayCount> = buildList {
        val ps = connection.prepareStatement(sql)
        arg?.let { ps.setString(1, it) }
        ps.use {
            it.executeQuery().use { rs ->
                while (rs.next()) {
                    add(TrackPlayCount(pathKey(rs.getString(1)), rs.getInt(2)))
                }
            }
        }
    }

    // ---- Lyrics ----

    fun lyricsFor(path: String): StoredLyrics? {
        connection.prepareStatement(
            "SELECT plain, synced, source FROM lyrics WHERE path = ?"
        ).use { ps ->
            ps.setString(1, path)
            ps.executeQuery().use { rs ->
                return if (rs.next()) {
                    StoredLyrics(rs.getString(1), rs.getString(2), rs.getString(3))
                } else {
                    null
                }
            }
        }
    }

    fun saveLyrics(path: String, plain: String?, synced: String?, source: String) {
        connection.prepareStatement(
            "INSERT INTO lyrics(path, plain, synced, source, updatedAt) VALUES (?,?,?,?,?) " +
                "ON CONFLICT(path) DO UPDATE SET plain=excluded.plain, synced=excluded.synced, " +
                "source=excluded.source, updatedAt=excluded.updatedAt"
        ).use {
            it.setString(1, path); it.setString(2, plain); it.setString(3, synced)
            it.setString(4, source); it.setLong(5, System.currentTimeMillis())
            it.executeUpdate()
        }
    }

    fun deleteLyrics(path: String) {
        connection.prepareStatement("DELETE FROM lyrics WHERE path = ?").use {
            it.setString(1, path); it.executeUpdate()
        }
    }

    // ---- Bulk-job marks ----

    fun mark(path: String, column: String) {
        require(column in MARK_COLUMNS)
        connection.prepareStatement(
            "INSERT INTO marks(path, $column) VALUES (?,?) " +
                "ON CONFLICT(path) DO UPDATE SET $column = excluded.$column"
        ).use {
            it.setString(1, path); it.setLong(2, System.currentTimeMillis()); it.executeUpdate()
        }
    }

    /** Whether one song carries [column]'s mark: [markedPaths] for a single path, without reading the lot. */
    fun isMarked(path: String, column: String): Boolean {
        require(column in MARK_COLUMNS)
        return connection.prepareStatement("SELECT 1 FROM marks WHERE path = ? AND $column IS NOT NULL").use {
            it.setString(1, path)
            it.executeQuery().use { rs -> rs.next() }
        }
    }

    fun markedPaths(column: String): Set<String> {
        require(column in MARK_COLUMNS)
        return buildSet {
            connection.createStatement().use { st ->
                st.executeQuery("SELECT path FROM marks WHERE $column IS NOT NULL").use { rs ->
                    while (rs.next()) add(rs.getString(1))
                }
            }
        }
    }

    // ---- Playlists ----

    fun playlists(): List<StoredPlaylist> = buildList {
        connection.createStatement().use { st ->
            st.executeQuery(
                "SELECT p.id, p.name, COUNT(i.path) FROM playlists p " +
                    "LEFT JOIN playlist_items i ON i.playlistId = p.id " +
                    "GROUP BY p.id, p.name ORDER BY p.createdAt"
            ).use { rs ->
                while (rs.next()) add(StoredPlaylist(rs.getLong(1), rs.getString(2), rs.getInt(3)))
            }
        }
    }

    fun createPlaylist(name: String): Long =
        insertReturningId("INSERT INTO playlists(name, createdAt) VALUES (?,?)") {
            it.setString(1, name); it.setLong(2, System.currentTimeMillis())
        }

    fun renamePlaylist(id: Long, name: String) {
        connection.prepareStatement("UPDATE playlists SET name=? WHERE id=?").use {
            it.setString(1, name); it.setLong(2, id); it.executeUpdate()
        }
    }

    fun deletePlaylist(id: Long) {
        connection.prepareStatement("DELETE FROM playlist_items WHERE playlistId=?").use {
            it.setLong(1, id); it.executeUpdate()
        }
        connection.prepareStatement("DELETE FROM playlists WHERE id=?").use {
            it.setLong(1, id); it.executeUpdate()
        }
    }

    fun playlistPaths(id: Long): List<String> = buildList {
        connection.prepareStatement(
            "SELECT path FROM playlist_items WHERE playlistId=? ORDER BY position"
        ).use { ps ->
            ps.setLong(1, id)
            ps.executeQuery().use { rs -> while (rs.next()) add(rs.getString(1)) }
        }
    }

    fun addToPlaylist(id: Long, paths: List<String>) {
        var next = queryLong(
            "SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_items WHERE playlistId=$id"
        )
        connection.prepareStatement(
            "INSERT INTO playlist_items(playlistId, path, position) VALUES (?,?,?) " +
                "ON CONFLICT(playlistId, path) DO NOTHING"
        ).use { ps ->
            for (path in paths) {
                ps.setLong(1, id); ps.setString(2, path); ps.setLong(3, next++)
                ps.addBatch()
            }
            ps.executeBatch()
        }
    }

    fun removeFromPlaylist(id: Long, path: String) {
        connection.prepareStatement(
            "DELETE FROM playlist_items WHERE playlistId=? AND path=?"
        ).use { it.setLong(1, id); it.setString(2, path); it.executeUpdate() }
    }

    // ---- Favourites ----

    class StoredPrint(val size: Long, val modified: Long, val print: String)

    fun prints(): Map<String, StoredPrint> = buildMap {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT path, size, modified, print FROM prints").use { rs ->
                while (rs.next()) put(rs.getString(1), StoredPrint(rs.getLong(2), rs.getLong(3), rs.getString(4)))
            }
        }
    }

    fun savePrint(path: String, size: Long, modified: Long, print: String) {
        connection.prepareStatement(
            "INSERT OR REPLACE INTO prints(path, size, modified, print) VALUES(?, ?, ?, ?)"
        ).use { ps ->
            ps.setString(1, path)
            ps.setLong(2, size)
            ps.setLong(3, modified)
            ps.setString(4, print)
            ps.executeUpdate()
        }
    }

    fun saveLevel(path: String, dbfs: Float, peak: Float) {
        connection.prepareStatement(
            "INSERT OR REPLACE INTO levels(path, dbfs, peak) VALUES(?, ?, ?)"
        ).use { ps ->
            ps.setString(1, path)
            ps.setDouble(2, dbfs.toDouble())
            ps.setDouble(3, peak.toDouble())
            ps.executeUpdate()
        }
    }

    /** Every measured level, as loudness and peak. */
    fun levels(): Map<String, Pair<Float, Float>> = buildMap {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT path, dbfs, peak FROM levels").use { rs ->
                while (rs.next()) {
                    put(rs.getString(1), rs.getDouble(2).toFloat() to rs.getDouble(3).toFloat())
                }
            }
        }
    }

    /** Stars out of five; zero clears it. */
    fun setRating(path: String, stars: Int) {
        if (stars <= 0) {
            connection.prepareStatement("DELETE FROM ratings WHERE path = ?").use { ps ->
                ps.setString(1, path)
                ps.executeUpdate()
            }
            return
        }
        connection.prepareStatement(
            "INSERT OR REPLACE INTO ratings(path, stars) VALUES(?, ?)"
        ).use { ps ->
            ps.setString(1, path)
            ps.setInt(2, stars.coerceAtMost(5))
            ps.executeUpdate()
        }
    }

    fun ratings(): Map<String, Int> = buildMap {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT path, stars FROM ratings").use { rs ->
                while (rs.next()) put(rs.getString(1), rs.getInt(2))
            }
        }
    }

    fun favourites(): Set<String> = buildSet {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT path FROM favourites").use { rs ->
                while (rs.next()) add(rs.getString(1))
            }
        }
    }

    fun setFavourite(path: String, favourite: Boolean) {
        if (favourite) {
            connection.prepareStatement(
                "INSERT INTO favourites(path, addedAt) VALUES (?,?) ON CONFLICT(path) DO NOTHING"
            ).use {
                it.setString(1, path); it.setLong(2, System.currentTimeMillis()); it.executeUpdate()
            }
        } else {
            connection.prepareStatement("DELETE FROM favourites WHERE path=?").use {
                it.setString(1, path); it.executeUpdate()
            }
        }
    }

    /** Path to total listened milliseconds, for the "most listened" sort. */
    fun listenTimeByPath(): Map<String, Long> = buildMap {
        connection.createStatement().use { st ->
            st.executeQuery(
                "SELECT path, SUM(listenedMs) FROM play_events GROUP BY path"
            ).use { rs -> while (rs.next()) put(rs.getString(1), rs.getLong(2)) }
        }
    }

    fun playCountByPath(): Map<String, Int> = buildMap {
        connection.createStatement().use { st ->
            st.executeQuery(
                "SELECT path, COUNT(*) FROM play_events WHERE listenedMs >= $QUALIFYING_MS " +
                    "GROUP BY path"
            ).use { rs -> while (rs.next()) put(rs.getString(1), rs.getInt(2)) }
        }
    }

    /** The songs played most recently, newest first and each one only once. */
    fun recentPlays(limit: Int): List<String> = buildList {
        connection.createStatement().use { st ->
            st.executeQuery(
                "SELECT path, MAX(startedAt) AS last FROM play_events " +
                    "WHERE listenedMs >= $QUALIFYING_MS GROUP BY path " +
                    "ORDER BY last DESC LIMIT $limit"
            ).use { rs -> while (rs.next()) add(rs.getString(1)) }
        }
    }

    fun smartPlaylists(): List<StoredSmartPlaylist> = buildList {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT id, name, rule FROM smart_playlists ORDER BY name COLLATE NOCASE")
                .use { rs ->
                    while (rs.next()) {
                        add(StoredSmartPlaylist(rs.getLong(1), rs.getString(2), rs.getString(3)))
                    }
                }
        }
    }

    fun createSmart(name: String, rule: String): Long =
        insertReturningId("INSERT INTO smart_playlists(name, rule, createdAt) VALUES (?,?,?)") { ps ->
            ps.setString(1, name)
            ps.setString(2, rule)
            ps.setLong(3, System.currentTimeMillis())
        }

    fun updateSmart(id: Long, name: String, rule: String) {
        connection.prepareStatement("UPDATE smart_playlists SET name = ?, rule = ? WHERE id = ?")
            .use { ps ->
                ps.setString(1, name)
                ps.setString(2, rule)
                ps.setLong(3, id)
                ps.executeUpdate()
            }
    }

    fun deleteSmart(id: Long) {
        connection.prepareStatement("DELETE FROM smart_playlists WHERE id = ?").use { ps ->
            ps.setLong(1, id)
            ps.executeUpdate()
        }
    }

    /**
     * Keeps a song's own tags, the first time anything overwrites them.
     *
     * Only the first time: the second write is the app changing its own work,
     * and the point of this is what the file said before the app ever touched
     * it. INSERT OR IGNORE is exactly that rule.
     */
    fun rememberOriginal(
        path: String,
        title: String?,
        artist: String?,
        album: String?,
        year: String?,
        genre: String?
    ) {
        connection.prepareStatement(
            "INSERT OR IGNORE INTO original_tags(path, title, artist, album, year, genre, capturedAt) " +
                "VALUES (?,?,?,?,?,?,?)"
        ).use { ps ->
            ps.setString(1, path)
            ps.setString(2, title)
            ps.setString(3, artist)
            ps.setString(4, album)
            ps.setString(5, year)
            ps.setString(6, genre)
            ps.setLong(7, System.currentTimeMillis())
            ps.executeUpdate()
        }
    }

    fun originalFor(path: String): StoredOriginal? {
        connection.prepareStatement(
            "SELECT title, artist, album, year, genre FROM original_tags WHERE path = ?"
        ).use { ps ->
            ps.setString(1, path)
            ps.executeQuery().use { rs ->
                return if (rs.next()) {
                    StoredOriginal(
                        rs.getString(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5)
                    )
                } else {
                    null
                }
            }
        }
    }

    /** Which songs have something to go back to, for the menu to offer it. */
    fun pathsWithOriginals(): Set<String> = buildSet {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT path FROM original_tags").use { rs ->
                while (rs.next()) add(rs.getString(1))
            }
        }
    }

    /** Where this song's cover was found on the web, if it was. */
    fun coverUrl(path: String): String? {
        connection.prepareStatement("SELECT url FROM cover_urls WHERE path = ?").use { ps ->
            ps.setString(1, path)
            ps.executeQuery().use { rs -> return if (rs.next()) rs.getString(1) else null }
        }
    }

    fun saveCoverUrl(path: String, url: String) {
        connection.prepareStatement(
            "INSERT INTO cover_urls(path, url) VALUES (?,?) " +
                "ON CONFLICT(path) DO UPDATE SET url = excluded.url"
        ).use { ps ->
            ps.setString(1, path)
            ps.setString(2, url)
            ps.executeUpdate()
        }
    }

    fun fxFor(path: String): String? {
        connection.prepareStatement("SELECT settings FROM track_fx WHERE path = ?").use { ps ->
            ps.setString(1, path)
            ps.executeQuery().use { rs -> return if (rs.next()) rs.getString(1) else null }
        }
    }

    fun saveFx(path: String, settings: String) {
        connection.prepareStatement(
            "INSERT INTO track_fx(path, settings) VALUES (?,?) " +
                "ON CONFLICT(path) DO UPDATE SET settings = excluded.settings"
        ).use { ps ->
            ps.setString(1, path)
            ps.setString(2, settings)
            ps.executeUpdate()
        }
    }

    fun deleteFx(path: String) {
        connection.prepareStatement("DELETE FROM track_fx WHERE path = ?").use { ps ->
            ps.setString(1, path)
            ps.executeUpdate()
        }
    }

    /**
     * Runs [block] inside a single atomic SQLite transaction under sqlite-jdbc's
     * two locks in its own order (`connection` -> `statementLock`). Re-entrant:
     * nested calls join the active transaction without committing prematurely.
     */
    fun <T> inTransaction(block: () -> T): T = synchronized(connection) {
        synchronized(statementLock) {
            val wasAuto = connection.autoCommit
            if (!wasAuto) return@synchronized block()
            connection.autoCommit = false
            try {
                val result = block()
                connection.commit()
                result
            } catch (t: Throwable) {
                runCatching { connection.rollback() }
                throw t
            } finally {
                connection.autoCommit = true
            }
        }
    }

    /** Drops every trace of files that no longer exist, after a delete. */
    fun forgetPaths(paths: Collection<String>) {
        if (paths.isEmpty()) return
        val pathSet = paths.toHashSet()
        inTransaction {
            for (table in listOf(
                "play_events", "lyrics", "marks", "playlist_items", "favourites", "track_fx",
                "cover_urls", "original_tags", "prints", "ratings", "levels", "linked_files", "backup_track_meta"
            )) {
                connection.prepareStatement("DELETE FROM $table WHERE path = ?").use { ps ->
                    for (path in pathSet) { ps.setString(1, path); ps.addBatch() }
                    ps.executeBatch()
                }
            }
            val updatedAlbums = mutableListOf<Pair<String, String>>()
            val emptyAlbums = mutableListOf<String>()
            connection.createStatement().use { st ->
                st.executeQuery("SELECT album, paths FROM album_orders").use { rs ->
                    while (rs.next()) {
                        val album = rs.getString(1)
                        val lines = rs.getString(2).split('\n').filter { it.isNotEmpty() }
                        if (lines.any { it in pathSet }) {
                            val remaining = lines.filterNot { it in pathSet }
                            if (remaining.isEmpty()) emptyAlbums += album
                            else updatedAlbums += album to remaining.joinToString("\n")
                        }
                    }
                }
            }
            if (updatedAlbums.isNotEmpty()) {
                connection.prepareStatement("UPDATE album_orders SET paths = ? WHERE album = ?").use { ps ->
                    for ((album, remaining) in updatedAlbums) {
                        ps.setString(1, remaining); ps.setString(2, album); ps.addBatch()
                    }
                    ps.executeBatch()
                }
            }
            if (emptyAlbums.isNotEmpty()) {
                connection.prepareStatement("DELETE FROM album_orders WHERE album = ?").use { ps ->
                    for (album in emptyAlbums) { ps.setString(1, album); ps.addBatch() }
                    ps.executeBatch()
                }
            }
        }
    }

    // ---- Full backup export & relinking ----

    fun allPlayEvents(): List<PlayEventRow> = buildList {
        connection.createStatement().use { st ->
            st.executeQuery(
                "SELECT path, startedAt, listenedMs, hourOfDay, weatherGroup FROM play_events ORDER BY startedAt ASC, id ASC"
            ).use { rs ->
                while (rs.next()) {
                    add(
                        PlayEventRow(
                            path = rs.getString(1),
                            startedAt = rs.getLong(2),
                            listenedMs = rs.getLong(3),
                            hourOfDay = rs.getInt(4),
                            weatherGroup = rs.getString(5)
                        )
                    )
                }
            }
        }
    }

    /**
     * Inserts [events] while deduplicating against existing `(path, startedAt, listenedMs)` rows
     * so restoring the same backup multiple times never doubles listening history.
     */
    fun insertPlayEvents(events: List<PlayEventRow>): Int {
        if (events.isEmpty()) return 0
        return inTransaction {
            val existing = HashSet<String>()
            connection.createStatement().use { st ->
                st.executeQuery("SELECT path, startedAt, listenedMs FROM play_events").use { rs ->
                    while (rs.next()) {
                        existing.add("${rs.getString(1)}\u0000${rs.getLong(2)}\u0000${rs.getLong(3)}")
                    }
                }
            }
            val toInsert = events.filter { ev ->
                existing.add("${ev.path}\u0000${ev.startedAt}\u0000${ev.listenedMs}")
            }
            if (toInsert.isEmpty()) return@inTransaction 0
            connection.prepareStatement(
                "INSERT INTO play_events(path, startedAt, listenedMs, hourOfDay, weatherGroup) VALUES (?,?,?,?,?)"
            ).use { ps ->
                for (ev in toInsert) {
                    ps.setString(1, ev.path)
                    ps.setLong(2, ev.startedAt)
                    ps.setLong(3, ev.listenedMs)
                    ps.setInt(4, ev.hourOfDay)
                    if (ev.weatherGroup != null) ps.setString(5, ev.weatherGroup)
                    else ps.setNull(5, java.sql.Types.VARCHAR)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
            toInsert.size
        }
    }

    fun allFavourites(): List<FavouriteRow> = buildList {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT path, addedAt FROM favourites ORDER BY addedAt ASC").use { rs ->
                while (rs.next()) add(FavouriteRow(rs.getString(1), rs.getLong(2)))
            }
        }
    }

    fun setFavouriteWithTime(path: String, addedAt: Long) {
        connection.prepareStatement(
            "INSERT INTO favourites(path, addedAt) VALUES (?,?) ON CONFLICT(path) DO NOTHING"
        ).use {
            it.setString(1, path)
            it.setLong(2, addedAt)
            it.executeUpdate()
        }
    }

    fun allPlaylistsWithPaths(): List<Triple<String, Long, List<String>>> {
        val headers = buildList {
            connection.createStatement().use { st ->
                st.executeQuery("SELECT id, name, createdAt FROM playlists ORDER BY createdAt ASC, id ASC").use { rs ->
                    while (rs.next()) add(Triple(rs.getLong(1), rs.getString(2), rs.getLong(3)))
                }
            }
        }
        return headers.map { (id, name, createdAt) ->
            Triple(name, createdAt, playlistPaths(id))
        }
    }

    fun allSmartPlaylists(): List<Triple<String, String, Long>> = buildList {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT name, rule, createdAt FROM smart_playlists ORDER BY createdAt ASC, id ASC").use { rs ->
                while (rs.next()) add(Triple(rs.getString(1), rs.getString(2), rs.getLong(3)))
            }
        }
    }

    fun allTrackFx(): Map<String, String> = buildMap {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT path, settings FROM track_fx").use { rs ->
                while (rs.next()) put(rs.getString(1), rs.getString(2))
            }
        }
    }

    fun allLyrics(): List<StoredLyricsRow> = buildList {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT path, plain, synced, source, updatedAt FROM lyrics").use { rs ->
                while (rs.next()) {
                    add(StoredLyricsRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5)))
                }
            }
        }
    }

    fun saveLyricsWithTime(row: StoredLyricsRow) {
        connection.prepareStatement(
            "INSERT INTO lyrics(path, plain, synced, source, updatedAt) VALUES (?,?,?,?,?) " +
                "ON CONFLICT(path) DO NOTHING"
        ).use {
            it.setString(1, row.path)
            it.setString(2, row.plain)
            it.setString(3, row.synced)
            it.setString(4, row.source)
            it.setLong(5, row.updatedAt)
            it.executeUpdate()
        }
    }

    fun allOriginals(): List<StoredOriginalRow> = buildList {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT path, title, artist, album, year, genre, capturedAt FROM original_tags").use { rs ->
                while (rs.next()) {
                    add(
                        StoredOriginalRow(
                            rs.getString(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getString(5), rs.getString(6), rs.getLong(7)
                        )
                    )
                }
            }
        }
    }

    fun saveOriginalWithTime(row: StoredOriginalRow) {
        connection.prepareStatement(
            "INSERT OR IGNORE INTO original_tags(path, title, artist, album, year, genre, capturedAt) VALUES (?,?,?,?,?,?,?)"
        ).use {
            it.setString(1, row.path)
            it.setString(2, row.title)
            it.setString(3, row.artist)
            it.setString(4, row.album)
            it.setString(5, row.year)
            it.setString(6, row.genre)
            it.setLong(7, row.capturedAt)
            it.executeUpdate()
        }
    }

    fun allCoverUrls(): Map<String, String> = buildMap {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT path, url FROM cover_urls").use { rs ->
                while (rs.next()) put(rs.getString(1), rs.getString(2))
            }
        }
    }

    fun allMarks(): List<StoredMarkRow> = buildList {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT path, artCheckedAt, identifiedAt, lyricsCheckedAt, fingerprintedAt FROM marks").use { rs ->
                while (rs.next()) {
                    add(
                        StoredMarkRow(
                            path = rs.getString(1),
                            artCheckedAt = rs.getLong(2).takeUnless { rs.wasNull() },
                            identifiedAt = rs.getLong(3).takeUnless { rs.wasNull() },
                            lyricsCheckedAt = rs.getLong(4).takeUnless { rs.wasNull() },
                            fingerprintedAt = rs.getLong(5).takeUnless { rs.wasNull() }
                        )
                    )
                }
            }
        }
    }

    fun saveMark(row: StoredMarkRow) {
        connection.prepareStatement(
            "INSERT INTO marks(path, artCheckedAt, identifiedAt, lyricsCheckedAt, fingerprintedAt) VALUES (?,?,?,?,?) " +
                "ON CONFLICT(path) DO UPDATE SET " +
                "artCheckedAt = COALESCE(marks.artCheckedAt, excluded.artCheckedAt), " +
                "identifiedAt = COALESCE(marks.identifiedAt, excluded.identifiedAt), " +
                "lyricsCheckedAt = COALESCE(marks.lyricsCheckedAt, excluded.lyricsCheckedAt), " +
                "fingerprintedAt = COALESCE(marks.fingerprintedAt, excluded.fingerprintedAt)"
        ).use { ps ->
            ps.setString(1, row.path)
            if (row.artCheckedAt != null) ps.setLong(2, row.artCheckedAt) else ps.setNull(2, java.sql.Types.INTEGER)
            if (row.identifiedAt != null) ps.setLong(3, row.identifiedAt) else ps.setNull(3, java.sql.Types.INTEGER)
            if (row.lyricsCheckedAt != null) ps.setLong(4, row.lyricsCheckedAt) else ps.setNull(4, java.sql.Types.INTEGER)
            if (row.fingerprintedAt != null) ps.setLong(5, row.fingerprintedAt) else ps.setNull(5, java.sql.Types.INTEGER)
            ps.executeUpdate()
        }
    }

    fun addLinkedFile(path: String) {
        connection.prepareStatement(
            "INSERT INTO linked_files(path, addedAt) VALUES (?,?) ON CONFLICT(path) DO NOTHING"
        ).use {
            it.setString(1, path)
            it.setLong(2, System.currentTimeMillis())
            it.executeUpdate()
        }
    }

    fun linkedFiles(): Set<String> = buildSet {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT path FROM linked_files").use { rs ->
                while (rs.next()) add(rs.getString(1))
            }
        }
    }

    fun removeLinkedFile(path: String) {
        connection.prepareStatement("DELETE FROM linked_files WHERE path = ?").use {
            it.setString(1, path)
            it.executeUpdate()
        }
    }

    fun saveBackupTrackMeta(items: Collection<BackupTrackMeta>) {
        if (items.isEmpty()) return
        inTransaction {
            connection.prepareStatement(
                "INSERT INTO backup_track_meta(path, title, artist, album, durationMs) VALUES (?,?,?,?,?) " +
                    "ON CONFLICT(path) DO UPDATE SET " +
                    "title = COALESCE(excluded.title, backup_track_meta.title), " +
                    "artist = COALESCE(excluded.artist, backup_track_meta.artist), " +
                    "album = COALESCE(excluded.album, backup_track_meta.album), " +
                    "durationMs = CASE WHEN excluded.durationMs > 0 THEN excluded.durationMs ELSE backup_track_meta.durationMs END"
            ).use { ps ->
                for (item in items) {
                    ps.setString(1, item.path)
                    if (item.title != null) ps.setString(2, item.title) else ps.setNull(2, java.sql.Types.VARCHAR)
                    if (item.artist != null) ps.setString(3, item.artist) else ps.setNull(3, java.sql.Types.VARCHAR)
                    if (item.album != null) ps.setString(4, item.album) else ps.setNull(4, java.sql.Types.VARCHAR)
                    ps.setLong(5, item.durationMs)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
        }
    }

    fun backupTrackMeta(): Map<String, BackupTrackMeta> = buildMap {
        connection.createStatement().use { st ->
            st.executeQuery("SELECT path, title, artist, album, durationMs FROM backup_track_meta").use { rs ->
                while (rs.next()) {
                    val path = rs.getString(1)
                    put(
                        path,
                        BackupTrackMeta(
                            path = path,
                            title = rs.getString(2),
                            artist = rs.getString(3),
                            album = rs.getString(4),
                            durationMs = rs.getLong(5)
                        )
                    )
                }
            }
        }
    }

    fun deleteBackupTrackMeta(path: String) {
        connection.prepareStatement("DELETE FROM backup_track_meta WHERE path = ?").use {
            it.setString(1, path)
            it.executeUpdate()
        }
    }

    fun deleteBackupTrackMeta(paths: Collection<String>) {
        if (paths.isEmpty()) return
        inTransaction {
            connection.prepareStatement("DELETE FROM backup_track_meta WHERE path = ?").use { ps ->
                for (path in paths) {
                    ps.setString(1, path)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
        }
    }

    /** Returns every distinct track path currently stored across user-data and history tables. */
    fun allReferencedPaths(): Set<String> = buildSet {
        for (table in listOf(
            "play_events", "favourites", "playlist_items", "ratings",
            "track_fx", "lyrics", "original_tags", "cover_urls",
            "levels", "marks", "prints", "linked_files", "backup_track_meta"
        )) {
            connection.createStatement().use { st ->
                st.executeQuery("SELECT DISTINCT path FROM $table").use { rs ->
                    while (rs.next()) {
                        rs.getString(1)?.takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }
        }
        connection.createStatement().use { st ->
            st.executeQuery("SELECT paths FROM album_orders").use { rs ->
                while (rs.next()) {
                    rs.getString(1).split('\n').forEach { p ->
                        if (p.isNotBlank()) add(p)
                    }
                }
            }
        }
    }

    /**
     * Remaps all database records from [oldPath] to [newPath] atomically inside one transaction,
     * safely deduplicating play history and merging primary-keyed tables if [newPath] already has rows.
     */
    fun remapPath(oldPath: String, newPath: String) {
        if (oldPath == newPath) return
        remapPaths(mapOf(oldPath to newPath))
    }

    /**
     * Atomically remaps every `(oldPath -> newPath)` pair in [mapping] inside one transaction,
     * deduplicating already-restored play history, playlists, favourites, and metadata so
     * re-importing or healing stale paths never doubles track counts or song rows.
     */
    fun remapPaths(mapping: Map<String, String>): Int {
        val clean = mapping.entries
            .filter { (oldPath, newPath) -> oldPath.isNotBlank() && newPath.isNotBlank() && oldPath != newPath }
            .distinctBy { it.key }
        if (clean.isEmpty()) return 0

        data class StoredPlayRow(
            val id: Long,
            val startedAt: Long,
            val listenedMs: Long,
            val hourOfDay: Int,
            val weatherGroup: String?
        )

        val updatedAlbums = mutableListOf<Pair<String, String>>()
        inTransaction {
            val mapLookup = clean.associate { it.key to it.value }
            val albumRows = mutableListOf<Pair<String, List<String>>>()
            connection.createStatement().use { st ->
                st.executeQuery("SELECT album, paths FROM album_orders").use { rs ->
                    while (rs.next()) {
                        val album = rs.getString(1)
                        val lines = rs.getString(2).split('\n').filter { it.isNotEmpty() }
                        albumRows += album to lines
                    }
                }
            }
            for ((album, lines) in albumRows) {
                if (lines.any { it in mapLookup }) {
                    val mapped = lines.map { mapLookup[it] ?: it }.distinct()
                    updatedAlbums += album to mapped.joinToString("\n")
                }
            }
            if (updatedAlbums.isNotEmpty()) {
                connection.prepareStatement("UPDATE album_orders SET paths = ? WHERE album = ?").use { ps ->
                    for ((album, paths) in updatedAlbums) {
                        ps.setString(1, paths); ps.setString(2, album); ps.addBatch()
                    }
                    ps.executeBatch()
                }
            }

            val simpleMergeSql = listOf(
                "INSERT OR IGNORE INTO favourites(path, addedAt) SELECT ?, addedAt FROM favourites WHERE path = ?",
                "INSERT OR IGNORE INTO ratings(path, stars) SELECT ?, stars FROM ratings WHERE path = ?",
                "INSERT OR IGNORE INTO track_fx(path, settings) SELECT ?, settings FROM track_fx WHERE path = ?",
                "INSERT OR IGNORE INTO lyrics(path, plain, synced, source, updatedAt) SELECT ?, plain, synced, source, updatedAt FROM lyrics WHERE path = ?",
                "INSERT OR IGNORE INTO original_tags(path, title, artist, album, year, genre, capturedAt) SELECT ?, title, artist, album, year, genre, capturedAt FROM original_tags WHERE path = ?",
                "INSERT OR IGNORE INTO cover_urls(path, url) SELECT ?, url FROM cover_urls WHERE path = ?",
                "INSERT OR IGNORE INTO levels(path, dbfs, peak) SELECT ?, dbfs, peak FROM levels WHERE path = ?",
                "INSERT INTO marks(path, artCheckedAt, identifiedAt, lyricsCheckedAt, fingerprintedAt) " +
                    "SELECT ?, artCheckedAt, identifiedAt, lyricsCheckedAt, fingerprintedAt FROM marks WHERE path = ? " +
                    "ON CONFLICT(path) DO UPDATE SET " +
                    "artCheckedAt = COALESCE(marks.artCheckedAt, excluded.artCheckedAt), " +
                    "identifiedAt = COALESCE(marks.identifiedAt, excluded.identifiedAt), " +
                    "lyricsCheckedAt = COALESCE(marks.lyricsCheckedAt, excluded.lyricsCheckedAt), " +
                    "fingerprintedAt = COALESCE(marks.fingerprintedAt, excluded.fingerprintedAt)",
                "INSERT OR IGNORE INTO prints(path, size, modified, print) SELECT ?, size, modified, print FROM prints WHERE path = ?"
            )

            val tablesToDelete = listOf(
                "favourites", "ratings", "track_fx", "lyrics", "original_tags",
                "cover_urls", "levels", "marks", "prints", "linked_files", "backup_track_meta"
            )

            val psReadPlays = connection.prepareStatement(
                "SELECT id, startedAt, listenedMs, hourOfDay, weatherGroup FROM play_events WHERE path = ? ORDER BY listenedMs DESC, startedAt DESC"
            )
            val psMoveAllPlays = connection.prepareStatement("UPDATE play_events SET path = ? WHERE path = ?")
            val psMovePlayById = connection.prepareStatement("UPDATE play_events SET path = ? WHERE id = ?")
            val psDeletePlays = connection.prepareStatement("DELETE FROM play_events WHERE path = ?")
            val psMergeList = simpleMergeSql.map { connection.prepareStatement(it) }
            val psSelectPlaylistIds = connection.prepareStatement("SELECT playlistId FROM playlist_items WHERE path = ?")
            val psHasNewInPlaylist = connection.prepareStatement("SELECT 1 FROM playlist_items WHERE playlistId = ? AND path = ?")
            val psDeletePlaylistItem = connection.prepareStatement("DELETE FROM playlist_items WHERE playlistId = ? AND path = ?")
            val psUpdatePlaylistItem = connection.prepareStatement("UPDATE playlist_items SET path = ? WHERE playlistId = ? AND path = ?")
            val psDeleteTables = tablesToDelete.map { connection.prepareStatement("DELETE FROM $it WHERE path = ?") }

            fun queryPlayRows(path: String): List<StoredPlayRow> = buildList {
                psReadPlays.setString(1, path)
                psReadPlays.executeQuery().use { rs ->
                    while (rs.next()) {
                        add(
                            StoredPlayRow(
                                id = rs.getLong(1),
                                startedAt = rs.getLong(2),
                                listenedMs = rs.getLong(3),
                                hourOfDay = rs.getInt(4),
                                weatherGroup = rs.getString(5)
                            )
                        )
                    }
                }
            }

            try {
                for ((oldPath, newPath) in clean) {
                    val oldRows = queryPlayRows(oldPath)
                    if (oldRows.isNotEmpty()) {
                        val newRows = queryPlayRows(newPath)
                        if (newRows.isEmpty()) {
                            psMoveAllPlays.setString(1, newPath)
                            psMoveAllPlays.setString(2, oldPath)
                            psMoveAllPlays.executeUpdate()
                        } else {
                            val newKeys = newRows.mapTo(HashSet()) { "${it.startedAt}|${it.listenedMs}" }
                            val oldAllWeatherNull = oldRows.all { it.weatherGroup == null }
                            val oldSingleHour = oldRows.map { it.hourOfDay }.distinct().size <= 1
                            val oldSpanMs = oldRows.maxOf { it.startedAt } - oldRows.minOf { it.startedAt }
                            val oldQualifying = oldRows.count { it.listenedMs >= QUALIFYING_MS }
                            val newQualifying = newRows.count { it.listenedMs >= QUALIFYING_MS }
                            val oldTotalMs = oldRows.sumOf { it.listenedMs }
                            val newTotalMs = newRows.sumOf { it.listenedMs }
                            val isCrossOs = (File.separatorChar == '/' && (oldPath.contains('\\') || (oldPath.length >= 2 && oldPath[1] == ':'))) ||
                                (File.separatorChar == '\\' && oldPath.startsWith('/'))
                            val syntheticNewRows = newRows.filter { it.weatherGroup == null && it.hourOfDay == 12 && it.listenedMs >= QUALIFYING_MS }
                            val hasSyntheticClusterInNew = syntheticNewRows.size >= 2 &&
                                (syntheticNewRows.maxOf { it.startedAt } - syntheticNewRows.minOf { it.startedAt }) <= syntheticNewRows.size * 2_000L
                            val isOldSynthetic = oldAllWeatherNull && oldSingleHour && (
                                (oldRows.size >= 2 && oldSpanMs <= oldRows.size * 2_000L) ||
                                    (oldRows.size == 1 && (
                                        newRows.any { it.weatherGroup == null && kotlin.math.abs(it.listenedMs - oldRows.first().listenedMs) <= 1_000L } ||
                                            (isCrossOs && newQualifying >= 1) ||
                                            (newQualifying >= 1 && newTotalMs >= oldTotalMs && kotlin.math.abs(newTotalMs - oldTotalMs) <= maxOf(oldTotalMs / 10L, 5_000L))
                                        ))
                                )

                            val rowIdsToMove: List<Long> = when {
                                isOldSynthetic && (newQualifying >= oldQualifying || hasSyntheticClusterInNew) -> {
                                    val deficit = (oldQualifying - newQualifying).coerceAtLeast(0)
                                    oldRows.filter { it.listenedMs >= QUALIFYING_MS }.take(deficit).map { it.id }
                                }
                                else -> {
                                    oldRows.filter { "${it.startedAt}|${it.listenedMs}" !in newKeys }.map { it.id }
                                }
                            }

                            if (rowIdsToMove.isNotEmpty()) {
                                for (rowId in rowIdsToMove) {
                                    psMovePlayById.setString(1, newPath)
                                    psMovePlayById.setLong(2, rowId)
                                    psMovePlayById.addBatch()
                                }
                                psMovePlayById.executeBatch()
                            }
                            psDeletePlays.setString(1, oldPath)
                            psDeletePlays.executeUpdate()
                        }
                    }

                    for (ps in psMergeList) {
                        ps.setString(1, newPath)
                        ps.setString(2, oldPath)
                        ps.executeUpdate()
                    }

                    val playlistIds = mutableListOf<Long>()
                    psSelectPlaylistIds.setString(1, oldPath)
                    psSelectPlaylistIds.executeQuery().use { rs -> while (rs.next()) playlistIds += rs.getLong(1) }
                    for (pid in playlistIds) {
                        psHasNewInPlaylist.setLong(1, pid)
                        psHasNewInPlaylist.setString(2, newPath)
                        val hasNew = psHasNewInPlaylist.executeQuery().use { it.next() }
                        if (hasNew) {
                            psDeletePlaylistItem.setLong(1, pid)
                            psDeletePlaylistItem.setString(2, oldPath)
                            psDeletePlaylistItem.executeUpdate()
                        } else {
                            psUpdatePlaylistItem.setString(1, newPath)
                            psUpdatePlaylistItem.setLong(2, pid)
                            psUpdatePlaylistItem.setString(3, oldPath)
                            psUpdatePlaylistItem.executeUpdate()
                        }
                    }

                    for (ps in psDeleteTables) {
                        ps.setString(1, oldPath)
                        ps.executeUpdate()
                    }
                }
            } finally {
                runCatching { psReadPlays.close() }
                runCatching { psMoveAllPlays.close() }
                runCatching { psMovePlayById.close() }
                runCatching { psDeletePlays.close() }
                psMergeList.forEach { runCatching { it.close() } }
                runCatching { psSelectPlaylistIds.close() }
                runCatching { psHasNewInPlaylist.close() }
                runCatching { psDeletePlaylistItem.close() }
                runCatching { psUpdatePlaylistItem.close() }
                psDeleteTables.forEach { runCatching { it.close() } }
            }
        }
        return clean.size
    }

    /** What the last scan read, by path; see FolderLibrary.scan. */
    fun libraryCache(): Map<String, FolderLibrary.Cached> = buildMap {
        connection.createStatement().use { st ->
            st.executeQuery(
                "SELECT path, size, modified, isTrack, title, artist, album, durationMs, trackNumber, year, albumArtist, genre " +
                    "FROM library_cache"
            ).use { rs ->
                while (rs.next()) {
                    val path = rs.getString(1)
                    val modified = rs.getLong(3)
                    val track = if (rs.getInt(4) == 0) null else DesktopTrack(
                        file = File(path),
                        title = rs.getString(5) ?: File(path).nameWithoutExtension,
                        artist = rs.getString(6),
                        album = rs.getString(7),
                        durationMs = rs.getLong(8),
                        trackNumber = rs.getInt(9).takeUnless { rs.wasNull() },
                        year = rs.getInt(10).takeUnless { rs.wasNull() },
                        sizeBytes = rs.getLong(2),
                        albumArtist = rs.getString(11),
                        genre = rs.getString(12),
                        lastModifiedMs = modified
                    )
                    put(path, FolderLibrary.Cached(rs.getLong(2), modified, track))
                }
            }
        }
    }

    /**
     * Makes the cache [entries], all at once: one transaction, under both of
     * sqlite-jdbc's locks in its own order, so no other thread's statement lands
     * inside it and a crash halfway leaves the old cache, not half of each.
     */
    fun saveLibraryCache(entries: Map<String, FolderLibrary.Cached>) = synchronized(connection) {
        synchronized(statementLock) {
            val auto = connection.autoCommit
            connection.autoCommit = false
            try {
                connection.createStatement().use { it.executeUpdate("DELETE FROM library_cache") }
                connection.prepareStatement(
                    "INSERT INTO library_cache(path, size, modified, isTrack, title, artist, album, durationMs, " +
                        "trackNumber, year, albumArtist, genre) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)"
                ).use { ps ->
                    for ((path, entry) in entries) {
                        val track = entry.track
                        ps.setString(1, path)
                        ps.setLong(2, entry.size)
                        ps.setLong(3, entry.modified)
                        ps.setInt(4, if (track == null) 0 else 1)
                        ps.setString(5, track?.title)
                        ps.setString(6, track?.artist)
                        ps.setString(7, track?.album)
                        ps.setLong(8, track?.durationMs ?: 0L)
                        if (track?.trackNumber != null) ps.setInt(9, track.trackNumber) else ps.setNull(9, java.sql.Types.INTEGER)
                        if (track?.year != null) ps.setInt(10, track.year) else ps.setNull(10, java.sql.Types.INTEGER)
                        ps.setString(11, track?.albumArtist)
                        ps.setString(12, track?.genre)
                        ps.addBatch()
                    }
                    ps.executeBatch()
                }
                connection.commit()
            } catch (t: Throwable) {
                runCatching { connection.rollback() }
                throw t
            } finally {
                connection.autoCommit = auto
            }
        }
    }

    /**
     * sqlite-jdbc's two locks. Every statement on this connection runs under the
     * second (its DB's execute, executeUpdate, executeBatch and prepare are all
     * synchronized on it); updates also take the first, the connection, before
     * it. They are only ever taken in that order - taking them the other way
     * round deadlocked against sqlite-jdbc's own updates.
     */
    private val statementLock: Any = (connection as? SQLiteConnection)?.database ?: connection

    /**
     * Runs the INSERT [sql] and returns the new row's id, or [none].
     *
     * Every thread shares this one connection, and the id is read back with a
     * second statement, SELECT last_insert_rowid(), which says whichever row any
     * thread inserted last: a song's play took a playlist's or a mark's id, and
     * its listening time was then written into that row (DesktopStoreTest: 280
     * of 450 plays, writing alongside playlists). Holding sqlite-jdbc's own lock
     * across the pair - both of them, in its own order - keeps any other
     * statement out from between them.
     * INSERT ... RETURNING would be one statement, but on a shared connection it
     * stays in progress while its row is read and trips other threads' commits
     * (SQLITE_BUSY).
     */
    private fun insertReturningId(sql: String, none: Long = 0L, bind: (PreparedStatement) -> Unit): Long =
        synchronized(connection) {
            synchronized(statementLock) {
                connection.prepareStatement(sql).use { ps ->
                    bind(ps)
                    ps.executeUpdate()
                }
                queryLong("SELECT last_insert_rowid()").takeIf { it > 0L } ?: none
            }
        }

    private fun queryLong(sql: String): Long {
        connection.createStatement().use { st ->
            st.executeQuery(sql).use { rs -> return if (rs.next()) rs.getLong(1) else 0L }
        }
    }

    fun close() = runCatching { connection.close() }.let { }

    companion object {
        /** 30s of audio before a play counts, matching the Android build. */
        const val QUALIFYING_MS = 30_000L

        /** Interpolated into SQL, so the set of legal names is closed here. */
        val MARK_COLUMNS = setOf(
            "artCheckedAt", "identifiedAt", "lyricsCheckedAt", "fingerprintedAt"
        )

        /** [once]'s key for [forgetFalseMarks]. */
        internal const val FALSE_MARKS_CLEARED = "bulk-false-marks-cleared"

        /** [once]'s key for [purgeMusixmatchLyrics]. */
        internal const val MUSIXMATCH_PURGED = "musixmatch-gibberish-purged"

        /** Bumped whenever a new table or index is added so warm launches skip redundant DDL. */
        private const val SCHEMA_VERSION = 2

        fun pathKey(path: String): Long = path.hashCode().toLong() and 0xFFFFFFFFL
    }
}
