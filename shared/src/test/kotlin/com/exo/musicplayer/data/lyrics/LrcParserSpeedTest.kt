package com.exo.musicplayer.data.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals

class LrcParserSpeedTest {

    @Test
    fun effectivePositionAndSeekScaleBySpeedAndApplyOffset() {
        // Default 1.00x leaves position unchanged (plus offset).
        assertEquals(60_000L, LrcParser.effectivePositionMs(60_000L))
        assertEquals(60_500L, LrcParser.effectivePositionMs(60_000L, offsetMs = 500L))

        // Sped-up track (1.25x): at 40s in audio, lyric timestamp 50s is active.
        assertEquals(50_000L, LrcParser.effectivePositionMs(40_000L, speed = 1.25f))
        assertEquals(40_000L, LrcParser.audioPositionForLine(50_000L, speed = 1.25f))

        // Slowed track (0.80x) with +500ms offset: at 50s in audio, 40.5s is active.
        assertEquals(40_500L, LrcParser.effectivePositionMs(50_000L, offsetMs = 500L, speed = 0.80f))
        assertEquals(50_000L, LrcParser.audioPositionForLine(40_500L, offsetMs = 500L, speed = 0.80f))

        // Negative or below-zero target seek clamps to 0.
        assertEquals(0L, LrcParser.audioPositionForLine(200L, offsetMs = 1_000L, speed = 1.0f))
    }

    @Test
    fun clampAndFormatHandleOutOfRangeAndNaN() {
        assertEquals(LrcParser.DEFAULT_SPEED, LrcParser.clampSpeed(Float.NaN))
        assertEquals(LrcParser.MIN_SPEED, LrcParser.clampSpeed(0.10f))
        assertEquals(LrcParser.MAX_SPEED, LrcParser.clampSpeed(4.00f))
        assertEquals("1.00×", LrcParser.formatSpeed(1.0f))
        assertEquals("1.30×", LrcParser.formatSpeed(1.3f))
    }
}
