package com.exo.musicplayer.data.library

import java.text.Normalizer
import java.util.Locale

/**
 * Pure album/artist grouping, credit splitting, fuzzy duplicate matching,
 * and formatting helpers shared between Desktop and Android.
 */
object GroupKeys {

    /**
     * What separates the names in a credit such as "A, B & C feat. D" or
     * "A x B (with C)". A plain " x " needs a space either side, so "Lil Nas X"
     * stays one name.
     */
    private val SEPARATOR = Regex(
        """\s*(?:[,;&]|[(\[]\s*(?:feat\.?|ft\.?|featuring|with)\s|\s(?:x|×|feat\.?|ft\.?|featuring|vs\.?)\s)\s*""",
        RegexOption.IGNORE_CASE
    )

    /** Bracketed edition notes: "(Deluxe Edition)", "[Remastered 2011]", "(Single)". */
    private val EDITION = Regex(
        """\s*[(\[][^)\]]*\b(?:deluxe|edition|remaster(?:ed)?|explicit|clean|expanded|bonus|single|ep|version|anniversary|special)\b[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE
    )

    /** A dashed edition note at the end: "Name - Single", "Name - EP". */
    private val DASHED = Regex(
        """\s+[-–]\s+(?:single|ep|deluxe(?: edition)?|remaster(?:ed)?.*)$""",
        RegexOption.IGNORE_CASE
    )

    private val SPACES = Regex("""\s+""")
    private val MARKS = Regex("""\p{M}+""")

    private fun bare(segment: String): String = segment.trim { it.isWhitespace() || it in "()[]" }

    fun splitArtists(credit: String?): List<String> {
        if (credit.isNullOrBlank()) return emptyList()
        return credit.split(SEPARATOR)
            .map(::bare)
            .filter { it.isNotEmpty() }
            .distinctBy(::caseKey)
    }

    /** The same name whatever its case or spacing. */
    fun caseKey(text: String): String = text.trim().replace(SPACES, " ").lowercase(Locale.ROOT)

    /**
     * The same name whatever its case, accents, punctuation, spacing or a
     * leading "The": "$kirmish" and "Kirmish", "Pröz" and "PROZ".
     */
    fun looseKey(text: String): String {
        var plain = MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFKD), "")
            .lowercase(Locale.ROOT)
            .trim()
        if (plain.startsWith("the ")) plain = plain.substring(4)
        return buildString { plain.forEach { if (it.isLetterOrDigit()) append(it) } }
    }

    /** An album's [looseKey], with edition notes such as "(Deluxe)" or "- Single" left off. */
    fun albumKey(album: String): String = looseKey(DASHED.replace(EDITION.replace(album, ""), ""))

    /** Who an album is filed under: its album artist, or else the first name in the song's credit. */
    fun albumArtistOf(albumArtist: String?, artist: String?): String =
        albumArtist?.trim()?.takeIf { it.isNotEmpty() }
            ?: splitArtists(artist).firstOrNull()
            ?: ""

    /**
     * The key of the album card a song belongs to, or null for a song with no album:
     * the album's name and who it is filed under, each whatever its case.
     */
    fun albumGroupKey(album: String?, albumArtist: String?, artist: String?): String? =
        album?.takeIf { it.isNotBlank() }
            ?.let { "album:" + caseKey(it) + "\u0000" + caseKey(albumArtistOf(albumArtist, artist)) }

    /** The key of the artist card for a name credited on a song. */
    fun artistGroupKey(name: String): String = "artist:" + caseKey(name)

    /** The spelling used most, the first one met on a tie. */
    fun mostCommon(values: List<String>): String =
        values.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: ""

    /**
     * [credit] with each name whose [caseKey] is in [from] replaced by [to],
     * the separators kept, and a name that now appears twice kept once:
     * "4ORTAKE, Pröz, 4ortake" becomes "4ortake, Pröz".
     */
    fun renameInCredit(credit: String, from: Set<String>, to: String): String {
        val out = StringBuilder()
        val seen = HashSet<String>()
        var separator = ""
        fun take(segment: String) {
            val name = bare(segment)
            if (name.isEmpty()) return
            val renamed = caseKey(name) in from
            if (!seen.add(if (renamed) caseKey(to) else caseKey(name))) return
            if (out.isNotEmpty()) out.append(separator)
            out.append(if (renamed) segment.replaceFirst(name, to) else segment)
        }
        var start = 0
        for (match in SEPARATOR.findAll(credit)) {
            take(credit.substring(start, match.range.first))
            separator = match.value
            start = match.range.last + 1
        }
        take(credit.substring(start))
        return out.toString().trim().ifEmpty { credit }
    }

    /**
     * Finds sets of groups that look like the same album or artist spelled more
     * than one way, ordered by most tracks first.
     */
    fun <T> duplicateSets(
        isAlbum: Boolean,
        groups: List<T>,
        nameOf: (T) -> String,
        trackCountOf: (T) -> Int,
        artistNamesOf: (T) -> Set<String>
    ): List<List<T>> {
        val sets = mutableListOf<List<T>>()
        val byName = groups.groupBy { if (isAlbum) albumKey(nameOf(it)) else looseKey(nameOf(it)) }
        for ((key, same) in byName) {
            if (key.isEmpty() || same.size < 2) continue
            if (!isAlbum) {
                sets.add(same)
            } else {
                sets.addAll(sharingAnArtist(same, artistNamesOf))
            }
        }
        return sets.sortedByDescending { set -> set.sumOf(trackCountOf) }
    }

    private fun <T> sharingAnArtist(albums: List<T>, artistNamesOf: (T) -> Set<String>): List<List<T>> {
        val names = albums.map { album ->
            artistNamesOf(album).map(::looseKey).filter { it.isNotEmpty() }.toSet()
        }
        val root = IntArray(albums.size) { it }
        fun find(i: Int): Int {
            var x = i
            while (root[x] != x) x = root[x]
            return x
        }
        for (i in albums.indices) {
            for (j in i + 1 until albums.size) {
                if (names[i].any { it in names[j] }) root[find(i)] = find(j)
            }
        }
        return albums.indices.groupBy { find(it) }.values
            .filter { it.size > 1 }
            .map { set -> set.map { albums[it] } }
    }

    /**
     * "Single" or "EP" where the name says so - "Name - EP", "Name (Single)" -
     * and otherwise "Album".
     */
    fun releaseKind(name: String): String {
        val plain = name.trim().lowercase(Locale.ROOT)
        return when {
            plain.endsWith("- single") || plain.endsWith("(single)") || plain.endsWith("[single]") -> "Single"
            plain.endsWith("- ep") || plain.endsWith("(ep)") || plain.endsWith("[ep]") || plain.endsWith(" ep") -> "EP"
            else -> "Album"
        }
    }

    /** A length as Spotify writes it under a title: "24 min 10 sec", "1 hr 12 min". */
    fun lengthInWords(ms: Long): String {
        val seconds = (ms.coerceAtLeast(0L)) / 1000
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        return when {
            hours > 0 -> "$hours hr $minutes min"
            minutes > 0 -> "$minutes min ${seconds % 60} sec"
            else -> "${seconds % 60} sec"
        }
    }
}
