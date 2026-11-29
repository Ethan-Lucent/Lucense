package com.exo.musicplayer.desktop.ui

import com.exo.musicplayer.data.audio.EqPreset as SharedEqPreset
import com.exo.musicplayer.data.audio.matchingEqPreset as sharedMatchingEqPreset

typealias EqPreset = SharedEqPreset

/** The preset whose curve the gains follow (within half a dB a band), or null for a custom curve. */
internal fun matchingEqPreset(gains: List<Float>): EqPreset? = sharedMatchingEqPreset(gains)

/**
 * Applies a preset through the same copy the graph's drags use, so audio,
 * "remember for this song" and saving all follow. Flat only zeroes the gains,
 * as the old Flat button did; every other preset also switches the equaliser on.
 */
internal fun DesktopFxState.applyingEq(preset: EqPreset): DesktopFxState =
    copy(eqEnabled = eqEnabled || preset != EqPreset.Flat, eqGains = preset.gains)
