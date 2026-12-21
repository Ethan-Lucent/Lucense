package com.exo.musicplayer.desktop.audio

import com.exo.musicplayer.compat.AudioBackendKind
import com.exo.musicplayer.compat.AudioFormatStatus
import com.exo.musicplayer.data.audio.SpectrumAnalyser
import com.exo.musicplayer.desktop.library.DesktopTrack
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread

data class PlaybackStatus(
    val track: DesktopTrack? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val error: String? = null,
    /** Set once the file has been played to its end, and only then. */
    val ended: Boolean = false,
    /** An A-B loop's A, once set; see [PlaybackEngine.openLoop]. */
    val loopStartMs: Long? = null,
    /** Its B, once set: from then on playback goes round from B to A. */
    val loopEndMs: Long? = null
) {
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/**
 * The desktop playback engine, on Windows and Linux.
 *
 * One decode feeds every output. A dedicated thread pulls PCM from [Decoder],
 * runs it through [EffectChain], and writes the *same* buffer to each open
 * line — so playing to several devices costs one decode, and every device is
 * sample-identical by construction rather than by periodic resynchronisation.
 * That is the piece Android could not do properly.
 *
 * Writes to secondary devices are best-effort: a stalled or unplugged endpoint
 * is dropped rather than allowed to block the device actually being listened to.
 *
 * Blocks are small and made just in time - see [OutputPacing] - so a moved
 * effect slider is heard within tens of milliseconds, rather than after a whole
 * line of audio already made with the old setting.
 */
class PlaybackEngine(
    /** Frames a second for everything this plays; see [AudioDevices.playbackRate]. */
    val rate: Int = AudioDevices.playbackRate()
) {

    /** What is written to the devices. */
    private val format = AudioDevices.format(rate)

    /** Position updates coarser than this are invisible on screen. */
    private val PUBLISH_INTERVAL_MS = 250L

    private val _status = MutableStateFlow(PlaybackStatus())
    val status: StateFlow<PlaybackStatus> = _status.asStateFlow()

    val effects = EffectChain(rate)

    /** Band levels for the mixer display; idle unless something is showing it. */
    val spectrum = SpectrumAnalyser()

    /** The bass as it reaches the speakers, for the reactive backgrounds. */
    val beat = BeatTap()

    init {
        // The resampler's shared window, ready before the first 48 kHz song or
        // pitch change needs it, so the playback thread never works it out.
        thread(name = "lucense-resampler-warm-up", isDaemon = true, priority = Thread.MIN_PRIORITY) {
            StreamingResampler.warmUp()
        }
    }

    /**
     * What this track is multiplied by so it sits at the same loudness as the
     * rest. One when nothing has been measured, or when levelling is off.
     */
    @Volatile var trackGain = 1f

    private var worker: Thread? = null
    @Volatile private var outputs = listOf<DesktopAudioOutput>()

    /**
     * One per playback thread, so stopping one can never be undone by the next,
     * and each worker owns and closes its own DirectSound/ALSA lines off the UI thread.
     */
    private class Session {
        @Volatile var stopped = false
        var lines: List<AudioOutput> = emptyList()
    }

    @Volatile private var session: Session? = null

    /** How full the line is kept; on Linux, short, so effects are heard at once. */
    private val pacing = OutputPacing.forThisSystem(rate)

    @Volatile private var playing = false
    @Volatile private var seekToMs: Long? = null

    /** The A-B loop; the playback thread's alone, asked through [loopRequest]. */
    private val loop = AbLoop(rate)

    private enum class LoopRequest { OPEN, CLOSE, CLEAR }

    /** What the A-B button asked for, picked up by the playback thread on its next pass. */
    @Volatile private var loopRequest: LoopRequest? = null
    @Volatile private var outputsDirty = false
    @Volatile private var stemFilesForTrack: StemFiles? = null
    @Volatile private var stemsDirty = false
    @Volatile private var framesPlayed = 0L
    @Volatile private var currentSourceRateHz = -1
    @Volatile private var openedBufferFrames = 0
    @Volatile private var lastWriteErrorAtMs = 0L
    @Volatile private var lastHiccupLogAtMs = 0L
    private val _clippedSamples = AtomicLong(0L)
    private val _lineRecoveries = AtomicInteger(0)

    /** Total PCM samples that exceeded full scale (-1..1) since engine creation or last reset. */
    val clippedSamples: Long get() = _clippedSamples.get()

    /** How many times the engine automatically reopened a stalled or failed audio output line. */
    val lineRecoveries: Int get() = _lineRecoveries.get()

    /** Resets session clipping and recovery counters. */
    fun resetHealthCounters() {
        _clippedSamples.set(0L)
        _lineRecoveries.set(0)
    }

    /** Provides (or clears) cached AI stem files for the current track and hot-swaps the decoder. */
    fun setStemFiles(stems: StemFiles?) {
        val prev = stemFilesForTrack
        if (prev == stems) return
        stemFilesForTrack = stems
        stemsDirty = true
        wake()
    }

    private fun openDecoderFor(track: DesktopTrack, startFrame: Long): Decoder {
        val stems = stemFilesForTrack
        if (stems != null &&
            stems.trackPath == track.file.absolutePath &&
            stems.allExist &&
            effects.stemMix.enabled &&
            effects.stemMix.preferAi
        ) {
            val multi = runCatching {
                MultiStemDecoder(stems, startFrame, rate) { effects.stemMix }
            }.getOrNull()
            if (multi != null) {
                effects.externalStemsActive = true
                return multi
            }
        }
        effects.externalStemsActive = false
        return Decoder.open(track.file, startFrame, rate)
    }

    /** Schedules a clean line reopen (or release while paused) so the next playback uses a fresh output line. */
    fun reopenIfPlaying() {
        if (worker?.isAlive == true) {
            outputsDirty = true
            wake()
        }
    }

    /** Live signal-chain and buffer-health snapshot for diagnostics UI. */
    fun formatStatus(backend: AudioBackendKind): AudioFormatStatus {
        val activeSourceRate = currentSourceRateHz.takeIf { it > 0 } ?: rate
        val latencyMs = if (pacing.filling) {
            val frames = openedBufferFrames.takeIf { it > 0 }
                ?: (if (com.exo.musicplayer.desktop.system.Platform.isWindows) 12_288 else 8_192)
            (frames.toLong() * 1000L / rate).toInt().coerceAtLeast(1)
        } else {
            (pacing.targetFrames.toLong() * 1000L / rate).toInt().coerceAtLeast(1)
        }
        return AudioFormatStatus(
            sourceSampleRateHz = activeSourceRate,
            outputSampleRateHz = rate,
            bitDepth = 16,
            channels = 2,
            backend = backend,
            exclusive = false,
            dspBypass = effects.dspBypass || !effects.hasActiveDsp(),
            unityVolume = effects.volume in 0.999f..1.001f && trackGain in 0.999f..1.001f,
            bufferLatencyMs = latencyMs,
            clippedSamples = _clippedSamples.get(),
            underruns = pacing.underruns,
            lineRecoveries = _lineRecoveries.get()
        )
    }

    /** Where a prepared track will start from when play is pressed. */
    @Volatile private var pendingStartMs = 0L
    private var lastPublished = -1L

    /**
     * The song to run into when this one ends, kept fed from outside.
     *
     * The old shape was: the track ends, the worker exits, the lines close, the
     * controller starts the next one and the lines open again. Every one of
     * those steps is silence, and together they are the gap between tracks.
     * Knowing what comes next lets the same thread carry straight on through
     * the same open lines.
     */
    @Volatile private var upNext: DesktopTrack? = null

    /** What the next song is multiplied by, the way [trackGain] is for this one. */
    @Volatile private var upNextGain = 1f

    /** Milliseconds the next song overlaps this one; 0 is a clean handover. */
    @Volatile var crossfadeMs: Int = 0

    /**
     * Called on the playback thread when the engine moves on by itself.
     *
     * Whoever listens must not block: this is the thread feeding the speakers.
     */
    var onAdvanced: ((finished: DesktopTrack, started: DesktopTrack) -> Unit)? = null

    fun setUpNext(track: DesktopTrack?, gain: Float) {
        upNext = track
        upNextGain = gain
    }

    /** Devices to play through. The first is primary; the rest are mirrors. */
    fun setOutputs(selected: List<DesktopAudioOutput>) {
        val prevNames = outputs.ifEmpty { listOf(DesktopAudioOutput("System default", null)) }.map { it.name }
        val nextNames = selected.ifEmpty { listOf(DesktopAudioOutput("System default", null)) }.map { it.name }
        outputs = selected
        if (prevNames == nextNames) return
        // Flagged rather than applied here: opening and closing lines from the
        // UI thread while the playback thread is writing to them is a race.
        // The worker picks this up on its next pass.
        outputsDirty = true
        wake()
    }

    fun play(track: DesktopTrack, startMs: Long = 0L) {
        val previous = stopAsync()
        val current = Session()
        session = current
        playing = true
        seekToMs = null
        loopRequest = null
        val from = startMs.coerceAtLeast(0L)
        val startFrame = from * rate / 1000
        pendingStartMs = 0L
        _status.value = PlaybackStatus(
            track = track,
            playing = true,
            positionMs = from,
            durationMs = track.durationMs
        )

        // Above normal priority: a playback thread that loses its time slice to
        // the UI thread is an audible gap, and it does very little per wake-up.
        worker = thread(name = "lucense-playback", isDaemon = true, priority = Thread.MAX_PRIORITY) {
            // Wait for any previous playback thread to finish processing and close its audio lines
            // BEFORE touching shared DSP state (effects, spectrum, beat, framesPlayed).
            if (previous != null && previous !== Thread.currentThread()) {
                runCatching { previous.join(STOP_WAIT_MS) }
                if (previous.isAlive) {
                    System.err.println("Lucense: the previous playback thread took over $STOP_WAIT_MS ms to stop")
                }
            }
            if (!current.stopped) {
                framesPlayed = startFrame
                lastPublished = -1
                effects.reset()
                spectrum.reset()
                beat.reset()
                run(track, startFrame, current)
            }
        }
    }

    /**
     * Shows [track] paused at [positionMs] without opening it, which is how the
     * app comes back to what was playing when it was last closed. Pressing play
     * carries on from there.
     */
    fun prepare(track: DesktopTrack, positionMs: Long) {
        stop()
        pendingStartMs = positionMs.coerceAtLeast(0L)
        _status.value = PlaybackStatus(
            track = track,
            playing = false,
            positionMs = pendingStartMs,
            durationMs = track.durationMs
        )
    }

    fun togglePlay() {
        val track = _status.value.track ?: return
        // Nothing is open yet - the track is only being shown, as it is after a
        // restart - so this press starts it where it left off.
        if (worker?.isAlive != true) {
            play(track, pendingStartMs)
            return
        }
        playing = !playing
        _status.update { it.copy(playing = playing) }
        wake()
    }

    /** Exact audible playback position in ms, accounting for queued frames in the audio line. */
    fun exactPositionMs(): Long {
        val active = session ?: return _status.value.positionMs
        if (worker?.isAlive != true) return pendingStartMs
        val queued = if (playing) queuedFrames(active) else 0
        val heardFrames = (framesPlayed - (queued * effects.speed).toLong()).coerceAtLeast(0L)
        return heardFrames * 1000L / rate
    }

    /** Idempotently plays or pauses the current track. */
    fun setPlaying(play: Boolean) {
        val track = _status.value.track ?: return
        if (play && worker?.isAlive != true) {
            play(track, pendingStartMs)
            return
        }
        if (playing == play) return
        playing = play
        _status.update { it.copy(playing = play) }
        wake()
    }

    fun seekTo(ms: Long) {
        val target = ms.coerceAtLeast(0)
        // Nothing open yet - a song restored at startup and not played - so
        // there is no playback thread to hand the seek to. It becomes where
        // play starts from instead, or pressing play would undo it.
        if (worker?.isAlive == true) seekToMs = target else pendingStartMs = target
        // Said at once rather than when the playback thread next gets round to
        // it. Until then everything watching the position would show the old
        // spot and then jump forward, which on the seek bar read as it bugging
        // in and out.
        _status.update { it.copy(positionMs = target) }
        wake()
    }

    /** Signals the active playback thread to stop without blocking the caller (UI thread). */
    private fun stopAsync(): Thread? {
        session?.stopped = true
        playing = false
        val old = worker
        wake()
        worker = null
        return old
    }

    fun stop(wait: Boolean = false) {
        val old = stopAsync()
        if (wait && old != null && old !== Thread.currentThread()) {
            runCatching { old.join(STOP_WAIT_MS) }
            if (old.isAlive) System.err.println("Lucense: the playback thread took over $STOP_WAIT_MS ms to stop")
        }
        _status.update { it.copy(playing = false) }
    }

    /** A, at what is being heard now: from here on it is recorded, ready to go round. */
    fun openLoop() {
        loopRequest = LoopRequest.OPEN
        wake()
    }

    /** B, at what is being heard now, and straight back to A, round and round. */
    fun closeLoop() {
        loopRequest = LoopRequest.CLOSE
        wake()
    }

    /** No more loop; playback carries on from wherever in it it had got to. */
    fun clearLoop() {
        loopRequest = LoopRequest.CLEAR
        wake()
    }

    /** Gets the playback thread out of a wait, so it sees a pause, a seek or a stop at once. */
    private fun wake() {
        worker?.let { LockSupport.unpark(it) }
    }

    fun setVolume(value: Float) { effects.volume = value.coerceIn(0f, 1f) }

    private fun run(track: DesktopTrack, startFrame: Long, session: Session) {
        var current = track
        var decoder: Decoder? = null
        // The song being faded in, while the one above is still going.
        var incomingTrack: DesktopTrack? = null
        var incoming: Decoder? = null
        var fadeFrames = 0L
        var fadeLength = 0L
        var lastTrackGain = trackGain
        // Whether the decoder ran out with nothing to follow it, as opposed to
        // being stopped or failing: the difference between the queue being
        // finished and playback merely ending here.
        var reachedEnd = false
        try {
            decoder = openDecoderFor(current, startFrame)
            currentSourceRateHz = decoder.sourceSampleRateHz
            reopenLines(session)
            if (session.lines.isEmpty()) {
                _status.update { it.copy(
                    playing = false,
                    error = "No audio output could be opened."
                ) }
                return
            }

            var duration = if (current.durationMs > 0) current.durationMs else -1L
            var linesPaused = false
            var pausedAtMs = 0L
            var skipNextHiccupLog = true

            resetMeter()
            loop.clear()
            while (!session.stopped) {
                if (outputsDirty) {
                    outputsDirty = false
                    if (playing) {
                        reopenLines(session)
                    } else {
                        closeLines(session)
                    }
                    linesPaused = false
                    skipNextHiccupLog = true
                }

                if (stemsDirty) {
                    stemsDirty = false
                    if (decoder != null && !session.stopped) {
                        val atFrame = framesPlayed
                        runCatching { decoder?.close() }
                        decoder = openDecoderFor(current, atFrame)
                        currentSourceRateHz = decoder?.sourceSampleRateHz ?: currentSourceRateHz
                        flushLines(session, resume = playing)
                        linesPaused = !playing
                        pacing.restart()
                        skipNextHiccupLog = true
                    }
                }

                // Handled before the pause check, so a seek made while paused
                // moves the position straight away rather than on resume.
                seekToMs?.let { target ->
                    seekToMs = null
                    skipNextHiccupLog = true
                    // Inside a loop playing from memory, a jump stays there: the
                    // file isn't touched. Anywhere else ends the loop.
                    if (loop.seek(target * rate / 1000)) {
                        flushLines(session, resume = playing)
                        linesPaused = !playing
                        pacing.restart()
                        framesPlayed = loop.positionFrame
                        publishPosition(duration, rate, force = true)
                        return@let
                    }
                    val targetFrame = target * rate / 1000
                    when {
                        // A stays where it was set; only its recording is broken.
                        loop.state == AbLoop.State.RECORDING -> loop.interrupt()
                        // Outside the loop ends it. With a twentieth of a second to spare at
                        // each end: going back to A by seeking rounds A to a millisecond, which
                        // can land a few frames before it.
                        loop.state == AbLoop.State.LOOPING &&
                            (targetFrame < loop.startFrame - rate / 20 || targetFrame >= loop.endFrame + rate / 20) -> {
                            loop.clear()
                            publishLoop(rate)
                        }
                        else -> Unit
                    }
                    // A jump abandons any overlap in progress: the song that was
                    // being faded in is no longer the one about to arrive.
                    runCatching { incoming?.close() }
                    incoming = null
                    incomingTrack = null
                    decoder = seek(decoder, current, target * rate / 1000)
                    // A long skip forward can outlast stop()'s wait. If this session
                    // ended meanwhile, the position and the lines are no longer its own.
                    if (session.stopped) return@let
                    framesPlayed = decoder?.positionFrames ?: 0L
                    // Back at A, for a loop not yet in memory: record this pass round.
                    if (loop.state == AbLoop.State.LOOPING && !loop.fromMemory && framesPlayed <= loop.startFrame + rate / 20) loop.learn()
                    effects.reset()
                    spectrum.reset()
                    resetMeter()
                    beat.reset()
                    lastTrackGain = trackGain
                    // Drops what is already queued at the old position. Without
                    // it, up to a fifth of a second of the old spot still plays
                    // after the jump, which is what makes a seek feel sluggish.
                    flushLines(session, resume = playing)
                    linesPaused = !playing
                    pacing.restart()
                    publishPosition(duration, rate, force = true)
                }

                loopRequest?.let { request ->
                    loopRequest = null
                    // What is being heard, which trails what was decoded by what is
                    // still queued - in source frames, so at the song's own speed.
                    val heard = (framesPlayed - queuedFrames(session) * effects.speed).toLong().coerceAtLeast(0L)
                    when (request) {
                        LoopRequest.OPEN -> loop.open(heard)
                        LoopRequest.CLOSE -> if (loop.close(heard)) {
                            if (loop.fromMemory) {
                                // B is now: what was queued after it isn't heard; A is next.
                                flushLines(session, resume = playing)
                                linesPaused = !playing
                                pacing.restart()
                            } else {
                                seekToMs = loop.startFrame * 1000 / rate
                            }
                        }
                        LoopRequest.CLEAR -> {
                            val wasRound = loop.state == AbLoop.State.LOOPING && loop.fromMemory
                            val at = framesPlayed
                            loop.clear()
                            // The file is still at B: it carries on from where the loop had got to.
                            if (wasRound) seekToMs = at * 1000 / rate
                        }
                    }
                    publishLoop(rate)
                }

                if (!playing) {
                    val now = System.currentTimeMillis()
                    if (pausedAtMs == 0L) pausedAtMs = now
                    if (!linesPaused && session.lines.isNotEmpty()) {
                        session.lines.forEach { runCatching { it.stop() } }
                        linesPaused = true
                    }
                    if (session.lines.isNotEmpty() && now - pausedAtMs >= PAUSE_RELEASE_MS) {
                        closeLines(session)
                        linesPaused = false
                    }
                    // The line runs dry while paused, which is no underrun.
                    pacing.restart()
                    skipNextHiccupLog = true
                    // Woken by play, a seek or a stop; the timeout is only a backstop.
                    LockSupport.parkNanos(this, PAUSED_PARK_NANOS)
                    continue
                }
                if (pausedAtMs != 0L) {
                    pausedAtMs = 0L
                    skipNextHiccupLog = true
                }
                if (session.lines.isEmpty()) {
                    reopenLines(session)
                    linesPaused = false
                    skipNextHiccupLog = true
                    if (session.lines.isEmpty()) {
                        LockSupport.parkNanos(this, EMPTY_LINE_RETRY_NANOS)
                        continue
                    }
                } else if (linesPaused) {
                    linesPaused = false
                    skipNextHiccupLog = true
                    val primary = session.lines.firstOrNull()
                    val invalid = primary == null || primary.isInvalidated()
                    val restarted = !invalid && runCatching {
                        session.lines.forEach { it.start() }
                        !primary.isInvalidated()
                    }.getOrDefault(false)
                    if (!restarted) {
                        System.err.println("Lucense: paused audio output invalidated on resume; reopening line")
                        _lineRecoveries.incrementAndGet()
                        reopenLines(session)
                        if (session.lines.isEmpty()) {
                            LockSupport.parkNanos(this, EMPTY_LINE_RETRY_NANOS)
                            continue
                        }
                    }
                }

                val iterStartMs = System.currentTimeMillis()
                // Waited for before the block is made rather than after: the
                // block then carries whatever the sliders say right now.
                if (!awaitRoom(session)) {
                    skipNextHiccupLog = true
                    if (session.lines.isEmpty() && !session.stopped) {
                        _status.update { it.copy(playing = false, error = "Audio output disconnected.") }
                        break
                    }
                    continue
                }
                val afterAwaitMs = System.currentTimeMillis()

                // Open the next song early enough to overlap by the chosen
                // amount. Only possible where this one's length is known -
                // without that there is no telling when the end is coming.
                val overlap = crossfadeMs.toLong()
                if (incoming == null && overlap > 0 && duration > 0) {
                    val leftMs = duration - framesPlayed * 1000 / rate
                    val follow = upNext
                    if (follow != null && leftMs in 1..overlap) {
                        val opened = runCatching { Decoder.open(follow.file, 0L, rate) }.getOrNull()
                        if (opened != null) {
                            incoming = opened
                            incomingTrack = follow
                            fadeFrames = 0L
                            fadeLength = (overlap * rate / 1000).coerceAtLeast(1L)
                        }
                    }
                }

                val roundTheLoop = loop.state == AbLoop.State.LOOPING && loop.fromMemory
                if (roundTheLoop) framesPlayed = loop.positionFrame
                val raw = if (roundTheLoop) loop.next(BLOCK_FRAMES) else decoder?.read(BLOCK_FRAMES)
                // Kept as read, before any gain or effect touches it, for A to start from.
                if (raw != null && !roundTheLoop) loop.heard(raw, framesPlayed + raw.size / 2)
                if (raw == null && loop.state != AbLoop.State.OFF) {
                    // The song ended with only A set: there is nothing to go round.
                    loop.clear()
                    publishLoop(rate)
                }
                if (raw == null) {
                    // This song is done. Carry on into the next one on this
                    // same thread, through these same open lines: closing them
                    // and opening them again is exactly what the gap was.
                    var started = incomingTrack
                    var handover = incoming
                    if (handover == null) {
                        val follow = upNext
                        if (follow != null) {
                            handover = runCatching { openDecoderFor(follow, 0L) }.getOrNull()
                            started = follow
                        }
                    } else {
                        effects.externalStemsActive = false
                    }
                    if (handover == null || started == null) {
                        val posMs = framesPlayed * 1000 / rate
                        if (duration > 0L && posMs < duration - 5_000L) {
                            System.err.println("Lucense: playback reached early EOF at ${posMs}ms of ${duration}ms (${current.title})")
                        }
                        reachedEnd = true
                        break
                    }
                    runCatching { decoder?.close() }
                    val finished = current
                    decoder = handover
                    currentSourceRateHz = handover.sourceSampleRateHz
                    current = started
                    incoming = null
                    incomingTrack = null
                    trackGain = upNextGain
                    lastTrackGain = upNextGain
                    // Where the new song already is, which after an overlap is
                    // however much of it has been playing underneath.
                    framesPlayed = handover.positionFrames
                    lastPublished = -1
                    duration = if (current.durationMs > 0) current.durationMs else -1L
                    _status.value = PlaybackStatus(
                        track = current,
                        playing = true,
                        positionMs = framesPlayed * 1000 / rate,
                        durationMs = current.durationMs
                    )
                    runCatching { onAdvanced?.invoke(finished, current) }
                    continue
                }

                // Before the effects rather than after: the meter, the reverb
                // and the limiter downstream should all see the level that is
                // actually going out. Ramp mid-track ReplayGain updates smoothly.
                val gain = trackGain
                if (kotlin.math.abs(gain - lastTrackGain) > 0.001f) {
                    val frames = (raw.size / 2).coerceAtLeast(1)
                    val delta = gain - lastTrackGain
                    var frame = 0
                    var i = 0
                    while (i + 1 < raw.size) {
                        val g = lastTrackGain + delta * ((frame + 1).toFloat() / frames)
                        raw[i] *= g
                        raw[i + 1] *= g
                        i += 2
                        frame++
                    }
                    lastTrackGain = gain
                } else if (gain < 0.999f || gain > 1.001f) {
                    for (i in raw.indices) raw[i] *= gain
                }

                incoming?.let { second ->
                    val other = second.read(raw.size / 2)
                    if (other == null) {
                        // The next song turned out shorter than the overlap.
                        // Stop mixing and let the changeover do the rest.
                        runCatching { second.close() }
                        incoming = null
                        incomingTrack = null
                    } else {
                        fadeFrames += mixFade(raw, other, upNextGain, fadeFrames, fadeLength)
                    }
                }

                val wasCrossfading = incoming != null
                val resampled = currentSourceRateHz > 0 && currentSourceRateHz != rate
                val beforeFxMs = System.currentTimeMillis()
                val hadActiveDsp = effects.hasActiveDsp()
                val processed = effects.process(raw)
                val afterFxMs = System.currentTimeMillis()
                framesPlayed += raw.size / 2
                if (processed.isEmpty()) continue
                if (!effects.dspBypass && !hadActiveDsp && (gain > 1.001f || wasCrossfading || resampled)) {
                    EffectChain.softLimit(processed)
                }
                // After the chain, so speed, pitch and reverb are all visible
                // in the meter rather than it showing the untouched source.
                feedMeter(processed)
                val queued = queuedFrames(session)
                beat.feed(processed, queued, rate)
                pacing.beforeWrite(queued)

                val length = toBytes(processed)
                writeToAll(session, pcmScratch, length)
                val afterWriteMs = System.currentTimeMillis()
                if (!skipNextHiccupLog && !outputsDirty && seekToMs == null && playing) {
                    val totalMs = afterWriteMs - iterStartMs
                    if (totalMs >= HICCUP_LOG_THRESHOLD_MS && afterWriteMs - lastHiccupLogAtMs >= HICCUP_LOG_COOLDOWN_MS) {
                        lastHiccupLogAtMs = afterWriteMs
                        val awaitMs = afterAwaitMs - iterStartMs
                        val decodeMs = beforeFxMs - afterAwaitMs
                        val fxMs = afterFxMs - beforeFxMs
                        val writeMs = afterWriteMs - afterFxMs
                        System.err.println(
                            "Lucense: playback hiccup ${totalMs}ms (await=${awaitMs}ms decode=${decodeMs}ms fx=${fxMs}ms write=${writeMs}ms queued=$queued)"
                        )
                    }
                }
                skipNextHiccupLog = false
                publishPosition(duration, rate)
                // A loop too long to keep in memory goes back to A the slow way.
                if (loop.state == AbLoop.State.LOOPING && !loop.fromMemory && framesPlayed >= loop.endFrame && seekToMs == null) {
                    seekToMs = loop.startFrame * 1000 / rate
                }
            }
            // The last song's last moments are still in the lines: they play out
            // here, on this thread, rather than being cut by whatever stops it next.
            if (reachedEnd && !session.stopped) session.lines.forEach { runCatching { it.drain() } }
        } catch (t: Throwable) {
            _status.update { it.copy(
                playing = false,
                error = t.message ?: "Playback failed."
            ) }
        } finally {
            runCatching { decoder?.close() }
            runCatching { incoming?.close() }
            closeLines(session)
            if (session.stopped) {
                spectrum.reset()
            } else {
                _status.update { it.copy(playing = false, ended = reachedEnd) }
            }
        }
    }

    /**
     * Moves playback to [frame], reopening the file only when that is behind the
     * decoder.
     *
     * Forward is the common case, a click a little further along, and carrying on
     * from where the decoder already is avoids passing over the start of the file
     * again. A compressed stream cannot go backwards, so that reopens.
     */
    private fun seek(current: Decoder?, track: DesktopTrack, frame: Long): Decoder? {
        if (current != null && frame >= current.positionFrames) {
            current.skip(frame - current.positionFrames)
            return current
        }
        runCatching { current?.close() }
        return openDecoderFor(track, frame)
    }

    /**
     * Published four times a second rather than once per buffer. Every emission
     * recomposes the transport bar and repaints a frame, and at about eleven
     * buffers a second that was an order of magnitude more redrawing than a 3px
     * progress bar can show.
     */
    private fun publishPosition(duration: Long, rate: Int, force: Boolean = false) {
        // A seek is waiting to be carried out: this frame count is about to be
        // replaced, and saying it now would undo what seekTo already said.
        if (!force && seekToMs != null) return
        val positionMs = framesPlayed * 1000 / rate
        val slot = positionMs / PUBLISH_INTERVAL_MS
        if (!force && slot == lastPublished) return
        lastPublished = slot
        _status.update { it.copy(
            positionMs = positionMs,
            // Unknown stays unknown. Reporting the position as the length made
            // the seek bar scale against a moving target, so its middle landed
            // near the start, and made every pause look like the end of a track.
            durationMs = if (duration > 0) duration else 0L
        ) }
    }

    private fun publishLoop(rate: Int) {
        val start = loop.startFrame.takeIf { loop.state != AbLoop.State.OFF }?.let { it * 1000 / rate }
        val end = loop.endFrame.takeIf { loop.state == AbLoop.State.LOOPING }?.let { it * 1000 / rate }
        _status.update { it.copy(loopStartMs = start, loopEndMs = end) }
    }

    /** Frames handed to the primary line that it has not played yet. */
    private fun queuedFrames(session: Session): Int = session.lines.firstOrNull()?.let(::queuedFrames) ?: 0

    private fun queuedFrames(line: AudioOutput): Int =
        try {
            line.queuedFrames()
        } catch (_: Exception) {
            0
        }

    /**
     * Sleeps until the primary line has room by [pacing]'s measure (or enough free
     * space for a non-blocking write when filling). False when something needs the
     * loop first: a stop, a seek, a pause, new outputs, or a stalled audio line that
     * had to be reopened.
     */
    private fun awaitRoom(session: Session, neededFrames: Int = BLOCK_FRAMES): Boolean {
        if (session.lines.isEmpty()) {
            repeat(EMPTY_LINE_RETRIES) {
                if (session.stopped || seekToMs != null || !playing) return false
                reopenLines(session)
                if (session.lines.isNotEmpty()) {
                    pacing.restart()
                    return false
                }
                LockSupport.parkNanos(this, EMPTY_LINE_RETRY_NANOS)
            }
            return false
        }
        var lastQueued = -1
        var lastPos = -1L
        var stalledSinceMs = 0L
        while (true) {
            if (session.stopped || seekToMs != null || !playing || outputsDirty) return false
            val primary = session.lines.firstOrNull() ?: return false
            val avail = runCatching { primary.available() }.getOrDefault(-1)
            if (primary.isInvalidated() || avail < 0) {
                System.err.println("Lucense: audio output invalidated; reopening line")
                _lineRecoveries.incrementAndGet()
                reopenLines(session)
                pacing.restart()
                return false
            }
            val queued = queuedFrames(primary)
            val pos = runCatching { primary.longFramePosition }.getOrDefault(-1L)
            val wait = if (pacing.filling) {
                val frameSize = primary.format.frameSize.coerceAtLeast(1)
                val neededBytes = minOf(neededFrames * frameSize, primary.bufferSize / 2).coerceAtLeast(frameSize)
                if (avail >= neededBytes) 0L else FILL_WAIT_SLICE_NANOS
            } else {
                // TimeStretcher buffers ~85-100 ms before emitting a grain burst, so hold 100 ms when stretching.
                val dspFloor = if (effects.isTimeStretching()) rate / 10 else 0
                pacing.waitNanos(queued, dspFloor)
            }
            if (wait <= 0L) return true
            val now = System.currentTimeMillis()
            if (queued == lastQueued && pos == lastPos) {
                if (stalledSinceMs == 0L) {
                    stalledSinceMs = now
                } else if (now - stalledSinceMs >= LINE_STALL_TIMEOUT_MS) {
                    System.err.println(
                        "Lucense: audio output stalled ($queued frames stuck for ${now - stalledSinceMs} ms); reopening line"
                    )
                    _lineRecoveries.incrementAndGet()
                    reopenLines(session)
                    pacing.restart()
                    return false
                }
            } else {
                lastQueued = queued
                lastPos = pos
                stalledSinceMs = 0L
            }
            LockSupport.parkNanos(this, minOf(wait, MAX_WAIT_SLICE_NANOS))
        }
    }

    private fun writeToAll(session: Session, bytes: ByteArray, length: Int) {
        val current = session.lines
        if (current.isEmpty() || length <= 0) return
        val frameSize = format.frameSize
        val primary = current[0]
        // Chunked non-blocking writes bounded by line.available(): DirectAudioDevice.write()
        // loops indefinitely inside Java Sound if a DirectSound buffer stalls and ignores Thread.unpark(),
        // whereas checking available() lets pause, seek, stop, and stall recovery react within milliseconds.
        runCatching {
            var offset = 0
            var lastAvail = -1
            var lastPos = -1L
            var stalledSinceMs = 0L
            while (offset < length && !session.stopped && seekToMs == null && playing && !outputsDirty) {
                val avail = primary.available()
                if (avail < 0 || primary.isInvalidated()) {
                    System.err.println("Lucense: audio output invalidated; reopening line")
                    _lineRecoveries.incrementAndGet()
                    outputsDirty = true
                    break
                }
                val pos = runCatching { primary.longFramePosition }.getOrDefault(-1L)
                val remaining = length - offset
                val rawChunk = minOf(remaining, avail)
                val chunk = rawChunk - (rawChunk % frameSize)
                if (chunk > 0) {
                    val written = primary.write(bytes, offset, chunk)
                    if (written < 0) {
                        System.err.println("Lucense: audio output invalidated; reopening line")
                        _lineRecoveries.incrementAndGet()
                        outputsDirty = true
                        break
                    }
                    if (written > 0) {
                        offset += written
                        lastAvail = -1
                        lastPos = -1L
                        stalledSinceMs = 0L
                        continue
                    }
                }
                val now = System.currentTimeMillis()
                if (avail == lastAvail && pos == lastPos) {
                    if (stalledSinceMs == 0L) {
                        stalledSinceMs = now
                    } else if (now - stalledSinceMs >= LINE_STALL_TIMEOUT_MS) {
                        System.err.println(
                            "Lucense: primary audio write stalled ($avail bytes avail for ${now - stalledSinceMs} ms); reopening line"
                        )
                        _lineRecoveries.incrementAndGet()
                        outputsDirty = true
                        break
                    }
                } else {
                    lastAvail = avail
                    lastPos = pos
                    stalledSinceMs = 0L
                }
                LockSupport.parkNanos(this, FILL_WAIT_SLICE_NANOS)
            }
        }.onFailure { err ->
            val now = System.currentTimeMillis()
            if (now - lastWriteErrorAtMs >= WRITE_ERROR_COOLDOWN_MS) {
                lastWriteErrorAtMs = now
                System.err.println("Lucense: primary audio write failed (${err.message}); scheduling line recovery")
                _lineRecoveries.incrementAndGet()
                outputsDirty = true
            }
        }
        if (current.size == 1) return
        // Paced, a mirror is held to what the primary has queued: left to fill
        // its whole buffer it would play that much later than the primary, an
        // echo between the two devices. Kept full, both are full, as before.
        val level = if (pacing.filling) Int.MAX_VALUE else queuedFrames(primary) * frameSize
        for (i in 1 until current.size) {
            // Mirrors must never stall the primary, so they get whatever the
            // line can take right now and drop the rest.
            runCatching {
                val line = current[i]
                val room = line.available()
                if (room > 0) {
                    val allowed = minOf(room, length, level - line.queuedFrames() * frameSize)
                    val aligned = allowed - allowed % frameSize
                    if (aligned > 0) line.write(bytes, 0, aligned)
                }
            }
        }
    }

    /** The newest frames played, for the meter's next reading. Playback thread only. */
    private var meterWindow = FloatArray(0)
    private var meterFrames = 0
    private var framesSinceMeter = 0

    private fun resetMeter() {
        meterFrames = 0
        // So the first full window is read at once rather than a reading later.
        framesSinceMeter = METER_EVERY_FRAMES
    }

    /**
     * Gives the mixer's meter a reading about every 93 ms, as it had when blocks
     * were 4096 frames. Its bars fall by a fixed share per reading, so feeding
     * it every 23 ms block would make them drop four times as fast; and a block
     * can now be shorter than the window it reads, so the window is gathered here.
     */
    private fun feedMeter(block: FloatArray) {
        if (!spectrum.enabled) return
        val needed = spectrum.framesNeeded
        if (meterWindow.size != needed * 2) {
            meterWindow = FloatArray(needed * 2)
            meterFrames = 0
        }
        val frames = block.size / 2
        if (frames >= needed) {
            System.arraycopy(block, (frames - needed) * 2, meterWindow, 0, needed * 2)
            meterFrames = needed
        } else {
            val keep = minOf(meterFrames, needed - frames)
            System.arraycopy(meterWindow, (meterFrames - keep) * 2, meterWindow, 0, keep * 2)
            System.arraycopy(block, 0, meterWindow, keep * 2, frames * 2)
            meterFrames = keep + frames
        }
        framesSinceMeter += frames
        if (meterFrames == needed && framesSinceMeter >= METER_EVERY_FRAMES) {
            framesSinceMeter = 0
            spectrum.feed(meterWindow)
        }
    }

    /**
     * Scratch buffer for PCM conversion, reused across the whole track.
     *
     * Allocating one per buffer meant roughly eleven short-lived 16 KB arrays a
     * second for as long as anything was playing — enough steady garbage to keep
     * the heap growing for no reason. Only the playback thread touches it.
     */
    private var pcmScratch = ByteArray(0)

    /** [samples] as 16-bit PCM at the start of [pcmScratch]; returns how many of its bytes that is. */
    internal fun toBytes(samples: FloatArray): Int {
        val needed = samples.size * 2
        // Only ever grows: once the stretcher is on, blocks come in more than one size.
        if (pcmScratch.size < needed) pcmScratch = ByteArray(needed)
        val out = pcmScratch
        var clipped = 0L
        for (i in samples.indices) {
            val s = samples[i]
            if (s > 1f || s < -1f) clipped++
            val clamped = (s.coerceIn(-1f, 1f) * 32767f).toInt()
            out[i * 2] = (clamped and 0xFF).toByte()
            out[i * 2 + 1] = ((clamped shr 8) and 0xFF).toByte()
        }
        if (clipped > 0L) _clippedSamples.addAndGet(clipped)
        return needed
    }

    private fun reopenLines(session: Session) {
        closeLines(session)
        val targets = outputs.ifEmpty { listOf(DesktopAudioOutput("System default", null)) }
        var opened = targets.mapNotNull { AudioDevices.openOutput(it, format) }
        if (opened.isEmpty() && targets.none { it.isDefault }) {
            System.err.println("Lucense: selected audio output unavailable; falling back to System default")
            opened = listOfNotNull(AudioDevices.openOutput(null, format))
        }
        session.lines = opened
        val primary = opened.firstOrNull()
        openedBufferFrames = primary?.let { it.bufferSize / it.format.frameSize } ?: 0
        primary?.let { pacing.fit(it.bufferSize / it.format.frameSize, BLOCK_FRAMES) }
    }

    /** Stops and clears queued audio cleanly before resuming (or staying paused) on seek/loop. */
    private fun flushLines(session: Session, resume: Boolean) {
        session.lines.forEach {
            runCatching { it.stop() }
            runCatching { it.flush() }
            if (resume) runCatching { it.start() }
        }
    }

    /**
     * Stopped then flushed, not drained: what is still queued belongs to a song being stopped
     * or a device being left. Runs exclusively on the playback thread that owns [session],
     * so closing DirectSound/ALSA lines never freezes the UI thread.
     */
    private fun closeLines(session: Session) {
        session.lines.forEach {
            runCatching { it.stop() }
            runCatching { it.flush() }
            runCatching { it.close() }
        }
        session.lines = emptyList()
    }

    fun release() {
        stop(wait = true)
        effects.liveNeuralStems.close()
    }

    private companion object {
        /**
         * Frames decoded and processed at a time: 23 ms. Effect settings are read
         * once a block, so this is also the longest a change waits to be picked up.
         */
        const val BLOCK_FRAMES = 1024

        /** About 93 ms: how often the meter is read, which its fall rate is tuned to. */
        const val METER_EVERY_FRAMES = 4096

        const val STOP_WAIT_MS = 600L
        const val PAUSED_PARK_NANOS = 250_000_000L
        const val PAUSE_RELEASE_MS = 3_000L

        /** The longest single sleep while waiting for room, so nothing waits on a stale estimate. */
        const val MAX_WAIT_SLICE_NANOS = 20_000_000L

        /** Short poll slice for non-blocking DirectSound buffer room checks. */
        const val FILL_WAIT_SLICE_NANOS = 5_000_000L

        /** Retries before giving up when audio endpoints momentarily vanish (e.g. USB replug). */
        const val EMPTY_LINE_RETRIES = 6
        const val EMPTY_LINE_RETRY_NANOS = 250_000_000L

        /** If queued frames do not advance for this long while playing, the audio sink is assumed stalled. */
        const val LINE_STALL_TIMEOUT_MS = 1_500L

        /** Minimum time between automatic write-failure line reopens to avoid tight error loops. */
        const val WRITE_ERROR_COOLDOWN_MS = 1_000L

        /** Log a playback loop iteration taking at least this long to surface decode/FX/audio stalls. */
        const val HICCUP_LOG_THRESHOLD_MS = 400L
        const val HICCUP_LOG_COOLDOWN_MS = 5_000L
    }
}

/**
 * Mixes [incoming] into [out] across an overlap, and says how many frames of it
 * were used.
 *
 * Equal power rather than a straight line: two uncorrelated songs at half
 * volume each are quieter than either at full volume, so a linear fade dips
 * audibly in the middle. Cosine and sine keep the sum of squares at one.
 *
 * The level is worked out once at each end of the buffer and interpolated
 * across it, rather than a cosine per sample - a buffer is a few hundredths of
 * a second, which is far too fine a step to hear a seam in, and this is the
 * thread feeding the speakers.
 */
internal fun mixFade(
    out: FloatArray,
    incoming: FloatArray,
    incomingGain: Float,
    fadeFrames: Long,
    fadeLength: Long
): Int {
    val count = minOf(out.size, incoming.size)
    if (count <= 0 || fadeLength <= 0L) return 0
    val half = (PI / 2).toFloat()
    val from = (fadeFrames.toFloat() / fadeLength).coerceIn(0f, 1f)
    val to = ((fadeFrames + count / 2).toFloat() / fadeLength).coerceIn(0f, 1f)
    val outFrom = cos(from * half)
    val outTo = cos(to * half)
    val inFrom = sin(from * half)
    val inTo = sin(to * half)
    for (i in 0 until count) {
        val along = if (count > 1) i.toFloat() / (count - 1) else 1f
        val fading = outFrom + (outTo - outFrom) * along
        val rising = inFrom + (inTo - inFrom) * along
        out[i] = out[i] * fading + incoming[i] * incomingGain * rising
    }
    return count / 2
}
