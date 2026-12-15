package com.exo.musicplayer.data.archive

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey

class MusicArchiveTest {

    private fun writeMinimalMp3(target: File) {
        // MPEG-1 Layer III, 128 kbps, 44.1 kHz, Joint Stereo (417 bytes/frame).
        val frame = ByteArray(417)
        frame[0] = 0xFF.toByte()
        frame[1] = 0xFB.toByte()
        frame[2] = 0x90.toByte()
        frame[3] = 0x00
        ByteArrayOutputStream().use { out ->
            repeat(12) { out.write(frame) }
            target.writeBytes(out.toByteArray())
        }
    }

    private fun minimalPng(): ByteArray = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
        0x08, 0x02, 0x00, 0x00, 0x00, 0x90.toByte(), 0x77, 0x53,
        0xDE.toByte(), 0x00, 0x00, 0x00, 0x0C, 0x49, 0x44, 0x41,
        0x54, 0x08, 0xD7.toByte(), 0x63, 0xF8.toByte(), 0xCF.toByte(), 0xC0.toByte(), 0x00,
        0x00, 0x03, 0x01, 0x01, 0x00, 0x18, 0xDD.toByte(), 0x8D.toByte(),
        0xB0.toByte(), 0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E,
        0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte()
    )

    @Test
    fun `zip embeds in-Lucense name, cover art, album, year and genre without mutating source`() {
        val dir = Files.createTempDirectory("lucense-archive-test").toFile()
        try {
            val sourceMp3 = File(dir, "raw_import_12345.mp3")
            writeMinimalMp3(sourceMp3)
            val originalBytes = sourceMp3.readBytes()

            val cover = minimalPng()
            val zipDest = File(dir, "out/Lucense Playlist.zip")
            val entries = listOf(
                ArchiveEntry(
                    source = sourceMp3,
                    entryName = "1 Asteria - Fresh Start.mp3",
                    metadata = ArchiveMetadata(
                        title = "Fresh Start",
                        artist = "Asteria",
                        album = "Midnight EP",
                        albumArtist = "Asteria",
                        year = 2025,
                        genre = "Hyperpop",
                        trackNumber = 1,
                        coverBytes = { cover }
                    )
                )
            )

            val result = MusicArchive.zip(entries, zipDest).getOrThrow()
            assertEquals(1, result.included)
            assertTrue(result.skipped.isEmpty())

            // Original library file must stay untouched.
            assertContentEquals(originalBytes, sourceMp3.readBytes())
            assertNull(AudioFileIO.read(sourceMp3).tag)

            // No leftover staged temp files in output directory.
            assertEquals(listOf("Lucense Playlist.zip"), zipDest.parentFile.list()?.toList())

            // Extract and verify embedded tags + cover inside the zipped copy.
            val extracted = File(dir, "extracted.mp3")
            ZipFile(zipDest).use { zf ->
                val zipEntry = zf.getEntry("1 Asteria - Fresh Start.mp3")
                zf.getInputStream(zipEntry).use { input ->
                    extracted.outputStream().use { output -> input.copyTo(output) }
                }
            }

            val tagged = AudioFileIO.read(extracted).tag
            assertEquals("Fresh Start", tagged.getFirst(FieldKey.TITLE))
            assertEquals("Asteria", tagged.getFirst(FieldKey.ARTIST))
            assertEquals("Midnight EP", tagged.getFirst(FieldKey.ALBUM))
            assertEquals("Asteria", tagged.getFirst(FieldKey.ALBUM_ARTIST))
            assertEquals("2025", tagged.getFirst(FieldKey.YEAR))
            assertEquals("Hyperpop", tagged.getFirst(FieldKey.GENRE))
            assertEquals("1", tagged.getFirst(FieldKey.TRACK))
            assertContentEquals(cover, tagged.firstArtwork.binaryData)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `zip falls back gracefully to original bytes when file container is untaggable`() {
        val dir = Files.createTempDirectory("lucense-archive-fallback").toFile()
        try {
            val raw = File(dir, "blob.dat").apply { writeText("not-an-audio-container") }
            val zipDest = File(dir, "out/Lucense Fallback.zip")
            val result = MusicArchive.zip(
                entries = listOf(
                    ArchiveEntry(
                        source = raw,
                        entryName = "1 Blob.dat",
                        metadata = ArchiveMetadata(title = "Blob", artist = "Unknown", year = 2024)
                    )
                ),
                destination = zipDest
            ).getOrThrow()

            assertEquals(1, result.included)
            assertEquals(listOf("Lucense Fallback.zip"), zipDest.parentFile.list()?.toList())
            ZipFile(zipDest).use { zf ->
                val content = zf.getInputStream(zf.getEntry("1 Blob.dat")).bufferedReader().readText()
                assertEquals("not-an-audio-container", content)
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
