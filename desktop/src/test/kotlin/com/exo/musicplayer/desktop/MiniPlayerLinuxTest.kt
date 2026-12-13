package com.exo.musicplayer.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import com.exo.musicplayer.desktop.audio.PlaybackStatus
import com.exo.musicplayer.desktop.library.DesktopTrack
import com.exo.musicplayer.desktop.ui.LucenseDesktopTheme
import com.exo.musicplayer.desktop.ui.MiniPlayerCard
import com.exo.musicplayer.desktop.ui.resolveMiniPlayerPosition
import java.awt.Rectangle
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class MiniPlayerLinuxTest {

    @Test
    fun `resolveMiniPlayerPosition places above taskbar when unset or offscreen`() {
        val screen = Rectangle(0, 0, 1920, 1080)
        val working = Rectangle(0, 0, 1920, 1032) // 48px KDE Plasma bottom panel

        val defaultPos = resolveMiniPlayerPosition("", 392, 128, listOf(screen), working)
        assertEquals(WindowPosition((1920 - 392 - 16).dp, (1032 - 128 - 16).dp), defaultPos)

        // Disconnected second monitor coordinates fall back cleanly inside working area.
        val offscreen = resolveMiniPlayerPosition("3000,200", 392, 128, listOf(screen), working)
        assertEquals(defaultPos, offscreen)

        // Valid saved coordinates on screen are preserved (and clamped if partially past edge).
        val valid = resolveMiniPlayerPosition("120,240", 392, 128, listOf(screen), working)
        assertEquals(WindowPosition(120.dp, 240.dp), valid)

        val partiallyPastEdge = resolveMiniPlayerPosition("1800,1000", 392, 128, listOf(screen), working)
        assertEquals(WindowPosition((1920 - 392).dp, (1080 - 128).dp), partiallyPastEdge)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `MiniPlayerCard exposes expand and close buttons without hover and supports opaque mode`() = runComposeUiTest {
        var expanded = 0
        var closed = 0
        val track = DesktopTrack(File("/tmp/song.mp3"), "Midnight", "Artist", "Album", 180_000L, 1, 2024, 1_000L)
        setContent {
            LucenseDesktopTheme {
                Box(Modifier.size(392.dp, 128.dp)) {
                    MiniPlayerCard(
                        status = PlaybackStatus(track, playing = false, positionMs = 15_000L, durationMs = 180_000L),
                        onSeek = {},
                        onPrevious = {},
                        onPlayPause = {},
                        onNext = {},
                        onExpand = { expanded++ },
                        onClose = { closed++ },
                        transparentWindow = false
                    )
                }
            }
        }
        onNodeWithText("Midnight").assertExists()
        onNodeWithContentDescription("Open Lucense").performClick()
        onNodeWithContentDescription("Close the mini player").performClick()
        onNodeWithTag("mini:play").assertExists()
        waitForIdle()
        assertEquals(1, expanded)
        assertEquals(1, closed)
    }
}
