package com.scrcpydex.tv.session

/**
 * scrcpy audio/video PTS originate on the remote monotonic clock. Relate the raw
 * audio packet PTS to the actual local AudioTrack playback timestamp. Bound
 * video scheduling to 60 ms: gaming latency takes precedence over long waits.
 * No clock agreement, stale sample or discontinuity => immediate rendering.
 */
internal class AudioClock(private val now: () -> Long = System::nanoTime) {
    private data class Anchor(val mediaUs: Long,val localNs: Long)
    @Volatile private var anchor: Anchor? = null
    @Volatile private var skew: Long? = null
    fun update(packetPtsUs: Long,packetStartFrame: Long,playedFrame: Long,playedNano: Long) {
        if (packetPtsUs < 0 || packetStartFrame < 0 || playedFrame < 0 || playedNano <= 0) return
        val delta = playedFrame-packetStartFrame
        if (delta !in -48000L..48000L) { clear(); return }
        val mediaUs = packetPtsUs + delta*1_000_000L/48000
        anchor = Anchor(mediaUs,playedNano)
    }
    fun targetNano(videoPtsUs: Long): Long? {
        val sample = anchor ?: return null
        val time = now()
        if (time-sample.localNs !in -100_000_000L..500_000_000L) { skew = null; return null }
        val deltaUs = videoPtsUs-sample.mediaUs
        if (deltaUs !in -1_000_000L..1_000_000L) { skew = null; return null }
        val target = sample.localNs + deltaUs*1000
        val offset = target-time
        skew = offset/1_000_000
        return if (offset in 1..60_000_000L) target else null
    }
    fun skewMs(): Long? = skew
    fun clear() { anchor = null; skew = null }
}
