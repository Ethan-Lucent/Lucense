package com.exo.musicplayer.data.lyrics

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricsProvidersExtraTest {

    // ---- KuGou --------------------------------------------------------------

    @Test
    fun `KuGou ranks candidates by duration and title-artist match`() {
        val candidates = JSONArray(
            """
            [
              {"id":"wrong-dur","accesskey":"k1","song":"Blinding Lights","singer":"The Weeknd","duration":140000,"score":60},
              {"id":"unrelated","accesskey":"k2","song":"Random Cover","singer":"Someone Else","duration":200100,"score":60},
              {"id":"best","accesskey":"k3","song":"Blinding Lights","singer":"The Weeknd","duration":200500,"score":50}
            ]
            """.trimIndent()
        )
        val picked = KuGouLyricsProvider.pickBestCandidate(candidates, "Blinding Lights", "The Weeknd", 200_000L)
        assertNotNull(picked)
        assertEquals("best", picked.id)
        assertEquals("k3", picked.accessKey)
    }

    @Test
    fun `KuGou rejects completely unrelated candidates when title and duration both miss`() {
        val candidates = JSONArray(
            """
            [
              {"id":"junk","accesskey":"k1","song":"Totally Different Song","singer":"Other","duration":90000,"score":60}
            ]
            """.trimIndent()
        )
        val picked = KuGouLyricsProvider.pickBestCandidate(candidates, "Nightcall", "Kavinsky", 258_000L)
        assertNull(picked)
    }

    @Test
    fun `KuGou decodes Base64 LRC, strips metadata tags, and derives clean plain text`() {
        val lrc = "\uFEFF[id:\$00000000]\r\n[ti:Test Song]\r\n[ar:Test Artist]\r\n[offset:0]\r\n" +
            "[00:01.20]First line here\r\n[00:05.50]\r\n[00:08.00]Second line 中文\r\n"
        val encoded = Base64.getEncoder().encodeToString(lrc.toByteArray(Charsets.UTF_8))

        val decoded = KuGouLyricsProvider.decodeBase64Utf8(encoded)
        assertNotNull(decoded)

        val parsed = KuGouLyricsProvider.parseLrc(decoded)
        assertTrue(parsed is LyricsFetch.Found)
        assertEquals("First line here\nSecond line 中文", parsed.plain)
        assertEquals("[00:01.20]First line here\n[00:08.00]Second line 中文", parsed.synced)
    }

    @Test
    fun `KuGou detects instrumental markers cleanly`() {
        val lrc = "[ti:Intro]\n[00:00.00]纯音乐，请欣赏\n"
        assertEquals(LyricsFetch.Instrumental, KuGouLyricsProvider.parseLrc(lrc))
    }

    @Test
    fun `KuGou fetch searches candidates and downloads Base64 LRC end-to-end`() = runBlocking {
        val rawLrc = "[ti:Starboy]\n[00:10.00]I'm tryna put you in the worst mood\n[00:14.00]P1 cleaner than your church shoes\n"
        val encodedLrc = Base64.getEncoder().encodeToString(rawLrc.toByteArray(Charsets.UTF_8))
        val requestedUrls = mutableListOf<String>()

        val provider = KuGouLyricsProvider { url, _ ->
            requestedUrls += url
            when {
                url.startsWith("https://lyrics.kugou.com/search") ->
                    """{"status":200,"candidates":[{"id":"42","accesskey":"abc123","song":"Starboy","singer":"The Weeknd","duration":230000,"score":60}]}"""
                url.startsWith("https://lyrics.kugou.com/download") ->
                    """{"status":200,"content":"$encodedLrc","fmt":"lrc"}"""
                else -> null
            }
        }

        val result = provider.fetch("Starboy", "The Weeknd", "Starboy", 230_000L)
        assertTrue(result is LyricsFetch.Found)
        assertEquals("I'm tryna put you in the worst mood\nP1 cleaner than your church shoes", result.plain)
        assertEquals("[00:10.00]I'm tryna put you in the worst mood\n[00:14.00]P1 cleaner than your church shoes", result.synced)
        assertEquals(2, requestedUrls.size)
        assertTrue(requestedUrls[0].contains("duration=230000"))
        assertTrue(requestedUrls[1].contains("id=42") && requestedUrls[1].contains("accesskey=abc123"))
    }

    @Test
    fun `KuGou prefers original over remix or live variants when unrequested`() {
        val candidates = JSONArray(
            """
            [
              {"id":"remix","accesskey":"k1","song":"Blinding Lights (DJ Remix)","singer":"The Weeknd","duration":200000,"score":60},
              {"id":"orig","accesskey":"k2","song":"Blinding Lights","singer":"The Weeknd","duration":200000,"score":55}
            ]
            """.trimIndent()
        )
        val picked = KuGouLyricsProvider.pickBestCandidate(candidates, "Blinding Lights", "The Weeknd", 200_000L)
        assertNotNull(picked)
        assertEquals("orig", picked.id)
    }

    @Test
    fun `Pacer has KuGou defaults and Musixmatch is removed`() {
        assertEquals(3, ProviderPacer.DEFAULT_CONCURRENCY["KuGou"])
        assertEquals(250L, ProviderPacer.DEFAULT_SPACING_MS["KuGou"])
        assertNull(ProviderPacer.DEFAULT_CONCURRENCY["Musixmatch"])
    }

    @Test
    fun `LyricsProviderChain excludeProviders skips tried sources and returns NotFound when exhausted`() = runBlocking {
        val first = object : LyricsProvider {
            override val label = "LRCLIB"
            override suspend fun fetch(title: String, artist: String?, album: String?, durationMs: Long) =
                LyricsFetch.Found("From LRCLIB", null)
        }
        val second = object : LyricsProvider {
            override val label = "KuGou"
            override suspend fun fetch(title: String, artist: String?, album: String?, durationMs: Long) =
                LyricsFetch.Found("From KuGou", "[00:01.00]From KuGou")
        }
        val chain = LyricsProviderChain(listOf(first, second), breaker = null, pacer = null)

        val (res1, src1) = chain.fetch("Song", "Artist", null, 180_000L)
        assertEquals("LRCLIB", src1)
        assertEquals(LyricsFetch.Found("From LRCLIB", null), res1)

        // Skipping LRCLIB returns KuGou's synced match cleanly.
        val (res2, src2) = chain.fetch("Song", "Artist", null, 180_000L, excludeProviders = setOf("LRCLIB"))
        assertEquals("KuGou", src2)
        assertEquals(LyricsFetch.Found("From KuGou", "[00:01.00]From KuGou"), res2)

        // Excluding every enabled provider returns NotFound (not an "all turned off" Error).
        val (res3, src3) = chain.fetch("Song", "Artist", null, 180_000L, excludeProviders = setOf("LRCLIB", "KuGou"))
        assertEquals(LyricsFetch.NotFound, res3)
        assertNull(src3)

        // Contrast: when settings actually turn off all providers, an offline Error is still returned.
        val disabledChain = LyricsProviderChain(listOf(first, second), isOn = { false }, breaker = null, pacer = null)
        val (res4, _) = disabledChain.fetch("Song", "Artist", null, 180_000L)
        assertTrue(res4 is LyricsFetch.Error && res4.offline)
    }
}
