package com.scrcpydex.tv.session
import org.junit.Assert.*
import org.junit.Test
class AudioClockTest {
    @Test fun alignsWithinBound() {
        var time = 1_000_000_000L
        val clock=AudioClock { time }
        clock.update(10_000_000,48000,48000,time)
        assertEquals(1_030_000_000L,clock.targetNano(10_030_000))
        assertEquals(30L,clock.skewMs())
        assertNull(clock.targetNano(10_090_000))
        assertNull(clock.targetNano(9_950_000))
        time+=600_000_000L
        assertNull(clock.targetNano(10_600_000))
        assertNull(clock.skewMs())
    }
    @Test fun mapsQueuedAudioToPlaybackFrame() {
        val clock=AudioClock { 1_000_000_000L }
        clock.update(10_000_000,48000,45600,1_000_000_000L)
        assertEquals(1_050_000_000L,clock.targetNano(10_000_000))
        clock.clear()
        assertNull(clock.targetNano(10_000_000))
    }
}
