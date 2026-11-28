package com.exo.musicplayer.data.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GroupKeysTest {

    @Test
    fun splitArtistsHandlesFeatAndPreservesLilNasX() {
        assertEquals(listOf("Daft Punk", "Pharrell Williams"), GroupKeys.splitArtists("Daft Punk feat. Pharrell Williams"))
        assertEquals(listOf("A", "B", "C"), GroupKeys.splitArtists("A, B & C"))
        assertEquals(listOf("Artist A", "Artist B"), GroupKeys.splitArtists("Artist A x Artist B"))
        assertEquals(listOf("Lil Nas X"), GroupKeys.splitArtists("Lil Nas X"))
    }

    @Test
    fun albumAndArtistKeysNormalizeCaseAndEditions() {
        assertEquals("album:random access memories\u0000daft punk", GroupKeys.albumGroupKey("Random Access Memories", null, "Daft Punk feat. Nile Rodgers"))
        assertNull(GroupKeys.albumGroupKey("   ", null, "Daft Punk"))
        assertEquals("artist:daft punk", GroupKeys.artistGroupKey("  Daft   Punk "))
        assertEquals(GroupKeys.albumKey("Discovery (Deluxe Edition)"), GroupKeys.albumKey("Discovery"))
        assertEquals(GroupKeys.albumKey("One More Time - Single"), GroupKeys.albumKey("One More Time"))
        assertEquals(GroupKeys.looseKey("The Beatles"), GroupKeys.looseKey("Beatles"))
    }

    @Test
    fun renameInCreditDeduplicatesAndKeepsSeparators() {
        assertEquals("4ortake, Pröz", GroupKeys.renameInCredit("4ORTAKE, Pröz, 4ortake", setOf("4ortake"), "4ortake"))
        assertEquals("Artist A feat. Artist B", GroupKeys.renameInCredit("artist a feat. Artist B", setOf("artist a"), "Artist A"))
    }

    @Test
    fun releaseKindAndLengthInWordsMatchDesktop() {
        assertEquals("Single", GroupKeys.releaseKind("Midnight - Single"))
        assertEquals("EP", GroupKeys.releaseKind("Sunset (EP)"))
        assertEquals("Album", GroupKeys.releaseKind("Discovery"))
        assertEquals("45 sec", GroupKeys.lengthInWords(45_000L))
        assertEquals("24 min 10 sec", GroupKeys.lengthInWords((24 * 60 + 10) * 1000L))
        assertEquals("1 hr 12 min", GroupKeys.lengthInWords((72 * 60 + 5) * 1000L))
    }
}
