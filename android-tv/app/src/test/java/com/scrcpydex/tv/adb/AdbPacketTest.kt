package com.scrcpydex.tv.adb
import ernest.ascrcpy.adb.AdbProtocolException
import ernest.ascrcpy.adb.transport.AdbTransport
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
class AdbPacketTest {
    private class Wire(private val data: ByteArray = byteArrayOf()) : AdbTransport {
        val output=ByteArrayOutputStream()
        var cursor=0
        override suspend fun connect() = Unit
        override suspend fun readExactly(buffer: ByteArray,offset: Int,length: Int) {
            data.copyInto(buffer,offset,cursor,cursor+length); cursor+=length
        }
        override suspend fun write(buffer: ByteArray,offset: Int,length: Int) { output.write(buffer,offset,length) }
        override fun close() = Unit
    }
    @Test fun negotiatedChecksumAndPacketRoundTrip() = runBlocking {
        val packet=AdbPacket(AdbPacket.A_WRTE,1,2,byteArrayOf(1,2,-1))
        val old=Wire(); packet.writeTo(old,true)
        assertEquals(258,ByteBuffer.wrap(old.output.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).getInt(16))
        val modern=Wire(); packet.writeTo(modern,false)
        assertEquals(0,ByteBuffer.wrap(modern.output.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).getInt(16))
        assertArrayEquals(packet.payload,AdbPacket.readFrom(Wire(modern.output.toByteArray())).payload)
        val damaged=old.output.toByteArray().apply { this[lastIndex]=0 }
        try { AdbPacket.readFrom(Wire(damaged)); fail("Expected invalid checksum") }
        catch (_: AdbProtocolException) {}
    }
}
