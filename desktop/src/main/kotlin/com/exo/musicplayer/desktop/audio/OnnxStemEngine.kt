package com.exo.musicplayer.desktop.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtProvider
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.exo.musicplayer.data.audio.OnnxStemModel
import com.exo.musicplayer.data.audio.StemCacheFormat
import com.exo.musicplayer.data.audio.StemHardwareInfo
import com.exo.musicplayer.data.audio.StemWavIo
import com.exo.musicplayer.data.audio.StemgenRtSpec
import com.exo.musicplayer.data.audio.StftUtils
import com.exo.musicplayer.desktop.data.ToolPaths
import com.exo.musicplayer.desktop.system.Platform
import com.exo.musicplayer.desktop.system.WindowsGraphicsGuard
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Detects ONNX Runtime hardware acceleration capabilities to auto-select between
 * **Model A (`BS-RoFormer-SW`)** for GPU-accelerated desktops and
 * **Model B (`SCNet Base`)** for CPU-only desktops.
 */
object StemHardwareProbe {

    @Volatile
    private var cached: StemHardwareInfo? = null

    fun detect(): StemHardwareInfo {
        cached?.let { return it }
        val info = runCatching { probeInternal() }.getOrElse {
            StemHardwareInfo(
                hasGpuAccelerator = false,
                acceleratorLabel = "CPU (${cpuThreads()} threads)",
                recommendedModel = OnnxStemModel.SCNET_BASE,
                gpuName = runCatching { detectDiscreteGpuName() }.getOrNull(),
                gpuRuntimeInstalled = runCatching { OnnxGpuRuntime.detectNativeDir() != null }.getOrDefault(false),
                gpuDepsInstalled = runCatching {
                    if (Platform.isWindows) OnnxGpuRuntime.hasBundledWindowsCudaLibs() else false
                }.getOrDefault(false)
            )
        }
        cached = info
        return info
    }

    fun clearCache() {
        cached = null
    }

    private fun cpuThreads(): Int = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 8)

    private data class ProbeResult(
        val providers: Set<OrtProvider>,
        val gpuError: String?
    )

    private fun probeInternal(): StemHardwareInfo {
        if (!OnnxGpuRuntime.hasNativeRuntime()) {
            return StemHardwareInfo(
                hasGpuAccelerator = false,
                acceleratorLabel = "DSP only (ONNX unavailable on ${System.getProperty("os.arch")})",
                recommendedModel = OnnxStemModel.SCNET_BASE
            )
        }
        val probe = probeProvidersViaWorker()
        val providers = probe.providers
        val gpuName = detectDiscreteGpuName()
        val runtimeInstalled = OnnxGpuRuntime.detectNativeDir() != null
        val depsInstalled = if (Platform.isWindows) OnnxGpuRuntime.hasBundledWindowsCudaLibs() else runtimeInstalled
        val hasCuda = OrtProvider.CUDA in providers
        val hasRocm = OrtProvider.ROCM in providers
        val hasDml = OrtProvider.DIRECT_ML in providers
        val hasCoreMl = OrtProvider.CORE_ML in providers

        // Default AUTO to fast, bundled, low-VRAM SCNet Base so users never hit surprise
        // 336 MB BS-RoFormer VRAM spikes; BS-RoFormer remains selectable as Studio mode.
        return when {
            hasCuda -> StemHardwareInfo(
                hasGpuAccelerator = true,
                acceleratorLabel = gpuName?.let { "CUDA · $it" } ?: "CUDA GPU",
                recommendedModel = OnnxStemModel.SCNET_BASE,
                gpuName = gpuName,
                gpuRuntimeInstalled = runtimeInstalled,
                gpuDepsInstalled = depsInstalled
            )
            hasRocm -> StemHardwareInfo(
                hasGpuAccelerator = true,
                acceleratorLabel = gpuName?.let { "ROCm · $it" } ?: "ROCm GPU",
                recommendedModel = OnnxStemModel.SCNET_BASE,
                gpuName = gpuName,
                gpuRuntimeInstalled = runtimeInstalled,
                gpuDepsInstalled = depsInstalled
            )
            hasDml -> StemHardwareInfo(
                hasGpuAccelerator = true,
                acceleratorLabel = gpuName?.let { "DirectML · $it" } ?: "DirectML GPU",
                recommendedModel = OnnxStemModel.SCNET_BASE,
                gpuName = gpuName,
                gpuRuntimeInstalled = runtimeInstalled,
                gpuDepsInstalled = depsInstalled
            )
            hasCoreMl && isAppleSilicon() -> StemHardwareInfo(
                hasGpuAccelerator = true,
                acceleratorLabel = "CoreML · Apple Silicon",
                recommendedModel = OnnxStemModel.SCNET_BASE,
                gpuName = "Apple Silicon",
                gpuRuntimeInstalled = runtimeInstalled,
                gpuDepsInstalled = depsInstalled
            )
            else -> {
                val hint = if (gpuName != null) "CPU (${cpuThreads()}t) · GPU EP unavailable" else "CPU (${cpuThreads()}t)"
                val resolvedError = if (runtimeInstalled) {
                    if (Platform.isWindows) {
                        val libDir = File(OnnxGpuRuntime.runtimeRoot, "lib")
                        val cudaProvider = File(libDir, "onnxruntime_providers_cuda.dll")
                        val cudaMajor = if (cudaProvider.length() > OnnxGpuRuntime.WINDOWS_CUDA12_MIN_PROVIDER_BYTES) {
                            12
                        } else {
                            detectCudaMajorVersion() ?: 12
                        }
                        val searchDirs = buildList {
                            if (libDir.isDirectory) add(libDir)
                            addAll(OnnxGpuRuntime.discoverWindowsCudaAndCudnnDirs(preferredCudaMajor = cudaMajor))
                        }
                        OnnxGpuRuntime.formatWindowsCudaError(
                            probe.gpuError,
                            cudaMajor,
                            searchDirs,
                            bundledDepsInstalled = depsInstalled
                        ) ?: "CUDA runtime is downloaded, but GPU initialization failed."
                    } else {
                        probe.gpuError?.removePrefix("CUDA: ")?.trim()?.takeIf { it.isNotBlank() }
                            ?: "CUDA runtime is downloaded, but GPU initialization failed."
                    }
                } else {
                    probe.gpuError
                }
                StemHardwareInfo(
                    hasGpuAccelerator = false,
                    acceleratorLabel = hint,
                    recommendedModel = OnnxStemModel.SCNET_BASE,
                    gpuName = gpuName,
                    gpuRuntimeInstalled = runtimeInstalled,
                    gpuDepsInstalled = depsInstalled,
                    gpuError = resolvedError
                )
            }
        }
    }

    private fun probeProvidersViaWorker(): ProbeResult {
        val first = runProbeWorker(cpuOnly = false)
        if (first != null) return first
        val fallbackError = if (OnnxGpuRuntime.detectNativeDir() != null) {
            "ONNX GPU worker failed to initialize."
        } else {
            null
        }
        val cpu = runProbeWorker(cpuOnly = true)
        return ProbeResult(providers = cpu?.providers ?: emptySet(), gpuError = fallbackError)
    }

    private fun runProbeWorker(cpuOnly: Boolean): ProbeResult? = runCatching {
        val args = if (cpuOnly) arrayOf(OnnxStemWorker.CPU_ONLY_FLAG, "probe") else arrayOf("probe")
        val p = OnnxStemWorker.startProcess(*args)
        val output = StringBuilder()
        val reader = kotlin.concurrent.thread(isDaemon = true) {
            runCatching { output.append(p.inputStream.bufferedReader().readText()) }
        }
        val done = p.waitFor(15, TimeUnit.SECONDS)
        if (!done) {
            p.destroyForcibly()
            return@runCatching null
        }
        reader.join(2_000)
        val text = output.toString()
        val gpuErrors = text.lineSequence().filter { it.startsWith("GPU_ERROR=") }.toList()
        gpuErrors.forEach { errLine ->
            System.err.println("Lucense [onnx-worker]: $errLine")
        }
        if (p.exitValue() != 0) return@runCatching null
        val line = text.lineSequence().firstOrNull { it.startsWith("PROVIDERS=") }
            ?: return@runCatching null
        val providers = line.removePrefix("PROVIDERS=").split(',')
            .mapNotNull { name -> OrtProvider.entries.firstOrNull { it.name == name.trim() } }
            .toSet()
        val firstErr = gpuErrors.firstOrNull()?.removePrefix("GPU_ERROR=")?.trim()?.takeIf { it.isNotBlank() }
        ProbeResult(providers = providers, gpuError = firstErr)
    }.getOrNull()

    fun detectCudaMajorVersion(): Int? {
        if (Platform.isWindows) {
            val cudaPath = System.getenv("CUDA_PATH").orEmpty()
            val winMatch = Regex("""v(\d+)\.""").find(cudaPath)
            if (winMatch != null) return winMatch.groupValues[1].toIntOrNull()
        }
        if (Platform.isLinux) {
            val libDirs = listOf("/opt/cuda/lib64", "/usr/local/cuda/lib64", "/usr/lib", "/usr/lib/x86_64-linux-gnu")
            for (dir in libDirs) {
                if (File(dir, "libcudart.so.13").exists()) return 13
                if (File(dir, "libcudart.so.12").exists()) return 12
            }
        }
        return runCatching {
            val p = ProcessBuilder("nvidia-smi")
                .redirectErrorStream(true)
                .start()
            val done = p.waitFor(2, TimeUnit.SECONDS)
            if (!done) {
                p.destroyForcibly()
                return@runCatching null
            }
            if (p.exitValue() != 0) return@runCatching null
            val text = p.inputStream.bufferedReader().readText()
            val match = Regex("""CUDA(?:\s+UMD)?\s+Version:\s*(\d+)\.""").find(text)
            match?.groupValues?.get(1)?.toIntOrNull()
        }.getOrNull()
    }

    private fun isAppleSilicon(): Boolean {
        val arch = System.getProperty("os.arch").orEmpty().lowercase()
        return Platform.isMac && (arch == "aarch64" || arch == "arm64")
    }

    internal fun pickNvidiaAdapterName(adapters: List<String>): String? =
        adapters.firstOrNull { it.contains("nvidia", ignoreCase = true) }?.trim()?.takeIf { it.isNotEmpty() }

    private fun detectDiscreteGpuName(): String? {
        if (Platform.isMac) return if (isAppleSilicon()) "Apple Silicon" else null
        if (Platform.isWindows) {
            pickNvidiaAdapterName(WindowsGraphicsGuard.readWindowsGpuAdapters())?.let { return it }
        }
        val candidates = if (Platform.isWindows) {
            buildList {
                add("nvidia-smi")
                System.getenv("SystemRoot")?.takeIf { it.isNotBlank() }?.let { sysRoot ->
                    val path = "$sysRoot\\System32\\nvidia-smi.exe"
                    if (File(path).isFile) add(path)
                }
                val nvsmiPath = """C:\Program Files\NVIDIA Corporation\NVSMI\nvidia-smi.exe"""
                if (File(nvsmiPath).isFile) add(nvsmiPath)
            }.distinct()
        } else {
            listOf("nvidia-smi")
        }
        for (exe in candidates) {
            val found = runCatching {
                val p = ProcessBuilder(exe, "--query-gpu=name", "--format=csv,noheader")
                    .redirectErrorStream(true)
                    .start()
                val done = p.waitFor(5, TimeUnit.SECONDS)
                if (!done) {
                    p.destroyForcibly()
                    return@runCatching null
                }
                if (p.exitValue() != 0) return@runCatching null
                p.inputStream.bufferedReader().readText().lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.isNotEmpty() }
            }.getOrNull()
            if (found != null) return found
        }
        return null
    }
}

/**
 * Pure JVM/Kotlin ONNX Runtime stem separator supporting both:
 * - **BS-RoFormer-SW FP16** (`bs_roformer_sw_6stem_fp16.onnx`, ~336 MiB, 6-stem STFT transformer mapped to 4 stems)
 * - **SCNet Base** (`scnet.onnx`, ~40.8 MiB, STFT spectrogram in / 4-stem spectrogram out)
 *
 * Requires zero Python installation and shares the exact same algorithm & tensor contract
 * with the Android ONNX engine.
 */
class OnnxStemEngine(private val modelsRoot: File) {

    @Volatile
    private var cancelled = AtomicBoolean(false)

    @Volatile
    private var activeConnection: HttpURLConnection? = null

    @Volatile
    private var activeProcess: Process? = null

    private val daemonLock = Any()
    private var warmProcess: Process? = null
    private var warmWriter: BufferedWriter? = null
    private var warmReader: BufferedReader? = null
    private var warmCpuOnly: Boolean = false

    fun cancel() {
        cancelled.set(true)
        runCatching { activeConnection?.disconnect() }
        val p = activeProcess
        activeProcess = null
        runCatching { p?.destroyForcibly() }
        shutdown()
    }

    /** Force-stops any warm ONNX worker daemon to immediately release RAM/VRAM. */
    fun shutdown() {
        synchronized(daemonLock) {
            runCatching { warmWriter?.close() }
            runCatching { warmReader?.close() }
            warmProcess?.let { proc ->
                runCatching { proc.destroyForcibly() }
            }
            warmProcess = null
            warmWriter = null
            warmReader = null
        }
    }

    fun resetCancel() {
        cancelled.set(false)
    }

    /** Returns the local ONNX file for [model] (checking bundled resources first). */
    fun findModelFile(model: OnnxStemModel): File? {
        val bundled = when (model) {
            OnnxStemModel.SCNET_BASE -> ToolPaths.bundledScnetModel
            OnnxStemModel.BS_ROFORMER_SW -> ToolPaths.bundledRoformerModel
            OnnxStemModel.MDX_VOCALS, OnnxStemModel.STEMGEN_RT -> null
        }
        if (bundled != null && bundled.isFile && bundled.length() > 1_000_000L) return bundled
        val downloaded = File(modelsRoot, model.fileName)
        return downloaded.takeIf { it.isFile && it.length() > 1_000_000L }
    }

    fun isModelAvailable(model: OnnxStemModel): Boolean = findModelFile(model) != null

    /** True only when the model was downloaded into [modelsRoot] (and can be deleted by the user). */
    fun isModelDeletable(model: OnnxStemModel): Boolean =
        File(modelsRoot, model.fileName).let { it.isFile && it.length() > 1_000_000L }

    fun deleteDownloadedModel(model: OnnxStemModel): Boolean {
        val f = File(modelsRoot, model.fileName)
        return f.isFile && f.delete()
    }

    /** Downloads [model] into [modelsRoot], verifying its exact SHA-256 checksum. */
    fun downloadModel(model: OnnxStemModel, onProgress: (Float, String) -> Unit): Result<File> {
        resetCancel()
        findModelFile(model)?.let {
            onProgress(1f, "${model.label} is ready.")
            return Result.success(it)
        }
        modelsRoot.mkdirs()
        val dest = File(modelsRoot, model.fileName)
        val part = File(modelsRoot, "${model.fileName}.part")
        return try {
            onProgress(0f, "Connecting to download ${model.label}…")
            var currentUrl = model.url
            var conn: HttpURLConnection? = null
            for (hop in 0..8) {
                val c = (URI.create(currentUrl).toURL().openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "Lucense-Desktop")
                }
                activeConnection = c
                val code = c.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = c.getHeaderField("Location")
                        ?: error("Redirect without Location header while downloading ${model.label}.")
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
            var downloaded = 0L
            var lastReported = -1
            connection.inputStream.use { ins ->
                BufferedOutputStream(FileOutputStream(part), 65_536).use { out ->
                    val buf = ByteArray(65_536)
                    while (true) {
                        if (cancelled.get()) error("Download cancelled.")
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 99)
                        if (pct != lastReported) {
                            lastReported = pct
                            val mbDone = downloaded / (1024.0 * 1024.0)
                            val mbAll = total / (1024.0 * 1024.0)
                            onProgress(pct / 100f, "Downloading ${model.label}… %.1f / %.1f MB".format(mbDone, mbAll))
                        }
                    }
                }
            }
            activeConnection = null
            onProgress(0.99f, "Verifying ${model.label} integrity…")
            val sha = StemWavIo.sha256Hex(part)
            if (!sha.equals(model.sha256, ignoreCase = true)) {
                part.delete()
                error("Checksum mismatch for ${model.label}. Please retry the download.")
            }
            Files.move(part.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
            onProgress(1f, "${model.label} ready.")
            Result.success(dest)
        } catch (t: Throwable) {
            activeConnection = null
            part.delete()
            Result.failure(t)
        }
    }

    /**
     * Downloads Microsoft's official GPU-enabled ONNX Runtime `1.32.0` archive (plus, on
     * Windows, the pinned official NVIDIA CUDA 12.9 + cuDNN 9.29 DLL wheels verified by SHA-256)
     * into `AppDirs.root/stem-runtime/`. Clears [StemHardwareProbe]'s cache on success.
     */
    fun downloadGpuRuntime(forceReinstall: Boolean = false, onProgress: (Float, String) -> Unit): Result<File> {
        resetCancel()
        shutdown()
        val isWin = Platform.isWindows
        if (!isWin && !Platform.isLinux) {
            return Result.failure(UnsupportedOperationException("CUDA GPU runtime download is only supported on Linux and Windows."))
        }
        val runtimeRoot = OnnxGpuRuntime.runtimeRoot.also { it.mkdirs() }
        val libDir = File(runtimeRoot, "lib").apply { mkdirs() }

        return if (isWin) {
            downloadWindowsCudaBundle(runtimeRoot, libDir, forceReinstall, onProgress)
        } else {
            downloadLinuxCudaRuntime(runtimeRoot, libDir, onProgress)
        }
    }

    private fun downloadWindowsCudaBundle(
        runtimeRoot: File,
        libDir: File,
        forceReinstall: Boolean,
        onProgress: (Float, String) -> Unit
    ): Result<File> {
        data class BundleItem(
            val label: String,
            val fileName: String,
            val url: String,
            val sizeBytes: Long,
            val sha256: String?
        )
        var currentArchive: File? = null
        return try {
            // Remove any old shim first so DLLs aren't locked/stale.
            runtimeRoot.listFiles()?.filter { it.name.startsWith(".active-") }?.forEach { it.deleteRecursively() }
            if (forceReinstall) {
                libDir.listFiles()
                    ?.filter { it.name.lowercase().endsWith(".dll") || it.name == ".cuda-bundle-tag" }
                    ?.forEach { it.delete() }
            }

            val hasCuda12Ort = !forceReinstall &&
                File(libDir, "onnxruntime.dll").isFile &&
                File(libDir, "onnxruntime_providers_cuda.dll").let {
                    it.isFile && it.length() > OnnxGpuRuntime.WINDOWS_CUDA12_MIN_PROVIDER_BYTES
                }

            val items = buildList {
                if (!hasCuda12Ort) {
                    val fileName = "onnxruntime-win-x64-gpu_cuda12-1.32.0.zip"
                    add(
                        BundleItem(
                            label = "ONNX CUDA 12 Runtime",
                            fileName = fileName,
                            url = "https://github.com/microsoft/onnxruntime/releases/download/v1.32.0/$fileName",
                            sizeBytes = 463_262_000L,
                            sha256 = null
                        )
                    )
                }
                for (wheel in OnnxGpuRuntime.WINDOWS_CUDA12_WHEELS) {
                    val marker = File(libDir, wheel.markerDll)
                    if (forceReinstall || !marker.isFile || marker.length() <= 0L) {
                        add(
                            BundleItem(
                                label = wheel.label,
                                fileName = "${wheel.markerDll.removeSuffix(".dll")}.whl",
                                url = wheel.url,
                                sizeBytes = wheel.sizeBytes,
                                sha256 = wheel.sha256
                            )
                        )
                    }
                }
            }

            val grandTotal = items.sumOf { it.sizeBytes }.coerceAtLeast(1L)
            var completedBefore = 0L

            items.forEachIndexed { idx, item ->
                if (cancelled.get()) error("Download cancelled.")
                val part = File(runtimeRoot, "${item.fileName}.part")
                currentArchive = part
                val stepLabel = "${item.label} (${idx + 1}/${items.size})"
                onProgress((completedBefore.toDouble() / grandTotal).toFloat() * 0.94f, "Connecting for $stepLabel…")
                var lastPct = -1
                val actualBytes = downloadFileWithRedirects(item.url, part, item.sizeBytes) { done, total ->
                    val overall = ((completedBefore + done).toDouble() / grandTotal).coerceIn(0.0, 1.0)
                    val pct = (overall * 100.0).toInt()
                    if (pct != lastPct) {
                        lastPct = pct
                        val mbDone = done / (1024.0 * 1024.0)
                        val mbAll = total / (1024.0 * 1024.0)
                        onProgress(
                            (overall * 0.94).toFloat(),
                            "Downloading $stepLabel… %.1f / %.1f MB".format(mbDone, mbAll)
                        )
                    }
                }
                if (cancelled.get()) error("Download cancelled.")
                item.sha256?.let { expected ->
                    onProgress(
                        (((completedBefore + actualBytes).toDouble() / grandTotal).coerceIn(0.0, 1.0) * 0.94).toFloat(),
                        "Verifying $stepLabel…"
                    )
                    val got = StemWavIo.sha256Hex(part)
                    if (!got.equals(expected, ignoreCase = true)) {
                        part.delete()
                        error("Checksum mismatch for ${item.label}. Please retry the download.")
                    }
                }
                onProgress(
                    (((completedBefore + actualBytes).toDouble() / grandTotal).coerceIn(0.0, 1.0) * 0.94).toFloat(),
                    "Extracting $stepLabel…"
                )
                java.util.zip.ZipInputStream(part.inputStream().buffered()).use { zis ->
                    while (true) {
                        if (cancelled.get()) error("Download cancelled.")
                        val entry = zis.nextEntry ?: break
                        if (!entry.isDirectory) {
                            val norm = entry.name.replace('\\', '/')
                            val name = norm.substringAfterLast('/')
                            if (name.lowercase().endsWith(".dll") && (norm.contains("/lib/") || norm.contains("/bin/"))) {
                                File(libDir, name).outputStream().buffered().use { out -> zis.copyTo(out) }
                            }
                        }
                        zis.closeEntry()
                    }
                }
                part.delete()
                currentArchive = null
                completedBefore += item.sizeBytes
            }

            if (!File(libDir, "onnxruntime.dll").isFile || !File(libDir, "onnxruntime_providers_cuda.dll").isFile) {
                error("Downloaded runtime did not contain onnxruntime.dll and onnxruntime_providers_cuda.dll.")
            }
            if (!OnnxGpuRuntime.hasBundledWindowsCudaLibs(libDir)) {
                error("One or more NVIDIA CUDA 12.9 / cuDNN 9.29 DLLs were missing after extraction.")
            }
            File(libDir, ".cuda-bundle-tag").writeText(OnnxGpuRuntime.WINDOWS_CUDA_BUNDLE_TAG)
            runtimeRoot.listFiles()?.filter { it.name.startsWith(".active-") }?.forEach { it.deleteRecursively() }
            StemHardwareProbe.clearCache()
            onProgress(1f, "CUDA 12.9 + cuDNN 9.29 installed.")
            Result.success(libDir)
        } catch (t: Throwable) {
            activeConnection = null
            currentArchive?.delete()
            Result.failure(t)
        }
    }

    private fun downloadLinuxCudaRuntime(
        runtimeRoot: File,
        libDir: File,
        onProgress: (Float, String) -> Unit
    ): Result<File> {
        val cudaMajor = StemHardwareProbe.detectCudaMajorVersion() ?: 12
        val cudaTag = if (cudaMajor >= 13) "cuda13" else "cuda12"
        val fileName = "onnxruntime-linux-x64-gpu_$cudaTag-1.32.0.tgz"
        val url = "https://github.com/microsoft/onnxruntime/releases/download/v1.32.0/$fileName"
        val archive = File(runtimeRoot, "$fileName.part")
        return try {
            onProgress(0f, "Connecting to download ONNX CUDA runtime ($cudaTag)…")
            var lastPct = -1
            downloadFileWithRedirects(url, archive, 250_000_000L) { downloaded, total ->
                val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 99)
                if (pct != lastPct) {
                    lastPct = pct
                    val mbDone = downloaded / (1024.0 * 1024.0)
                    val mbAll = total / (1024.0 * 1024.0)
                    onProgress((pct / 100f) * 0.85f, "Downloading CUDA runtime… %.1f / %.1f MB".format(mbDone, mbAll))
                }
            }
            if (cancelled.get()) error("Download cancelled.")
            onProgress(0.88f, "Extracting CUDA runtime libraries…")
            val p = ProcessBuilder(
                "tar", "-xzf", archive.absolutePath,
                "--strip-components=2", "-C", libDir.absolutePath,
                "--wildcards", "*/lib/libonnxruntime*.so*"
            ).redirectErrorStream(true).start()
            val errOut = p.inputStream.bufferedReader().readText()
            if (p.waitFor() != 0) error("Failed to extract CUDA runtime: ${errOut.take(200)}")
            archive.delete()
            val hasOrt = File(libDir, "libonnxruntime.so").isFile
            val hasGpu = File(libDir, "libonnxruntime_providers_cuda.so").isFile ||
                File(libDir, "libonnxruntime_providers_rocm.so").isFile
            if (!hasOrt || !hasGpu) {
                error("Downloaded archive did not contain libonnxruntime.so and GPU provider libraries.")
            }
            runtimeRoot.listFiles()?.filter { it.name.startsWith(".active-") }?.forEach { it.deleteRecursively() }
            StemHardwareProbe.clearCache()
            onProgress(1f, "CUDA runtime installed.")
            Result.success(libDir)
        } catch (t: Throwable) {
            activeConnection = null
            archive.delete()
            Result.failure(t)
        }
    }

    private fun downloadFileWithRedirects(
        url: String,
        dest: File,
        fallbackTotal: Long,
        onBytes: (Long, Long) -> Unit
    ): Long {
        var currentUrl = url
        var conn: HttpURLConnection? = null
        for (hop in 0..8) {
            val c = (URI.create(currentUrl).toURL().openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Lucense-Desktop")
            }
            activeConnection = c
            val code = c.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = c.getHeaderField("Location")
                    ?: error("Redirect without Location header while downloading ${dest.name}.")
                c.disconnect()
                currentUrl = URI.create(currentUrl).resolve(loc).toString()
                continue
            }
            if (code !in 200..299) {
                c.disconnect()
                error("HTTP $code downloading ${dest.name}.")
            }
            conn = c
            break
        }
        val connection = conn ?: error("Too many redirects downloading ${dest.name}.")
        val total = connection.contentLengthLong.takeIf { it > 0L } ?: fallbackTotal
        var downloaded = 0L
        connection.inputStream.use { ins ->
            BufferedOutputStream(FileOutputStream(dest), 65_536).use { out ->
                val buf = ByteArray(65_536)
                while (true) {
                    if (cancelled.get()) error("Download cancelled.")
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    downloaded += n
                    onBytes(downloaded, total)
                }
            }
        }
        activeConnection = null
        return downloaded
    }

    /**
     * Runs ONNX separation on [file] using [model] inside an isolated child JVM worker daemon
     * (`--onnx-stem-worker daemon`), keeping the loaded GPU/CPU session warm across back-to-back
     * songs while avoiding native `libstdc++` symbol conflicts with Skiko on Linux.
     */
    fun separate(
        file: File,
        model: OnnxStemModel,
        outDir: File,
        cacheFormat: StemCacheFormat = StemCacheFormat.OPUS,
        onProgress: (Float, String) -> Unit
    ): Result<StemFiles> {
        resetCancel()
        if (!OnnxGpuRuntime.hasNativeRuntime()) {
            return Result.failure(
                UnsupportedOperationException(
                    "AI ONNX stem separation is not available on ${System.getProperty("os.name")} (${System.getProperty("os.arch")}); use Instant DSP stems instead."
                )
            )
        }
        val modelFile = findModelFile(model)
            ?: return Result.failure(IllegalStateException("${model.label} is not downloaded yet."))
        val attempt = runViaDaemon(
            file, model, modelFile, outDir, cacheFormat,
            cpuOnly = (model == OnnxStemModel.STEMGEN_RT),
            onProgress = onProgress
        )
        if (attempt.isSuccess || cancelled.get()) return attempt
        val msg = attempt.exceptionOrNull()?.message.orEmpty()
        val isNativeLoadError = msg.contains("UnsatisfiedLinkError", ignoreCase = true) ||
            msg.contains("not found at", ignoreCase = true) ||
            msg.contains("mismatch between the ORT class files", ignoreCase = true) ||
            msg.contains("cannot open shared object", ignoreCase = true)
        if (!isNativeLoadError) return attempt
        System.err.println("Lucense [onnx-worker]: GPU runtime load failed, retrying on CPU: $msg")
        onProgress(0.02f, "GPU runtime unavailable — retrying ${model.label} on CPU…")
        shutdown()
        return runViaDaemon(file, model, modelFile, outDir, cacheFormat, cpuOnly = true, onProgress = onProgress)
    }

    private fun ensureDaemonLocked(cpuOnly: Boolean): Pair<BufferedWriter, BufferedReader> {
        val current = warmProcess
        val w = warmWriter
        val r = warmReader
        if (current != null && current.isAlive && warmCpuOnly == cpuOnly && w != null && r != null) {
            return w to r
        }
        shutdown()
        val args = if (cpuOnly) arrayOf(OnnxStemWorker.CPU_ONLY_FLAG, "daemon") else arrayOf("daemon")
        val proc = OnnxStemWorker.startProcess(*args)
        val writer = BufferedWriter(OutputStreamWriter(proc.outputStream, Charsets.UTF_8))
        val reader = BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8))
        warmProcess = proc
        warmWriter = writer
        warmReader = reader
        warmCpuOnly = cpuOnly
        return writer to reader
    }

    private fun runViaDaemon(
        file: File,
        model: OnnxStemModel,
        modelFile: File,
        outDir: File,
        cacheFormat: StemCacheFormat,
        cpuOnly: Boolean,
        onProgress: (Float, String) -> Unit
    ): Result<StemFiles> {
        outDir.mkdirs()
        // Retry once if a previously warm daemon exited from its idle timeout right before our write.
        for (tryIdx in 0..1) {
            if (cancelled.get()) return Result.failure(IllegalStateException("Separation cancelled."))
            try {
                onProgress(0.02f, if (tryIdx == 0) "Preparing ${model.label} worker…" else "Restarting ${model.label} worker…")
                val (writer, reader) = synchronized(daemonLock) { ensureDaemonLocked(cpuOnly) }
                val cleanModel = modelFile.absolutePath.replace('\t', ' ')
                val cleanAudio = file.absolutePath.replace('\t', ' ')
                val cleanOut = outDir.absolutePath.replace('\t', ' ')
                val cmd = "SEPARATE\t${model.id}\t$cleanModel\t$cleanAudio\t$cleanOut\t${cacheFormat.ext}"
                writer.write(cmd)
                writer.newLine()
                writer.flush()

                var lastError: String? = null
                var done = false
                val lastLines = ArrayDeque<String>(12)
                while (true) {
                    if (cancelled.get()) {
                        shutdown()
                        return Result.failure(IllegalStateException("Separation cancelled."))
                    }
                    val rawLine = reader.readLine() ?: break
                    val line = rawLine.trim()
                    if (line.isEmpty()) continue
                    if (line == "DONE") {
                        done = true
                        break
                    } else if (line.startsWith("PROGRESS ")) {
                        val rest = line.removePrefix("PROGRESS ").trim()
                        val space = rest.indexOf(' ')
                        val pct = (if (space > 0) rest.substring(0, space) else rest).toFloatOrNull()
                        val msg = if (space > 0) rest.substring(space + 1).trim() else ""
                        if (pct != null) onProgress(pct.coerceIn(0f, 1f), msg)
                    } else if (line.startsWith("ERROR ")) {
                        System.err.println("Lucense [onnx-worker]: $line")
                        lastError = line.removePrefix("ERROR ").trim()
                        break
                    } else {
                        System.err.println("Lucense [onnx-worker]: $line")
                        if (lastLines.size >= 12) lastLines.removeFirst()
                        lastLines.addLast(line)
                    }
                }
                if (cancelled.get()) {
                    shutdown()
                    return Result.failure(IllegalStateException("Separation cancelled."))
                }
                if (!done && lastError == null) {
                    // Daemon hit EOF / died mid-read; tear it down and retry once cleanly.
                    shutdown()
                    if (tryIdx == 0) continue
                    val usefulLines = lastLines.filterNot {
                        it.equals("Error: A fatal exception has occurred. Program will exit.", ignoreCase = true)
                    }
                    val detail = usefulLines.takeLast(3).takeIf { it.isNotEmpty() }?.joinToString(" — ")
                        ?: lastLines.lastOrNull()
                        ?: "worker closed unexpectedly"
                    return Result.failure(IllegalStateException("AI separation failed: $detail"))
                }
                if (lastError != null) {
                    return Result.failure(IllegalStateException("AI separation failed: $lastError"))
                }
                val result = findWrittenStems(outDir, file.absolutePath, cacheFormat.ext)
                    ?: return Result.failure(IllegalStateException("Separated stem files could not be verified."))
                onProgress(1f, "${model.label} stems ready.")
                return Result.success(result)
            } catch (t: Throwable) {
                shutdown()
                if (cancelled.get()) return Result.failure(IllegalStateException("Separation cancelled."))
                if (tryIdx == 0) continue
                return Result.failure(t)
            }
        }
        return Result.failure(IllegalStateException("AI separation failed: worker unavailable."))
    }

    private fun findWrittenStems(dir: File, trackPath: String, preferredExt: String): StemFiles? {
        for (ext in listOf(preferredExt, "opus", "flac", "wav").distinct()) {
            val guitarFile = File(dir, "guitar.$ext").takeIf { it.isFile && it.length() > 44L }
            val pianoFile = File(dir, "piano.$ext").takeIf { it.isFile && it.length() > 44L }
            val sf = StemFiles(
                trackPath = trackPath,
                vocals = File(dir, "vocals.$ext"),
                drums = File(dir, "drums.$ext"),
                bass = File(dir, "bass.$ext"),
                other = File(dir, "other.$ext"),
                guitar = guitarFile,
                piano = pianoFile
            )
            if (sf.allExist) return sf
        }
        return null
    }

    /**
     * Direct in-process ONNX inference (one-shot). Only called inside [OnnxStemWorker] (never
     * inside the Compose/Skiko GUI JVM process).
     */
    internal fun separateInProcess(
        file: File,
        model: OnnxStemModel,
        modelFile: File,
        outDir: File,
        cpuOnly: Boolean = false,
        cacheFormat: StemCacheFormat = StemCacheFormat.OPUS,
        onProgress: (Float, String) -> Unit
    ): Result<StemFiles> {
        resetCancel()
        return runCatching {
            val env = OrtEnvironment.getEnvironment()
            val (session, epLabel) = createSessionWithFallback(env, modelFile, cpuOnly = cpuOnly, model = model)
            session.use { sess ->
                separateInProcessWithSession(env, sess, epLabel, file, model, outDir, cacheFormat, onProgress).getOrThrow()
            }
        }
    }

    /**
     * Runs separation reusing an already-initialized [session] (used by the warm daemon worker
     * so back-to-back tracks skip reloading the model onto GPU/CPU).
     */
    internal fun separateInProcessWithSession(
        env: OrtEnvironment,
        session: OrtSession,
        epLabel: String,
        file: File,
        model: OnnxStemModel,
        outDir: File,
        cacheFormat: StemCacheFormat = StemCacheFormat.OPUS,
        onProgress: (Float, String) -> Unit
    ): Result<StemFiles> {
        resetCancel()
        return runCatching {
            onProgress(0.02f, "Decoding audio to 44.1 kHz stereo…")
            val (left, right) = decodeStereo44k(file)
            if (cancelled.get()) error("Separation cancelled.")
            if (left.isEmpty()) error("Audio file contains no decodable samples.")

            onProgress(0.05f, "Running ${model.label} ($epLabel)…")
            val stems = when (model) {
                OnnxStemModel.BS_ROFORMER_SW -> runBsRoformerSw(env, session, left, right) { p, msg ->
                    onProgress(0.05f + p * 0.87f, "$msg ($epLabel)")
                }
                OnnxStemModel.SCNET_BASE -> runScnet(env, session, left, right) { p, msg ->
                    onProgress(0.05f + p * 0.87f, "$msg ($epLabel)")
                }
                OnnxStemModel.MDX_VOCALS -> runMdxNet(env, session, left, right) { p, msg ->
                    onProgress(0.05f + p * 0.87f, "$msg ($epLabel)")
                }
                OnnxStemModel.STEMGEN_RT -> runStemgenRt(env, session, left, right) { p, msg ->
                    onProgress(0.05f + p * 0.87f, "$msg ($epLabel)")
                }
            }
            if (cancelled.get()) error("Separation cancelled.")

            onProgress(0.94f, "Compressing stems (${cacheFormat.label})…")
            val result = saveStems(outDir, stems, cacheFormat, file.absolutePath)
            check(result.allExist) { "Separated stem files could not be verified." }
            onProgress(1f, "${model.label} stems ready ($epLabel).")
            result
        }
    }

    /**
     * Saves 4 stereo stems (`[drums, bass, other, vocals]`) or 6 stereo stems
     * (`[drums, bass, other, vocals, guitar, piano]`) into [outDir] in parallel using
     * bundled `ffmpeg` (`libopus` ~160 kbps VBR or lossless `flac`), falling back to 16-bit WAV
     * if `ffmpeg` is not available (e.g., plain classpath tests).
     */
    internal fun saveStems(
        outDir: File,
        stems: Array<Array<FloatArray>>,
        format: StemCacheFormat,
        trackPath: String
    ): StemFiles {
        outDir.mkdirs()
        val ffmpeg = ToolPaths.ffmpeg.takeIf { it.isFile }
        val isSix = stems.size >= 6
        val names = if (isSix) {
            arrayOf("drums", "bass", "other", "vocals", "guitar", "piano")
        } else {
            arrayOf("drums", "bass", "other", "vocals")
        }
        val ext = if (ffmpeg != null) format.ext else "wav"
        val files = names.map { File(outDir, "$it.$ext") }

        if (ffmpeg == null) {
            for (s in names.indices) {
                StemWavIo.writeStereoWav16(files[s], stems[s][0], stems[s][1])
            }
        } else {
            val pool = Executors.newFixedThreadPool(names.size) { r ->
                Thread(r, "stem-encode").apply { isDaemon = true }
            }
            try {
                val tasks = names.indices.map { s ->
                    Callable {
                        encodeStemWithFfmpeg(ffmpeg, stems[s][0], stems[s][1], files[s], format)
                    }
                }
                val futures = pool.invokeAll(tasks)
                for (f in futures) f.get()
            } finally {
                pool.shutdownNow()
            }
        }

        return StemFiles(
            trackPath = trackPath,
            drums = files[0],
            bass = files[1],
            other = files[2],
            vocals = files[3],
            guitar = if (isSix) files[4] else null,
            piano = if (isSix) files[5] else null
        )
    }

    private fun encodeStemWithFfmpeg(
        ffmpeg: File,
        left: FloatArray,
        right: FloatArray,
        outFile: File,
        format: StemCacheFormat
    ) {
        val frames = minOf(left.size, right.size)
        val args = buildList {
            add(ffmpeg.absolutePath)
            addAll(listOf("-hide_banner", "-loglevel", "error", "-nostdin"))
            addAll(listOf("-f", "s16le", "-ar", StemWavIo.SAMPLE_RATE.toString(), "-ac", "2", "-i", "pipe:0"))
            when (format) {
                StemCacheFormat.OPUS -> addAll(listOf("-c:a", "libopus", "-b:a", "160k", "-vbr", "on", "-compression_level", "5"))
                StemCacheFormat.FLAC -> addAll(listOf("-c:a", "flac", "-compression_level", "5"))
            }
            add("-y")
            add(outFile.absolutePath)
        }
        val proc = ProcessBuilder(args).start()
        val errBuf = StringBuilder()
        val errReader = kotlin.concurrent.thread(isDaemon = true) {
            runCatching { errBuf.append(proc.errorStream.bufferedReader().readText()) }
        }
        try {
            BufferedOutputStream(proc.outputStream, 65_536).use { out ->
                val chunkFrames = 8_192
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
        } catch (t: Throwable) {
            proc.destroyForcibly()
            throw t
        }
        val exit = proc.waitFor()
        errReader.join(2_000)
        if (exit != 0 || !outFile.isFile || outFile.length() <= 44L) {
            error("ffmpeg failed encoding ${outFile.name} (exit $exit): ${errBuf.toString().trim().take(200)}")
        }
    }

    internal fun createSessionWithFallback(
        env: OrtEnvironment,
        modelFile: File,
        cpuOnly: Boolean = false,
        model: OnnxStemModel? = null
    ): Pair<OrtSession, String> {
        val forceCpu = cpuOnly || model == OnnxStemModel.STEMGEN_RT
        val available = runCatching { OrtEnvironment.getAvailableProviders() }.getOrDefault(emptySet())
        val threads = if (model == OnnxStemModel.STEMGEN_RT) {
            (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        } else {
            (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 8)
        }
        val freeMiB = if (!forceCpu && OrtProvider.CUDA in available) OnnxGpuRuntime.queryFreeVramMiB() else null
        val skipCudaForVram = when {
            freeMiB == null -> false
            model == OnnxStemModel.BS_ROFORMER_SW && freeMiB < 1_400L -> true
            freeMiB < 400L -> true
            else -> false
        }
        if (skipCudaForVram) {
            System.err.println(
                "Lucense [onnx-worker]: Skipping CUDA for ${model?.label ?: modelFile.name} — only $freeMiB MiB VRAM free; using CPU."
            )
        }
        val cudaMemLimitBytes = freeMiB?.let {
            (it * 0.75).toLong().coerceIn(512L, 3_584L) * 1024L * 1024L
        } ?: 0L

        val candidates = buildList<Pair<String, (OrtSession.SessionOptions) -> Unit>> {
            if (!forceCpu) {
                if (OrtProvider.CUDA in available && !skipCudaForVram) {
                    add("CUDA" to { opts -> OnnxGpuRuntime.appendCudaProvider(opts, 0, cudaMemLimitBytes) })
                }
                if (OrtProvider.ROCM in available) {
                    add("ROCm" to { opts -> OnnxGpuRuntime.appendRocmProvider(opts, 0) })
                }
                if (OrtProvider.DIRECT_ML in available) add("DirectML" to { opts -> opts.addDirectML(0) })
                if (OrtProvider.CORE_ML in available && Platform.isMac) {
                    add("CoreML" to { opts ->
                        opts.addCoreML(java.util.EnumSet.noneOf(ai.onnxruntime.providers.CoreMLFlags::class.java))
                    })
                }
            }
            add("CPU" to { _ -> })
        }
        var lastError: Throwable? = null
        for ((name, configure) in candidates) {
            val opts = OrtSession.SessionOptions()
            try {
                opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                if (name == "CPU") {
                    opts.setIntraOpNumThreads(threads)
                    opts.setInterOpNumThreads(1)
                }
                configure(opts)
                return env.createSession(modelFile.absolutePath, opts) to name
            } catch (t: Throwable) {
                lastError = t
                if (name != "CPU") {
                    System.err.println("Lucense [onnx-worker]: $name EP failed, falling back: ${t.message}")
                }
                runCatching { opts.close() }
            }
        }
        throw IllegalStateException("Failed to initialize ONNX Runtime session: ${lastError?.message}", lastError)
    }

    private fun decodeStereo44k(file: File): Pair<FloatArray, FloatArray> {
        val ffmpeg = ToolPaths.ffmpeg
        if (ffmpeg.isFile) {
            val fast = runCatching { decodeStereo44kViaFfmpeg(ffmpeg, file) }.getOrNull()
            if (fast != null) return fast
        }
        val chunks = ArrayList<FloatArray>()
        var totalSamples = 0
        Decoder.open(file, 0L, StemWavIo.SAMPLE_RATE).use { decoder ->
            while (!cancelled.get()) {
                val block = decoder.read(16_384) ?: break
                if (block.isEmpty()) break
                chunks.add(block)
                totalSamples += block.size
            }
        }
        val frames = totalSamples / 2
        val left = FloatArray(frames)
        val right = FloatArray(frames)
        var f = 0
        for (block in chunks) {
            var i = 0
            while (i + 1 < block.size && f < frames) {
                left[f] = block[i]
                right[f] = block[i + 1]
                f++
                i += 2
            }
        }
        return left to right
    }

    private fun decodeStereo44kViaFfmpeg(ffmpeg: File, file: File): Pair<FloatArray, FloatArray> {
        val proc = ProcessBuilder(
            ffmpeg.absolutePath,
            "-hide_banner", "-loglevel", "error", "-nostdin",
            "-i", file.absolutePath,
            "-vn",
            "-f", "f32le", "-ac", "2", "-ar", StemWavIo.SAMPLE_RATE.toString(),
            "pipe:1"
        )
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val raw = try {
            proc.inputStream.buffered(65_536).use { ins ->
                val out = java.io.ByteArrayOutputStream(1 shl 20)
                val buf = ByteArray(65_536)
                while (!cancelled.get()) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                if (cancelled.get()) {
                    proc.destroyForcibly()
                    error("Separation cancelled.")
                }
                out.toByteArray()
            }
        } catch (t: Throwable) {
            proc.destroyForcibly()
            throw t
        }
        val exit = proc.waitFor()
        if (exit != 0) error("ffmpeg decode exited with code $exit")
        val frames = raw.size / 8
        val left = FloatArray(frames)
        val right = FloatArray(frames)
        var b = 0
        for (i in 0 until frames) {
            val lBits = (raw[b].toInt() and 0xFF) or
                ((raw[b + 1].toInt() and 0xFF) shl 8) or
                ((raw[b + 2].toInt() and 0xFF) shl 16) or
                ((raw[b + 3].toInt() and 0xFF) shl 24)
            val rBits = (raw[b + 4].toInt() and 0xFF) or
                ((raw[b + 5].toInt() and 0xFF) shl 8) or
                ((raw[b + 6].toInt() and 0xFF) shl 16) or
                ((raw[b + 7].toInt() and 0xFF) shl 24)
            left[i] = Float.fromBits(lBits)
            right[i] = Float.fromBits(rBits)
            b += 8
        }
        return left to right
    }

    /**
     * Runs BS-RoFormer-SW 6-stem FP16 ONNX (`elicwhite/bs-roformer-sw-6stem-onnx`).
     *
     * Fixed trace size: 176,400 samples (4.0 s @ 44.1 kHz) → `n_fft=2048, hop=512, bins=1025, T=345`,
     * periodic Hann window, `normalized=false`.
     * Inputs: `spec_real`, `spec_imag` `[1, 2, 1025, 345]`.
     * Outputs: `out_spec_real`, `out_spec_imag` `[1, 6, 2, 1025, 345]`
     * in order `[bass, drums, other, vocals, guitar, piano]`.
     *
     * Mapped to Lucense's 4-stem output `[drums, bass, other, vocals]` where
     * `other = other + guitar + piano` (summed in the complex spectrogram domain).
     */
    private fun runBsRoformerSw(
        env: OrtEnvironment,
        session: OrtSession,
        left: FloatArray,
        right: FloatArray,
        onProgress: (Float, String) -> Unit
    ): Array<Array<FloatArray>> {
        val total = left.size
        val seg = BS_ROFORMER_CHUNK_SAMPLES
        val nFft = BS_ROFORMER_N_FFT
        val hop = BS_ROFORMER_HOP
        val bins = nFft / 2 + 1 // 1025
        val hann = StftUtils.periodicHann(nFft)
        val overlap = seg / 4 // 44,100 (1.0 s)
        val stride = seg - overlap // 132,300 (3.0 s)
        val numSegments = maxOf(1, (total - overlap + stride - 1) / stride)

        val fadeIn = FloatArray(overlap) { i -> i.toFloat() / overlap }
        val fadeOut = FloatArray(overlap) { i -> 1f - i.toFloat() / overlap }

        val out = Array(6) { Array(2) { FloatArray(total) } }
        val weight = FloatArray(total)

        // BS-RoFormer-SW indices: 0=bass, 1=drums, 2=other, 3=vocals, 4=guitar, 5=piano
        // Lucense 6-stem output indices: 0=drums, 1=bass, 2=other, 3=vocals, 4=guitar, 5=piano
        val targetMapping = intArrayOf(1, 0, 2, 3, 4, 5)

        class PreparedChunk(
            val segIdx: Int,
            val start: Int,
            val clen: Int,
            val numFrames: Int,
            val planeSize: Int,
            val specReal: FloatArray,
            val specImag: FloatArray
        )

        fun prepareChunk(c: Int): PreparedChunk {
            val start = c * stride
            val clen = minOf(seg, total - start)
            val cL = FloatArray(seg)
            val cR = FloatArray(seg)
            System.arraycopy(left, start, cL, 0, clen)
            System.arraycopy(right, start, cR, 0, clen)
            val (reL, imL) = StftUtils.stft(cL, nFft, hop, hann, normalized = false)
            val (reR, imR) = StftUtils.stft(cR, nFft, hop, hann, normalized = false)
            val numFrames = reL.size / bins // 345
            val planeSize = bins * numFrames
            val specSize = 2 * planeSize
            val specRealIn = FloatArray(specSize)
            val specImagIn = FloatArray(specSize)
            System.arraycopy(reL, 0, specRealIn, 0, planeSize)
            System.arraycopy(reR, 0, specRealIn, planeSize, planeSize)
            System.arraycopy(imL, 0, specImagIn, 0, planeSize)
            System.arraycopy(imR, 0, specImagIn, planeSize, planeSize)
            return PreparedChunk(c, start, clen, numFrames, planeSize, specRealIn, specImagIn)
        }

        val cpuPool = Executors.newFixedThreadPool(4) { r ->
            Thread(r, "roformer-stft").apply { isDaemon = true }
        }
        try {
            var nextPrep: Future<PreparedChunk>? = cpuPool.submit(Callable { prepareChunk(0) })
            var pendingIstft: Future<Array<Array<FloatArray>>>? = null
            var pendingChunk: PreparedChunk? = null

            fun drainPending() {
                val fut = pendingIstft ?: return
                val ch = pendingChunk ?: return
                val waves = fut.get()
                val c = ch.segIdx
                val start = ch.start
                val clen = ch.clen
                for (outIdx in 0 until 6) {
                    for (channel in 0 until 2) {
                        val wave = waves[outIdx][channel]
                        val dst = out[outIdx][channel]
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
                pendingIstft = null
                pendingChunk = null
            }

            for (c in 0 until numSegments) {
                if (cancelled.get()) error("Separation cancelled.")
                val prepared = nextPrep!!.get()
                // Overlap chunk c+1's forward STFT with chunk c's GPU run.
                nextPrep = if (c + 1 < numSegments) {
                    cpuPool.submit(Callable { prepareChunk(c + 1) })
                } else {
                    null
                }

                val inShape = longArrayOf(1L, 2L, bins.toLong(), prepared.numFrames.toLong())
                val planeSize = prepared.planeSize
                val numFrames = prepared.numFrames
                val outRealArr: FloatArray
                val outImagArr: FloatArray
                OnnxTensor.createTensor(env, FloatBuffer.wrap(prepared.specReal), inShape).use { realTensor ->
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(prepared.specImag), inShape).use { imagTensor ->
                        session.run(mapOf("spec_real" to realTensor, "spec_imag" to imagTensor)).use { results ->
                            val outRealFb = (results[0] as OnnxTensor).floatBuffer
                            val outImagFb = (results[1] as OnnxTensor).floatBuffer
                            outRealArr = FloatArray(outRealFb.remaining())
                            outRealFb.get(outRealArr)
                            outImagArr = FloatArray(outImagFb.remaining())
                            outImagFb.get(outImagArr)
                        }
                    }
                }

                // Finish previous chunk's iSTFT overlap-add before scheduling the next batch.
                drainPending()

                val perStem = 2 * planeSize
                val istftTasks = cpuPool.submit(Callable {
                    val subFutures = Array(6) { outIdx ->
                        cpuPool.submit(Callable {
                            val src = targetMapping[outIdx]
                            val stemRe = FloatArray(planeSize)
                            val stemIm = FloatArray(planeSize)
                            Array(2) { ch ->
                                val base = src * perStem + ch * planeSize
                                System.arraycopy(outRealArr, base, stemRe, 0, planeSize)
                                System.arraycopy(outImagArr, base, stemIm, 0, planeSize)
                                StftUtils.istft(stemRe, stemIm, nFft, hop, numFrames, seg, hann, normalized = false)
                            }
                        })
                    }
                    Array(6) { outIdx -> subFutures[outIdx].get() }
                })
                pendingIstft = istftTasks
                pendingChunk = prepared
                onProgress((c + 1).toFloat() / numSegments, "BS-RoFormer chunk ${c + 1}/$numSegments")
            }
            drainPending()
        } finally {
            cpuPool.shutdownNow()
        }

        normalizeByWeight(out, weight)
        return out
    }

    /**
     * Runs SCNet Base (`[1, 4, 2049, T]` STFT spectrogram in → `[8, 2049, T, 2]` or
     * `[1, 16, 2049, T]` / `[1, 4, 4, 2049, T]` spectrogram out).
     *
     * Matches `starrytong/SCNet`:
     *  - `torch.stft(..., n_fft=4096, hop_length=1024, center=True, normalized=True)` with
     *    **rectangular window** (`window=None` in PyTorch — NOT Hann!).
     *  - Track-level mono mean/std normalization before chunking, denormalized after overlap-add.
     *  - 11 s chunks with 50% overlap (matching `conf/config.yaml` and `inference.py`).
     *
     * Stem order: `[drums, bass, other, vocals]`.
     */
    private fun runScnet(
        env: OrtEnvironment,
        session: OrtSession,
        left: FloatArray,
        right: FloatArray,
        onProgress: (Float, String) -> Unit
    ): Array<Array<FloatArray>> {
        val total = left.size
        val nFft = SCNET_N_FFT
        val hop = SCNET_HOP
        val bins = nFft / 2 + 1 // 2049
        val rect = StftUtils.rectangularWindow(nFft)
        val seg = SCNET_CHUNK_SAMPLES
        val overlap = seg / 4 // 25% overlap cuts chunk count by ~33% with clean linear crossfade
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
        val rawStd = sqrt(varSum / total.coerceAtLeast(1))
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
            Thread(r, "scnet-stft").apply { isDaemon = true }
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
                if (cancelled.get()) error("Separation cancelled.")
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
                OnnxTensor.createTensor(env, FloatBuffer.wrap(prepared.specIn), shape).use { inputTensor ->
                    session.run(mapOf(inputName to inputTensor)).use { results ->
                        val outTensor = results[0] as OnnxTensor
                        val outInfo = outTensor.info as TensorInfo
                        val outShape = outInfo.shape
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
     * Runs UVR-MDX-Net Inst HQ4 (`n_fft=5120`, `hop=1024`, `dim_f=2560`, `T=256`, `compensate=1.019`).
     * Predicts the studio instrumental directly, derives `vocals = mix - inst`, and splits the
     * instrumental into `[drums, bass, other]` using unity-sum DSP masks so muting Vocals outputs
     * the exact MDX-Net instrumental.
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
        val fullBins = nFft / 2 + 1 // 2561
        val framesPerChunk = MDX_FRAMES
        val seg = hop * (framesPerChunk - 1) // 261,120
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
            // UVR zeroes bins 0..2 on all 4 planes to suppress sub-25 Hz rumble.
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
            Thread(r, "mdx-stft").apply { isDaemon = true }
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
                if (cancelled.get()) error("Separation cancelled.")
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

            // Split instrumental into [drums, bass, other] in parallel with delay alignment and
            // trailing zero flush so drums + bass + other == inst with 0-sample phase offset.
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

    /**
     * Runs offline/cached separation with `StemgenRT-5.8 v0.9.0` (`balanced.onnx`).
     * Streams 128-sample hops with 15 persistent FP32 states, flushes 1 silent hop, and trims
     * the 127-sample startup alignment offset. Maps StemgenRT `[D, B, V, O]` → Lucense `[D, B, O, V]`.
     */
    private fun runStemgenRt(
        env: OrtEnvironment,
        session: OrtSession,
        left: FloatArray,
        right: FloatArray,
        onProgress: (Float, String) -> Unit
    ): Array<Array<FloatArray>> {
        val total = left.size
        val hop = StemgenRtSpec.HOP_SAMPLES
        val align = StemgenRtSpec.ALIGNMENT_SAMPLES
        val numHops = (total + hop - 1) / hop
        val totalSteps = numHops + 1 // +1 zero flush hop
        val out = Array(4) { Array(2) { FloatArray(total) } }
        val audioDirectBuf: FloatBuffer = ByteBuffer
            .allocateDirect(2 * hop * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        val stateDirectBufs = LinkedHashMap<String, FloatBuffer>(StemgenRtSpec.STATE_SHAPES.size)
        val inputs = HashMap<String, OnnxTensor>(StemgenRtSpec.STATE_SHAPES.size + 1)
        inputs[StemgenRtSpec.INPUT_AUDIO] = OnnxTensor.createTensor(
            env, audioDirectBuf, longArrayOf(1L, 2L, hop.toLong())
        )
        for ((name, shape) in StemgenRtSpec.STATE_SHAPES) {
            val fb = ByteBuffer
                .allocateDirect(StemgenRtSpec.elementCount(shape) * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            stateDirectBufs[name] = fb
            inputs[name] = OnnxTensor.createTensor(env, fb, shape)
        }
        val chunkBuf = FloatArray(2 * hop)
        val stemStride = 2 * hop
        val sep = FloatArray(4 * 2 * hop)
        var writePos = -align
        // StemgenRT index 0=Drums, 1=Bass, 2=Vocals, 3=Other → Lucense 0=Drums, 1=Bass, 2=Other, 3=Vocals
        val mapToLucense = intArrayOf(0, 1, 3, 2)

        try {
            for (step in 0 until totalSteps) {
                if (cancelled.get()) error("Separation cancelled.")
                chunkBuf.fill(0f)
                if (step < numHops) {
                    val start = step * hop
                    val n = minOf(hop, total - start)
                    System.arraycopy(left, start, chunkBuf, 0, n)
                    System.arraycopy(right, start, chunkBuf, hop, n)
                }
                audioDirectBuf.clear()
                audioDirectBuf.put(chunkBuf, 0, chunkBuf.size)
                audioDirectBuf.rewind()
                session.run(inputs).use { results ->
                    val sepFb = (results.get(StemgenRtSpec.OUTPUT_AUDIO).orElseThrow() as OnnxTensor).floatBuffer
                    sepFb.get(sep, 0, sep.size)
                    for ((name, _) in StemgenRtSpec.STATE_SHAPES) {
                        val next = results.get("next_$name").orElseThrow() as OnnxTensor
                        val dst = stateDirectBufs[name]!!
                        dst.clear()
                        dst.put(next.floatBuffer)
                        dst.rewind()
                    }
                    for (i in 0 until hop) {
                        val dst = writePos + i
                        if (dst in 0 until total) {
                            for (src in 0 until 4) {
                                val target = mapToLucense[src]
                                out[target][0][dst] = sep[src * stemStride + i]
                                out[target][1][dst] = sep[src * stemStride + hop + i]
                            }
                        }
                    }
                    writePos += hop
                }
                if (step % 200 == 0 || step == totalSteps - 1) {
                    onProgress((step + 1).toFloat() / totalSteps, "StemgenRT ${(step + 1) * 100 / totalSteps}%")
                }
            }
        } finally {
            inputs.values.forEach { runCatching { it.close() } }
        }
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
        val len = weight.size
        for (i in 0 until len) {
            val w = weight[i].coerceAtLeast(1e-8f)
            val inv = 1f / w
            for (s in out.indices) {
                out[s][0][i] *= inv
                out[s][1][i] *= inv
            }
        }
    }

    /**
     * Applies a single global least-squares scalar so `drums + bass + other + vocals`
     * matches the original mixture loudness (prevents SCNet's ~1.9× raw spectral gain
     * from clipping float32->PCM16 stems or jumping volume when toggled live).
     */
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
        if (alpha in 0.98f..1.02f) return
        for (s in 0 until 4) {
            for (i in 0 until len) {
                out[s][0][i] *= alpha
                out[s][1][i] *= alpha
            }
        }
    }

    companion object {
        const val BS_ROFORMER_CHUNK_SAMPLES = 176_400 // 4.0 s @ 44.1 kHz (fixed trace size T=345)
        const val BS_ROFORMER_N_FFT = 2048
        const val BS_ROFORMER_HOP = 512
        const val SCNET_N_FFT = 4096
        const val SCNET_HOP = 1024
        const val SCNET_CHUNK_SAMPLES = 485_100 // 11 s @ 44.1 kHz (matches starrytong/SCNet config)
        const val MDX_N_FFT = 5120
        const val MDX_HOP = 1024
        const val MDX_DIM_F = 2560
        const val MDX_FRAMES = 256
        const val MDX_COMPENSATE = 1.019f
    }
}
