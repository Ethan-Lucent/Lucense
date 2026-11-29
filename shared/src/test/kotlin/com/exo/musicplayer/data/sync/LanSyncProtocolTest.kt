package com.exo.musicplayer.data.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class LanSyncProtocolTest {

    @Test
    fun `LanSyncSnapshot round-trips tracks and playlists through JSON cleanly`() {
        val original = LanSyncSnapshot(
            deviceName = "Lucense Desktop",
            takenAtMs = 1_700_000_000_000L,
            tracks = listOf(
                SyncTrackMeta("Daft Punk", "Veridis Quo", favorite = true, rating = 5, playCount = 12, listenedMs = 420_000L)
            ),
            playlists = listOf(
                SyncPlaylist("Late Night", listOf(SyncTrackKey("Daft Punk", "Veridis Quo")))
            )
        )
        val decoded = LanSyncSnapshot.fromJson(original.toJson())
        assertNotNull(decoded)
        assertEquals("Lucense Desktop", decoded.deviceName)
        assertEquals(1, decoded.tracks.size)
        assertEquals(5, decoded.tracks[0].rating)
        assertEquals(1, decoded.playlists.size)
        assertEquals("Late Night", decoded.playlists[0].name)
        assertEquals(
            LanSyncProtocol.normalizeKey("  Daft   Punk ", "veridis quo"),
            decoded.tracks[0].normalized
        )
    }
}
