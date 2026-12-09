package com.scrcpydex.tv.protocol

import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Wire framing verified against scrcpy v5.0.1 Streamer.java and DesktopConnection.java. */
internal fun interface WireSource {
    suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int
}

internal suspend fun WireSource.exact(size: Int): ByteArray {
    require(size >= 0)
    val result = ByteArray(size)
    var offset = 0
    while (offset < size) {
        val count = read(result, offset, size - offset)
        if (count < 0) throw EOFException("Incomplete scrcpy stream")
        if (count == 0 || count > size - offset) throw IOException("Invalid read length")
        offset += count
    }
    return result
}

internal enum class VideoCodec(val id: Int, val mime: String, val option: String) {
    H264(0x68323634, "video/avc", "h264"),
    H265(0x68323635, "video/hevc", "h265")
}
internal sealed interface StreamHeader {
    data class Session(val width: Int, val height: Int, val clientResized: Boolean) : StreamHeader
    data class Media(val ptsUs: Long, val size: Int, val config: Boolean, val keyFrame: Boolean) : StreamHeader
}

internal object StreamProtocol {
    const val VERSION = "5.0.1"
    const val MAX_VIDEO_PACKET = 4 * 1024 * 1024
    const val MAX_AUDIO_PACKET = 256 * 1024
    private const val CONFIG = 1L shl 62
    private const val KEY = 1L shl 61
    private const val PTS_MASK = KEY - 1

    fun header(bytes: ByteArray, video: Boolean): StreamHeader {
        require(bytes.size == 12)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val flags = b.getLong()
        val tail = b.getInt()
        if (flags < 0) {
            if (!video) throw IOException("Session header on audio stream")
            val prefix = (flags ushr 32).toInt()
            val width = flags.toInt()
            if (prefix != Int.MIN_VALUE && prefix != Int.MIN_VALUE + 1)
                throw IOException("Unsupported session flags")
            if (width !in 1..8192 || tail !in 1..8192)
                throw IOException("Invalid display dimensions")
            return StreamHeader.Session(width, tail, prefix and 1 != 0)
        }
        val limit = if (video) MAX_VIDEO_PACKET else MAX_AUDIO_PACKET
        if (tail !in 1..limit) throw IOException("Invalid packet length: " + tail)
        val config = flags and CONFIG != 0L
        return StreamHeader.Media(if (config) 0 else flags and PTS_MASK, tail,
            config, flags and KEY != 0L)
    }

    suspend fun firstSocket(source: WireSource): String {
        if (source.exact(1)[0] != 0.toByte()) throw IOException("Invalid tunnel dummy byte")
        val name = source.exact(64)
        return name.takeWhile { it != 0.toByte() }.toByteArray().toString(Charsets.UTF_8)
    }

    suspend fun videoCodec(source: WireSource): VideoCodec {
        val id = ByteBuffer.wrap(source.exact(4)).int
        return VideoCodec.entries.firstOrNull { it.id == id }
            ?: throw IOException("Unsupported or disabled video codec: " + id)
    }

    suspend fun readHeader(source: WireSource, video: Boolean): StreamHeader =
        header(source.exact(12), video)
}
