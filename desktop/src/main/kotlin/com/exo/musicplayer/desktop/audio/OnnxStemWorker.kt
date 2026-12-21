package com.exo.musicplayer.desktop.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtProvider
import ai.onnxruntime.OrtSession
import ai.onnxruntime.providers.OrtCUDAProviderOptions
import com.exo.musicplayer.data.audio.OnnxStemModel
import com.exo.musicplayer.data.audio.StemCacheFormat
import com.exo.musicplayer.data.audio.StemgenRtSpec
import com.exo.musicplayer.desktop.data.AppDirs
import com.exo.musicplayer.desktop.system.Platform
import com.sun.jna.Function
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.StringArray
import com.sun.jna.ptr.PointerByReference
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.exp
import kotlin.system.exitProcess

/**
 * Discovers and stages an external GPU-enabled ONNX Runtime 1.32 native library directory
 * (e.g., Arch's `onnxruntime-opt-cuda` / `onnxruntime-cuda` / `onnxruntime-rocm`, or a
 * user-downloaded Microsoft `onnxruntime-*-gpu_cuda*` archive under `~/.local/share/Lucense/stem-runtime`).
 *
 * Pure JVM/Kotlin with zero AWT/Skiko dependency so it can safely run before Skiko loads.
 */
object OnnxGpuRuntime {

    val runtimeRoot: File
        get() = File(AppDirs.root, "stem-runtime")

    internal fun platformArch(): String {
        val arch = System.getProperty("os.arch").orEmpty().lowercase()
        val normArch = if (arch == "aarch64" || arch == "arm64") "aarch64" else "x64"
        return when {
            Platform.isWindows -> "win-$normArch"
            Platform.isMac -> "osx-$normArch"
            else -> "linux-$normArch"
        }
    }

    /** True when either an external/override native runtime exists or the bundled JAR ships natives for this OS/arch. */
    fun hasNativeRuntime(): Boolean {
        if (detectNativeDir() != null) return true
        if (!System.getProperty("onnxruntime.native.path").isNullOrBlank()) return true
        val platArch = platformArch()
        val libName = when {
            Platform.isWindows -> "onnxruntime.dll"
            Platform.isMac -> "libonnxruntime.dylib"
            else -> "libonnxruntime.so"
        }
        return OnnxGpuRuntime::class.java.getResource("/ai/onnxruntime/native/$platArch/$libName") != null
    }

    /** Returns the first directory containing GPU-enabled ONNX Runtime native libraries, if any. */
    fun detectNativeDir(): File? {
        val root = runtimeRoot
        return when {
            Platform.isLinux -> {
                val candidates = listOf(
                    File(root, "lib"),
                    root,
                    File("/usr/lib"),
                    File("/usr/lib64"),
                    File("/usr/lib/x86_64-linux-gnu")
                )
                candidates.firstOrNull { dir ->
                    dir.isDirectory &&
                        File(dir, "libonnxruntime.so").exists() &&
                        (File(dir, "libonnxruntime_providers_cuda.so").exists() ||
                            File(dir, "libonnxruntime_providers_rocm.so").exists())
                }
            }
            Platform.isWindows -> {
                val candidates = listOf(File(root, "lib"), root)
                candidates.firstOrNull { dir ->
                    dir.isDirectory &&
                        File(dir, "onnxruntime.dll").exists() &&
                        (File(dir, "onnxruntime_providers_cuda.dll").exists() ||
                            File(dir, "onnxruntime_providers_shared.dll").exists())
                }
            }
            else -> null
        }
    }

    /**
     * Stages symlinks/copies for the detected GPU ONNX Runtime plus the matching JNI bridge
     * extracted from the classpath JAR into `stem-runtime/.active-<platform-arch>/`.
     *
     * Returns the shim directory if a GPU runtime is available, or `null` to use the bundled CPU JAR.
     */
    fun prepareNativeShim(): File? {
        val sourceDir = detectNativeDir() ?: return null
        val platArch = platformArch()
        val shimDir = File(runtimeRoot, ".active-$platArch")
        shimDir.mkdirs()

        return runCatching {
            if (Platform.isLinux) {
                val entries = sourceDir.listFiles().orEmpty()
                val wanted = entries.filter { f ->
                    val n = f.name
                    n == "libonnxruntime.so" ||
                        n == "libonnxruntime.so.1" ||
                        n.startsWith("libonnxruntime.so.1.") ||
                        n == "libonnxruntime_providers_shared.so" ||
                        n == "libonnxruntime_providers_cuda.so" ||
                        n == "libonnxruntime_providers_rocm.so" ||
                        n == "libonnxruntime_providers_tensorrt.so"
                }
                if (wanted.none { it.name == "libonnxruntime.so" }) return null
                for (src in wanted) {
                    ensureSymlink(File(shimDir, src.name), src.toPath())
                }
                // `libonnxruntime4j_jni.so` has DT_NEEDED: libonnxruntime.so.1; ensure that symlink exists.
                val so1 = File(shimDir, "libonnxruntime.so.1")
                if (!Files.exists(so1.toPath())) {
                    val target = wanted.firstOrNull { it.name.startsWith("libonnxruntime.so.1.") } ?: File(sourceDir, "libonnxruntime.so")
                    ensureSymlink(so1, target.toPath())
                }
                extractJniIfNeeded(shimDir, "/ai/onnxruntime/native/$platArch/libonnxruntime4j_jni.so", "libonnxruntime4j_jni.so")
            } else if (Platform.isWindows) {
                val entries = sourceDir.listFiles().orEmpty()
                val wanted = entries.filter { f ->
                    val n = f.name.lowercase()
                    n.startsWith("onnxruntime") && n.endsWith(".dll") && !n.contains("4j_jni")
                }
                if (wanted.none { it.name.equals("onnxruntime.dll", ignoreCase = true) }) return null
                for (src in wanted) {
                    val dst = File(shimDir, src.name)
                    if (!dst.exists() || dst.length() != src.length() || dst.lastModified() < src.lastModified()) {
                        Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                }
                extractJniIfNeeded(shimDir, "/ai/onnxruntime/native/$platArch/onnxruntime4j_jni.dll", "onnxruntime4j_jni.dll")
            } else {
                return null
            }
            shimDir
        }.getOrElse { err ->
            System.err.println("Lucense [onnx-gpu]: failed to stage GPU runtime shim: ${err.message}")
            null
        }
    }

    private fun ensureSymlink(link: File, target: java.nio.file.Path) {
        val lp = link.toPath()
        if (Files.isSymbolicLink(lp)) {
            val current = runCatching { Files.readSymbolicLink(lp) }.getOrNull()
            if (current == target && Files.exists(lp)) return
            Files.deleteIfExists(lp)
        } else if (Files.exists(lp)) {
            Files.deleteIfExists(lp)
        }
        Files.createSymbolicLink(lp, target)
    }

    private fun extractJniIfNeeded(shimDir: File, resourcePath: String, fileName: String) {
        val out = File(shimDir, fileName)
        val resUrl = OnnxGpuRuntime::class.java.getResource(resourcePath) ?: return
        val expectedSize = runCatching { resUrl.openConnection().contentLengthLong }.getOrDefault(-1L)
        if (out.isFile && expectedSize > 0L && out.length() == expectedSize) return
        resUrl.openStream().use { ins ->
            val tmp = File(shimDir, "$fileName.tmp")
            tmp.outputStream().use { outs -> ins.copyTo(outs) }
            Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun extraLibraryDirs(shimDir: File?): List<String> {
        if (!Platform.isLinux) return emptyList()
        return buildList {
            if (shimDir != null && shimDir.isDirectory) add(shimDir.absolutePath)
            listOf("/opt/cuda/lib64", "/usr/local/cuda/lib64", "/opt/rocm/lib", "/usr/lib").forEach { path ->
                if (File(path).isDirectory) add(path)
            }
        }.distinct()
    }

    @Volatile
    private var activeShimDir: File? = null

    /** Configures `onnxruntime.native.path` before [OrtEnvironment] initializes. */
    fun configureBeforeInit(): File? {
        val shim = prepareNativeShim() ?: return null
        activeShimDir = shim
        System.setProperty("onnxruntime.native.path", shim.absolutePath)
        return shim
    }

    /** Queries free VRAM (MiB) on GPU 0 via `nvidia-smi`, or `null` if unavailable. */
    fun queryFreeVramMiB(): Long? = runCatching {
        val p = ProcessBuilder("nvidia-smi", "--query-gpu=memory.free", "--format=csv,noheader,nounits")
            .redirectErrorStream(true)
            .start()
        val done = p.waitFor(2, TimeUnit.SECONDS)
        if (!done) {
            p.destroyForcibly()
            return@runCatching null
        }
        if (p.exitValue() != 0) return@runCatching null
        p.inputStream.bufferedReader().readText().lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?.toLongOrNull()
    }.getOrNull()

    /**
     * Appends the CUDA execution provider to [opts] with memory-safe options so ONNX Runtime
     * avoids power-of-two VRAM arena bloat and exhaustive cuDNN algorithm search.
     *
     * When Maven's CPU-only JNI stub rejects `SessionOptions.addCUDA(...)`, this invokes
     * `OrtApi::SessionOptionsAppendExecutionProvider_CUDA_V2` via `OrtGetApiBase()->GetApi(17)`
     * using JNA (with compiler-verified byte offsets), falling back to the legacy C symbol only
     * if V2 is unavailable.
     */
    fun appendCudaProvider(opts: OrtSession.SessionOptions, deviceId: Int = 0, memLimitBytes: Long = 0L) {
        try {
            OrtCUDAProviderOptions(deviceId).use { cudaOpts ->
                cudaOpts.add("cudnn_conv_algo_search", "HEURISTIC")
                cudaOpts.add("arena_extend_strategy", "kSameAsRequested")
                cudaOpts.add("do_copy_in_default_stream", "1")
                if (memLimitBytes > 0L) {
                    cudaOpts.add("gpu_mem_limit", memLimitBytes.toString())
                }
                opts.addCUDA(cudaOpts)
            }
            return
        } catch (t: Throwable) {
            val msg = t.message.orEmpty()
            if (!msg.contains("not compiled with CUDA support", ignoreCase = true)) {
                throw t
            }
        }
        try {
            invokeCudaV2(opts, deviceId, memLimitBytes)
        } catch (v2Err: Throwable) {
            System.err.println("Lucense [onnx-gpu]: CUDA V2 init failed, trying legacy symbol: ${v2Err.message}")
            invokeCAppendProvider(opts, "OrtSessionOptionsAppendExecutionProvider_CUDA", deviceId)
        }
    }

    /** Calls `OrtApi::SessionOptionsAppendExecutionProvider_CUDA_V2` using compiler-verified byte offsets. */
    private fun invokeCudaV2(opts: OrtSession.SessionOptions, deviceId: Int, memLimitBytes: Long) {
        val shim = activeShimDir ?: prepareNativeShim()
            ?: error("GPU ONNX Runtime library directory not found for CUDA V2.")
        val libName = if (Platform.isWindows) "onnxruntime.dll" else "libonnxruntime.so"
        val libFile = File(shim, libName)
        require(libFile.exists()) { "Native library not found: ${libFile.absolutePath}" }
        val lib = NativeLibrary.getInstance(libFile.absolutePath)

        // OrtApiBase { const OrtApi* (*GetApi)(uint32_t version); ... } -> slot 0 is GetApi.
        val apiBase = lib.getFunction("OrtGetApiBase").invokePointer(emptyArray())
            ?: error("OrtGetApiBase returned null.")
        val getApiPtr = apiBase.getPointer(0L)
            ?: error("OrtApiBase::GetApi returned null.")
        val api = Function.getFunction(getApiPtr).invokePointer(arrayOf<Any>(ORT_API_VERSION_MIN))
            ?: error("OrtApiBase::GetApi($ORT_API_VERSION_MIN) returned null.")

        val getErrorMessage = Function.getFunction(api.getPointer(ORT_API_GET_ERROR_MESSAGE_OFFSET))
        val releaseStatus = Function.getFunction(api.getPointer(ORT_API_RELEASE_STATUS_OFFSET))
        val createCudaOpts = Function.getFunction(api.getPointer(ORT_API_CREATE_CUDA_OPTS_OFFSET))
        val updateCudaOpts = Function.getFunction(api.getPointer(ORT_API_UPDATE_CUDA_OPTS_OFFSET))
        val releaseCudaOpts = Function.getFunction(api.getPointer(ORT_API_RELEASE_CUDA_OPTS_OFFSET))
        val appendCudaV2 = Function.getFunction(api.getPointer(ORT_API_APPEND_CUDA_V2_OFFSET))

        fun checkStatus(status: Pointer?, label: String) {
            if (status == null) return
            val msg = runCatching { getErrorMessage.invokeString(arrayOf<Any>(status), false) }.getOrNull()
                ?: "non-null OrtStatus"
            runCatching { releaseStatus.invokeVoid(arrayOf<Any>(status)) }
            error("$label failed: $msg")
        }

        val cudaOptsRef = PointerByReference()
        checkStatus(createCudaOpts.invokePointer(arrayOf<Any>(cudaOptsRef)), "CreateCUDAProviderOptions")
        val cudaOpts = cudaOptsRef.value ?: error("CreateCUDAProviderOptions returned null options.")
        try {
            val pairs = mutableListOf(
                "device_id" to deviceId.toString(),
                "arena_extend_strategy" to "kSameAsRequested",
                "cudnn_conv_algo_search" to "HEURISTIC",
                "do_copy_in_default_stream" to "1"
            )
            if (memLimitBytes > 0L) {
                pairs.add("gpu_mem_limit" to memLimitBytes.toString())
            }
            val keys = StringArray(pairs.map { it.first }.toTypedArray())
            val values = StringArray(pairs.map { it.second }.toTypedArray())
            val countArg: Any = if (Native.POINTER_SIZE == 8) pairs.size.toLong() else pairs.size
            checkStatus(
                updateCudaOpts.invokePointer(arrayOf<Any>(cudaOpts, keys, values, countArg)),
                "UpdateCUDAProviderOptions"
            )

            val nhField = OrtSession.SessionOptions::class.java.getDeclaredField("nativeHandle")
            nhField.isAccessible = true
            val sessOptsHandle = Pointer(nhField.getLong(opts))
            checkStatus(
                appendCudaV2.invokePointer(arrayOf<Any>(sessOptsHandle, cudaOpts)),
                "SessionOptionsAppendExecutionProvider_CUDA_V2"
            )
        } finally {
            runCatching { releaseCudaOpts.invokeVoid(arrayOf<Any>(cudaOpts)) }
        }
    }

    // Verified via gcc offsetof(OrtApi, ...) against onnxruntime_c_api.h (ORT_API_VERSION 32).
    private const val ORT_API_VERSION_MIN = 17
    private const val ORT_API_GET_ERROR_MESSAGE_OFFSET = 16L
    private const val ORT_API_RELEASE_STATUS_OFFSET = 744L
    private const val ORT_API_APPEND_CUDA_V2_OFFSET = 1632L
    private const val ORT_API_CREATE_CUDA_OPTS_OFFSET = 1640L
    private const val ORT_API_UPDATE_CUDA_OPTS_OFFSET = 1648L
    private const val ORT_API_RELEASE_CUDA_OPTS_OFFSET = 1664L

    /** Appends the ROCm execution provider, falling back to the C API via JNA if the JNI stub omits it. */
    fun appendRocmProvider(opts: OrtSession.SessionOptions, deviceId: Int = 0) {
        try {
            opts.addROCM(deviceId)
            return
        } catch (t: Throwable) {
            val msg = t.message.orEmpty()
            if (!msg.contains("not compiled with ROCM support", ignoreCase = true)) {
                throw t
            }
        }
        invokeCAppendProvider(opts, "OrtSessionOptionsAppendExecutionProvider_ROCM", deviceId)
    }

    private fun invokeCAppendProvider(opts: OrtSession.SessionOptions, symbol: String, deviceId: Int) {
        val shim = activeShimDir ?: prepareNativeShim()
            ?: error("GPU ONNX Runtime library directory not found for $symbol.")
        val libName = if (Platform.isWindows) "onnxruntime.dll" else "libonnxruntime.so"
        val libFile = File(shim, libName)
        require(libFile.exists()) { "Native library not found: ${libFile.absolutePath}" }
        val nhField = OrtSession.SessionOptions::class.java.getDeclaredField("nativeHandle")
        nhField.isAccessible = true
        val handle = nhField.getLong(opts)
        val lib = NativeLibrary.getInstance(libFile.absolutePath)
        val fn = lib.getFunction(symbol)
        val status: Pointer? = fn.invokePointer(arrayOf<Any>(Pointer(handle), deviceId))
        if (status != null) {
            error("$symbol failed (non-null OrtStatus returned).")
        }
    }
}

/**
 * Isolated JVM subprocess entrypoint for ONNX Runtime stem operations.
 *
 * `libskiko-linux-x64.so` (Compose Desktop's native renderer) statically links an older
 * `libstdc++` and exports global `std::locale` / `std::moneypunct` symbols. Loading
 * `libonnxruntime.so` inside the same JVM process after Skiko causes a SIGSEGV in
 * `OrtEnvironment.createHandle`.
 *
 * Running `probe` and `separate` in a clean child JVM invoked via `--onnx-stem-worker`
 * (dispatched on the very first line of `Main.kt`, before AWT/Swing/Compose/Skiko touch
 * anything) completely avoids the symbol collision, cleanly loads external GPU runtimes
 * (CUDA / ROCm), guarantees instant cancellation via `Process.destroyForcibly()`, and lets
 * the OS reclaim 100% of ONNX native/VRAM memory on exit.
 */
object OnnxStemWorker {

    const val FLAG = "--onnx-stem-worker"
    const val CPU_ONLY_FLAG = "--cpu-only"

    fun buildCommand(vararg workerArgs: String): List<String> {
        val appPath = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() }?.let(::File)
        if (appPath != null && appPath.isFile) {
            return listOf(appPath.absolutePath, FLAG) + workerArgs
        }
        val javaBin = if (Platform.isWindows) "java.exe" else "java"
        val javaExe = File(System.getProperty("java.home"), "bin/$javaBin").absolutePath
        val cp = System.getProperty("java.class.path").orEmpty()
        return listOf(javaExe, "-cp", cp, "com.exo.musicplayer.desktop.audio.OnnxStemWorker") + workerArgs
    }

    fun buildProcessBuilder(vararg workerArgs: String): ProcessBuilder {
        val pb = ProcessBuilder(buildCommand(*workerArgs)).redirectErrorStream(true)
        val env = pb.environment()
        // OpenJDK's Linux jpackage launcher sets _JPACKAGE_LAUNCHER=<pid> in the parent JVM's
        // environment. If a child launcher inherits it, it skips Lucense.cfg and passes
        // `--onnx-stem-worker` straight to libjli.so as an unrecognized JVM option.
        env.remove("_JPACKAGE_LAUNCHER")
        val cpuOnly = workerArgs.firstOrNull() == CPU_ONLY_FLAG
        if (!cpuOnly && Platform.isLinux) {
            val shim = runCatching { OnnxGpuRuntime.prepareNativeShim() }.getOrNull()
            val extra = OnnxGpuRuntime.extraLibraryDirs(shim)
            if (extra.isNotEmpty()) {
                val existing = env["LD_LIBRARY_PATH"].orEmpty()
                    .split(File.pathSeparator)
                    .filter { it.isNotBlank() }
                env["LD_LIBRARY_PATH"] = (extra + existing).distinct().joinToString(File.pathSeparator)
            }
        } else if (!cpuOnly && Platform.isWindows) {
            val shim = runCatching { OnnxGpuRuntime.prepareNativeShim() }.getOrNull()
            val extra = buildList {
                if (shim != null && shim.isDirectory) add(shim.absolutePath)
                System.getenv("CUDA_PATH")?.takeIf { it.isNotBlank() }?.let { cudaRoot ->
                    val bin = File(cudaRoot, "bin")
                    if (bin.isDirectory) add(bin.absolutePath)
                }
            }
            if (extra.isNotEmpty()) {
                val pathKey = env.keys.firstOrNull { it.equals("PATH", ignoreCase = true) } ?: "PATH"
                val existing = env[pathKey].orEmpty()
                    .split(File.pathSeparator)
                    .filter { it.isNotBlank() }
                env[pathKey] = (extra + existing).distinct().joinToString(File.pathSeparator)
            }
        }
        return pb
    }

    /** Builds a ProcessBuilder with separate stdout/stderr for binary streaming (`stream` mode). */
    fun buildStreamProcessBuilder(vararg workerArgs: String): ProcessBuilder {
        val pb = ProcessBuilder(buildCommand(*workerArgs)).redirectErrorStream(false)
        pb.environment().remove("_JPACKAGE_LAUNCHER")
        return pb
    }

    fun startProcess(vararg workerArgs: String): Process =
        buildProcessBuilder(*workerArgs).start()

    @JvmStatic
    fun main(args: Array<String>) {
        runCli(args)
        exitProcess(0)
    }

    fun runCli(args: Array<String>) {
        val cpuOnly = args.firstOrNull() == CPU_ONLY_FLAG
        val rest = if (cpuOnly) args.drop(1) else args.toList()
        val action = rest.firstOrNull()
        try {
            if (!cpuOnly) {
                OnnxGpuRuntime.configureBeforeInit()
            }
            if (!OnnxGpuRuntime.hasNativeRuntime()) {
                println("UNAVAILABLE=ONNX Runtime native libraries are not bundled for ${OnnxGpuRuntime.platformArch()}")
                System.out.flush()
                exitProcess(2)
            }
            when (action) {
                "probe" -> {
                    // Ensure ORT DefaultLogger & native runtime are initialized before probing provider options.
                    OrtEnvironment.getEnvironment()
                    val available = OrtEnvironment.getAvailableProviders()
                    val verified = available.toMutableSet()
                    if (!cpuOnly) {
                        if (OrtProvider.CUDA in verified) {
                            runCatching {
                                OrtSession.SessionOptions().use { OnnxGpuRuntime.appendCudaProvider(it, 0) }
                            }.onFailure { err ->
                                verified.remove(OrtProvider.CUDA)
                                println("GPU_ERROR=CUDA: ${err.message ?: err.javaClass.simpleName}")
                            }
                        }
                        if (OrtProvider.ROCM in verified) {
                            runCatching {
                                OrtSession.SessionOptions().use { OnnxGpuRuntime.appendRocmProvider(it, 0) }
                            }.onFailure { err ->
                                verified.remove(OrtProvider.ROCM)
                                println("GPU_ERROR=ROCm: ${err.message ?: err.javaClass.simpleName}")
                            }
                        }
                        if (OrtProvider.DIRECT_ML in verified) {
                            runCatching {
                                OrtSession.SessionOptions().use { it.addDirectML(0) }
                            }.onFailure { err ->
                                verified.remove(OrtProvider.DIRECT_ML)
                                println("GPU_ERROR=DirectML: ${err.message ?: err.javaClass.simpleName}")
                            }
                        }
                    } else {
                        verified.retainAll(setOf(OrtProvider.CPU))
                    }
                    println("PROVIDERS=${verified.joinToString(",") { it.name }}")
                    System.out.flush()
                }
                "separate" -> {
                    if (rest.size < 5) {
                        error("Usage: separate <modelId> <modelFile> <audioFile> <outDir> [opus|flac]")
                    }
                    val modelId = rest[1]
                    val modelFile = File(rest[2])
                    val audioFile = File(rest[3])
                    val outDir = File(rest[4])
                    val format = parseCacheFormat(rest.getOrNull(5))
                    val model = OnnxStemModel.entries.firstOrNull { it.id == modelId }
                        ?: error("Unknown ONNX stem model id: $modelId")

                    val engine = OnnxStemEngine(modelFile.parentFile ?: outDir)
                    val res = engine.separateInProcess(audioFile, model, modelFile, outDir, cpuOnly = cpuOnly, cacheFormat = format) { pct, msg ->
                        val cleanMsg = msg.replace('\n', ' ').replace('\r', ' ').trim()
                        println("PROGRESS %.4f %s".format(java.util.Locale.US, pct.coerceIn(0f, 1f), cleanMsg))
                        System.out.flush()
                    }
                    if (res.isFailure) {
                        val err = res.exceptionOrNull()?.message ?: "ONNX stem separation failed."
                        println("ERROR ${err.replace('\n', ' ').replace('\r', ' ')}")
                        System.out.flush()
                        exitProcess(1)
                    }
                }
                "daemon" -> runDaemon(cpuOnly)
                "stream" -> {
                    if (rest.size < 3) {
                        error("Usage: stream <modelFile> <sampleRate>")
                    }
                    runStream(File(rest[1]), rest[2].toIntOrNull() ?: StemgenRtSpec.SAMPLE_RATE)
                }
                else -> error("Unknown worker action: $action")
            }
        } catch (t: Throwable) {
            val err = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            println("ERROR ${err.replace('\n', ' ').replace('\r', ' ')}")
            System.out.flush()
            exitProcess(1)
        }
    }

    private fun parseCacheFormat(raw: String?): StemCacheFormat = when (raw?.trim()?.lowercase()) {
        "flac" -> StemCacheFormat.FLAC
        else -> StemCacheFormat.OPUS
    }

    /**
     * Persistent ONNX inference loop that keeps the loaded [OrtSession] warm on GPU/CPU
     * across back-to-back tracks and exits cleanly after [DAEMON_IDLE_TIMEOUT_MS] of inactivity.
     *
     * Protocol (UTF-8, tab-delimited on stdin; newline-delimited on stdout):
     * - `SEPARATE\t<modelId>\t<modelFile>\t<audioFile>\t<outDir>\t<format>`
     *     → emits `PROGRESS <pct> <msg>` lines, then `DONE` or `ERROR <msg>`.
     * - `QUIT` → closes cached session and exits 0.
     */
    private fun runDaemon(cpuOnly: Boolean) {
        val env = OrtEnvironment.getEnvironment()
        var cachedModelPath: String? = null
        var cachedSession: OrtSession? = null
        var cachedEpLabel = "CPU"

        val busy = AtomicBoolean(false)
        val lastActivityMs = AtomicLong(System.currentTimeMillis())
        val watchdog = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "onnx-daemon-watchdog").apply { isDaemon = true }
        }
        watchdog.scheduleAtFixedRate({
            if (!busy.get() && System.currentTimeMillis() - lastActivityMs.get() >= DAEMON_IDLE_TIMEOUT_MS) {
                runCatching { cachedSession?.close() }
                exitProcess(0)
            }
        }, 10L, 10L, TimeUnit.SECONDS)

        try {
            val reader = BufferedReader(InputStreamReader(System.`in`, Charsets.UTF_8))
            while (true) {
                val line = reader.readLine() ?: break
                lastActivityMs.set(System.currentTimeMillis())
                if (line.isBlank()) continue
                if (line == "QUIT") break

                val parts = line.split('\t')
                if (parts.firstOrNull() != "SEPARATE" || parts.size < 5) {
                    println("ERROR Invalid daemon command.")
                    System.out.flush()
                    continue
                }

                busy.set(true)
                try {
                    val modelId = parts[1]
                    val modelFile = File(parts[2])
                    val audioFile = File(parts[3])
                    val outDir = File(parts[4])
                    val format = parseCacheFormat(parts.getOrNull(5))
                    val model = OnnxStemModel.entries.firstOrNull { it.id == modelId }
                        ?: error("Unknown ONNX stem model id: $modelId")

                    val engine = OnnxStemEngine(modelFile.parentFile ?: outDir)
                    val mPath = modelFile.absolutePath
                    if (cachedSession == null || cachedModelPath != mPath) {
                        runCatching { cachedSession?.close() }
                        cachedSession = null
                        cachedModelPath = null
                        println("PROGRESS 0.0300 Loading ${model.label} model…")
                        System.out.flush()
                        val (sess, ep) = engine.createSessionWithFallback(env, modelFile, cpuOnly = cpuOnly, model = model)
                        cachedSession = sess
                        cachedModelPath = mPath
                        cachedEpLabel = ep
                    }

                    val res = engine.separateInProcessWithSession(
                        env = env,
                        session = cachedSession!!,
                        epLabel = cachedEpLabel,
                        file = audioFile,
                        model = model,
                        outDir = outDir,
                        cacheFormat = format
                    ) { pct, msg ->
                        val cleanMsg = msg.replace('\n', ' ').replace('\r', ' ').trim()
                        println("PROGRESS %.4f %s".format(java.util.Locale.US, pct.coerceIn(0f, 1f), cleanMsg))
                        System.out.flush()
                    }
                    if (res.isFailure) {
                        val err = res.exceptionOrNull()?.message ?: "ONNX stem separation failed."
                        println("ERROR ${err.replace('\n', ' ').replace('\r', ' ')}")
                    } else {
                        println("DONE")
                    }
                    System.out.flush()
                } catch (t: Throwable) {
                    val err = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                    println("ERROR ${err.replace('\n', ' ').replace('\r', ' ')}")
                    System.out.flush()
                } finally {
                    lastActivityMs.set(System.currentTimeMillis())
                    busy.set(false)
                }
            }
        } finally {
            watchdog.shutdownNow()
            runCatching { cachedSession?.close() }
        }
    }

    /**
     * Real-time CPU-only binary streaming server for `StemgenRT-5.8 v0.9.0` (`balanced.onnx`).
     * Uses stdout strictly for binary frames and stderr for diagnostics.
     */
    private fun runStream(modelFile: File, hostRate: Int) {
        val env = OrtEnvironment.getEnvironment()
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        val opts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(threads)
            setInterOpNumThreads(1)
            addConfigEntry("session.intra_op.allow_spinning", "1")
        }
        val session = env.createSession(modelFile.absolutePath, opts)
        val hop = StemgenRtSpec.HOP_SAMPLES
        val modelRate = StemgenRtSpec.SAMPLE_RATE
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

        val sep = FloatArray(4 * 2 * hop)
        var inQueueL = FloatArray(hop * 16)
        var inQueueR = FloatArray(hop * 16)
        var inQueueLen = 0
        var outInterleaved = FloatArray(hop * 32)
        var outFrames = 0
        var preRollRemaining = StemgenRtSpec.ALIGNMENT_SAMPLES
        var curV = 1f; var curD = 1f; var curB = 1f; var curO = 1f
        var gainsSettled = false
        val sampleGlide = (1.0 - exp(-1.0 / (0.020 * modelRate))).toFloat()
        val needsResample = hostRate != modelRate && hostRate > 0
        val inResampler = StreamingResampler(2)
        val outResampler = StreamingResampler(2)
        val inStep = hostRate.toDouble() / modelRate.toDouble()
        val outStep = modelRate.toDouble() / hostRate.coerceAtLeast(1).toDouble()

        fun clearDirect(fb: FloatBuffer) {
            for (i in 0 until fb.capacity()) fb.put(i, 0f)
            fb.rewind()
        }

        fun resetState() {
            clearDirect(audioDirectBuf)
            stateDirectBufs.values.forEach(::clearDirect)
            inQueueLen = 0
            outFrames = 0
            preRollRemaining = StemgenRtSpec.ALIGNMENT_SAMPLES
            curV = 1f; curD = 1f; curB = 1f; curO = 1f
            gainsSettled = false
            inResampler.reset()
            outResampler.reset()
        }

        fun ensureInCap(needed: Int) {
            if (needed <= inQueueL.size) return
            val nextCap = maxOf(needed, inQueueL.size * 2)
            inQueueL = inQueueL.copyOf(nextCap)
            inQueueR = inQueueR.copyOf(nextCap)
        }

        fun ensureOutCap(neededFloats: Int) {
            if (neededFloats <= outInterleaved.size) return
            outInterleaved = outInterleaved.copyOf(maxOf(neededFloats, outInterleaved.size * 2))
        }

        fun runOneHop(gV: Float, gD: Float, gB: Float, gO: Float, emit: Boolean) {
            audioDirectBuf.clear()
            audioDirectBuf.put(inQueueL, 0, hop)
            audioDirectBuf.put(inQueueR, 0, hop)
            audioDirectBuf.rewind()
            session.run(inputs).use { results ->
                val sepTensor = results.get(StemgenRtSpec.OUTPUT_AUDIO).orElseThrow() as OnnxTensor
                sepTensor.floatBuffer.get(sep, 0, sep.size)
                for ((name, _) in StemgenRtSpec.STATE_SHAPES) {
                    val nextTensor = results.get("next_$name").orElseThrow() as OnnxTensor
                    val dst = stateDirectBufs[name]!!
                    dst.clear()
                    dst.put(nextTensor.floatBuffer)
                    dst.rewind()
                }
                if (!emit) return
                if (!gainsSettled) {
                    curV = gV; curD = gD; curB = gB; curO = gO
                    gainsSettled = true
                }
                ensureOutCap((outFrames + hop) * 2)
                // StemgenRT order: 0=Drums, 1=Bass, 2=Vocals, 3=Other.
                val stemStride = 2 * hop
                for (i in 0 until hop) {
                    curV += (gV - curV) * sampleGlide
                    curD += (gD - curD) * sampleGlide
                    curB += (gB - curB) * sampleGlide
                    curO += (gO - curO) * sampleGlide
                    if (preRollRemaining > 0) {
                        preRollRemaining--
                        continue
                    }
                    val l = sep[0 * stemStride + i] * curD +
                        sep[1 * stemStride + i] * curB +
                        sep[2 * stemStride + i] * curV +
                        sep[3 * stemStride + i] * curO
                    val r = sep[0 * stemStride + hop + i] * curD +
                        sep[1 * stemStride + hop + i] * curB +
                        sep[2 * stemStride + hop + i] * curV +
                        sep[3 * stemStride + hop + i] * curO
                    val idx = outFrames * 2
                    outInterleaved[idx] = l
                    outInterleaved[idx + 1] = r
                    outFrames++
                }
            }
        }

        // Warm up ORT JIT and thread pool before signaling readiness to the host.
        repeat(2) { runOneHop(1f, 1f, 1f, 1f, emit = false) }
        resetState()

        val ins = DataInputStream(BufferedInputStream(System.`in`, 65_536))
        val out = DataOutputStream(BufferedOutputStream(System.out, 65_536))
        var rxBytes = ByteArray(0)
        var inBuf = FloatArray(0)
        var txBytes = ByteArray(0)
        try {
            out.writeInt(LiveNeuralStemBridge.STREAM_MAGIC)
            out.flush()
            while (true) {
                val cmd = try {
                    ins.readUnsignedByte()
                } catch (_: java.io.EOFException) {
                    break
                }
                when (cmd) {
                    LiveNeuralStemBridge.CMD_QUIT -> break
                    LiveNeuralStemBridge.CMD_RESET -> {
                        resetState()
                        out.writeInt(0)
                        out.flush()
                    }
                    LiveNeuralStemBridge.CMD_PROCESS -> {
                        val frames = ins.readInt()
                        val gV = ins.readFloat()
                        val gD = ins.readFloat()
                        val gB = ins.readFloat()
                        val gO = ins.readFloat()
                        val floatCount = frames * 2
                        val byteCount = floatCount * 4
                        if (rxBytes.size < byteCount) rxBytes = ByteArray(byteCount)
                        if (inBuf.size < floatCount) inBuf = FloatArray(floatCount)
                        ins.readFully(rxBytes, 0, byteCount)
                        ByteBuffer.wrap(rxBytes, 0, byteCount)
                            .order(ByteOrder.LITTLE_ENDIAN)
                            .asFloatBuffer()
                            .get(inBuf, 0, floatCount)

                        val modelIn = if (needsResample) {
                            inResampler.process(inBuf, frames, inStep)
                        } else {
                            inBuf
                        }
                        val modelInFrames = if (needsResample) modelIn.size / 2 else frames
                        ensureInCap(inQueueLen + modelInFrames)
                        for (i in 0 until modelInFrames) {
                            inQueueL[inQueueLen + i] = modelIn[i * 2]
                            inQueueR[inQueueLen + i] = modelIn[i * 2 + 1]
                        }
                        inQueueLen += modelInFrames

                        outFrames = 0
                        var consumed = 0
                        while (inQueueLen - consumed >= hop) {
                            if (consumed > 0) {
                                val rem = inQueueLen - consumed
                                System.arraycopy(inQueueL, consumed, inQueueL, 0, rem)
                                System.arraycopy(inQueueR, consumed, inQueueR, 0, rem)
                                inQueueLen = rem
                                consumed = 0
                            }
                            runOneHop(gV, gD, gB, gO, emit = true)
                            consumed += hop
                        }
                        if (consumed > 0) {
                            val rem = inQueueLen - consumed
                            if (rem > 0) {
                                System.arraycopy(inQueueL, consumed, inQueueL, 0, rem)
                                System.arraycopy(inQueueR, consumed, inQueueR, 0, rem)
                            }
                            inQueueLen = rem
                        }

                        val replyFloats: FloatArray
                        val replyFloatCount: Int
                        if (outFrames > 0) {
                            if (needsResample) {
                                replyFloats = outResampler.process(outInterleaved, outFrames, outStep)
                                replyFloatCount = replyFloats.size
                            } else {
                                replyFloats = outInterleaved
                                replyFloatCount = outFrames * 2
                            }
                        } else {
                            replyFloats = outInterleaved
                            replyFloatCount = 0
                        }
                        val replyFrames = replyFloatCount / 2
                        val payloadBytes = replyFrames * 8
                        val totalBytes = 4 + payloadBytes
                        if (txBytes.size < totalBytes) txBytes = ByteArray(totalBytes)
                        val hdr = ByteBuffer.wrap(txBytes, 0, 4).order(ByteOrder.BIG_ENDIAN)
                        hdr.putInt(replyFrames)
                        if (payloadBytes > 0) {
                            ByteBuffer.wrap(txBytes, 4, payloadBytes)
                                .order(ByteOrder.LITTLE_ENDIAN)
                                .asFloatBuffer()
                                .put(replyFloats, 0, replyFrames * 2)
                        }
                        out.write(txBytes, 0, totalBytes)
                        out.flush()
                    }
                    else -> break
                }
            }
        } finally {
            inputs.values.forEach { runCatching { it.close() } }
            runCatching { session.close() }
        }
    }

    private const val DAEMON_IDLE_TIMEOUT_MS = 30_000L
}
