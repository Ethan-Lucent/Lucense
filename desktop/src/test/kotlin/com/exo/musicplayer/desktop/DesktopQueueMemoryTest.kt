package com.exo.musicplayer.desktop

import com.exo.musicplayer.desktop.data.DesktopQueueMemory
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DesktopQueueMemoryTest {

    @Test
    fun roundTripsQueueAndOrderPaths() {
        val dir = Files.createTempDirectory("lucense-queue-mem").toFile()
        try {
            val file = File(dir, "last-queue.txt")
            val queue = listOf("/music/a.mp3", "/music/b.flac", "/music/c.opus")
            val order = listOf("/music/b.flac", "/music/c.opus", "/music/a.mp3")

            DesktopQueueMemory.save(queue, order, file)
            val loaded = DesktopQueueMemory.load(file)
            assertEquals(queue, loaded?.queuePaths)
            assertEquals(order, loaded?.orderPaths)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun missingOrEmptyFileReturnsNull() {
        val dir = Files.createTempDirectory("lucense-queue-empty").toFile()
        try {
            val missing = File(dir, "does-not-exist.txt")
            assertNull(DesktopQueueMemory.load(missing))

            DesktopQueueMemory.save(emptyList(), emptyList(), missing)
            assertNull(DesktopQueueMemory.load(missing))
        } finally {
            dir.deleteRecursively()
        }
    }
}
