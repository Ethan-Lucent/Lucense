package com.exo.musicplayer.data.audio

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * User-selectable AI stem separation mode.
 *
 * - [AUTO]: selects bundled fast [OnnxStemModel.SCNET_BASE] (~41 MB, low VRAM).
 * - [STEMGEN_RT_LIVE]: real-time 5.8 ms CPU streaming neural 4-stem (0% GPU).
 * - [MDX_VOCALS_ONNX]: fast ~56 MB UVR-MDX-Net vocal/instrumental specialist.
 * - [SCNET_ONNX]: Model B (SCNet Base, ~41 MB, fast 4-stem ONNX).
 * - [BS_ROFORMER_ONNX]: Model A (BS-RoFormer-SW 6→4 stem FP16, ~336 MB, studio quality, high VRAM).
 * - [PYTHON_LEGACY]: optional legacy Python HTDemucs (~1.5–2.5 GB, heavy CPU setup).
 */
enum class StemEngineMode(
    val label: String,
    val shortLabel: String,
    val tooltip: String,
    val supportsSixStems: Boolean = false
) {
    AUTO(
        "Auto",
        "Auto",
        "Automatically uses bundled SCNet Base (~41 MB, low VRAM, fast 4-stem ONNX). Best default balance of speed, quality, and compatibility."
    ),
    STEMGEN_RT_LIVE(
        "Live CPU (StemgenRT)",
        "Live AI",
        "Real-time 5.8 ms streaming 4-stem neural engine (~31 MB, CC-BY-NC-SA-4.0). Runs live on CPU with 0% GPU usage and zero pre-splitting wait."
    ),
    MDX_VOCALS_ONNX(
        "MDX Vocals",
        "MDX",
        "UVR-MDX-Net Inst HQ4 (~56 MB, MIT). Fast vocal/instrumental specialist with low VRAM; drums/bass/other split via aligned Mid/Side DSP."
    ),
    SCNET_ONNX(
        "SCNet",
        "SCNet",
        "SCNet Base (~41 MB, MIT, bundled). Lightweight 4-stem neural model (~9.0 dB SDR). Fast on both CPU and GPU with minimal VRAM."
    ),
    BS_ROFORMER_ONNX(
        "BS-RoFormer",
        "RoFormer",
        "BS-RoFormer-SW native 6-stem FP16 (~336 MB, MIT): Vocals, Drums, Bass, Guitar, Piano & Other. Highest quality, slowest inference; needs ~2+ GB free GPU VRAM (falls back to CPU otherwise).",
        supportsSixStems = true
    ),
    PYTHON_LEGACY(
        "Python Demucs",
        "Demucs",
        "Original HTDemucs 6s (htdemucs_6s) via local Python venv (~1.5–2.5 GB download): Vocals, Drums, Bass, Guitar, Piano & Other. Heavy setup, very fast on CUDA GPUs.",
        supportsSixStems = true
    );

    companion object {
        fun fromName(name: String?): StemEngineMode = when (name) {
            "HTDEMUCS_ONNX" -> BS_ROFORMER_ONNX
            "PYTHON_DEMUCS" -> PYTHON_LEGACY
            else -> entries.firstOrNull { it.name == name } ?: AUTO
        }
    }
}

/**
 * Verified ONNX music source separation models supported across Desktop and Android.
 */
enum class OnnxStemModel(
    val id: String,
    val label: String,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    val description: String
) {
    SCNET_BASE(
        id = "scnet",
        label = "SCNet Base (Fast)",
        fileName = "scnet.onnx",
        url = "https://huggingface.co/rostrumstudios/scnet/resolve/03ed13573ff7657544aa54579d497eaea0b592e5/scnet.onnx",
        sizeBytes = 42_769_577L,
        sha256 = "926c27fe5cf1b16913e1232ca00c94a7c318ef70dad815d48a164e0f86c8957b",
        description = "Lightweight 4-stem ONNX model (~41 MB, MIT). Low VRAM, fast default for desktop and Android."
    ),
    MDX_VOCALS(
        id = "mdx_inst_hq4",
        label = "MDX-Net Inst HQ4 (Fast Vocals)",
        fileName = "UVR-MDX-NET-Inst_HQ_4.onnx",
        url = "https://huggingface.co/aaatmy/uvr-mdx-net-onnx/resolve/main/UVR-MDX-NET-Inst_HQ_4.onnx",
        sizeBytes = 59_074_342L,
        sha256 = "3c4b5b9b05090fdf238f38ba5046813982d50e2a652e9cb3324ea79720c3c9c8",
        description = "Fast vocal/instrumental specialist ONNX (~56 MB, MIT). Clean karaoke & acapella with low VRAM."
    ),
    STEMGEN_RT(
        id = "stemgen_rt",
        label = "StemgenRT (Live CPU · 5.8 ms)",
        fileName = "stemgenrt_balanced_v090.onnx",
        url = "https://github.com/sweetspotsoundsystem/StemgenRT-5.8/releases/download/v0.9.0/balanced.onnx",
        sizeBytes = 32_081_599L,
        sha256 = "220530ec87c7209bfcabef603163a07e4c450b64c49f5ce67d03b8b360d8f5f3",
        description = "Real-time 5.8 ms streaming 4-stem neural model (~31 MB, CC-BY-NC-SA-4.0 non-commercial). Runs live on CPU with 0% GPU usage."
    ),
    BS_ROFORMER_SW(
        id = "bs_roformer_sw",
        label = "BS-RoFormer-SW (Studio 6-Stem)",
        fileName = "bs_roformer_sw_6stem_fp16.onnx",
        url = "https://huggingface.co/elicwhite/bs-roformer-sw-6stem-onnx/resolve/main/bs_roformer_sw_6stem_fp16.onnx",
        sizeBytes = 352_778_874L,
        sha256 = "d3d2bac77a7023282cb5f35a5807179e34076b60589867b572275f1a8ec36444",
        description = "Band-Split RoPE Transformer native 6-stem FP16 ONNX (~336 MB, MIT): Vocals, Drums, Bass, Guitar, Piano & Other. Requires ~2+ GB free GPU VRAM."
    );

    val sizeMb: Double get() = sizeBytes / (1024.0 * 1024.0)
}

/**
 * Tensor contract for `StemgenRT-5.8 v0.9.0` (`balanced.onnx`).
 *
 * Processes 44.1 kHz stereo audio in 128-sample hops with 15 persistent FP32 states,
 * emitting `[1, 4, 2, 128]` in order `[Drums, Bass, Vocals, Other]` (127-sample alignment).
 */
object StemgenRtSpec {
    const val SAMPLE_RATE = 44_100
    const val HOP_SAMPLES = 128
    const val ALIGNMENT_SAMPLES = 127
    const val INPUT_AUDIO = "audio_chunk"
    const val OUTPUT_AUDIO = "separated_chunk"

    /** Ordered list of all 15 persistent state tensor names and shapes. */
    val STATE_SHAPES: List<Pair<String, LongArray>> = listOf(
        "drums_audio_history" to longArrayOf(1L, 2L, 896L),
        "drums_local_hidden" to longArrayOf(2L, 20L, 96L),
        "drums_global_hidden" to longArrayOf(2L, 1L, 192L),
        "drums_spectral_numerator_tail" to longArrayOf(1L, 1L, 2L, 128L),
        "drums_waveform_numerator_tail" to longArrayOf(1L, 1L, 2L, 128L),
        "bass_audio_history" to longArrayOf(1L, 2L, 3968L),
        "bass_local_hidden" to longArrayOf(2L, 17L, 80L),
        "bass_global_hidden" to longArrayOf(2L, 1L, 160L),
        "bass_spectral_numerator_tail" to longArrayOf(1L, 1L, 2L, 128L),
        "vocals_audio_history" to longArrayOf(1L, 2L, 896L),
        "vocals_local_hidden" to longArrayOf(2L, 20L, 96L),
        "vocals_global_hidden" to longArrayOf(2L, 1L, 192L),
        "vocals_spectral_numerator_tail" to longArrayOf(1L, 1L, 2L, 128L),
        "previous_estimates" to longArrayOf(1L, 4L, 2L, 256L),
        "previous_features" to longArrayOf(1L, 6L, 32L, 24L)
    )

    fun elementCount(shape: LongArray): Int {
        var n = 1L
        for (d in shape) n *= d
        return n.toInt()
    }
}

/**
 * Storage format for separated AI stem cache files on Desktop.
 *
 * - [OPUS]: ~160 kbps VBR Opus (~8× smaller than WAV, ~13 MB per 3-minute song). Default.
 * - [FLAC]: Bit-exact lossless FLAC (~2× smaller than WAV).
 */
enum class StemCacheFormat(val label: String, val ext: String, val note: String) {
    OPUS("Opus (~160 kbps)", "opus", "~8× smaller than WAV (~13 MB per 3-min song). Practically transparent."),
    FLAC("FLAC (Lossless)", "flac", "Bit-exact lossless compression (~2× smaller than WAV).");

    companion object {
        fun fromName(name: String?): StemCacheFormat =
            entries.firstOrNull { it.name == name } ?: OPUS
    }
}

/** Detected accelerator capabilities used by [StemEngineMode.AUTO]. */
data class StemHardwareInfo(
    val hasGpuAccelerator: Boolean,
    val acceleratorLabel: String,
    val recommendedModel: OnnxStemModel,
    val gpuName: String? = null,
    val gpuRuntimeInstalled: Boolean = false,
    val gpuDepsInstalled: Boolean = false,
    val gpuError: String? = null
)

/**
 * Shared 16-bit PCM stereo 44.1 kHz WAV reader/writer and streaming SHA-256 verifier
 * used by both Desktop and Android ONNX stem engines.
 */
object StemWavIo {

    const val SAMPLE_RATE = 44_100
    const val CHANNELS = 2
    const val HEADER_BYTES = 44

    /** Writes planar float32 stereo arrays `[L, R]` to a 16-bit little-endian WAV file. */
    fun writeStereoWav16(file: File, left: FloatArray, right: FloatArray, sampleRate: Int = SAMPLE_RATE) {
        val frames = minOf(left.size, right.size)
        val dataBytes = frames.toLong() * CHANNELS * 2L
        val riffSize = 36L + dataBytes
        file.parentFile?.mkdirs()
        BufferedOutputStream(FileOutputStream(file), 65_536).use { out ->
            val hdr = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            hdr.put("RIFF".toByteArray(Charsets.US_ASCII))
            hdr.putInt(riffSize.toInt())
            hdr.put("WAVE".toByteArray(Charsets.US_ASCII))
            hdr.put("fmt ".toByteArray(Charsets.US_ASCII))
            hdr.putInt(16)
            hdr.putShort(1) // PCM
            hdr.putShort(CHANNELS.toShort())
            hdr.putInt(sampleRate)
            hdr.putInt(sampleRate * CHANNELS * 2)
            hdr.putShort((CHANNELS * 2).toShort())
            hdr.putShort(16)
            hdr.put("data".toByteArray(Charsets.US_ASCII))
            hdr.putInt(dataBytes.toInt())
            out.write(hdr.array())

            val chunkFrames = 4096
            val buf = ByteArray(chunkFrames * 4)
            var pos = 0
            while (pos < frames) {
                val n = minOf(chunkFrames, frames - pos)
                var b = 0
                for (i in 0 until n) {
                    val l = (left[pos + i].coerceIn(-1f, 1f) * 32_767f).toInt()
                    val r = (right[pos + i].coerceIn(-1f, 1f) * 32_767f).toInt()
                    buf[b++] = l.toByte()
                    buf[b++] = (l shr 8).toByte()
                    buf[b++] = r.toByte()
                    buf[b++] = (r shr 8).toByte()
                }
                out.write(buf, 0, n * 4)
                pos += n
            }
        }
    }

    /** Builds a standard 44-byte 16-bit PCM stereo WAV header for [dataBytes] of raw PCM. */
    fun makeStereoWav16Header(dataBytes: Long, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val hdr = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        hdr.put("RIFF".toByteArray(Charsets.US_ASCII))
        hdr.putInt((36L + dataBytes).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        hdr.put("WAVE".toByteArray(Charsets.US_ASCII))
        hdr.put("fmt ".toByteArray(Charsets.US_ASCII))
        hdr.putInt(16)
        hdr.putShort(1)
        hdr.putShort(CHANNELS.toShort())
        hdr.putInt(sampleRate)
        hdr.putInt(sampleRate * CHANNELS * 2)
        hdr.putShort((CHANNELS * 2).toShort())
        hdr.putShort(16)
        hdr.put("data".toByteArray(Charsets.US_ASCII))
        hdr.putInt(dataBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        return hdr.array()
    }

    /**
     * Parses a WAV file's `data` chunk offset, byte length, and sample rate.
     * Supports standard RIFF WAV files with arbitrary extra metadata chunks before `data`.
     */
    data class WavInfo(val dataOffset: Long, val dataSize: Long, val sampleRate: Int, val channels: Int)

    fun inspectWav(file: File): WavInfo {
        RandomAccessFile(file, "r").use { raf ->
            val head = ByteArray(12)
            raf.readFully(head)
            val riff = String(head, 0, 4, Charsets.US_ASCII)
            val wave = String(head, 8, 4, Charsets.US_ASCII)
            require(riff == "RIFF" && wave == "WAVE") { "Not a valid WAV file: ${file.name}" }
            var sampleRate = SAMPLE_RATE
            var channels = CHANNELS
            var pos = 12L
            val fileLen = raf.length()
            val chunkHdr = ByteArray(8)
            while (pos + 8 <= fileLen) {
                raf.seek(pos)
                raf.readFully(chunkHdr)
                val id = String(chunkHdr, 0, 4, Charsets.US_ASCII)
                val size = ByteBuffer.wrap(chunkHdr, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                val bodyPos = pos + 8L
                if (id == "fmt " && size >= 16) {
                    val fmt = ByteArray(16)
                    raf.readFully(fmt)
                    val bb = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                    bb.short // format
                    channels = bb.short.toInt().coerceAtLeast(1)
                    sampleRate = bb.int.coerceAtLeast(8_000)
                } else if (id == "data") {
                    val actualSize = size.coerceAtMost((fileLen - bodyPos).coerceAtLeast(0L))
                    return WavInfo(bodyPos, actualSize, sampleRate, channels)
                }
                pos = bodyPos + size + (size and 1L)
            }
            error("WAV data chunk not found in ${file.name}")
        }
    }

    /** Reads interleaved 16-bit LE stereo PCM from [input] into planar `(left, right)` float32 arrays. */
    fun readInterleavedS16Stereo(input: InputStream): Pair<FloatArray, FloatArray> {
        val raw = input.readBytes()
        val frames = raw.size / 4
        val left = FloatArray(frames)
        val right = FloatArray(frames)
        val inv = 1f / 32_768f
        var p = 0
        for (i in 0 until frames) {
            val l = (raw[p].toInt() and 0xFF) or (raw[p + 1].toInt() shl 8)
            val r = (raw[p + 2].toInt() and 0xFF) or (raw[p + 3].toInt() shl 8)
            left[i] = l.toShort() * inv
            right[i] = r.toShort() * inv
            p += 4
        }
        return left to right
    }

    /** Computes lowercase hex SHA-256 of [file] using streaming 1 MiB reads. */
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 20)
        file.inputStream().use { ins ->
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
