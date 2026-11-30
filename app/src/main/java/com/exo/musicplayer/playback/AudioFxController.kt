package com.exo.musicplayer.playback

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/**
 * Applies tempo & pitch [AudioFxState] to a live ExoPlayer.
 *
 * Tempo and pitch are processed inside [MusicSpeedPitchProcessor] (SoundTouch-style
 * WSOLA + 64-tap Kaiser-windowed sinc). Reverb is handled in software inside
 * [ToneProcessor] via Jezar's Freeverb rather than Android's hardware
 * EnvironmentalReverb, which varies wildly across OEMs and sounds metallic on
 * bass-heavy tracks.
 */
@UnstableApi
class AudioFxController {

    fun apply(player: ExoPlayer, state: AudioFxState) {
        player.playbackParameters = PlaybackParameters(state.speed, state.pitchRatio)
    }

    fun release() = Unit
}
