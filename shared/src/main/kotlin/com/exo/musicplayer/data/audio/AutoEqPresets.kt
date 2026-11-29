package com.exo.musicplayer.data.audio

import kotlin.math.abs
import kotlin.math.ln

/**
 * Curated 10-band AutoEQ headphone & IEM target profiles aligned to Lucense's
 * graphic equalizer bands: 31, 62, 125, 250, 500, 1k, 2k, 4k, 8k, 16k Hz.
 *
 * Also parses standard AutoEQ `GraphicEQ:` text exports and maps arbitrary
 * frequency points onto Lucense's 10 bands via log-frequency interpolation.
 */
data class AutoEqProfile(
    val name: String,
    val note: String,
    val gains: List<Float>
)

object AutoEqPresets {

    val BANDS_HZ = doubleArrayOf(
        31.0, 62.0, 125.0, 250.0, 500.0,
        1_000.0, 2_000.0, 4_000.0, 8_000.0, 16_000.0
    )

    val builtIn: List<AutoEqProfile> = listOf(
        AutoEqProfile(
            name = "Sony WH-1000XM5",
            note = "Tames mid-bass bloat and opens upper mids.",
            gains = listOf(-1.5f, -3.0f, -4.5f, -3.5f, -1.0f, 1.0f, 2.5f, 2.0f, 1.5f, 1.0f)
        ),
        AutoEqProfile(
            name = "Sony WH-1000XM4",
            note = "Cleans up heavy bass bloom and adds vocal clarity.",
            gains = listOf(-2.5f, -4.0f, -5.0f, -3.5f, -0.5f, 1.5f, 3.0f, 2.5f, 1.0f, 1.5f)
        ),
        AutoEqProfile(
            name = "AirPods Pro 2",
            note = "Gentle Harman refinement with slightly tighter sub-bass.",
            gains = listOf(-1.0f, -1.5f, -1.0f, -0.5f, 0.5f, 0.0f, 1.0f, 1.5f, 0.5f, 1.0f)
        ),
        AutoEqProfile(
            name = "Sennheiser HD 600",
            note = "Lifts sub-bass roll-off and smooths the 3-4 kHz presence peak.",
            gains = listOf(4.5f, 3.5f, 1.0f, -0.5f, 0.0f, 0.0f, -0.5f, -1.5f, 0.5f, 1.5f)
        ),
        AutoEqProfile(
            name = "Sennheiser HD 650",
            note = "Adds sub-bass extension and lifts upper-mid veil.",
            gains = listOf(4.5f, 3.0f, 0.0f, -1.5f, -0.5f, 0.0f, 1.0f, 1.5f, 1.5f, 2.0f)
        ),
        AutoEqProfile(
            name = "Sennheiser HD 560S",
            note = "Adds sub-bass warmth and softens the 4-6 kHz brightness.",
            gains = listOf(3.0f, 2.0f, 0.5f, 0.0f, 0.0f, 0.0f, 0.5f, -2.0f, -1.0f, 0.5f)
        ),
        AutoEqProfile(
            name = "ATH-M50x",
            note = "Balances the V-shape and brings vocals forward.",
            gains = listOf(-1.0f, -2.0f, -2.5f, -1.0f, 1.5f, 1.0f, 1.5f, -1.5f, -2.0f, 0.5f)
        ),
        AutoEqProfile(
            name = "DT 770 Pro",
            note = "Tames the sharp 8 kHz treble spike and fills lower mids.",
            gains = listOf(1.5f, 0.5f, -1.0f, 1.5f, 0.5f, 0.0f, 1.0f, 1.5f, -4.5f, -1.5f)
        ),
        AutoEqProfile(
            name = "DT 990 Pro",
            note = "Smooths bright treble peaks and cleans up upper bass.",
            gains = listOf(3.0f, 1.0f, -2.5f, -1.5f, 0.5f, 0.5f, 1.5f, -1.0f, -5.5f, -2.5f)
        ),
        AutoEqProfile(
            name = "Moondrop Chu II",
            note = "Subtle Harman balance for budget IEM tuning.",
            gains = listOf(1.0f, 0.5f, -0.5f, -0.5f, 0.5f, 0.0f, -0.5f, -1.0f, -1.0f, 1.0f)
        ),
        AutoEqProfile(
            name = "Truthear Zero:RED",
            note = "Clean neutral-warm reference with light air lift.",
            gains = listOf(1.0f, 0.5f, 0.0f, 0.0f, 0.0f, -0.5f, 0.5f, 0.5f, 0.0f, 1.0f)
        ),
        AutoEqProfile(
            name = "Harman Target",
            note = "Classic Harman 2018 shelf: deep sub-bass and smooth treble.",
            gains = listOf(3.5f, 3.0f, 1.5f, 0.0f, -0.5f, 0.0f, 1.0f, 1.5f, 0.5f, -0.5f)
        )
    )

    fun matching(gains: List<Float>): AutoEqProfile? = builtIn.firstOrNull { profile ->
        gains.size == profile.gains.size &&
            gains.indices.all { abs(gains[it] - profile.gains[it]) <= 0.4f }
    }

    /**
     * Parses an AutoEQ `GraphicEQ:` string (e.g. `GraphicEQ: 25 -1.2; 40 0.4; ...`)
     * into Lucense's 10-band gains via log-frequency interpolation.
     */
    fun parseGraphicEq(text: String): List<Float>? {
        val line = text.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("GraphicEQ:", ignoreCase = true) }
            ?: return null
        val body = line.substringAfter(':').trim()
        val points = body.split(';')
            .mapNotNull { entry ->
                val parts = entry.trim().split(Regex("\\s+"))
                val freq = parts.getOrNull(0)?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: return@mapNotNull null
                val db = parts.getOrNull(1)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
                freq to db
            }
            .sortedBy { it.first }
        if (points.size < 2) return null

        return BANDS_HZ.map { targetHz ->
            val targetLog = ln(targetHz)
            val interpolated = when {
                targetHz <= points.first().first -> points.first().second
                targetHz >= points.last().first -> points.last().second
                else -> {
                    val hiIdx = points.indexOfFirst { it.first >= targetHz }.coerceAtLeast(1)
                    val (f0, g0) = points[hiIdx - 1]
                    val (f1, g1) = points[hiIdx]
                    val l0 = ln(f0)
                    val l1 = ln(f1)
                    val frac = if (l1 > l0) ((targetLog - l0) / (l1 - l0)).toFloat() else 0f
                    g0 + (g1 - g0) * frac
                }
            }
            interpolated.coerceIn(-12f, 12f)
        }
    }
}
