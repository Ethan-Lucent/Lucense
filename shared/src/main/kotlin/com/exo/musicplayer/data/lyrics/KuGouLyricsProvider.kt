package com.exo.musicplayer.data.lyrics

import com.exo.musicplayer.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs

/**
 * KuGou lyrics provider: fast, free, no API key required, with deep coverage of
 * synced LRC across Western, CJK, and indie catalogues.
 *
 * Uses KuGou's public candidate search endpoint to find the closest duration/title
 * match, then downloads and Base64-decodes the UTF-8 LRC payload.
 */
class KuGouLyricsProvider(
    private val fetcher: (url: String, headers: Map<String, String>) -> String? = { url, headers ->
        Http.get(url, headers)
    }
) : LyricsProvider {

    override val label = "KuGou"

    override suspend fun fetch(
        title: String,
        artist: String?,
        album: String?,
        durationMs: Long
    ): LyricsFetch = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext LyricsFetch.NotFound

        val query = listOfNotNull(artist?.takeIf { it.isNotBlank() }, title).joinToString(" ")
        val searchUrl = buildString {
            append("https://lyrics.kugou.com/search?ver=1&man=yes&client=pc")
            append("&keyword=").append(URLEncoder.encode(query, "UTF-8"))
            if (durationMs > 0L) append("&duration=").append(durationMs)
        }
        val searchBody = fetcher(searchUrl, HEADERS) ?: return@withContext LyricsFetch.NotFound
        val candidates = runCatching { JSONObject(searchBody).optJSONArray("candidates") }.getOrNull()
            ?: return@withContext LyricsFetch.NotFound
        if (candidates.length() == 0) return@withContext LyricsFetch.NotFound

        val best = pickBestCandidate(candidates, title, artist, durationMs)
            ?: return@withContext LyricsFetch.NotFound

        val downloadUrl = "https://lyrics.kugou.com/download?ver=1&client=pc" +
            "&id=${URLEncoder.encode(best.id, "UTF-8")}" +
            "&accesskey=${URLEncoder.encode(best.accessKey, "UTF-8")}" +
            "&fmt=lrc&charset=utf8"
        val downloadBody = fetcher(downloadUrl, HEADERS) ?: return@withContext LyricsFetch.NotFound
        val encoded = runCatching { JSONObject(downloadBody).optString("content") }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: return@withContext LyricsFetch.NotFound

        val decoded = decodeBase64Utf8(encoded) ?: return@withContext LyricsFetch.NotFound
        parseLrc(decoded)
    }

    internal data class Candidate(
        val id: String,
        val accessKey: String,
        val song: String,
        val singer: String,
        val durationMs: Long,
        val score: Int
    )

    internal companion object {
        private val HEADERS = mapOf("Referer" to "https://kugou.com/")
        private val TIMESTAMP_REGEX = Regex("""\[\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?]""")
        private val META_TAG_REGEX = Regex("""^\[[a-zA-Z#]+:.*]$""")
        private val TOKEN_SPLIT = Regex("""[^\p{L}\p{N}]+""")

        /** KuGou's standard instrumental marker line. */
        private val INSTRUMENTAL_MARKERS = setOf(
            "纯音乐，请欣赏",
            "纯音乐,请欣赏",
            "此歌曲为没有填词的纯音乐，请您欣赏",
            "instrumental"
        )

        /** Picks the best matching candidate by duration closeness, title/artist match, and KuGou score. */
        internal fun pickBestCandidate(
            array: JSONArray,
            title: String,
            artist: String?,
            durationMs: Long
        ): Candidate? {
            val wantedTitle = normalize(title)
            val wantedTitleTokens = tokensOf(wantedTitle)
            val wantedArtist = artist?.takeIf { it.isNotBlank() }?.let(::normalize)

            var best: Candidate? = null
            var bestRank = Int.MIN_VALUE

            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val key = obj.optString("accesskey").trim()
                if (id.isEmpty() || key.isEmpty()) continue

                val song = obj.optString("song").trim()
                val singer = obj.optString("singer").trim()
                val candDuration = obj.optLong("duration", 0L)
                val apiScore = obj.optInt("score", 0)

                val candTitle = normalize(song)
                val candArtist = normalize(singer)

                // Guard against KuGou returning completely unrelated fuzzy results.
                val titleMatch = matchesText(wantedTitle, wantedTitleTokens, candTitle)
                val durationClose = durationMs > 0L && candDuration > 0L && abs(candDuration - durationMs) <= 15_000L
                if (candTitle.isNotEmpty() && !titleMatch && !durationClose) continue

                var rank = 0
                if (durationMs > 0L && candDuration > 0L) {
                    val delta = abs(candDuration - durationMs)
                    rank += when {
                        delta <= 2_000L -> 100
                        delta <= 5_000L -> 65
                        delta <= 15_000L -> 25
                        delta <= 30_000L -> 0
                        else -> -45
                    }
                }
                if (candTitle.isNotEmpty()) {
                    rank += when {
                        candTitle == wantedTitle -> 60
                        candTitle.contains(wantedTitle) || wantedTitle.contains(candTitle) -> 35
                        titleMatch -> 20
                        else -> -35
                    }
                }
                if (wantedArtist != null && candArtist.isNotEmpty()) {
                    rank += when {
                        candArtist == wantedArtist -> 40
                        candArtist.contains(wantedArtist) || wantedArtist.contains(candArtist) -> 25
                        tokensOf(wantedArtist).any { it.length >= 2 && it in tokensOf(candArtist) } -> 15
                        else -> -15
                    }
                }
                // Penalize remix/live/DJ/karaoke variants when the requested title did not ask for them.
                if (candTitle.isNotEmpty() && hasVariantTag(candTitle) && !hasVariantTag(wantedTitle)) {
                    rank -= 25
                }
                rank += apiScore.coerceIn(0, 60) / 3

                if (rank > bestRank) {
                    bestRank = rank
                    best = Candidate(id, key, song, singer, candDuration, apiScore)
                }
            }
            return best
        }

        /**
         * Parses decoded KuGou LRC text into synced LRC (with metadata/header tags stripped)
         * and derived plain text, or [LyricsFetch.Instrumental] / [LyricsFetch.NotFound].
         */
        internal fun parseLrc(raw: String): LyricsFetch {
            val cleaned = raw
                .removePrefix("\uFEFF")
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .trim()
            if (cleaned.isEmpty()) return LyricsFetch.NotFound

            val syncedLines = mutableListOf<String>()
            val plainLines = mutableListOf<String>()
            var hasTimestampedText = false

            for (rawLine in cleaned.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                if (META_TAG_REGEX.matches(line)) continue

                val hasStamp = TIMESTAMP_REGEX.containsMatchIn(line)
                val text = line.replace(TIMESTAMP_REGEX, "").trim()
                if (hasStamp) {
                    if (text.isNotEmpty()) {
                        hasTimestampedText = true
                        syncedLines += line
                        plainLines += text
                    }
                } else {
                    // Non-timestamped plain line (rare fallback when KuGou serves untimed text).
                    plainLines += line
                }
            }

            if (plainLines.isEmpty()) return LyricsFetch.NotFound

            if (plainLines.size <= 2 && plainLines.all { it.lowercase(Locale.ROOT) in INSTRUMENTAL_MARKERS }) {
                return LyricsFetch.Instrumental
            }

            val plain = plainLines.joinToString("\n").takeIf { it.isNotBlank() }
                ?: return LyricsFetch.NotFound
            val synced = if (hasTimestampedText) syncedLines.joinToString("\n").takeIf { it.isNotBlank() } else null
            return LyricsFetch.Found(plain, synced)
        }

        /**
         * Pure-Kotlin Base64 → UTF-8 decoder (works across JVM and Android API 24+
         * without requiring java.util.Base64 API 26+).
         */
        internal fun decodeBase64Utf8(encoded: String): String? {
            val bytes = decodeBase64(encoded) ?: return null
            return String(bytes, Charsets.UTF_8)
        }

        private fun decodeBase64(input: String): ByteArray? {
            val out = ByteArray((input.length * 3) / 4 + 3)
            var outLen = 0
            var acc = 0
            var bits = 0
            for (ch in input) {
                val value = when (ch) {
                    in 'A'..'Z' -> ch.code - 'A'.code
                    in 'a'..'z' -> ch.code - 'a'.code + 26
                    in '0'..'9' -> ch.code - '0'.code + 52
                    '+' -> 62
                    '/' -> 63
                    '=' -> break
                    ' ', '\n', '\r', '\t' -> continue
                    else -> return null
                }
                acc = (acc shl 6) or value
                bits += 6
                if (bits >= 8) {
                    bits -= 8
                    out[outLen++] = ((acc ushr bits) and 0xFF).toByte()
                    acc = acc and ((1 shl bits) - 1)
                }
            }
            return out.copyOf(outLen)
        }

        private val VARIANT_HINT = Regex("""\b(remix|live|dj|karaoke|instrumental)\b|伴奏""", RegexOption.IGNORE_CASE)

        private fun hasVariantTag(text: String): Boolean = VARIANT_HINT.containsMatchIn(text)

        private fun normalize(text: String): String =
            text.lowercase(Locale.ROOT).trim()

        private fun tokensOf(text: String): Set<String> =
            text.split(TOKEN_SPLIT).filter { it.isNotEmpty() }.toSet()

        private fun matchesText(wanted: String, wantedTokens: Set<String>, candidate: String): Boolean {
            if (wanted.isEmpty() || candidate.isEmpty()) return false
            if (candidate == wanted || candidate.contains(wanted) || wanted.contains(candidate)) return true
            val candTokens = tokensOf(candidate)
            if (wantedTokens.isEmpty() || candTokens.isEmpty()) return false
            val overlap = wantedTokens.count { it in candTokens }
            return overlap * 2 >= wantedTokens.size
        }
    }
}
