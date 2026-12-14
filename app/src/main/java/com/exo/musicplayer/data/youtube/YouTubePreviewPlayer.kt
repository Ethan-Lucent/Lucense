package com.exo.musicplayer.data.youtube

import androidx.media3.common.MimeTypes
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Plays a preview without downloading it: a YouTube result, a song's
 * half-minute clip from Discover, or the song an artist or a genre is heard by.
 *
 * ExoPlayer cannot open a YouTube watch page, but it plays the signed
 * googlevideo.com URL behind one perfectly well: the audio is Opus in a WebM
 * container, which is a format Android has decoded natively since long before
 * this app's minimum API level. So a preview needs no temporary file and no
 * ffmpeg pass, only the URL, and getting that is the slow part.
 *
 * A second player rather than the library's own, for the same reasons the
 * Windows build keeps them apart: a preview must not join the queue, must not
 * survive as "now playing" once it ends, and must not inherit the equaliser,
 * because the point of previewing is to hear what the recording actually
 * sounds like. It also means stopping a preview cannot disturb whatever the
 * user had queued up.
 *
 * One of these serves every page, so only one preview plays at a time and the
 * small player at the bottom of the screen can pause or close it from anywhere.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class YouTubePreviewPlayer(
    private val context: Context,
    private val scope: CoroutineScope
) {

    private val _state = MutableStateFlow(PreviewState())
    val state: StateFlow<PreviewState> = _state.asStateFlow()

    /**
     * Created on first use and kept afterwards.
     *
     * ExoPlayer must be built and driven from the thread that created it, and
     * everything here runs on the main dispatcher, so that is where it lives.
     * Building one costs a few milliseconds, which is not worth paying for
     * anyone who never taps a preview.
     */
    private var player: ExoPlayer? = null

    private var job: Job? = null
    private var ticker: Job? = null
    private var activeClipDurationSec: Int = 0

    /**
     * Starts previewing what [key] names, or acts on it if it is already the
     * one: a tap on what is playing stops it, a tap on what is paused carries
     * on. [label] is shown at once; [found] replaces it once the stream has
     * been found, for an artist or a genre, where which song it is isn't
     * known until then.
     */
    fun toggle(
        key: String,
        label: PreviewLabel? = null,
        found: () -> PreviewLabel? = { null },
        /** Only this stretch, in milliseconds: the trimmer's preview of a cut. */
        clip: LongRange? = null,
        resolve: suspend (String) -> String?
    ) {
        val current = _state.value
        if (current.videoId == key) {
            if (current.paused) pauseOrResume() else stop()
            return
        }
        start(key, label, found, clip, resolve)
    }

    /** How far into what is playing it is, in milliseconds; from the start of the clip when there is one. */
    fun positionMs(): Long = player?.currentPosition ?: 0L

    private fun start(
        key: String,
        label: PreviewLabel?,
        found: () -> PreviewLabel?,
        clip: LongRange?,
        resolve: suspend (String) -> String?
    ) {
        job?.cancel()
        stopTicker()
        releasePlayback()
        activeClipDurationSec = clip?.let { ((it.last - it.first) / 1000L).toInt().coerceAtLeast(1) } ?: 0

        _state.value = PreviewState(
            videoId = key,
            loading = true,
            durationSeconds = activeClipDurationSec,
            label = label
        )

        job = scope.launch {
            val url = runCatching { resolve(key) }.getOrNull()

            // The row may have been tapped again, or another one started, while
            // the URL was being signed - that takes seconds, not milliseconds.
            if (_state.value.videoId != key) return@launch
            val named = found() ?: label

            if (url == null) {
                _state.value = PreviewState(
                    videoId = key,
                    error = "Couldn't get a playable stream. yt-dlp may need updating.",
                    label = named
                )
                return@launch
            }

            // Update label immediately while ExoPlayer connects & buffers, keeping loading = true
            // so the timer never sits frozen at 0:00 before audio is actually ready.
            _state.value = _state.value.copy(label = named)

            val active = player ?: ExoPlayer.Builder(context)
                .setLoadControl(
                    // Snappy preview startup: begin playback after 250 ms buffered (500 ms after rebuffer).
                    DefaultLoadControl.Builder()
                        .setBufferDurationsMs(8_000, 20_000, 250, 500)
                        .build()
                )
                .build().also { built ->
                built.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        val now = _state.value
                        val id = now.videoId ?: return
                        when (playbackState) {
                            Player.STATE_BUFFERING -> {
                                if (built.playWhenReady) {
                                    stopTicker()
                                    _state.value = now.copy(loading = true, playing = false)
                                }
                            }
                            Player.STATE_READY -> {
                                val durSec = resolveDurationSeconds(built)
                                val playingNow = built.playWhenReady
                                _state.value = now.copy(
                                    loading = false,
                                    playing = playingNow,
                                    paused = !playingNow,
                                    ended = false,
                                    durationSeconds = durSec,
                                    secondsPlayed = (built.currentPosition / 1000L).toInt().coerceAtLeast(0)
                                )
                                if (playingNow) startTicker(id, built) else stopTicker()
                            }
                            Player.STATE_ENDED -> {
                                stopTicker()
                                // Left in place, wound back, rather than cleared: the
                                // small player stays until it is closed, and play
                                // starts it again.
                                built.pause()
                                built.seekTo(0)
                                _state.value = now.copy(
                                    loading = false,
                                    playing = false,
                                    paused = true,
                                    ended = true,
                                    secondsPlayed = 0
                                )
                            }
                            Player.STATE_IDLE -> stopTicker()
                        }
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        val now = _state.value
                        val id = now.videoId ?: return
                        if (isPlaying) {
                            val durSec = resolveDurationSeconds(built)
                            _state.value = now.copy(
                                loading = false,
                                playing = true,
                                paused = false,
                                ended = false,
                                durationSeconds = durSec,
                                secondsPlayed = (built.currentPosition / 1000L).toInt().coerceAtLeast(0)
                            )
                            startTicker(id, built)
                        } else {
                            stopTicker()
                        }
                    }

                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        stopTicker()
                        val now = _state.value
                        _state.value = PreviewState(
                            videoId = now.videoId,
                            // Signed URLs expire, and a stale one fails here
                            // rather than at resolution time.
                            error = "Playback failed: ${error.errorCodeName}",
                            label = now.label
                        )
                    }
                })
                player = built
            }

            active.setMediaItem(
                MediaItem.Builder()
                    .setUri(url)
                    .apply {
                        // SoundCloud hands out HLS playlists, which aren't always named for it.
                        if (".m3u8" in url) setMimeType(MimeTypes.APPLICATION_M3U8)
                        if (clip != null) {
                            setClippingConfiguration(
                                MediaItem.ClippingConfiguration.Builder()
                                    .setStartPositionMs(clip.first)
                                    .setEndPositionMs(clip.last)
                                    .build()
                            )
                        }
                    }
                    .build()
            )
            active.prepare()
            active.play()
        }
    }

    private fun resolveDurationSeconds(built: ExoPlayer): Int {
        if (activeClipDurationSec > 0) return activeClipDurationSec
        val ms = built.duration
        return if (ms > 0L && ms != androidx.media3.common.C.TIME_UNSET) {
            (ms / 1000L).toInt().coerceAtLeast(1)
        } else {
            _state.value.durationSeconds
        }
    }

    private fun startTicker(key: String, active: ExoPlayer) {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (true) {
                delay(TICK_MS)
                val now = _state.value
                if (now.videoId != key || !now.playing) break
                val durSec = resolveDurationSeconds(active)
                val rawSec = (active.currentPosition / 1000L).toInt().coerceAtLeast(0)
                val clamped = if (durSec > 0) rawSec.coerceAtMost(durSec) else rawSec
                if (now.secondsPlayed != clamped || now.durationSeconds != durSec) {
                    _state.value = now.copy(secondsPlayed = clamped, durationSeconds = durSec)
                }
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    /** Holds what is playing, or carries on with what is held. Does nothing while a stream is still being found. */
    fun pauseOrResume() {
        val now = _state.value
        val id = now.videoId ?: return
        val active = player ?: return
        if (now.loading || now.error != null) return
        if (now.playing) {
            stopTicker()
            active.pause()
            _state.value = now.copy(playing = false, paused = true)
        } else if (now.paused) {
            active.play()
            _state.value = now.copy(playing = true, paused = false, ended = false)
            startTicker(id, active)
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        stopTicker()
        activeClipDurationSec = 0
        releasePlayback()
        _state.value = PreviewState()
    }

    private companion object {
        const val TICK_MS = 250L
    }

    private fun releasePlayback() {
        player?.let {
            runCatching { it.stop() }
            runCatching { it.clearMediaItems() }
        }
    }

    /** Called from the view model's onCleared; the player outlives no screen. */
    fun release() {
        stop()
        runCatching { player?.release() }
        player = null
    }
}
