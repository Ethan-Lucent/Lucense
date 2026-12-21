package com.exo.musicplayer.desktop.data

import com.exo.musicplayer.data.audio.StemKind
import com.exo.musicplayer.data.audio.StemMixState
import com.exo.musicplayer.desktop.ui.DesktopFxState

/** A song's effects as one line of text, for the database. */
internal fun encodeFx(fx: DesktopFxState): String =
    listOf(
        fx.speed,
        fx.pitchSemitones,
        if (fx.reverbEnabled) 1f else 0f,
        fx.reverbMix,
        fx.reverbDecay,
        if (fx.eqEnabled) 1f else 0f,
        fx.drive,
        fx.lofi,
        fx.tremolo,
        fx.rotate,
        fx.echo
    ).joinToString(",") + "|" + fx.eqGains.joinToString(",")

/**
 * Encodes both [fx] and optional [stemMix] into one backwards-compatible database string.
 * Leaves the legacy 2-part `head|gains` form unchanged when stem settings are at default.
 */
internal fun encodeFxWithStems(fx: DesktopFxState, stemMix: StemMixState): String {
    val base = encodeFx(fx)
    if (!stemMix.enabled && stemMix.isUnity && stemMix == StemMixState()) return base
    var mutedMask = 0
    for (k in stemMix.muted) mutedMask = mutedMask or (1 shl k.ordinal)
    val soloOrd = stemMix.solo?.ordinal ?: -1
    val stemPart = buildList {
        add(if (stemMix.enabled) "1" else "0")
        add(stemMix.vocals.toString())
        add(stemMix.drums.toString())
        add(stemMix.bass.toString())
        add(stemMix.other.toString())
        add(mutedMask.toString())
        add(soloOrd.toString())
        add(if (stemMix.preferAi) "1" else "0")
        add(stemMix.guitar.toString())
        add(stemMix.piano.toString())
    }.joinToString(",")
    return "$base|$stemPart"
}

/**
 * Decodes either a legacy 2-part `head|gains` string or a 3-part `head|gains|stems` string.
 */
internal fun decodeFxWithStems(text: String): Pair<DesktopFxState, StemMixState?>? {
    val parts = text.split('|')
    if (parts.size !in 2..3) return null
    val head = parts[0].split(',').mapNotNull { it.toFloatOrNull() }
    val gains = parts[1].split(',').mapNotNull { it.toFloatOrNull() }
    // Six numbers before distortion, seven with it, eleven with lo-fi, tremolo, 8D and echo.
    if (head.size !in 6..11 || gains.size != 10) return null
    val fx = DesktopFxState(
        speed = head[0],
        pitchSemitones = head[1],
        reverbEnabled = head[2] > 0.5f,
        reverbMix = head[3],
        reverbDecay = head[4],
        eqEnabled = head[5] > 0.5f,
        eqGains = gains,
        drive = head.getOrElse(6) { 0f }.coerceIn(0f, 1f),
        lofi = head.getOrElse(7) { 0f }.coerceIn(0f, 1f),
        tremolo = head.getOrElse(8) { 0f }.coerceIn(0f, 1f),
        rotate = head.getOrElse(9) { 0f }.coerceIn(0f, 1f),
        echo = head.getOrElse(10) { 0f }.coerceIn(0f, 1f)
    )
    val stemMix = if (parts.size == 3) {
        val sp = parts[2].split(',')
        if (sp.size == 8 || sp.size >= 10) {
            val enabled = sp[0] == "1"
            val vocals = (sp[1].toFloatOrNull() ?: 1f).coerceIn(0f, 1.5f)
            val drums = (sp[2].toFloatOrNull() ?: 1f).coerceIn(0f, 1.5f)
            val bass = (sp[3].toFloatOrNull() ?: 1f).coerceIn(0f, 1.5f)
            val other = (sp[4].toFloatOrNull() ?: 1f).coerceIn(0f, 1.5f)
            val mutedMask = sp[5].toIntOrNull() ?: 0
            val muted = StemKind.entries.filterTo(LinkedHashSet()) { (mutedMask and (1 shl it.ordinal)) != 0 }
            val soloOrd = sp[6].toIntOrNull() ?: -1
            val solo = StemKind.entries.getOrNull(soloOrd)
            val preferAi = sp[7] != "0"
            val guitar = if (sp.size >= 10) (sp[8].toFloatOrNull() ?: 1f).coerceIn(0f, 1.5f) else 1f
            val piano = if (sp.size >= 10) (sp[9].toFloatOrNull() ?: 1f).coerceIn(0f, 1.5f) else 1f
            StemMixState(enabled, vocals, drums, bass, other, muted, solo, preferAi, guitar, piano)
        } else null
    } else null
    return fx to stemMix
}

/**
 * Null for anything that isn't the numbers and ten bands written above: six
 * before distortion was added, seven since.
 */
internal fun decodeFx(text: String): DesktopFxState? = decodeFxWithStems(text)?.first
