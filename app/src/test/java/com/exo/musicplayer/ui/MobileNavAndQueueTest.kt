package com.exo.musicplayer.ui

import com.exo.musicplayer.data.audio.DspStemSplitter
import com.exo.musicplayer.data.audio.StemMixState
import com.exo.musicplayer.data.db.Track
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class MobileNavAndQueueTest {

    private fun track(id: Long): Track = Track(
        id = id,
        filePath = "/music/$id.mp3",
        contentHash = "hash-$id",
        title = "Track $id"
    )

    private fun rms(samples: FloatArray, start: Int, end: Int): Double {
        var sum = 0.0
        var count = 0
        for (i in start until end) {
            sum += samples[i] * samples[i]
            count++
        }
        return if (count == 0) 0.0 else sqrt(sum / count)
    }

    @Test
    fun mobileNavHistoryTracksBackStackDeduplicatesAndRoundTrips() {
        var nav = MobileNavHistory()
        assertEquals("HOME", nav.current)
        assertFalse(nav.canPop)

        // Popping at root is a no-op
        assertEquals(nav, nav.pop())

        // X -> Y -> Z -> Back -> Y -> Back -> X
        nav = nav.visit("PLAYLISTS").visit("STATS")
        assertEquals(listOf("HOME", "PLAYLISTS", "STATS"), nav.stack)
        assertTrue(nav.canPop)

        // Revisiting an earlier tab moves it to top without duplicates
        nav = nav.visit("PLAYLISTS")
        assertEquals(listOf("HOME", "STATS", "PLAYLISTS"), nav.stack)

        // Round-trip encode/decode preserves order
        val decoded = MobileNavHistory.decode(nav.encode())
        assertEquals(nav, decoded)

        nav = decoded.pop()
        assertEquals("STATS", nav.current)
        nav = nav.pop()
        assertEquals("HOME", nav.current)
        assertFalse(nav.canPop)
    }

    @Test
    fun buildSeamlessLibraryQueueStartsWithSubsetAndAppendsRemainingWithoutDuplicates() {
        val lib = (1L..10L).map(::track)
        val subset = listOf(lib[7], lib[2], lib[5]) // 8, 3, 6

        val queue = buildSeamlessLibraryQueue(subset, lib)
        assertEquals(10, queue.size)
        assertEquals(listOf(8L, 3L, 6L, 1L, 2L, 4L, 5L, 7L, 9L, 10L), queue.map { it.id })

        // Empty subset returns library; empty library returns subset
        assertEquals(lib, buildSeamlessLibraryQueue(emptyList(), lib))
        assertEquals(subset, buildSeamlessLibraryQueue(subset, emptyList()))

        // Duplicate entries in subset are deduplicated too
        val dupSubset = listOf(lib[0], lib[1], lib[0])
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L), buildSeamlessLibraryQueue(dupSubset, lib).map { it.id })
    }

    @Test
    fun dspStemSplitterProcessesMonoAndStereoWithCount() {
        val rate = 44_100
        val frames = 6_000
        val splitter = DspStemSplitter(rate)

        // Unity identity leaves samples bit-for-bit untouched
        val stereo = FloatArray(frames * 2 + 128) { i ->
            if (i >= frames * 2) 0.42f
            else (sin(2.0 * PI * 1_000.0 * (i / 2) / rate) * 0.5).toFloat()
        }
        val expectedUnity = stereo.copyOf()
        splitter.process(stereo, frames * 2, 2, StemMixState(enabled = true))
        assertArrayEquals(expectedUnity, stereo, 0f)

        // Stereo vocal mute attenuates center 1 kHz and does not touch tail beyond count
        val beforeStereoRms = rms(stereo, 4_000, frames * 2)
        splitter.process(stereo, frames * 2, 2, StemMixState().instrumental())
        val afterStereoRms = rms(stereo, 4_000, frames * 2)
        assertTrue(
            "Expected stereo center vocal attenuation ($afterStereoRms vs $beforeStereoRms)",
            afterStereoRms < beforeStereoRms * 0.25
        )
        assertEquals(0.42f, stereo[frames * 2], 0f)

        // Mono vocal mute attenuates 1 kHz vocal band and leaves tail untouched
        splitter.reset()
        val mono = FloatArray(frames + 64) { i ->
            if (i >= frames) -0.33f
            else (sin(2.0 * PI * 1_000.0 * i / rate) * 0.5).toFloat()
        }
        val beforeMonoRms = rms(mono, 2_000, frames)
        splitter.process(mono, frames, 1, StemMixState().instrumental())
        val afterMonoRms = rms(mono, 2_000, frames)
        assertTrue(
            "Expected mono vocal attenuation ($afterMonoRms vs $beforeMonoRms)",
            afterMonoRms < beforeMonoRms * 0.25
        )
        assertEquals(-0.33f, mono[frames], 0f)
    }
}
