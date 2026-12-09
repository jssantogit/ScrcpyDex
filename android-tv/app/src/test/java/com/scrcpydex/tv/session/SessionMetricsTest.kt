package com.scrcpydex.tv.session

import org.junit.Assert.*
import org.junit.Test

class SessionMetricsTest {
    @Test fun measuresRatesAndResetsWindows() {
        var time = 0L
        val meter = SessionMetrics { time }
        meter.videoBytes(2_000_000); meter.audioBytes(384_000); meter.frames(120)
        time = 1_000_000_000
        assertNull(meter.snapshot())
        time = 2_000_000_000
        val stats = checkNotNull(meter.snapshot())
        assertEquals(60.0,stats.fps,0.001)
        assertEquals(8.0,stats.videoMbps,0.001)
        assertEquals(1536.0,stats.audioKbps,0.001)
        time = 4_000_000_000
        assertEquals(StreamStats(0.0,0.0,0.0),meter.snapshot())
    }
}
