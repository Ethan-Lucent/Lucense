package com.exo.musicplayer.desktop.audio

import com.exo.musicplayer.desktop.system.Platform
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Observable state for the optional on-demand AI Stem Splitter (HTDemucs). */
data class AiSplitterStatus(
    val available: Boolean = false,
    val installing: Boolean = false,
    val installMessage: String = "",
    val separatingTrackPath: String? = null,
    val progress: Float = 0f,
    val stageMessage: String = "",
    val error: String? = null,
    val cacheBytes: Long = 0L
)

/**
 * Optional on-demand AI stem separation powered by Demucs (`htdemucs`).
 *
 * Keeps the desktop installer lean: Instant DSP splitting works immediately
 * without any extra download, and users can optionally install Demucs into a
 * managed virtualenv under [runtimeRoot] (or reuse a global `demucs` install).
 * Separated 4-stem WAVs are cached under [stemsRoot] keyed by track metadata.
 */
class AiStemSeparator(
    private val stemsRoot: File,
    private val runtimeRoot: File
) {
    @Volatile
    private var activeProcess: Process? = null

    fun trackKey(file: File): String {
        val raw = "${file.absolutePath}|${file.length()}|${file.lastModified()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    fun cachedStems(file: File): StemFiles? {
        val dir = File(stemsRoot, trackKey(file))
        if (!dir.isDirectory) return null
        val stems = StemFiles(
            trackPath = file.absolutePath,
            vocals = File(dir, "vocals.wav"),
            drums = File(dir, "drums.wav"),
            bass = File(dir, "bass.wav"),
            other = File(dir, "other.wav")
        )
        return stems.takeIf { it.allExist }
    }

    private fun venvDir(): File = File(runtimeRoot, "venv")

    private fun venvPython(): File =
        if (Platform.isWindows) File(venvDir(), "Scripts/python.exe")
        else File(venvDir(), "bin/python")

    private fun venvDemucs(): File =
        if (Platform.isWindows) File(venvDir(), "Scripts/demucs.exe")
        else File(venvDir(), "bin/demucs")

    fun detectDemucsCommand(): List<String>? {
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
        return candidates.firstOrNull { cmd ->
            probeCommand(cmd + "--help")
        }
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
            onStatus("AI Splitter is already installed.")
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

            onStatus("Installing Demucs (HTDemucs model support)…")
            runChecked(listOf(vPy, "-m", "pip", "install", "demucs", "soundfile"), onStatus)

            detectDemucsCommand()
                ?: error("Demucs installation finished, but the executable could not be found.")
        }
    }

    fun separate(file: File, onProgress: (Float, String) -> Unit): Result<StemFiles> {
        cachedStems(file)?.let {
            onProgress(1f, "Loaded cached AI stems.")
            return Result.success(it)
        }
        val demucsCmd = detectDemucsCommand()
            ?: return Result.failure(
                IllegalStateException("AI Splitter (Demucs) is not installed yet.")
            )

        val key = trackKey(file)
        val outDir = File(stemsRoot, key)
        val tmpDir = File(stemsRoot, ".tmp-$key-${System.nanoTime()}")
        return try {
            tmpDir.mkdirs()
            stemsRoot.mkdirs()
            onProgress(0.02f, "Starting HTDemucs separation…")

            val command = demucsCmd + listOf(
                "-n", MODEL_NAME,
                "--out", tmpDir.absolutePath,
                file.absolutePath
            )
            val process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()
            activeProcess = process

            val lastLines = ArrayDeque<String>(16)
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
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
                                if (lastLines.size >= 16) lastLines.removeFirst()
                                lastLines.addLast(line)
                                val pct = parseProgressPercent(line)
                                if (pct != null) {
                                    onProgress(pct, "Separating stems… ${(pct * 100).toInt()}%")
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
                    if (lastLines.size >= 16) lastLines.removeFirst()
                    lastLines.addLast(tail)
                    parseProgressPercent(tail)?.let { pct ->
                        onProgress(pct, "Separating stems… ${(pct * 100).toInt()}%")
                    }
                }
            }

            val exit = process.waitFor()
            if (activeProcess === process) activeProcess = null
            if (exit != 0) {
                val detail = lastLines.lastOrNull()?.take(180) ?: "exit code $exit"
                return Result.failure(IllegalStateException("Demucs failed: $detail"))
            }

            val modelOut = File(tmpDir, MODEL_NAME)
            val trackFolder = modelOut.listFiles()?.firstOrNull { it.isDirectory }
                ?: return Result.failure(IllegalStateException("Demucs did not produce output stems."))

            outDir.mkdirs()
            for (stemName in STEM_NAMES) {
                val src = File(trackFolder, "$stemName.wav")
                if (!src.isFile || src.length() <= 44L) {
                    return Result.failure(IllegalStateException("Missing separated stem: $stemName.wav"))
                }
                val dst = File(outDir, "$stemName.wav")
                Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }

            val result = StemFiles(
                trackPath = file.absolutePath,
                vocals = File(outDir, "vocals.wav"),
                drums = File(outDir, "drums.wav"),
                bass = File(outDir, "bass.wav"),
                other = File(outDir, "other.wav")
            )
            if (!result.allExist) {
                return Result.failure(IllegalStateException("Separated stem files could not be verified."))
            }
            onProgress(1f, "Studio AI stems ready.")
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

    fun cacheSizeBytes(): Long = runCatching {
        if (!stemsRoot.isDirectory) return 0L
        stemsRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }.getOrDefault(0L)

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
        const val MODEL_NAME = "htdemucs"
        private val STEM_NAMES = listOf("vocals", "drums", "bass", "other")
        private val PERCENT_REGEX = Regex("""(\d{1,3})\s*%""")

        internal fun parseProgressPercent(line: String): Float? {
            val match = PERCENT_REGEX.find(line) ?: return null
            val pct = match.groupValues[1].toIntOrNull() ?: return null
            if (pct !in 0..100) return null
            return pct / 100f
        }
    }
}
