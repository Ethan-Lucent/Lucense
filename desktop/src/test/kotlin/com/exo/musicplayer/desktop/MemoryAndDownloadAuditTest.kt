package com.exo.musicplayer.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import com.exo.musicplayer.desktop.audio.AbLoop
import com.exo.musicplayer.desktop.data.Covers
import com.exo.musicplayer.desktop.download.YouTubeAhead
import com.exo.musicplayer.desktop.library.DesktopTrack
import com.exo.musicplayer.desktop.library.FolderLibrary
import com.exo.musicplayer.desktop.ui.GlassBackdrop
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface
import org.junit.jupiter.api.Timeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@Timeout(value = 60, unit = TimeUnit.SECONDS)
class MemoryAndDownloadAuditTest {

    @Test
    fun abLoopReleasesCacheOnClearAndInterrupt() {
        val loop = AbLoop(rate = 1000)
        val block = FloatArray(500 * 2) { 0.25f }
        loop.heard(block, 500L)
        loop.open(0L)
        repeat(10) { i -> loop.heard(block, (i + 2) * 500L) }
        val cacheField = AbLoop::class.java.getDeclaredField("cache").apply { isAccessible = true }
        val recordedSize = (cacheField.get(loop) as FloatArray).size
        assertTrue(recordedSize >= 5000 * 2, "expected recorded samples in cache, got $recordedSize")

        loop.clear()
        val afterClear = (cacheField.get(loop) as FloatArray).size
        assertEquals(0, afterClear, "AbLoop.clear() must release its FloatArray cache")

        loop.heard(block, 500L)
        loop.open(0L)
        loop.heard(block, 1000L)
        loop.interrupt()
        assertEquals(0, (cacheField.get(loop) as FloatArray).size, "AbLoop.interrupt() must release cache")
    }

    @Test
    fun glassBackdropClearsWallpaperCacheWhenRemoved() {
        val backdrop = GlassBackdrop()
        val wp = ImageBitmap(64, 64)
        backdrop.update(wp, 0.5f)
        val blurred = backdrop.blurredWallpaper(Color.Black, 12f, 200, 200, Color.DarkGray.copy(alpha = 0.5f))
        assertNotNull(blurred)

        val field = GlassBackdrop::class.java.getDeclaredField("blurredWallpaper").apply { isAccessible = true }
        val cache = field.get(backdrop)
        val croppedField = cache.javaClass.getDeclaredField("cropped").apply { isAccessible = true }
        assertNotNull(croppedField.get(cache))

        backdrop.update(null, 0.5f)
        assertNull(croppedField.get(cache), "removing wallpaper must release cached blurred bitmaps immediately")
    }

    @Test
    fun streamingMp3DurationMatchesFrameCountWithoutLoadingWholeFile() {
        val dir = Files.createTempDirectory("lucense-mp3-dur").toFile()
        try {
            val mp3 = File(dir, "test.mp3")
            // Valid MPEG-1 Layer III frame header: 0xFF 0xFB 0x90 0x00 -> 128 kbps, 44100 Hz, 417 bytes per frame, 1152 samples (~26.1224 ms)
            val frameLen = 417
            val frameCount = 100
            val frame = ByteArray(frameLen).apply {
                this[0] = 0xFF.toByte()
                this[1] = 0xFB.toByte()
                this[2] = 0x90.toByte()
                this[3] = 0x00.toByte()
            }
            mp3.outputStream().use { out ->
                // Prepend a tiny valid ID3v2 header (10 bytes + 16 bytes tag body = 26 bytes)
                out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 0, 16))
                out.write(ByteArray(16))
                repeat(frameCount) { out.write(frame) }
            }
            val measured = FolderLibrary.measure(mp3)
            val expected = (frameCount * 1152 * 1000.0 / 44100.0).toLong()
            assertEquals(expected, measured, "streaming mp3Millis must match exact frame duration")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun coversDeduplicateLargeBitmapsAcrossTracksAndTrimForTray() = runBlocking {
        val dir = Files.createTempDirectory("lucense-cover-dedup").toFile()
        try {
            // Write a real 300x300 PNG sidecar cover shared by two tracks in the same folder
            val png = Surface.makeRasterN32Premul(300, 300).use { s ->
                s.canvas.clear(0xFF336699.toInt())
                s.makeImageSnapshot().use { snap ->
                    snap.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes }
                }
            }
            File(dir, "cover.png").writeBytes(png)
            val f1 = File(dir, "track1.mp3").apply { writeBytes(ByteArray(64)) }
            val f2 = File(dir, "track2.mp3").apply { writeBytes(ByteArray(64)) }
            val t1 = DesktopTrack(f1, "T1", "A", "Alb", 1000L, 1, 2024, 64L)
            val t2 = DesktopTrack(f2, "T2", "A", "Alb", 1000L, 2, 2024, 64L)

            Covers.clearMemory()
            val b1 = Covers.load(t1, edge = 256)
            val b2 = Covers.load(t2, edge = 256)
            assertNotNull(b1)
            assertNotNull(b2)
            assertSame(b1, b2, "two tracks sharing identical album art must share one 256px ImageBitmap in RAM")

            Covers.trimForTray()
            assertNull(Covers.cached(t1, edge = 256), "trimForTray must drop 256px covers from RAM")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun youTubeAheadEvictsOldEntriesBeyondMaxFound() {
        val dir = Files.createTempDirectory("lucense-ahead-cap").toFile()
        try {
            YouTubeAhead.clear()
            val total = YouTubeAhead.MAX_FOUND + 12
            val files = (1..total).map { i ->
                val f = File(dir, "v$i.json").apply { writeText("{}") }
                YouTubeAhead.answered(
                    YouTubeAhead.Found(
                        id = "vid-$i",
                        info = f,
                        url = "https://example.invalid/$i",
                        expiresAt = System.currentTimeMillis() + 3_600_000L,
                        readAt = i.toLong()
                    )
                )
                f
            }
            val surviving = (1..total).count { YouTubeAhead.kept("vid-$it") != null }
            assertTrue(surviving <= YouTubeAhead.MAX_FOUND, "expected <= ${YouTubeAhead.MAX_FOUND}, got $surviving")
            val deletedFiles = files.count { !it.exists() }
            assertTrue(deletedFiles >= 12, "evicted entries must delete their disk .json files (deleted=$deletedFiles)")
            YouTubeAhead.clear()
        } finally {
            dir.deleteRecursively()
        }
    }
}
