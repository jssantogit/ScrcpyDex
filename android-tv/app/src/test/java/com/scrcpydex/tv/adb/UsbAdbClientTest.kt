package com.scrcpydex.tv.adb

import ernest.ascrcpy.adb.AdbEndpoint
import ernest.ascrcpy.adb.AdbKeyProvider
import ernest.ascrcpy.adb.AdbProtocolException
import ernest.ascrcpy.adb.transport.AdbTransport
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test

class UsbAdbClientTest {
    private class FakeTransport : AdbTransport {
        private val inbound = Channel<ByteArray>(16)
        private val outbound = Channel<ByteArray>(32)
        private var current = byteArrayOf()
        private var position = 0
        override suspend fun connect() = Unit
        override suspend fun readExactly(buffer: ByteArray, offset: Int, length: Int) {
            var at = offset
            while (at < offset + length) {
                if (position == current.size) { current = inbound.receive(); position = 0 }
                val count = minOf(current.size-position, offset+length-at)
                current.copyInto(buffer,at,position,position+count)
                position += count; at += count
            }
        }
        override suspend fun write(buffer: ByteArray, offset: Int, length: Int) {
            outbound.send(buffer.copyOfRange(offset,offset+length))
        }
        suspend fun inject(command: Int, arg0: Int, arg1: Int, data: ByteArray = byteArrayOf()) {
            val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(command).putInt(arg0).putInt(arg1).putInt(data.size).putInt(0).putInt(command xor -1).array()
            inbound.send(header)
            if (data.isNotEmpty()) inbound.send(data)
        }
        suspend fun next(): AdbPacket = withTimeout(3000) {
            val h = ByteBuffer.wrap(outbound.receive()).order(ByteOrder.LITTLE_ENDIAN)
            val type = h.int; val arg0 = h.int; val arg1 = h.int; val length = h.int
            val data = if (length == 0) byteArrayOf() else outbound.receive()
            AdbPacket(type,arg0,arg1,data)
        }
        fun noOutgoing(): Boolean = outbound.tryReceive().isFailure
        override fun close() { inbound.cancel(); outbound.cancel() }
    }
    private val keys = object : AdbKeyProvider {
        override fun sign(token: ByteArray) = byteArrayOf(1)
        override fun encodedPublicKey() = byteArrayOf(2)
    }

    @Test fun receiveCreditIsReturnedOnlyAfterConsumptionAndOtherStreamsProgress() = runBlocking {
        withTimeout(10000) {
            val wire = FakeTransport()
            val client = UsbAdbClient(keys) { error("No Android USB device in JVM test") }
            try {
                val connect = async { client.connectTransport(AdbEndpoint("test",5555),wire) }
                assertEquals(AdbPacket.A_CNXN, wire.next().command)
                wire.inject(AdbPacket.A_CNXN,AdbPacket.VERSION,AdbPacket.MAX_DATA,"device::".toByteArray())
                connect.await()
                val first = async { client.open("localabstract:video") }
                val firstOpen = wire.next()
                wire.inject(AdbPacket.A_OKAY,101,firstOpen.arg0)
                val video = first.await()
                wire.inject(AdbPacket.A_WRTE,101,firstOpen.arg0,byteArrayOf(1,2,3,4))
                val other = async { client.open("shell:echo ok") }
                val otherOpen = wire.next()
                assertEquals(AdbPacket.A_OPEN,otherOpen.command)
                wire.inject(AdbPacket.A_OKAY,102,otherOpen.arg0)
                val shell = other.await()
                wire.inject(AdbPacket.A_WRTE,102,otherOpen.arg0,byteArrayOf(9))
                val one = ByteArray(1)
                assertEquals(1,shell.read(one))
                assertEquals(9,one[0].toInt())
                val shellAck = wire.next()
                assertEquals(AdbPacket.A_OKAY,shellAck.command)
                assertEquals(otherOpen.arg0,shellAck.arg0)
                val part = ByteArray(2)
                assertEquals(2,video.read(part))
                assertArrayEquals(byteArrayOf(1,2),part)
                assertTrue(wire.noOutgoing())
                assertEquals(2,video.read(part))
                assertArrayEquals(byteArrayOf(3,4),part)
                val videoAck = wire.next()
                assertEquals(AdbPacket.A_OKAY,videoAck.command)
                assertEquals(firstOpen.arg0,videoAck.arg0)
            } finally { client.close() }
        }
    }

    @Test fun rejectsPeerExceedingReceiveCredit() = runBlocking {
        withTimeout(10000) {
            val wire = FakeTransport()
            val client = UsbAdbClient(keys) { error("No USB device") }
            try {
                val connect = async { client.connectTransport(AdbEndpoint("test",5555),wire) }
                wire.next()
                wire.inject(AdbPacket.A_CNXN,AdbPacket.VERSION,AdbPacket.MAX_DATA)
                connect.await()
                val opening = async { client.open("localabstract:video") }
                val open = wire.next()
                wire.inject(AdbPacket.A_OKAY,12,open.arg0)
                val stream = opening.await()
                wire.inject(AdbPacket.A_WRTE,12,open.arg0,byteArrayOf(1))
                wire.inject(AdbPacket.A_WRTE,12,open.arg0,byteArrayOf(2))
                while (client.state.value !is ernest.ascrcpy.adb.AdbConnectionState.Failed) delay(10)
                val buf = ByteArray(1)
                try {
                    stream.read(buf)
                    stream.read(buf)
                    fail("Expected propagated protocol error")
                } catch (_: AdbProtocolException) {}
            } finally { client.close() }
        }
    }
}
