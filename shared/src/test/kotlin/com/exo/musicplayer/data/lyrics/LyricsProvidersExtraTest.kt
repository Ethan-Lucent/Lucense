package com.exo.musicplayer.data.lyrics

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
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

    // ---- Musixmatch ---------------------------------------------------------

    @Test
    fun `Musixmatch parses synced LRC and plain lyrics stripping commercial footer`() {
        val json = """
            {
              "message": {
                "header": {"status_code": 200},
                "body": {
                  "macro_calls": {
                    "matcher.track.get": {"message": {"header": {"status_code": 200}, "body": {"track": {"instrumental": 0}}}},
                    "track.subtitles.get": {
                      "message": {
                        "header": {"status_code": 200},
                        "body": {
                          "subtitle_list": [
                            {"subtitle": {"subtitle_body": "[00:12.34]Hello world\n[00:16.00]Second line", "instrumental": 0}}
                          ]
                        }
                      }
                    },
                    "track.lyrics.get": {
                      "message": {
                        "header": {"status_code": 200},
                        "body": {
                          "lyrics": {
                            "instrumental": 0,
                            "restricted": 0,
                            "lyrics_body": "Hello world\nSecond line\n\n******* This Lyrics is NOT for Commercial use *******\n(14096234)"
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val parsed = MusixmatchLyricsProvider.parseMacroResponse(json)
        assertTrue(parsed is MusixmatchLyricsProvider.MacroResult.Answer)
        val found = parsed.fetch as LyricsFetch.Found
        assertEquals("Hello world\nSecond line", found.plain)
        assertEquals("[00:12.34]Hello world\n[00:16.00]Second line", found.synced)
    }

    @Test
    fun `Musixmatch parses plain-only lyrics and instrumental tracks`() {
        val plainOnly = """
            {
              "message": {
                "header": {"status_code": 200},
                "body": {
                  "macro_calls": {
                    "matcher.track.get": {"message": {"header": {"status_code": 200}, "body": {"track": {"instrumental": 0}}}},
                    "track.subtitles.get": {"message": {"header": {"status_code": 404}, "body": {}}},
                    "track.lyrics.get": {
                      "message": {
                        "header": {"status_code": 200},
                        "body": {"lyrics": {"instrumental": 0, "restricted": 0, "lyrics_body": "Plain line one\nPlain line two"}}
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent()
        val plainResult = MusixmatchLyricsProvider.parseMacroResponse(plainOnly) as MusixmatchLyricsProvider.MacroResult.Answer
        assertEquals(LyricsFetch.Found("Plain line one\nPlain line two", null), plainResult.fetch)

        val instrumentalJson = """
            {
              "message": {
                "header": {"status_code": 200},
                "body": {
                  "macro_calls": {
                    "matcher.track.get": {"message": {"header": {"status_code": 200}, "body": {"track": {"instrumental": 1}}}},
                    "track.subtitles.get": {"message": {"header": {"status_code": 404}, "body": {}}},
                    "track.lyrics.get": {"message": {"header": {"status_code": 200}, "body": {"lyrics": {"instrumental": 1, "lyrics_body": ""}}}}
                  }
                }
              }
            }
        """.trimIndent()
        val instResult = MusixmatchLyricsProvider.parseMacroResponse(instrumentalJson) as MusixmatchLyricsProvider.MacroResult.Answer
        assertEquals(LyricsFetch.Instrumental, instResult.fetch)
    }

    @Test
    fun `Musixmatch caches token, refreshes on 401 expiry, and backs off cleanly on captcha without erroring`() = runBlocking {
        var now = 1_000L
        var tokenCalls = 0
        var macroCalls = 0

        val provider = MusixmatchLyricsProvider(
            fetcher = { url, _ ->
                if (url.contains("token.get")) {
                    tokenCalls++
                    """{"message":{"header":{"status_code":200},"body":{"user_token":"tok_$tokenCalls"}}}"""
                } else {
                    macroCalls++
                    when (macroCalls) {
                        1 -> """{"message":{"header":{"status_code":200},"body":{"macro_calls":{"track.lyrics.get":{"message":{"header":{"status_code":200},"body":{"lyrics":{"lyrics_body":"First"}}}}}}}}"""
                        // Second lookup hits expired 401 -> refreshes token once and succeeds on call 3
                        2 -> """{"message":{"header":{"status_code":401,"hint":"renew"}}}"""
                        3 -> """{"message":{"header":{"status_code":200},"body":{"macro_calls":{"track.lyrics.get":{"message":{"header":{"status_code":200},"body":{"lyrics":{"lyrics_body":"Refreshed"}}}}}}}}"""
                        // Third lookup hits captcha 401 -> enters cooldown and returns NotFound (never Error)
                        else -> """{"message":{"header":{"status_code":401,"hint":"captcha"}}}"""
                    }
                }
            },
            clock = { now }
        )

        assertEquals(LyricsFetch.Found("First", null), provider.fetch("Song 1", "Artist", null, 180_000L))
        assertEquals(1, tokenCalls)

        // Token cached -> triggers 401 -> refreshed to tok_2 -> succeeds
        assertEquals(LyricsFetch.Found("Refreshed", null), provider.fetch("Song 2", "Artist", null, 180_000L))
        assertEquals(2, tokenCalls)
        assertEquals(3, macroCalls)

        // Captcha block -> NotFound (safe for bulk runs) + enters cooldown
        assertEquals(LyricsFetch.NotFound, provider.fetch("Song 3", "Artist", null, 180_000L))
        assertEquals(4, macroCalls)

        // During cooldown -> short-circuits immediately with zero network calls
        assertEquals(LyricsFetch.NotFound, provider.fetch("Song 4", "Artist", null, 180_000L))
        assertEquals(4, macroCalls)

        // After cooldown expires -> resumes querying
        now += MusixmatchLyricsProvider.BLOCK_COOLDOWN_MS + 1
        assertEquals(LyricsFetch.NotFound, provider.fetch("Song 5", "Artist", null, 180_000L))
        assertEquals(5, macroCalls)
    }

    @Test
    fun `Musixmatch treats 402 and 429 JSON blocks as Blocked and Pacer has strict KuGou and Musixmatch defaults`() {
        val blocked402 = """{"message":{"header":{"status_code":402,"hint":"limit"}}}"""
        val blocked429 = """{"message":{"header":{"status_code":429}}}"""
        assertEquals(MusixmatchLyricsProvider.MacroResult.Blocked, MusixmatchLyricsProvider.parseMacroResponse(blocked402))
        assertEquals(MusixmatchLyricsProvider.MacroResult.Blocked, MusixmatchLyricsProvider.parseMacroResponse(blocked429))

        assertEquals(3, ProviderPacer.DEFAULT_CONCURRENCY["KuGou"])
        assertEquals(250L, ProviderPacer.DEFAULT_SPACING_MS["KuGou"])
        assertEquals(1, ProviderPacer.DEFAULT_CONCURRENCY["Musixmatch"])
        assertEquals(1_200L, ProviderPacer.DEFAULT_SPACING_MS["Musixmatch"])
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
    fun `Musixmatch persists AWSELB cookies across 302 redirects and never poisons chain on HTTP 429`() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val return429 = AtomicInteger(0)

        server.createContext("/ws/1.1/token.get") { ex ->
            val cookie = ex.requestHeaders.getFirst("Cookie").orEmpty()
            if ("AWSELB=sticky123" !in cookie) {
                ex.responseHeaders.add("Set-Cookie", "AWSELB=sticky123; Path=/")
                ex.responseHeaders.add("Location", "/ws/1.1/token.get?app_id=web-desktop-app-v1.0")
                ex.sendResponseHeaders(302, -1)
                ex.close()
                return@createContext
            }
            val body = """{"message":{"header":{"status_code":200},"body":{"user_token":"live_tok_1"}}}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/ws/1.1/macro.subtitles.get") { ex ->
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
                        "track.subtitles.get": {
                          "message": {
                            "header": {"status_code": 200},
                            "body": {
                              "subtitle_list": [
                                {"subtitle": {"subtitle_body": "[00:01.00]Redirected cleanly"}}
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
            val mxm = MusixmatchLyricsProvider(baseUrl = "http://127.0.0.1:$port/ws/1.1")
            val found = mxm.fetch("Track", "Artist", null, 180_000L)
            assertEquals(LyricsFetch.Found("Redirected cleanly", "[00:01.00]Redirected cleanly"), found)

            // Now simulate HTTP 429 inside a real LyricsProviderChain where another provider answers NotFound.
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
