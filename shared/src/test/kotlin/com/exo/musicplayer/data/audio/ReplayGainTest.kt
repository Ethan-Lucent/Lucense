package com.exo.musicplayer.data.audio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReplayGainTest {

    @Test
    fun `parses Vorbis, ID3v2 TXXX, and Opus R128 ReplayGain headers cleanly`() {
        val vorbis = "fLaC\u0000\u0000REPLAYGAIN_TRACK_GAIN=-6.42 dB\u0000REPLAYGAIN_TRACK_PEAK=0.985\u0000".toByteArray(Charsets.ISO_8859_1)
        val parsedVorbis = ReplayGainInfo.parseHeaderBytes(vorbis)
        assertNotNull(parsedVorbis)
        assertEquals(-6.42f, parsedVorbis.trackGainDb!!, 0.001f)
        assertEquals(0.985f, parsedVorbis.trackPeak!!, 0.001f)
        assertEquals(-14f - (-6.42f), parsedVorbis.toLucenseLevelDb()!!, 0.001f)

        val id3 = "ID3\u0003\u0000TXXX\u0000\u0000REPLAYGAIN_ALBUM_GAIN\u0000+2.50 dB\u0000REPLAYGAIN_ALBUM_PEAK\u00000.80".toByteArray(Charsets.ISO_8859_1)
        val parsedId3 = ReplayGainInfo.parseHeaderBytes(id3)
        assertNotNull(parsedId3)
        assertEquals(2.50f, parsedId3.albumGainDb!!, 0.001f)
        assertEquals(0.80f, parsedId3.albumPeak!!, 0.001f)

        val opus = ReplayGainInfo.fromTags(mapOf("R128_TRACK_GAIN" to "-1280"))
        assertNotNull(opus)
        // -1280 / 256 = -5.0 dB relative to -23 LUFS -> 0.0 dB relative to -18 LUFS ReplayGain
        assertEquals(0.0f, opus.trackGainDb!!, 0.001f)
    }

    @Test
    fun `peak headroom prevents clipping on boosted tracks`() {
        val hot = ReplayGainInfo(trackGainDb = 6.0f, trackPeak = 0.95f)
        // +6 dB is ~2.0x, but peak 0.95 caps headroom at 0.99 / 0.95 ~= 1.042
        assertTrue(hot.linearGain() <= 1.043f)
        assertTrue(hot.linearGain() >= 1.04f)
        assertNull(ReplayGainInfo.parseHeaderBytes("plain audio bytes".toByteArray()))
    }
}
