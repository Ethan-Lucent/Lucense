package com.exo.musicplayer.data.search

import com.exo.musicplayer.data.NameSearch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CommandPaletteCoreTest {

    private class FakeItem(
        override val section: PaletteSection,
        override val title: String,
        subtitle: String = "",
        words: String = ""
    ) : PaletteRankable {
        override val foldedTitle: String = NameSearch.fold(title)
        override val foldedAll: String = foldedTitle + " " + NameSearch.fold("$subtitle $words")
    }

    @Test
    fun rankingPrefersExactThenPrefixThenWordBoundaryAndRespectsSectionOrder() {
        val items = listOf(
            FakeItem(PaletteSection.SONGS, "Midnight City"),
            FakeItem(PaletteSection.ALBUMS, "Midnight"),
            FakeItem(PaletteSection.ACTIONS, "Shuffle on", words = "random"),
            FakeItem(PaletteSection.PAGES, "Settings")
        )
        val ranked = PaletteRanker.rank("midnight", items)
        assertEquals(listOf("Midnight", "Midnight City"), ranked.map { it.title })

        val starters = PaletteRanker.rank("", items)
        assertEquals(listOf("Shuffle on", "Settings"), starters.map { it.title })
    }

    @Test
    fun linkClassifierRecognizesListsVideosInListsAndSingleLinks() {
        assertNull(PaletteLinkClassifier.urlOf("daft punk"))
        assertEquals(
            listOf(LinkAction.MAKE_PLAYLIST, LinkAction.DOWNLOAD, LinkAction.IDENTIFY),
            PaletteLinkClassifier.actionsFor("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M")
        )
        assertEquals(
            listOf(LinkAction.DOWNLOAD, LinkAction.DOWNLOAD_PLAYLIST, LinkAction.MAKE_PLAYLIST, LinkAction.IDENTIFY),
            PaletteLinkClassifier.actionsFor("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL12345&index=2")
        )
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            PaletteLinkClassifier.singleVideo("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL12345&index=2")
        )
        assertEquals(
            "https://www.youtube.com/playlist?list=PL12345",
            PaletteLinkClassifier.wholeList("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL12345&index=2")
        )
    }
}
