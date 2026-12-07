package com.exo.musicplayer.desktop

import com.exo.musicplayer.compat.AudioBackendKind
import com.exo.musicplayer.desktop.audio.AudioDevices
import com.exo.musicplayer.desktop.audio.PlaybackEngine
import com.exo.musicplayer.desktop.audio.WindowsWasapi
import com.exo.musicplayer.desktop.system.DesktopCompatibilityFacade
import com.exo.musicplayer.desktop.system.Platform
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WindowsWasapiTest {

    @Test
    fun deviceListParsingSkipsBlankAndMalformedLines() {
        val raw = "{id-1}\tSpeakers (G733)\n\nmalformed-line\n{id-2}\tHeadphones\n\tmissing-id\n"
        val parsed = WindowsWasapi.parseDeviceList(raw)
        assertEquals(2, parsed.size)
        assertEquals("{id-1}", parsed[0].id)
        assertEquals("Speakers (G733)", parsed[0].name)
        assertEquals("{id-2}", parsed[1].id)
        assertEquals("Headphones", parsed[1].name)
    }

    @Test
    fun nativeWasapiEnumeratesAndPlaysSilenceWithoutStalling() {
        assumeTrue(Platform.isWindows, "Windows-only native WASAPI test")
        assumeTrue(WindowsWasapi.isAvailable(), "lucense-wasapi.dll must be built and loadable")

        val devices = WindowsWasapi.listDevices()
        assertTrue(devices.isNotEmpty(), "Expected at least one active WASAPI render endpoint")

        val defaultRate = WindowsWasapi.defaultSampleRate()
        assertNotNull(defaultRate)
        assertTrue(defaultRate >= 44_100, "Unexpected default mixer rate: $defaultRate")

        val rate = AudioDevices.playbackRate()
        val format = AudioDevices.format(rate)
        val out = AudioDevices.openOutput(null, format)
        assertNotNull(out, "Expected default WASAPI output to open")
        try {
            assertFalse(out.isInvalidated())
            assertTrue(out.bufferSize > 0)

            val block = ByteArray(1024 * format.frameSize)
            val deadlineNs = System.nanoTime() + 1_500_000_000L
            var totalWritten = 0
            while (System.nanoTime() < deadlineNs) {
                val avail = out.available()
                assertTrue(avail >= 0, "WASAPI available() returned $avail")
                if (avail >= block.size) {
                    val written = out.write(block, 0, block.size)
                    assertTrue(written > 0, "Expected non-zero write when avail=$avail")
                    totalWritten += written
                } else {
                    Thread.sleep(5)
                }
            }
            assertTrue(totalWritten > block.size * 10, "Too few bytes written: $totalWritten")
            val posAfterPlay = out.longFramePosition
            assertTrue(posAfterPlay > 0L, "Expected advancing frame position, got $posAfterPlay")

            out.stop()
            Thread.sleep(100)
            out.flush()
            out.start()

            val posBeforeResumeWrite = out.longFramePosition
            Thread.sleep(250)
            assertTrue(
                out.longFramePosition > posBeforeResumeWrite,
                "Expected frame position to advance after flush+resume"
            )
        } finally {
            out.close()
        }
    }

    @Test
    fun desktopCompatReportsWasapiSharedWhenDllAvailable() {
        assumeTrue(Platform.isWindows && WindowsWasapi.isAvailable(), "Windows WASAPI DLL required")
        val engine = PlaybackEngine(48_000)
        try {
            val compat = DesktopCompatibilityFacade(
                engine = engine,
                outputsProvider = { AudioDevices.outputs() },
                selectedOutputsProvider = { emptyList() },
                mediaKeysActive = { false },
                ignoreExternalPause = { false }
            )
            assertEquals(AudioBackendKind.WASAPI_SHARED, compat.audioBackend)
            assertEquals(AudioBackendKind.WASAPI_SHARED, compat.formatStatus().backend)
        } finally {
            engine.release()
        }
    }
}
