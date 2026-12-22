package com.exo.musicplayer.ui

import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.library.GroupKeys
import com.exo.musicplayer.data.prefs.GroupSort
import com.exo.musicplayer.data.prefs.LibrarySort
import com.exo.musicplayer.data.update.Updates

/** Songs gathered under one album or one artist, for the Albums and Artists views. */
data class TrackGroup(
    val key: String,
    val name: String,
    /** The album's artist, or for an artist how many albums. */
    val subtitle: String?,
    val year: Int?,
    val tracks: List<Track>,
    val addedAt: Long,
    /** Who the album is by; empty for an artist or an uncredited album. */
    val artist: String = ""
) {
    /** The first song with a cover, to stand for the whole group. */
    val cover: Track? get() = tracks.firstOrNull { it.artPath != null } ?: tracks.firstOrNull()

    val albumCount: Int
        get() = tracks.mapNotNull { track ->
            track.album?.let(GroupKeys::caseKey)?.takeIf { it.isNotEmpty() }
        }.distinct().size
}

/** What an opened Album or Artist page needs on screen. */
data class OpenGroupPage(
    val group: TrackGroup,
    val isAlbum: Boolean,
    /** On an artist's page, their albums newest first; empty on an album page. */
    val albums: List<TrackGroup>,
    /** On an album's page, credited artists paired with their artist page key if present. */
    val credits: List<Pair<String, String?>>
)

/** Albums or artists planned to become one called [name] (and [artist] for albums). */
data class GroupMergePlan(
    val isAlbum: Boolean,
    val groups: List<TrackGroup>,
    val name: String,
    val artist: String
)

/** The library tools, as on Windows, minus Names from folders: a phone keeps its songs in one flat folder. */
enum class LibraryTool(val label: String, val note: String, val group: String) {
    NAMES_TAGS(
        "Names & tags",
        "Looks songs up by name, then writes the song's own name, or the album, year and genre, or both — it asks which.",
        "Naming"
    ),
    IDENTIFY(
        "Identify by sound",
        "Fingerprints the audio itself. Slower, but it works on files with no usable name at all.",
        "Naming"
    ),
    TELEGRAM(
        "Mass fix Telegram songs",
        "Names songs from \"Title   Artist\" file names, the shape Telegram exports come in, and fills in lengths the file never stated.",
        "Naming"
    ),
    COVERS("Covers", "Finds missing cover art, asking six sources at once. Songs that already have art are left alone.", "Artwork and words"),
    LYRICS("Lyrics", "Four services in turn, keeping timed lyrics where they exist.", "Artwork and words"),
    LEVELS("Level volumes", "Measures how loud each song really is, so they all play at the same level.", "Sound")
}

/** A library job in progress or just finished, shown in place in the tools sheet and in Fix. */
data class ToolJob(
    val label: String,
    val done: Int = 0,
    val total: Int = 0,
    val current: String = "",
    val running: Boolean = true,
    val note: String? = null
) {
    val progress: Float get() = if (total > 0) done.toFloat() / total else 0f
}

/** Whether there's a newer build to install, as Settings shows it. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val version: String) : UpdateState
    data class Available(
        val version: String,
        val url: String,
        val asset: Updates.Asset? = null,
        val notes: String = ""
    ) : UpdateState
    data class Downloading(
        val version: String,
        val url: String,
        val asset: Updates.Asset,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateState {
        val progress: Float?
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
    }
    data class ReadyToInstall(
        val version: String,
        val url: String,
        val apkPath: String,
        val apkSizeBytes: Long,
        val asset: Updates.Asset? = null
    ) : UpdateState
    data class Error(
        val message: String,
        val version: String? = null,
        val url: String? = null,
        val asset: Updates.Asset? = null
    ) : UpdateState
    data object Failed : UpdateState
}

val UpdateState.bannerVersion: String?
    get() = when (this) {
        is UpdateState.Available -> version
        is UpdateState.Downloading -> version
        is UpdateState.ReadyToInstall -> version
        is UpdateState.Error -> version
        UpdateState.Idle, UpdateState.Checking, is UpdateState.UpToDate, UpdateState.Failed -> null
    }

internal object Sorting {

    private fun key(text: String?): String = GroupKeys.caseKey(text.orEmpty())

    /** The same nine orders, and directions, as Windows. */
    fun tracks(all: List<Track>, sort: LibrarySort, listened: Map<Long, Long>): List<Track> = when (sort) {
        LibrarySort.ARTIST -> all.sortedWith(
            compareBy<Track>({ it.artist.isNullOrBlank() }, { key(it.artist) }, { key(it.title) })
        )
        LibrarySort.TITLE -> all.sortedBy { key(it.title) }
        LibrarySort.ALBUM -> all.sortedWith(
            compareBy<Track>({ it.album.isNullOrBlank() }, { key(it.album) }, { it.trackNumber ?: 0 }, { key(it.title) })
        )
        LibrarySort.DURATION -> all.sortedByDescending { it.durationMs }
        LibrarySort.PLAYS -> all.sortedWith(compareByDescending<Track> { it.playCount }.thenBy { key(it.title) })
        LibrarySort.LISTEN_TIME -> all.sortedWith(
            compareByDescending<Track> { listened[it.id] ?: 0L }.thenBy { key(it.title) }
        )
        LibrarySort.ADDED -> all.sortedByDescending { it.addedAt }
        LibrarySort.RATING -> all.sortedWith(compareByDescending<Track> { it.rating }.thenBy { key(it.title) })
        LibrarySort.YEAR -> all.sortedWith(
            compareByDescending<Track> { it.year ?: 0 }.thenBy { key(it.artist) }.thenBy { key(it.title) }
        )
    }

    fun albums(all: List<Track>, sort: GroupSort): List<TrackGroup> {
        val groups = all.filter { !it.album.isNullOrBlank() }
            .groupBy { GroupKeys.albumGroupKey(it.album, it.albumArtist, it.artist)!! }
            .map { (k, songs) ->
                val ordered = songs.sortedWith(
                    compareBy<Track>({ it.trackNumber ?: Int.MAX_VALUE }, { key(it.title) })
                )
                val artist = GroupKeys.mostCommon(
                    ordered.map { it.albumArtist?.trim()?.takeIf(String::isNotEmpty) ?: it.artist?.trim().orEmpty() }
                )
                val year = ordered.mapNotNull { it.year?.takeIf { y -> y > 0 } }
                    .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
                TrackGroup(
                    key = k,
                    name = GroupKeys.mostCommon(ordered.map { it.album!!.trim() }),
                    subtitle = artist.takeIf { it.isNotEmpty() },
                    year = year,
                    tracks = ordered,
                    addedAt = ordered.maxOf { it.addedAt },
                    artist = artist
                )
            }
        return groups(groups, sort)
    }

    fun artists(all: List<Track>, sort: GroupSort): List<TrackGroup> {
        val byKey = LinkedHashMap<String, MutableList<Pair<String, Track>>>()
        for (track in all) {
            for (name in GroupKeys.splitArtists(track.artist)) {
                byKey.getOrPut(GroupKeys.artistGroupKey(name)) { mutableListOf() }.add(name to track)
            }
        }
        val groups = byKey.map { (k, entries) ->
            val ordered = entries.map { it.second }.sortedWith(
                compareBy<Track>({ key(it.album ?: "\uFFFF") }, { it.trackNumber ?: Int.MAX_VALUE }, { key(it.title) })
            )
            val albumCount = ordered.mapNotNull { it.album?.let(GroupKeys::caseKey)?.takeIf(String::isNotEmpty) }.distinct().size
            TrackGroup(
                key = k,
                name = GroupKeys.mostCommon(entries.map { it.first }),
                subtitle = when (albumCount) {
                    0 -> null
                    1 -> "1 album"
                    else -> "$albumCount albums"
                },
                year = ordered.mapNotNull { it.year?.takeIf { y -> y > 0 } }.maxOrNull(),
                tracks = ordered,
                addedAt = ordered.maxOf { it.addedAt },
                artist = ""
            )
        }
        return groups(groups, sort)
    }

    fun duplicateMergePlans(isAlbum: Boolean, groups: List<TrackGroup>): List<GroupMergePlan> =
        GroupKeys.duplicateSets(
            isAlbum = isAlbum,
            groups = groups,
            nameOf = { it.name },
            trackCountOf = { it.tracks.size },
            artistNamesOf = { album ->
                album.tracks.flatMap { GroupKeys.splitArtists(it.artist) + listOfNotNull(it.albumArtist) }.toSet()
            }
        ).map { set -> mergePlan(isAlbum, set) }

    fun mergePlan(isAlbum: Boolean, groups: List<TrackGroup>): GroupMergePlan {
        val biggest = groups.maxBy { it.tracks.size }
        val artist = if (isAlbum) {
            GroupKeys.mostCommon(groups.flatMap { g -> List(g.tracks.size) { g.artist } })
        } else {
            ""
        }
        return GroupMergePlan(isAlbum, groups, biggest.name, artist)
    }

    private fun groups(groups: List<TrackGroup>, sort: GroupSort): List<TrackGroup> = when (sort) {
        GroupSort.NAME -> groups.sortedBy { key(it.name) }
        GroupSort.ARTIST -> groups.sortedWith(compareBy<TrackGroup>({ key(it.artist.ifEmpty { it.subtitle.orEmpty() }) }, { key(it.name) }))
        GroupSort.TRACKS -> groups.sortedWith(compareByDescending<TrackGroup> { it.tracks.size }.thenBy { key(it.name) })
        GroupSort.YEAR -> groups.sortedWith(compareByDescending<TrackGroup> { it.year ?: 0 }.thenBy { key(it.name) })
        GroupSort.ADDED -> groups.sortedByDescending { it.addedAt }
    }
}
