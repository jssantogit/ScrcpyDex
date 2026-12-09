package com.scrcpydex.tv.protocol

import org.junit.Assert.*
import org.junit.Test

class TvProfilesTest {
    @Test fun profileTargets() {
        assertEquals(listOf(8,16,24,40),TvProfiles.profiles.map { it.bitrate/1_000_000 })
        assertTrue(TvProfiles.profiles.all { it.fps == 60 })
        assertEquals(24_000_000,TvProfiles.profiles[TvProfiles.DEFAULT_INDEX].bitrate)
        assertEquals(1920,TvProfiles.profiles[TvProfiles.DEFAULT_INDEX].maxSize)
        assertTrue(ServerCommand.launch(5,2,TvProfiles.profiles[3]).contains("video_bit_rate=40000000"))
    }
    @Test fun resolutionOnlyAffectsVirtualDisplay() {
        assertEquals("wm size 1920x1080 -d 2",ServerCommand.displaySize(2,TvProfiles.profiles[2]))
        assertThrows(IllegalArgumentException::class.java) { ServerCommand.displaySize(0,StreamProfile()) }
        assertThrows(IllegalArgumentException::class.java) { StreamProfile(bitrate=61_000_000) }
    }
    @Test fun customCodecAndMaxRate() {
        val p=StreamProfile(3840,60,60_000_000,VideoCodec.H265)
        assertTrue(ServerCommand.launch(5,2,p).contains("video_codec=h265"))
    }
}
