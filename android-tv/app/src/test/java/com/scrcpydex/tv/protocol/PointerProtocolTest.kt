package com.scrcpydex.tv.protocol

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class PointerProtocolTest {
    @Test fun letterboxAndMapping() {
        val rect = ContentRect.fit(1920,1080,1280,1024)
        assertEquals(ContentRect(285,0,1350,1080),rect)
        assertNull(rect.position(0f,10f,1280,1024))
        assertEquals(640 to 512,rect.position(960f,540f,1280,1024))
        assertNull(rect.position(Float.NaN,0f,1280,1024))
    }
    @Test fun keyboardLayout() {
        assertArrayEquals(byteArrayOf(0,1,0,0,0,29,0,0,0,0,0,0,0,1),PointerProtocol.key(1,29,0,1))
    }
    @Test fun mouseLayout() {
        val b = ByteBuffer.wrap(PointerProtocol.touch(0,12,34,1920,1080,true,1,1))
        assertEquals(32,b.remaining())
        assertEquals(2,b.get().toInt()); assertEquals(0,b.get().toInt())
        assertEquals(-1L,b.long); assertEquals(12,b.int); assertEquals(34,b.int)
        assertEquals(1920,b.short.toInt()); assertEquals(1080,b.short.toInt())
        assertEquals(-1,b.short.toInt()); assertEquals(1,b.int); assertEquals(1,b.int)
    }
    @Test fun scrollLayout() {
        val b=ByteBuffer.wrap(PointerProtocol.scroll(12,34,1920,1080,1f,-1f,0))
        assertEquals(21,b.remaining()); assertEquals(3,b.get().toInt())
        b.position(13); assertEquals(2048,b.short.toInt()); assertEquals(-2048,b.short.toInt())
    }
}
