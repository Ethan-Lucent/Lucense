package com.exo.musicplayer.data

import com.exo.musicplayer.data.audio.AutoEqPresets
import com.exo.musicplayer.data.scrobble.LastFmClient
import com.exo.musicplayer.data.scrobble.ListenBrainzClient
import com.exo.musicplayer.data.scrobble.ScrobbleRules
import com.exo.musicplayer.data.scrobble.ScrobbleTrack
import org.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AutoEqAndScrobbleTest {

    @Test
    fun `AutoEqPresets parses GraphicEQ text and maps to 10 Lucense bands`() {
        val sample = """
            # Sample AutoEQ export
            GraphicEQ: 25 -2.0; 62 0.0; 1000 3.0; 8000 -4.0; 16000 2.0
        """.trimIndent()
        val gains = AutoEqPresets.parseGraphicEq(sample)
        assertNotNull(gains)
        assertEquals(10, gains.size)
        assertEquals(0.0f, gains[1], 0.05f) // 62 Hz
        assertEquals(3.0f, gains[5], 0.05f) // 1 kHz
        assertEquals(-4.0f, gains[8], 0.05f) // 8 kHz
        assertEquals(2.0f, gains[9], 0.05f) // 16 kHz

        assertTrue(AutoEqPresets.builtIn.all { it.gains.size == 10 })
        assertEquals("Sennheiser HD 600", AutoEqPresets.matching(AutoEqPresets.builtIn.first { it.name == "Sennheiser HD 600" }.gains)?.name)
    }

    @Test
    fun `ScrobbleRules enforces standard duration and listen thresholds`() {
        assertFalse(ScrobbleRules.qualifies(listenedMs = 20_000L, durationMs = 20_000L))
        assertFalse(ScrobbleRules.qualifies(listenedMs = 60_000L, durationMs = 200_000L))
        assertTrue(ScrobbleRules.qualifies(listenedMs = 100_000L, durationMs = 200_000L))
        assertTrue(ScrobbleRules.qualifies(listenedMs = 240_000L, durationMs = 900_000L))
    }

    @Test
    fun `LastFmClient computes deterministic MD5 api_sig and ignores format key`() {
        val sig1 = LastFmClient.sign(
            mapOf("method" to "track.scrobble", "api_key" to LastFmClient.DEFAULT_API_KEY, "artist" to "Daft Punk", "track" to "Veridis Quo"),
            "mysecret"
        )
        val sig2 = LastFmClient.sign(
            mapOf("format" to "json", "track" to "Veridis Quo", "artist" to "Daft Punk", "api_key" to LastFmClient.DEFAULT_API_KEY, "method" to "track.scrobble"),
            "mysecret"
        )
        assertEquals(32, sig1.length)
        assertEquals(sig1, sig2)
    }

    @Test
    fun `ListenBrainzClient builds valid playing_now and single payloads`() {
        val track = ScrobbleTrack("Veridis Quo", "Daft Punk", "Discovery", 345_000L, 1_700_000_000L)
        val nowJson = JSONObject(ListenBrainzClient.buildPayload("playing_now", track))
        assertEquals("playing_now", nowJson.getString("listen_type"))
        assertFalse(nowJson.getJSONArray("payload").getJSONObject(0).has("listened_at"))

        val singleJson = JSONObject(ListenBrainzClient.buildPayload("single", track))
        assertEquals("single", singleJson.getString("listen_type"))
        assertEquals(1_700_000_000L, singleJson.getJSONArray("payload").getJSONObject(0).getLong("listened_at"))
    }
}
