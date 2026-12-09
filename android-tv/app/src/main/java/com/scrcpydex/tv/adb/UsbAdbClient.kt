/*
 * Adapted from Ernest-su/adb v0.2.1, Apache-2.0.
 * https://github.com/Ernest-su/adb/tree/v0.2.1
 * Modified for ScrcpyDeX TV: bounded USB ADB, consumer ACK, lifecycle and errors.
 */
package com.scrcpydex.tv.adb

import ernest.ascrcpy.adb.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicBoolean

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import ernest.ascrcpy.adb.crypto.FileAdbKeyProvider
import com.scrcpydex.tv.adb.AdbPacket.Companion.A_STLS
import com.scrcpydex.tv.adb.AdbPacket
import com.scrcpydex.tv.adb.AdbPacket.Companion.A_AUTH
import com.scrcpydex.tv.adb.AdbPacket.Companion.A_CLSE
import com.scrcpydex.tv.adb.AdbPacket.Companion.A_CNXN
import com.scrcpydex.tv.adb.AdbPacket.Companion.A_OKAY
import com.scrcpydex.tv.adb.AdbPacket.Companion.A_OPEN
import com.scrcpydex.tv.adb.AdbPacket.Companion.A_WRTE
import ernest.ascrcpy.adb.transport.AdbTransport
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class UsbAdbClient(
    private val keyProvider: AdbKeyProvider,
    private val transportFor: (UsbDevice) -> AdbTransport,
) : AdbClient {
    private val used = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val mutableState = MutableStateFlow<AdbConnectionState>(AdbConnectionState.Disconnected)
    override val state: StateFlow<AdbConnectionState> = mutableState.asStateFlow()

    private val lifecycleMutex = Mutex()
    private val writeMutex = Mutex()
    private val operationMutex = Mutex()
    private val nextLocalId = AtomicInteger(1)
    private val streams = ConcurrentHashMap<Int, Stream>()
    @Volatile private var transport: AdbTransport? = null
    private var scope: CoroutineScope? = null
    private var readerJob: Job? = null
    private var peerMaxData = AdbPacket.MAX_DATA
    @Volatile private var checksumRequired = true

    override suspend fun connect(endpoint: AdbEndpoint): AdbDevice =
        throw UnsupportedOperationException("Plaintext ADB TCP is disabled")

    override suspend fun connectUsb(device: UsbDevice): AdbDevice =
        connectTransport(AdbEndpoint.usb(device), transportFor(device))

    override suspend fun connectWireless(endpoint: AdbEndpoint): AdbDevice {
        require(!endpoint.usb && PrivateEndpoint.valid(endpoint.host,endpoint.port))
        val identity = keyProvider as? AdbTlsKeyProvider
            ?: throw AdbException("Missing TLS identity")
        return connectTransport(endpoint, TvTlsTransport(endpoint.host,endpoint.port,identity.keyPair))
    }

    internal suspend fun connectTransport(endpoint: AdbEndpoint, newTransport: AdbTransport): AdbDevice = lifecycleMutex.withLock {
        check(!closed.get() && used.compareAndSet(false, true)) { "Use a fresh USB client for each connection" }
        mutableState.value = AdbConnectionState.Connecting(endpoint)
        transport = newTransport
        try {
            newTransport.connect()
            sendPacket(AdbPacket(A_CNXN, AdbPacket.VERSION, AdbPacket.MAX_DATA, CLIENT_BANNER))
            val device = withTimeout(60_000) { authenticate(newTransport, endpoint) }
            mutableState.value = AdbConnectionState.Connected(device)
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            readerJob = scope!!.launch { readLoop(newTransport) }
            device
        } catch (error: Throwable) {
            newTransport.close()
            transport = null
            mutableState.value = AdbConnectionState.Failed(endpoint, error)
            if (error is CancellationException) throw error
            throw if (error is AdbException) error else AdbException("Unable to connect to ${endpoint.serial}", error)
        }
    }

    private suspend fun authenticate(activeTransport: AdbTransport, endpoint: AdbEndpoint): AdbDevice {
        var sentPublicKey = false
        var tlsNegotiated = false
        while (true) {
            val packet = AdbPacket.readFrom(activeTransport)
            when (packet.command) {
                A_CNXN -> {
                    if (activeTransport is TlsUpgradeTransport && !tlsNegotiated)
                        throw AdbAuthenticationException("Peer did not negotiate TLS")
                    if (packet.arg1 <= 0) throw AdbProtocolException("Invalid peer maxdata: ${packet.arg1}")
                    peerMaxData = minOf(packet.arg1, AdbPacket.MAX_DATA)
                    checksumRequired = packet.arg0 < AdbPacket.VERSION
                    return parseDevice(endpoint, packet.payload)
                }
                A_STLS -> {
                    if (activeTransport !is TlsUpgradeTransport || tlsNegotiated ||
                        packet.arg0 != AdbPacket.STLS_VERSION || packet.arg1 != 0 || packet.payload.isNotEmpty())
                        throw AdbProtocolException("Invalid STLS request")
                    sendPacket(AdbPacket(A_STLS,AdbPacket.STLS_VERSION,0))
                    activeTransport.upgrade()
                    tlsNegotiated = true
                }
                A_AUTH -> {
                    if (activeTransport is TlsUpgradeTransport)
                        throw AdbAuthenticationException("Wireless endpoint requested legacy authentication")
                    if (packet.arg0 != AdbPacket.AUTH_TOKEN) {
                        throw AdbAuthenticationException("Unsupported ADB authentication challenge")
                    }
                    mutableState.value = AdbConnectionState.Authorizing(endpoint)
                    if (!sentPublicKey) {
                        sendPacket(AdbPacket(A_AUTH, AdbPacket.AUTH_SIGNATURE, 0, keyProvider.sign(packet.payload)))
                        sentPublicKey = true
                    } else {
                        sendPacket(AdbPacket(A_AUTH, AdbPacket.AUTH_RSAPUBLICKEY, 0, keyProvider.encodedPublicKey()))
                    }
                }
                else -> throw AdbProtocolException("Expected CNXN or AUTH, got 0x${packet.command.toString(16)}")
            }
        }
    }

    override suspend fun disconnect() = lifecycleMutex.withLock { disconnectInternal() }

    private fun disconnectInternal() {
        closed.set(true)
        readerJob?.cancel()
        readerJob = null
        scope?.cancel()
        scope = null
        streams.values.forEach { it.remoteClosed() }
        streams.clear()
        transport?.close()
        transport = null
        peerMaxData = AdbPacket.MAX_DATA
        mutableState.value = AdbConnectionState.Disconnected
    }

    override suspend fun shell(command: String): AdbCommandResult = operationMutex.withLock {
        require('\u0000' !in command) { "Shell command must not contain NUL" }
        val channel = open("shell:$command")
        try {
            AdbCommandResult(channel.readAll())
        } finally {
            channel.close()
        }
    }

    override suspend fun push(source: InputStream, remotePath: String, mode: Int) = operationMutex.withLock {
        require(remotePath.startsWith('/')) { "Remote path must be absolute" }
        val channel = open("sync:")
        try {
            channel.writeSync("SEND", "$remotePath,$mode".toByteArray())
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                channel.writeSync("DATA", buffer.copyOf(count))
            }
            channel.writeSync("DONE", ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(Instant.now().epochSecond.toInt()).array(), payloadIsLength = false)
            val status = channel.readExactly(8)
            val id = status.copyOfRange(0, 4).toString(Charsets.US_ASCII)
            val length = ByteBuffer.wrap(status, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (id == "FAIL") {
                if (length !in 0..65536) throw AdbProtocolException("Invalid sync error size")
                throw AdbException(channel.readExactly(length).toString(Charsets.UTF_8))
            }
            if (id != "OKAY") throw AdbProtocolException("Unexpected sync response: $id")
        } finally {
            channel.close()
        }
    }

    override suspend fun pull(remotePath: String, destination: OutputStream) = operationMutex.withLock {
        require(remotePath.startsWith('/')) { "Remote path must be absolute" }
        val channel = open("sync:")
        try {
            channel.writeSync("RECV", remotePath.toByteArray())
            while (true) {
                val header = channel.readExactly(8)
                val id = header.copyOfRange(0, 4).toString(Charsets.US_ASCII)
                val length = ByteBuffer.wrap(header, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (length !in 0..65536) throw AdbProtocolException("Invalid sync payload length: $length")
                when (id) {
                    "DATA" -> destination.write(channel.readExactly(length))
                    "DONE" -> break
                    "FAIL" -> throw AdbException(channel.readExactly(length).toString(Charsets.UTF_8))
                    else -> throw AdbProtocolException("Unexpected sync response: $id")
                }
            }
            destination.flush()
        } finally {
            channel.close()
        }
    }

    override suspend fun open(service: String): AdbChannel {
        check(!closed.get() && mutableState.value is AdbConnectionState.Connected) { "ADB client is not connected" }
        require(service.isNotBlank() && '\u0000' !in service)
        check(streams.size < 16) { "Too many ADB streams" }
        val localId = nextLocalId.getAndIncrement()
        val stream = Stream(localId)
        streams[localId] = stream
        try {
            sendPacket(AdbPacket(A_OPEN, localId, 0, "$service\u0000".toByteArray()))
            stream.opened.await()
            return stream
        } catch (error: Throwable) {
            stream.close()
            throw error
        }
    }

    private suspend fun readLoop(activeTransport: AdbTransport) {
        try {
            while (true) {
                val packet = AdbPacket.readFrom(activeTransport)
                val stream = streams[packet.arg1]
                if (stream == null) {
                    // A cancelled OPEN may be acknowledged after the caller has gone away.
                    if (packet.command == A_OKAY || packet.command == A_WRTE)
                        sendPacket(AdbPacket(A_CLSE, packet.arg1, packet.arg0))
                    continue
                }
                when (packet.command) {
                    A_OKAY -> stream.markOpened(packet.arg0)
                    A_WRTE -> {
                        stream.receive(packet.arg0, packet.payload)
                    }
                    A_CLSE -> {
                        streams.remove(stream.localId)
                        stream.remoteClosed()
                        if (packet.arg0 != 0) sendPacket(AdbPacket(A_CLSE, stream.localId, packet.arg0))
                    }
                }
            }
        } catch (error: Throwable) {
            if (closed.get()) return
            streams.values.forEach { it.remoteClosed(error) }
            streams.clear()
            activeTransport.close()
            transport = null
            val current = mutableState.value
            if (!closed.get() && current is AdbConnectionState.Connected) {
                mutableState.value = AdbConnectionState.Failed(current.device.endpoint, error)
            }
        }
    }

    private suspend fun sendPacket(packet: AdbPacket) = writeMutex.withLock {
        val active = checkNotNull(transport) { "ADB client is not connected" }
        // If a write is interrupted halfway, the framing is no longer trustworthy.
        try {
            withTimeout(6000) { packet.writeTo(active, checksumRequired) }
        } catch (error: Throwable) {
            runCatching { active.close() }
            throw error
        }
    }

    override fun close() {
        disconnectInternal()
    }

    private inner class Stream(val localId: Int) : AdbChannel {
        val opened = CompletableDeferred<Unit>()
        private val incoming = Channel<ByteArray>(1)
        private val awaitingConsumption = AtomicBoolean(false)
        private val streamClosed = AtomicBoolean(false)
        private val sendWindow = Channel<Unit>(1)
        private val streamWriteMutex = Mutex()
        private val streamReadMutex = Mutex()
        @Volatile private var remoteId: Int = 0
        private var current = byteArrayOf()
        private var currentOffset = 0

        fun markOpened(id: Int) {
            if (streamClosed.get()) return
            if (id <= 0 || (remoteId != 0 && remoteId != id))
                throw AdbProtocolException("Unexpected remote stream id")
            remoteId = id
            if (!opened.isCompleted) opened.complete(Unit)
            if (sendWindow.trySend(Unit).isFailure && !streamClosed.get())
                throw AdbProtocolException("Unexpected ADB write credit")
        }

        fun receive(id: Int, bytes: ByteArray) {
            if (streamClosed.get()) return
            if (id != remoteId || !awaitingConsumption.compareAndSet(false, true))
                throw AdbProtocolException("Peer exceeded ADB receive credit")
            if (incoming.trySend(bytes).isFailure && !streamClosed.get())
                throw AdbProtocolException("ADB receive queue exceeded")
        }

        private suspend fun consumed() {
            if (!awaitingConsumption.compareAndSet(true, false)) return
            if (!streamClosed.get()) sendPacket(AdbPacket(A_OKAY, localId, remoteId))
        }

        fun remoteClosed(error: Throwable? = null) {
            streamClosed.set(true)
            if (!opened.isCompleted && error != null) opened.completeExceptionally(error)
            else if (!opened.isCompleted) opened.completeExceptionally(AdbException("ADB stream rejected"))
            incoming.close(error)
            sendWindow.close(error)
        }

        override suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int = streamReadMutex.withLock {
            require(offset >= 0 && length >= 0 && offset <= buffer.size - length)
            if (length == 0) return@withLock 0
            while (currentOffset >= current.size) {
                val result = incoming.receiveCatching()
                result.exceptionOrNull()?.let { throw it }
                current = result.getOrNull() ?: return@withLock -1
                currentOffset = 0
                if (current.isEmpty()) consumed()
            }
            val count = minOf(length, current.size - currentOffset)
            current.copyInto(buffer, offset, currentOffset, currentOffset + count)
            currentOffset += count
            if (currentOffset == current.size) { current = byteArrayOf(); currentOffset = 0; consumed() }
            count
        }

        override suspend fun write(buffer: ByteArray, offset: Int, length: Int) = streamWriteMutex.withLock {
            require(offset >= 0 && length >= 0 && offset <= buffer.size - length)
            var position = offset
            val end = offset + length
            while (position < end) {
                val count = minOf(peerMaxData, end - position)
                val credit = sendWindow.receiveCatching()
                credit.exceptionOrNull()?.let { throw it }
                credit.getOrNull() ?: throw AdbException("ADB stream closed while writing")
                sendPacket(AdbPacket(A_WRTE, localId, remoteId, buffer.copyOfRange(position, position + count)))
                position += count
            }
        }

        override fun close() {
            if (!streamClosed.compareAndSet(false, true)) return
            streams.remove(localId)
            if (remoteId != 0) scope?.launch { runCatching { sendPacket(AdbPacket(A_CLSE, localId, remoteId)) } }
            opened.cancel()
            incoming.cancel()
            sendWindow.cancel()
        }
    }

    companion object {
        private val CLIENT_BANNER = "host::features=shell_v2,cmd,stat_v2\u0000".toByteArray()

        fun factory(context: Context): AdbClient {
            val app = context.applicationContext
            val manager = app.getSystemService(Context.USB_SERVICE) as UsbManager
            return UsbAdbClient(FileAdbKeyProvider.create(app)) { TvUsbTransport(manager, it) }
        }
    }
}

private fun parseDevice(endpoint: AdbEndpoint, payload: ByteArray): AdbDevice {
    val banner = payload.toString(Charsets.UTF_8).trimEnd('\u0000')
    val properties = banner.substringAfter("::", "").split(';').mapNotNull { item ->
        val separator = item.indexOf('=')
        if (separator <= 0) null else item.substring(0, separator) to item.substring(separator + 1)
    }.toMap()
    return AdbDevice(endpoint, banner, properties)
}

private suspend fun AdbChannel.readAll(): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val count = read(buffer)
        if (count < 0) return output.toByteArray()
        if (count == 0 || output.size() > 2 * 1024 * 1024 - count) throw AdbProtocolException("Shell output limit")
        output.write(buffer, 0, count)
    }
}

private suspend fun AdbChannel.readExactly(length: Int): ByteArray {
    val result = ByteArray(length)
    var offset = 0
    while (offset < length) {
        val count = read(result, offset, length - offset)
        if (count <= 0) throw AdbProtocolException("Unexpected end of ADB stream")
        offset += count
    }
    return result
}

private suspend fun AdbChannel.writeSync(id: String, payload: ByteArray, payloadIsLength: Boolean = true) {
    require(id.length == 4)
    val header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        .put(id.toByteArray(Charsets.US_ASCII))
        .putInt(if (payloadIsLength) payload.size else ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).int)
        .array()
    write(header)
    if (payloadIsLength) write(payload)
}
