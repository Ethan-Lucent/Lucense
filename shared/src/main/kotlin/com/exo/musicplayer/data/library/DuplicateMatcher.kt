package com.exo.musicplayer.data.library

import java.util.Locale
import kotlin.math.abs

/**
 * The "is this the same song twice?" heuristic, independent of storage.
 *
 * Android matches Room entities and Windows matches files on disk, but the
 * judgement is identical, and it is the part worth getting right: a wrong guess
 * costs someone a file they cannot get back. Keeping one implementation means
 * the two platforms cannot quietly drift apart on what counts as a duplicate.
 */
object DuplicateMatcher {

    /** Tracks whose lengths differ by more than this are treated as different. */
    const val DURATION_TOLERANCE_MS = 5_000L

    private val NOISE = Regex(
        """\((?:official|official video|official audio|lyrics|lyric video|audio|hd|hq|"""
            + """remaster(?:ed)?(?:\s+\d{4})?|explicit|clean|visualizer)\)""",
        RegexOption.IGNORE_CASE
    )
    private val BRACKETS = Regex("""\[[^\]]*]""")
    private val FEATURED = Regex("""\b(feat\.?|ft\.?|featuring)\b.*""", RegexOption.IGNORE_CASE)
    private val NON_ALPHANUMERIC = Regex("""[^a-z0-9]+""")
    private val RUNS_OF_SPACE = Regex("""\s+""")

    /**
     * Reduces a title to something comparable: "Song (Official Video)" and
     * "Song feat. Someone" both collapse to "song".
     */
    fun normalize(text: String?): String {
        if (text.isNullOrBlank()) return ""
        return text.lowercase(Locale.ROOT)
            .replace(NOISE, " ")
            .replace(BRACKETS, " ")
            .replace(FEATURED, " ")
            .replace(NON_ALPHANUMERIC, " ")
            .trim()
            .replace(RUNS_OF_SPACE, " ")
    }

    /** One duplicate set: the copy worth keeping, and the rest. */
    data class Group<T>(val keep: T, val remove: List<T>)

    /** Lightweight reference to a track already in the user's library. */
    data class LibraryTrackRef(
        val artist: String?,
        val title: String,
        val durationMs: Long = 0L
    )

    /** Result of filtering a remote catalog (artist discography / playlist) against the library. */
    data class CatalogFilterResult<T>(
        val toDownload: List<T>,
        val alreadyInLibrary: List<T>,
        val catalogDuplicatesRemoved: Int
    )

    private val DASH_SPLIT = Regex("""\s+[—–-]\s+""")
    private val ARTIST_SPLIT = Regex("""\s*(?:,|&|;|/|\s+x\s+)\s*""", RegexOption.IGNORE_CASE)

    /** Splits `"Artist - Title"` when [artist] is blank so untagged files still match cleanly. */
    private fun splitArtistTitle(artist: String?, title: String?): Pair<String?, String> {
        val cleanTitle = title.orEmpty().trim()
        if (!artist.isNullOrBlank()) return artist to cleanTitle
        val parts = DASH_SPLIT.split(cleanTitle, limit = 2)
        return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            parts[0].trim() to parts[1].trim()
        } else {
            null to cleanTitle
        }
    }

    private fun primaryArtist(artist: String?): String {
        if (artist.isNullOrBlank()) return ""
        val first = ARTIST_SPLIT.split(artist.trim(), limit = 2).firstOrNull().orEmpty()
        return normalize(first)
    }

    private fun artistsCompatible(artistA: String?, artistB: String?): Boolean {
        val normA = normalize(artistA)
        val normB = normalize(artistB)
        if (normA.isEmpty() || normB.isEmpty()) return true
        if (normA == normB) return true
        val primA = primaryArtist(artistA)
        val primB = primaryArtist(artistB)
        if (primA.isNotEmpty() && primA == primB) return true
        if (primA.length >= 3 && containsWholePhrase(normB, primA)) return true
        if (primB.length >= 3 && containsWholePhrase(normA, primB)) return true
        return false
    }

    private fun containsWholePhrase(haystack: String, needle: String): Boolean {
        if (haystack == needle) return true
        return haystack.startsWith("$needle ") ||
            haystack.endsWith(" $needle") ||
            haystack.contains(" $needle ")
    }

    /**
     * Returns true when two tracks represent the same recording, ignoring noise tags
     * (`(Official Video)`, `[Explicit]`, `feat.`) and handling untagged `"Artist - Title"` names,
     * while keeping distinct versions (e.g. Remix / Sped Up / Acoustic) and mismatched durations apart.
     */
    fun isSameTrack(
        artistA: String?,
        titleA: String?,
        durationAMs: Long,
        artistB: String?,
        titleB: String?,
        durationBMs: Long,
        durationToleranceMs: Long = 10_000L
    ): Boolean {
        val (aArtist, aTitle) = splitArtistTitle(artistA, titleA)
        val (bArtist, bTitle) = splitArtistTitle(artistB, titleB)
        val normTitleA = normalize(aTitle)
        val normTitleB = normalize(bTitle)
        if (normTitleA.isEmpty() || normTitleA != normTitleB) return false
        if (!artistsCompatible(aArtist, bArtist)) return false
        if (durationAMs > 0L && durationBMs > 0L && abs(durationAMs - durationBMs) > durationToleranceMs) {
            return false
        }
        return true
    }

    /**
     * Deduplicates [candidates] internally (e.g. single vs album duplicate on an artist profile)
     * and excludes tracks already present in [library].
     */
    fun <T> filterAgainstLibrary(
        candidates: List<T>,
        library: List<LibraryTrackRef>,
        artistOf: (T) -> String?,
        titleOf: (T) -> String,
        durationOf: (T) -> Long
    ): CatalogFilterResult<T> {
        val libraryByTitle = HashMap<String, MutableList<LibraryTrackRef>>(library.size)
        for (ref in library) {
            val (_, resolvedTitle) = splitArtistTitle(ref.artist, ref.title)
            val key = normalize(resolvedTitle)
            if (key.isNotEmpty()) {
                libraryByTitle.getOrPut(key) { ArrayList(1) } += ref
            }
        }

        val seenCatalogByTitle = HashMap<String, MutableList<LibraryTrackRef>>(candidates.size)
        val toDownload = ArrayList<T>(candidates.size)
        val alreadyInLibrary = ArrayList<T>()
        var catalogDuplicatesRemoved = 0

        for (item in candidates) {
            val rawArtist = artistOf(item)
            val rawTitle = titleOf(item)
            val dur = durationOf(item)
            val (_, resolvedTitle) = splitArtistTitle(rawArtist, rawTitle)
            val key = normalize(resolvedTitle)

            if (key.isNotEmpty()) {
                val seen = seenCatalogByTitle[key]
                if (seen != null && seen.any {
                        isSameTrack(rawArtist, rawTitle, dur, it.artist, it.title, it.durationMs)
                    }
                ) {
                    catalogDuplicatesRemoved++
                    continue
                }
                seenCatalogByTitle.getOrPut(key) { ArrayList(1) } += LibraryTrackRef(rawArtist, rawTitle, dur)

                val existing = libraryByTitle[key]
                if (existing != null && existing.any {
                        isSameTrack(rawArtist, rawTitle, dur, it.artist, it.title, it.durationMs)
                    }
                ) {
                    alreadyInLibrary += item
                    continue
                }
            }
            toDownload += item
        }

        return CatalogFilterResult(
            toDownload = toDownload,
            alreadyInLibrary = alreadyInLibrary,
            catalogDuplicatesRemoved = catalogDuplicatesRemoved
        )
    }

    /**
     * @param keeperOrder sorted ascending; the first item survives.
     */
    fun <T> group(
        items: List<T>,
        artistOf: (T) -> String?,
        titleOf: (T) -> String?,
        durationOf: (T) -> Long,
        keeperOrder: Comparator<T>
    ): List<Group<T>> {
        val buckets = items
            .groupBy { "${normalize(artistOf(it))}|${normalize(titleOf(it))}" }
            .filterKeys { it != "|" }

        return buckets.values.flatMap { candidates ->
            if (candidates.size < 2) return@flatMap emptyList()

            // Within a title match, split further by length so a short edit and
            // a full version are not treated as copies of each other.
            val byLength = mutableListOf<MutableList<T>>()
            for (item in candidates.sortedBy(durationOf)) {
                val length = durationOf(item)
                val slot = byLength.firstOrNull { existing ->
                    val reference = durationOf(existing.first())
                    reference <= 0 || length <= 0 ||
                        abs(reference - length) <= DURATION_TOLERANCE_MS
                }
                if (slot == null) byLength += mutableListOf(item) else slot += item
            }

            byLength.filter { it.size > 1 }.map { found ->
                val ordered = found.sortedWith(keeperOrder)
                Group(keep = ordered.first(), remove = ordered.drop(1))
            }
        }
    }
}
