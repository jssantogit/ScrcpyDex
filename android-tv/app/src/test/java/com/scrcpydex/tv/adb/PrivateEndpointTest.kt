package com.scrcpydex.tv.adb

import org.junit.Assert.*
import org.junit.Test

class PrivateEndpointTest {
    @Test fun validPrivateEndpoints() {
        assertTrue(PrivateEndpoint.valid("192.168.1.20",37423))
        assertTrue(PrivateEndpoint.valid("10.1.2.3",42222))
        assertTrue(PrivateEndpoint.valid("172.31.2.3",33000))
    }
    @Test fun rejectsPublicOrLegacyOrAmbiguousEndpoints() {
        listOf("8.8.8.8","127.0.0.1","172.32.0.1","192.168.01.2","localhost","192.168.1.255",
            "192.168.1.256","192.168.1.1:5555","192.168.1.0").forEach {
            assertFalse(it,PrivateEndpoint.valid(it,33444))
        }
        assertFalse(PrivateEndpoint.valid("192.168.1.20",5555))
        assertFalse(PrivateEndpoint.valid("192.168.1.20",65536))
    }
    @Test fun codeIsSixAsciiDigits() {
        assertTrue(PrivateEndpoint.validCode("001234"))
        assertFalse(PrivateEndpoint.validCode("12345"))
        assertFalse(PrivateEndpoint.validCode("１２３４５６"))
    }
}
