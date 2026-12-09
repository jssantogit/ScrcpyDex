package com.scrcpydex.tv.protocol

import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StreamProtocolTest {
    @Test fun sessionDimensionsAndResize() {
        val bytes = ByteBuffer.allocate(12).putInt(Int.MIN_VALUE + 1).putInt(1920).putInt(1080).array()
        assertEquals(StreamHeader.Session(1920, 1080, true), StreamProtocol.header(bytes, true))
    }
    @Test fun mediaFlagsAndPts() {
        val bytes = ByteBuffer.allocate(12).putLong((1L shl 61) or 12345L).putInt(7).array()
        assertEquals(StreamHeader.Media(12345, 7, false, true), StreamProtocol.header(bytes, true))
        val config = ByteBuffer.allocate(12).putLong(1L shl 62).putInt(4).array()
        assertEquals(StreamHeader.Media(0, 4, true, false), StreamProtocol.header(config, true))
    }
    @Test fun rejectMalformedHeaders() {
        assertThrows(IOException::class.java) { StreamProtocol.header(ByteBuffer.allocate(12).putLong(0).putInt(0).array(), true) }
        assertThrows(IOException::class.java) { StreamProtocol.header(ByteBuffer.allocate(12).putLong(0).putInt(StreamProtocol.MAX_AUDIO_PACKET + 1).array(), false) }
        assertThrows(IOException::class.java) { StreamProtocol.header(ByteBuffer.allocate(12).putInt(Int.MIN_VALUE).putInt(1920).putInt(1080).array(), false) }
        assertThrows(IOException::class.java) { StreamProtocol.header(ByteBuffer.allocate(12).putInt(Int.MIN_VALUE).putInt(0).putInt(1080).array(), true) }
    }
    @Test fun fragmentedReadsAndTruncation() = runBlocking {
        val data = byteArrayOf(0, 1, 2, 3)
        var pos = 0
        val source = WireSource { b, offset, _ ->
            if (pos >= data.size) -1 else { b[offset] = data[pos++]; 1 }
        }
        assertArrayEquals(data, source.exact(4))
        try { source.exact(1); fail("Expected EOF") } catch (_: EOFException) {}
    }
    @Test fun socketAndVersionMatch() {
        assertEquals("localabstract:scrcpy_0000001a", ServerCommand.socket(26))
        val cmd = ServerCommand.launch(26, 2, StreamProfile())
        assertTrue(cmd.contains("5.0.1 scid=0000001a"))
        assertTrue(cmd.contains("display_id=2"))
        assertThrows(IllegalArgumentException::class.java) { ServerCommand.launch(26, 0, StreamProfile()) }
    }
}
