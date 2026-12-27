package com.m3u.tv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TvCatalogTest {
    private var nextId = 1

    private fun movie(title: String, category: String = "Filmes") = tvItem(
        id = nextId++,
        title = title,
        category = category,
        cover = null,
        relationId = null,
        playlistUrl = "list",
        kind = TvKind.MOVIE,
    )

    @Test
    fun `copies of a film become one title with the dubbed 4K version first`() {
        val titles = groupTitles(
            listOf(
                movie("Maré Alta (2024) [CAM]"),
                movie("Maré Alta (2024) [L] 4K"),
                movie("Mare Alta 4K (2024)"),
                movie("Maré Alta - 2024"),
            )
        )
        assertEquals(1, titles.size)
        assertEquals("Mare Alta 4K (2024)", titles.single().best.rawTitle)
        assertTrue(titles.single().versions.last().cinemaRecording)
        assertEquals("2024", titles.single().year)
    }

    @Test
    fun `the folder tells quality when the name does not`() {
        assertEquals(TvQuality.UHD, movie("Linha 9", "Filmes | 4K").quality)
        assertTrue(movie("Linha 9", "Filmes Legendados").subtitled)
    }

    @Test
    fun `numbers and quality words that are the title survive`() {
        assertEquals("1917", movie("1917 (2019)").name)
        assertEquals("Blade Runner 2049", movie("Blade Runner 2049").name)
        val cam = movie("Cam")
        assertEquals("Cam", cam.name)
        assertFalse(cam.cinemaRecording)
    }

    @Test
    fun `remakes with different years stay apart`() {
        assertEquals(2, groupTitles(listOf(movie("Duna (1984)"), movie("Duna (2021)"))).size)
    }

    @Test
    fun `Goias stations are recognised and other states are not`() {
        assertTrue(isGoiasStation("GLOBO ANHANGUERA GOIÂNIA FHD"))
        assertTrue(isGoiasStation("SBT TV Serra Dourada"))
        assertTrue(isGoiasStation("Record TV GO HD"))
        assertFalse(isGoiasStation("Globo SP"))
        assertFalse(isGoiasStation("TV Anhanguera Palmas TO"))
    }
}
