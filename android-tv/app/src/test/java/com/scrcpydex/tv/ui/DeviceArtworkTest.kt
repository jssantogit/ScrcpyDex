package com.scrcpydex.tv.ui
import org.junit.Assert.*
import org.junit.Test
class DeviceArtworkTest {
    @Test fun recognizesExactS23Families() {
        assertEquals("s23.png",DeviceArtwork.filename("SM-S911B"))
        assertEquals("s23+.png",DeviceArtwork.filename("Galaxy S23+"))
        assertEquals("s23ultra.png",DeviceArtwork.filename("SM-S918B"))
        assertEquals("Galaxy S23",DeviceArtwork.displayName("SM-S911B"))
        assertNull(DeviceArtwork.filename("Samsung Android"))
        assertNull(DeviceArtwork.filename("other S23 phone"))
    }
}
