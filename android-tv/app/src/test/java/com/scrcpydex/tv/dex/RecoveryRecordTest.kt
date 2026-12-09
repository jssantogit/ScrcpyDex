package com.scrcpydex.tv.dex

import org.junit.Assert.*
import org.junit.Test

class RecoveryRecordTest {
    private val name = "scrcpydex.tv.0123456789abcdef0123456789abcdef"
    @Test fun recordRoundTripAndRejectUnowned() {
        val record = OwnedRecord(name,543)
        assertEquals(record,OwnedRecord.decode(record.encode()))
        assertNull(OwnedRecord.decode("scrcpy:543"))
        assertNull(OwnedRecord.decode(name+":1"))
        assertNull(OwnedRecord.decode(name+":543;kill"))
    }
    @Test fun cleanupRequiresExactNameAndCompletionMarker() {
        val command = OwnedProcess.cleanup(name,543)
        assertTrue(command.contains("/proc/543/cmdline"))
        assertTrue(command.contains(name))
        assertTrue(command.contains("kill -TERM 543"))
        assertFalse(command.contains("pkill"))
        assertTrue(OwnedProcess.cleaned("log\nSCRCPYDEX_TV_CLEAN\n"))
        assertFalse(OwnedProcess.cleaned("SCRCPYDEX_TV_CLEAN\nerror"))
    }
}
