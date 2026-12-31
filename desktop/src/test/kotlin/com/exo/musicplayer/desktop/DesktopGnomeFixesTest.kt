package com.exo.musicplayer.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.onClick
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.data.audio.SpectrumAnalyser
import com.exo.musicplayer.desktop.audio.BeatTap
import com.exo.musicplayer.desktop.ui.AnalyserDemand
import com.exo.musicplayer.desktop.ui.BarRight
import com.exo.musicplayer.desktop.ui.DRAG_OUT_THRESHOLD
import com.exo.musicplayer.desktop.ui.DragOut
import com.exo.musicplayer.desktop.ui.LucenseDesktopTheme
import com.exo.musicplayer.desktop.ui.SidePanelKind
import com.exo.musicplayer.desktop.system.NativeFileDialogs
import com.exo.musicplayer.desktop.ui.clampDragOverlayPosition
import com.exo.musicplayer.desktop.ui.dragLabelFor
import com.exo.musicplayer.desktop.ui.dragOutFiles
import com.exo.musicplayer.desktop.ui.fitScale
import com.exo.musicplayer.desktop.ui.lyricsToggleHighlighted
import com.exo.musicplayer.desktop.ui.parseUriListFiles
import com.exo.musicplayer.desktop.ui.renderDragBadge
import com.exo.musicplayer.desktop.ui.shouldBeginFileDrag
import java.awt.Point
import java.awt.Rectangle
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalFoundationApi::class)
class DesktopGnomeFixesTest {

    private fun icon(size: Int) = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)

    @Test
    fun linuxWindowIconsDropOversizeAndOrderLargestFirst() {
        val raw = listOf(16, 20, 24, 32, 40, 48, 64, 128, 256).map(::icon)

        val linux = windowIconsForPlatform(raw, isLinux = true)
        assertEquals(listOf(128, 64, 48, 40, 32, 24, 20, 16), linux.map { it.width })

        val windows = windowIconsForPlatform(raw, isLinux = false)
        assertEquals(listOf(16, 20, 24, 32, 40, 48, 64, 128, 256), windows.map { it.width })

        val oversizeOnly = windowIconsForPlatform(listOf(icon(256), icon(512)), isLinux = true)
        assertEquals(listOf(512, 256), oversizeOnly.map { it.width })

        assertTrue(windowIconsForPlatform(emptyList(), isLinux = true).isEmpty())
    }

    @Test
    fun mainDesignSizeKeepsOneToOneResolutionOnTiled1080pWindow() {
        assertEquals(820f, MAIN_DESIGN_WIDTH.value)
        assertEquals(500f, MAIN_DESIGN_HEIGHT.value)

        // Live 1080p half-screen / tiled geometry (954x500) and design floor (820x500) avoid sub-1x blur.
        assertEquals(
            1f,
            fitScale(954f, 500f, 1f, MAIN_DESIGN_WIDTH.value, MAIN_DESIGN_HEIGHT.value, 0.8f, 1f),
            0.0001f
        )
        assertEquals(
            1f,
            fitScale(820f, 500f, 1f, MAIN_DESIGN_WIDTH.value, MAIN_DESIGN_HEIGHT.value, 0.8f, 1f),
            0.0001f
        )

        // Windows narrower than 820 dp still shrink cleanly and respect minScale = 0.8f.
        assertEquals(
            760f / 820f,
            fitScale(760f, 500f, 1f, MAIN_DESIGN_WIDTH.value, MAIN_DESIGN_HEIGHT.value, 0.8f, 1f),
            0.0001f
        )
        assertEquals(
            0.8f,
            fitScale(500f, 300f, 1f, MAIN_DESIGN_WIDTH.value, MAIN_DESIGN_HEIGHT.value, 0.8f, 1f),
            0.0001f
        )
    }

    @Test
    fun lyricsToggleAndAnalyserDemandTrackRealPanelLifecycle() {
        assertFalse(lyricsToggleHighlighted(detached = false, fullscreen = false))
        assertTrue(lyricsToggleHighlighted(detached = true, fullscreen = false))
        assertTrue(lyricsToggleHighlighted(detached = false, fullscreen = true))
        assertTrue(lyricsToggleHighlighted(detached = true, fullscreen = true))

        val spectrum = SpectrumAnalyser()
        val beat = BeatTap()
        assertFalse(spectrum.enabled)
        assertFalse(beat.enabled)

        // Simulates main Backdrop + docked Lyrics Backdrop acquiring the same analyser/beat.
        AnalyserDemand.acquire(spectrum, beat)
        AnalyserDemand.acquire(spectrum, beat)
        assertTrue(spectrum.enabled)
        assertTrue(beat.enabled)

        // Disposing the docked Lyrics Backdrop leaves the main Backdrop's demand active.
        AnalyserDemand.release(spectrum, beat)
        assertTrue(spectrum.enabled)
        assertTrue(beat.enabled)

        // Last consumer disposed disables both; an extra release stays safely disabled.
        AnalyserDemand.release(spectrum, beat)
        assertFalse(spectrum.enabled)
        assertFalse(beat.enabled)
        AnalyserDemand.release(spectrum, beat)
        assertFalse(spectrum.enabled)
        assertFalse(beat.enabled)
    }

    @Test
    fun barToggleShowsDotOnlyForBackgroundFeatureAndClearsLyricsAfterClose() = runComposeUiTest {
        var panel by mutableStateOf<SidePanelKind?>(SidePanelKind.LYRICS)
        var lyricsHighlight by mutableStateOf(false)

        setContent {
            LucenseDesktopTheme {
                Row {
                    BarRight(
                        narrow = false,
                        panel = panel,
                        lyricsHighlight = lyricsHighlight,
                        effectsHighlight = false,
                        showOutput = false,
                        outputHighlight = false,
                        ducked = false,
                        volume = 0.6f,
                        onPanel = { kind -> panel = if (panel == kind) null else kind },
                        onVolume = {},
                        onMute = {},
                        more = {}
                    )
                }
            }
        }

        waitForIdle()
        onNodeWithTag("bar-toggle-dot-lyrics", useUnmergedTree = true).assertDoesNotExist()

        // Closing Lyrics leaves neither active pill nor background dot when lyrics are not detached/fullscreen.
        onNodeWithContentDescription("Lyrics").performClick()
        waitForIdle()
        assertEquals(null, panel)
        onNodeWithTag("bar-toggle-dot-lyrics", useUnmergedTree = true).assertDoesNotExist()

        // Switching Lyrics -> Effects switches active panel cleanly.
        onNodeWithContentDescription("Lyrics").performClick()
        waitForIdle()
        assertEquals(SidePanelKind.LYRICS, panel)
        onNodeWithContentDescription("Effects").performClick()
        waitForIdle()
        assertEquals(SidePanelKind.EFFECTS, panel)
        onNodeWithTag("bar-toggle-dot-lyrics", useUnmergedTree = true).assertDoesNotExist()

        // Only when lyrics are in another window (detached/fullscreen) and panel isn't active does a dot appear.
        lyricsHighlight = true
        waitForIdle()
        onNodeWithTag("bar-toggle-dot-lyrics", useUnmergedTree = true).assertExists()

        // Activating the Lyrics panel suppresses the redundant dot.
        panel = SidePanelKind.LYRICS
        waitForIdle()
        onNodeWithTag("bar-toggle-dot-lyrics", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun dragOutUsesSingleCleanDistanceThreshold() {
        assertEquals(12.dp, DRAG_OUT_THRESHOLD)

        assertFalse(shouldBeginFileDrag(distancePx = 0f, thresholdPx = 12f))
        assertFalse(shouldBeginFileDrag(distancePx = 11.9f, thresholdPx = 12f))
        assertTrue(shouldBeginFileDrag(distancePx = 12f, thresholdPx = 12f))
        assertTrue(shouldBeginFileDrag(distancePx = 30f, thresholdPx = 12f))
    }

    @Test
    fun dragOutThresholdAllowsClicksAndTriggersOnDeliberateDrag() = runComposeUiTest {
        val tempFile = Files.createTempFile("lucense-drag-test", ".mp3").toFile().apply { deleteOnExit() }
        val begun = mutableListOf<Pair<List<File>, String?>>()
        var onClicks = 0
        var clickables = 0
        val previous = DragOut.onBegin
        DragOut.onBegin = { files, label ->
            DragOut.active = true
            begun += files to label
        }
        try {
            setContent {
                LucenseDesktopTheme {
                    Column {
                        Box(
                            Modifier
                                .size(300.dp, 80.dp)
                                .testTag("track-row")
                                .dragOutFiles(label = { "Midnight City" }) { listOf(tempFile) }
                                .onClick { onClicks++ }
                        )
                        Box(
                            Modifier
                                .size(300.dp, 80.dp)
                                .testTag("clickable-row")
                                .dragOutFiles(label = { "Nightcall" }) { listOf(tempFile) }
                                .clickable { clickables++ }
                        )
                    }
                }
            }
            val row = onNodeWithTag("track-row")
            val clickableRow = onNodeWithTag("clickable-row")

            // 1. Quick click: triggers click, never drags.
            row.performMouseInput {
                moveTo(Offset(40f, 40f))
                press()
                advanceEventTime(50L)
                release()
            }
            waitForIdle()
            assertEquals(1, onClicks)
            assertTrue(begun.isEmpty())

            // 2. Slight jitter (< 12dp): triggers click, never drags.
            row.performMouseInput {
                moveTo(Offset(40f, 40f))
                press()
                advanceEventTime(120L)
                moveTo(Offset(48f, 40f))
                release()
            }
            waitForIdle()
            assertEquals(2, onClicks)
            assertTrue(begun.isEmpty())

            // 3. Right-click hold and drag: never begins left-button file drag.
            row.performMouseInput {
                moveTo(Offset(40f, 40f))
                press(MouseButton.Secondary)
                advanceEventTime(200L)
                moveTo(Offset(100f, 40f))
                release(MouseButton.Secondary)
            }
            waitForIdle()
            assertTrue(begun.isEmpty())

            // 4. Deliberate drag (>= 12dp) on .onClick row: starts drag with track title and suppresses click.
            row.performMouseInput {
                moveTo(Offset(40f, 40f))
                press()
                advanceEventTime(60L)
                moveTo(Offset(60f, 40f))
                release()
            }
            waitForIdle()
            assertEquals(listOf(Pair(listOf(tempFile), "Midnight City" as String?)), begun)
            assertEquals(2, onClicks)

            // 5. OS swallows mouse-up after drag begins (drop outside Lucense); next click still works immediately.
            DragOut.active = false
            row.performMouseInput {
                moveTo(Offset(40f, 40f))
                press()
                advanceEventTime(40L)
                moveTo(Offset(70f, 40f))
                // Simulate compositor cancelling/swallowing MOUSE_RELEASED outside the window.
                cancel()
            }
            waitForIdle()
            assertEquals(2, begun.size)
            assertTrue(DragOut.active)

            row.performMouseInput {
                moveTo(Offset(40f, 40f))
                press()
                advanceEventTime(40L)
                release()
            }
            waitForIdle()
            assertFalse(DragOut.active)
            assertEquals(3, onClicks)

            // 6. Deliberate drag on .clickable row: starts drag with title and suppresses click.
            clickableRow.performMouseInput {
                moveTo(Offset(40f, 40f))
                press()
                advanceEventTime(40L)
                moveTo(Offset(70f, 40f))
                release()
            }
            waitForIdle()
            assertEquals(3, begun.size)
            assertEquals(Pair(listOf(tempFile), "Nightcall" as String?), begun.last())
            assertEquals(0, clickables)
        } finally {
            DragOut.onBegin = previous
            DragOut.active = false
            tempFile.delete()
        }
    }

    @Test
    fun dragBadgeFormatsTrackNamesAndRendersNonEmptyArgbImage() {
        assertEquals("Song", dragLabelFor(emptyList()))
        assertEquals("Chocolate Matter", dragLabelFor(listOf(File("/tmp/Chocolate Matter.flac"))))
        assertEquals(
            "Midnight City",
            dragLabelFor(listOf(File("/tmp/66966680_1000_41cb.mp3")), preferredLabel = "Midnight City")
        )
        assertEquals(
            "3 songs",
            dragLabelFor(
                listOf(File("/tmp/a.mp3"), File("/tmp/b.mp3"), File("/tmp/c.mp3")),
                preferredLabel = "Ignored Single Title"
            )
        )
        val longName = dragLabelFor(listOf(File("/tmp/This Is An Extraordinarily Long Track Title For Testing.mp3")))
        assertTrue(longName.endsWith("\u2026"))
        assertTrue(longName.length <= 35)

        val allowed = renderDragBadge("Chocolate Matter", dropAllowed = true)
        val blocked = renderDragBadge("Chocolate Matter", dropAllowed = false)
        assertTrue(allowed.width >= 112)
        // Fixed dimensions prevent mid-drag popup window resizing and XWayland flicker.
        assertEquals(allowed.width, blocked.width)
        assertEquals(34, allowed.height)
        assertEquals(34, blocked.height)
        assertEquals(BufferedImage.TYPE_INT_ARGB, allowed.type)
        assertEquals(BufferedImage.TYPE_INT_ARGB, blocked.type)
        // Outer corner pixel must be fully transparent so rounded corners never show a box.
        assertEquals(0, (allowed.getRGB(0, 0) ushr 24) and 0xFF)
        assertEquals(0, (blocked.getRGB(0, 0) ushr 24) and 0xFF)
        // Centre pixel has opaque rendered fill/text rather than an empty image.
        val centerAlpha = (allowed.getRGB(allowed.width / 2, allowed.height / 2) ushr 24) and 0xFF
        assertTrue(centerAlpha > 0)
    }

    @Test
    fun dragOverlayPositionFlipsAtMonitorEdgesAndClampsInsideBounds() {
        val screen = Rectangle(0, 0, 1920, 1080)
        assertEquals(Point(218, 318), clampDragOverlayPosition(200, 300, 180, 34, screen))
        assertEquals(Point(1706, 1012), clampDragOverlayPosition(1900, 1060, 180, 34, screen))
        assertEquals(Point(0, 0), clampDragOverlayPosition(-30, -30, 180, 34, Rectangle(0, 0, 100, 100)))

        val secondMonitor = Rectangle(1920, 0, 1920, 1080)
        assertEquals(Point(3418, 518), clampDragOverlayPosition(3400, 500, 180, 34, secondMonitor))
        assertEquals(Point(3636, 1022), clampDragOverlayPosition(3830, 1070, 180, 34, secondMonitor))
    }

    @Test
    fun parseUriListFilesHandlesGnomeCopiedFilesAndComments() {
        val raw = """
            copy
            # Nautilus comment
            file:///home/user/Music/My%20Song.flac
            file:///home/user/Music/Track%202.mp3
            https://example.com/ignored
        """.trimIndent()
        val parsed = parseUriListFiles(raw)
        assertEquals(
            listOf(File("/home/user/Music/My Song.flac"), File("/home/user/Music/Track 2.mp3")),
            parsed
        )
    }

    @Test
    fun nativeLinuxDialogsMatchDesktopEnvironmentAndBuildCaseInsensitiveFilters() {
        assertEquals(listOf("zenity", "kdialog"), NativeFileDialogs.preferredLinuxTools("GNOME"))
        assertEquals(listOf("zenity", "kdialog"), NativeFileDialogs.preferredLinuxTools(null))
        assertEquals(listOf("kdialog", "zenity"), NativeFileDialogs.preferredLinuxTools("KDE"))
        assertEquals(listOf("kdialog", "zenity"), NativeFileDialogs.preferredLinuxTools("plasma"))

        assertEquals(
            "Pictures | *.jpg *.JPG *.png *.PNG",
            NativeFileDialogs.zenityFilterFor("Pictures", listOf("jpg", ".png"))
        )
        assertEquals(
            "*.jpg *.JPG *.png *.PNG|Pictures",
            NativeFileDialogs.kdialogFilterFor("Pictures", listOf("jpg", "png"))
        )
    }
}
