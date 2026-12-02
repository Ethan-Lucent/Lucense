package com.exo.musicplayer.data.lyrics

import com.exo.musicplayer.data.net.Http
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlin.math.abs

/**
 * Synced lyrics from QQ Music's public search + lyric endpoints.
 *
 * Uses [Http.get] with `Referer: https://y.qq.com/` so all requests share keep-alive
 * pooling, proxy settings, [com.exo.musicplayer.data.net.HttpTally] accounting, and
 * cooperative cancellation.
 */
class QQMusicLyricsProvider(
    private val fetchUrl: suspend (url: String, headers: Map<String, String>) -> String? =
        { url, headers -> Http.get(url, headers = headers, limits = LIMITS) }
) : LyricsProvider {

    override val label = "QQ Music"

    override suspend fun fetch(
        title: String,
        artist: String?,
        album: String?,
        durationMs: Long
    ): LyricsFetch {
        val keyword = listOfNotNull(
            artist?.trim()?.takeIf { it.isNotEmpty() },
            title.trim().takeIf { it.isNotEmpty() }
        ).joinToString(" ")
        if (keyword.isBlank()) return LyricsFetch.NotFound

        val searchUrl = "$SEARCH_URL?w=${encode(keyword)}&format=json&p=1&n=8"
        val searchBody = fetchUrl(searchUrl, HEADERS) ?: return LyricsFetch.NotFound
        val candidates = parseSearchCandidates(searchBody) ?: return LyricsFetch.NotFound
        val best = pickBestCandidate(candidates, title, artist, durationMs) ?: return LyricsFetch.NotFound

        val lyricUrl = "$LYRIC_URL?songmid=${encode(best.songMid)}&format=json&nobase64=1"
        val lyricBody = fetchUrl(lyricUrl, HEADERS) ?: return LyricsFetch.NotFound
        val rawLrc = extractLyricText(lyricBody) ?: return LyricsFetch.NotFound
        return parseLrc(rawLrc)
    }

    internal data class Candidate(
        val songMid: String,
        val title: String,
        val artist: String,
        val durationMs: Long
    )

    companion object {
        private const val SEARCH_URL = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp"
        private const val LYRIC_URL = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg"

        private val LIMITS = Http.Limits(connectMs = 6_000, readMs = 10_000)
        private val HEADERS = mapOf(
            "Referer" to "https://y.qq.com/",
            "Origin" to "https://y.qq.com"
        )

        private val TIMESTAMP_RE = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        private val META_TAG_RE = Regex("""^\[[a-zA-Z#]+:.*]$""")
        private val VARIANT_PENALTY_RE = Regex("""\b(remix|dj|live|cover|karaoke|instrumental|sped up|slowed|8d|bootleg)\b""", RegexOption.IGNORE_CASE)
        private val INSTRUMENTAL_MARKERS = listOf(
            "纯音乐，请欣赏",
            "纯音乐,请欣赏",
            "此歌曲为没有填词的纯音乐",
            "该歌曲为纯音乐",
            "no lyrics",
            "instrumental"
        )

        private fun encode(s: String): String =
            URLEncoder.encode(s, StandardCharsets.UTF_8.name())

        private fun normalize(s: String): String =
            s.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

        internal fun parseSearchCandidates(jsonBody: String): List<Candidate>? {
            val cleaned = stripJsonp(jsonBody)
            val root = runCatching { JSONObject(cleaned) }.getOrNull() ?: return null
            val list = root.optJSONObject("data")
                ?.optJSONObject("song")
                ?.optJSONArray("list")
                ?: return null
            val out = mutableListOf<Candidate>()
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val mid = item.optString("songmid").trim()
                if (mid.isEmpty()) continue
                val name = unescapeHtml(item.optString("songname").trim())
                val singers = item.optJSONArray("singer")
                val artist = buildString {
                    if (singers != null) {
                        for (s in 0 until singers.length()) {
                            val n = singers.optJSONObject(s)?.optString("name")?.trim().orEmpty()
                            if (n.isNotEmpty()) {
                                if (isNotEmpty()) append(", ")
                                append(unescapeHtml(n))
                            }
                        }
                    }
                }
                val durMs = item.optLong("interval", 0L).coerceAtLeast(0L) * 1_000L
                out += Candidate(mid, name, artist, durMs)
            }
            return out
        }

        internal fun pickBestCandidate(
            candidates: List<Candidate>,
            wantTitle: String,
            wantArtist: String?,
            durationMs: Long
        ): Candidate? {
            if (candidates.isEmpty()) return null
            val normTitle = normalize(wantTitle)
            val normArtist = normalize(wantArtist.orEmpty())
            val titleTokens = normTitle.split(' ').filter { it.isNotEmpty() }.toSet()
            val artistTokens = normArtist.split(' ').filter { it.isNotEmpty() }.toSet()
            val wantVariant = VARIANT_PENALTY_RE.containsMatchIn(wantTitle)

            var best: Candidate? = null
            var bestRank = Int.MIN_VALUE

            for (c in candidates) {
                var rank = 0
                val cTitle = normalize(c.title)
                val cArtist = normalize(c.artist)

                if (normTitle.isNotEmpty() && cTitle.isNotEmpty()) {
                    when {
                        cTitle == normTitle -> rank += 80
                        cTitle.contains(normTitle) || normTitle.contains(cTitle) -> rank += 45
                        else -> {
                            val overlap = titleTokens.count { it in cTitle.split(' ') }
                            rank += overlap * 15
                            if (overlap == 0) rank -= 70
                        }
                    }
                }
                if (normArtist.isNotEmpty() && cArtist.isNotEmpty()) {
                    when {
                        cArtist == normArtist -> rank += 50
                        cArtist.contains(normArtist) || normArtist.contains(cArtist) -> rank += 30
                        else -> {
                            val overlap = artistTokens.count { it in cArtist.split(' ') }
                            rank += overlap * 12
                            if (overlap == 0) rank -= 25
                        }
                    }
                }
                if (durationMs > 0L && c.durationMs > 0L) {
                    val diff = abs(c.durationMs - durationMs)
                    rank += when {
                        diff <= 2_000L -> 60
                        diff <= 5_000L -> 35
                        diff <= 10_000L -> 10
                        diff <= 20_000L -> -20
                        else -> -80
                    }
                }
                if (!wantVariant && VARIANT_PENALTY_RE.containsMatchIn(c.title)) {
                    rank -= 35
                }
                if (rank > bestRank) {
                    bestRank = rank
                    best = c
                }
            }
            return if (bestRank >= 0) best else null
        }

        internal fun extractLyricText(jsonBody: String): String? {
            val cleaned = stripJsonp(jsonBody)
            val root = runCatching { JSONObject(cleaned) }.getOrNull() ?: return null
            if (root.optInt("retcode", 0) != 0 && root.optInt("code", 0) != 0) return null
            val raw = root.optString("lyric").trim()
            if (raw.isEmpty()) return null
            val decoded = if (TIMESTAMP_RE.containsMatchIn(raw) || raw.contains("[ti:") || raw.contains("[ar:")) {
                raw
            } else {
                KuGouLyricsProvider.decodeBase64Utf8(raw) ?: raw
            }
            return unescapeHtml(decoded)
        }

        internal fun parseLrc(rawLrc: String): LyricsFetch {
            val cleaned = rawLrc.removePrefix("\uFEFF")
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .trim()
            if (cleaned.isEmpty()) return LyricsFetch.NotFound

            val syncedLines = mutableListOf<String>()
            val plainLines = mutableListOf<String>()
            var sawInstrumentalMarker = false

            for (rawLine in cleaned.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty() || META_TAG_RE.matches(line)) continue
                val hasStamp = TIMESTAMP_RE.containsMatchIn(line)
                val textOnly = TIMESTAMP_RE.replace(line, "").trim()
                if (textOnly.isEmpty()) continue
                if (INSTRUMENTAL_MARKERS.any { textOnly.contains(it, ignoreCase = true) }) {
                    sawInstrumentalMarker = true
                    continue
                }
                plainLines += textOnly
                if (hasStamp) syncedLines += line
            }

            if (plainLines.isEmpty()) {
                return if (sawInstrumentalMarker) LyricsFetch.Instrumental else LyricsFetch.NotFound
            }
            val plain = plainLines.joinToString("\n")
            val synced = if (syncedLines.isNotEmpty()) syncedLines.joinToString("\n") else null
            return LyricsFetch.Found(plain, synced)
        }

        internal fun unescapeHtml(s: String): String = s
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&#039;", "'")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("&#10;", "\n")
            .replace("&#13;", "")

        private fun stripJsonp(body: String): String {
            val t = body.trim()
            if (t.startsWith("{")) return t
            val start = t.indexOf('(')
            val end = t.lastIndexOf(')')
            return if (start in 1 until end) t.substring(start + 1, end).trim() else t
        }
    }
}
