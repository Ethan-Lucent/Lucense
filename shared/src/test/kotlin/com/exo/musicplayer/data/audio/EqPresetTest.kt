package com.exo.musicplayer.data.audio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EqPresetTest {
    @Test
    fun allPresetsHaveTenBandsAndSafeHeadroom() {
        for (preset in EqPreset.entries) {
            assertEquals(10, preset.gains.size, "${preset.name} must have 10 bands")
            assertTrue(preset.gains.all { it in -12f..6f }, "${preset.name} gain out of safe range")
            assertEquals(preset, matchingEqPreset(preset.gains))
        }
    }

    @Test
    fun matchingEqPresetToleratesHalfDbAndRejectsCustom() {
        val nearBass = EqPreset.BassBoost.gains.mapIndexed { i, v -> if (i == 0) v - 0.5f else v }
        assertEquals(EqPreset.BassBoost, matchingEqPreset(nearBass))
        val custom = listOf(4f, -4f, 4f, -4f, 0f, 0f, 0f, 0f, 0f, 0f)
        assertNull(matchingEqPreset(custom))
    }
}
