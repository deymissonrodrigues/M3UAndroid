package com.m3u.data.service

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink

/**
 * Some TVs and speakers play the sound later than they tell the player. The picture follows the
 * clock of the sound, so moving that clock puts both together again without touching the sound.
 */
object PlaybackSync {
    const val STEP = 50
    const val LIMIT = 1_000

    /** Milliseconds the picture waits for the sound. Below zero the picture goes ahead. */
    @Volatile
    var pictureDelay: Int = 0
        set(value) {
            field = value.coerceIn(-LIMIT, LIMIT)
        }

    fun shifted(positionUs: Long): Long = positionUs - pictureDelay * 1_000L
}

@UnstableApi
internal class ShiftedAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val position = super.getCurrentPositionUs(sourceEnded)
        return if (position == AudioSink.CURRENT_POSITION_NOT_SET) {
            position
        } else {
            PlaybackSync.shifted(position)
        }
    }
}
