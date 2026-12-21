package com.exo.musicplayer.desktop.audio

import com.exo.musicplayer.data.audio.StemKind
import com.exo.musicplayer.data.audio.StemMixState
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Manages the isolated `--onnx-stem-worker --cpu-only stream` subprocess running
 * **StemgenRT-5.8 Balanced** (`balanced.onnx`, ~31 MB, 5.8 ms algorithmic latency, 0% GPU)
 * for zero-wait live neural 4-stem separation during playback.
 *
 * Returns `false` from [process] whenever the model is not enabled, not ready, or the
 * worker fails so [EffectChain] transparently falls back to [DspStemSplitter].
 */
class LiveNeuralStemBridge(private val sampleRate: Int = 44_100) {

    private val lock = Any()

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var modelFile: File? = null

    @Volatile
    private var activeProcess: Process? = null
    private var stdinOut: DataOutputStream? = null
    private var stdoutIn: DataInputStream? = null
    private var activeModelPath: String? = null
    private var lastFailureAtMs: Long = 0L
    private var txBytes = ByteArray(0)
    private var rxBytes = ByteArray(0)

    /** True while the live CPU neural worker is enabled, loaded, and ready to process audio. */
    val isActive: Boolean
        get() = enabled && modelFile?.isFile == true && activeProcess?.isAlive == true

    fun configure(enabled: Boolean, modelFile: File?) {
        synchronized(lock) {
            val validFile = modelFile?.takeIf { it.isFile && it.length() > 1_000_000L }
            val pathChanged = activeModelPath != validFile?.absolutePath
            this.enabled = enabled
            this.modelFile = validFile
            if (!enabled || validFile == null) {
                closeLocked()
                return
            }
            if (pathChanged) {
                closeLocked()
                lastFailureAtMs = 0L
            }
        }
    }

    /**
     * Sends stereo interleaved PCM [buffer] through the live StemgenRT worker and returns the
     * continuous separated mix (may be slightly shorter/longer than [buffer] while priming or
     * resampling between 48 kHz and 44.1 kHz). Returns `null` if unavailable/bypassed so
     * [EffectChain] transparently falls back to [DspStemSplitter].
     */
    fun process(buffer: FloatArray, mix: StemMixState): FloatArray? {
        if (!enabled || buffer.size < 2) return null
        val frames = buffer.size / 2
        val targetV = mix.effectiveGain(StemKind.VOCALS, supportsExtended = false)
        val targetD = mix.effectiveGain(StemKind.DRUMS, supportsExtended = false)
        val targetB = mix.effectiveGain(StemKind.BASS, supportsExtended = false)
        val targetO = mix.effectiveGain(StemKind.OTHER, supportsExtended = false)

        synchronized(lock) {
            if (!enabled) return null
            if (!OnnxGpuRuntime.hasNativeRuntime()) return null
            val file = modelFile?.takeIf { it.isFile } ?: return null
            val now = System.currentTimeMillis()
            if (activeProcess?.isAlive != true && now - lastFailureAtMs < RETRY_COOLDOWN_MS) {
                return null
            }
            return try {
                val (out, ins) = ensureStartedLocked(file)
                val payloadBytes = frames * 8
                val totalBytes = 21 + payloadBytes
                if (txBytes.size < totalBytes) txBytes = ByteArray(totalBytes)
                val hdr = ByteBuffer.wrap(txBytes, 0, 21).order(ByteOrder.BIG_ENDIAN)
                hdr.put(CMD_PROCESS.toByte())
                hdr.putInt(frames)
                hdr.putFloat(targetV)
                hdr.putFloat(targetD)
                hdr.putFloat(targetB)
                hdr.putFloat(targetO)
                ByteBuffer.wrap(txBytes, 21, payloadBytes)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .asFloatBuffer()
                    .put(buffer, 0, frames * 2)
                out.write(txBytes, 0, totalBytes)
                out.flush()

                val replyFrames = ins.readInt()
                val maxReplyFrames = maxOf(frames * 4, 65_536)
                if (replyFrames < 0 || replyFrames > maxReplyFrames) {
                    throw IllegalStateException("Live stem worker returned invalid frame count: $replyFrames")
                }
                if (replyFrames == 0) return FloatArray(0)
                val replyBytes = replyFrames * 8
                if (rxBytes.size < replyBytes) rxBytes = ByteArray(replyBytes)
                ins.readFully(rxBytes, 0, replyBytes)
                val reply = FloatArray(replyFrames * 2)
                ByteBuffer.wrap(rxBytes, 0, replyBytes)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .asFloatBuffer()
                    .get(reply, 0, reply.size)
                reply
            } catch (t: Throwable) {
                System.err.println("Lucense [stemgen-live]: ${t.message ?: t.javaClass.simpleName}")
                lastFailureAtMs = System.currentTimeMillis()
                closeLocked()
                null
            }
        }
    }

    /** Clears StemgenRT's 15 recurrent states on seek or track switch. */
    fun reset() {
        synchronized(lock) {
            val proc = activeProcess ?: return
            val out = stdinOut ?: return
            val ins = stdoutIn ?: return
            if (!proc.isAlive) {
                closeLocked()
                return
            }
            runCatching {
                out.writeByte(CMD_RESET)
                out.flush()
                ins.readInt() // ack
            }.onFailure {
                closeLocked()
            }
        }
    }

    fun close() {
        synchronized(lock) {
            closeLocked()
        }
    }

    private fun ensureStartedLocked(file: File): Pair<DataOutputStream, DataInputStream> {
        val current = activeProcess
        val existingOut = stdinOut
        val existingIn = stdoutIn
        if (current != null && current.isAlive &&
            activeModelPath == file.absolutePath &&
            existingOut != null && existingIn != null
        ) {
            return existingOut to existingIn
        }
        closeLocked()
        val pb = OnnxStemWorker.buildStreamProcessBuilder(
            OnnxStemWorker.CPU_ONLY_FLAG,
            "stream",
            file.absolutePath,
            sampleRate.toString()
        )
        val proc = pb.start()
        // Drain stderr asynchronously so ORT logs never block the child or corrupt stdout PCM.
        thread(isDaemon = true, name = "stemgen-stderr") {
            runCatching {
                proc.errorStream.bufferedReader().useLines { lines ->
                    lines.forEach { System.err.println("Lucense [stemgen-live]: $it") }
                }
            }
        }
        val out = DataOutputStream(BufferedOutputStream(proc.outputStream, 65_536))
        val ins = DataInputStream(BufferedInputStream(proc.inputStream, 65_536))
        val magic = ins.readInt()
        if (magic != STREAM_MAGIC) {
            proc.destroyForcibly()
            throw IllegalStateException("Unexpected StemgenRT stream handshake: 0x${magic.toString(16)}")
        }
        activeProcess = proc
        stdinOut = out
        stdoutIn = ins
        activeModelPath = file.absolutePath
        return out to ins
    }

    private fun closeLocked() {
        val proc = activeProcess
        val out = stdinOut
        activeProcess = null
        stdinOut = null
        stdoutIn = null
        activeModelPath = null
        if (out != null) {
            runCatching {
                out.writeByte(CMD_QUIT)
                out.flush()
            }
            runCatching { out.close() }
        }
        if (proc != null) {
            runCatching {
                if (!proc.waitFor(250, TimeUnit.MILLISECONDS)) {
                    proc.destroyForcibly()
                }
            }
        }
    }

    companion object {
        const val STREAM_MAGIC = 0x5354524D // "STRM"
        const val CMD_QUIT = 0
        const val CMD_PROCESS = 1
        const val CMD_RESET = 2
        private const val RETRY_COOLDOWN_MS = 5_000L
    }
}
