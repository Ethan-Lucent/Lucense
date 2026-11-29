package com.exo.musicplayer.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.desktop.data.DesktopSettings
import com.exo.musicplayer.desktop.system.Platform
import com.exo.musicplayer.desktop.ui.AccentButton
import com.exo.musicplayer.desktop.ui.GhostButton
import com.exo.musicplayer.desktop.ui.HitSlopBox
import com.exo.musicplayer.desktop.ui.LucenseDesktopTheme
import com.exo.musicplayer.desktop.ui.SettingsTab
import com.exo.musicplayer.desktop.ui.findSettings
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class HitSlopAndPauseGuardTest {

    @Test
    fun ignoreExternalPausePersistsInSettings() {
        val node = Preferences.userRoot().node("com/exo/musicplayer/test-${System.nanoTime()}")
        try {
            val settings = DesktopSettings(node)
            assertFalse(settings.ignoreExternalPause)
            settings.ignoreExternalPause = true
            assertTrue(settings.ignoreExternalPause)
            assertTrue(DesktopSettings(node).ignoreExternalPause)
        } finally {
            runCatching { node.removeNode() }
        }
    }

    @Test
    fun settingsSearchFindsIgnoreNotificationPauseOnLinux() {
        if (!Platform.isLinux) return
        val hits = findSettings("notification")
        val match = hits.firstOrNull { it.label == "Ignore pause from notifications and other apps" }
        assertTrue(match != null, "Expected notification pause setting in $hits")
        assertEquals(SettingsTab.PLAYBACK, match.tab)
        assertFalse(match.advanced)
    }

    @Test
    fun hitSlopHoversAndClicksOutsideVisualEdgeWithoutClippingNeighbour() = runDesktopComposeUiTest(400, 120) {
        var clicksA = 0
        var clicksB = 0
        var hoveredA = false
        var hoveredB = false
        setContent {
            LucenseDesktopTheme {
                Box(Modifier.padding(24.dp).testTag("stage")) {
                    Row {
                        val intA = remember { MutableInteractionSource() }
                        val hA by intA.collectIsHoveredAsState()
                        hoveredA = hA
                        HitSlopBox(
                            interactionSource = intA,
                            slopX = 3.dp,
                            slopY = 3.dp,
                            onClick = { clicksA++ }
                        ) {
                            Box(Modifier.size(40.dp, 30.dp).background(Color.Blue).testTag("visA"))
                        }
                        Spacer(Modifier.width(8.dp))
                        val intB = remember { MutableInteractionSource() }
                        val hB by intB.collectIsHoveredAsState()
                        hoveredB = hB
                        HitSlopBox(
                            interactionSource = intB,
                            slopX = 3.dp,
                            slopY = 3.dp,
                            onClick = { clicksB++ }
                        ) {
                            Box(Modifier.size(40.dp, 30.dp).background(Color.Green).testTag("visB"))
                        }
                    }
                }
            }
        }
        waitForIdle()
        val visA = onNodeWithTag("visA", useUnmergedTree = true).getBoundsInRoot()
        val visB = onNodeWithTag("visB", useUnmergedTree = true).getBoundsInRoot()

        // Visual footprints remain unchanged with exact 8dp gap between them.
        assertEquals(40f, (visA.right - visA.left).value, 0.5f)
        assertEquals(8f, (visB.left - visA.right).value, 0.5f)

        // Hovering and clicking 2dp outside the right visual edge of A hits A and NOT B.
        val outsideARight = Offset(
            x = (visA.right + 2.dp).value - 24f,
            y = ((visA.top + visA.bottom) / 2f).value - 24f
        )
        onNodeWithTag("stage").performMouseInput {
            moveTo(outsideARight)
        }
        waitForIdle()
        assertTrue(hoveredA, "expected 2dp outside A's visual edge to highlight A")
        assertFalse(hoveredB, "expected B not to highlight while cursor is near A")

        onNodeWithTag("stage").performMouseInput {
            click(outsideARight)
        }
        waitForIdle()
        assertEquals(1, clicksA, "expected 2dp outside A's visual edge to click A")
        assertEquals(0, clicksB)

        // Hovering and clicking 2dp outside the left visual edge of B hits ONLY B.
        val outsideBLeft = Offset(
            x = (visB.left - 2.dp).value - 24f,
            y = ((visB.top + visB.bottom) / 2f).value - 24f
        )
        onNodeWithTag("stage").performMouseInput {
            moveTo(outsideBLeft)
        }
        waitForIdle()
        assertFalse(hoveredA, "expected A not to stay highlighted when cursor moves near B")
        assertTrue(hoveredB, "expected 2dp outside B's visual edge to highlight B")

        onNodeWithTag("stage").performMouseInput {
            click(outsideBLeft)
        }
        waitForIdle()
        assertEquals(1, clicksA)
        assertEquals(1, clicksB, "expected 2dp outside B's visual edge to click B without clipping A")
    }

    @Test
    fun adjacentButtonsKeepNonOverlappingExpandedHitboxes() = runDesktopComposeUiTest(400, 120) {
        var first = 0
        var second = 0
        setContent {
            LucenseDesktopTheme {
                Box(Modifier.padding(24.dp)) {
                    Row {
                        AccentButton("First") { first++ }
                        Spacer(Modifier.width(8.dp))
                        GhostButton("Second") { second++ }
                    }
                }
            }
        }
        waitForIdle()
        val firstHit = onNodeWithText("First").getBoundsInRoot()
        val secondHit = onNodeWithText("Second").getBoundsInRoot()
        // Each button expands by 3dp into the 8dp gap -> 2dp clean margin remains, zero overlap.
        assertTrue(
            secondHit.left >= firstHit.right + 1.5.dp,
            "expanded hitboxes overlapped: firstRight=${firstHit.right}, secondLeft=${secondHit.left}"
        )
    }
}
