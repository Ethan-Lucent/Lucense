package com.exo.musicplayer.data.lyrics

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    // ---- QQ Music -----------------------------------------------------------

    @Test
    fun `QQ Music ranks candidates, decodes HTML entities and Base64 fallback, and sends Referer`() = runBlocking {
        val rawLrc = "[ti:Nightcall]\n[00:05.10]I&apos;m giving you a night call\n[00:09.40]To tell you how I feel\n"
        val encodedLrc = Base64.getEncoder().encodeToString(rawLrc.toByteArray(Charsets.UTF_8))
        var sawReferer = false

        val provider = QQMusicLyricsProvider { url, headers ->
            if (headers["Referer"] == "https://y.qq.com/") sawReferer = true
            when {
                url.contains("client_search_cp") -> """
                    {
                      "code": 0,
                      "data": {
                        "song": {
                          "list": [
                            {"songmid": "remix1", "songname": "Nightcall (DJ Remix)", "singer": [{"name": "Kavinsky"}], "interval": 258},
                            {"songmid": "orig1", "songname": "Nightcall", "singer": [{"name": "Kavinsky"}], "interval": 258}
                          ]
                        }
                      }
                    }
                """.trimIndent()
                url.contains("songmid=orig1") -> """{"retcode":0,"code":0,"lyric":"$encodedLrc"}"""
                else -> null
            }
        }

        val result = provider.fetch("Nightcall", "Kavinsky", null, 258_000L)
        assertTrue(sawReferer, "QQ Music requests must include y.qq.com Referer")
        assertTrue(result is LyricsFetch.Found)
        assertEquals("I'm giving you a night call\nTo tell you how I feel", result.plain)
        assertEquals("[00:05.10]I'm giving you a night call\n[00:09.40]To tell you how I feel", result.synced)
    }

    @Test
    fun `QQ Music detects instrumental markers cleanly`() {
        val raw = "[00:00.00]此歌曲为没有填词的纯音乐，请您欣赏"
        assertEquals(LyricsFetch.Instrumental, QQMusicLyricsProvider.parseLrc(raw))
    }

    // ---- Musixmatch (user-token gated & anti-decoy) -------------------------

    @Test
    fun `Musixmatch skips with zero network calls when no user token is configured`() = runBlocking {
        val calls = AtomicInteger()
        val provider = MusixmatchLyricsProvider(
            tokenProvider = { "" },
            fetchUrl = {
                calls.incrementAndGet()
                MusixmatchLyricsProvider.HttpReply(200, "{}")
            }
        )
        assertEquals(LyricsFetch.NotFound, provider.fetch("Starboy", "The Weeknd", null, 230_000L))
        assertEquals(0, calls.get(), "Musixmatch must never call network without a personal user token")
    }

    @Test
    fun `Musixmatch rejects synthetic 4-second gibberish honeypot and unrelated decoy titles`() {
        // Real Musixmatch gibberish decoy captured in production.
        val gibberish = """
            [10:28.00]Xiw jal nikiqa
            [10:32.00]Poya kovus xijeq
            [10:36.00]Qike jan jaruya
            [10:40.00]Zoh ripo xej
            [10:44.00]Xetiya zufuj gur
            [10:48.00]Qupife cos picu
            [10:52.00]Yiz yuqi bisi
            [10:56.00]Yocej bayoz laguku
            [11:00.00]Pat huyi qavoji
            [11:04.00]Bafako locun zef
        """.trimIndent()
        assertTrue(MusixmatchLyricsProvider.looksLikeDecoySynced(gibberish, durationMs = 210_000L))
        assertTrue(MusixmatchLyricsProvider.looksLikeDecoySynced(gibberish, durationMs = 0L))

        // Genuine song lyrics must NEVER be flagged as decoy.
        val genuine = """
            [00:12.40]I'm tryna put you in the worst mood, ah
            [00:15.80]P1 cleaner than your church shoes, ah
            [00:19.20]Milli point two just to hurt you, ah
            [00:22.70]All red Lamb' just to tease you, ah
            [00:26.10]None of these toys on lease too, ah
            [00:29.50]Made your whole year in a week too, yah
            [00:33.00]Main bitch out of your league too, ah
            [00:36.40]Side bitch out of your league too, ah
            [00:40.00]House so empty, need a centerpiece
        """.trimIndent()
        assertFalse(MusixmatchLyricsProvider.looksLikeDecoySynced(genuine, durationMs = 230_000L))

        // Unrelated decoy track title returned by matcher.track.get must be rejected.
        val nokiaDecoyJson = """
            {
              "message": {
                "header": {"status_code": 200},
                "body": {
                  "macro_calls": {
                    "matcher.track.get": {
                      "message": {
                        "header": {"status_code": 200},
                        "body": {"track": {"track_name": "NOKIA", "instrumental": 0}}
                      }
                    },
                    "track.subtitles.get": {
                      "message": {
                        "header": {"status_code": 200},
                        "body": {"subtitle_list": [{"subtitle": {"subtitle_body": "[00:01.00]Baby girl"}}]}
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent()
        assertEquals(
            MusixmatchLyricsProvider.MacroResult.Decoy,
            MusixmatchLyricsProvider.parseMacroResponse(nokiaDecoyJson, wantTitle = "Bohemian Rhapsody", durationMs = 354_000L)
        )
    }

    @Test
    fun `Musixmatch works with valid user token, persists AWSELB cookies, and cools down cleanly on 429`() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val return429 = AtomicInteger(0)

        server.createContext("/ws/1.1/macro.subtitles.get") { ex ->
            val cookie = ex.requestHeaders.getFirst("Cookie").orEmpty()
            if ("AWSELB=sticky123" !in cookie) {
                ex.responseHeaders.add("Set-Cookie", "AWSELB=sticky123; Path=/")
                ex.responseHeaders.add("Location", "/ws/1.1/macro.subtitles.get?${ex.requestURI.rawQuery}")
                ex.sendResponseHeaders(302, -1)
                ex.close()
                return@createContext
            }
            if (return429.get() > 0) {
                ex.sendResponseHeaders(429, -1)
                ex.close()
                return@createContext
            }
            val body = """
                {
                  "message": {
                    "header": {"status_code": 200},
                    "body": {
                      "macro_calls": {
                        "matcher.track.get": {
                          "message": {
                            "header": {"status_code": 200},
                            "body": {"track": {"track_name": "Starboy", "instrumental": 0}}
                          }
                        },
                        "track.subtitles.get": {
                          "message": {
                            "header": {"status_code": 200},
                            "body": {
                              "subtitle_list": [
                                {"subtitle": {"subtitle_body": "[00:10.00]I'm tryna put you in the worst mood\n[00:14.20]P1 cleaner than your church shoes"}}
                              ]
                            }
                          }
                        }
                      }
                    }
                  }
                }
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val mxm = MusixmatchLyricsProvider(
                tokenProvider = { "my_real_user_token" },
                baseUrl = "http://127.0.0.1:$port/ws/1.1"
            )
            val found = mxm.fetch("Starboy", "The Weeknd", null, 230_000L)
            assertEquals(
                LyricsFetch.Found(
                    "I'm tryna put you in the worst mood\nP1 cleaner than your church shoes",
                    "[00:10.00]I'm tryna put you in the worst mood\n[00:14.20]P1 cleaner than your church shoes"
                ),
                found
            )

            return429.set(1)
            val other = object : LyricsProvider {
                override val label = "LRCLIB"
                override suspend fun fetch(title: String, artist: String?, album: String?, durationMs: Long) =
                    LyricsFetch.NotFound
            }
            val chain = LyricsProviderChain(listOf(other, mxm), breaker = null, pacer = null)
            val (result, source) = chain.fetch("Missing Song", "Artist", null, 180_000L)
            assertEquals(LyricsFetch.NotFound, result, "HTTP 429 from Musixmatch must not poison chain as Error")
            assertNull(source)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `Pacer has KuGou, QQ Music, and Musixmatch defaults`() {
        assertEquals(3, ProviderPacer.DEFAULT_CONCURRENCY["KuGou"])
        assertEquals(250L, ProviderPacer.DEFAULT_SPACING_MS["KuGou"])
        assertEquals(3, ProviderPacer.DEFAULT_CONCURRENCY["QQ Music"])
        assertEquals(350L, ProviderPacer.DEFAULT_SPACING_MS["QQ Music"])
        assertEquals(1, ProviderPacer.DEFAULT_CONCURRENCY["Musixmatch"])
        assertEquals(1_200L, ProviderPacer.DEFAULT_SPACING_MS["Musixmatch"])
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

        val (res2, src2) = chain.fetch("Song", "Artist", null, 180_000L, excludeProviders = setOf("LRCLIB"))
        assertEquals("KuGou", src2)
        assertEquals(LyricsFetch.Found("From KuGou", "[00:01.00]From KuGou"), res2)

        val (res3, src3) = chain.fetch("Song", "Artist", null, 180_000L, excludeProviders = setOf("LRCLIB", "KuGou"))
        assertEquals(LyricsFetch.NotFound, res3)
        assertNull(src3)

        val disabledChain = LyricsProviderChain(listOf(first, second), isOn = { false }, breaker = null, pacer = null)
        val (res4, _) = disabledChain.fetch("Song", "Artist", null, 180_000L)
        assertTrue(res4 is LyricsFetch.Error && res4.offline)
    }
}
