package com.scrcpydex.tv.dex

import org.junit.Assert.*
import org.junit.Test

class DexMarkerTest {
    @Test fun positiveDisplayOnly() {
        assertEquals(2, DexMarker.id("DEX_ACTIVATED_DISPLAY_ID=2"))
        assertNull(DexMarker.id("DEX_ACTIVATED_DISPLAY_ID=0"))
        assertNull(DexMarker.id("DEX_ACTIVATED_DISPLAY_ID=-1"))
        assertNull(DexMarker.id("DEX_ACTIVATED_DISPLAY_ID=2147483648"))
        assertNull(DexMarker.id("Samsung DeX ready for streaming! ID=2"))
        assertNull(DexMarker.id("DEX_ACTIVATED_DISPLAY_ID=2 suffix"))
    }
}
