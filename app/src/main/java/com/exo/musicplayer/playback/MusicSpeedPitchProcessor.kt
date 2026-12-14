package com.exo.musicplayer.playback

import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Custom Media3 [AudioProcessorChain] replacing Media3's speech-oriented
 * SonicAudioProcessor with [MusicSpeedPitchProcessor] (SoundTouch-style WSOLA +
 * Kaiser-windowed sinc resampling), followed by Lucense's [ToneProcessor] and
 * any visualizer/mirror tees.
 *
 * Media3's default Sonic processor searches a single fundamental pitch period
 * (65–400 Hz AMDF), which works for speech/audiobooks but makes polyphonic
 * music (bass + vocals + drums) sound segmented, metallic, and warbly when
 * slowed down. Replacing it here keeps seek bar timing, lyrics sync, and
 * crossfade scheduling exact via [getMediaDuration].
 */
@UnstableApi
class MusicAudioProcessorChain(
    private val speedPitch: MusicSpeedPitchProcessor,
    private val tone: ToneProcessor,
    private val tees: List<AudioProcessor>
) : AudioProcessorChain {

    private val processors: Array<AudioProcessor> =
        arrayOf<AudioProcessor>(speedPitch, tone) + tees

    @Volatile
    private var currentSpeed: Float = 1f

    override fun getAudioProcessors(): Array<AudioProcessor> = processors

    override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters {
        val clampedSpeed = playbackParameters.speed.coerceIn(0.25f, 4.0f)
        currentSpeed = clampedSpeed
        // Only update speed from Media3 at the exact checkpoint DefaultAudioSink snapshots
        // (mediaTimeUs, audioTrackPositionUs) so getMediaDuration() never jumps currentPosition
        // ahead of the track duration (which broke high-speed presets like Nightcore mid-song).
        speedPitch.setSpeed(clampedSpeed)
        return if (clampedSpeed == playbackParameters.speed) {
            playbackParameters
        } else {
            PlaybackParameters(clampedSpeed, playbackParameters.pitch)
        }
    }

    override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean): Boolean = false

    override fun getMediaDuration(playoutDuration: Long): Long {
        val speed = currentSpeed
        if (abs(speed - 1f) < 1e-4f) return playoutDuration
        return (playoutDuration.toDouble() * speed.toDouble()).roundToLong()
    }

    override fun getSkippedOutputFrameCount(): Long = 0L
}

/**
 * Music-grade tempo & pitch processor for Android ExoPlayer.
 *
 * Splits `(speed, pitch)` into:
 * 1. [MusicTimeStretcher] with `factor = speed / pitch` — SoundTouch-style WSOLA
 *    (45–100 ms sequences, 12 ms Hann crossfades, normalized stereo cross-correlation).
 *    Completely bypassed when `speed == pitch` (e.g. Nightcore), and only stretches
 *    by ~7–8% on Slowed / Slowed + reverb.
 * 2. [MusicStreamingResampler] with `step = pitch` — 64-tap, 1024-phase Kaiser-windowed
 *    sinc resampler with automatic anti-aliasing low-pass when `step > 1`.
 *
 * When `speed == 1` and `pitch == 1`, passes buffers straight through with zero
 * conversion and zero latency. Changing sliders mid-song takes effect on the next
 * audio buffer without tearing down the AudioTrack.
 */
@UnstableApi
class MusicSpeedPitchProcessor : BaseAudioProcessor() {

    private data class Params(val speed: Float = 1f, val pitch: Float = 1f)

    @Volatile
    private var target = Params()

    private var sampleRate: Int = 44_100
    private var channels: Int = 2
    private var inputEncoding: Int = C.ENCODING_PCM_16BIT
    private var stretcherRate: Int = 0
    private var stretcherChannels: Int = 0
    private var resamplerChannels: Int = 0

    private var stretcher: MusicTimeStretcher? = null
    private var resampler: MusicStreamingResampler? = null

    private var inScratch = FloatArray(0)
    private var flushSilence = FloatArray(0)
    // AudioProcessingPipeline calls downstream processors' queueEndOfStream() on EVERY
    // processData() pass once an upstream processor (e.g. DefaultAudioSink's
    // TrimmingAudioProcessor on AAC/MP3 files) has ended. BaseAudioProcessor does NOT
    // guard onQueueEndOfStream() against repeated calls — without this flag, Nightcore
    // (where WSOLA is bypassed and the resampler always outputs drained tail frames)
    // re-emitted silence on every pass forever, stalling drainToEndOfStream() permanently.
    private var eosDrained = false

    fun setParameters(speed: Float, pitch: Float) {
        target = Params(
            speed = speed.coerceIn(0.25f, 4.0f),
            pitch = pitch.coerceIn(0.25f, 4.0f)
        )
    }

    fun setSpeed(speed: Float) {
        val cur = target
        target = cur.copy(speed = speed.coerceIn(0.25f, 4.0f))
    }

    fun setPitch(pitch: Float) {
        val cur = target
        target = cur.copy(pitch = pitch.coerceIn(0.25f, 4.0f))
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        if (inputAudioFormat.channelCount <= 0) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        // Always output 32-bit float into ToneProcessor so EQ, CharacterFX, and Freeverb
        // operate in full float precision without intermediate 16-bit re-quantization,
        // while ToneProcessor converts cleanly to 16-bit PCM for rock-solid AudioTrack output.
        return AudioFormat(inputAudioFormat.sampleRate, inputAudioFormat.channelCount, C.ENCODING_PCM_FLOAT)
    }

    override fun onFlush() {
        eosDrained = false
        sampleRate = inputAudioFormat.sampleRate.takeIf { it > 0 } ?: 44_100
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        inputEncoding = inputAudioFormat.encoding
        // Reuse existing DSP instances across flushes when format is unchanged so we
        // never re-allocate buffers or recompute the 65,600-tap sinc kernel on the audio thread.
        if (channels <= 2) {
            if (stretcher == null || stretcherRate != sampleRate || stretcherChannels != channels) {
                stretcher = MusicTimeStretcher(sampleRate, channels)
                stretcherRate = sampleRate
                stretcherChannels = channels
            } else {
                stretcher?.resetIfDirty()
            }
        } else {
            stretcher = null
            stretcherChannels = 0
        }
        if (resampler == null || resamplerChannels != channels) {
            resampler = MusicStreamingResampler(channels)
            resamplerChannels = channels
        } else {
            resampler?.resetIfDirty()
        }
    }

    override fun onReset() {
        eosDrained = false
        stretcher = null
        resampler = null
        stretcherRate = 0
        stretcherChannels = 0
        resamplerChannels = 0
        inScratch = FloatArray(0)
        flushSilence = FloatArray(0)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return

        val ch = channels
        val bytesPerSample = if (inputEncoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val sampleCount = bytes / bytesPerSample
        val frames = sampleCount / ch
        if (frames <= 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }

        val params = target
        val speed = params.speed
        val pitch = params.pitch
        val passthrough = abs(speed - 1f) < EPS && abs(pitch - 1f) < EPS
        inputBuffer.order(ByteOrder.nativeOrder())

        if (passthrough) {
            stretcher?.resetIfDirty()
            resampler?.resetIfDirty()
            if (inputEncoding == C.ENCODING_PCM_FLOAT) {
                val out = replaceOutputBuffer(bytes)
                out.put(inputBuffer)
                out.flip()
            } else {
                val out = replaceOutputBuffer(sampleCount * 4)
                for (i in 0 until sampleCount) {
                    out.putFloat(inputBuffer.getShort() / 32_768f)
                }
                out.flip()
            }
            return
        }

        if (inScratch.size < sampleCount) {
            inScratch = FloatArray(sampleCount)
        }
        if (inputEncoding == C.ENCODING_PCM_FLOAT) {
            for (i in 0 until sampleCount) {
                val v = inputBuffer.getFloat()
                inScratch[i] = if (v.isFinite()) v else 0f
            }
        } else {
            for (i in 0 until sampleCount) inScratch[i] = inputBuffer.getShort() / 32_768f
        }

        val processed = processFrames(inScratch, frames, speed, pitch)
        writeFloatOutput(processed.data, processed.sampleCount)
    }

    override fun onQueueEndOfStream() {
        if (eosDrained) return
        eosDrained = true
        val params = target
        val speed = params.speed
        val pitch = params.pitch
        val passthrough = abs(speed - 1f) < EPS && abs(pitch - 1f) < EPS
        if (passthrough) return
        val stretcherPending = stretcher?.hasPending() == true
        val resamplerDirty = resampler?.isDirty() == true
        if (!stretcherPending && !resamplerDirty) return

        // Only drain what is actually buffered: WSOLA holds up to ~45 ms, while the
        // resampler alone (e.g. Nightcore, where WSOLA is bypassed) holds only HALF
        // (32 frames ≈ 0.7 ms). Never inject 45 ms of silence during mid-song transitions.
        val tailFrames = if (stretcherPending) {
            (sampleRate * 0.045).toInt().coerceAtLeast(64)
        } else {
            MusicStreamingResampler.drainFrames(pitch.toDouble())
        }
        val tailSamples = tailFrames * channels
        if (flushSilence.size < tailSamples) flushSilence = FloatArray(tailSamples)
        flushSilence.fill(0f, 0, tailSamples)
        val drained = processFrames(flushSilence, tailFrames, speed, pitch)
        // Clear internal delay lines now that the tail has been emitted so nothing remains pending.
        stretcher?.resetIfDirty()
        resampler?.resetIfDirty()
        if (drained.sampleCount > 0) {
            writeFloatOutput(drained.data, drained.sampleCount)
        }
    }

    private fun processFrames(
        samples: FloatArray,
        frames: Int,
        speed: Float,
        pitch: Float
    ): FloatSlice {
        val ch = channels
        val stretchFactor = (speed / pitch).coerceIn(0.25f, 4.0f)

        // Step 1: Time-stretch only the mismatch between speed and pitch.
        // For pure tape-style speed+pitch (e.g. Nightcore), stretchFactor == 1.0 -> bypassed!
        val afterStretch: FloatSlice = if (abs(stretchFactor - 1f) < STRETCH_BYPASS_EPS || stretcher == null) {
            stretcher?.resetIfDirty()
            FloatSlice(samples, frames * ch)
        } else {
            val s = stretcher!!
            s.factor = stretchFactor
            val count = s.process(samples, frames * ch)
            FloatSlice(s.outputBuffer, count)
        }

        val stretchedFrames = afterStretch.sampleCount / ch
        if (stretchedFrames <= 0) return FloatSlice(afterStretch.data, 0)

        // Step 2: Resample by pitch ratio (Kaiser-windowed sinc).
        val resampleStep = if (stretcher == null) speed.toDouble() else pitch.toDouble()
        if (abs(resampleStep - 1.0) < EPS) {
            resampler?.resetIfDirty()
            return afterStretch
        }
        val r = resampler ?: MusicStreamingResampler(ch).also { resampler = it }
        val outCount = r.process(afterStretch.data, stretchedFrames, resampleStep)
        return FloatSlice(r.outputBuffer, outCount)
    }

    private fun writeFloatOutput(samples: FloatArray, sampleCount: Int) {
        if (sampleCount <= 0) return
        val out = replaceOutputBuffer(sampleCount * 4)
        for (i in 0 until sampleCount) {
            val s = samples[i]
            out.putFloat(if (s.isFinite()) softLimit(s) else 0f)
        }
        out.flip()
    }

    /** Soft knee above 0.96 catches inter-sample sinc overshoots without altering normal levels. */
    private fun softLimit(x: Float): Float {
        if (!x.isFinite()) return 0f
        val m = abs(x)
        if (m <= LIMIT_KNEE) return x
        return sign(x) * (LIMIT_KNEE + (1f - LIMIT_KNEE) * tanh((m - LIMIT_KNEE) / (1f - LIMIT_KNEE)))
    }

    private class FloatSlice(val data: FloatArray, val sampleCount: Int)

    companion object {
        private const val EPS = 1e-4f
        private const val STRETCH_BYPASS_EPS = 4e-3f
        private const val LIMIT_KNEE = 0.96f

        /** Precomputes the Kaiser window table off the playback thread. */
        fun warmUp() = MusicStreamingResampler.warmUp()
    }
}

/**
 * SoundTouch-style WSOLA time-stretcher supporting mono and stereo interleaved floats.
 * Preserves almost every sample untouched apart from a 12 ms phase-aligned Hann crossfade.
 */
internal class MusicTimeStretcher(
    private val sampleRate: Int = 44_100,
    private val channels: Int = 2
) {
    var factor: Float = 1f

    // 18 ms overlap + 28 ms search window spans full 35–60 Hz 808 sub-bass cycles
    // so phase-matched joins never cancel bass or warble on slowed trap/hyperpop.
    private val overlap = frames(18.0).coerceAtLeast(16)
    private val previous = FloatArray(overlap * channels)
    private var pending = FloatArray(0)
    private var pendingSamples = 0
    var outputBuffer = FloatArray(0)
        private set

    private var primed = false
    private var skipCarry = 0.0
    private var readOffset = 0

    private val fade = FloatArray(overlap) { i ->
        (0.5 - 0.5 * cos(PI * (i + 0.5) / overlap)).toFloat()
    }

    private fun frames(ms: Double) = (sampleRate * ms / 1000.0).toInt()

    /** 112 ms sequences at 0.5x down to 54 ms at 2.0x. */
    private fun sequenceFrames(f: Float) =
        frames(112.0 - (f.coerceIn(0.5f, 2f) - 0.5) / 1.5 * 58.0).coerceAtLeast(overlap * 2 + 8)

    /** Search window: 28 ms at 0.5x down to 18 ms at 2.0x. */
    private fun seekFrames(f: Float) =
        frames(28.0 - (f.coerceIn(0.5f, 2f) - 0.5) / 1.5 * 10.0).coerceAtLeast(8)

    fun hasPending(): Boolean = primed || pendingSamples > 0

    fun resetIfDirty() {
        if (!primed && pendingSamples == 0) return
        pendingSamples = 0
        primed = false
        skipCarry = 0.0
        readOffset = 0
        previous.fill(0f)
    }

    /** Processes [inputSamples] floats from [input], writing to [outputBuffer] and returning sample count. */
    fun process(input: FloatArray, inputSamples: Int): Int {
        val ch = channels
        val f = factor
        if (pending.size < pendingSamples + inputSamples) {
            pending = pending.copyOf(maxOf(pendingSamples + inputSamples, pending.size * 2, 4096))
        }
        System.arraycopy(input, 0, pending, pendingSamples, inputSamples)
        pendingSamples += inputSamples

        val sequence = sequenceFrames(f)
        val seek = seekFrames(f)
        val halfSeek = seek / 2
        val body = sequence - 2 * overlap
        val advance = f.toDouble() * (sequence - overlap)

        var written = 0
        while (true) {
            val minSearch = (readOffset - halfSeek).coerceAtLeast(0)
            val maxSearch = minSearch + seek
            if ((maxSearch + sequence) * ch > pendingSamples) break

            val start = if (primed) {
                minSearch + bestOffset(minSearch, seek)
            } else {
                readOffset
            }

            val needed = written + (sequence - overlap) * ch
            if (outputBuffer.size < needed) {
                outputBuffer = outputBuffer.copyOf(maxOf(needed, outputBuffer.size * 2, 4096))
            }

            // Phase-matched Hann crossfade from the held-back end of the previous sequence.
            for (i in 0 until overlap) {
                val w = if (primed) fade[i] else 1f
                val invW = 1f - w
                val prevBase = i * ch
                val srcBase = (start + i) * ch
                for (c in 0 until ch) {
                    outputBuffer[written++] = previous[prevBase + c] * invW + pending[srcBase + c] * w
                }
            }

            // Middle of the sequence copied verbatim.
            val bodySamples = body * ch
            System.arraycopy(pending, (start + overlap) * ch, outputBuffer, written, bodySamples)
            written += bodySamples

            // Hold back the final overlap stretch for the next join.
            System.arraycopy(pending, (start + sequence - overlap) * ch, previous, 0, overlap * ch)
            primed = true

            skipCarry += advance
            val skip = skipCarry.toInt()
            skipCarry -= skip
            readOffset += skip
        }

        val keepFromFrames = (readOffset - halfSeek).coerceIn(0, pendingSamples / ch)
        if (keepFromFrames > 0) {
            val keepFrom = keepFromFrames * ch
            System.arraycopy(pending, keepFrom, pending, 0, pendingSamples - keepFrom)
            pendingSamples -= keepFrom
            readOffset -= keepFromFrames
        }
        return written
    }

    private fun bestOffset(base: Int, seek: Int): Int {
        var best = 0
        var bestScore = Double.NEGATIVE_INFINITY
        var offset = 0
        while (offset < seek) {
            val score = similarity(base + offset, stepFrames = 2)
            if (score > bestScore) {
                bestScore = score
                best = offset
            }
            offset += 4
        }
        val coarse = best
        bestScore = similarity(base + coarse, stepFrames = 1)
        for (fine in (coarse - 3)..(coarse + 3)) {
            if (fine == coarse || fine < 0 || fine >= seek) continue
            val score = similarity(base + fine, stepFrames = 1)
            if (score > bestScore) {
                bestScore = score
                best = fine
            }
        }
        return best
    }

    private fun similarity(startFrame: Int, stepFrames: Int): Double {
        var correlation = 0.0
        var energy = 0.0
        val ch = channels
        val from = startFrame * ch
        var frame = 0
        while (frame < overlap) {
            val pIdx = frame * ch
            val sIdx = from + pIdx
            for (c in 0 until ch) {
                val sample = pending[sIdx + c].toDouble()
                correlation += previous[pIdx + c] * sample
                energy += sample * sample
            }
            frame += stepFrames
        }
        return correlation / sqrt(energy + 1e-12)
    }
}

/**
 * Streaming Kaiser-windowed sinc resampler (64 taps, 1024 phases) matching
 * Desktop Lucense's `StreamingResampler`, writing into a reusable [outputBuffer]
 * so the Android audio thread allocates zero garbage per callback.
 */
internal class MusicStreamingResampler(private val channels: Int) {

    private var carry = FloatArray(channels * TAPS * 2)
    private var carryFrames = 0
    private var position = 0.0
    private var dirty = false

    private var joined = FloatArray(0)
    var outputBuffer = FloatArray(0)
        private set

    private var kernelBucket = -1
    private var kernel: FloatArray = UNITY_KERNEL

    init {
        reset()
    }

    fun reset() {
        carryFrames = HALF - 1
        if (carry.size < carryFrames * channels) carry = FloatArray(carryFrames * channels)
        carry.fill(0f, 0, carryFrames * channels)
        position = (HALF - 1).toDouble()
        dirty = false
    }

    fun isDirty(): Boolean = dirty

    fun resetIfDirty() {
        if (dirty) reset()
    }

    fun process(input: FloatArray, frames: Int, step: Double): Int {
        if (frames <= 0 || !step.isFinite() || step <= 0.0) return 0
        dirty = true
        val ch = channels
        val bucket = cutoffBucketFor(step)
        if (bucket != kernelBucket) {
            kernelBucket = bucket
            kernel = kernelForBucket(bucket)
        }
        val activeKernel = kernel
        val unity = bucket == UNITY_BUCKET

        val total = carryFrames + frames
        if (joined.size < total * ch) joined = FloatArray(total * ch)
        System.arraycopy(carry, 0, joined, 0, carryFrames * ch)
        System.arraycopy(input, 0, joined, carryFrames * ch, frames * ch)

        val capacity = ((((total - position) / step).toInt() + 2).coerceAtLeast(0)) * ch
        if (outputBuffer.size < capacity) outputBuffer = FloatArray(capacity)

        var p = position
        var produced = 0
        while (true) {
            val i = p.toInt()
            if (i < HALF - 1 || i + HALF >= total || (produced + 1) * ch > outputBuffer.size) break
            val phase = (p - i) * PHASES
            if (phase == 0.0 && unity) {
                System.arraycopy(joined, i * ch, outputBuffer, produced * ch, ch)
            } else {
                val row = phase.toInt().coerceIn(0, PHASES - 1)
                val mix = (phase - row).toFloat().coerceIn(0f, 1f)
                val a = row * TAPS
                val b = a + TAPS
                val first = (i - HALF + 1) * ch
                for (c in 0 until ch) {
                    var sum = 0f
                    var at = first + c
                    for (k in 0 until TAPS) {
                        val weight = activeKernel[a + k] + (activeKernel[b + k] - activeKernel[a + k]) * mix
                        sum += joined[at] * weight
                        at += ch
                    }
                    outputBuffer[produced * ch + c] = sum
                }
            }
            produced++
            p += step
        }

        val keepFrom = (p.toInt() - HALF + 1).coerceIn(0, total)
        carryFrames = total - keepFrom
        if (carry.size < carryFrames * ch) carry = FloatArray(carryFrames * ch)
        System.arraycopy(joined, keepFrom * ch, carry, 0, carryFrames * ch)
        position = p - keepFrom

        return produced * ch
    }

    companion object {
        private const val HALF = 32
        private const val TAPS = HALF * 2
        // 256 phases with linear interpolation stays below -106 dB error (well below 16-bit PCM's
        // -96 dB floor), cuts kernel memory 4x so it stays in L1/L2 cache on ARM64, and builds 4x faster.
        private const val PHASES = 256
        private const val BETA = 7.5
        private const val UNITY_BUCKET = 50

        /** Minimal tail needed to flush the resampler's HALF-frame filter latency cleanly. */
        fun drainFrames(step: Double): Int = ((HALF + 4) * step.coerceAtLeast(1.0)).roundToInt().coerceAtLeast(HALF + 4)

        private val WINDOW: DoubleArray by lazy {
            val norm = besselI0(BETA)
            DoubleArray((PHASES + 1) * TAPS) { index ->
                val x = index % TAPS - (HALF - 1) - (index / TAPS).toDouble() / PHASES
                val along = x / HALF
                if (abs(along) >= 1.0) 0.0 else besselI0(BETA * sqrt(1.0 - along * along)) / norm
            }
        }

        private val UNITY_KERNEL: FloatArray by lazy {
            FloatArray((PHASES + 1) * TAPS).also { buildKernel(1.0, it) }
        }

        /** Shared cache of quantized anti-aliasing kernels (2% cutoff steps) so preset/pitch changes never stall the audio thread. */
        private val KERNEL_CACHE = ConcurrentHashMap<Int, FloatArray>()

        private fun cutoffBucketFor(step: Double): Int {
            if (step <= 1.0) return UNITY_BUCKET
            return ((0.92 / step) * UNITY_BUCKET).toInt().coerceIn(8, UNITY_BUCKET - 1)
        }

        private fun kernelForBucket(bucket: Int): FloatArray {
            if (bucket >= UNITY_BUCKET) return UNITY_KERNEL
            return KERNEL_CACHE.computeIfAbsent(bucket) { b ->
                val cutoff = b.toDouble() / UNITY_BUCKET
                FloatArray((PHASES + 1) * TAPS).also { buildKernel(cutoff, it) }
            }
        }

        private fun buildKernel(cutoff: Double, dest: FloatArray) {
            val window = WINDOW
            val turn = PI * cutoff
            val cosTurn = cos(turn)
            val sinTurn = sin(turn)
            for (row in 0..PHASES) {
                val fraction = row.toDouble() / PHASES
                val start = row * TAPS
                val firstX = -(HALF - 1) - fraction
                var s = sin(turn * firstX)
                var c = cos(turn * firstX)
                var sum = 0.0
                for (k in 0 until TAPS) {
                    val x = firstX + k
                    val sinc = if (abs(x) < 1e-9) cutoff else s / (PI * x)
                    val value = sinc * window[start + k]
                    dest[start + k] = value.toFloat()
                    sum += value
                    val next = s * cosTurn + c * sinTurn
                    c = c * cosTurn - s * sinTurn
                    s = next
                }
                if (sum != 0.0) {
                    for (k in 0 until TAPS) dest[start + k] = (dest[start + k] / sum).toFloat()
                }
            }
        }

        fun warmUp() {
            UNITY_KERNEL.size
            // Pre-build anti-aliasing kernels for Nightcore (+4.54 st ≈ 1.30x) and Sped up (+1.5 st ≈ 1.09x)
            // off the playback thread so selecting them mid-song has zero audio-thread stall.
            kernelForBucket(cutoffBucketFor(1.299843))
            kernelForBucket(cutoffBucketFor(1.090508))
        }

        private fun besselI0(x: Double): Double {
            var sum = 1.0
            var term = 1.0
            val half = x / 2.0
            var k = 1
            while (term > 1e-12 * sum) {
                term *= (half / k) * (half / k)
                sum += term
                k++
            }
            return sum
        }
    }
}
