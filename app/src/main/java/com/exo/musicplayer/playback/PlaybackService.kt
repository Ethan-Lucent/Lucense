package com.exo.musicplayer.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.exo.musicplayer.MainActivity
import com.exo.musicplayer.MusicApp
import com.exo.musicplayer.compat.AudioDeviceConnectAction
import com.exo.musicplayer.compat.AudioDeviceDisconnectAction
import com.exo.musicplayer.data.db.Track
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** What the rest of the app reaches the player through, while the service is up. */
@UnstableApi
interface PlayerHost {
    /** The player the session is showing - the one heard, or fading in. */
    val player: ExoPlayer

    /** Puts whatever was playing last back, paused, if nothing is loaded. */
    fun restoreIfEmpty()
}

/**
 * Hosts the players and the MediaSession. Because this is a
 * MediaSessionService, Media3 puts up the media notification and wires the
 * lockscreen and Bluetooth controls for us, and playback keeps running when the
 * UI goes away.
 *
 * What it adds on top, all of which used to be missing on the phone:
 *  - the queue, its order and the position survive the service being stopped,
 *    and come back paused where they were - including from the media controls
 *    after Android has stopped the app entirely;
 *  - crossfade, as a real overlap on a second player;
 *  - volume levelling, the sleep timer, and effects kept for one song.
 */
@UnstableApi
class PlaybackService : MediaLibraryService(), PlayerHost {

    private lateinit var app: MusicApp
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val spectrum = SpectrumTap(Spectrum.analyser)
    private val mirror = MultiDeviceTap()

    private lateinit var decks: Pair<Deck, Deck>
    private lateinit var active: Deck
    private val standby: Deck get() = if (active === decks.first) decks.second else decks.first

    private var mediaSession: MediaLibrarySession? = null
    private var focus: AudioFocusController? = null
    private var outputs: MultiOutputController? = null
    private lateinit var memory: PlaybackMemory

    /** Every track by id, kept current, for levels and for restoring. */
    private var library: Map<Long, Track> = emptyMap()

    override val player: ExoPlayer get() = active.player

    override fun onCreate() {
        super.onCreate()
        app = application as MusicApp
        memory = PlaybackMemory(this)

        decks = Deck(
            context = this,
            sinks = listOf(mirror, spectrum),
            stemLookup = { key -> app.aiStems.stemsByKey(key) },
            stemMixProvider = { app.audioFx.state.value.stemMix }
        ) to Deck(
            context = this,
            sinks = listOf(mirror, spectrum),
            stemLookup = { key -> app.aiStems.stemsByKey(key) },
            stemMixProvider = { app.audioFx.state.value.stemMix }
        )
        active = decks.first
        active.live = true
        decks.first.player.addListener(deckListener(decks.first))
        decks.second.player.addListener(deckListener(decks.second))

        mediaSession = MediaLibrarySession.Builder(this, active.player, LibrarySessionCallback())
            .setSessionActivity(openAppIntent())
            .build()

        // Focus is handled here rather than by ExoPlayer: a call starting must
        // silence playback outright, while starting playback during a call
        // should be allowed quietly. See AudioFocusController.
        focus = AudioFocusController(
            context = this,
            scope = serviceScope,
            settingsProvider = { app.interruption.state.value },
            onVolume = { level -> decks.first.focusVolume = level; decks.second.focusVolume = level }
        ).also { it.attach(active.player) }

        outputs = MultiOutputController(mirror)
        serviceScope.launch {
            // Re-pin whenever the choice changes or a device connects.
            combine(
                app.audioOutputs.selectedKeys,
                app.audioOutputs.mirrorEnabled,
                app.audioOutputs.outputs
            ) { _, mirrorOn, _ -> mirrorOn }.collect { mirrorOn ->
                outputs?.apply(active.player, app.audioOutputs.selectedDevices(), mirrorOn)
            }
        }

        // The UI writes the same settings objects; both live in this process,
        // so effects follow a slider without a round trip through the session.
        serviceScope.launch { app.audioFx.state.collect { applyFx(active) } }
        serviceScope.launch {
            app.aiStems.status
                .distinctUntilChangedBy { it.selectedModel to it.cacheBytes }
                .collect {
                    syncActiveAiStems(active, app.audioFx.state.value.stemMix)
                    applyTone(active)
                }
        }
        serviceScope.launch { app.prefs.levelling.collect { applyTone(decks.first); applyTone(decks.second) } }
        serviceScope.launch {
            app.library.observeAllTracks().collect { tracks ->
                library = tracks.associateBy { it.id }
                applyTone(decks.first)
                applyTone(decks.second)
            }
        }
        serviceScope.launch { app.sleep.state.collect { runSleep(it) } }
        serviceScope.launch {
            app.interruption.state.collect { settings ->
                val pauseOnNoisy = settings.deviceDisconnect == AudioDeviceDisconnectAction.PAUSE
                decks.first.player.setHandleAudioBecomingNoisy(pauseOnNoisy)
                decks.second.player.setHandleAudioBecomingNoisy(pauseOnNoisy)
            }
        }
        serviceScope.launch {
            app.audioOutputs.deviceEvents.collect { event ->
                handleAudioDeviceEvent(event)
            }
        }

        app.attachHost(this)
        restoreIfEmpty()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaSession

    /**
     * Stays in the foreground while a call or another app's sound has the
     * music paused. Android stops apps it thinks are idle, and won't let one
     * that dropped out of the foreground back into it by itself once the
     * call ends - so the music never came back.
     */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        super.onUpdateNotification(session, startInForegroundRequired || focus?.pausedForInterruption == true)
    }

    /** Swiping the app away should not kill audio that is still playing. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        remember()
        val current = mediaSession?.player
        if (current == null || !current.playWhenReady || current.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        remember()
        app.detachHost(this)
        serviceScope.cancel()
        focus?.release()
        focus = null
        outputs?.release()
        outputs = null
        mediaSession?.release()
        mediaSession = null
        decks.first.release()
        decks.second.release()
        super.onDestroy()
    }

    // ---- Remembering and restoring -------------------------------------------

    private var restoring = false

    override fun restoreIfEmpty() {
        if (restoring || active.player.mediaItemCount > 0) return
        val saved = memory.load() ?: return
        restoring = true
        serviceScope.launch {
            val items = itemsFor(saved)
            restoring = false
            // Something may have started playing while the library was read;
            // that wins over what was there last time.
            if (items == null || active.player.mediaItemCount > 0) return@launch
            val (mediaItems, index, order) = items
            val p = active.player
            p.setMediaItems(mediaItems, index, saved.positionMs)
            p.repeatMode = saved.repeatMode
            p.shuffleModeEnabled = saved.shuffle
            if (saved.shuffle) QueueOps.setOrder(p, order)
            p.prepare()
            updateWidget(p.currentMediaItem, p.isPlaying)
        }
    }

    /** The saved queue as media items, minus songs deleted since, with the index and order remapped. */
    private suspend fun itemsFor(saved: PlaybackMemory.Saved): Triple<List<MediaItem>, Int, List<Int>>? {
        val tracks = app.library.tracksByIds(saved.trackIds).associateBy { it.id }
        val kept = saved.trackIds.indices.filter { tracks[saved.trackIds[it]] != null }
        if (kept.isEmpty()) return null
        val newIndexOf = kept.withIndex().associate { (newIndex, oldIndex) -> oldIndex to newIndex }
        val items = kept.map { tracks.getValue(saved.trackIds[it]).toMediaItem() }
        val index = newIndexOf[saved.index] ?: 0
        val order = saved.order.mapNotNull { newIndexOf[it] }
        return Triple(items, index, order)
    }

    private var saveJob: Job? = null

    /** Saves soon rather than now, so a burst of events costs one write. */
    private fun rememberSoon() {
        saveJob?.cancel()
        saveJob = serviceScope.launch {
            delay(400)
            remember()
        }
    }

    private fun remember() {
        val p = active.player
        if (p.mediaItemCount == 0) return
        val ids = (0 until p.mediaItemCount).map { p.getMediaItemAt(it).trackId() ?: -1L }
        if (ids.any { it < 0 }) return
        memory.save(
            PlaybackMemory.Saved(
                trackIds = ids,
                order = QueueOps.order(p),
                index = p.currentMediaItemIndex,
                positionMs = p.currentPosition.coerceAtLeast(0L),
                shuffle = p.shuffleModeEnabled,
                repeatMode = p.repeatMode
            )
        )
    }

    private fun updateWidget(item: MediaItem? = active.player.currentMediaItem, playing: Boolean = active.player.isPlaying) {
        val meta = item?.mediaMetadata
        com.exo.musicplayer.widget.PlaybackWidgetProvider.update(
            context = this,
            title = meta?.title?.toString(),
            artist = meta?.artist?.toString(),
            artPath = meta?.artworkUri?.path,
            isPlaying = playing
        )
    }

    // ---- Each deck --------------------------------------------------------------

    private fun deckListener(deck: Deck) = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            applyTone(deck)
            if (deck === active) {
                app.audioFx.onTrackChanged(mediaItem?.trackId())
                rememberSoon()
                updateWidget(mediaItem, deck.player.isPlaying)
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (deck === active && shuffleModeEnabled) QueueOps.shuffleAroundCurrent(deck.player)
            if (deck === active) rememberSoon()
        }

        override fun onPlayerError(error: PlaybackException) {
            if (deck === active) carryOnPast(deck.player, error)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (deck !== active) return
            updateWidget(deck.player.currentMediaItem, isPlaying)
            if (isPlaying) {
                failedInARow = 0
                startWatching()
            } else {
                rememberSoon()
                // Pausing in the middle of a crossfade silences both songs.
                if (!deck.player.playWhenReady) finishFadeNow()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (deck === active && !playWhenReady &&
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM
            ) {
                // The end-of-song sleep timer has done its job.
                deck.player.pauseAtEndOfMediaItems = false
                if (app.sleep.state.value == Sleep.EndOfSong) app.sleep.cancel()
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (deck !== active) return
            if (events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_REPEAT_MODE_CHANGED
                )
            ) {
                rememberSoon()
            }
        }
    }

    /** Songs in a row that wouldn't play. */
    private var failedInARow = 0

    /** The song tried once more after the network dropped, so it isn't tried forever. */
    private var retried: String? = null

    /**
     * A song that won't play - a file gone, a stream whose link ran out - used
     * to stop everything right there, as if the phone had put the music to
     * sleep. Now the network gets one more go after a moment, and otherwise
     * the next song plays. Past a handful in a row it stops, rather than
     * racing through a queue that can't play at all.
     */
    private fun carryOnPast(player: ExoPlayer, error: PlaybackException) {
        val item = player.currentMediaItem?.mediaId
        Log.w(TAG, "Couldn't play $item (${error.errorCodeName})", error)
        val network = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        if (network && retried != item) {
            retried = item
            serviceScope.launch {
                delay(RETRY_MS)
                if (player.playerError != null && player.currentMediaItem?.mediaId == item) player.prepare()
            }
            return
        }
        retried = null
        failedInARow++
        if (failedInARow > MOST_FAILED_IN_A_ROW || !player.hasNextMediaItem()) return
        player.seekToNextMediaItem()
        player.prepare()
    }

    private var watcher: Job? = null

    /**
     * While music plays: save the position every few seconds, and start a
     * crossfade when the song gets close enough to its end.
     */
    private fun startWatching() {
        if (watcher?.isActive == true) return
        watcher = serviceScope.launch {
            var sinceSave = 0L
            while (isActive) {
                delay(WATCH_MS)
                if (!active.player.isPlaying) break
                sinceSave += WATCH_MS
                if (sinceSave >= SAVE_EVERY_MS) {
                    sinceSave = 0
                    remember()
                }
                maybeCrossfade()
            }
        }
    }

    // ---- Effects, the equalizer and levelling ----------------------------------

    private var speedSyncJob: Job? = null
    private var lastSpeedSyncAtMs: Long = 0L

    private fun applyFx(deck: Deck, immediateSpeedSync: Boolean = false) {
        val state = app.audioFx.state.value
        // Speed, pitch, EQ, CharacterFX, and Freeverb update immediately.
        deck.speedPitch.setPitch(state.pitchRatio)
        syncActiveAiStems(deck, state.stemMix)
        applyTone(deck)

        // Speed MUST stay synchronized with DefaultAudioSink's PlaybackParameters so
        // DefaultAudioSink records its (mediaTimeUs, audioTrackPositionUs) checkpoint at the
        // exact moment MusicAudioProcessorChain.currentSpeed changes — otherwise jumping from
        // 1.0x to Nightcore (1.30x) multiplies the whole elapsed playtime by 1.30 and can jump
        // currentPosition past the track duration, halting playback.
        // Discrete taps (like Nightcore / Slowed presets) sync immediately on the leading edge,
        // while continuous speed-slider drags coalesce over 90 ms so DefaultAudioSink isn't flooded.
        val targetSpeed = state.speed
        val speedChanged = kotlin.math.abs(deck.player.playbackParameters.speed - targetSpeed) >= 1e-4f
        if (!speedChanged) {
            speedSyncJob?.cancel()
            deck.speedPitch.setSpeed(targetSpeed)
            return
        }
        speedSyncJob?.cancel()
        val now = android.os.SystemClock.elapsedRealtime()
        if (immediateSpeedSync || now - lastSpeedSyncAtMs >= 90L) {
            lastSpeedSyncAtMs = now
            deck.fx.applySpeed(deck.player, targetSpeed)
        } else {
            speedSyncJob = serviceScope.launch {
                delay(90)
                lastSpeedSyncAtMs = android.os.SystemClock.elapsedRealtime()
                deck.fx.applySpeed(deck.player, app.audioFx.state.value.speed)
            }
        }
    }

    private fun applyTone(deck: Deck) {
        val state = app.audioFx.state.value
        val currentItem = deck.player.currentMediaItem
        val id = currentItem?.trackId()
        val track = library[id]
        val uriScheme = currentItem?.localConfiguration?.uri?.scheme
        val usingExternalStems = uriScheme == AndroidAiStemSeparator.SCHEME
        val gain = if (app.prefs.levelling.value) levelGain(track) else 1f
        deck.tone.set(
            eqEnabled = state.eqEnabled,
            eqGains = state.eqGains,
            levelGain = gain,
            distortion = state.drive,
            lofi = state.lofi,
            tremolo = state.tremolo,
            rotate = state.rotate,
            echo = state.echo,
            reverbOn = state.reverbEnabled,
            reverbRoom = state.reverbRoom,
            reverbMix = state.reverbAmount,
            stemMix = state.stemMix,
            externalStemsActive = usingExternalStems
        )
    }

    /**
     * Seamlessly swaps the active MediaItem URI between the original file and
     * `lucense-stems://<key>` when cached AI stems exist and AI stem mixing is toggled.
     */
    private fun syncActiveAiStems(deck: Deck, stemMix: com.exo.musicplayer.data.audio.StemMixState) {
        val item = deck.player.currentMediaItem ?: return
        val currentUri = item.localConfiguration?.uri ?: return
        val origUriStr = item.mediaMetadata.extras?.getString(EXTRA_ORIG_URI)
            ?: currentUri.takeIf { it.scheme != AndroidAiStemSeparator.SCHEME }?.toString()
            ?: return
        val origPath = Uri.parse(origUriStr).path ?: return
        val cached = app.aiStems.cachedStems(origPath)
        val wantAi = stemMix.enabled && stemMix.preferAi && cached != null
        val isAi = currentUri.scheme == AndroidAiStemSeparator.SCHEME
        val currentKey = if (isAi) currentUri.host else null
        val targetKey = if (wantAi) cached?.key else null

        if (wantAi == isAi && (!wantAi || currentKey == targetKey)) return
        val targetUri = if (wantAi) {
            Uri.parse("${AndroidAiStemSeparator.SCHEME}://${cached!!.key}")
        } else {
            Uri.parse(origUriStr)
        }
        val extras = android.os.Bundle(item.mediaMetadata.extras ?: android.os.Bundle()).apply {
            putString(EXTRA_ORIG_URI, origUriStr)
        }
        val replacement = item.buildUpon()
            .setUri(targetUri)
            .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build())
            .build()
        val index = deck.player.currentMediaItemIndex
        val pos = deck.player.currentPosition
        val wasPlaying = deck.player.playWhenReady
        deck.player.replaceMediaItem(index, replacement)
        deck.player.seekTo(index, pos)
        deck.player.playWhenReady = wasPlaying
    }

    /**
     * Towards -14 dBFS, never more than twelve decibels either way, and never
     * so far that the loudest sample is pushed into clipping - the same rule
     * as Windows, so a song is as loud on the phone as it is there.
     */
    private fun levelGain(track: Track?): Float {
        val db = track?.levelDb ?: return 1f
        val wanted = (TARGET_DBFS - db).coerceIn(-MOST_DB, MOST_DB)
        val gain = 10f.pow(wanted / 20f)
        val peak = track.levelPeak ?: 0f
        val headroom = if (peak > 0.001f) 0.99f / peak else gain
        return max(0.05f, min(gain, headroom))
    }

    // ---- Crossfade ------------------------------------------------------------

    private var fading: Job? = null
    private var fadingOut: Deck? = null

    private fun maybeCrossfade() {
        val seconds = app.prefs.crossfadeSeconds.value
        if (seconds <= 0 || fading != null) return
        val p = active.player
        if (!p.isPlaying || p.repeatMode == Player.REPEAT_MODE_ONE) return
        if (app.sleep.state.value == Sleep.EndOfSong) return
        val next = p.nextMediaItemIndex
        if (next == C.INDEX_UNSET) return
        val duration = p.duration
        val overlap = seconds * 1000L
        // A song shorter than twice the overlap would be mostly fade.
        if (duration == C.TIME_UNSET || duration < overlap * 2 + 5_000) return
        val remaining = duration - p.currentPosition
        if (remaining > overlap) return
        startCrossfade(next, remaining.coerceIn(1_000, overlap))
    }

    /**
     * Starts the next song on the other deck, hands the session to it, and
     * swaps the two over [lengthMs] with an equal-power curve so the middle of
     * the overlap doesn't sag.
     */
    private fun startCrossfade(nextIndex: Int, lengthMs: Long) {
        val from = active
        val to = standby
        val source = from.player
        val items = (0 until source.mediaItemCount).map { source.getMediaItemAt(it) }
        val order = QueueOps.order(source)

        to.fadeVolume = 0f
        to.player.setMediaItems(items, nextIndex, 0L)
        to.player.repeatMode = source.repeatMode
        to.player.shuffleModeEnabled = source.shuffleModeEnabled
        if (source.shuffleModeEnabled) QueueOps.setOrder(to.player, order)
        to.player.playbackParameters = source.playbackParameters
        to.player.prepare()
        to.player.play()

        // From here the new song is the one shown and controlled.
        active = to
        to.live = true
        from.live = false
        mediaSession?.player = to.player
        focus?.attach(to.player)
        outputs?.apply(to.player, app.audioOutputs.selectedDevices(), app.audioOutputs.mirrorEnabled.value)
        applyFx(to, immediateSpeedSync = true)
        app.audioFx.onTrackChanged(to.player.currentMediaItem?.trackId())
        rememberSoon()

        fadingOut = from
        fading = serviceScope.launch {
            val steps = (lengthMs / FADE_STEP_MS).coerceAtLeast(1)
            for (step in 1..steps) {
                val t = step.toFloat() / steps
                from.fadeVolume = cos(t * PI / 2).toFloat()
                to.fadeVolume = sin(t * PI / 2).toFloat()
                delay(FADE_STEP_MS)
            }
            finishFadeNow()
        }
        startWatching()
    }

    /** Ends a crossfade at once: the outgoing song stops, the incoming one is at full level. */
    private fun finishFadeNow() {
        val out = fadingOut ?: return
        fading?.cancel()
        fading = null
        fadingOut = null
        out.player.pause()
        out.player.clearMediaItems()
        out.fadeVolume = 1f
        active.fadeVolume = 1f
    }

    // ---- Sleep timer ------------------------------------------------------------

    private var sleepJob: Job? = null

    private fun runSleep(sleep: Sleep) {
        sleepJob?.cancel()
        decks.first.sleepVolume = 1f
        decks.second.sleepVolume = 1f
        active.player.pauseAtEndOfMediaItems = sleep == Sleep.EndOfSong
        if (sleep !is Sleep.At) return
        sleepJob = serviceScope.launch {
            val fade = if (app.prefs.sleepFade.value) SleepTimer.FADE_MS else 0L
            val fadeFrom = sleep.endsAtMs - fade
            delay((fadeFrom - System.currentTimeMillis()).coerceAtLeast(0))
            val start = System.currentTimeMillis()
            val length = (sleep.endsAtMs - start).coerceAtLeast(1)
            while (fade > 0 && isActive) {
                val t = ((System.currentTimeMillis() - start).toFloat() / length).coerceIn(0f, 1f)
                active.sleepVolume = 1f - t
                if (t >= 1f) break
                delay(FADE_STEP_MS)
            }
            finishFadeNow()
            active.player.pause()
            remember()
            active.sleepVolume = 1f
            app.sleep.cancel()
        }
    }

    // ---- The library session (Android Auto, MediaBrowser, Assistant) ------------

    private inner class LibrarySessionCallback : MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = browsableFolder(NODE_ROOT, "Lucense", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val folder = folderFor(mediaId)
            if (folder != null) return Futures.immediateFuture(LibraryResult.ofItem(folder, null))
            val trackId = mediaId.toLongOrNull()
                ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
            library[trackId]?.let {
                return Futures.immediateFuture(LibraryResult.ofItem(it.toMediaItem(), null))
            }
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            serviceScope.launch {
                val track = app.library.trackById(trackId)
                if (track != null) {
                    future.set(LibraryResult.ofItem(track.toMediaItem(), null))
                } else {
                    future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
                }
            }
            return future
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch {
                val all = if (library.isNotEmpty()) library.values.toList() else app.library.allTracks()
                val items: List<MediaItem> = when {
                    parentId == NODE_ROOT -> listOf(
                        browsableFolder(NODE_ALL_SONGS, "All songs", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                        browsableFolder(NODE_FAVOURITES, "Favourites", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                        browsableFolder(NODE_ALBUMS, "Albums", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS),
                        browsableFolder(NODE_ARTISTS, "Artists", MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS),
                        browsableFolder(NODE_PLAYLISTS, "Playlists", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                    )
                    parentId == NODE_ALL_SONGS -> all
                        .sortedBy { it.title.lowercase() }
                        .map { it.toMediaItem() }
                    parentId == NODE_FAVOURITES -> all
                        .filter { it.isFavorite }
                        .sortedBy { it.title.lowercase() }
                        .map { it.toMediaItem() }
                    parentId == NODE_ALBUMS -> all
                        .mapNotNull { t -> t.album?.trim()?.takeIf { it.isNotEmpty() }?.let { it to t } }
                        .groupBy({ it.first }, { it.second })
                        .entries
                        .sortedBy { it.key.lowercase() }
                        .map { (albumName, tracks) ->
                            browsableFolder(
                                id = "$PREFIX_ALBUM$albumName",
                                title = albumName,
                                mediaType = MediaMetadata.MEDIA_TYPE_ALBUM,
                                subtitle = tracks.firstOrNull()?.artist,
                                artPath = tracks.firstNotNullOfOrNull { it.artPath }
                            )
                        }
                    parentId == NODE_ARTISTS -> all
                        .mapNotNull { t -> t.artist?.trim()?.takeIf { it.isNotEmpty() }?.let { it to t } }
                        .groupBy({ it.first }, { it.second })
                        .entries
                        .sortedBy { it.key.lowercase() }
                        .map { (artistName, tracks) ->
                            browsableFolder(
                                id = "$PREFIX_ARTIST$artistName",
                                title = artistName,
                                mediaType = MediaMetadata.MEDIA_TYPE_ARTIST,
                                artPath = tracks.firstNotNullOfOrNull { it.artPath }
                            )
                        }
                    parentId == NODE_PLAYLISTS -> app.library.observePlaylists().first()
                        .map { p ->
                            browsableFolder(
                                id = "$PREFIX_PLAYLIST${p.id}",
                                title = p.name,
                                mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST
                            )
                        }
                    parentId.startsWith(PREFIX_ALBUM) -> {
                        val name = parentId.removePrefix(PREFIX_ALBUM)
                        all.filter { it.album?.trim().equals(name, ignoreCase = true) }
                            .sortedWith(compareBy({ it.trackNumber ?: Int.MAX_VALUE }, { it.title.lowercase() }))
                            .map { it.toMediaItem() }
                    }
                    parentId.startsWith(PREFIX_ARTIST) -> {
                        val name = parentId.removePrefix(PREFIX_ARTIST)
                        all.filter { it.artist?.trim().equals(name, ignoreCase = true) }
                            .sortedWith(compareBy({ it.album.orEmpty().lowercase() }, { it.title.lowercase() }))
                            .map { it.toMediaItem() }
                    }
                    parentId.startsWith(PREFIX_PLAYLIST) -> {
                        val id = parentId.removePrefix(PREFIX_PLAYLIST).toLongOrNull()
                        if (id != null) app.library.playlistTracksOnce(id).map { it.toMediaItem() } else emptyList()
                    }
                    else -> emptyList()
                }
                val paged = paginate(items, page, pageSize)
                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(paged), params))
            }
            return future
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            val future = SettableFuture.create<LibraryResult<Void>>()
            serviceScope.launch {
                val matches = searchTracks(query)
                session.notifySearchResultChanged(browser, query, matches.size, params)
                future.set(LibraryResult.ofVoid(params))
            }
            return future
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch {
                val items = searchTracks(query).map { it.toMediaItem() }
                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(paginate(items, page, pageSize)), params))
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val future = SettableFuture.create<MutableList<MediaItem>>()
            serviceScope.launch {
                val resolved = mediaItems.map { item ->
                    if (item.localConfiguration != null) {
                        item
                    } else {
                        val id = item.mediaId.toLongOrNull()
                        val track = id?.let { library[it] ?: app.library.trackById(it) }
                        track?.toMediaItem() ?: item
                    }
                }.toMutableList()
                future.set(resolved)
            }
            return future
        }

        /**
         * The media controls asking to carry on after Android has stopped the
         * app - the play button in the notification shade, a headset button.
         * Answered from the same memory a normal start restores from.
         */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            val saved = memory.load()
            if (saved == null) {
                future.setException(UnsupportedOperationException("Nothing to resume"))
                return future
            }
            serviceScope.launch {
                val items = itemsFor(saved)
                if (items == null) {
                    future.setException(UnsupportedOperationException("Nothing to resume"))
                } else {
                    future.set(MediaSession.MediaItemsWithStartPosition(items.first, items.second, saved.positionMs))
                }
            }
            return future
        }
    }

    private suspend fun searchTracks(query: String): List<Track> {
        val q = query.trim().lowercase()
        val all = if (library.isNotEmpty()) library.values.toList() else app.library.allTracks()
        if (q.isEmpty()) return all.sortedBy { it.title.lowercase() }
        return all.filter { t ->
            t.title.lowercase().contains(q) ||
                t.artist?.lowercase()?.contains(q) == true ||
                t.album?.lowercase()?.contains(q) == true
        }.sortedBy { it.title.lowercase() }
    }

    private fun paginate(items: List<MediaItem>, page: Int, pageSize: Int): List<MediaItem> {
        if (pageSize <= 0 || page < 0) return items
        val from = (page * pageSize).coerceAtMost(items.size)
        val to = (from + pageSize).coerceAtMost(items.size)
        return items.subList(from, to)
    }

    private fun folderFor(id: String): MediaItem? = when (id) {
        NODE_ROOT -> browsableFolder(NODE_ROOT, "Lucense", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
        NODE_ALL_SONGS -> browsableFolder(NODE_ALL_SONGS, "All songs", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
        NODE_FAVOURITES -> browsableFolder(NODE_FAVOURITES, "Favourites", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
        NODE_ALBUMS -> browsableFolder(NODE_ALBUMS, "Albums", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS)
        NODE_ARTISTS -> browsableFolder(NODE_ARTISTS, "Artists", MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS)
        NODE_PLAYLISTS -> browsableFolder(NODE_PLAYLISTS, "Playlists", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
        else -> null
    }

    private fun browsableFolder(
        id: String,
        title: String,
        mediaType: Int,
        subtitle: String? = null,
        artPath: String? = null
    ): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setArtworkUri(artPath?.let { Uri.fromFile(File(it)) })
                .setMediaType(mediaType)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .build()
        )
        .build()

    private fun handleAudioDeviceEvent(event: AudioDeviceEvent) {
        val settings = app.interruption.state.value
        when (event.kind) {
            AudioDeviceEventKind.CONNECTED -> {
                decks.first.deviceMuteVolume = 1f
                decks.second.deviceMuteVolume = 1f
                when (settings.deviceConnect) {
                    AudioDeviceConnectAction.DO_NOTHING -> Unit
                    AudioDeviceConnectAction.SWITCH_ONLY -> {
                        if (app.audioOutputs.selectedKeys.value.isNotEmpty() &&
                            event.key !in app.audioOutputs.selectedKeys.value
                        ) {
                            app.audioOutputs.clearSelection()
                        }
                    }
                    AudioDeviceConnectAction.RESUME -> {
                        if (app.audioOutputs.selectedKeys.value.isNotEmpty() &&
                            event.key !in app.audioOutputs.selectedKeys.value
                        ) {
                            app.audioOutputs.clearSelection()
                        }
                        if (active.player.mediaItemCount > 0 && !active.player.playWhenReady) {
                            active.player.play()
                        } else if (active.player.mediaItemCount == 0) {
                            restoreAndPlay()
                        }
                    }
                }
            }
            AudioDeviceEventKind.DISCONNECTED -> {
                when (settings.deviceDisconnect) {
                    AudioDeviceDisconnectAction.PAUSE -> {
                        if (active.player.playWhenReady) active.player.pause()
                    }
                    AudioDeviceDisconnectAction.KEEP_PLAYING -> Unit
                    AudioDeviceDisconnectAction.MUTE -> {
                        decks.first.deviceMuteVolume = 0f
                        decks.second.deviceMuteVolume = 0f
                    }
                }
            }
        }
    }

    private fun restoreAndPlay() {
        val saved = memory.load() ?: return
        serviceScope.launch {
            val items = itemsFor(saved) ?: return@launch
            if (active.player.mediaItemCount == 0) {
                val (mediaItems, index, order) = items
                val p = active.player
                p.setMediaItems(mediaItems, index, saved.positionMs)
                p.repeatMode = saved.repeatMode
                p.shuffleModeEnabled = saved.shuffle
                if (saved.shuffle) QueueOps.setOrder(p, order)
                p.prepare()
            }
            active.player.play()
        }
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private companion object {
        const val TAG = "PlaybackService"
        const val RETRY_MS = 2_000L
        const val MOST_FAILED_IN_A_ROW = 5
        const val WATCH_MS = 250L
        const val SAVE_EVERY_MS = 5_000L
        const val FADE_STEP_MS = 50L
        const val TARGET_DBFS = -14f
        const val MOST_DB = 12f

        const val NODE_ROOT = "root"
        const val NODE_ALL_SONGS = "all_songs"
        const val NODE_FAVOURITES = "favourites"
        const val NODE_ALBUMS = "albums"
        const val NODE_ARTISTS = "artists"
        const val NODE_PLAYLISTS = "playlists"
        const val PREFIX_ALBUM = "album:"
        const val PREFIX_ARTIST = "artist:"
        const val PREFIX_PLAYLIST = "playlist:"
        const val EXTRA_ORIG_URI = "lucense_orig_uri"
    }
}
