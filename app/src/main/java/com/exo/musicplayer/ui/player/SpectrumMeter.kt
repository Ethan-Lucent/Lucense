package com.exo.musicplayer.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.exo.musicplayer.playback.Spectrum
import com.exo.musicplayer.ui.theme.SpectrumWhileVisible
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Symmetrical 23-bar live audio visualizer rendered over the dark player surface.
 */
@Composable
fun SpectrumMeter(playing: Boolean, modifier: Modifier = Modifier) {
    val analyser = Spectrum.analyser
    var levels by remember { mutableStateOf(FloatArray(analyser.bands())) }

    SpectrumWhileVisible()

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(analyser, lifecycle) {
        val buffer = FloatArray(analyser.bands())
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = analyser.snapshot(buffer)
                if (!now.contentEquals(levels)) levels = now.copyOf()
                delay(if (levels.all { it == 0f }) 200 else 60)
            }
        }
    }

    Row(
        modifier = modifier.height(28.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val count = 23
        val center = (count - 1) / 2f
        for (i in 0 until count) {
            val dist = abs(i - center) / center
            val bandIdx = ((dist * (levels.size - 1)).roundToInt()).coerceIn(0, (levels.size - 1).coerceAtLeast(0))
            val lvl = if (playing && levels.isNotEmpty()) levels[bandIdx].coerceIn(0f, 1f) else 0f
            val h = (4f + lvl * 22f * (1f - dist * 0.35f)).dp
            val alpha = (0.58f * (1f - dist * 0.45f)).coerceIn(0.18f, 0.65f)
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(h)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = alpha))
            )
        }
    }
}
