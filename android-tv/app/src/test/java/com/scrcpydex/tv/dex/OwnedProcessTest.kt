package com.scrcpydex.tv.dex

import org.junit.Assert.*
import org.junit.Test

class OwnedProcessTest {
    private val name = "scrcpydex.tv.0123456789abcdef0123456789abcdef"
    @Test fun pidMarker() {
        assertEquals(123,OwnedProcess.pid("SCRCPYDEX_TV_PID=123"))
        assertNull(OwnedProcess.pid("SCRCPYDEX_TV_PID=1"))
        assertNull(OwnedProcess.pid("SCRCPYDEX_TV_PID=123; kill 1"))
    }
    @Test fun ownedStopOnly() {
        val command = OwnedProcess.stop(name,123)
        assertTrue(command.contains("/proc/123/cmdline"))
        assertTrue(command.contains(name))
        assertTrue(command.contains("kill -TERM 123"))
        assertFalse(command.contains("pkill"))
        assertThrows(IllegalArgumentException::class.java) { OwnedProcess.stop("scrcpy",123) }
        assertThrows(IllegalArgumentException::class.java) { OwnedProcess.stop(name,1) }
    }
}
