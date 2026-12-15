package com.exo.musicplayer.data.archive

import java.io.File
import java.io.RandomAccessFile
import java.util.logging.Level
import java.util.logging.Logger
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.images.AndroidArtwork
import org.jaudiotagger.tag.reference.PictureTypes

/**
 * In-Lucense metadata and cover art to embed into an exported audio file
 * inside a "Zip and ship" archive without modifying the original library file.
 */
data class ArchiveMetadata(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val year: Int? = null,
    val genre: String? = null,
    val trackNumber: Int? = null,
    val coverBytes: (() -> ByteArray?)? = null
) {
    fun hasTagFields(): Boolean =
        !title.isNullOrBlank() ||
            !artist.isNullOrBlank() ||
            !album.isNullOrBlank() ||
            !albumArtist.isNullOrBlank() ||
            year != null ||
            !genre.isNullOrBlank() ||
            trackNumber != null ||
            coverBytes != null
}

/**
 * Writes [ArchiveMetadata] onto a staged temporary audio file via JAudioTagger.
 *
 * Uses [AndroidArtwork] rather than AWT artwork classes so the exact same
 * tag/cover embedding path runs cleanly on both Desktop JVM and Android.
 */
internal object ArchiveTagWriter {

    @Suppress("unused")
    private val quietTags: Logger = Logger.getLogger("org.jaudiotagger").apply { level = Level.SEVERE }

    private val FAMILIES = mapOf(
        "mp3" to setOf("mp3"),
        "m4a" to setOf("m4a", "mp4", "m4b", "m4p"),
        "flac" to setOf("flac"),
        "ogg" to setOf("ogg", "oga", "opus"),
        "wav" to setOf("wav"),
        "aif" to setOf("aif", "aiff", "aifc")
    )

    fun apply(stagedFile: File, metadata: ArchiveMetadata): Boolean = runCatching {
        if (!metadata.hasTagFields()) return false

        TagOptionSingleton.getInstance().isAndroid = true
        val format = detectFormat(stagedFile)
        val audio = if (format.isNotEmpty()) {
            AudioFileIO.readAs(stagedFile, format)
        } else {
            AudioFileIO.read(stagedFile)
        }
        val tag = audio.tagOrCreateAndSetDefault

        fun setIfPresent(key: FieldKey, value: String?) {
            val clean = value?.trim()?.takeIf { it.isNotEmpty() } ?: return
            tag.setField(key, clean)
        }

        setIfPresent(FieldKey.TITLE, metadata.title)
        setIfPresent(FieldKey.ARTIST, metadata.artist)
        setIfPresent(FieldKey.ALBUM, metadata.album)
        setIfPresent(FieldKey.ALBUM_ARTIST, metadata.albumArtist)
        metadata.year?.takeIf { it > 0 }?.let { tag.setField(FieldKey.YEAR, it.toString()) }
        setIfPresent(FieldKey.GENRE, metadata.genre)
        metadata.trackNumber?.takeIf { it > 0 }?.let { tag.setField(FieldKey.TRACK, it.toString()) }

        val artBytes = runCatching { metadata.coverBytes?.invoke() }.getOrNull()
        if (artBytes != null && artBytes.isNotEmpty()) {
            val artwork = AndroidArtwork().apply {
                binaryData = artBytes
                mimeType = detectImageMime(artBytes)
                description = ""
                pictureType = PictureTypes.DEFAULT_ID
            }
            tag.deleteArtworkField()
            tag.setField(artwork)
        }

        audio.commit()
        true
    }.getOrDefault(false)

    private fun detectFormat(file: File): String {
        val named = file.extension.lowercase()
        val real = runCatching { sniffAudioKind(file) }.getOrNull() ?: return named
        val family = FAMILIES[real] ?: return real
        return if (named in family) named else real
    }

    private fun sniffAudioKind(file: File): String? = RandomAccessFile(file, "r").use { input ->
        val head = ByteArray(12)
        if (input.read(head) < 12) return null
        if (head.startsWith(0, "ID3")) {
            val size = ((head[6].toInt() and 0x7f) shl 21) or
                ((head[7].toInt() and 0x7f) shl 14) or
                ((head[8].toInt() and 0x7f) shl 7) or
                (head[9].toInt() and 0x7f)
            val after = 10L + size
            if (after + 12 > input.length()) return null
            input.seek(after)
            val next = ByteArray(12)
            if (input.read(next) < 12) return null
            return kindOf(next)
        }
        kindOf(head)
    }

    private fun kindOf(head: ByteArray): String? {
        val first = head[0].toInt() and 0xFF
        val second = head[1].toInt() and 0xFF
        return when {
            head.startsWith(4, "ftyp") -> "m4a"
            head.startsWith(0, "fLaC") -> "flac"
            head.startsWith(0, "OggS") -> "ogg"
            head.startsWith(0, "RIFF") && head.startsWith(8, "WAVE") -> "wav"
            head.startsWith(0, "FORM") && (head.startsWith(8, "AIFF") || head.startsWith(8, "AIFC")) -> "aif"
            first == 0xFF && (second and 0xE0) == 0xE0 && ((second shr 1) and 3) != 0 -> "mp3"
            else -> null
        }
    }

    private fun ByteArray.startsWith(at: Int, text: String): Boolean =
        size >= at + text.length && text.indices.all { this[at + it] == text[it].code.toByte() }

    private fun detectImageMime(bytes: ByteArray): String = when {
        bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "image/png"
        bytes.size >= 3 &&
            bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() -> "image/gif"
        bytes.size >= 12 &&
            bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
            bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() &&
            bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte() -> "image/webp"
        else -> "image/jpeg"
    }
}
