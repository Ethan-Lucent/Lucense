package com.exo.musicplayer.data.audio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrimTest {

    @Test
    fun `keptRanges and durations handle KEEP and REMOVE modes accurately`() {
        val len = 180_000L

        assertEquals(listOf(20_000L..100_000L), Trim.keptRanges(len, 20_000L, 100_000L, TrimMode.KEEP))
        assertEquals(80_000L, Trim.keptDurationMs(len, 20_000L, 100_000L, TrimMode.KEEP))
        assertEquals(100_000L, Trim.removedDurationMs(len, 20_000L, 100_000L, TrimMode.KEEP))

        // Cut out middle section: preserves before + after
        assertEquals(
            listOf(0L..30_000L, 50_000L..180_000L),
            Trim.keptRanges(len, 30_000L, 50_000L, TrimMode.REMOVE)
        )
        assertEquals(160_000L, Trim.keptDurationMs(len, 30_000L, 50_000L, TrimMode.REMOVE))
        assertEquals(20_000L, Trim.removedDurationMs(len, 30_000L, 50_000L, TrimMode.REMOVE))

        // Cut out intro or outro: produces a single lossless range
        assertEquals(listOf(15_000L..180_000L), Trim.keptRanges(len, 0L, 15_000L, TrimMode.REMOVE))
        assertEquals(listOf(0L..160_000L), Trim.keptRanges(len, 160_000L, len, TrimMode.REMOVE))
        assertEquals(emptyList(), Trim.keptRanges(len, 0L, len, TrimMode.REMOVE))
    }

    @Test
    fun `parseClock accepts standard timestamps and rejects invalid inputs`() {
        assertEquals(83_400L, Trim.parseClock("1:23.4"))
        assertEquals(5_000L, Trim.parseClock("0:05"))
        assertEquals(90_500L, Trim.parseClock("90.5"))
        assertEquals(3_723_500L, Trim.parseClock("1:02:03.5"))
        assertNull(Trim.parseClock(""))
        assertNull(Trim.parseClock("-1:00"))
        assertNull(Trim.parseClock("1:75"))
        assertNull(Trim.parseClock("abc"))
    }

    @Test
    fun `detectSilenceBounds skips leading and trailing digital silence with padding`() {
        // 1000 slices = 10 seconds (10 ms each). Loud audio sits from 2.0s..8.0s.
        val slices = FloatArray(1000) { idx -> if (idx in 200..799) 0.35f else 0.0f }
        val bounds = Trim.detectSilenceBounds(slices, 10_000L)
        assertEquals(1_880L to 8_120L, bounds)

        // Already tight song returns null
        val tight = FloatArray(500) { 0.3f }
        assertNull(Trim.detectSilenceBounds(tight, 5_000L))
    }

    @Test
    fun `removeSectionFfmpegArgs emits filter_complex crossfade splice with metadata and cover`() {
        val args = Trim.removeSectionFfmpegArgs(
            input = "/music/song.mp3",
            output = "/music/song (trimmed).mp3",
            startMs = 30_000L,
            endMs = 45_000L,
            title = "Song (trimmed)",
            lengthMs = 180_000L
        )
        val filterIdx = args.indexOf("-filter_complex")
        assertTrue(filterIdx >= 0)
        val graph = args[filterIdx + 1]
        assertTrue(graph.contains("atrim=start=0.000:end=30.000"), graph)
        assertTrue(graph.contains("atrim=start=45.000"), graph)
        assertTrue(graph.contains("acrossfade=d=0.015"), graph)
        assertTrue("-map" in args && "[aout]" in args && "0:v?" in args)
        assertTrue("libmp3lame" in args && "title=Song (trimmed)" in args)
    }

    @Test
    fun `sliceBars computes zoomed window bars cleanly`() {
        val slices = FloatArray(400) { idx -> if (idx in 200..299) 0.8f else 0.1f }
        val zoomed = Trim.sliceBars(slices, filled = 400, fromMs = 2_000L, toMs = 3_000L, lengthMs = 4_000L, count = 20)
        assertEquals(20, zoomed.size)
        assertTrue(zoomed.all { it >= 0.9f }, "All bars inside loud zoomed segment should normalize near 1.0")
    }
}
