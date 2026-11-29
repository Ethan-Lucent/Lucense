package com.exo.musicplayer.data.audio

import kotlin.math.abs

/**
 * One-click equaliser curves. Gains are dB for the ten bands shared by both
 * Desktop (`Equalizer.BANDS`) and Android (`ToneProcessor`):
 * 31, 62, 125, 250, 500 Hz, 1, 2, 4, 8, 16 kHz.
 *
 * The biggest boost is +6 dB on purpose: both equalisers rely on a soft ceiling
 * rather than input headroom, so larger lifts would squash loud music.
 */
enum class EqPreset(val label: String, val gains: List<Float>, val note: String) {
    Flat("Flat", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), "Every band back to 0 dB."),
    BassBoost("Bass boost", listOf(6f, 6f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f), "More weight in the low end."),
    TrebleBoost("Treble boost", listOf(0f, 0f, 0f, 0f, 0f, 1f, 3f, 5f, 5f, 5f), "Brighter, with more sparkle on top."),
    Vocal("Vocal", listOf(-2f, -2f, -1f, 0f, 1f, 2f, 3f, 1f, 0f, 0f), "Pushes voices forward a little."),
    Smooth("Smooth", listOf(2f, 2f, 1f, 0f, 0f, 0f, -1f, -3f, -2f, -1f), "Softens harsh highs and adds some warmth."),
    Loudness("Loudness", listOf(5f, 4f, 2f, 0f, -1f, -1f, 0f, 2f, 4f, 5f), "Fuller lows and highs, good at low volume.")
}

/** The preset whose curve the gains follow (within half a dB a band), or null for a custom curve. */
fun matchingEqPreset(gains: List<Float>): EqPreset? =
    EqPreset.entries.firstOrNull { preset ->
        gains.size == preset.gains.size && gains.indices.all { abs(gains[it] - preset.gains[it]) <= 0.5f }
    }
