package com.exo.musicplayer.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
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
import com.exo.musicplayer.desktop.ui.DRAG_OUT_HOLD_MS
import com.exo.musicplayer.desktop.ui.DRAG_OUT_INSTANT_DISTANCE
import com.exo.musicplayer.desktop.ui.DRAG_OUT_MIN_DISTANCE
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
    fun dragOutRequiresHoldTimeAndDistance() {
        assertEquals(90L, DRAG_OUT_HOLD_MS)
        assertEquals(10.dp, DRAG_OUT_MIN_DISTANCE)
        assertEquals(22.dp, DRAG_OUT_INSTANT_DISTANCE)

        assertFalse(shouldBeginFileDrag(elapsedMs = DRAG_OUT_HOLD_MS - 1L, distancePx = 15f, minDistancePx = 10f, instantDistancePx = 22f))
        assertFalse(shouldBeginFileDrag(elapsedMs = DRAG_OUT_HOLD_MS + 200L, distancePx = 9.9f, minDistancePx = 10f, instantDistancePx = 22f))
        assertTrue(shouldBeginFileDrag(elapsedMs = DRAG_OUT_HOLD_MS, distancePx = 10f, minDistancePx = 10f, instantDistancePx = 22f))
        assertTrue(shouldBeginFileDrag(elapsedMs = 10L, distancePx = 22f, minDistancePx = 10f, instantDistancePx = 22f))
    }

    @Test
    fun dragOutThresholdAllowsClicksAndTriggersOnDeliberateDrag() = runComposeUiTest {
        val tempFile = Files.createTempFile("lucense-drag-test", ".mp3").toFile().apply { deleteOnExit() }
        val begun = mutableListOf<List<File>>()
        var clicks = 0
        val previous = DragOut.onBegin
        DragOut.onBegin = { files -> begun += files }
        try {
            setContent {
                LucenseDesktopTheme {
                    Box(
                        Modifier
                            .size(300.dp, 80.dp)
                            .testTag("track-row")
                            .dragOutFiles { listOf(tempFile) }
                            .onClick { clicks++ }
                    )
                }
            }
            val row = onNodeWithTag("track-row")

            // 1. Quick click: triggers click, never drags.
            row.performMouseInput {
                moveTo(Offset(40f, 40f))
                press()
                advanceEventTime(50L)
                release()
            }
            waitForIdle()
            assertEquals(1, clicks)
            assertTrue(begun.isEmpty())

            // 2. Slight sloppy click (14px drift in 40ms, below both 90ms hold and 22dp instant pull): clicks.
            row.performMouseInput {
                moveTo(Offset(40f, 40f))
                press()
                advanceEventTime(40L)
                moveTo(Offset(54f, 40f))
                release()
            }
            waitForIdle()
            assertEquals(2, clicks)
            assertTrue(begun.isEmpty())

            // 3. Long press with tiny 4px jitter (below 10dp threshold): triggers click, never drags.
            row.performMouseInput {
                moveTo(Offset(40f, 40f))
                press()
                advanceEventTime(200L)
                moveTo(Offset(44f, 40f))
                release()
            }
            waitForIdle()
            assertEquals(3, clicks)
            assertTrue(begun.isEmpty())

            // 4. Right-click hold and drag: never begins left-button file drag.
            row.performMouseInput {
                moveTo(Offset(40f, 40f))
                press(MouseButton.Secondary)
                advanceEventTime(200L)
                moveTo(Offset(100f, 40f))
                release(MouseButton.Secondary)
            }
            waitForIdle()
            assertTrue(begun.isEmpty())

            // 5. Deliberate hold (120ms >= 90ms) and move (16px >= 10dp): starts drag and suppresses click.
            row.performMouseInput {
                moveTo(Offset(40f, 40f))
                press()
                advanceEventTime(120L)
                moveTo(Offset(56f, 40f))
                release()
            }
            waitForIdle()
            assertEquals(listOf(listOf(tempFile)), begun)
            assertEquals(3, clicks)

            // 6. Fast deliberate pull (40px >= 22dp in 25ms): starts drag immediately without waiting.
            row.performMouseInput {
                moveTo(Offset(40f, 40f))
                press()
                advanceEventTime(25L)
                moveTo(Offset(80f, 40f))
                release()
            }
            waitForIdle()
            assertEquals(2, begun.size)
            assertEquals(3, clicks)
        } finally {
            DragOut.onBegin = previous
            tempFile.delete()
        }
    }

    @Test
    fun dragBadgeFormatsTrackNamesAndRendersNonEmptyArgbImage() {
        assertEquals("Song", dragLabelFor(emptyList()))
        assertEquals("Chocolate Matter", dragLabelFor(listOf(File("/tmp/Chocolate Matter.flac"))))
        assertEquals("3 songs", dragLabelFor(listOf(File("/tmp/a.mp3"), File("/tmp/b.mp3"), File("/tmp/c.mp3"))))
        val longName = dragLabelFor(listOf(File("/tmp/This Is An Extraordinarily Long Track Title For Testing.mp3")))
        assertTrue(longName.endsWith("\u2026"))
        assertTrue(longName.length <= 35)

        val allowed = renderDragBadge("Chocolate Matter", dropAllowed = true)
        val blocked = renderDragBadge("Chocolate Matter", dropAllowed = false)
        assertTrue(allowed.width >= 112)
        assertTrue(allowed.width > blocked.width)
        assertEquals(34, allowed.height)
        assertEquals(34, blocked.height)
        assertEquals(BufferedImage.TYPE_INT_ARGB, allowed.type)
        assertEquals(BufferedImage.TYPE_INT_ARGB, blocked.type)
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
