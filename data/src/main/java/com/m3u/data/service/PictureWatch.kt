package com.m3u.data.service

/**
 * Some decoders take a live channel without any complaint and then stop drawing, while the sound
 * goes on. No error ever comes, so the only sign is the number of frames that reach the screen.
 * Asked once a second.
 */
class PictureWatch {
    private val drawn = ArrayDeque<Int>()
    private var last = 0
    private var waited = 0
    private var firstBytes = 0L
    private var started = false

    fun reset(bytes: Long) {
        drawn.clear()
        last = 0
        waited = 0
        firstBytes = bytes
        started = false
    }

    /**
     * @param playing the clock is moving, so there should be a new picture all the time
     * @param visible there is a picture track and a screen to draw it on
     * @param frames how many frames were drawn since this player exists
     * @param bytes how much has arrived from the server
     */
    fun stuck(playing: Boolean, visible: Boolean, frames: Int, bytes: Long): Boolean {
        val fresh = frames - last
        last = frames
        if (playing) started = true
        if (!playing || !visible || fresh < 0) {
            drawn.clear()
            // Plenty has arrived and still nothing opens: the picture cannot be put together.
            if (!started) waited++
            return !started && waited >= OPENING_SECONDS && bytes - firstBytes >= OPENING_BYTES
        }
        drawn.addLast(fresh)
        if (drawn.size > SECONDS) drawn.removeFirst()
        return drawn.size == SECONDS && drawn.sum() < SECONDS * FEWEST_FRAMES
    }

    companion object {
        const val SECONDS = 5
        const val FEWEST_FRAMES = 5
        const val OPENING_SECONDS = 15
        const val OPENING_BYTES = 4L * 1024 * 1024
    }
}
