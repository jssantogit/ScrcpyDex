package com.scrcpydex.tv.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import com.scrcpydex.tv.protocol.StreamHeader
import com.scrcpydex.tv.protocol.VideoCodec
import java.io.Closeable
import java.io.IOException

/**
 * Single-owner decoder. Call from a dedicated worker only, never main thread.
 * No frame queue inside this class; the caller must enforce bounded transport flow.
 */
internal class SurfaceDecoder(private val surface: Surface, private val clock: com.scrcpydex.tv.session.AudioClock) : Closeable {
    private var codec: MediaCodec? = null
    private val info = MediaCodec.BufferInfo()
    private var started = false
    var codecName: String = ""
        private set
    var renderedFrames: Long = 0
        private set

    fun configure(type: VideoCodec, session: StreamHeader.Session) {
        close()
        renderedFrames = 0
        check(surface.isValid) { "Surface unavailable" }
        val format = MediaFormat.createVideoFormat(type.mime, session.width, session.height)
        val hardware = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { entry ->
            !entry.isEncoder && Build.VERSION.SDK_INT >= 29 && entry.isHardwareAccelerated &&
                entry.supportedTypes.any { it.equals(type.mime, true) } &&
                runCatching { entry.getCapabilitiesForType(type.mime).isFormatSupported(format) }.getOrDefault(false)
        }
        var failure: Exception? = null
        for (name in hardware.map { it.name } + listOf(null)) {
            for (lowLatency in listOf(true,false)) {
                try {
                    val candidate = if (name != null) MediaCodec.createByCodecName(name) else MediaCodec.createDecoderByType(type.mime)
                    codec = candidate
                    val candidateFormat = MediaFormat.createVideoFormat(type.mime,session.width,session.height)
                    if (lowLatency && Build.VERSION.SDK_INT >= 30 && runCatching {
                        candidate.codecInfo.getCapabilitiesForType(type.mime)
                            .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)
                    }.getOrDefault(false)) candidateFormat.setInteger(MediaFormat.KEY_LOW_LATENCY,1)
                    candidate.configure(candidateFormat,surface,null,0)
                    candidate.start()
                    started = true
                    codecName = candidate.name
                    return
                } catch (e: Exception) {
                    failure = e
                    close()
                }
            }
        }
        throw IOException("No compatible decoder for " + type.mime, failure)
    }

    /** Drain output while waiting for input; timeout is explicit rather than dropping compressed frames. */
    fun submit(header: StreamHeader.Media, payload: ByteArray) {
        require(header.size == payload.size)
        val active = checkNotNull(codec)
        val deadline = System.nanoTime() + 2_000_000_000L
        while (true) {
            drain()
            val index = active.dequeueInputBuffer(10_000)
            if (index >= 0) {
                val buffer = checkNotNull(active.getInputBuffer(index))
                buffer.clear()
                if (buffer.remaining() < payload.size) throw IOException("Decoder input buffer too small")
                buffer.put(payload)
                val flags = if (header.config) MediaCodec.BUFFER_FLAG_CODEC_CONFIG else 0
                active.queueInputBuffer(index, 0, payload.size, header.ptsUs, flags)
                drain()
                return
            }
            if (System.nanoTime() >= deadline) throw IOException("Decoder input stalled")
        }
    }

    /** Call periodically even if the network is idle, to present the final frame. */
    fun drain(): Int {
        val active = checkNotNull(codec)
        var rendered = 0
        repeat(32) {
            when (val index = active.dequeueOutputBuffer(info, 0)) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> return rendered
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED, MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> Unit
                else -> if (index >= 0) {
                    val render = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                    val target = if (render && renderedFrames > 0) clock.targetNano(info.presentationTimeUs) else null
                    if (target != null) active.releaseOutputBuffer(index,target)
                    else active.releaseOutputBuffer(index, render)
                    if (render) { rendered++; renderedFrames++ }
                }
            }
        }
        return rendered
    }

    override fun close() {
        val old = codec
        codec = null
        if (started) runCatching { old?.stop() }
        started = false
        runCatching { old?.release() }
    }
}
