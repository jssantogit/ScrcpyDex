package com.scrcpydex.tv.session

import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

internal data class StreamStats(val fps: Double,val videoMbps: Double,val audioKbps: Double) {
    fun label(): String = String.format(Locale.US,"%.1f FPS decod. · %.2f Mbps vídeo · %.0f kbps áudio",fps,videoMbps,audioKbps)
}

/** Counts decoded output and wire payload, not TV display refresh or end-to-end latency. */
internal class SessionMetrics(private val now: () -> Long = System::nanoTime) {
    private val video = AtomicLong()
    private val audio = AtomicLong()
    private val rendered = AtomicLong()
    private var last = now()
    fun videoBytes(count: Int) { require(count >= 0); video.addAndGet(count.toLong()) }
    fun audioBytes(count: Int) { require(count >= 0); audio.addAndGet(count.toLong()) }
    fun frames(count: Long) { require(count >= 0); rendered.addAndGet(count) }
    fun snapshot(): StreamStats? {
        val time = now()
        val elapsed = time - last
        if (elapsed < 2_000_000_000L) return null
        last = time
        val seconds = elapsed / 1_000_000_000.0
        return StreamStats(rendered.getAndSet(0)/seconds,video.getAndSet(0)*8.0/seconds/1_000_000,
            audio.getAndSet(0)*8.0/seconds/1000)
    }
}
