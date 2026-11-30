package com.exo.musicplayer.desktop.data

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Persists the desktop playback queue and its playing order (shuffled or plain)
 * alongside [DesktopSettings.lastTrack] so relaunching Lucense resumes inside
 * the full queue rather than isolating the last track by itself.
 *
 * Stored as a plain UTF-8 file in [AppDirs.root] rather than Java Preferences
 * because Preferences caps each value at 8 KB, which a medium library queue
 * would overflow.
 */
object DesktopQueueMemory {

    data class SavedQueue(
        val queuePaths: List<String>,
        val orderPaths: List<String>
    )

    private const val FILE_NAME = "last-queue.txt"
    private const val SECTION_QUEUE = "#QUEUE"
    private const val SECTION_ORDER = "#ORDER"

    private val defaultFile: File get() = File(AppDirs.root, FILE_NAME)

    fun save(queuePaths: List<String>, orderPaths: List<String>, file: File = defaultFile) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.bufferedWriter(Charsets.UTF_8).use { w ->
                w.appendLine(SECTION_QUEUE)
                for (p in queuePaths) {
                    if (p.isNotBlank()) w.appendLine(p)
                }
                w.appendLine(SECTION_ORDER)
                for (p in orderPaths) {
                    if (p.isNotBlank()) w.appendLine(p)
                }
            }
            try {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Throwable) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }.onFailure {
            System.err.println("Lucense: couldn't save playback queue: ${it.message}")
        }
    }

    fun load(file: File = defaultFile): SavedQueue? {
        if (!file.isFile) return null
        return runCatching {
            val queue = ArrayList<String>()
            val order = ArrayList<String>()
            var mode = 0
            file.forEachLine(Charsets.UTF_8) { raw ->
                val line = raw.trimEnd('\r')
                when {
                    line == SECTION_QUEUE -> mode = 1
                    line == SECTION_ORDER -> mode = 2
                    line.isNotBlank() && mode == 1 -> queue += line
                    line.isNotBlank() && mode == 2 -> order += line
                }
            }
            if (queue.isEmpty() && order.isEmpty()) null else SavedQueue(queue, order)
        }.getOrNull()
    }
}
