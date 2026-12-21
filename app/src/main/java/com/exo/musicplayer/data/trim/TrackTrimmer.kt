package com.exo.musicplayer.data.trim

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import com.exo.musicplayer.data.audio.CharacterFx
import com.exo.musicplayer.data.audio.DspStemSplitter
import com.exo.musicplayer.data.audio.EffectPreset
import com.exo.musicplayer.data.audio.StemKind
import com.exo.musicplayer.data.audio.StemWavIo
import com.exo.musicplayer.data.audio.Trim
import com.exo.musicplayer.data.db.Track
import com.exo.musicplayer.data.ingest.ImportResult
import com.exo.musicplayer.musicApp
import com.exo.musicplayer.playback.AndroidFreeverb
import com.exo.musicplayer.playback.AndroidStemFiles
import com.exo.musicplayer.playback.AudioFxState
import com.exo.musicplayer.playback.ReverbRoom
import com.exo.musicplayer.playback.ToneProcessor
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Saves a stretch of a song as a new song:
 *  - Lossless stream copy when effects are off (fast, bit-exact).
 *  - Full DSP / AI-Stem render when [fx] is non-default (bakes Stem Splitter —
 *    both cached SCNet AI stems and STFT HPSS DSP — plus 10-band EQ, Character FX,
 *    Freeverb with tail, and speed/pitch via ffmpeg `atempo`/`asetrate`).
 */
@androidx.annotation.OptIn(UnstableApi::class)
class TrackTrimmer(private val context: Context) {

    suspend fun save(
        track: Track,
        startMs: Long,
        endMs: Long,
        fx: AudioFxState? = null
    ): Result<Track> = withContext(Dispatchers.IO) {
        runCatching {
            YoutubeDL.getInstance().init(context)
            FFmpeg.getInstance().init(context)
            val binary = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
            check(binary.isFile) { "ffmpeg isn't part of this build." }
            val packages = File(context.noBackupFilesDir, "youtubedl-android/packages")
            val libraries = listOf("ffmpeg", "python").map { File(packages, "$it/usr/lib") }.filter { it.isDirectory }
            val ldPath = libraries.joinToString(":")

            val source = File(track.filePath)
            check(source.isFile) { "The song's file is missing." }
            val work = File(context.cacheDir, "trim").apply {
                deleteRecursively()
                mkdirs()
            }
            val safe = track.title.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").take(80).ifBlank { "Song" }
            val bakeFx = fx != null && !fx.isDefault
            try {
                val out = if (bakeFx) {
                    val label = describeFx(fx!!)
                    val ext = when (val e = source.extension.lowercase()) {
                        "mp3", "flac", "ogg", "opus", "wav", "m4a" -> e
                        else -> "m4a"
                    }
                    val target = File(work, "$safe ($label).$ext")
                    renderWithEffects(binary, ldPath, source, target, "${track.title} ($label)", startMs, endMs, fx)
                    target
                } else {
                    val target = File(work, Trim.outputName("$safe.${source.extension}") { false })
                    val process = ProcessBuilder(
                        listOf(binary.path) + Trim.ffmpegArgs(source.path, target.path, startMs, endMs, Trim.title(track.title))
                    )
                        .redirectErrorStream(true)
                        .apply { environment()["LD_LIBRARY_PATH"] = ldPath }
                        .start()
                    val log = process.inputStream.bufferedReader().readText()
                    val code = process.waitFor()
                    if (code != 0 || !target.isFile || target.length() == 0L) {
                        error(log.lines().lastOrNull { it.isNotBlank() } ?: "ffmpeg stopped with code $code.")
                    }
                    target
                }
                when (val result = context.musicApp.importer.import(Uri.fromFile(out), sourceApp = "Trim")) {
                    is ImportResult.Imported -> result.track
                    is ImportResult.Duplicate -> result.existing
                    is ImportResult.SkippedExcluded -> error("Trimmed file was skipped.")
                    is ImportResult.Rejected -> error(result.reason)
                    is ImportResult.Failed -> throw result.error
                }
            } finally {
                work.deleteRecursively()
            }
        }
    }

    private fun renderWithEffects(
        ffmpeg: File,
        ldPath: String,
        source: File,
        output: File,
        title: String,
        startMs: Long,
        endMs: Long,
        fx: AudioFxState
    ) {
        val sr = StemWavIo.SAMPLE_RATE
        val startSec = "%.3f".format(java.util.Locale.US, startMs / 1000.0)
        val durSec = "%.3f".format(java.util.Locale.US, ((endMs - startMs).coerceAtLeast(100L)) / 1000.0)
        val cachedAi = if (fx.stemMix.enabled && fx.stemMix.preferAi && !fx.stemMix.isUnity) {
            context.musicApp.aiStems.cachedStems(source.absolutePath)
        } else {
            null
        }
        val (pcm, useAi) = if (cachedAi != null && cachedAi.allExist) {
            readMixedAiStems(cachedAi, startMs, endMs, fx.stemMix) to true
        } else {
            val startFrame = (startMs.coerceAtLeast(0L) * sr / 1000L)
            val durFrames = ((endMs - startMs).coerceAtLeast(100L) * sr / 1000L)
            val endFrame = startFrame + durFrames
            val dec = ProcessBuilder(
                listOf(
                    ffmpeg.path, "-hide_banner", "-loglevel", "error", "-nostdin",
                    "-i", source.path, "-vn",
                    "-af", "aresample=$sr,atrim=start_sample=$startFrame:end_sample=$endFrame,asetpts=PTS-STARTPTS",
                    "-f", "f32le", "-ar", sr.toString(), "-ac", "2", "pipe:1"
                )
            )
                .redirectError(ProcessBuilder.Redirect.to(File("/dev/null")))
                .apply { environment()["LD_LIBRARY_PATH"] = ldPath }
                .start()
            val raw = dec.inputStream.use { it.readBytes() }
            val code = dec.waitFor()
            check(code == 0 && raw.size >= 8) { "ffmpeg decode failed ($code)." }
            val floats = FloatArray(raw.size / 4)
            java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
            floats to false
        }

        val dspActive = !useAi && !fx.stemMix.isUnityFor(false)
        val tailFrames = when {
            fx.reverbEnabled -> (2.5 * sr).toInt()
            dspActive -> DspStemSplitter.FFT_SIZE
            else -> 0
        }
        val workBuf = if (tailFrames > 0) pcm.copyOf(pcm.size + tailFrames * 2) else pcm

        // 1. STFT DSP Stem Splitter (when not using cached AI stems), aligned to remove FFT pre-roll latency.
        val buf = if (dspActive) {
            DspStemSplitter(sr).process(workBuf, workBuf.size, 2, fx.stemMix)
            val shift = DspStemSplitter.FFT_SIZE * 2
            if (workBuf.size > shift) workBuf.copyOfRange(shift, workBuf.size) else workBuf
        } else {
            workBuf
        }
        // 2. 10-band RBJ peaking EQ
        if (fx.eqEnabled) applyEq(buf, sr, fx.eqGains)
        // 3. Character FX (drive, lofi, tremolo, 8D, echo)
        val charFx = CharacterFx().apply {
            drive = fx.drive; lofi = fx.lofi; tremolo = fx.tremolo; rotate = fx.rotate; echo = fx.echo
        }
        if (charFx.active) charFx.process(buf, 2, sr)
        // 4. Freeverb
        if (fx.reverbEnabled && fx.reverbAmount > 0.001f) {
            val rv = AndroidFreeverb(sr).apply {
                enabled = true
                mix = fx.reverbAmount
                decay = when (fx.reverbRoom) {
                    ReverbRoom.ROOM -> 0.55f
                    ReverbRoom.PLATE -> 0.72f
                    ReverbRoom.HALL -> 0.83f
                    ReverbRoom.CATHEDRAL -> 0.92f
                }
            }
            rv.process(buf, buf.size, 2)
        }
        // Soft limiter only when peaks exceed headroom so clean masters remain untouched.
        var peak = 0f
        for (x in buf) {
            val a = abs(x)
            if (a > peak) peak = a
        }
        if (peak > 0.98f) {
            val knee = 0.95f
            for (i in buf.indices) {
                val x = buf[i]
                val mag = abs(x)
                if (mag > knee) buf[i] = sign(x) * (knee + (0.999f - knee) * tanh((mag - knee) / (0.999f - knee)))
            }
        }

        // Encode back with optional pitch/speed ffmpeg filter + original tags/cover
        val filters = buildList {
            if (abs(fx.pitchSemitones) >= 0.05f) {
                val pRatio = fx.pitchRatio
                add("asetrate=%.0f".format(java.util.Locale.US, sr * pRatio))
                add("aresample=$sr")
                val comp = (fx.speed / pRatio).coerceIn(0.5f, 2.0f)
                if (abs(comp - 1f) >= 0.005f) add("atempo=%.4f".format(java.util.Locale.US, comp))
            } else if (abs(fx.speed - 1f) >= 0.005f) {
                add("atempo=%.4f".format(java.util.Locale.US, fx.speed.coerceIn(0.5f, 2.0f)))
            }
        }
        val encArgs = when (output.extension.lowercase()) {
            "mp3" -> listOf("-c:a", "libmp3lame", "-b:a", "320k")
            "flac" -> listOf("-c:a", "flac", "-compression_level", "5")
            "ogg" -> listOf("-c:a", "libvorbis", "-q:a", "9")
            "opus" -> listOf("-c:a", "libopus", "-b:a", "256k")
            "wav" -> listOf("-c:a", "pcm_s24le")
            else -> listOf("-c:a", "aac", "-b:a", "320k")
        }
        val cmd = buildList {
            addAll(listOf(ffmpeg.path, "-hide_banner", "-loglevel", "error", "-y"))
            addAll(listOf("-f", "f32le", "-ar", sr.toString(), "-ac", "2", "-i", "pipe:0"))
            addAll(listOf("-i", source.path))
            add("-map"); add("0:a")
            if (output.extension.lowercase() in setOf("mp3", "m4a", "flac")) {
                addAll(listOf("-map", "1:v?", "-c:v", "copy", "-disposition:v", "attached_pic"))
            }
            addAll(listOf("-map_metadata", "1"))
            if (filters.isNotEmpty()) addAll(listOf("-af", filters.joinToString(",")))
            addAll(encArgs)
            addAll(listOf("-metadata", "title=$title", output.path))
        }
        val enc = ProcessBuilder(cmd)
            .redirectErrorStream(true)
            .apply { environment()["LD_LIBRARY_PATH"] = ldPath }
            .start()
        val log = StringBuilder()
        val reader = kotlin.concurrent.thread(isDaemon = true) { log.append(enc.inputStream.bufferedReader().readText()) }
        enc.outputStream.buffered().use { out ->
            val chunk = ByteArray(8192 * 4)
            var pos = 0
            while (pos < buf.size) {
                val n = minOf(chunk.size / 4, buf.size - pos)
                for (k in 0 until n) {
                    val bits = buf[pos + k].toRawBits()
                    val b = k * 4
                    chunk[b] = bits.toByte()
                    chunk[b + 1] = (bits ushr 8).toByte()
                    chunk[b + 2] = (bits ushr 16).toByte()
                    chunk[b + 3] = (bits ushr 24).toByte()
                }
                out.write(chunk, 0, n * 4)
                pos += n
            }
        }
        val code = enc.waitFor()
        reader.join(2_000)
        if (code != 0 || !output.isFile || output.length() == 0L) {
            output.delete()
            error(log.lines().lastOrNull { it.isNotBlank() } ?: "ffmpeg encode failed ($code).")
        }
    }

    private fun readMixedAiStems(
        stems: AndroidStemFiles,
        startMs: Long,
        endMs: Long,
        mix: com.exo.musicplayer.data.audio.StemMixState
    ): FloatArray {
        val sr = StemWavIo.SAMPLE_RATE
        val startFrame = startMs * sr / 1000L
        val frameCount = ((endMs - startMs).coerceAtLeast(100L) * sr / 1000L).toInt()
        val out = FloatArray(frameCount * 2)
        val hasExtended = stems.hasExtendedStems
        val entries = buildList {
            add(stems.vocals to mix.effectiveGain(StemKind.VOCALS, supportsExtended = hasExtended))
            add(stems.drums to mix.effectiveGain(StemKind.DRUMS, supportsExtended = hasExtended))
            add(stems.bass to mix.effectiveGain(StemKind.BASS, supportsExtended = hasExtended))
            add(stems.other to mix.effectiveGain(StemKind.OTHER, supportsExtended = hasExtended))
            if (hasExtended) {
                add(stems.guitar!! to mix.effectiveGain(StemKind.GUITAR, supportsExtended = true))
                add(stems.piano!! to mix.effectiveGain(StemKind.PIANO, supportsExtended = true))
            }
        }
        val raw = ByteArray(frameCount * 4)
        for ((file, gain) in entries) {
            if (gain <= 0.0001f) continue
            val info = StemWavIo.inspectWav(file)
            RandomAccessFile(file, "r").use { raf ->
                val bytePos = (info.dataOffset + startFrame * 4L).coerceAtMost(raf.length())
                raf.seek(bytePos)
                var got = 0
                while (got < raw.size) {
                    val n = raf.read(raw, got, raw.size - got)
                    if (n <= 0) break
                    got += n
                }
                val samples = got / 2
                val inv = gain / 32_768f
                for (i in 0 until samples) {
                    val s = ((raw[i * 2].toInt() and 0xFF) or (raw[i * 2 + 1].toInt() shl 8)).toShort()
                    out[i] += s * inv
                }
            }
        }
        return out
    }

    private fun applyEq(buffer: FloatArray, sampleRate: Int, eqGains: List<Float>) {
        val bands = ToneProcessor.BANDS
        val q = 1.41
        for (band in bands.indices) {
            val db = eqGains.getOrElse(band) { 0f }.coerceIn(-12f, 12f)
            if (abs(db) < 0.05f) continue
            val amp = 10.0.pow(db / 40.0)
            val w0 = 2.0 * PI * bands[band].coerceAtMost(sampleRate * 0.45) / sampleRate
            val alpha = sin(w0) / (2.0 * q)
            val cosine = cos(w0)
            val a0 = 1.0 + alpha / amp
            val b0 = (1.0 + alpha * amp) / a0
            val b1 = -2.0 * cosine / a0
            val b2 = (1.0 - alpha * amp) / a0
            val a1 = -2.0 * cosine / a0
            val a2 = (1.0 - alpha / amp) / a0
            var z1L = 0.0; var z2L = 0.0; var z1R = 0.0; var z2R = 0.0
            var i = 0
            while (i + 1 < buffer.size) {
                val xl = buffer[i].toDouble()
                val yl = b0 * xl + z1L
                z1L = b1 * xl - a1 * yl + z2L
                z2L = b2 * xl - a2 * yl
                buffer[i] = yl.toFloat()

                val xr = buffer[i + 1].toDouble()
                val yr = b0 * xr + z1R
                z1R = b1 * xr - a1 * yr + z2R
                z2R = b2 * xr - a2 * yr
                buffer[i + 1] = yr.toFloat()
                i += 2
            }
        }
    }

    companion object {
        fun describeFx(fx: AudioFxState): String {
            val fxPart = if (
                fx.speed == 1f && fx.pitchSemitones == 0f && !fx.reverbEnabled && !fx.eqEnabled &&
                listOf(fx.drive, fx.lofi, fx.tremolo, fx.rotate, fx.echo).none { CharacterFx.on(it) }
            ) {
                ""
            } else {
                EffectPreset.entries.firstOrNull { preset ->
                    preset != EffectPreset.NORMAL &&
                        abs(fx.speed - preset.speed) < 0.005f &&
                        abs(fx.pitchSemitones - preset.pitchSemitones) < 0.05f &&
                        fx.reverbEnabled == preset.reverb
                }?.label?.lowercase() ?: "with effects"
            }
            val stemPart = fx.stemMix.describe()
            return when {
                fxPart.isNotEmpty() && stemPart.isNotEmpty() -> "$fxPart + $stemPart"
                stemPart.isNotEmpty() -> stemPart
                fxPart.isNotEmpty() -> fxPart
                else -> "with effects"
            }
        }
    }
}
