package com.m3u.tv

import com.m3u.data.repository.discover.ContentEpisode
import com.m3u.data.repository.discover.OriginalOrder
import kotlin.test.Test
import kotlin.test.assertEquals

class TvOriginalOrderTest {
    private val show = 42878

    private fun list(vararg sizes: Int) = sizes.withIndex().flatMap { (index, size) ->
        (1..size).map { ContentEpisode("${index + 1}x$it", index + 1, it, "", "mp4", null, null) }
    }

    private fun List<ContentEpisode>.at(number: Int) = first { it.season == 2 && it.number == number }

    @Test
    fun `five seasons become the two original ones without losing an episode`() {
        listOf(list(10, 22, 24, 24, 20), list(10, 22, 22, 24, 22)).forEach { sold ->
            val original = OriginalOrder.arrange(show, sold)
            assertEquals((1..10).toList(), original.filter { it.season == 1 }.map { it.number })
            assertEquals((1..90).toList(), original.filter { it.season == 2 }.map { it.number })
            assertEquals(sold.map { it.id }.toSet(), original.map { it.id }.toSet())
        }
    }

    @Test
    fun `each video keeps its own name`() {
        val original = OriginalOrder.arrange(show, list(10, 22, 24, 24, 20))
        assertEquals("3x2", original.at(21).id)
        assertEquals("Charlie e a nova terapeuta", original.at(21).title)
        assertEquals("2x21", original.at(22).id)
        assertEquals("2x22", original.at(24).id)
        assertEquals("3x1", original.at(25).id)
        assertEquals("4x1", original.at(47).id)
        assertEquals("5x20", original.at(90).id)
    }

    @Test
    fun `a missing episode moves none of the others`() {
        val original = OriginalOrder.arrange(show, list(10, 22, 24, 24, 20).filter { it.id != "3x5" })
        assertEquals("3x6", original.at(28).id)
        assertEquals("5x20", original.at(90).id)
    }

    @Test
    fun `other series and the original seasons are left alone`() {
        val five = list(10, 22, 24, 24, 20)
        assertEquals(five, OriginalOrder.arrange(456, five))
        val two = list(10, 90)
        assertEquals(two, OriginalOrder.arrange(show, two))
    }
}
