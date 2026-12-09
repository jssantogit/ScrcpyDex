package com.scrcpydex.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProbeTest {
    @Test fun completedProperty() {
        assertEquals("SM-S911B", Probe.parseProperty("SM-S911B\r\n\r\nSCRCPYDEX_PROBE_OK\r\n"))
    }
    @Test fun incompletePropertyRejected() {
        assertThrows(IllegalStateException::class.java) { Probe.parseProperty("SM-S911B\n") }
    }
    @Test fun emptyPropertyRejected() {
        assertThrows(IllegalStateException::class.java) { Probe.parseProperty("\nSCRCPYDEX_PROBE_OK\n") }
    }
    @Test fun oversizedPropertyRejected() {
        assertThrows(IllegalStateException::class.java) {
            Probe.parseProperty("x".repeat(4097) + "\nSCRCPYDEX_PROBE_OK\n")
        }
    }
}
