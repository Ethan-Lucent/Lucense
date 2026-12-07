package com.exo.musicplayer.data.download

import com.exo.musicplayer.data.library.DuplicateMatcher
import com.exo.musicplayer.data.playlist.PlaylistEntry
import com.exo.musicplayer.data.playlist.PlaylistLinks
import com.exo.musicplayer.data.search.LinkAction
import com.exo.musicplayer.data.search.PaletteLinkClassifier
import com.exo.musicplayer.data.youtube.YtDlpFlatSearch
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ArtistProfileDownloadTest {

    @Test
    fun `LinkResolver detects artist profiles across all supported platforms`() {
        // Positive artist profiles
        assertTrue(LinkResolver.isArtistProfile("https://open.spotify.com/artist/1Xyo4u8uXC1ZmMpatF05PJ"))
        assertTrue(LinkResolver.isArtistProfile("https://open.spotify.com/intl-tr/artist/1Xyo4u8uXC1ZmMpatF05PJ?si=abc"))
        assertTrue(LinkResolver.isArtistProfile("https://music.apple.com/us/artist/the-weeknd/479756766"))
        assertTrue(LinkResolver.isArtistProfile("https://geo.music.apple.com/gb/artist/daft-punk/5468295"))
        assertTrue(LinkResolver.isArtistProfile("https://soundcloud.com/flume"))
        assertTrue(LinkResolver.isArtistProfile("https://soundcloud.com/flume/tracks"))
        assertTrue(LinkResolver.isArtistProfile("https://soundcloud.com/flume/popular-tracks"))
        assertTrue(LinkResolver.isArtistProfile("https://www.youtube.com/@TheWeeknd"))
        assertTrue(LinkResolver.isArtistProfile("https://www.youtube.com/@TheWeeknd/releases"))
        assertTrue(LinkResolver.isArtistProfile("https://music.youtube.com/channel/UC0WP5P-ufpRfjbNrmOWwLBQ"))
        assertTrue(LinkResolver.isArtistProfile("https://www.youtube.com/c/DaftPunk"))
        assertTrue(LinkResolver.isArtistProfile("https://www.deezer.com/artist/4050205"))
        assertTrue(LinkResolver.isArtistProfile("https://www.deezer.com/us/artist/4050205"))
        assertTrue(LinkResolver.isArtistProfile("https://home96.bandcamp.com"))
        assertTrue(LinkResolver.isArtistProfile("https://home96.bandcamp.com/music"))
        assertTrue(LinkResolver.isArtistProfile("https://home96.bandcamp.com/releases"))

        // Non-artist links must stay false
        assertFalse(LinkResolver.isArtistProfile("https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b"))
        assertFalse(LinkResolver.isArtistProfile("https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj"))
        assertFalse(LinkResolver.isArtistProfile("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"))
        assertFalse(LinkResolver.isArtistProfile("https://music.apple.com/us/album/after-hours/1499378108"))
        assertFalse(LinkResolver.isArtistProfile("https://soundcloud.com/flume/never-be-like-you"))
        assertFalse(LinkResolver.isArtistProfile("https://soundcloud.com/flume/sets/skin"))
        assertFalse(LinkResolver.isArtistProfile("https://soundcloud.com/discover"))
        assertFalse(LinkResolver.isArtistProfile("https://www.youtube.com/watch?v=4NRXx6U8ABQ"))
        assertFalse(LinkResolver.isArtistProfile("https://www.youtube.com/playlist?list=PL123"))
        assertFalse(LinkResolver.isArtistProfile("https://www.deezer.com/us/track/908604612"))
        assertFalse(LinkResolver.isArtistProfile("https://home96.bandcamp.com/album/odyssey"))
        assertFalse(LinkResolver.isArtistProfile("https://bandcamp.com"))
    }

    @Test
    fun `PaletteLinkClassifier treats artist profiles as downloadable collections`() {
        assertTrue(PaletteLinkClassifier.isList("https://open.spotify.com/artist/1Xyo4u8uXC1ZmMpatF05PJ"))
        assertTrue(PaletteLinkClassifier.isList("https://www.youtube.com/@TheWeeknd"))
        assertTrue(PaletteLinkClassifier.isList("https://soundcloud.com/flume"))
        assertTrue(PaletteLinkClassifier.isList("https://www.deezer.com/artist/4050205"))
        assertTrue(PaletteLinkClassifier.isList("https://home96.bandcamp.com/music"))
        assertEquals(
            listOf(LinkAction.MAKE_PLAYLIST, LinkAction.DOWNLOAD, LinkAction.IDENTIFY),
            PaletteLinkClassifier.actionsFor("https://open.spotify.com/artist/1Xyo4u8uXC1ZmMpatF05PJ")
        )
    }

    @Test
    fun `DuplicateMatcher filters intra-catalog duplicates and tracks already in library`() {
        val library = listOf(
            DuplicateMatcher.LibraryTrackRef("The Weeknd", "Blinding Lights", 200_040L),
            DuplicateMatcher.LibraryTrackRef(null, "The Weeknd - Save Your Tears", 215_000L),
            DuplicateMatcher.LibraryTrackRef("The Weeknd", "Starboy (feat. Daft Punk)", 230_000L)
        )
        val catalog = listOf(
            PlaylistEntry("The Weeknd", "Blinding Lights (Official Video)", 201_000L),
            PlaylistEntry("The Weeknd", "Blinding Lights", 200_040L), // intra-catalog dup
            PlaylistEntry("The Weeknd", "Save Your Tears (Remix)", 191_000L), // distinct remix -> keep
            PlaylistEntry("The Weeknd", "Save Your Tears", 215_500L), // matches untagged library file -> skip
            PlaylistEntry("The Weeknd, Daft Punk", "Starboy", 230_400L), // matches feat. library track -> skip
            PlaylistEntry("The Weeknd", "After Hours", 361_000L), // new -> keep
            PlaylistEntry("The Weeknd", "After Hours [Explicit]", 361_200L) // intra-catalog dup -> drop
        )

        val result = DuplicateMatcher.filterAgainstLibrary(
            candidates = catalog,
            library = library,
            artistOf = { it.artist },
            titleOf = { it.title },
            durationOf = { it.durationMs }
        )

        assertEquals(2, result.catalogDuplicatesRemoved)
        assertEquals(3, result.alreadyInLibrary.size)
        assertEquals(listOf("Save Your Tears (Remix)", "After Hours"), result.toDownload.map { it.title })
    }

    @Test
    fun `PlaylistLinks parses Spotify albums batch, iTunes tracks, SoundCloud user page, and Deezer tracks`() {
        val spotifyJson = """
            {
              "albums": [
                {
                  "id": "alb1",
                  "images": [{"url": "https://img/640.jpg", "width": 640}],
                  "tracks": {
                    "items": [
                      {
                        "id": "t1",
                        "name": "Blinding Lights",
                        "uri": "spotify:track:t1",
                        "duration_ms": 200040,
                        "artists": [{"name": "The Weeknd"}]
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val spTracks = PlaylistLinks.parseSpotifyAlbumsBatch(spotifyJson)
        assertEquals(1, spTracks.size)
        assertEquals("The Weeknd", spTracks[0].artist)
        assertEquals("Blinding Lights", spTracks[0].title)
        assertEquals("https://img/640.jpg", spTracks[0].coverUrl)
        assertEquals("spotify:track:t1", spTracks[0].externalId)

        val itunesJson = """
            {
              "results": [
                {"wrapperType": "artist", "artistName": "The Weeknd"},
                {
                  "wrapperType": "track",
                  "kind": "song",
                  "trackId": 1499378607,
                  "trackName": "Blinding Lights",
                  "artistName": "The Weeknd",
                  "trackTimeMillis": 200040,
                  "artworkUrl100": "https://is1-ssl.mzstatic.com/image/thumb/100x100bb.jpg"
                }
              ]
            }
        """.trimIndent()
        val (itunesArtist, itunesTracks) = PlaylistLinks.parseItunesTracksJson(itunesJson)
        assertEquals("The Weeknd", itunesArtist)
        assertEquals(1, itunesTracks.size)
        assertEquals("apple:1499378607", itunesTracks[0].externalId)
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/500x500bb.jpg", itunesTracks[0].coverUrl)

        val scJson = """
            {
              "collection": [
                {
                  "id": 444555,
                  "title": "Flume - Never Be Like You",
                  "duration": 233000,
                  "permalink_url": "https://soundcloud.com/flume/never-be-like-you",
                  "artwork_url": "https://i1.sndcdn.com/art-large.jpg",
                  "user": {"username": "Flume"}
                }
              ],
              "next_href": "https://api-v2.soundcloud.com/users/123/tracks?offset=200"
            }
        """.trimIndent()
        val (scTracks, scNext) = PlaylistLinks.parseSoundCloudUserTracksPage(scJson)
        assertEquals(1, scTracks.size)
        assertEquals("Flume", scTracks[0].artist)
        assertEquals("Never Be Like You", scTracks[0].title)
        assertEquals("https://api-v2.soundcloud.com/users/123/tracks?offset=200", scNext)

        val deezerJson = """
            {
              "data": [
                {
                  "id": 908604612,
                  "title": "Blinding Lights",
                  "duration": 200,
                  "artist": {"name": "The Weeknd"},
                  "album": {"cover_xl": "https://cdn-images.dzcdn.net/images/cover/1000.jpg"}
                }
              ]
            }
        """.trimIndent()
        val dzTracks = PlaylistLinks.parseDeezerTracksJson(deezerJson)
        assertEquals(1, dzTracks.size)
        assertEquals("The Weeknd", dzTracks[0].artist)
        assertEquals(200_000L, dzTracks[0].durationMs)
        assertEquals("deezer:908604612", dzTracks[0].externalId)
    }

    @Test
    fun `YtDlpFlatSearch flattens channel tabs, skips Shorts when primary tabs exist, and keeps subPlaylists`() {
        val json = """
            {
              "title": "The Weeknd",
              "entries": [
                {
                  "_type": "playlist",
                  "title": "The Weeknd - Videos",
                  "entries": [
                    {"id": "v1", "title": "The Weeknd - Blinding Lights", "channel": "The Weeknd", "duration": 200},
                    {"id": "v2", "title": "The Weeknd - Starboy", "channel": "The Weeknd", "duration": 230}
                  ]
                },
                {
                  "_type": "playlist",
                  "title": "The Weeknd - Releases",
                  "entries": [
                    {"_type": "url", "title": "After Hours", "url": "https://www.youtube.com/playlist?list=OLAK5uy_abc"}
                  ]
                },
                {
                  "_type": "playlist",
                  "title": "The Weeknd - Shorts",
                  "entries": [
                    {"id": "s1", "title": "Short Clip", "channel": "The Weeknd", "duration": 15}
                  ]
                }
              ]
            }
        """.trimIndent()

        val parsed = YtDlpFlatSearch.parsePlaylist(json)
        assertNotNull(parsed)
        assertEquals("The Weeknd", parsed.title)
        assertEquals(listOf("v1", "v2"), parsed.songs.map { it.id })
        assertEquals(listOf("https://www.youtube.com/playlist?list=OLAK5uy_abc"), parsed.subPlaylists)
    }
}
