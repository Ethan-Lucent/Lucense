package com.exo.musicplayer.playback

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/**
 * Syncs tempo [PlaybackParameters.speed] to a live ExoPlayer so Media3's
 * playback position clock stays accurate.
 *
 * Pitch is driven directly on [MusicSpeedPitchProcessor] rather than through
 * `player.playbackParameters`, because every `setPlaybackParameters` call causes
 * Media3's `DefaultAudioSink` to drain the entire `AudioProcessingPipeline` to
 * EOS and flush all processors — which caused audio dropouts and stalls when
 * dragging pitch/effect sliders rapidly.
 */
@UnstableApi
class AudioFxController {

    fun applySpeed(player: ExoPlayer, speed: Float) {
        val clamped = speed.coerceIn(0.25f, 4.0f)
        val current = player.playbackParameters
        if (kotlin.math.abs(current.speed - clamped) >= 1e-4f || kotlin.math.abs(current.pitch - 1f) >= 1e-4f) {
            player.playbackParameters = PlaybackParameters(clamped, 1f)
        }
    }

    fun release() = Unit
}
