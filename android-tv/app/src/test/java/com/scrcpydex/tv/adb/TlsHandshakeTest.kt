package com.scrcpydex.tv.adb

import ernest.ascrcpy.adb.AdbAuthenticationException
import ernest.ascrcpy.adb.AdbEndpoint
import ernest.ascrcpy.adb.AdbKeyProvider
import ernest.ascrcpy.adb.AdbProtocolException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test

class TlsHandshakeTest {
    private class ScriptedTls : TlsUpgradeTransport {
        private val inbound = Channel<ByteArray>(8)
        private val outbound = Channel<ByteArray>(8)
        var upgrades = 0
        override suspend fun connect() = Unit
        override suspend fun upgrade() { upgrades++ }
        override suspend fun readExactly(buffer: ByteArray,offset: Int,length: Int) {
            val data = inbound.receive()
            check(data.size == length)
            data.copyInto(buffer,offset)
        }
        override suspend fun write(buffer: ByteArray,offset: Int,length: Int) {
            outbound.send(buffer.copyOfRange(offset,offset+length))
        }
        suspend fun packet(command: Int,arg0: Int,arg1: Int = 0,payload: ByteArray = byteArrayOf()) {
            inbound.send(ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(command).putInt(arg0).putInt(arg1).putInt(payload.size)
                .putInt(0).putInt(command xor -1).array())
            if (payload.isNotEmpty()) inbound.send(payload)
        }
        suspend fun next(): Int = withTimeout(2000) {
            val b = ByteBuffer.wrap(outbound.receive()).order(ByteOrder.LITTLE_ENDIAN)
            val cmd = b.int; b.int; b.int
            if (b.int > 0) outbound.receive()
            cmd
        }
        override fun close() { inbound.cancel(); outbound.cancel() }
    }
    private val keys = object : AdbKeyProvider {
        override fun sign(token: ByteArray): ByteArray = error("Legacy AUTH must not sign on TLS")
        override fun encodedPublicKey(): ByteArray = error("Legacy AUTH must not send keys on TLS")
    }
    @Test fun acceptsCnxnOnlyAfterStls() = runBlocking {
        val wire = ScriptedTls()
        val client = UsbAdbClient(keys) { error("No USB") }
        try {
            withTimeout(5000) {
                val result = async { client.connectTransport(AdbEndpoint("192.168.1.10",34567),wire) }
                assertEquals(AdbPacket.A_CNXN,wire.next())
                wire.packet(AdbPacket.A_STLS,AdbPacket.STLS_VERSION)
                assertEquals(AdbPacket.A_STLS,wire.next())
                wire.packet(AdbPacket.A_CNXN,AdbPacket.VERSION,AdbPacket.MAX_DATA)
                result.await()
                assertEquals(1,wire.upgrades)
            }
        } finally { client.close() }
    }
    @Test fun rejectsPlainCnxnAndLegacyAuth() = runBlocking {
        for (cmd in listOf(AdbPacket.A_CNXN,AdbPacket.A_AUTH)) {
            val wire = ScriptedTls()
            val client = UsbAdbClient(keys) { error("No USB") }
            try {
                withTimeout(5000) {
                    val result = async { runCatching { client.connectTransport(AdbEndpoint("192.168.1.10",34567),wire) } }
                    wire.next()
                    wire.packet(cmd,if (cmd == AdbPacket.A_AUTH) AdbPacket.AUTH_TOKEN else AdbPacket.VERSION,
                        AdbPacket.MAX_DATA)
                    assertTrue(result.await().exceptionOrNull() is AdbAuthenticationException)
                    assertEquals(0,wire.upgrades)
                }
            } finally { client.close() }
        }
    }
    @Test fun rejectsMalformedUpgrade() = runBlocking {
        val wire = ScriptedTls()
        val client = UsbAdbClient(keys) { error("No USB") }
        try {
            withTimeout(5000) {
                val result = async { runCatching { client.connectTransport(AdbEndpoint("192.168.1.10",34567),wire) } }
                wire.next()
                wire.packet(AdbPacket.A_STLS,0)
                assertTrue(result.await().exceptionOrNull() is AdbProtocolException)
            }
        } finally { client.close() }
    }
}
