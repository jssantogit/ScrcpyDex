package com.scrcpydex.tv.adb
import org.junit.Assert.*
import org.junit.Test
class UsbTransferPolicyTest {
    @Test fun zeroLengthOnlyForAlignedNonEmptyTransfers() {
        assertFalse(UsbTransferPolicy.needsZlp(24,512))
        assertFalse(UsbTransferPolicy.needsZlp(0,512))
        assertFalse(UsbTransferPolicy.needsZlp(513,512))
        assertTrue(UsbTransferPolicy.needsZlp(512,512))
        assertTrue(UsbTransferPolicy.needsZlp(65536,512))
        assertTrue(UsbTransferPolicy.needsZlp(65536,1024))
    }
}
