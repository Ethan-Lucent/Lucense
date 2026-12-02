package com.exo.musicplayer.data.download

import com.exo.musicplayer.data.playlist.PlaylistLinks
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AppleMusicDownloadTest {

    @Test
    fun `recognizes all Apple Music host variants and extracts numeric IDs`() {
        assertTrue(LinkResolver.isAppleMusic("https://music.apple.com/us/song/blinding-lights/1499378607"))
        assertTrue(LinkResolver.isAppleMusic("https://geo.music.apple.com/gb/album/after-hours/1499378108?i=1499378607"))
        assertTrue(LinkResolver.isAppleMusic("https://beta.music.apple.com/us/playlist/todays-hits/pl.f4d106fed2bd41149aaacabb233eb5eb"))
        assertTrue(LinkResolver.isAppleMusic("https://itunes.apple.com/us/album/id1499378108"))
        assertFalse(LinkResolver.isAppleMusic("https://open.spotify.com/track/123"))

        assertEquals(PlaylistLinks.Service.APPLE_MUSIC, PlaylistLinks.serviceOf("https://geo.music.apple.com/us/album/foo/123"))
        assertEquals("1499378108", PlaylistLinks.extractAppleNumericId(listOf("us", "album", "after-hours", "1499378108")))
        assertEquals("1499378108", PlaylistLinks.extractAppleNumericId(listOf("us", "album", "id1499378108")))
    }

    @Test
    fun `parseApplePlaylistHtml reads serialized-server-data object with artwork and externalId`() {
        val html = """
            <html><head>
            <meta property="og:title" content="Night Drive" />
            <script type="application/json" id="serialized-server-data">
            {"data":[{"sections":[{"items":[
              {
                "title": "Blinding Lights",
                "artistName": "The Weeknd",
                "duration": 200040,
                "artwork": {"dictionary": {"url": "https://is1-ssl.mzstatic.com/image/thumb/Music/{w}x{h}bb.{f}"}},
                "contentDescriptor": {"kind": "song", "identifiers": {"storeAdamID": "1499378607"}}
              },
              {
                "title": "Blinding Lights",
                "artistName": "The Weeknd",
                "duration": 200040,
                "contentDescriptor": {"kind": "song", "identifiers": {"storeAdamID": "1499378607"}}
              },
              {
                "type": "songs",
                "id": "999000111",
                "attributes": {
                  "name": "Midnight City",
                  "artistName": "M83",
                  "durationInMillis": 243960,
                  "artwork": {"url": "https://is1-ssl.mzstatic.com/image/thumb/M83/{w}x{h}bb.{f}"}
                }
              }
            ]}]}]}
            </script>
            </head><body></body></html>
        """.trimIndent()

        val outcome = PlaylistLinks.parseApplePlaylistHtml(html)
        val read = assertIs<PlaylistLinks.Outcome.Read>(outcome)
        assertEquals("Night Drive", read.playlist.name)
        assertEquals(2, read.playlist.entries.size)

        val first = read.playlist.entries[0]
        assertEquals("The Weeknd", first.artist)
        assertEquals("Blinding Lights", first.title)
        assertEquals(200040L, first.durationMs)
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/Music/500x500bb.jpg", first.coverUrl)
        assertEquals("apple:1499378607", first.externalId)

        val second = read.playlist.entries[1]
        assertEquals("M83", second.artist)
        assertEquals("Midnight City", second.title)
        assertEquals(243960L, second.durationMs)
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/M83/500x500bb.jpg", second.coverUrl)
        assertEquals("apple:999000111", second.externalId)
    }

    @Test
    fun `parseApplePlaylistHtml falls back to JSON-LD MusicPlaylist when serialized-server-data is missing`() {
        val html = """
            <html><head>
            <script type="application/ld+json">
            {
              "@type": "MusicPlaylist",
              "name": "Today\u2019s Hits",
              "track": [
                {
                  "@type": "MusicRecording",
                  "name": "Been By Now",
                  "byArtist": {"@type": "MusicGroup", "name": "Morgan Wallen"},
                  "url": "https://music.apple.com/us/song/been-by-now/6792676860",
                  "duration": "PT3M33S"
                }
              ]
            }
            </script>
            </head><body></body></html>
        """.trimIndent()

        val outcome = PlaylistLinks.parseApplePlaylistHtml(html)
        val read = assertIs<PlaylistLinks.Outcome.Read>(outcome)
        assertEquals(1, read.playlist.entries.size)
        val song = read.playlist.entries[0]
        assertEquals("Morgan Wallen", song.artist)
        assertEquals("Been By Now", song.title)
        assertEquals(213_000L, song.durationMs)
        assertEquals("apple:6792676860", song.externalId)
    }

    @Test
    fun `live Apple Music song, album-with-i, album, and playlist links resolve cleanly`() {
        // Real live check against Apple's public iTunes Lookup & Apple Music web page.
        val song = PlaylistLinks.readBlocking("https://music.apple.com/us/song/blinding-lights/1499378607")
        org.junit.jupiter.api.Assumptions.assumeTrue(
            song is PlaylistLinks.Outcome.Read,
            "Skipping live Apple Music check when network is unavailable: $song"
        )
        val songRead = song as PlaylistLinks.Outcome.Read
        assertEquals(1, songRead.playlist.entries.size)
        assertTrue(songRead.playlist.entries[0].title.contains("Blinding Lights", ignoreCase = true))

        val albumSong = PlaylistLinks.readBlocking("https://music.apple.com/us/album/after-hours/1499378108?i=1499378607")
        val albumSongRead = assertIs<PlaylistLinks.Outcome.Read>(albumSong)
        assertEquals(1, albumSongRead.playlist.entries.size, "?i= track link must resolve to the single requested track, not the full album")
        assertTrue(albumSongRead.playlist.entries[0].title.contains("Blinding Lights", ignoreCase = true))

        val resolved = LinkResolver.resolve("https://music.apple.com/us/album/after-hours/1499378108?i=1499378607")
        val search = assertIs<ResolvedLink.Search>(resolved)
        assertTrue(search.query.contains("Blinding Lights", ignoreCase = true))
        assertTrue(!search.coverUrl.isNullOrBlank())

        val playlist = PlaylistLinks.readBlocking("https://music.apple.com/us/playlist/todays-hits/pl.f4d106fed2bd41149aaacabb233eb5eb")
        val playlistRead = assertIs<PlaylistLinks.Outcome.Read>(playlist)
        assertTrue(playlistRead.playlist.entries.size >= 10, "Expected >=10 songs from Today's Hits, got ${playlistRead.playlist.entries.size}")
        assertTrue(playlistRead.playlist.entries.any { !it.coverUrl.isNullOrBlank() }, "Expected Apple Music artwork URLs")
    }
}
