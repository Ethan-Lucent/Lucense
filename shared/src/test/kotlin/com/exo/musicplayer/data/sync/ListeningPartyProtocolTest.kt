package com.exo.musicplayer.data.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ListeningPartyProtocolTest {

    @Test
    fun `PartyStateSnapshot round-trips through JSON cleanly`() {
        val original = PartyStateSnapshot(
            active = true,
            hostName = "Studio PC",
            allowGuestControl = true,
            serverTimeMs = 1_700_000_000_123L,
            revision = 42L,
            track = PartyTrackInfo(
                trackId = "abc123def456",
                title = "Veridis Quo",
                artist = "Daft Punk",
                album = "Discovery",
                durationMs = 345_000L,
                fileExt = "flac",
                hasCover = true
            ),
            nextTrackId = "next999",
            playing = true,
            positionMs = 123_456L,
            playbackSpeed = 1.05f,
            listeners = listOf(
                PartyListener("id-1", "Pixel 9", "Android"),
                PartyListener("id-2", "Living Room PC", "Desktop")
            )
        )

        val decoded = PartyStateSnapshot.fromJson(original.toJson())
        assertNotNull(decoded)
        assertTrue(decoded.active)
        assertEquals("Studio PC", decoded.hostName)
        assertTrue(decoded.allowGuestControl)
        assertEquals(1_700_000_000_123L, decoded.serverTimeMs)
        assertEquals(42L, decoded.revision)
        assertEquals("Veridis Quo", decoded.track?.title)
        assertEquals("flac", decoded.track?.fileExt)
        assertTrue(decoded.track?.hasCover == true)
        assertEquals("next999", decoded.nextTrackId)
        assertTrue(decoded.playing)
        assertEquals(123_456L, decoded.positionMs)
        assertEquals(1.05f, decoded.playbackSpeed, 0.001f)
        assertEquals(2, decoded.listeners.size)
        assertEquals("Android", decoded.listeners[0].platform)
    }

    @Test
    fun `PartyCommand and DiscoveredParty round-trip through JSON`() {
        val cmd = PartyCommand(PartyAction.SEEK, 98_765L)
        val decodedCmd = PartyCommand.fromJson(cmd.toJson())
        assertNotNull(decodedCmd)
        assertEquals(PartyAction.SEEK, decodedCmd.action)
        assertEquals(98_765L, decodedCmd.positionMs)

        val party = DiscoveredParty("Desk", "192.168.1.50:54321", 3, "Daft Punk — Harder, Better")
        val decodedParty = DiscoveredParty.fromJson(party.toJson())
        assertNotNull(decodedParty)
        assertEquals("Desk", decodedParty.hostName)
        assertEquals("192.168.1.50:54321", decodedParty.address)
        assertEquals(3, decodedParty.listeners)
        assertEquals("Daft Punk — Harder, Better", decodedParty.nowPlaying)
    }

    @Test
    fun `parseByteRange handles full open-ended suffix clamping and invalid ranges`() {
        assertEquals(10L..29L, ListeningPartyProtocol.parseByteRange("bytes=10-29", 100L))
        assertEquals(50L..99L, ListeningPartyProtocol.parseByteRange("bytes=50-", 100L))
        assertEquals(80L..99L, ListeningPartyProtocol.parseByteRange("bytes=-20", 100L))
        assertEquals(0L..99L, ListeningPartyProtocol.parseByteRange("bytes=-500", 100L))
        assertEquals(90L..99L, ListeningPartyProtocol.parseByteRange("bytes=90-500", 100L))

        assertNull(ListeningPartyProtocol.parseByteRange(null, 100L))
        assertNull(ListeningPartyProtocol.parseByteRange("bytes=100-120", 100L))
        assertNull(ListeningPartyProtocol.parseByteRange("bytes=50-40", 100L))
        assertNull(ListeningPartyProtocol.parseByteRange("bytes=0-1,2-3", 100L))
        assertNull(ListeningPartyProtocol.parseByteRange("items=0-10", 100L))
        assertNull(ListeningPartyProtocol.parseByteRange("bytes=0-10", 0L))
    }

    @Test
    fun `PartyClockSync picks minimum-RTT sample despite Wi-Fi jitter spikes`() {
        val sync = PartyClockSync(windowSize = 4)
        // True server clock is +500 ms ahead of client.
        // Spike 1: RTT 200 ms with asymmetric delay -> noisy offset.
        sync.record(clientSendMs = 1_000L, serverTimeMs = 1_650L, clientRecvMs = 1_200L)
        // Clean sample: RTT 4 ms, symmetric -> offset = 2502 - 2002 = +500 ms.
        sync.record(clientSendMs = 2_000L, serverTimeMs = 2_502L, clientRecvMs = 2_004L)
        // Spike 2: RTT 120 ms.
        sync.record(clientSendMs = 3_000L, serverTimeMs = 3_400L, clientRecvMs = 3_120L)

        assertEquals(4L, sync.bestRttMs)
        assertEquals(500L, sync.offsetMs)
        assertEquals(4_500L, sync.estimatedServerNowMs(4_000L))
    }

    @Test
    fun `PartySyncMath projects position and selects hold nudge seek and pause actions`() {
        val snap = PartyStateSnapshot(
            active = true,
            hostName = "Host",
            allowGuestControl = false,
            serverTimeMs = 10_000L,
            revision = 1L,
            track = PartyTrackInfo("t1", "Song", "Artist", "Album", 60_000L, "mp3", false),
            nextTrackId = null,
            playing = true,
            positionMs = 20_000L,
            playbackSpeed = 1.2f,
            listeners = emptyList()
        )
        // 1_000 ms elapsed * 1.2x = +1_200 ms -> 21_200 ms.
        assertEquals(21_200L, PartySyncMath.targetPositionMs(snap, 11_000L))

        val pausedSnap = snap.copy(playing = false)
        assertEquals(20_000L, PartySyncMath.targetPositionMs(pausedSnap, 15_000L))

        // Within 120 ms deadband -> Hold at host speed.
        val hold = PartySyncMath.computeDriftAction(21_250L, true, 21_200L, true, 1.0f, true)
        assertTrue(hold is PartyDriftAction.Hold)
        assertEquals(1.0f, hold.speed)

        // Behind by 300 ms -> Nudge faster (+3%).
        val behind = PartySyncMath.computeDriftAction(20_900L, true, 21_200L, true, 1.0f, true)
        assertTrue(behind is PartyDriftAction.Nudge)
        assertEquals(1.03f, behind.speed, 0.001f)

        // Ahead by 300 ms -> Nudge slower (-3%).
        val ahead = PartySyncMath.computeDriftAction(21_500L, true, 21_200L, true, 1.0f, true)
        assertTrue(ahead is PartyDriftAction.Nudge)
        assertEquals(0.97f, ahead.speed, 0.001f)

        // Off by 900 ms with hard seek allowed -> Seek.
        val seek = PartySyncMath.computeDriftAction(20_300L, true, 21_200L, true, 1.0f, true)
        assertTrue(seek is PartyDriftAction.Seek)
        assertEquals(21_200L, seek.targetMs)

        // Off by 900 ms during cooldown -> Nudge instead of thrashing.
        val cooldown = PartySyncMath.computeDriftAction(20_300L, true, 21_200L, true, 1.0f, false)
        assertTrue(cooldown is PartyDriftAction.Nudge)

        // Host paused -> PauseAt, seeking only if >250 ms away.
        val pauseNear = PartySyncMath.computeDriftAction(20_100L, true, 20_000L, false, 1.0f, true)
        assertTrue(pauseNear is PartyDriftAction.PauseAt)
        assertFalse(pauseNear.shouldSeek)

        val pauseFar = PartySyncMath.computeDriftAction(20_500L, true, 20_000L, false, 1.0f, true)
        assertTrue(pauseFar is PartyDriftAction.PauseAt)
        assertTrue(pauseFar.shouldSeek)
    }
}
