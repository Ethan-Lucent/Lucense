package com.exo.musicplayer.desktop.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.io.File
import java.io.InputStream
import java.io.Reader
import java.net.URI

/**
 * Parses RFC 2483 `text/uri-list` and GNOME `x-special/gnome-copied-files` payloads
 * into local [File] entries, skipping comments, `copy`/`cut` headers, and non-file URIs.
 */
internal fun parseUriListFiles(raw: String): List<File> =
    raw.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && it != "copy" && it != "cut" }
        .mapNotNull { line ->
            runCatching {
                val uri = URI(line)
                if (uri.scheme.equals("file", ignoreCase = true)) File(uri) else null
            }.getOrNull()
        }
        .toList()

private fun readUriListPayload(transferable: Transferable, flavor: DataFlavor): String? = runCatching {
    when (val data = transferable.getTransferData(flavor)) {
        is String -> data
        is Reader -> data.use { it.readText() }
        is InputStream -> data.use { it.readBytes().toString(Charsets.UTF_8) }
        else -> null
    }
}.getOrNull()

/**
 * Takes what is dragged onto the window from outside Lucense: files and
 * folders from Explorer/Nautilus/Files, or text such as a link dragged out of a browser.
 *
 * Files are taken first when both are offered. [onText] says whether it could
 * use the text, and the OS is told whether the drop was accepted accordingly.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal fun fileDropTarget(
    onHover: (Boolean) -> Unit,
    onFiles: (List<File>) -> Unit,
    onText: (String) -> Boolean
): DragAndDropTarget = object : DragAndDropTarget {
    // A song dragged out of Lucense itself passes over the window on its way
    // out; it is not something being brought in.
    override fun onEntered(event: DragAndDropEvent) = onHover(!DragOut.active)
    override fun onExited(event: DragAndDropEvent) = onHover(false)
    override fun onEnded(event: DragAndDropEvent) = onHover(false)

    override fun onDrop(event: DragAndDropEvent): Boolean {
        onHover(false)
        if (DragOut.active) return false
        val transferable = event.awtTransferable
        val files = runCatching {
            (transferable.getTransferData(DataFlavor.javaFileListFlavor) as List<*>)
                .filterIsInstance<File>()
        }.getOrNull()
        if (!files.isNullOrEmpty()) {
            onFiles(files)
            return true
        }
        // GNOME/GTK apps (Nautilus, Files, Discord, Telegram) sometimes offer only text/uri-list
        // or x-special/gnome-copied-files without javaFileListFlavor.
        val uriFlavor = transferable.transferDataFlavors.firstOrNull { flavor ->
            val mime = flavor.mimeType.lowercase()
            (mime.startsWith("text/uri-list") || mime.startsWith("x-special/gnome-copied-files")) &&
                (flavor.representationClass == String::class.java ||
                    Reader::class.java.isAssignableFrom(flavor.representationClass) ||
                    InputStream::class.java.isAssignableFrom(flavor.representationClass))
        }
        if (uriFlavor != null) {
            val uriFiles = readUriListPayload(transferable, uriFlavor)?.let(::parseUriListFiles).orEmpty()
            if (uriFiles.isNotEmpty()) {
                onFiles(uriFiles)
                return true
            }
        }
        val text = runCatching {
            transferable.getTransferData(DataFlavor.stringFlavor) as String
        }.getOrNull() ?: return false
        val textUriFiles = parseUriListFiles(text).filter { it.exists() }
        if (textUriFiles.isNotEmpty()) {
            onFiles(textUriFiles)
            return true
        }
        return onText(text)
    }
}
