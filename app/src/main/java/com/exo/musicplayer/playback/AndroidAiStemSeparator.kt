package com.exo.musicplayer.playback

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import com.exo.musicplayer.data.audio.OnnxStemModel
import com.exo.musicplayer.data.audio.StemWavIo
import com.exo.musicplayer.data.audio.StftUtils
import com.exo.musicplayer.data.db.Track
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.FloatBuffer
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

data class AndroidStemFiles(
    val trackPath: String,
    val key: String,
    val vocals: File,
    val drums: File,
    val bass: File,
    val other: File,
    val guitar: File? = null,
    val piano: File? = null
) {
    val allExist: Boolean
        get() = vocals.isFile && vocals.length() > StemWavIo.HEADER_BYTES &&
            drums.isFile && drums.length() > StemWavIo.HEADER_BYTES &&
            bass.isFile && bass.length() > StemWavIo.HEADER_BYTES &&
            other.isFile && other.length() > StemWavIo.HEADER_BYTES

    val hasExtendedStems: Boolean
        get() = guitar != null && guitar.isFile && guitar.length() > StemWavIo.HEADER_BYTES &&
            piano != null && piano.isFile && piano.length() > StemWavIo.HEADER_BYTES
}

data class AndroidAiSplitterStatus(
    val selectedModel: OnnxStemModel = OnnxStemModel.SCNET_BASE,
    val modelReady: Boolean = false,
    val downloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val separatingTrackPath: String? = null,
    val progress: Float = 0f,
    val stageMessage: String = "",
    val error: String? = null,
    val cacheBytes: Long = 0L
)

/**
 * On-device AI Stem Splitter for Android powered by ONNX Runtime (`onnxruntime-android`).
 *
 * Defaults to **Model B (`SCNet Base`, ~41 MB, MIT)** for fast CPU/XNNPACK mobile inference,
 * and decodes arbitrary audio formats through Lucense's bundled `libffmpeg.so`.
 */
class AndroidAiStemSeparator(private val context: Context) {

    private val modelsDir = File(context.filesDir, "stem-models")
    private val cacheDir = File(context.filesDir, "stem-cache")
    private val prefs = context.getSharedPreferences("lucense_stems", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val initialModel: OnnxStemModel = prefs.getString("selected_model", null)?.let { saved ->
        MOBILE_MODELS.firstOrNull { it.name == saved || it.id == saved }
    } ?: OnnxStemModel.SCNET_BASE

    private val _status = MutableStateFlow(AndroidAiSplitterStatus(selectedModel = initialModel))
    val status: StateFlow<AndroidAiSplitterStatus> = _status.asStateFlow()

    private val cancelled = AtomicBoolean(false)
    @Volatile
    private var activeConnection: HttpURLConnection? = null
    private var activeJob: Job? = null

    init {
        scope.launch { refreshStatus() }
    }

    fun trackKey(filePath: String, model: OnnxStemModel = _status.value.selectedModel): String {
        val f = File(filePath)
        val ver = if (model == OnnxStemModel.BS_ROFORMER_SW) "v3" else "v2"
        val raw = "$ver|${model.id}|${f.absolutePath}|${f.length()}|${f.lastModified()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    fun stemsByKey(key: String): AndroidStemFiles? {
        val dir = File(cacheDir, key)
        if (!dir.isDirectory) return null
        val stems = AndroidStemFiles(
            trackPath = "",
            key = key,
            vocals = File(dir, "vocals.wav"),
            drums = File(dir, "drums.wav"),
            bass = File(dir, "bass.wav"),
            other = File(dir, "other.wav"),
            guitar = File(dir, "guitar.wav").takeIf { it.isFile && it.length() > StemWavIo.HEADER_BYTES },
            piano = File(dir, "piano.wav").takeIf { it.isFile && it.length() > StemWavIo.HEADER_BYTES }
        )
        return stems.takeIf { it.allExist }
    }

    fun cachedStems(trackPath: String, model: OnnxStemModel = _status.value.selectedModel): AndroidStemFiles? {
        val key = trackKey(trackPath, model)
        val dir = File(cacheDir, key)
        if (!dir.isDirectory) return null
        val stems = AndroidStemFiles(
            trackPath = trackPath,
            key = key,
            vocals = File(dir, "vocals.wav"),
            drums = File(dir, "drums.wav"),
            bass = File(dir, "bass.wav"),
            other = File(dir, "other.wav"),
            guitar = File(dir, "guitar.wav").takeIf { it.isFile && it.length() > StemWavIo.HEADER_BYTES },
            piano = File(dir, "piano.wav").takeIf { it.isFile && it.length() > StemWavIo.HEADER_BYTES }
        )
        return stems.takeIf { it.allExist }?.also {
            runCatching { dir.setLastModified(System.currentTimeMillis()) }
        }
    }

    fun refreshStatus() {
        val model = _status.value.selectedModel
        val ready = modelFile(model).let { it.isFile && it.length() > 1_000_000L }
        _status.value = _status.value.copy(
            modelReady = ready,
            cacheBytes = cacheSizeBytes()
        )
    }

    fun selectModel(model: OnnxStemModel) {
        if (activeJob?.isActive == true) return
        val chosen = if (model in MOBILE_MODELS) model else OnnxStemModel.SCNET_BASE
        prefs.edit().putString("selected_model", chosen.name).apply()
        val ready = modelFile(chosen).let { it.isFile && it.length() > 1_000_000L }
        _status.value = _status.value.copy(
            selectedModel = chosen,
            modelReady = ready,
            error = null
        )
    }

    private fun modelFile(model: OnnxStemModel): File = File(modelsDir, model.fileName)

    fun downloadModel(model: OnnxStemModel = _status.value.selectedModel) {
        if (activeJob?.isActive == true) return
        cancelled.set(false)
        _status.value = _status.value.copy(
            selectedModel = model,
            downloading = true,
            downloadProgress = 0f,
            stageMessage = "Downloading ${model.label}…",
            error = null
        )
        activeJob = scope.launch {
            val res = downloadModelSync(model) { p, msg ->
                _status.value = _status.value.copy(downloadProgress = p, stageMessage = msg)
            }
            _status.value = _status.value.copy(
                downloading = false,
                downloadProgress = 0f,
                stageMessage = if (res.isSuccess) "${model.label} ready." else "",
                error = res.exceptionOrNull()?.message,
                modelReady = modelFile(model).let { it.isFile && it.length() > 1_000_000L }
            )
        }
    }

    fun splitTrack(track: Track, forceResplit: Boolean = false, onComplete: (AndroidStemFiles) -> Unit = {}) {
        if (activeJob?.isActive == true) return
        cancelled.set(false)
        val model = _status.value.selectedModel
        _status.value = _status.value.copy(
            separatingTrackPath = track.filePath,
            progress = 0.02f,
            stageMessage = "Preparing ${model.label}…",
            error = null
        )
        activeJob = scope.launch {
            val res = separateSync(track.filePath, model, forceResplit = forceResplit) { p, msg ->
                _status.value = _status.value.copy(progress = p, stageMessage = msg)
            }
            val bytes = cacheSizeBytes()
            res.onSuccess { stems ->
                _status.value = _status.value.copy(
                    separatingTrackPath = null,
                    progress = 1f,
                    stageMessage = "AI stems ready.",
                    error = null,
                    modelReady = true,
                    cacheBytes = bytes
                )
                withContext(Dispatchers.Main) { onComplete(stems) }
            }.onFailure { err ->
                _status.value = _status.value.copy(
                    separatingTrackPath = null,
                    progress = 0f,
                    stageMessage = "",
                    error = err.message ?: "AI stem separation failed.",
                    cacheBytes = bytes
                )
            }
        }
    }

    fun cancel() {
        cancelled.set(true)
        runCatching { activeConnection?.disconnect() }
        activeJob?.cancel()
        activeJob = null
        _status.value = _status.value.copy(
            downloading = false,
            downloadProgress = 0f,
            separatingTrackPath = null,
            progress = 0f,
            stageMessage = ""
        )
    }

    fun clearCache() {
        scope.launch {
            runCatching { cacheDir.deleteRecursively() }
            refreshStatus()
        }
    }

    private fun cacheSizeBytes(): Long = runCatching {
        if (!cacheDir.isDirectory) return 0L
        cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }.getOrDefault(0L)

    private fun enforceCacheLimit(maxBytes: Long = MAX_CACHE_BYTES) {
        runCatching {
            val dirs = cacheDir.listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith(".tmp-") }
                ?.sortedBy { it.lastModified() }
                ?: return
            var total = dirs.sumOf { d -> d.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
            for (d in dirs) {
                if (total <= maxBytes) break
                val sz = d.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                if (d.deleteRecursively()) total -= sz
            }
        }
    }

    private fun downloadModelSync(model: OnnxStemModel, onProgress: (Float, String) -> Unit): Result<File> {
        val target = modelFile(model)
        if (target.isFile && target.length() > 1_000_000L) return Result.success(target)
        modelsDir.mkdirs()
        val part = File(modelsDir, "${model.fileName}.part")
        return try {
            var currentUrl = model.url
            var conn: HttpURLConnection? = null
            for (hop in 0..8) {
                val c = (URI.create(currentUrl).toURL().openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    instanceFollowRedirects = false
                }
                activeConnection = c
                val code = c.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = c.getHeaderField("Location") ?: error("Redirect without Location.")
                    c.disconnect()
                    currentUrl = URI.create(currentUrl).resolve(loc).toString()
                    continue
                }
                if (code !in 200..299) {
                    c.disconnect()
                    error("HTTP $code downloading ${model.label}.")
                }
                conn = c
                break
            }
            val connection = conn ?: error("Too many redirects downloading ${model.label}.")
            val total = connection.contentLengthLong.takeIf { it > 0L } ?: model.sizeBytes
            var readTotal = 0L
            var lastPct = -1
            connection.inputStream.use { ins ->
                BufferedOutputStream(FileOutputStream(part), 65_536).use { out ->
                    val buf = ByteArray(65_536)
                    while (true) {
                        if (cancelled.get()) error("Download cancelled.")
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        readTotal += n
                        val pct = ((readTotal * 100L) / total).toInt().coerceIn(0, 99)
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(
                                pct / 100f,
                                "Downloading ${model.label}… %.1f / %.1f MB".format(
                                    readTotal / 1_048_576.0,
                                    total / 1_048_576.0
                                )
                            )
                        }
                    }
                }
            }
            activeConnection = null
            onProgress(0.99f, "Verifying model checksum…")
            val sha = StemWavIo.sha256Hex(part)
            if (!sha.equals(model.sha256, ignoreCase = true)) {
                part.delete()
                error("Model checksum verification failed. Please retry.")
            }
            if (target.exists()) target.delete()
            check(part.renameTo(target)) { "Failed to save downloaded model." }
            onProgress(1f, "${model.label} ready.")
            Result.success(target)
        } catch (t: Throwable) {
            activeConnection = null
            part.delete()
            Result.failure(t)
        }
    }

    private fun separateSync(
        trackPath: String,
        model: OnnxStemModel,
        forceResplit: Boolean = false,
        onProgress: (Float, String) -> Unit
    ): Result<AndroidStemFiles> {
        if (!forceResplit) {
            cachedStems(trackPath, model)?.let {
                onProgress(1f, "Loaded cached AI stems.")
                return Result.success(it)
            }
        }
        val mFile = modelFile(model)
        if (!mFile.isFile || mFile.length() < 1_000_000L) {
            val dl = downloadModelSync(model) { p, msg -> onProgress(p * 0.35f, msg) }
            if (dl.isFailure) return Result.failure(dl.exceptionOrNull()!!)
        }
        val key = trackKey(trackPath, model)
        val outDir = File(cacheDir, key)
        val tmpDir = File(cacheDir, ".tmp-$key-${System.nanoTime()}")
        return try {
            onProgress(0.05f, "Decoding audio with ffmpeg…")
            val (left, right) = decodeViaFfmpeg(trackPath)
            if (cancelled.get()) error("Cancelled.")
            if (left.isEmpty()) error("Audio file could not be decoded.")

            val env = OrtEnvironment.getEnvironment()
            val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 6)
            val opts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                setIntraOpNumThreads(threads)
                setInterOpNumThreads(1)
                runCatching { addXnnpack(mapOf("intra_op_num_threads" to threads.toString())) }
            }
            val stems = env.createSession(mFile.absolutePath, opts).use { session ->
                when (model) {
                    OnnxStemModel.SCNET_BASE -> runScnet(env, session, left, right) { p, msg ->
                        onProgress(0.08f + p * 0.84f, msg)
                    }
                    OnnxStemModel.MDX_VOCALS -> runMdxNet(env, session, left, right) { p, msg ->
                        onProgress(0.08f + p * 0.84f, msg)
                    }
                    OnnxStemModel.BS_ROFORMER_SW -> runBsRoformerSw(env, session, left, right) { p, msg ->
                        onProgress(0.08f + p * 0.84f, msg)
                    }
                    OnnxStemModel.STEMGEN_RT ->
                        error("${model.label} is currently supported on Desktop only.")
                }
            }
            if (cancelled.get()) error("Cancelled.")

            onProgress(0.95f, "Saving separated stems…")
            tmpDir.mkdirs()
            val isSix = stems.size >= 6
            val names = if (isSix) {
                arrayOf("drums.wav", "bass.wav", "other.wav", "vocals.wav", "guitar.wav", "piano.wav")
            } else {
                arrayOf("drums.wav", "bass.wav", "other.wav", "vocals.wav")
            }
            val savePool = Executors.newFixedThreadPool(names.size) { r ->
                Thread(r, "android-stem-save").apply { isDaemon = true }
            }
            try {
                val tasks = names.indices.map { s ->
                    Callable {
                        StemWavIo.writeStereoWav16(File(tmpDir, names[s]), stems[s][0], stems[s][1])
                    }
                }
                savePool.invokeAll(tasks).forEach { it.get() }
            } finally {
                savePool.shutdownNow()
            }

            if (outDir.exists()) outDir.deleteRecursively()
            check(tmpDir.renameTo(outDir)) { "Failed to finalize cached stems." }
            enforceCacheLimit()
            val files = AndroidStemFiles(
                trackPath = trackPath,
                key = key,
                vocals = File(outDir, "vocals.wav"),
                drums = File(outDir, "drums.wav"),
                bass = File(outDir, "bass.wav"),
                other = File(outDir, "other.wav"),
                guitar = if (isSix) File(outDir, "guitar.wav") else null,
                piano = if (isSix) File(outDir, "piano.wav") else null
            )
            check(files.allExist) { "Separated stems failed verification." }
            Result.success(files)
        } catch (t: Throwable) {
            tmpDir.deleteRecursively()
            Result.failure(t)
        }
    }

    private fun decodeViaFfmpeg(trackPath: String): Pair<FloatArray, FloatArray> {
        YoutubeDL.getInstance().init(context)
        FFmpeg.getInstance().init(context)
        val binary = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        check(binary.isFile) { "ffmpeg isn't part of this build." }
        val packages = File(context.noBackupFilesDir, "youtubedl-android/packages")
        val libs = listOf("ffmpeg", "python").map { File(packages, "$it/usr/lib") }.filter { it.isDirectory }
        val proc = ProcessBuilder(
            listOf(
                binary.path, "-hide_banner", "-loglevel", "error", "-nostdin",
                "-i", trackPath, "-vn",
                "-f", "s16le", "-ar", StemWavIo.SAMPLE_RATE.toString(), "-ac", "2", "pipe:1"
            )
        )
            .redirectError(ProcessBuilder.Redirect.to(File("/dev/null")))
            .apply { environment()["LD_LIBRARY_PATH"] = libs.joinToString(":") }
            .start()
        val pair = proc.inputStream.use { StemWavIo.readInterleavedS16Stereo(it) }
        val code = proc.waitFor()
        if (code != 0) error("ffmpeg decode failed with code $code.")
        return pair
    }

    private fun runScnet(
        env: OrtEnvironment,
        session: OrtSession,
        left: FloatArray,
        right: FloatArray,
        onProgress: (Float, String) -> Unit
    ): Array<Array<FloatArray>> {
        val total = left.size
        val nFft = 4096
        val hop = 1024
        val bins = nFft / 2 + 1
        val rect = StftUtils.rectangularWindow(nFft)
        // Use ~6s chunks on Android to keep peak native RAM comfortable.
        val seg = 264_600
        val overlap = seg / 4
        val stride = seg - overlap
        val nChunks = maxOf(1, (total - overlap + stride - 1) / stride)
        val window = linearRampWindow(seg, overlap)
        val inputName = session.inputNames.firstOrNull() ?: "spec"

        // Track-level mono mean/std normalization (matches starrytong/SCNet/scnet/inference.py).
        var sum = 0.0
        for (i in 0 until total) sum += 0.5 * (left[i] + right[i])
        val monoMean = sum / total.coerceAtLeast(1)
        var varSum = 0.0
        for (i in 0 until total) {
            val d = 0.5 * (left[i] + right[i]) - monoMean
            varSum += d * d
        }
        val rawStd = kotlin.math.sqrt(varSum / total.coerceAtLeast(1))
        val monoStd = if (rawStd < 1e-6) 1.0 else rawStd
        val invStd = (1.0 / monoStd).toFloat()
        val normL = FloatArray(total) { ((left[it] - monoMean) * invStd).toFloat() }
        val normR = FloatArray(total) { ((right[it] - monoMean) * invStd).toFloat() }

        class ScnetPrepared(
            val start: Int,
            val clen: Int,
            val paddedLen: Int,
            val numFrames: Int,
            val planeSize: Int,
            val specIn: FloatArray
        )

        fun prepareScnetChunk(c: Int): ScnetPrepared {
            val start = c * stride
            val end = minOf(start + seg, total)
            val clen = end - start
            var pad = hop - (clen % hop)
            if ((clen + pad) / hop % 2 == 0) pad += hop
            val paddedLen = clen + pad
            val cL = FloatArray(paddedLen)
            val cR = FloatArray(paddedLen)
            System.arraycopy(normL, start, cL, 0, clen)
            System.arraycopy(normR, start, cR, 0, clen)
            val (reL, imL) = StftUtils.stft(cL, nFft, hop, rect, normalized = true)
            val (reR, imR) = StftUtils.stft(cR, nFft, hop, rect, normalized = true)
            val numFrames = reL.size / bins
            val planeSize = bins * numFrames
            // NOTE: rostrumstudios/scnet normalizes & denormalizes per-chunk inside the ONNX graph.
            val specIn = FloatArray(4 * planeSize)
            System.arraycopy(reL, 0, specIn, 0, planeSize)
            System.arraycopy(imL, 0, specIn, planeSize, planeSize)
            System.arraycopy(reR, 0, specIn, planeSize * 2, planeSize)
            System.arraycopy(imR, 0, specIn, planeSize * 3, planeSize)
            return ScnetPrepared(start, clen, paddedLen, numFrames, planeSize, specIn)
        }

        val out = Array(4) { Array(2) { FloatArray(total) } }
        val weight = FloatArray(total)
        val cpuPool = Executors.newFixedThreadPool(4) { r ->
            Thread(r, "android-scnet-stft").apply { isDaemon = true }
        }
        try {
            var nextPrep: Future<ScnetPrepared>? = cpuPool.submit(Callable { prepareScnetChunk(0) })
            var pendingIstft: Future<List<Pair<FloatArray, FloatArray>>>? = null
            var pendingStart = 0
            var pendingClen = 0

            fun drainScnetPending() {
                val fut = pendingIstft ?: return
                val decoded = fut.get()
                for (s in 0 until 4) {
                    val (waveL, waveR) = decoded[s]
                    for (i in 0 until pendingClen) {
                        val w = window[i]
                        out[s][0][pendingStart + i] += waveL[i] * w
                        out[s][1][pendingStart + i] += waveR[i] * w
                    }
                }
                for (i in 0 until pendingClen) weight[pendingStart + i] += window[i]
                pendingIstft = null
            }

            for (c in 0 until nChunks) {
                if (cancelled.get()) error("Cancelled.")
                val prepared = nextPrep!!.get()
                if (prepared.clen <= 0) break
                nextPrep = if (c + 1 < nChunks) {
                    cpuPool.submit(Callable { prepareScnetChunk(c + 1) })
                } else {
                    null
                }

                val shape = longArrayOf(1L, 4L, bins.toLong(), prepared.numFrames.toLong())
                val outArr: FloatArray
                val isComplexLast: Boolean
                OnnxTensor.createTensor(env, FloatBuffer.wrap(prepared.specIn), shape).use { tensor ->
                    session.run(mapOf(inputName to tensor)).use { results ->
                        val outTensor = results[0] as OnnxTensor
                        val info = outTensor.info as TensorInfo
                        val outShape = info.shape
                        isComplexLast = outShape.size == 4 && outShape[0] == 8L && outShape[3] == 2L
                        require(isComplexLast || outShape.size == 4 || outShape.size == 5) {
                            "Unexpected SCNet output shape: ${outShape.contentToString()}"
                        }
                        val fb = outTensor.floatBuffer
                        outArr = FloatArray(fb.remaining())
                        fb.get(outArr)
                    }
                }

                drainScnetPending()
                val planeSize = prepared.planeSize
                val numFrames = prepared.numFrames
                val paddedLen = prepared.paddedLen
                pendingStart = prepared.start
                pendingClen = prepared.clen
                pendingIstft = cpuPool.submit(Callable {
                    val sub = (0 until 4).map { s ->
                        cpuPool.submit(Callable {
                            val stemRe = FloatArray(planeSize)
                            val stemIm = FloatArray(planeSize)
                            val waveL: FloatArray
                            val waveR: FloatArray
                            if (isComplexLast) {
                                val baseL = (s * 2) * planeSize * 2
                                for (i in 0 until planeSize) {
                                    stemRe[i] = outArr[baseL + i * 2]
                                    stemIm[i] = outArr[baseL + i * 2 + 1]
                                }
                                waveL = StftUtils.istft(stemRe, stemIm, nFft, hop, numFrames, paddedLen, rect, normalized = true)
                                val baseR = (s * 2 + 1) * planeSize * 2
                                for (i in 0 until planeSize) {
                                    stemRe[i] = outArr[baseR + i * 2]
                                    stemIm[i] = outArr[baseR + i * 2 + 1]
                                }
                                waveR = StftUtils.istft(stemRe, stemIm, nFft, hop, numFrames, paddedLen, rect, normalized = true)
                            } else {
                                val base = s * 4 * planeSize
                                for (i in 0 until planeSize) {
                                    stemRe[i] = outArr[base + i]
                                    stemIm[i] = outArr[base + planeSize + i]
                                }
                                waveL = StftUtils.istft(stemRe, stemIm, nFft, hop, numFrames, paddedLen, rect, normalized = true)
                                for (i in 0 until planeSize) {
                                    stemRe[i] = outArr[base + planeSize * 2 + i]
                                    stemIm[i] = outArr[base + planeSize * 3 + i]
                                }
                                waveR = StftUtils.istft(stemRe, stemIm, nFft, hop, numFrames, paddedLen, rect, normalized = true)
                            }
                            waveL to waveR
                        })
                    }
                    sub.map { it.get() }
                })
                onProgress((c + 1).toFloat() / nChunks, "SCNet chunk ${c + 1}/$nChunks")
            }
            drainScnetPending()
        } finally {
            cpuPool.shutdownNow()
        }
        normalizeByWeight(out, weight)
        val stdF = monoStd.toFloat()
        val meanShare = (monoMean * 0.25).toFloat()
        for (s in 0 until 4) {
            for (i in 0 until total) {
                out[s][0][i] = out[s][0][i] * stdF + meanShare
                out[s][1][i] = out[s][1][i] * stdF + meanShare
            }
        }
        matchMixGain(out, left, right)
        return out
    }

    /**
     * Runs UVR-MDX-Net Inst HQ4 (`n_fft=5120`, `hop=1024`, `dim_f=2560`, `T=256`, `compensate=1.019`)
     * on Android with pipelined STFT/iSTFT and delay-aligned DSP splitting for drums/bass/other.
     */
    private fun runMdxNet(
        env: OrtEnvironment,
        session: OrtSession,
        left: FloatArray,
        right: FloatArray,
        onProgress: (Float, String) -> Unit
    ): Array<Array<FloatArray>> {
        val total = left.size
        val nFft = MDX_N_FFT
        val hop = MDX_HOP
        val dimF = MDX_DIM_F
        val fullBins = nFft / 2 + 1
        val framesPerChunk = MDX_FRAMES
        val seg = hop * (framesPerChunk - 1)
        val overlap = seg / 4
        val stride = seg - overlap
        val nChunks = maxOf(1, (total - overlap + stride - 1) / stride)
        val hann = StftUtils.periodicHann(nFft)
        val window = linearRampWindow(seg, overlap)
        val inputName = session.inputNames.firstOrNull() ?: "input"

        val instL = FloatArray(total)
        val instR = FloatArray(total)
        val weight = FloatArray(total)
        val planeSize = dimF * framesPerChunk
        val fullPlane = fullBins * framesPerChunk

        fun prepareMdx(c: Int): FloatArray {
            val start = c * stride
            val clen = minOf(seg, total - start)
            val cL = FloatArray(seg)
            val cR = FloatArray(seg)
            System.arraycopy(left, start, cL, 0, clen)
            System.arraycopy(right, start, cR, 0, clen)
            val (reL, imL) = StftUtils.stft(cL, nFft, hop, hann, normalized = false)
            val (reR, imR) = StftUtils.stft(cR, nFft, hop, hann, normalized = false)
            val spec = FloatArray(4 * planeSize)
            System.arraycopy(reL, 0, spec, 0, planeSize)
            System.arraycopy(imL, 0, spec, planeSize, planeSize)
            System.arraycopy(reR, 0, spec, planeSize * 2, planeSize)
            System.arraycopy(imR, 0, spec, planeSize * 3, planeSize)
            for (p in 0 until 4) {
                val base = p * planeSize
                for (b in 0 until 3) {
                    val row = base + b * framesPerChunk
                    spec.fill(0f, row, row + framesPerChunk)
                }
            }
            return spec
        }

        val cpuPool = Executors.newFixedThreadPool(4) { r ->
            Thread(r, "android-mdx-stft").apply { isDaemon = true }
        }
        val vocL: FloatArray
        val vocR: FloatArray
        val drumsL = FloatArray(total); val drumsR = FloatArray(total)
        val bassL = FloatArray(total); val bassR = FloatArray(total)
        val otherL = FloatArray(total); val otherR = FloatArray(total)
        try {
            var nextPrep: Future<FloatArray>? = cpuPool.submit(Callable { prepareMdx(0) })
            var pendingIstft: Future<Pair<FloatArray, FloatArray>>? = null
            var pendingStart = 0
            var pendingClen = 0

            fun drainPendingMdx() {
                val fut = pendingIstft ?: return
                val (waveL, waveR) = fut.get()
                for (i in 0 until pendingClen) {
                    val w = window[i]
                    instL[pendingStart + i] += waveL[i] * MDX_COMPENSATE * w
                    instR[pendingStart + i] += waveR[i] * MDX_COMPENSATE * w
                    weight[pendingStart + i] += w
                }
                pendingIstft = null
            }

            for (c in 0 until nChunks) {
                if (cancelled.get()) error("Cancelled.")
                val specIn = nextPrep!!.get()
                nextPrep = if (c + 1 < nChunks) cpuPool.submit(Callable { prepareMdx(c + 1) }) else null

                val shape = longArrayOf(1L, 4L, dimF.toLong(), framesPerChunk.toLong())
                val outArr: FloatArray
                OnnxTensor.createTensor(env, FloatBuffer.wrap(specIn), shape).use { inTensor ->
                    session.run(mapOf(inputName to inTensor)).use { results ->
                        val fb = (results[0] as OnnxTensor).floatBuffer
                        outArr = FloatArray(fb.remaining())
                        fb.get(outArr)
                    }
                }

                drainPendingMdx()
                pendingStart = c * stride
                pendingClen = minOf(seg, total - pendingStart)
                pendingIstft = cpuPool.submit(Callable {
                    val padReL = FloatArray(fullPlane)
                    val padImL = FloatArray(fullPlane)
                    val padReR = FloatArray(fullPlane)
                    val padImR = FloatArray(fullPlane)
                    System.arraycopy(outArr, 0, padReL, 0, planeSize)
                    System.arraycopy(outArr, planeSize, padImL, 0, planeSize)
                    System.arraycopy(outArr, planeSize * 2, padReR, 0, planeSize)
                    System.arraycopy(outArr, planeSize * 3, padImR, 0, planeSize)
                    val fL = cpuPool.submit(Callable {
                        StftUtils.istft(padReL, padImL, nFft, hop, framesPerChunk, seg, hann, normalized = false)
                    })
                    val fR = cpuPool.submit(Callable {
                        StftUtils.istft(padReR, padImR, nFft, hop, framesPerChunk, seg, hann, normalized = false)
                    })
                    fL.get() to fR.get()
                })
                onProgress((c + 1).toFloat() / nChunks, "MDX-Net chunk ${c + 1}/$nChunks")
            }
            drainPendingMdx()

            for (i in 0 until total) {
                val inv = 1f / weight[i].coerceAtLeast(1e-8f)
                instL[i] *= inv
                instR[i] *= inv
            }
            vocL = FloatArray(total) { left[it] - instL[it] }
            vocR = FloatArray(total) { right[it] - instR[it] }

            val delay = com.exo.musicplayer.data.audio.DspStemSplitter.FFT_SIZE
            val drumsOnly = com.exo.musicplayer.data.audio.StemMixState(enabled = true, vocals = 0f, drums = 1f, bass = 0f, other = 0f)
            val bassOnly = com.exo.musicplayer.data.audio.StemMixState(enabled = true, vocals = 0f, drums = 0f, bass = 1f, other = 0f)

            fun runAlignedDsp(
                mix: com.exo.musicplayer.data.audio.StemMixState,
                dstL: FloatArray,
                dstR: FloatArray
            ) {
                val splitter = com.exo.musicplayer.data.audio.DspStemSplitter(StemWavIo.SAMPLE_RATE)
                val blockFrames = 4096
                val buf = FloatArray(blockFrames * 2)
                val totalWithFlush = total + delay
                var pos = 0
                while (pos < totalWithFlush) {
                    val n = minOf(blockFrames, totalWithFlush - pos)
                    for (i in 0 until n) {
                        val src = pos + i
                        if (src < total) {
                            buf[i * 2] = instL[src]
                            buf[i * 2 + 1] = instR[src]
                        } else {
                            buf[i * 2] = 0f
                            buf[i * 2 + 1] = 0f
                        }
                    }
                    splitter.process(buf, n * 2, 2, mix)
                    for (i in 0 until n) {
                        val outIdx = pos + i - delay
                        if (outIdx in 0 until total) {
                            dstL[outIdx] = buf[i * 2]
                            dstR[outIdx] = buf[i * 2 + 1]
                        }
                    }
                    pos += n
                }
            }

            val drumsFut = cpuPool.submit(Callable { runAlignedDsp(drumsOnly, drumsL, drumsR) })
            val bassFut = cpuPool.submit(Callable { runAlignedDsp(bassOnly, bassL, bassR) })
            drumsFut.get()
            bassFut.get()
        } finally {
            cpuPool.shutdownNow()
        }
        for (i in 0 until total) {
            otherL[i] = instL[i] - drumsL[i] - bassL[i]
            otherR[i] = instR[i] - drumsR[i] - bassR[i]
        }
        return arrayOf(
            arrayOf(drumsL, drumsR),
            arrayOf(bassL, bassR),
            arrayOf(otherL, otherR),
            arrayOf(vocL, vocR)
        )
    }

    private fun runBsRoformerSw(
        env: OrtEnvironment,
        session: OrtSession,
        left: FloatArray,
        right: FloatArray,
        onProgress: (Float, String) -> Unit
    ): Array<Array<FloatArray>> {
        val total = left.size
        val seg = 176_400 // Fixed 4.0 s @ 44.1 kHz (T=345)
        val nFft = 2048
        val hop = 512
        val bins = nFft / 2 + 1 // 1025
        val hann = StftUtils.periodicHann(nFft)
        val overlap = seg / 4
        val stride = seg - overlap
        val numSegments = maxOf(1, (total - overlap + stride - 1) / stride)
        val fadeIn = FloatArray(overlap) { i -> i.toFloat() / overlap }
        val fadeOut = FloatArray(overlap) { i -> 1f - i.toFloat() / overlap }

        val out = Array(6) { Array(2) { FloatArray(total) } }
        val weight = FloatArray(total)
        val cL = FloatArray(seg)
        val cR = FloatArray(seg)
        val targetMapping = intArrayOf(1, 0, 2, 3, 4, 5) // [drums, bass, other, vocals, guitar, piano]

        for (c in 0 until numSegments) {
            if (cancelled.get()) error("Cancelled.")
            val start = c * stride
            val clen = minOf(seg, total - start)
            if (clen <= 0) break

            cL.fill(0f)
            cR.fill(0f)
            System.arraycopy(left, start, cL, 0, clen)
            System.arraycopy(right, start, cR, 0, clen)

            val (reL, imL) = StftUtils.stft(cL, nFft, hop, hann, normalized = false)
            val (reR, imR) = StftUtils.stft(cR, nFft, hop, hann, normalized = false)
            val numFrames = reL.size / bins
            val planeSize = bins * numFrames
            val specSize = 2 * planeSize

            val specRealIn = FloatArray(specSize)
            val specImagIn = FloatArray(specSize)
            System.arraycopy(reL, 0, specRealIn, 0, planeSize)
            System.arraycopy(reR, 0, specRealIn, planeSize, planeSize)
            System.arraycopy(imL, 0, specImagIn, 0, planeSize)
            System.arraycopy(imR, 0, specImagIn, planeSize, planeSize)

            val inShape = longArrayOf(1L, 2L, bins.toLong(), numFrames.toLong())
            OnnxTensor.createTensor(env, FloatBuffer.wrap(specRealIn), inShape).use { realTensor ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(specImagIn), inShape).use { imagTensor ->
                    session.run(mapOf("spec_real" to realTensor, "spec_imag" to imagTensor)).use { results ->
                        val outRealFb = (results[0] as OnnxTensor).floatBuffer
                        val outImagFb = (results[1] as OnnxTensor).floatBuffer
                        val outRealArr = FloatArray(outRealFb.remaining())
                        outRealFb.get(outRealArr)
                        val outImagArr = FloatArray(outImagFb.remaining())
                        outImagFb.get(outImagArr)
                        val perStem = 2 * planeSize
                        val stemRe = FloatArray(planeSize)
                        val stemIm = FloatArray(planeSize)
                        for (outIdx in 0 until 6) {
                            val src = targetMapping[outIdx]
                            for (ch in 0 until 2) {
                                val base = src * perStem + ch * planeSize
                                System.arraycopy(outRealArr, base, stemRe, 0, planeSize)
                                System.arraycopy(outImagArr, base, stemIm, 0, planeSize)
                                val wave = StftUtils.istft(stemRe, stemIm, nFft, hop, numFrames, seg, hann, normalized = false)
                                val dst = out[outIdx][ch]
                                for (i in 0 until clen) {
                                    var w = 1f
                                    if (c > 0 && i < overlap) w = fadeIn[i]
                                    if (c < numSegments - 1 && i >= seg - overlap) {
                                        w = fadeOut[i - (seg - overlap)]
                                    }
                                    dst[start + i] += wave[i] * w
                                }
                            }
                        }
                        for (i in 0 until clen) {
                            var w = 1f
                            if (c > 0 && i < overlap) w = fadeIn[i]
                            if (c < numSegments - 1 && i >= seg - overlap) {
                                w = fadeOut[i - (seg - overlap)]
                            }
                            weight[start + i] += w
                        }
                    }
                }
            }
            onProgress((c + 1).toFloat() / numSegments, "BS-RoFormer chunk ${c + 1}/$numSegments")
        }
        normalizeByWeight(out, weight)
        return out
    }

    private fun linearRampWindow(length: Int, overlap: Int): FloatArray {
        val w = FloatArray(length) { 1f }
        if (overlap <= 0) return w
        val denom = (overlap - 1).coerceAtLeast(1).toFloat()
        for (i in 0 until overlap) {
            val v = i / denom
            w[i] = v
            w[length - 1 - i] = v
        }
        return w
    }

    private fun normalizeByWeight(out: Array<Array<FloatArray>>, weight: FloatArray) {
        for (i in weight.indices) {
            val inv = 1f / weight[i].coerceAtLeast(1e-8f)
            for (s in out.indices) {
                out[s][0][i] *= inv
                out[s][1][i] *= inv
            }
        }
    }

    private fun matchMixGain(out: Array<Array<FloatArray>>, mixL: FloatArray, mixR: FloatArray) {
        val len = minOf(mixL.size, mixR.size)
        var dot = 0.0
        var sumSq = 0.0
        for (i in 0 until len) {
            val sL = (out[0][0][i] + out[1][0][i] + out[2][0][i] + out[3][0][i]).toDouble()
            val sR = (out[0][1][i] + out[1][1][i] + out[2][1][i] + out[3][1][i]).toDouble()
            dot += sL * mixL[i] + sR * mixR[i]
            sumSq += sL * sL + sR * sR
        }
        if (sumSq < 1e-10 || dot <= 0.0) return
        val alpha = (dot / sumSq).coerceIn(0.25, 2.0).toFloat()
        if (alpha in 0.99f..1.01f) return
        for (s in 0 until 4) {
            for (i in 0 until len) {
                out[s][0][i] *= alpha
                out[s][1][i] *= alpha
            }
        }
    }

    companion object {
        const val SCHEME = "lucense-stems"
        const val MAX_CACHE_BYTES = 500_000_000L
        const val MDX_N_FFT = 5120
        const val MDX_HOP = 1024
        const val MDX_DIM_F = 2560
        const val MDX_FRAMES = 256
        const val MDX_COMPENSATE = 1.019f
        val MOBILE_MODELS = listOf(
            com.exo.musicplayer.data.audio.OnnxStemModel.SCNET_BASE,
            com.exo.musicplayer.data.audio.OnnxStemModel.MDX_VOCALS
        )
    }
}
