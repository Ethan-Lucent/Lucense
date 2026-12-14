package com.exo.musicplayer.data.download

import com.sun.net.httpserver.HttpServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SoundCloudDirectDownloaderTest {

    @Test
    fun `parseTrack extracts artist, title, album, year, high-res art, auth and transcodings`() {
        val json = JSONObject().apply {
            put("kind", "track")
            put("title", "Burial - Archangel")
            put("genre", "Electronic")
            put("release_date", "2007-11-05T00:00:00Z")
            put("artwork_url", "https://i1.sndcdn.com/artworks-abc-large.jpg")
            put("duration", 238000L)
            put("permalink_url", "https://soundcloud.com/hyperdub/burial-archangel")
            put("policy", "ALLOW")
            put("track_authorization", "tok_12345")
            put("user", JSONObject().put("username", "Hyperdub"))
            put("publisher_metadata", JSONObject().put("album_title", "Untrue"))
            put(
                "media",
                JSONObject().put(
                    "transcodings",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("url", "https://api-v2.soundcloud.com/media/1/stream/hls")
                                .put("preset", "opus_0_0")
                                .put("snipped", false)
                                .put("format", JSONObject().put("protocol", "hls").put("mime_type", "audio/ogg; codecs=\"opus\""))
                        )
                        .put(
                            JSONObject()
                                .put("url", "https://api-v2.soundcloud.com/media/1/stream/progressive")
                                .put("preset", "mp3_1_0")
                                .put("snipped", false)
                                .put("format", JSONObject().put("protocol", "progressive").put("mime_type", "audio/mpeg"))
                        )
                )
            )
        }

        val info = SoundCloudDirectDownloader.parseTrack(json, "https://soundcloud.com/fallback")
        assertNotNull(info)
        assertEquals("Burial", info.artist)
        assertEquals("Archangel", info.title)
        assertEquals("Untrue", info.album)
        assertEquals("Electronic", info.genre)
        assertEquals(2007, info.year)
        assertEquals("https://i1.sndcdn.com/artworks-abc-t500x500.jpg", info.artworkUrl)
        assertEquals(238000L, info.durationMs)
        assertEquals("tok_12345", info.trackAuthorization)
        assertFalse(info.isPreviewOnly)
        assertEquals(2, info.transcodings.size)

        val picked = SoundCloudDirectDownloader.pickBestTranscoding(info.transcodings)
        assertNotNull(picked)
        assertEquals("progressive", picked.protocol)
        assertEquals("audio/mpeg", picked.mimeType)
    }

    @Test
    fun `pickBestTranscoding prefers progressive mp3, then hls mp3, and skips non-mp3 hls`() {
        val hlsOpus = SoundCloudDirectDownloader.Transcoding("u1", "hls", "audio/ogg; codecs=\"opus\"", "opus_0_0", false)
        val hlsMp3 = SoundCloudDirectDownloader.Transcoding("u2", "hls", "audio/mpeg", "mp3_1_0", false)
        val progMp3 = SoundCloudDirectDownloader.Transcoding("u3", "progressive", "audio/mpeg", "mp3_1_0", false)
        val snippedProg = SoundCloudDirectDownloader.Transcoding("u4", "progressive", "audio/mpeg", "mp3_1_0", true)

        assertEquals(progMp3, SoundCloudDirectDownloader.pickBestTranscoding(listOf(hlsOpus, hlsMp3, progMp3)))
        assertEquals(hlsMp3, SoundCloudDirectDownloader.pickBestTranscoding(listOf(hlsOpus, hlsMp3)))
        assertEquals(hlsMp3, SoundCloudDirectDownloader.pickBestTranscoding(listOf(snippedProg, hlsMp3)))
        assertNull(SoundCloudDirectDownloader.pickBestTranscoding(listOf(hlsOpus)))
    }

    @Test
    fun `parseM3u8Segments resolves relative and absolute URLs cleanly`() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXTINF:10.0,
            seg0.mp3
            #EXTINF:10.0,
            https://cdn.example.com/seg1.mp3?sig=abc
            #EXT-X-ENDLIST
        """.trimIndent()

        val segs = SoundCloudDirectDownloader.parseM3u8Segments(
            m3u8,
            "https://cf-hls-media.sndcdn.com/playlist/track1/index.m3u8"
        )
        assertEquals(
            listOf(
                "https://cf-hls-media.sndcdn.com/playlist/track1/seg0.mp3",
                "https://cdn.example.com/seg1.mp3?sig=abc"
            ),
            segs
        )
    }

    @Test
    fun `normalizeUrl converts mobile SoundCloud URLs and strips tracking params while preserving secret_token`() {
        assertEquals(
            "https://soundcloud.com/artist/track",
            SoundCloudDirectDownloader.normalizeUrl("https://m.soundcloud.com/artist/track?si=abc&ref=clipboard&p=a&c=0&utm_source=other")
        )
        assertEquals(
            "https://soundcloud.com/artist/private-track?secret_token=s-XyZ123",
            SoundCloudDirectDownloader.normalizeUrl("https://m.soundcloud.com/artist/private-track?secret_token=s-XyZ123&si=abc")
        )
    }

    @Test
    fun `splitArtistAndTitle respects publisher artist and falls back to uploader`() {
        assertEquals("Daft Punk" to "Voyager", SoundCloudDirectDownloader.splitArtistAndTitle("Daft Punk - Voyager", null, "Uploader"))
        assertEquals("Official" to "Voyager", SoundCloudDirectDownloader.splitArtistAndTitle("Daft Punk - Voyager", "Official", "Uploader"))
        assertEquals("Uploader" to "Untitled Demo", SoundCloudDirectDownloader.splitArtistAndTitle("Untitled Demo", null, "Uploader"))
    }

    @Test
    fun `downloadProgressive and downloadHlsAudio stream exact bytes over HTTP and reject encrypted HLS`() {
        val seg1 = ByteArray(2048) { (it % 251).toByte() }
        val seg2 = ByteArray(2048) { ((it + 37) % 251).toByte() }
        val full = seg1 + seg2

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/prog.mp3") { ex ->
            ex.sendResponseHeaders(200, full.size.toLong())
            ex.responseBody.use { it.write(full) }
        }
        server.createContext("/hls/index.m3u8") { ex ->
            val body = "#EXTM3U\n#EXTINF:5.0,\nseg1.mp3\n#EXTINF:5.0,\nseg2.mp3\n#EXT-X-ENDLIST\n".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/hls/seg1.mp3") { ex ->
            ex.sendResponseHeaders(200, seg1.size.toLong())
            ex.responseBody.use { it.write(seg1) }
        }
        server.createContext("/hls/seg2.mp3") { ex ->
            ex.sendResponseHeaders(200, seg2.size.toLong())
            ex.responseBody.use { it.write(seg2) }
        }
        server.createContext("/hls/encrypted.m3u8") { ex ->
            val body = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\nseg1.mp3\n".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        val dir = Files.createTempDirectory("sc-direct-test").toFile()
        try {
            val port = server.address.port
            val progOut = File(dir, "prog.mp3")
            assertTrue(SoundCloudDirectDownloader.downloadProgressive("http://127.0.0.1:$port/prog.mp3", progOut, null) { _, _, _ -> })
            assertTrue(full.contentEquals(progOut.readBytes()), "Progressive download bytes must match exactly")

            val hlsOut = File(dir, "hls.mp3")
            val progressHits = ArrayList<Float>()
            assertTrue(
                SoundCloudDirectDownloader.downloadHlsAudio("http://127.0.0.1:$port/hls/index.m3u8", hlsOut, null) { p, _, _ ->
                    progressHits += p
                }
            )
            assertTrue(full.contentEquals(hlsOut.readBytes()), "HLS concatenated bytes must match exact segments")
            assertEquals(2, progressHits.size)

            val encOut = File(dir, "enc.mp3")
            assertFalse(
                SoundCloudDirectDownloader.downloadHlsAudio("http://127.0.0.1:$port/hls/encrypted.m3u8", encOut, null) { _, _, _ -> }
            )
        } finally {
            server.stop(0)
            dir.deleteRecursively()
        }
    }

    @Test
    fun soundCloudSearchCleanupAndMatchingPicksBestFullTrack() {
        assertEquals(
            "4ortake x Atheniaa I'll do it! - Slowed",
            SoundCloudDirectDownloader.cleanSearchQuery("4ortake x Atheniaa I'll do it! - Slowed (Official Visualizer)")
        )

        val responseJson = """
            {
              "collection": [
                {
                  "title": "I'll do it! (Regular Speed)",
                  "policy": "ALLOW",
                  "duration": 160000,
                  "permalink_url": "https://soundcloud.com/someone/regular",
                  "user": { "username": "4ortake" },
                  "media": { "transcodings": [ { "url": "https://cdn/1", "snipped": false } ] }
                },
                {
                  "title": "ill do it! (slowed) w/4ortake",
                  "policy": "SNIP",
                  "duration": 179000,
                  "permalink_url": "https://soundcloud.com/snipped/track",
                  "user": { "username": "Atheniaa" },
                  "media": { "transcodings": [ { "url": "https://cdn/2", "snipped": false } ] }
                },
                {
                  "title": "ill do it! (slowed) w/4ortake",
                  "policy": "MONETIZE",
                  "duration": 179181,
                  "permalink_url": "https://soundcloud.com/kingatheniaa/ill-do-it-slowed-w-4ortake",
                  "user": { "username": "Atheniaa" },
                  "media": { "transcodings": [ { "url": "https://cdn/3", "snipped": false, "format": { "protocol": "hls", "mime_type": "audio/mp4; codecs=\"mp4a.40.2\"" } } ] }
                },
                {
                  "title": "Unrelated Beat",
                  "policy": "ALLOW",
                  "duration": 180000,
                  "permalink_url": "https://soundcloud.com/other/beat",
                  "user": { "username": "Random" },
                  "media": { "transcodings": [ { "url": "https://cdn/4", "snipped": false } ] }
                }
              ]
            }
        """.trimIndent()

        assertEquals(
            "https://soundcloud.com/kingatheniaa/ill-do-it-slowed-w-4ortake",
            SoundCloudDirectDownloader.pickBestSearchMatch(
                responseJson,
                "4ortake x Atheniaa I'll do it! - Slowed (Official Visualizer)",
                durationMs = 178_000L
            )
        )
    }
}
