package com.exo.musicplayer.desktop.audio

import com.exo.musicplayer.data.audio.StemCacheFormat
import com.exo.musicplayer.desktop.data.ToolPaths
import com.exo.musicplayer.desktop.system.Platform
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Optional legacy Python Demucs (`htdemucs`) backend.
 *
 * Heavy download (~1.5–2.5 GB isolated Python venv + PyTorch + Demucs) and CPU-only unless the
 * user manually configures CUDA PyTorch. Kept strictly as an opt-in fallback for users who want
 * original HTDemucs alongside the zero-Python ONNX engines.
 */
class LegacyPythonDemucs(
    @Volatile var stemsRoot: File,
    private val runtimeRoot: File
) {
    @Volatile
    private var activeProcess: Process? = null

    @Volatile
    private var cachedCommand: List<String>? = null

    @Volatile
    private var commandProbed = false

    @Volatile
    private var cachedCudaAvailable: Boolean? = null

    fun clearProbeCache() {
        commandProbed = false
        cachedCommand = null
        cachedCudaAvailable = null
    }

    private fun venvDir(): File = File(runtimeRoot, "venv")

    private fun venvPython(): File =
        if (Platform.isWindows) File(venvDir(), "Scripts/python.exe")
        else File(venvDir(), "bin/python")

    private fun venvDemucs(): File =
        if (Platform.isWindows) File(venvDir(), "Scripts/demucs.exe")
        else File(venvDir(), "bin/demucs")

    fun detectDemucsCommand(): List<String>? {
        if (commandProbed) return cachedCommand
        val detected = detectDemucsCommandUncached()
        cachedCommand = detected
        commandProbed = true
        return detected
    }

    private fun detectDemucsCommandUncached(): List<String>? {
        val managedDemucs = venvDemucs()
        if (managedDemucs.isFile && (Platform.isWindows || managedDemucs.canExecute())) {
            return listOf(managedDemucs.absolutePath)
        }
        val managedPython = venvPython()
        if (managedPython.isFile && probeCommand(listOf(managedPython.absolutePath, "-m", "demucs", "--help"))) {
            return listOf(managedPython.absolutePath, "-m", "demucs")
        }
        val candidates = listOf(
            listOf("demucs"),
            listOf("python3", "-m", "demucs"),
            listOf("python", "-m", "demucs"),
            listOf("py", "-3", "-m", "demucs")
        )
        return candidates.firstOrNull { cmd -> probeCommand(cmd + "--help") }
    }

    private fun detectCudaAvailable(demucsCmd: List<String>): Boolean {
        cachedCudaAvailable?.let { return it }
        val pythonExe = when {
            venvPython().isFile -> venvPython().absolutePath
            demucsCmd.size >= 3 && demucsCmd[1] == "-m" -> demucsCmd[0]
            else -> null
        } ?: return false
        val hasCuda = runCatching {
            val p = ProcessBuilder(pythonExe, "-c", "import torch; print(int(torch.cuda.is_available()))")
                .redirectErrorStream(true)
                .start()
            val done = p.waitFor(8, TimeUnit.SECONDS)
            if (!done) {
                p.destroyForcibly()
                false
            } else {
                p.exitValue() == 0 && p.inputStream.bufferedReader().readText().trim().endsWith("1")
            }
        }.getOrDefault(false)
        cachedCudaAvailable = hasCuda
        return hasCuda
    }

    private fun findPython3(): List<String>? {
        val candidates = if (Platform.isWindows) {
            listOf(listOf("py", "-3"), listOf("python3"), listOf("python"))
        } else {
            listOf(listOf("python3"), listOf("python"))
        }
        return candidates.firstOrNull { cmd ->
            runCatching {
                val p = ProcessBuilder(cmd + listOf("-c", "import sys; assert sys.version_info >= (3, 9)"))
                    .redirectErrorStream(true)
                    .start()
                val done = p.waitFor(5, TimeUnit.SECONDS)
                if (!done) {
                    p.destroyForcibly()
                    false
                } else {
                    p.exitValue() == 0
                }
            }.getOrDefault(false)
        }
    }

    private fun probeCommand(command: List<String>): Boolean = runCatching {
        val p = ProcessBuilder(command)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val done = p.waitFor(8, TimeUnit.SECONDS)
        if (!done) {
            p.destroyForcibly()
            false
        } else {
            p.exitValue() == 0
        }
    }.getOrDefault(false)

    fun installDemucs(onStatus: (String) -> Unit): Result<List<String>> {
        val existing = detectDemucsCommand()
        if (existing != null) {
            onStatus("Python Demucs is already installed.")
            return Result.success(existing)
        }
        val python = findPython3()
            ?: return Result.failure(
                IllegalStateException("Python 3.9+ was not found on PATH. Install Python 3 and try again.")
            )
        return runCatching {
            runtimeRoot.mkdirs()
            val venv = venvDir()
            onStatus("Creating isolated Python environment…")
            runChecked(python + listOf("-m", "venv", venv.absolutePath), onStatus)

            val vPy = venvPython().absolutePath
            onStatus("Updating pip…")
            runChecked(listOf(vPy, "-m", "pip", "install", "--upgrade", "pip"), onStatus)

            onStatus("Installing Demucs & PyTorch (~1.5–2.5 GB)…")
            runChecked(listOf(vPy, "-m", "pip", "install", "demucs", "soundfile"), onStatus)

            clearProbeCache()
            detectDemucsCommand()
                ?: error("Demucs installation finished, but the executable could not be found.")
        }
    }

    fun separate(
        file: File,
        outDir: File,
        cacheFormat: StemCacheFormat = StemCacheFormat.OPUS,
        onProgress: (Float, String) -> Unit
    ): Result<StemFiles> {
        val demucsCmd = detectDemucsCommand()
            ?: return Result.failure(
                IllegalStateException("Python Demucs is not installed yet. Install it from Settings → Playback.")
            )

        val tmpDir = File(stemsRoot, ".tmp-py-${System.nanoTime()}")
        return try {
            tmpDir.mkdirs()
            stemsRoot.mkdirs()
            val hasCuda = detectCudaAvailable(demucsCmd)
            val cpuJobs = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
            onProgress(
                0.02f,
                if (hasCuda) "Starting Python HTDemucs 6s (CUDA GPU)…" else "Starting Python HTDemucs 6s (CPU · ${cpuJobs}t)…"
            )

            val stagedInput = stageAsciiInput(file, tmpDir)
            val command = demucsCmd + listOf(
                "-n", MODEL_NAME,
                "-j", if (hasCuda) "1" else cpuJobs.toString(),
                "--out", tmpDir.absolutePath,
                stagedInput.absolutePath
            )
            val pb = ProcessBuilder(command).redirectErrorStream(true)
            pb.environment().apply {
                put("PYTHONUTF8", "1")
                put("PYTHONIOENCODING", "utf-8")
                put("PYTHONUNBUFFERED", "1")
                val ffmpegDir = ToolPaths.ffmpeg.takeIf { it.isFile }?.parentFile?.absolutePath
                if (!ffmpegDir.isNullOrBlank()) {
                    val pathKey = keys.firstOrNull { it.equals("PATH", ignoreCase = true) } ?: "PATH"
                    val existing = this[pathKey].orEmpty()
                    put(pathKey, if (existing.isBlank()) ffmpegDir else "$ffmpegDir${File.pathSeparator}$existing")
                }
            }
            val process = pb.start()
            activeProcess = process

            val lastLines = ArrayDeque<String>(32)
            BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
                val sb = StringBuilder()
                val buf = CharArray(256)
                while (true) {
                    val read = reader.read(buf)
                    if (read <= 0) break
                    for (i in 0 until read) {
                        val c = buf[i]
                        if (c == '\r' || c == '\n') {
                            val line = sb.toString().trim()
                            sb.setLength(0)
                            if (line.isNotEmpty()) {
                                if (lastLines.size >= 32) lastLines.removeFirst()
                                lastLines.addLast(line)
                                val pct = parseProgressPercent(line)
                                if (pct != null) {
                                    onProgress(pct * 0.90f, "HTDemucs separating… ${(pct * 100).toInt()}%")
                                } else {
                                    onProgress(0.05f, line.take(80))
                                }
                            }
                        } else {
                            sb.append(c)
                        }
                    }
                }
                val tail = sb.toString().trim()
                if (tail.isNotEmpty()) {
                    if (lastLines.size >= 32) lastLines.removeFirst()
                    lastLines.addLast(tail)
                    parseProgressPercent(tail)?.let { pct ->
                        onProgress(pct * 0.90f, "HTDemucs separating… ${(pct * 100).toInt()}%")
                    }
                }
            }

            val exit = process.waitFor()
            if (activeProcess === process) activeProcess = null
            if (exit != 0) {
                val detail = extractErrorDetail(lastLines, exit)
                return Result.failure(IllegalStateException("Python Demucs failed: $detail"))
            }

            val modelOut = File(tmpDir, MODEL_NAME)
            val trackFolder = modelOut.listFiles()?.firstOrNull { it.isDirectory }
                ?: return Result.failure(IllegalStateException("Demucs did not produce output stems."))

            outDir.mkdirs()
            val ffmpeg = ToolPaths.ffmpeg.takeIf { it.isFile }
            val ext = if (ffmpeg != null) cacheFormat.ext else "wav"
            // Remove older stem files in case cache format changed.
            outDir.listFiles()?.forEach { existing ->
                if (existing.isFile && !existing.name.endsWith(".$ext")) {
                    runCatching { existing.delete() }
                }
            }
            if (ffmpeg != null) {
                onProgress(0.93f, "Compressing HTDemucs 6s stems (${cacheFormat.label})…")
                val pool = Executors.newFixedThreadPool(STEM_NAMES.size) { r ->
                    Thread(r, "demucs-encode").apply { isDaemon = true }
                }
                try {
                    val tasks = STEM_NAMES.map { stemName ->
                        Callable {
                            val src = File(trackFolder, "$stemName.wav")
                            if (!src.isFile || src.length() <= 44L) {
                                error("Missing separated stem: $stemName.wav")
                            }
                            val dst = File(outDir, "$stemName.$ext")
                            reencodeWavWithFfmpeg(ffmpeg, src, dst, cacheFormat)
                        }
                    }
                    pool.invokeAll(tasks).forEach { it.get() }
                } finally {
                    pool.shutdownNow()
                }
            } else {
                for (stemName in STEM_NAMES) {
                    val src = File(trackFolder, "$stemName.wav")
                    if (!src.isFile || src.length() <= 44L) {
                        return Result.failure(IllegalStateException("Missing separated stem: $stemName.wav"))
                    }
                    val dst = File(outDir, "$stemName.$ext")
                    Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }

            val result = StemFiles(
                trackPath = file.absolutePath,
                vocals = File(outDir, "vocals.$ext"),
                drums = File(outDir, "drums.$ext"),
                bass = File(outDir, "bass.$ext"),
                other = File(outDir, "other.$ext"),
                backendLabel = "Python HTDemucs 6s",
                backendShortLabel = "Demucs 6s",
                guitar = File(outDir, "guitar.$ext").takeIf { it.isFile && it.length() > 44L },
                piano = File(outDir, "piano.$ext").takeIf { it.isFile && it.length() > 44L }
            )
            if (!result.allExist) {
                return Result.failure(IllegalStateException("Separated stem files could not be verified."))
            }
            onProgress(1f, "Python HTDemucs 6s stems ready.")
            Result.success(result)
        } catch (t: Throwable) {
            if (activeProcess != null) {
                runCatching { activeProcess?.destroyForcibly() }
                activeProcess = null
            }
            Result.failure(t)
        } finally {
            runCatching { tmpDir.deleteRecursively() }
        }
    }

    private fun reencodeWavWithFfmpeg(ffmpeg: File, wavIn: File, outFile: File, format: StemCacheFormat) {
        val args = buildList {
            add(ffmpeg.absolutePath)
            addAll(listOf("-hide_banner", "-loglevel", "error", "-nostdin", "-i", wavIn.absolutePath))
            when (format) {
                StemCacheFormat.OPUS -> addAll(listOf("-c:a", "libopus", "-b:a", "160k", "-vbr", "on", "-compression_level", "5"))
                StemCacheFormat.FLAC -> addAll(listOf("-c:a", "flac", "-compression_level", "5"))
            }
            add("-y")
            add(outFile.absolutePath)
        }
        val p = ProcessBuilder(args).redirectErrorStream(true).start()
        val err = p.inputStream.bufferedReader().readText()
        if (p.waitFor() != 0 || !outFile.isFile || outFile.length() <= 44L) {
            error("ffmpeg failed encoding ${outFile.name}: ${err.trim().take(180)}")
        }
    }

    private fun runChecked(command: List<String>, onStatus: (String) -> Unit) {
        val process = ProcessBuilder(command)
            .redirectErrorStream(true)
            .start()
        activeProcess = process
        var lastLine = ""
        try {
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                while (true) {
                    val line = reader.readLine()?.trim() ?: break
                    if (line.isNotEmpty()) {
                        lastLine = line
                        onStatus(line.take(90))
                    }
                }
            }
            val exit = process.waitFor()
            if (exit != 0) {
                error("Command failed ($exit): ${lastLine.ifBlank { command.joinToString(" ") }}")
            }
        } finally {
            if (activeProcess === process) activeProcess = null
        }
    }

    fun cancel() {
        val p = activeProcess ?: return
        activeProcess = null
        runCatching { p.destroyForcibly() }
    }

    companion object {
        const val MODEL_NAME = "htdemucs_6s"
        private val STEM_NAMES = listOf("vocals", "drums", "bass", "other", "guitar", "piano")
        private val PERCENT_REGEX = Regex("""(\d{1,3})\s*%""")
        private val ERROR_LINE_REGEX = Regex(
            """(Error:|Exception:|RuntimeError|ModuleNotFoundError|OSError|UnicodeEncodeError|CUDA|ImportError|Traceback)""",
            RegexOption.IGNORE_CASE
        )

        internal fun parseProgressPercent(line: String): Float? {
            val match = PERCENT_REGEX.find(line) ?: return null
            val pct = match.groupValues[1].toIntOrNull() ?: return null
            if (pct !in 0..100) return null
            return pct / 100f
        }

        internal fun stageAsciiInput(file: File, tmpDir: File): File {
            val safeExt = file.extension
                .filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
                .lowercase()
                .take(10)
                .ifBlank { "audio" }
            val staged = File(tmpDir, "input.$safeExt")
            runCatching {
                Files.deleteIfExists(staged.toPath())
                Files.createLink(staged.toPath(), file.toPath())
            }.onFailure {
                Files.copy(file.toPath(), staged.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            return staged
        }

        internal fun extractErrorDetail(lines: Collection<String>, exitCode: Int): String {
            val meaningful = lines.map { it.trim() }.filter { line ->
                line.isNotEmpty() &&
                    !line.startsWith("Separated tracks will be stored in", ignoreCase = true) &&
                    !line.startsWith("Selected model is a bag of", ignoreCase = true)
            }
            val chosen = meaningful.lastOrNull { ERROR_LINE_REGEX.containsMatchIn(it) }
                ?: meaningful.lastOrNull()
            return if (chosen.isNullOrBlank()) {
                "exit code $exitCode"
            } else {
                val suffix = " (exit $exitCode)"
                val maxMsg = (220 - suffix.length).coerceAtLeast(40)
                chosen.take(maxMsg) + suffix
            }
        }
    }
}
