package com.exo.musicplayer.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.desktop.data.DesktopSettings
import com.exo.musicplayer.desktop.data.StoredPlaylist
import com.exo.musicplayer.desktop.data.shouldPromptForName
import com.exo.musicplayer.desktop.library.DesktopTrack
import com.exo.musicplayer.desktop.ui.Destination
import com.exo.musicplayer.desktop.ui.LucenseDesktopTheme
import com.exo.musicplayer.desktop.ui.NamePromptDialog
import com.exo.musicplayer.desktop.ui.RailColumn
import com.exo.musicplayer.desktop.ui.RailFit
import com.exo.musicplayer.desktop.ui.STATS_HUB_TABS
import com.exo.musicplayer.desktop.ui.WindowTitleBar
import com.exo.musicplayer.desktop.ui.buildSpeedDialTracks
import com.exo.musicplayer.desktop.ui.seamlessQueue
import com.exo.musicplayer.desktop.ui.shouldKeepOpenPlaylist
import com.exo.musicplayer.desktop.ui.timeOfDayGreeting
import java.io.File
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class KernlUiTest {

    private fun track(name: String) = DesktopTrack(
        file = File("/tmp/kernl-test/$name.mp3"),
        title = name,
        artist = "Artist",
        album = "Album",
        durationMs = 180_000L,
        trackNumber = 1,
        year = 2026,
        sizeBytes = 1024L
    )

    @Test
    fun greetingMatchesTimeOfDayAndUserName() {
        assertEquals("Up late", timeOfDayGreeting(2, ""))
        assertEquals("Up late, Ethan", timeOfDayGreeting(2, "  Ethan  "))
        assertEquals("Good morning", timeOfDayGreeting(9, "   "))
        assertEquals("Good morning, Sara", timeOfDayGreeting(9, "Sara"))
        assertEquals("Good afternoon, Sara", timeOfDayGreeting(15, "Sara"))
        assertEquals("Good evening, Sara", timeOfDayGreeting(21, "Sara"))
    }

    @Test
    fun namePromptShowsOnceUntilSavedOrSkipped() {
        assertTrue(shouldPromptForName(savedName = "", alreadyPrompted = false))
        assertFalse(shouldPromptForName(savedName = "Ethan", alreadyPrompted = false))
        assertFalse(shouldPromptForName(savedName = "", alreadyPrompted = true))

        val nodeName = "lucense-kernl-test-${System.nanoTime()}"
        val prefs = Preferences.userRoot().node(nodeName)
        try {
            val settings = DesktopSettings(prefs)
            assertEquals("", settings.userDisplayName)
            assertFalse(settings.namePrompted)
            assertTrue(shouldPromptForName(settings.userDisplayName, settings.namePrompted))

            settings.userDisplayName = "  Ethan  "
            settings.namePrompted = true
            assertEquals("Ethan", settings.userDisplayName)
            assertTrue(settings.namePrompted)
            assertFalse(shouldPromptForName(settings.userDisplayName, settings.namePrompted))
        } finally {
            runCatching { prefs.removeNode() }
        }
    }

    @Test
    fun namePromptDialogSavesAndSkips() = runComposeUiTest {
        var saved: String? = null
        var skipped = 0
        var show by mutableStateOf(true)
        setContent {
            LucenseDesktopTheme {
                if (show) {
                    NamePromptDialog(
                        initialName = "",
                        onSave = {
                            saved = it
                            show = false
                        },
                        onSkip = {
                            skipped++
                            show = false
                        }
                    )
                }
            }
        }

        onNodeWithText("Welcome to Lucense").assertExists()
        onNodeWithText("Your name").assertExists()
        onNode(hasSetTextAction()).performTextInput("  Lucent  ")
        onNodeWithText("Continue").performClick()
        waitForIdle()
        assertEquals("Lucent", saved)
        assertEquals(0, skipped)

        show = true
        waitForIdle()
        onNodeWithText("Skip for now").performClick()
        waitForIdle()
        assertEquals(1, skipped)
    }

    @Test
    fun speedDialDeduplicatesAndPrioritizesHistoryThenMostPlayed() {
        val a = track("a")
        val b = track("b")
        val c = track("c")
        val d = track("d")
        val e = track("e")
        val f = track("f")
        val g = track("g")

        val picked = buildSpeedDialTracks(
            history = listOf(b, a),
            mostPlayed = listOf(a, c, d),
            favourites = listOf(d, e),
            recent = listOf(e, f, g),
            limit = 6
        )
        assertEquals(listOf(b, a, c, d, e, f), picked)
    }

    @Test
    fun speedDialSeamlessQueueAppendsRemainingLibraryWithoutDuplicates() {
        val a = track("a")
        val b = track("b")
        val c = track("c")
        val d = track("d")
        val e = track("e")

        val queue = seamlessQueue(
            subset = listOf(c, a, c),
            library = listOf(a, b, c, d, e)
        )
        assertEquals(listOf(c, a, b, d, e), queue)
    }

    @Test
    fun sidebarDisplaysRequestedFieldsAndSettingsAtBottom() = runComposeUiTest {
        val selectedPages = mutableListOf<Destination>()
        var openedLiked = 0
        var openedPlaylist: StoredPlaylist? = null
        var openedSettings = 0
        val samplePlaylist = StoredPlaylist(1L, "Night Drive", 14)

        setContent {
            LucenseDesktopTheme {
                Box(Modifier.size(220.dp, 640.dp)) {
                    RailColumn(
                        compact = false,
                        fit = RailFit.ROOMY,
                        current = Destination.HOME,
                        settingsOpen = false,
                        moreOpen = true,
                        onMoreOpen = {},
                        downloads = emptyList(),
                        shineDownloads = false,
                        onSearch = {},
                        onSelect = { selectedPages += it },
                        onSettings = { openedSettings++ },
                        userName = "Ethan",
                        likedCount = 8,
                        playlists = listOf(samplePlaylist),
                        onOpenLiked = { openedLiked++ },
                        onOpenPlaylist = { openedPlaylist = it }
                    )
                }
            }
        }

        waitForIdle()
        val homeTop = onNodeWithText("Home").getBoundsInRoot().top
        val settingsTop = onNodeWithContentDescription("Settings").getBoundsInRoot().top
        assertTrue(settingsTop > homeTop)

        onNodeWithText("Downloads").performClick()
        onNodeWithText("Identify").performClick()
        onNodeWithText("Library").performClick()
        onNodeWithText("Home").performClick()
        onNodeWithText("Your playlists").assertExists()
        onNodeWithText("Liked songs").performClick()
        onNodeWithText("Night Drive").performClick()
        onNodeWithText("Ethan").assertExists()
        onNodeWithText("Ethan").performClick()
        assertEquals(0, openedSettings)
        onNodeWithContentDescription("Settings").performClick()

        assertEquals(
            listOf(Destination.DOWNLOAD, Destination.IDENTIFY, Destination.LIBRARY, Destination.HOME),
            selectedPages
        )
        assertEquals(1, openedLiked)
        assertEquals(samplePlaylist, openedPlaylist)
        assertEquals(1, openedSettings)
    }

    @Test
    fun titleBarBackForwardAndSearchCallbacksWork() = runComposeUiTest {
        var back = 0
        var forward = 0
        var search = 0
        var canBack by mutableStateOf(false)
        var canFwd by mutableStateOf(true)

        setContent {
            LucenseDesktopTheme {
                WindowTitleBar(
                    modifier = Modifier.fillMaxWidth(),
                    canGoBack = canBack,
                    canGoForward = canFwd,
                    onBack = { back++ },
                    onForward = { forward++ },
                    onSearch = { search++ }
                )
            }
        }

        onNodeWithContentDescription("Back").assertIsNotEnabled()
        onNodeWithContentDescription("Forward").assertIsEnabled()

        onNodeWithContentDescription("Forward").performClick()
        onNodeWithText("Search songs, artists or a link").performClick()
        assertEquals(0, back)
        assertEquals(1, forward)
        assertEquals(1, search)

        canBack = true
        waitForIdle()
        onNodeWithContentDescription("Back").assertIsEnabled()
        onNodeWithContentDescription("Back").performClick()
        assertEquals(1, back)
    }

    @Test
    fun statsHubIncludesMoodsAndPlaylistStaysOpenOnlyForPlayingTrack() {
        assertEquals(listOf(Destination.STATS, Destination.MOODS), STATS_HUB_TABS)
        val a = track("Alpha")
        val b = track("Beta")
        val pl = StoredPlaylist(1L, "Mix", 1)
        assertFalse(shouldKeepOpenPlaylist(null, listOf(a), a))
        assertTrue(shouldKeepOpenPlaylist(pl, listOf(a), a))
        assertFalse(shouldKeepOpenPlaylist(pl, listOf(a), b))
    }
}
