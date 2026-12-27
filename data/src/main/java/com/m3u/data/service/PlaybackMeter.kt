package com.m3u.data.service

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.util.concurrent.atomic.AtomicLong

/** Counts what really arrives for the video, so a stall can say whether the source is slow. */
@UnstableApi
object PlaybackMeter : TransferListener {
    val bytes = AtomicLong()

    /** The address of the video being played, for the speed test. */
    @Volatile
    var address: String? = null
        private set

    /** How the player introduces itself to the server. Null keeps the app's own name. */
    @Volatile
    var userAgent: String? = null

    /** The name the player uses when nothing else was chosen. */
    fun ownAgent(context: android.content.Context): String =
        androidx.media3.common.util.Util.getUserAgent(context, "M3UAndroid")

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        address = dataSpec.uri.toString()
    }

    override fun onBytesTransferred(
        source: DataSource,
        dataSpec: DataSpec,
        isNetwork: Boolean,
        bytesTransferred: Int,
    ) {
        bytes.addAndGet(bytesTransferred.toLong())
    }

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
}
