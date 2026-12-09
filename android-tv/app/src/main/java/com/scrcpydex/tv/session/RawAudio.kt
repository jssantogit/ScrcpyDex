package com.scrcpydex.tv.session

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.AudioTimestamp
import com.scrcpydex.tv.protocol.StreamHeader
import com.scrcpydex.tv.protocol.StreamProtocol
import com.scrcpydex.tv.protocol.WireSource
import com.scrcpydex.tv.protocol.exact
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay

/** scrcpy raw audio is stereo signed 16-bit little-endian PCM at 48 kHz. */
internal object RawAudio {
    suspend fun play(source: WireSource, clock: AudioClock, onBytes: (Int) -> Unit) {
        val codec = ByteBuffer.wrap(source.exact(4)).int
        if (codec == 0) return // Server explicitly disabled audio.
        if (codec != 0x00726177) throw IOException("Unsupported audio codec: " + codec)
        val minimum = AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0) { "No compatible audio output" }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(48000)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(maxOf(minimum, 7680))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
        try {
            check(track.state == AudioTrack.STATE_INITIALIZED)
            track.play()
            var totalFrames = 0L
            val timestamp = AudioTimestamp()
            var lastTimestampPoll = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val header = StreamProtocol.readHeader(source, false) as StreamHeader.Media
                val data = source.exact(header.size)
                if (header.config) continue
                onBytes(data.size)
                if (data.size % 4 != 0) throw IOException("Misaligned PCM frame")
                val packetStart = totalFrames
                var offset = 0
                while (offset < data.size) {
                    currentCoroutineContext().ensureActive()
                    val written = track.write(data, offset, data.size - offset, AudioTrack.WRITE_NON_BLOCKING)
                    if (written < 0) throw IOException("AudioTrack write failed: " + written)
                    if (written == 0) delay(2) else {
                        check(written % 4 == 0) { "Unaligned AudioTrack write" }
                        offset += written
                        totalFrames += written / 4
                    }
                    val now = System.nanoTime()
                    if (now-lastTimestampPoll >= 20_000_000L) {
                        lastTimestampPoll = now
                        if (track.getTimestamp(timestamp))
                            clock.update(header.ptsUs,packetStart,timestamp.framePosition,timestamp.nanoTime)
                    }
                }
            }
        } finally {
            clock.clear()
            runCatching { track.stop() }
            track.release()
        }
    }
}
