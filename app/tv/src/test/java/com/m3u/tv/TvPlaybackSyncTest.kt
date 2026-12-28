package com.m3u.tv

import com.m3u.data.service.PlaybackSync
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class TvPlaybackSyncTest {
    @AfterTest
    fun reset() {
        PlaybackSync.pictureDelay = 0
    }

    @Test
    fun `without an adjustment the clock is untouched`() {
        assertEquals(5_000_000L, PlaybackSync.shifted(5_000_000L))
    }

    @Test
    fun `late sound holds the picture and early sound pushes it ahead`() {
        PlaybackSync.pictureDelay = 150
        assertEquals(4_850_000L, PlaybackSync.shifted(5_000_000L))
        PlaybackSync.pictureDelay = -150
        assertEquals(5_150_000L, PlaybackSync.shifted(5_000_000L))
    }

    @Test
    fun `the adjustment stays within its limits`() {
        PlaybackSync.pictureDelay = 5_000
        assertEquals(PlaybackSync.LIMIT, PlaybackSync.pictureDelay)
    }
}
