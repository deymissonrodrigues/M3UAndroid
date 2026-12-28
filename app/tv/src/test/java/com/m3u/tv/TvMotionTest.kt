package com.m3u.tv

import androidx.compose.ui.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TvMotionTest {
    private val place = Rect(10f, 20f, 110f, 170f)

    @Test
    fun `poster lands once and only for the title that left`() {
        TvPosterFlight.leave("film", place)
        assertEquals(place, TvPosterFlight.land("film"))
        assertNull(TvPosterFlight.land("film"))
    }

    @Test
    fun `another title does not inherit the place of the last one`() {
        TvPosterFlight.leave("film", place)
        assertNull(TvPosterFlight.land("series"))
        assertNull(TvPosterFlight.land("film"))
    }
}
