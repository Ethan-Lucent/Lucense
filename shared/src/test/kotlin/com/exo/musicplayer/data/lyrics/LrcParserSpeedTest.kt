package com.exo.musicplayer.data.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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

    @Test
    fun sliderCurveEndpointsRoundTripAndMonotonicity() {
        // Endpoints and center.
        assertEquals(0.50f, LrcParser.sliderPositionToSpeed(0.0f))
        assertEquals(1.00f, LrcParser.sliderPositionToSpeed(0.5f))
        assertEquals(2.00f, LrcParser.sliderPositionToSpeed(1.0f))
        assertEquals(LrcParser.DEFAULT_SPEED, LrcParser.sliderPositionToSpeed(Float.NaN))
        assertEquals(0.0f, LrcParser.speedToSliderPosition(0.50f), 1e-4f)
        assertEquals(0.5f, LrcParser.speedToSliderPosition(1.00f), 1e-4f)
        assertEquals(1.0f, LrcParser.speedToSliderPosition(2.00f), 1e-4f)

        // Exact round-trip for every 0.01× step including 0.99×, 1.00×, and 1.01×.
        for (i in 50..200) {
            val speed = i / 100f
            val pos = LrcParser.speedToSliderPosition(speed)
            assertEquals(speed, LrcParser.sliderPositionToSpeed(pos), "Round-trip failed for $speed")
        }

        // Strict non-decreasing monotonicity across 1000 evenly spaced positions.
        var prev = LrcParser.sliderPositionToSpeed(0f)
        for (step in 1..1000) {
            val current = LrcParser.sliderPositionToSpeed(step / 1000f)
            assertTrue(current >= prev, "Non-monotonic at step $step: $current < $prev")
            prev = current
        }

        // Fine-center property: 0.95×..1.05× occupies at least 18% of the slider track.
        val centerSpan = LrcParser.speedToSliderPosition(1.05f) - LrcParser.speedToSliderPosition(0.95f)
        assertTrue(centerSpan >= 0.18f, "Expected fine-center span >= 0.18f, got $centerSpan")
    }
}
