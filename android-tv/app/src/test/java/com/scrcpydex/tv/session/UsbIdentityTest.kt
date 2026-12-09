package com.scrcpydex.tv.session
import org.junit.Assert.*
import org.junit.Test
class UsbIdentityTest {
    @Test fun rejectsAmbiguousIdentity() {
        assertNull(UsbIdentity.create(0x04e8,1,""))
        assertNull(UsbIdentity.create(0x04e8,1,"000000"))
        assertNull(UsbIdentity.create(0x04e8,1,"unknown"))
        assertNotEquals(UsbIdentity.create(0x04e8,1,"abc"),UsbIdentity.create(0x04e8,1,"def"))
        assertEquals(UsbIdentity.create(0x04e8,1,"abc"),UsbIdentity.create(0x04e8,1,"abc"))
    }
}
