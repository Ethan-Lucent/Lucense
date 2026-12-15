package com.exo.musicplayer.desktop.system

import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.FilenameFilter
import java.util.Locale
import javax.swing.JFileChooser
import javax.swing.UIManager
import javax.swing.filechooser.FileNameExtensionFilter

internal sealed interface LinuxDialogResult {
    data class Selected(val file: File) : LinuxDialogResult
    data object Cancelled : LinuxDialogResult
    data object Unavailable : LinuxDialogResult
}

/**
 * Native file pickers across Linux (GNOME `zenity` / KDE `kdialog` with Swing fallback,
 * avoiding OpenJDK's broken X11/Motif `java.awt.FileDialog`), Windows, and macOS.
 */
internal object NativeFileDialogs {

    private val systemLookAndFeel by lazy {
        runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    }

    internal fun preferredLinuxTools(desktopEnv: String?): List<String> {
        val lower = desktopEnv.orEmpty().lowercase(Locale.ROOT)
        return if (lower.contains("kde") || lower.contains("plasma")) {
            listOf("kdialog", "zenity")
        } else {
            listOf("zenity", "kdialog")
        }
    }

    internal fun zenityFilterFor(filterLabel: String, extensions: List<String>): String? {
        val globs = extensions
            .map { it.trim().trimStart('.').lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .flatMap { ext -> listOf("*.$ext", "*.${ext.uppercase(Locale.ROOT)}") }
            .distinct()
        if (globs.isEmpty()) return null
        return "$filterLabel | ${globs.joinToString(" ")}"
    }

    internal fun kdialogFilterFor(filterLabel: String, extensions: List<String>): String? {
        val globs = extensions
            .map { it.trim().trimStart('.').lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .flatMap { ext -> listOf("*.$ext", "*.${ext.uppercase(Locale.ROOT)}") }
            .distinct()
        if (globs.isEmpty()) return null
        return "${globs.joinToString(" ")}|$filterLabel"
    }

    fun runLinuxNativeFileDialog(
        title: String,
        directory: Boolean = false,
        save: Boolean = false,
        suggestedName: String? = null,
        kdialogFilter: String? = null,
        zenityFilter: String? = null
    ): LinuxDialogResult {
        if (!Platform.isLinux) return LinuxDialogResult.Unavailable
        val startDir = System.getProperty("user.home").orEmpty().ifBlank { "/" }
        val initialPath = if (suggestedName.isNullOrBlank()) startDir else File(startDir, suggestedName).absolutePath

        for (tool in preferredLinuxTools(System.getenv("XDG_CURRENT_DESKTOP"))) {
            when (tool) {
                "kdialog" -> Platform.onPath("kdialog")?.let { kdialog ->
                    val cmd = buildList {
                        add(kdialog.absolutePath)
                        add("--title"); add(title)
                        when {
                            directory -> {
                                add("--getexistingdirectory"); add(startDir)
                            }
                            save -> {
                                add("--getsavefilename"); add(initialPath)
                                kdialogFilter?.let { add(it) }
                            }
                            else -> {
                                add("--getopenfilename"); add(startDir)
                                kdialogFilter?.let { add(it) }
                            }
                        }
                    }
                    val res = runNativeDialogProcess(cmd)
                    if (res != LinuxDialogResult.Unavailable) return res
                }

                "zenity" -> Platform.onPath("zenity")?.let { zenity ->
                    val cmd = buildList {
                        add(zenity.absolutePath)
                        add("--file-selection")
                        add("--title=$title")
                        if (directory) add("--directory")
                        if (save) {
                            add("--save"); add("--confirm-overwrite")
                            if (!suggestedName.isNullOrBlank()) add("--filename=$initialPath")
                        }
                        if (!zenityFilter.isNullOrBlank()) {
                            add("--file-filter=$zenityFilter")
                            add("--file-filter=All files | *")
                        }
                    }
                    val res = runNativeDialogProcess(cmd)
                    if (res != LinuxDialogResult.Unavailable) return res
                }
            }
        }

        return LinuxDialogResult.Unavailable
    }

    private fun runNativeDialogProcess(command: List<String>): LinuxDialogResult = runCatching {
        val process = ProcessBuilder(command)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val output = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
        val code = process.waitFor()
        when {
            code == 0 && output.isNotBlank() -> LinuxDialogResult.Selected(File(output))
            code == 1 || (code == 0 && output.isBlank()) -> LinuxDialogResult.Cancelled
            else -> LinuxDialogResult.Unavailable
        }
    }.getOrDefault(LinuxDialogResult.Unavailable)

    fun chooseOpenFile(
        title: String,
        extensions: List<String>,
        filterLabel: String
    ): File? {
        val cleanExts = extensions
            .map { it.trim().trimStart('.').lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .distinct()

        if (Platform.isLinux) {
            when (val res = runLinuxNativeFileDialog(
                title = title,
                kdialogFilter = kdialogFilterFor(filterLabel, cleanExts),
                zenityFilter = zenityFilterFor(filterLabel, cleanExts)
            )) {
                is LinuxDialogResult.Selected -> return res.file
                LinuxDialogResult.Cancelled -> return null
                LinuxDialogResult.Unavailable -> Unit
            }
            systemLookAndFeel
            val chooser = JFileChooser().apply {
                dialogTitle = title
                fileSelectionMode = JFileChooser.FILES_ONLY
                isAcceptAllFileFilterUsed = true
                if (cleanExts.isNotEmpty()) {
                    fileFilter = FileNameExtensionFilter(filterLabel, *cleanExts.toTypedArray())
                }
            }
            return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                chooser.selectedFile
            } else {
                null
            }
        }

        val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
        if (cleanExts.isNotEmpty()) {
            dialog.file = cleanExts.joinToString(";") { "*.$it" }
            dialog.filenameFilter = FilenameFilter { _, name ->
                val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                ext in cleanExts
            }
        }
        dialog.isVisible = true
        val dir = dialog.directory ?: return null
        val file = dialog.file ?: return null
        return File(dir, file)
    }
}
