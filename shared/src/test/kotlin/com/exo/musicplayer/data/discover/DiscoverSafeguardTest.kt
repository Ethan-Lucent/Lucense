package com.exo.musicplayer.data.discover

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiscoverSafeguardTest {

    private fun release(
        id: Long,
        title: String,
        artist: String = "Anarchist Sanctuary",
        date: String = "2026-12-01",
        kind: String = "single",
        artistId: Long? = 100L
    ) = DiscoverRelease(
        id = id,
        title = title,
        artist = artist,
        coverUrl = null,
        date = date,
        kind = kind,
        artistId = artistId
    )

    private fun seedCache(dir: File, key: String, content: String) {
        val digest = MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it) } + ".json"
        File(dir, name).writeText(content)
    }

    @Test
    fun filtersAiSpamTitlesAndPreservesOwnedTitles() {
        assertTrue(Discovery.isLikelyAiSpamTitle("Deep White Noise 432 Hz"))
        assertTrue(Discovery.isLikelyAiSpamTitle("Made with Suno - Chill Study"))
        assertFalse(Discovery.isLikelyAiSpamTitle("Chocolate Matter"))
        assertFalse(
            Discovery.isLikelyAiSpamTitle(
                "432 Hz (Remastered)",
                libraryTitles = setOf(Discovery.titleKey("432 Hz"))
            )
        )
    }

    @Test
    fun safeguardDropsHiddenArtistsSpamBurstsAndFloodSingles() {
        val real = release(1L, "Midnight Anthem", artist = "Anarchist Sanctuary", artistId = 42L)
        val aiTrack = release(2L, "Relaxing Sleep Music White Noise", artist = "Asteria", artistId = 999L)
        val hiddenById = release(3L, "Hidden Release", artist = "Asteria", artistId = 777L)
        val burstSameDay = (10L..13L).map { idx ->
            release(idx, "Synthetic Cut $idx", artist = "SpamBot", date = "2026-12-10", artistId = 555L)
        }
        val floodSingles = (20L..27L).map { idx ->
            release(idx, "Flood Single $idx", artist = "SingleFarm", date = "2026-11-0$idx", kind = "single", artistId = 666L)
        }
        val ownedBurst = (30L..33L).map { idx ->
            release(idx, if (idx == 30L) "Owned Track" else "Album Cut $idx", artist = "Trusted Artist", date = "2026-12-05", artistId = 88L)
        }

        val input = listOf(real, aiTrack, hiddenById) + burstSameDay + floodSingles + ownedBurst
        val filtered = Discovery.filterSafeguardReleases(
            releases = input,
            hiddenArtistKeys = setOf(Discovery.hiddenKey(777L, "Asteria")),
            libraryTitles = setOf(Discovery.titleKey("Owned Track")),
            safeguard = true
        )

        val ids = filtered.map { it.id }.toSet()
        assertTrue(1L in ids)
        assertFalse(2L in ids)
        assertFalse(3L in ids)
        assertTrue((10L..13L).none { it in ids })
        assertTrue((20L..27L).none { it in ids })
        assertTrue((30L..33L).all { it in ids })

        // Turning safeguard off keeps spam releases, while still honouring explicit hidden artists.
        val relaxed = Discovery.filterSafeguardReleases(
            releases = input,
            hiddenArtistKeys = setOf(Discovery.hiddenKey(777L, "Asteria")),
            safeguard = false
        )
        assertFalse(3L in relaxed.map { it.id })
        assertTrue(2L in relaxed.map { it.id })
        assertTrue(10L in relaxed.map { it.id })
    }

    @Test
    fun recommendedGenresExcludesOwnedAndRanksNeighbors(@TempDir tempDir: File) = runBlocking {
        seedCache(
            tempDir,
            "https://musicbrainz.org/ws/2/genre/all?fmt=txt",
            "shoegaze\ndream pop\npost-rock\nnoise pop\njazz\n"
        )
        val tagUrl = "https://musicbrainz.org/ws/2/artist?fmt=json&limit=100&query=" +
            URLEncoder.encode("tag:\"shoegaze\"", "UTF-8")
        seedCache(
            tempDir,
            tagUrl,
            """
            {
              "count": 2,
              "artists": [
                {
                  "name": "My Bloody Valentine",
                  "score": 100,
                  "tags": [
                    {"name": "shoegaze", "count": 10},
                    {"name": "dream pop", "count": 9},
                    {"name": "noise pop", "count": 7}
                  ]
                },
                {
                  "name": "Slowdive",
                  "score": 95,
                  "tags": [
                    {"name": "shoegaze", "count": 10},
                    {"name": "dream pop", "count": 8},
                    {"name": "post-rock", "count": 4}
                  ]
                }
              ]
            }
            """.trimIndent()
        )
        val artistUrl = "https://musicbrainz.org/ws/2/artist?fmt=json&limit=5&query=" +
            URLEncoder.encode("artist:\"Slowdive\"", "UTF-8")
        seedCache(
            tempDir,
            artistUrl,
            """
            {
              "artists": [
                {
                  "name": "Slowdive",
                  "tags": [
                    {"name": "dream pop", "count": 12},
                    {"name": "shoegaze", "count": 10},
                    {"name": "post-rock", "count": 5}
                  ]
                }
              ]
            }
            """.trimIndent()
        )

        val discovery = Discovery(tempDir)
        val streamed = mutableListOf<List<String>>()
        val rec = discovery.recommendedGenres(
            libraryGenres = listOf("shoegaze"),
            similarArtists = listOf(DiscoverArtist(name = "Slowdive")),
            limit = 10,
            onProgress = { streamed += it }
        )
        assertFalse("shoegaze" in rec)
        assertEquals("dream pop", rec.firstOrNull())
        assertTrue("post-rock" in rec)
        assertTrue("noise pop" in rec)
        assertTrue(streamed.size >= 2, "Expected streaming progress updates from genre and artist seeds")
    }

    @Test
    fun homeSnapshotRoundTripsAndRespectsMaxAge(@TempDir tempDir: File) {
        val discovery = Discovery(tempDir)
        assertNull(discovery.loadHomeSnapshot("missing"))

        val snapshot = DiscoverHomeSnapshot(
            fresh = listOf(
                DiscoverRelease(
                    id = 10L,
                    title = "New Single",
                    artist = "Test Artist",
                    date = "2026-12-20",
                    kind = "single",
                    coverUrl = "https://example.com/cover.jpg",
                    artistId = 42L
                )
            ),
            similar = listOf(
                DiscoverArtist(
                    name = "Peer Artist",
                    deezerId = 99L,
                    pictureUrl = "https://example.com/pic.jpg",
                    fans = 1234,
                    weight = 0.75f
                ),
                DiscoverArtist(name = "Minimal Artist")
            ),
            recommendedGenres = listOf("dream pop", "noise pop")
        )
        discovery.saveHomeSnapshot("fp-1", snapshot)

        // Fresh reader should load from disk cache.
        val loaded = Discovery(tempDir).loadHomeSnapshot("fp-1")
        assertNotNull(loaded)
        assertEquals(snapshot.fresh, loaded.fresh)
        assertEquals(snapshot.similar, loaded.similar)
        assertEquals(snapshot.recommendedGenres, loaded.recommendedGenres)

        // Negative maxAgeMs simulates expiry cleanly.
        assertNull(Discovery(tempDir).loadHomeSnapshot("fp-1", maxAgeMs = -1L))
    }

    @Test
    fun newFromDefaultsTo50ArtistsAndEmitsImmediateProgress(@TempDir tempDir: File) = runBlocking {
        val artists = (1..60).map { "Artist $it" }
        artists.forEachIndexed { idx, name ->
            val id = idx + 1L
            val searchUrl = "https://api.deezer.com/search/artist?limit=8&q=" + URLEncoder.encode(name, "UTF-8")
            seedCache(
                tempDir,
                searchUrl,
                """{"data":[{"id":$id,"name":"$name","nb_fan":100}]}"""
            )
            seedCache(
                tempDir,
                "https://api.deezer.com/artist/$id/albums?limit=100",
                """{"data":[]}"""
            )
        }

        val updates = mutableListOf<Triple<Int, Int, Int>>()
        val result = Discovery(tempDir).newFrom(
            libraryArtists = artists,
            safeguard = false,
            onProgress = { found, done, of -> updates += Triple(found.size, done, of) }
        )
        assertTrue(result.isEmpty())
        assertTrue(updates.isNotEmpty())
        assertEquals(Triple(0, 0, 50), updates.first())
        assertEquals(50, updates.last().second)
        assertEquals(50, updates.last().third)
    }

    @Test
    fun similarToStreamsProgressAndExcludesLibraryArtists(@TempDir tempDir: File) = runBlocking {
        val seeds = listOf("Alpha", "Beta")
        seeds.forEachIndexed { idx, name ->
            val id = 100L + idx
            seedCache(
                tempDir,
                "https://api.deezer.com/search/artist?limit=8&q=" + URLEncoder.encode(name, "UTF-8"),
                """{"data":[{"id":$id,"name":"$name","nb_fan":500}]}"""
            )
            seedCache(
                tempDir,
                "https://api.deezer.com/artist/$id/related?limit=24",
                """
                {"data":[
                  {"id":900,"name":"Shared Match","nb_fan":1000},
                  {"id":${if (idx == 0) 101 else 100},"name":"${if (idx == 0) "Beta" else "Alpha"}","nb_fan":500},
                  {"id":${800 + idx},"name":"Only $name","nb_fan":200}
                ]}
                """.trimIndent()
            )
        }

        val streamed = java.util.Collections.synchronizedList(mutableListOf<List<DiscoverArtist>>())
        val similar = Discovery(tempDir).similarTo(
            libraryArtists = seeds,
            onProgress = { streamed += it }
        )
        assertTrue(streamed.isNotEmpty())
        assertEquals("Shared Match", similar.firstOrNull()?.name)
        assertFalse(similar.any { it.name == "Alpha" || it.name == "Beta" })
        assertTrue(similar.any { it.name == "Only Alpha" })
        assertTrue(similar.any { it.name == "Only Beta" })
    }
}
