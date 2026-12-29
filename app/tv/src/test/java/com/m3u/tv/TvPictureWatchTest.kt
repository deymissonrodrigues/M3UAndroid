package com.m3u.tv

import com.m3u.data.service.PictureWatch
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.Test

class TvPictureWatchTest {
    private fun PictureWatch.play(seconds: Int, perSecond: Int, from: Int = 0): Boolean =
        (1..seconds).any { stuck(true, true, from + it * perSecond, 0L) }

    @Test
    fun aMovingPictureIsLeftAlone() {
        assertFalse(PictureWatch().play(seconds = 60, perSecond = 25))
    }

    @Test
    fun aFrozenPictureWithSoundIsNoticed() {
        val watch = PictureWatch()
        assertFalse(watch.play(seconds = 10, perSecond = 30))
        assertTrue((1..6).any { watch.stuck(true, true, 300, 0L) })
    }

    @Test
    fun aPictureThatOnlyCrawlsIsNoticed() {
        assertTrue(PictureWatch().play(seconds = 5, perSecond = 2))
    }

    @Test
    fun pausesAndChannelsWithoutPictureDoNotCount() {
        val watch = PictureWatch()
        assertFalse((1..30).any { watch.stuck(true, false, 0, 0L) })
        assertFalse((1..30).any { watch.stuck(false, true, 0, 99_000_000L) })
    }

    @Test
    fun aSlowServerIsNotTakenForABadPicture() {
        val watch = PictureWatch().apply { reset(0L) }
        assertFalse((1..60).any { watch.stuck(false, false, 0, 1_000L) })
        assertTrue(watch.stuck(false, false, 0, 9_000_000L))
    }
}
