package com.scrcpydex.tv.adb

import ernest.ascrcpy.adb.transport.AdbTransport
import java.io.EOFException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.KeyPair
import kotlinx.coroutines.*
import kotlin.coroutines.EmptyCoroutineContext

/** Explicit ADB STLS upgrade with bounded reads and cancellation closing the socket. */
internal class TvTlsTransport(private val host: String,private val port: Int,identity: KeyPair) : TlsUpgradeTransport {
    private val tls = TvWirelessTls(identity)
    @Volatile private var socket: Socket? = null
    @Volatile private var closed = false

    override suspend fun connect() {
        require(PrivateEndpoint.valid(host,port))
        io {
            check(!closed && socket == null)
            val raw = Socket()
            socket = raw
            if (closed) { raw.close(); error("Transport closed") }
            raw.tcpNoDelay = true
            raw.keepAlive = true
            raw.connect(InetSocketAddress(host,port),10000)
            raw.soTimeout = 1000
        }
    }

    override suspend fun upgrade() = io {
        val raw = checkNotNull(socket)
        val secured = tls.wrap(raw,host,port,1000)
        socket = secured
        if (closed) { secured.close(); error("Transport closed") }
    }

    override suspend fun readExactly(buffer: ByteArray,offset: Int,length: Int) {
        require(offset >= 0 && length >= 0 && offset <= buffer.size - length)
        val active = checkNotNull(socket)
        var at = offset
        while (at < offset+length) {
            currentCoroutineContext().ensureActive()
            val count = io {
                try { active.getInputStream().read(buffer,at,offset+length-at) }
                catch (_: SocketTimeoutException) { 0 }
            }
            if (count < 0) throw EOFException("ADB wireless disconnected")
            at += count
        }
    }

    override suspend fun write(buffer: ByteArray,offset: Int,length: Int) {
        require(offset >= 0 && length >= 0 && offset <= buffer.size-length)
        io { checkNotNull(socket).getOutputStream().apply { write(buffer,offset,length); flush() } }
    }

    // Closing on coroutine cancellation interrupts blocking network I/O, including writes.
    private suspend fun <T> io(block: () -> T): T = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { close() }
        Dispatchers.IO.dispatch(EmptyCoroutineContext,Runnable {
            if (continuation.isActive) continuation.resumeWith(runCatching(block))
        })
    }

    override fun close() {
        closed = true
        val active = socket
        socket = null
        runCatching { active?.close() }
    }
}
