package com.m3u.tv

import com.m3u.data.repository.discover.SeasonMatch
import com.m3u.data.repository.discover.SeasonMatch.Place
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TvSeasonMatchTest {
    private fun list(vararg sizes: Int) =
        sizes.withIndex().associate { (index, size) -> index + 1 to (1..size).toSet() }

    private val two = mapOf(0 to 3, 1 to 10, 2 to 90)

    @Test
    fun `five seasons find their episodes in two`() {
        val five = list(10, 22, 24, 24, 20)
        assertEquals(Place(2, 0), SeasonMatch.places(five, two, 2)?.get(1))
        assertEquals(Place(2, 22), SeasonMatch.places(five, two, 3)?.get(1))
        assertEquals(Place(2, 46), SeasonMatch.places(five, two, 4)?.get(1))
        assertEquals(Place(2, 89), SeasonMatch.places(five, two, 5)?.get(20))
    }

    @Test
    fun `one long season finds its episodes in many`() {
        val places = SeasonMatch.places(list(30), mapOf(1 to 10, 2 to 20), 1)
        assertEquals(Place(1, 9), places?.get(10))
        assertEquals(Place(2, 0), places?.get(11))
    }

    @Test
    fun `seasons that agree are left as they are`() {
        assertNull(SeasonMatch.places(list(10, 12), mapOf(1 to 10, 2 to 24), 2))
    }

    @Test
    fun `gaps and extra episodes never borrow a wrong name`() {
        val gap = list(10, 22, 24) + (2 to (1..22).toSet() - 7)
        assertNull(SeasonMatch.places(gap, two, 3))
        assertNull(SeasonMatch.places(list(10, 22, 24) - 1, two, 3))
        assertNull(SeasonMatch.places(list(60, 60), two, 2))
    }
}
