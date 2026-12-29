package com.m3u.data.service.internal

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer

/**
 * Up to Full HD, a video chip that knows the format is always the first choice. Channels often
 * announce more than they use, and one such claim was enough to hand them to the processor, which
 * is too slow for them. When the chip really refuses, the decoder of the app still takes over.
 */
@UnstableApi
internal class DeviceVideoRenderer(
    builder: MediaCodecVideoRenderer.Builder,
) : MediaCodecVideoRenderer(builder) {
    override fun supportsFormat(mediaCodecSelector: MediaCodecSelector, format: Format): Int {
        val support = super.supportsFormat(mediaCodecSelector, format)
        val exceeds =
            RendererCapabilities.getFormatSupport(support) == C.FORMAT_EXCEEDS_CAPABILITIES
        val chip = RendererCapabilities.getHardwareAccelerationSupport(support) ==
            RendererCapabilities.HARDWARE_ACCELERATION_SUPPORTED
        return if (exceeds && chip && format.width in 1..1920 && format.height in 1..1088) {
            support and RendererCapabilities.FORMAT_SUPPORT_MASK.inv() or C.FORMAT_HANDLED
        } else {
            support
        }
    }
}
