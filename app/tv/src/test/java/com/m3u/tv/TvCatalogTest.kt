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
    fun `adult folders are recognised and ordinary ones are not`() {
        assertTrue(movie("Qualquer", "Adultos").adult)
        assertTrue(movie("Qualquer", "Filmes +18").adult)
        assertFalse(movie("Top 18", "Filmes | Ação").adult)
    }

    @Test
    fun `a large catalogue is organised quickly`() {
        val items = List(60_000) { index ->
            movie("Filme número $index (20${10 + index % 15}) ${if (index % 3 == 0) "4K" else "[L]"}")
        }
        val started = System.nanoTime()
        val titles = groupTitles(items)
        val millis = (System.nanoTime() - started) / 1_000_000
        assertEquals(60_000, titles.size)
        assertTrue(millis < 5_000, "took $millis ms")
    }

    @Test
    fun `Goias stations are recognised and other states are not`() {
        assertTrue(isGoiasStation("GLOBO ANHANGUERA GOIÂNIA FHD"))
        assertTrue(isGoiasStation("SBT TV Serra Dourada"))
        assertTrue(isGoiasStation("Record TV GO HD"))
        assertFalse(isGoiasStation("Globo SP"))
        assertFalse(isGoiasStation("TV Anhanguera Palmas TO"))
    }

    @Test
    fun `an episode keeps only its own name`() {
        assertEquals("Piloto", episodeName("O Mentalista S01E01 - Piloto", "O Mentalista"))
        assertEquals("", episodeName("O Mentalista S01 E01", "O Mentalista"))
        assertEquals("", episodeName("O Mentalista - S01E01 [Dublado]", "O Mentalista"))
        assertEquals("", episodeName("Episódio 1", "O Mentalista"))
        assertEquals("", episodeName("", "O Mentalista"))
        assertEquals("Cabelo Ruivo", episodeName("Cabelo Ruivo", "O Mentalista"))
        assertEquals("Fita Vermelha", episodeName("1x02 Fita Vermelha", "O Mentalista"))
    }

    @Test
    fun `holding the arrow moves faster than pressing it once`() {
        assertEquals(10_000L, scrubStep(0))
        assertTrue(scrubStep(4) < scrubStep(40) && scrubStep(40) < scrubStep(80))
    }

    @Test
    fun `a channel opens in 4K and falls back to HD only without it`() {
        fun channel(title: String, category: String = "Canais") = tvItem(
            id = nextId++, title = title, category = category, cover = null, relationId = null,
            playlistUrl = "list", kind = TvKind.LIVE,
        )
        val titles = liveTitles(
            listOf(
                channel("GLOBO ANHANGUERA GOIANIA HD"),
                channel("GLOBO ANHANGUERA GOIÂNIA 4K"),
                channel("GLOBO ANHANGUERA GOIANIA FHD"),
                channel("GLOBO TV ANHANGUERA ANAPOLIS SD"),
                channel("GLOBO TV ANHANGUERA ANAPOLIS HD"),
                channel("SPORTV 2 HD"),
                channel("SPORTV HD"),
            )
        )
        assertEquals(
            listOf(
                "GLOBO ANHANGUERA GOIÂNIA 4K",
                "GLOBO TV ANHANGUERA ANAPOLIS HD",
                "SPORTV 2 HD",
                "SPORTV HD",
            ),
            titles.map { it.name },
        )
        assertEquals(3, titles.first().versions.size)
    }

    @Test
    fun `the HD edition opens a channel in 1080p at most`() {
        fun channel(title: String) = tvItem(
            id = nextId++, title = title, category = "Canais", cover = null, relationId = null,
            playlistUrl = "list", kind = TvKind.LIVE,
        )
        val (both, only, plain) = liveTitles(
            listOf(channel("SBT 4K"), channel("SBT HD"), channel("SBT FHD"), channel("CINE 4K"), channel("BAND HD"))
        )
        val lighter = both.withinHd()!!
        assertEquals("SBT FHD", lighter.name)
        assertEquals(both.key, lighter.key)
        assertEquals(listOf("SBT FHD", "SBT HD", "SBT 4K"), lighter.versions.map { it.name })
        assertEquals(null, only.withinHd())
        assertEquals(plain, plain.withinHd())
        val film = groupTitles(listOf(movie("Duna 4K"), movie("Duna"))).single()
        assertEquals(film, film.withinHd())
    }

    @Test
    fun `the highlight takes turns between kinds and never repeats a film`() {
        fun slide(kind: TvSlideKind, name: String) = TvSlide(kind, name)
        val mixed = mixSlides(
            listOf(slide(TvSlideKind.ARRIVED, "Alfa"), slide(TvSlideKind.ARRIVED, "Beta")),
            listOf(slide(TvSlideKind.CINEMA, "Gama"), slide(TvSlideKind.CINEMA, "ALFA")),
            listOf(slide(TvSlideKind.SOON, "Delta")),
        )
        assertEquals(listOf("Alfa", "Gama", "Delta", "Beta"), mixed.map { it.name })
        assertEquals(emptyList(), mixSlides())
    }

    @Test
    fun `stopping points read well and the credits count as the end`() {
        assertEquals("14 min", shortTime(14 * 60_000L + 30_000))
        assertEquals("1h05", shortTime(65 * 60_000L))
        assertFalse(isFinished(80, 100))
        assertTrue(isFinished(96, 100))
        assertFalse(isFinished(10, 0))
    }
}
