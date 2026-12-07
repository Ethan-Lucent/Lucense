package com.exo.musicplayer.data.search

import com.exo.musicplayer.data.NameSearch
import com.exo.musicplayer.data.download.LinkResolver
import com.exo.musicplayer.data.playlist.PlaylistLinks
import java.net.URI

/** The search palette's sections, in the order shown when equally good. */
enum class PaletteSection(val label: String) {
    LINK("This link"),
    ACTIONS("Actions"),
    PAGES("Pages"),
    PLAYLISTS("Playlists"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    SONGS("Songs"),
    SEARCH("Elsewhere")
}

/** What can be done with a pasted/typed link, most likely first. */
enum class LinkAction { DOWNLOAD, DOWNLOAD_PLAYLIST, MAKE_PLAYLIST, IDENTIFY }

/** Platform-neutral shape of a searchable palette row. */
interface PaletteRankable {
    val section: PaletteSection
    val title: String
    val foldedTitle: String
    val foldedAll: String
}

/**
 * Pure command-palette / Search-Everything ranking shared between Desktop and Android.
 *
 * Every typed word must match somewhere in the row (order- and accent-insensitive).
 * Title match quality decides rank: exact (4), prefix (3), word-start (2), substring (1).
 * Sections are ordered by their best row, breaking ties by [PaletteSection.ordinal].
 */
object PaletteRanker {

    const val SONG_CAP = 25
    const val GROUP_CAP = 8

    const val TIP = "Type to find songs, albums, artists, settings and more"
    const val LINK_TIP = "Pick what to do with this link"

    val STARTERS = listOf(
        "Play or pause", "Next song", "Previous song", "Shuffle",
        "Library", "Playlists", "Discover", "Identify", "Download", "Settings"
    )

    private val SPACES = Regex("\\s+")

    /** 0 for no match; higher is better (1..4). */
    fun score(query: String, item: PaletteRankable): Int {
        val folded = NameSearch.fold(query).trim().replace(SPACES, " ")
        if (folded.isEmpty()) return 0
        return score(folded, folded.split(' '), item)
    }

    private fun score(folded: String, words: List<String>, item: PaletteRankable): Int {
        val all = item.foldedAll
        if (!words.all { it in all }) return 0
        val title = item.foldedTitle
        return when {
            title == folded -> 4
            title.startsWith(folded) -> 3
            title.contains(" $folded") || words.all { title.startsWith(it) || title.contains(" $it") } -> 2
            else -> 1
        }
    }

    /** Ranks [items] for [query]; an empty query returns the curated starter list. */
    fun <T : PaletteRankable> rank(query: String, items: List<T>): List<T> {
        val folded = NameSearch.fold(query).trim().replace(SPACES, " ")
        if (folded.isEmpty()) {
            return STARTERS.mapNotNull { name ->
                items.firstOrNull {
                    (it.section == PaletteSection.ACTIONS || it.section == PaletteSection.PAGES) &&
                        (it.title == name || (name == "Shuffle" && it.title.startsWith("Shuffle ")))
                }
            }
        }
        val words = folded.split(' ')
        val bySection = HashMap<PaletteSection, MutableList<Pair<T, Int>>>()
        for (item in items) {
            val s = score(folded, words, item)
            if (s > 0) bySection.getOrPut(item.section) { ArrayList() } += item to s
        }
        return bySection.entries
            .map { (section, found) ->
                val cap = when (section) {
                    PaletteSection.SONGS -> SONG_CAP
                    PaletteSection.ALBUMS, PaletteSection.ARTISTS, PaletteSection.PLAYLISTS -> GROUP_CAP
                    else -> Int.MAX_VALUE
                }
                section to found.sortedByDescending { it.second }.take(cap)
            }
            .sortedWith(
                compareByDescending<Pair<PaletteSection, List<Pair<T, Int>>>> { it.second.first().second }
                    .thenBy { it.first.ordinal }
            )
            .flatMap { (_, found) -> found.map { it.first } }
    }
}

/** Classifying a pasted or typed URL into link actions, shared between Desktop and Android. */
object PaletteLinkClassifier {

    private val LIST_ID = Regex("""[?&]list=([\w-]+)""")

    /** [text] as a web link, trimmed; null when it is anything else. */
    fun urlOf(text: String?): String? {
        val link = text?.trim().orEmpty()
        if (link.isEmpty() || link.any(Char::isWhitespace)) return null
        if (!link.startsWith("http://", ignoreCase = true) && !link.startsWith("https://", ignoreCase = true)) return null
        val host = runCatching { URI(link).host }.getOrNull()
        return link.takeIf { !host.isNullOrBlank() }
    }

    /** Host name without leading www., for display. */
    fun hostOf(url: String): String =
        runCatching { URI(url).host?.removePrefix("www.") }.getOrNull()?.takeIf { it.isNotBlank() } ?: url

    /** Whether [url] is a whole playlist, album, or artist profile that Playlists/Download can read. */
    fun isList(url: String): Boolean {
        if (LinkResolver.isArtistProfile(url)) return true
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val path = uri.path.orEmpty().lowercase().split('/').filter { it.isNotEmpty() }
        return when (PlaylistLinks.serviceOf(url)) {
            PlaylistLinks.Service.SPOTIFY -> "playlist" in path || "album" in path
            PlaylistLinks.Service.APPLE_MUSIC ->
                "playlist" in path || ("album" in path && uri.query.orEmpty().split('&').none { it.startsWith("i=") })
            PlaylistLinks.Service.YOUTUBE -> LinkResolver.isYouTubePlaylist(url, wholeList = false)
            PlaylistLinks.Service.SOUNDCLOUD -> "sets" in path
            PlaylistLinks.Service.DEEZER -> "playlist" in path || "album" in path
            else -> false
        }
    }

    /** A YouTube video played from inside a playlist: one song, or the whole list. */
    fun isVideoInList(url: String): Boolean =
        LinkResolver.isYouTubePlaylist(url, wholeList = true) && !LinkResolver.isYouTubePlaylist(url, wholeList = false)

    fun actionsFor(url: String): List<LinkAction> = when {
        isList(url) -> listOf(LinkAction.MAKE_PLAYLIST, LinkAction.DOWNLOAD, LinkAction.IDENTIFY)
        isVideoInList(url) -> listOf(LinkAction.DOWNLOAD, LinkAction.DOWNLOAD_PLAYLIST, LinkAction.MAKE_PLAYLIST, LinkAction.IDENTIFY)
        else -> listOf(LinkAction.DOWNLOAD, LinkAction.IDENTIFY)
    }

    /** Just the single video, stripping playlist query params. */
    fun singleVideo(url: String): String {
        val link = url.trim()
        val at = link.indexOf('?')
        if (at < 0) return link
        val kept = link.substring(at + 1).split('&').filterNot {
            val name = it.substringBefore('=')
            name == "list" || name == "index" || name == "start_radio" || name == "pp"
        }
        return link.substring(0, at) + if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
    }

    /** The YouTube playlist itself. */
    fun wholeList(url: String): String =
        LIST_ID.find(url)?.let { "https://www.youtube.com/playlist?list=" + it.groupValues[1] } ?: url.trim()
}
