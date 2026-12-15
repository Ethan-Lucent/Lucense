package com.exo.musicplayer.share

import com.exo.musicplayer.data.db.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ShareTracksTest {

    private fun track(
        title: String,
        artist: String? = "Sweet Trip",
        filePath: String = "/data/user/0/com.exo.musicplayer/files/tracks/8d19e0f2-1234.flac"
    ) = Track(
        id = 1L,
        filePath = filePath,
        contentHash = "abc",
        title = title,
        artist = artist
    )

    @Test
    fun displayLabelAvoidsDuplicateArtistAndFallsBackToFilename() {
        assertEquals(
            "Sweet Trip — Chocolate Matter",
            ShareTracks.displayLabel(track(title = "Chocolate Matter", artist = "Sweet Trip"))
        )
        assertEquals(
            "Sweet Trip - Chocolate Matter",
            ShareTracks.displayLabel(track(title = "Sweet Trip - Chocolate Matter", artist = "Sweet Trip"))
        )
        assertEquals(
            "Only Title",
            ShareTracks.displayLabel(track(title = "Only Title", artist = "  "))
        )
        assertEquals(
            "fallback_name",
            ShareTracks.displayLabel(track(title = "  ", artist = null, filePath = "/tmp/fallback_name.mp3"))
        )
    }

    @Test
    fun displayFilenameSanitizesAndKeepsExtension() {
        val t = track(
            title = "Hit 'Em / Live: <2026>?",
            artist = "Ayesha: Erotica",
            filePath = "/tmp/internal_uuid_999.mp3"
        )
        val out = ShareTracks.displayFilename(t, File(t.filePath))
        assertTrue(out.endsWith(".mp3"))
        assertFalse(out.contains('/'))
        assertFalse(out.contains(':'))
        assertTrue(out.contains("Ayesha"))
        assertTrue(out.contains("Hit 'Em"))
    }

    @Test
    fun chooserTitleIncludesTrackNameForSingleTrack() {
        val single = listOf(track(title = "Velocity", artist = "Sweet Trip"))
        assertEquals("Share \"Sweet Trip — Velocity\"", ShareTracks.chooserTitle(single))
        assertEquals("Share 2 songs", ShareTracks.chooserTitle(single + track(title = "Dsco")))
        assertEquals("Share music", ShareTracks.chooserTitle(emptyList()))
    }
}
