package com.exo.musicplayer.playback

import com.exo.musicplayer.data.audio.CharacterFx
import com.exo.musicplayer.data.audio.DspStemSplitter
import com.exo.musicplayer.data.audio.StemMixState
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Ten-band equalizer, loudness levelling, character FX, and Jezar's Freeverb
 * reverb inside the Android player.
 *
 * Uses the exact same RBJ peaking EQ filters and studio-grade Freeverb
 * (20 ms pre-delay, 180 Hz bass high-pass, four Dattorro input diffusers,
 * eight stereo damped combs, four all-passes, 20 ms parameter glide) as
 * Desktop Lucense — replacing Android's hardware EnvironmentalReverb, which
 * varies wildly across OEMs and sounds metallic/hollow on bass-heavy music.
 *
 * Settings arrive from the main thread and are picked up at the start of the
 * next buffer; filter & reverb state is preserved so dragging sliders never clicks.
 */
@UnstableApi
class ToneProcessor : BaseAudioProcessor() {

    private class Settings(
        val enabled: Boolean,
        val gains: FloatArray,
        val level: Float,
        val drive: Float,
        val lofi: Float,
        val tremolo: Float,
        val rotate: Float,
        val echo: Float,
        val reverbEnabled: Boolean,
        val reverbDecay: Float,
        val reverbAmount: Float,
        val stemMix: StemMixState,
        val externalStemsActive: Boolean
    )

    private val incoming = AtomicReference<Settings?>(
        Settings(false, FloatArray(BANDS.size), 1f, 0f, 0f, 0f, 0f, 0f, false, 0.83f, 0.4f, StemMixState(), false)
    )
    private var enabled = false
    private var gains = FloatArray(BANDS.size)
    private var level = 1f
    private var reverbEnabled = false
    private var reverbDecay = 0.83f
    private var reverbAmount = 0.4f
    private var stemMix = StemMixState()
    private var externalStemsActive = false

    /** Distortion, lo-fi, tremolo, 8D and echo, with what each remembers between buffers. */
    private val character = CharacterFx()
    private var reverb: AndroidFreeverb? = null
    private var stemSplitter: DspStemSplitter? = null
    private var stemSplitterRate = 0

    private var sampleRate = 44_100
    private var channels = 2
    private var inputEncoding = C.ENCODING_PCM_16BIT
    private var reverbSampleRate = 0

    private val b0 = DoubleArray(BANDS.size)
    private val b1 = DoubleArray(BANDS.size)
    private val b2 = DoubleArray(BANDS.size)
    private val a1 = DoubleArray(BANDS.size)
    private val a2 = DoubleArray(BANDS.size)
    private var z1 = DoubleArray(BANDS.size * 2)
    private var z2 = DoubleArray(BANDS.size * 2)
    private var scratch = FloatArray(0)

    /** Called from any thread; heard from the next buffer on. */
    fun set(
        eqEnabled: Boolean,
        eqGains: List<Float>,
        levelGain: Float,
        distortion: Float = 0f,
        lofi: Float = 0f,
        tremolo: Float = 0f,
        rotate: Float = 0f,
        echo: Float = 0f,
        reverbOn: Boolean = false,
        reverbRoom: ReverbRoom = ReverbRoom.HALL,
        reverbMix: Float = 0.4f,
        stemMix: StemMixState = StemMixState(),
        externalStemsActive: Boolean = false
    ) {
        val decay = when (reverbRoom) {
            ReverbRoom.ROOM -> 0.55f
            ReverbRoom.PLATE -> 0.72f
            ReverbRoom.HALL -> 0.83f
            ReverbRoom.CATHEDRAL -> 0.92f
        }
        incoming.set(
            Settings(
                eqEnabled,
                FloatArray(BANDS.size) { eqGains.getOrElse(it) { 0f }.coerceIn(-12f, 12f) },
                levelGain.coerceIn(0.05f, 4f),
                distortion.coerceIn(0f, 1f),
                lofi.coerceIn(0f, 1f),
                tremolo.coerceIn(0f, 1f),
                rotate.coerceIn(0f, 1f),
                echo.coerceIn(0f, 1f),
                reverbOn,
                decay,
                reverbMix.coerceIn(0f, 1f),
                stemMix,
                externalStemsActive
            )
        )
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        // Accept 32-bit float from MusicSpeedPitchProcessor (or 16-bit PCM directly)
        // and output universally supported 16-bit PCM to AudioTrack & downstream taps.
        return AudioFormat(inputAudioFormat.sampleRate, inputAudioFormat.channelCount, C.ENCODING_PCM_16BIT)
    }

    override fun onFlush() {
        sampleRate = inputAudioFormat.sampleRate.takeIf { it > 0 } ?: 44_100
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        inputEncoding = inputAudioFormat.encoding
        if (z1.size != BANDS.size * channels) {
            z1 = DoubleArray(BANDS.size * channels)
            z2 = DoubleArray(BANDS.size * channels)
        } else {
            z1.fill(0.0)
            z2.fill(0.0)
        }
        character.reset()
        if (stemSplitter == null || stemSplitterRate != sampleRate) {
            stemSplitter = DspStemSplitter(sampleRate)
            stemSplitterRate = sampleRate
        } else {
            stemSplitter?.reset()
        }
        if (reverb == null || reverbSampleRate != sampleRate) {
            reverb = AndroidFreeverb(sampleRate)
            reverbSampleRate = sampleRate
        } else {
            reverb?.reset()
        }
        reverb?.let {
            it.enabled = reverbEnabled
            it.decay = reverbDecay
            it.mix = reverbAmount
        }
        design()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        incoming.getAndSet(null)?.let {
            enabled = it.enabled
            gains = it.gains
            level = it.level
            character.drive = it.drive
            character.lofi = it.lofi
            character.tremolo = it.tremolo
            character.rotate = it.rotate
            character.echo = it.echo
            reverbEnabled = it.reverbEnabled
            reverbDecay = it.reverbDecay
            reverbAmount = it.reverbAmount
            stemMix = it.stemMix
            externalStemsActive = it.externalStemsActive
            reverb?.let { rv ->
                rv.enabled = reverbEnabled
                rv.decay = reverbDecay
                rv.mix = reverbAmount
            }
            design()
        }
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return

        inputBuffer.order(ByteOrder.nativeOrder())
        val isFloatIn = inputEncoding == C.ENCODING_PCM_FLOAT
        val count = if (isFloatIn) bytes / 4 else bytes / 2
        if (count <= 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }

        val output = replaceOutputBuffer(count * 2)
        val reverbActive = reverbEnabled && reverbAmount > 0.001f
        val dspStemsActive = !externalStemsActive && !stemMix.isUnityFor(false)
        val untouched = !enabled && abs(level - 1f) < 0.001f && !character.active && !reverbActive && !dspStemsActive
        if (untouched) {
            reverb?.markOff()
            if (!isFloatIn) {
                output.put(inputBuffer)
            } else {
                for (i in 0 until count) {
                    val s = inputBuffer.getFloat()
                    val clamped = if (s.isFinite()) (s * 32_768f).roundToInt().coerceIn(-32_768, 32_767) else 0
                    output.putShort(clamped.toShort())
                }
            }
            output.flip()
            return
        }

        if (scratch.size < count) scratch = FloatArray(count)
        if (isFloatIn) {
            for (i in 0 until count) {
                val s = inputBuffer.getFloat()
                scratch[i] = if (s.isFinite()) s else 0f
            }
        } else {
            for (i in 0 until count) scratch[i] = inputBuffer.getShort() / 32_768f
        }
        process(scratch, count)
        for (i in 0 until count) {
            val s = scratch[i]
            val sample = if (s.isFinite()) (s * 32_767f).coerceIn(-32_768f, 32_767f).roundToInt() else 0
            output.putShort(sample.toShort())
        }
        output.flip()
    }

    private fun process(buffer: FloatArray, count: Int) {
        var raised = false
        if (!externalStemsActive && !stemMix.isUnityFor(false)) {
            val splitter = stemSplitter ?: DspStemSplitter(sampleRate).also {
                stemSplitter = it
                stemSplitterRate = sampleRate
            }
            splitter.process(buffer, count, channels, stemMix)
            raised = true
        }
        raised = shape(buffer, count) || raised
        if (character.active) {
            val slice = if (buffer.size == count) buffer else buffer.copyOf(count)
            character.process(slice, channels, sampleRate)
            if (slice !== buffer) System.arraycopy(slice, 0, buffer, 0, count)
            raised = true
        }
        if (reverbEnabled && reverbAmount > 0.001f) {
            val rv = reverb ?: AndroidFreeverb(sampleRate).also {
                reverb = it
                reverbSampleRate = sampleRate
            }
            rv.enabled = true
            rv.decay = reverbDecay
            rv.mix = reverbAmount
            rv.process(buffer, count, channels)
            raised = true
        } else {
            reverb?.markOff()
        }
        if (raised) {
            for (i in 0 until count) {
                val x = buffer[i]
                if (!x.isFinite()) {
                    buffer[i] = 0f
                    continue
                }
                val magnitude = abs(x)
                if (magnitude > KNEE) {
                    buffer[i] = sign(x) * (KNEE + (1f - KNEE) * tanh((magnitude - KNEE) / (1f - KNEE)))
                }
            }
        }
    }

    private fun shape(buffer: FloatArray, count: Int): Boolean {
        var raised = level > 1.001f
        if (abs(level - 1f) >= 0.001f) {
            for (i in 0 until count) buffer[i] *= level
        }
        if (enabled) {
            for (band in BANDS.indices) {
                if (abs(gains[band]) < 0.05f) continue
                if (gains[band] > 0f) raised = true
                val c0 = b0[band]
                val c1 = b1[band]
                val c2 = b2[band]
                val d1 = a1[band]
                val d2 = a2[band]
                var i = 0
                while (i + channels - 1 < count) {
                    for (channel in 0 until channels) {
                        val k = band * channels + channel
                        val x = buffer[i + channel].toDouble()
                        var y = c0 * x + z1[k]
                        var nextZ1 = c1 * x - d1 * y + z2[k]
                        var nextZ2 = c2 * x - d2 * y
                        if (!y.isFinite() || !nextZ1.isFinite() || !nextZ2.isFinite()) {
                            y = x
                            nextZ1 = 0.0
                            nextZ2 = 0.0
                        }
                        z1[k] = nextZ1
                        z2[k] = nextZ2
                        buffer[i + channel] = y.toFloat()
                    }
                    i += channels
                }
            }
        }
        return raised
    }

    /** RBJ cookbook peaking filters, as on Windows. */
    private fun design() {
        for (band in BANDS.indices) {
            val amplitude = 10.0.pow(gains[band] / 40.0)
            // A band at or past Nyquist would be unstable; it is left flat.
            val frequency = BANDS[band].coerceAtMost(sampleRate * 0.45)
            val w0 = 2.0 * PI * frequency / sampleRate
            val alpha = sin(w0) / (2.0 * Q)
            val cosine = cos(w0)
            val a0 = 1.0 + alpha / amplitude
            b0[band] = (1.0 + alpha * amplitude) / a0
            b1[band] = -2.0 * cosine / a0
            b2[band] = (1.0 - alpha * amplitude) / a0
            a1[band] = -2.0 * cosine / a0
            a2[band] = (1.0 - alpha / amplitude) / a0
        }
    }

    override fun onReset() {
        z1.fill(0.0)
        z2.fill(0.0)
        reverb?.reset()
    }

    companion object {
        val BANDS = doubleArrayOf(31.0, 62.0, 125.0, 250.0, 500.0, 1_000.0, 2_000.0, 4_000.0, 8_000.0, 16_000.0)
        val LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
        private const val Q = 1.41
        private const val KNEE = 0.92f
    }
}

/**
 * Jezar's Freeverb with 20 ms pre-delay, 180 Hz input high-pass (keeps 808
 * sub-bass clean and tight), and four Dattorro input diffusers — identical to
 * Desktop Lucense's `Reverb`, with zero per-buffer allocations.
 */
internal class AndroidFreeverb(sampleRate: Int = 44_100) {

    var enabled: Boolean = false
    var mix: Float = 0.35f
    var decay: Float = 0.83f

    private val scale = sampleRate / 44_100.0
    private fun tuned(samples: Int) = (samples * scale).roundToInt().coerceAtLeast(1)

    private val combLeft = Array(COMBS.size) { FloatArray(tuned(COMBS[it])) }
    private val combRight = Array(COMBS.size) { FloatArray(tuned(COMBS[it] + SPREAD)) }
    private val combAtLeft = IntArray(COMBS.size)
    private val combAtRight = IntArray(COMBS.size)
    private val combLowLeft = FloatArray(COMBS.size)
    private val combLowRight = FloatArray(COMBS.size)

    private val passLeft = Array(PASSES.size) { FloatArray(tuned(PASSES[it])) }
    private val passRight = Array(PASSES.size) { FloatArray(tuned(PASSES[it] + SPREAD)) }
    private val passAtLeft = IntArray(PASSES.size)
    private val passAtRight = IntArray(PASSES.size)

    private val preDelay = FloatArray(tuned(PRE_DELAY_SAMPLES))
    private var preDelayAt = 0

    private val diffusers = Array(DIFFUSERS.size) { FloatArray(tuned(DIFFUSERS[it])) }
    private val diffuserAt = IntArray(DIFFUSERS.size)

    private val highPass = (1.0 / (1.0 + 2.0 * PI * HIGH_PASS_HZ / sampleRate)).toFloat()
    private var highPassIn = 0f
    private var highPassOut = 0f

    private val glide = (1.0 - exp(-1.0 / (GLIDE_SECONDS * sampleRate))).toFloat()
    private var feedback = 0f
    private var wet = 0f
    private var dry = 1f
    private var settled = false
    private var wasOn = false

    fun markOff() {
        wasOn = false
    }

    fun reset() {
        combLeft.forEach { it.fill(0f) }
        combRight.forEach { it.fill(0f) }
        passLeft.forEach { it.fill(0f) }
        passRight.forEach { it.fill(0f) }
        preDelay.fill(0f)
        diffusers.forEach { it.fill(0f) }
        diffuserAt.fill(0)
        combAtLeft.fill(0); combAtRight.fill(0)
        combLowLeft.fill(0f); combLowRight.fill(0f)
        passAtLeft.fill(0); passAtRight.fill(0)
        preDelayAt = 0
        highPassIn = 0f
        highPassOut = 0f
        settled = false
    }

    fun process(buffer: FloatArray, count: Int, channels: Int) {
        if (!enabled || mix <= 0.001f || channels <= 0) {
            wasOn = false
            return
        }
        if (!wasOn) {
            reset()
            wasOn = true
        }
        val amount = mix.coerceIn(0f, 1f)
        val targetFeedback = feedbackFor(decay)
        val targetWet = amount * WET_SCALE
        val targetDry = 1f - DRY_DIP * amount
        if (!settled) {
            feedback = targetFeedback
            wet = targetWet
            dry = targetDry
            settled = true
        }

        var i = 0
        while (i + channels - 1 < count) {
            feedback += (targetFeedback - feedback) * glide
            wet += (targetWet - wet) * glide
            dry += (targetDry - dry) * glide

            val left = buffer[i]
            val right = if (channels > 1) buffer[i + 1] else left

            val mono = (left + right) * INPUT_GAIN
            highPassOut = highPass * (highPassOut + mono - highPassIn)
            highPassIn = mono
            if (highPassOut > -DENORMAL && highPassOut < DENORMAL) highPassOut = 0f

            var delayed = preDelay[preDelayAt]
            preDelay[preDelayAt] = highPassOut
            preDelayAt = if (preDelayAt + 1 == preDelay.size) 0 else preDelayAt + 1
            for (d in DIFFUSERS.indices) delayed = diffuse(diffusers[d], diffuserAt, d, delayed, DIFFUSION[d])

            var roomLeft = 0f
            var roomRight = 0f
            for (c in COMBS.indices) {
                roomLeft += comb(combLeft[c], combAtLeft, combLowLeft, c, delayed, feedback)
                roomRight += comb(combRight[c], combAtRight, combLowRight, c, delayed, feedback)
            }
            for (p in PASSES.indices) {
                roomLeft = allPass(passLeft[p], passAtLeft, p, roomLeft)
                roomRight = allPass(passRight[p], passAtRight, p, roomRight)
            }

            if (!roomLeft.isFinite() || !roomRight.isFinite()) {
                reset()
                wasOn = true
                roomLeft = 0f
                roomRight = 0f
            }

            if (channels == 1) {
                buffer[i] = left * dry + (roomLeft + roomRight) * 0.5f * wet
            } else {
                buffer[i] = left * dry + roomLeft * wet
                buffer[i + 1] = right * dry + roomRight * wet
            }
            i += channels
        }
    }

    private fun comb(line: FloatArray, at: IntArray, low: FloatArray, c: Int, input: Float, feedback: Float): Float {
        val index = at[c]
        val out = line[index]
        var damped = out * (1f - DAMPING) + low[c] * DAMPING
        if (damped > -DENORMAL && damped < DENORMAL) damped = 0f
        low[c] = damped
        line[index] = input + damped * feedback
        at[c] = if (index + 1 == line.size) 0 else index + 1
        return out
    }

    private fun diffuse(line: FloatArray, at: IntArray, d: Int, input: Float, gain: Float): Float {
        val index = at[d]
        val held = line[index]
        var v = input + gain * held
        if (v > -DENORMAL && v < DENORMAL) v = 0f
        line[index] = v
        at[d] = if (index + 1 == line.size) 0 else index + 1
        return held - gain * v
    }

    private fun allPass(line: FloatArray, at: IntArray, p: Int, input: Float): Float {
        val index = at[p]
        val held = line[index]
        var next = input + held * PASS_FEEDBACK
        if (next > -DENORMAL && next < DENORMAL) next = 0f
        line[index] = next
        at[p] = if (index + 1 == line.size) 0 else index + 1
        return held - input
    }

    private companion object {
        val COMBS = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        val PASSES = intArrayOf(556, 441, 341, 225)
        const val SPREAD = 23
        val DIFFUSERS = intArrayOf(210, 159, 562, 410)
        val DIFFUSION = floatArrayOf(0.75f, 0.75f, 0.625f, 0.625f)
        const val PASS_FEEDBACK = 0.5f
        const val INPUT_GAIN = 0.015f
        const val DAMPING = 0.24f
        const val PRE_DELAY_SAMPLES = 882
        const val HIGH_PASS_HZ = 180.0
        const val GLIDE_SECONDS = 0.02
        const val WET_SCALE = 1.0f
        const val DRY_DIP = 0.5f
        const val DENORMAL = 1e-15f

        fun feedbackFor(decay: Float): Float {
            val along = ((decay - 0.40f) / 0.54f).coerceIn(0f, 1f)
            val room = 0.20f + along * 0.75f
            return room * 0.28f + 0.70f
        }
    }
}
