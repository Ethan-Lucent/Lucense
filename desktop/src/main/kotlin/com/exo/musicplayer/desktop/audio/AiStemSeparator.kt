package com.exo.musicplayer.desktop.audio

import com.exo.musicplayer.data.audio.OnnxStemModel
import com.exo.musicplayer.data.audio.StemCacheFormat
import com.exo.musicplayer.data.audio.StemEngineMode
import com.exo.musicplayer.data.audio.StemHardwareInfo
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Observable state for the AI Stem Splitter (ONNX models + live CPU StemgenRT + legacy Python Demucs). */
data class AiSplitterStatus(
    val available: Boolean = false,
    val engineMode: StemEngineMode = StemEngineMode.AUTO,
    val activeBackendLabel: String = "",
    val hardwareInfo: StemHardwareInfo? = null,
    val scnetReady: Boolean = false,
    val mdxReady: Boolean = false,
    val mdxDeletable: Boolean = false,
    val stemgenRtReady: Boolean = false,
    val stemgenRtDeletable: Boolean = false,
    val roformerReady: Boolean = false,
    val roformerDeletable: Boolean = false,
    val liveNeuralActive: Boolean = false,
    val pythonDemucsInstalled: Boolean = false,
    val installingPythonDemucs: Boolean = false,
    val downloadingModel: OnnxStemModel? = null,
    val downloadProgress: Float = 0f,
    val installingGpuRuntime: Boolean = false,
    val separatingTrackPath: String? = null,
    val progress: Float = 0f,
    val stageMessage: String = "",
    val error: String? = null,
    val cacheBytes: Long = 0L
)

/**
 * Unified stem separation coordinator:
 *  - **SCNet Base (~41 MB, bundled offline)**: fast low-VRAM default for `AUTO` and `SCNET_ONNX`.
 *  - **StemgenRT Balanced (~31 MB)**: live 5.8 ms CPU streaming 4-stem neural model (0% GPU).
 *  - **MDX-Net Inst HQ4 (~56 MB)**: fast vocal/instrumental specialist.
 *  - **BS-RoFormer-SW FP16 (~336 MB)**: studio-quality 6→4 stem model (high VRAM).
 *  - **Python Demucs (`htdemucs`, optional legacy)**: heavy ~1.5–2.5 GB Python virtualenv.
 */
class AiStemSeparator(
    stemsRoot: File,
    val modelsRoot: File,
    val pythonRuntimeRoot: File = File(modelsRoot.parentFile ?: stemsRoot.parentFile ?: File("."), "demucs-runtime")
) {
    @Volatile
    var stemsRoot: File = stemsRoot
        private set

    val onnx = OnnxStemEngine(modelsRoot)
    val pythonDemucs = LegacyPythonDemucs(stemsRoot, pythonRuntimeRoot)

    /** Switches the active stem cache folder at runtime for both ONNX and Python Demucs backends. */
    fun setStemsRoot(dir: File) {
        stemsRoot = dir
        pythonDemucs.stemsRoot = dir
    }

    fun backendDisplayNames(id: String): Pair<String, String> = when (id) {
        OnnxStemModel.SCNET_BASE.id -> "SCNet Base" to "SCNet"
        OnnxStemModel.MDX_VOCALS.id -> "MDX-Net Inst HQ4" to "MDX"
        OnnxStemModel.STEMGEN_RT.id -> "StemgenRT" to "StemgenRT"
        OnnxStemModel.BS_ROFORMER_SW.id -> "BS-RoFormer-SW 6s" to "RoFormer 6s"
        PYTHON_BACKEND_ID -> "Python HTDemucs 6s" to "Demucs 6s"
        else -> "AI" to "AI Stems"
    }

    fun trackKey(file: File, model: OnnxStemModel): String = trackKey(file, model.id)

    fun trackKey(file: File, backendId: String): String {
        val ver = if (backendId == OnnxStemModel.BS_ROFORMER_SW.id || backendId == PYTHON_BACKEND_ID) "v3" else "v2"
        val raw = "$ver|$backendId|${file.absolutePath}|${file.length()}|${file.lastModified()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun loadStemsAt(file: File, dir: File, backendId: String = ""): StemFiles? {
        if (!dir.isDirectory) return null
        val (fullLabel, shortLabel) = if (backendId.isNotEmpty()) backendDisplayNames(backendId) else ("" to "")
        for (ext in CACHE_EXTENSIONS) {
            val stems = StemFiles(
                trackPath = file.absolutePath,
                vocals = File(dir, "vocals.$ext"),
                drums = File(dir, "drums.$ext"),
                bass = File(dir, "bass.$ext"),
                other = File(dir, "other.$ext"),
                backendLabel = fullLabel,
                backendShortLabel = shortLabel,
                guitar = File(dir, "guitar.$ext").takeIf { it.isFile && it.length() > 44L },
                piano = File(dir, "piano.$ext").takeIf { it.isFile && it.length() > 44L }
            )
            if (stems.allExist) {
                runCatching { dir.setLastModified(System.currentTimeMillis()) }
                return stems
            }
        }
        return null
    }

    /**
     * Returns cached v2 stems for [file].
     * When [mode] is specified, checks that mode's backend first; otherwise prefers highest-quality cache.
     */
    fun cachedStems(file: File, mode: StemEngineMode? = null): StemFiles? {
        if (mode != null) {
            if (mode == StemEngineMode.PYTHON_LEGACY) {
                return loadStemsAt(file, File(stemsRoot, trackKey(file, PYTHON_BACKEND_ID)), PYTHON_BACKEND_ID)
            }
            val resolved = resolveOnnxModel(mode)
            val model = if (mode == StemEngineMode.AUTO && !onnx.isModelAvailable(resolved) && onnx.isModelAvailable(OnnxStemModel.SCNET_BASE)) {
                OnnxStemModel.SCNET_BASE
            } else {
                resolved
            }
            return loadStemsAt(file, File(stemsRoot, trackKey(file, model)), model.id)
        }
        for (id in listOf(
            OnnxStemModel.BS_ROFORMER_SW.id,
            PYTHON_BACKEND_ID,
            OnnxStemModel.MDX_VOCALS.id,
            OnnxStemModel.SCNET_BASE.id,
            OnnxStemModel.STEMGEN_RT.id
        )) {
            loadStemsAt(file, File(stemsRoot, trackKey(file, id)), id)?.let { return it }
        }
        return null
    }

    /** Resolves which ONNX model should run for [mode] given detected [hw]. */
    fun resolveOnnxModel(mode: StemEngineMode, hw: StemHardwareInfo = StemHardwareProbe.detect()): OnnxStemModel = when (mode) {
        StemEngineMode.AUTO -> hw.recommendedModel
        StemEngineMode.STEMGEN_RT_LIVE -> OnnxStemModel.STEMGEN_RT
        StemEngineMode.MDX_VOCALS_ONNX -> OnnxStemModel.MDX_VOCALS
        StemEngineMode.SCNET_ONNX -> OnnxStemModel.SCNET_BASE
        StemEngineMode.BS_ROFORMER_ONNX -> OnnxStemModel.BS_ROFORMER_SW
        StemEngineMode.PYTHON_LEGACY -> OnnxStemModel.SCNET_BASE
    }

    fun describeBackend(mode: StemEngineMode, hw: StemHardwareInfo = StemHardwareProbe.detect()): String = when (mode) {
        StemEngineMode.AUTO -> {
            val model = hw.recommendedModel
            val name = when (model) {
                OnnxStemModel.BS_ROFORMER_SW -> "BS-RoFormer"
                OnnxStemModel.MDX_VOCALS -> "MDX-Net"
                OnnxStemModel.STEMGEN_RT -> "StemgenRT"
                OnnxStemModel.SCNET_BASE -> "SCNet"
            }
            "Auto → $name (${hw.acceleratorLabel})"
        }
        StemEngineMode.STEMGEN_RT_LIVE -> "StemgenRT Live (CPU · 5.8 ms · 0% GPU)"
        StemEngineMode.MDX_VOCALS_ONNX -> "MDX-Net Inst HQ4 (${hw.acceleratorLabel})"
        StemEngineMode.SCNET_ONNX -> "SCNet Base (${hw.acceleratorLabel})"
        StemEngineMode.BS_ROFORMER_ONNX -> "BS-RoFormer-SW (${hw.acceleratorLabel})"
        StemEngineMode.PYTHON_LEGACY -> "Python HTDemucs (Legacy · Heavy CPU)"
    }

    /**
     * Separates [file] into 4 stems using the active [mode].
     * Skips cache when [forceResplit] is true.
     */
    fun separate(
        file: File,
        mode: StemEngineMode = StemEngineMode.AUTO,
        cacheFormat: StemCacheFormat = StemCacheFormat.OPUS,
        forceResplit: Boolean = false,
        onProgress: (Float, String) -> Unit
    ): Result<StemFiles> {
        if (mode == StemEngineMode.PYTHON_LEGACY) {
            val key = trackKey(file, PYTHON_BACKEND_ID)
            val outDir = File(stemsRoot, key)
            if (!forceResplit) {
                loadStemsAt(file, outDir, PYTHON_BACKEND_ID)?.let {
                    onProgress(1f, "Loaded cached HTDemucs stems.")
                    return Result.success(it)
                }
            }
            val res = pythonDemucs.separate(file, outDir, cacheFormat, onProgress)
            if (res.isSuccess) enforceCacheLimit()
            return res
        }

        val targetModel = resolveOnnxModel(mode)
        val model = if (onnx.isModelAvailable(targetModel)) {
            targetModel
        } else if (mode == StemEngineMode.AUTO && onnx.isModelAvailable(OnnxStemModel.SCNET_BASE)) {
            OnnxStemModel.SCNET_BASE
        } else {
            targetModel
        }
        if (!forceResplit) {
            loadStemsAt(file, File(stemsRoot, trackKey(file, model)), model.id)?.let {
                onProgress(1f, "Loaded cached ${it.backendLabel.ifBlank { "AI" }} stems.")
                return Result.success(it)
            }
        }
        if (!onnx.isModelAvailable(model)) {
            val dl = onnx.downloadModel(model) { p, msg ->
                onProgress(p * 0.35f, msg)
            }
            if (dl.isFailure) return Result.failure(dl.exceptionOrNull()!!)
        }
        val key = trackKey(file, model)
        val outDir = File(stemsRoot, key)
        val tmpDir = File(stemsRoot, ".tmp-$key-${System.nanoTime()}")
        return try {
            val res = onnx.separate(file, model, tmpDir, cacheFormat = cacheFormat, onProgress = onProgress)
            if (res.isFailure) return res
            val produced = res.getOrThrow()
            val ext = produced.vocals.extension.ifBlank { cacheFormat.ext }
            outDir.mkdirs()
            // Remove any older extension files when re-splitting in a different cache format.
            outDir.listFiles()?.forEach { existing ->
                if (existing.isFile && !existing.name.endsWith(".$ext")) {
                    runCatching { existing.delete() }
                }
            }
            for (name in STEM_NAMES) {
                val src = File(tmpDir, "$name.$ext")
                if (src.isFile && src.length() > 44L) {
                    val dst = File(outDir, "$name.$ext")
                    Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
            val (fullLabel, shortLabel) = backendDisplayNames(model.id)
            val finalStems = StemFiles(
                trackPath = file.absolutePath,
                vocals = File(outDir, "vocals.$ext"),
                drums = File(outDir, "drums.$ext"),
                bass = File(outDir, "bass.$ext"),
                other = File(outDir, "other.$ext"),
                backendLabel = fullLabel,
                backendShortLabel = shortLabel,
                guitar = File(outDir, "guitar.$ext").takeIf { it.isFile && it.length() > 44L },
                piano = File(outDir, "piano.$ext").takeIf { it.isFile && it.length() > 44L }
            )
            enforceCacheLimit()
            Result.success(finalStems)
        } finally {
            runCatching { tmpDir.deleteRecursively() }
        }
    }

    fun cancel() {
        onnx.cancel()
        pythonDemucs.cancel()
    }

    fun shutdown() {
        onnx.shutdown()
        pythonDemucs.cancel()
    }

    fun cacheSizeBytes(): Long = runCatching {
        if (!stemsRoot.isDirectory) return 0L
        stemsRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }.getOrDefault(0L)

    /** Evicts oldest cached tracks until total cache size is under [maxBytes]. */
    fun enforceCacheLimit(maxBytes: Long = DEFAULT_CACHE_LIMIT_BYTES) {
        runCatching {
            if (!stemsRoot.isDirectory) return
            val dirs = stemsRoot.listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith(".tmp-") }
                ?.sortedBy { it.lastModified() }
                ?: return
            var total = dirs.sumOf { d -> d.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
            for (d in dirs) {
                if (total <= maxBytes) break
                val size = d.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                if (d.deleteRecursively()) total -= size
            }
        }
    }

    fun clearCache(): Long {
        if (!stemsRoot.isDirectory) return 0L
        var removed = 0L
        stemsRoot.listFiles()?.forEach { child ->
            if (!child.name.startsWith(".tmp-")) {
                val size = child.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                if (runCatching { child.deleteRecursively() }.getOrDefault(false)) {
                    removed += size
                }
            }
        }
        return removed
    }

    companion object {
        const val DEFAULT_CACHE_LIMIT_BYTES = 1_500_000_000L
        const val PYTHON_BACKEND_ID = "python_htdemucs_6s"
        private val STEM_NAMES = listOf("vocals", "drums", "bass", "other", "guitar", "piano")
        private val CACHE_EXTENSIONS = listOf("opus", "flac", "wav")
    }
}
