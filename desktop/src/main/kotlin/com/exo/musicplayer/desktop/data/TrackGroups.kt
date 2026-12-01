package com.exo.musicplayer.desktop.data

import com.exo.musicplayer.data.library.GroupKeys
import com.exo.musicplayer.desktop.library.DesktopTrack
import java.io.File

/** The two ways the library is gathered into cards. */
enum class CollectionKind(val singular: String, val plural: String) {
    ALBUMS("album", "albums"),
    ARTISTS("artist", "artists")
}

/** How album and artist cards are ordered. */
enum class GroupSort(val label: String, val albums: Boolean = true, val artists: Boolean = true) {
    NAME("Name"),
    ARTIST("Artist", artists = false),
    TRACKS("Most songs"),
    YEAR("Newest", artists = false),
    ADDED("Recently added");

    companion object {
        fun choices(kind: CollectionKind): List<GroupSort> =
            entries.filter { if (kind == CollectionKind.ALBUMS) it.albums else it.artists }
    }
}

/** One album or artist card. */
data class TrackGroup(
    /** What picks and grid items are keyed on. */
    val key: String,
    val name: String,
    /** Who the album is by; empty for an artist, or an album nobody is credited on. */
    val artist: String,
    val tracks: List<DesktopTrack>
) {
    val albumCount: Int
        get() = tracks.mapNotNull { track ->
            track.album?.let(TrackGroups::caseKey)?.takeIf { it.isNotEmpty() }
        }.distinct().size
}

/** Albums or artists to become one called [name] - and, for albums, by [artist]. */
data class MergePlan(
    val kind: CollectionKind,
    val groups: List<TrackGroup>,
    val name: String,
    val artist: String
)

/** Tag fields to write to one file; null leaves a field as it is. */
data class TagChange(
    val file: File,
    val title: String? = null,
    val artist: String? = null,
    val year: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val genre: String? = null
)

/**
 * Gathers songs into albums and artists, spots ones spelled more than one way,
 * and works out the tag changes that merge them.
 *
 * Kept apart from Compose and from the files themselves, so all of it can be
 * checked against made-up libraries.
 */
object TrackGroups {

    fun splitArtists(credit: String?): List<String> = GroupKeys.splitArtists(credit)

    /** The same name whatever its case or spacing. */
    fun caseKey(text: String): String = GroupKeys.caseKey(text)

    /**
     * The same name whatever its case, accents, punctuation, spacing or a
     * leading "The": "$kirmish" and "Kirmish", "Pröz" and "PROZ".
     */
    fun looseKey(text: String): String = GroupKeys.looseKey(text)

    /** An album's [looseKey], with edition notes such as "(Deluxe)" or "- Single" left off. */
    fun albumKey(album: String): String = GroupKeys.albumKey(album)

    /** Who an album is filed under: its album artist, or else the first name in the song's credit. */
    fun albumArtistOf(track: DesktopTrack): String = GroupKeys.albumArtistOf(track.albumArtist, track.artist)

    /**
     * The key of the album card [track] is on, or null for a song with no album:
     * the album's name and who it is filed under, each whatever its case.
     */
    fun albumGroupKey(track: DesktopTrack): String? = GroupKeys.albumGroupKey(track.album, track.albumArtist, track.artist)

    /** The key of the artist card for a name credited on a song. */
    fun artistGroupKey(name: String): String = GroupKeys.artistGroupKey(name)

    fun gather(kind: CollectionKind, tracks: List<DesktopTrack>, sort: GroupSort): List<TrackGroup> =
        if (kind == CollectionKind.ALBUMS) albums(tracks, sort) else artists(tracks, sort)

    /** An album's own order: by track number, then by title for songs without one. */
    val ALBUM_ORDER: Comparator<DesktopTrack> =
        compareBy<DesktopTrack> { it.trackNumber ?: Int.MAX_VALUE }.thenBy { caseKey(it.title) }

    /**
     * [group] in an order of its own, given as the files' paths: the songs in
     * it first, as dragged, then any added to the album since, in the album's
     * own order. Paths of songs no longer there are passed over.
     */
    fun inOrder(group: TrackGroup, paths: List<String>): TrackGroup {
        val at = HashMap<String, Int>(paths.size * 2)
        paths.forEachIndexed { index, path -> at.putIfAbsent(path, index) }
        val (placed, rest) = group.tracks.partition { it.file.absolutePath in at }
        return group.copy(tracks = placed.sortedBy { at.getValue(it.file.absolutePath) } + rest.sortedWith(ALBUM_ORDER))
    }

    /**
     * Songs with the same album name, give or take case, filed under the same
     * artist. Filed under the first name in the credit rather than all of it,
     * so one song "feat." someone doesn't split its album in two.
     */
    fun albums(tracks: List<DesktopTrack>, sort: GroupSort = GroupSort.NAME): List<TrackGroup> {
        val groups = tracks
            .filter { !it.album.isNullOrBlank() }
            .groupBy { albumGroupKey(it)!! }
            .map { (key, members) ->
                TrackGroup(
                    key = key,
                    name = mostCommon(members.map { it.album!!.trim() }),
                    artist = mostCommon(
                        members.map { it.albumArtist?.trim()?.takeIf(String::isNotEmpty) ?: it.artist?.trim().orEmpty() }
                    ),
                    tracks = members.sortedWith(ALBUM_ORDER)
                )
            }
        return sorted(groups, sort)
    }

    /** Every name credited on a song gets the song, so "A & B" appears under both. */
    fun artists(tracks: List<DesktopTrack>, sort: GroupSort = GroupSort.NAME): List<TrackGroup> {
        val byKey = LinkedHashMap<String, MutableList<Pair<String, DesktopTrack>>>()
        for (track in tracks) {
            for (name in splitArtists(track.artist)) {
                byKey.getOrPut(artistGroupKey(name)) { mutableListOf() }.add(name to track)
            }
        }
        val groups = byKey.map { (key, entries) ->
            TrackGroup(
                key = key,
                name = mostCommon(entries.map { it.first }),
                artist = "",
                tracks = entries.map { it.second }.sortedWith(
                    compareBy<DesktopTrack> { caseKey(it.album ?: "￿") }
                        .thenBy { it.trackNumber ?: Int.MAX_VALUE }
                        .thenBy { caseKey(it.title) }
                )
            )
        }
        return sorted(groups, sort)
    }

    private fun sorted(groups: List<TrackGroup>, sort: GroupSort): List<TrackGroup> = when (sort) {
        GroupSort.NAME -> groups.sortedBy { caseKey(it.name) }
        GroupSort.ARTIST -> groups.sortedWith(compareBy<TrackGroup> { caseKey(it.artist) }.thenBy { caseKey(it.name) })
        GroupSort.TRACKS -> groups.sortedWith(
            compareByDescending<TrackGroup> { it.tracks.size }.thenBy { caseKey(it.name) }
        )
        GroupSort.YEAR -> groups.sortedWith(
            compareByDescending<TrackGroup> { group -> group.tracks.maxOf { it.year ?: 0 } }.thenBy { caseKey(it.name) }
        )
        GroupSort.ADDED -> {
            val added = groups.associate { group ->
                group.key to group.tracks.maxOf { it.lastModifiedMs.takeIf { ts -> ts > 0L } ?: it.file.lastModified() }
            }
            groups.sortedByDescending { added[it.key] }
        }
    }

    /** The spelling used most, the first one met on a tie. */
    private fun mostCommon(values: List<String>): String = GroupKeys.mostCommon(values)

    /**
     * Sets of cards that look like one album or artist spelled more than one
     * way, the most songs first. Artists match on [looseKey]. Albums match on
     * [albumKey] and must share an artist as well, so two artists' "Greatest
     * Hits" are left apart.
     */
    fun duplicates(kind: CollectionKind, groups: List<TrackGroup>): List<List<TrackGroup>> =
        GroupKeys.duplicateSets(
            isAlbum = kind == CollectionKind.ALBUMS,
            groups = groups,
            nameOf = { it.name },
            trackCountOf = { it.tracks.size },
            artistNamesOf = { album ->
                album.tracks.flatMap { splitArtists(it.artist) + listOfNotNull(it.albumArtist) }.toSet()
            }
        )

    /** The name with the most songs is kept; an album keeps the artist most of its songs are credited to. */
    fun plan(kind: CollectionKind, groups: List<TrackGroup>): MergePlan {
        val biggest = groups.maxBy { it.tracks.size }
        val artist = if (kind == CollectionKind.ALBUMS) {
            mostCommon(groups.flatMap { group -> List(group.tracks.size) { group.artist } })
        } else {
            ""
        }
        return MergePlan(kind, groups, biggest.name, artist)
    }

    /** The tag writes that make [plan] one album or artist; songs already right are left out. */
    fun changes(plan: MergePlan): List<TagChange> {
        val name = plan.name.trim()
        if (name.isEmpty()) return emptyList()
        val songs = plan.groups.flatMap { it.tracks }.distinctBy { it.file.absolutePath }
        return when (plan.kind) {
            CollectionKind.ALBUMS -> songs.mapNotNull { track ->
                val album = name.takeIf { it != track.album }
                val albumArtist = plan.artist.trim().takeIf { it.isNotEmpty() && it != track.albumArtist }
                if (album == null && albumArtist == null) {
                    null
                } else {
                    TagChange(track.file, album = album, albumArtist = albumArtist)
                }
            }
            CollectionKind.ARTISTS -> {
                val from = plan.groups.map { caseKey(it.name) }.toSet()
                songs.mapNotNull { track ->
                    val credit = track.artist?.let { renameInCredit(it, from, name) }?.takeIf { it != track.artist }
                    val albumArtist = track.albumArtist?.let { renameInCredit(it, from, name) }
                        ?.takeIf { it != track.albumArtist }
                    if (credit == null && albumArtist == null) {
                        null
                    } else {
                        TagChange(track.file, artist = credit, albumArtist = albumArtist)
                    }
                }
            }
        }
    }

    /**
     * [credit] with each name whose [caseKey] is in [from] replaced by [to],
     * the separators kept, and a name that now appears twice kept once:
     * "4ORTAKE, Pröz, 4ortake" becomes "4ortake, Pröz".
     */
    fun renameInCredit(credit: String, from: Set<String>, to: String): String =
        GroupKeys.renameInCredit(credit, from, to)
}
