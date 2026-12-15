package com.exo.musicplayer.data.discover

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
        val rec = discovery.recommendedGenres(
            libraryGenres = listOf("shoegaze"),
            similarArtists = listOf(DiscoverArtist(name = "Slowdive")),
            limit = 10
        )
        assertFalse("shoegaze" in rec)
        assertEquals("dream pop", rec.firstOrNull())
        assertTrue("post-rock" in rec)
        assertTrue("noise pop" in rec)
    }
}
