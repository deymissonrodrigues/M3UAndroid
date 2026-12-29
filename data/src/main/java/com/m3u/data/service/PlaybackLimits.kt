package com.m3u.data.service

/** What this app may ask of the device it runs on. */
object PlaybackLimits {
    /** Channels stay at 1080p or below, for devices that cannot keep up with 4K. */
    @Volatile
    var hdChannels: Boolean = false
}
