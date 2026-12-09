package com.scrcpydex.tv.session

import android.content.Context
import com.scrcpydex.tv.dex.RecoveryStore
import android.view.Surface
import com.scrcpydex.tv.dex.DexActivation
import com.scrcpydex.tv.protocol.*
import com.scrcpydex.tv.video.SurfaceDecoder
import ernest.ascrcpy.adb.AdbClient
import ernest.ascrcpy.adb.AdbChannel
import ernest.ascrcpy.adb.AdbException
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.selects.onTimeout
import java.nio.ByteBuffer

/** Owns one remote session. The caller owns and closes the authenticated ADB client. */
internal class DexSession(private val client: AdbClient, private val context: Context) {
    private val assets = context.assets
    private data class Frame(val header: StreamHeader, val payload: ByteArray? = null)

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun run(surface: Surface, profile: StreamProfile, controls: Channel<ByteArray>, onGeometry: (Int, Int) -> Unit, onMetrics: (StreamStats) -> Unit, onStatus: (String) -> Unit) = coroutineScope {
        val store = withTimeout(5000) { RecoveryStore.forDevice(context,client) }
        val activator = DexActivation(client, this, store)
        var process: AdbChannel? = null
        var video: AdbChannel? = null
        var audio: AdbChannel? = null
        var control: AdbChannel? = null
        val metrics = SessionMetrics()
        val clock = AudioClock()
        val scid = SecureRandom().nextInt(Int.MAX_VALUE - 1) + 1
        try {
            onStatus("Ativando Samsung DeX…")
            val id = withTimeout(40_000) {
                assets.open("scrcpydex-server.jar").use { activator.start(it) }
            }
            onStatus("Configurando resolução do DeX…")
            withTimeout(5000) {
                val output = client.shell(ServerCommand.displaySize(id,profile) + " && wm size -d " + id + " && echo SCRCPYDEX_SIZE_OK").text()
                check(output.trimEnd().lineSequence().lastOrNull() == "SCRCPYDEX_SIZE_OK" &&
                    output.contains(profile.maxSize.toString() + "x" + (profile.maxSize*9/16))) { "Não foi possível confirmar a resolução do DeX" }
            }
            onStatus("DeX display " + id + "; iniciando servidor…")
            val jar = assets.open("scrcpy-server-v5.0.1").use { it.readBytes() }
            check(jar.size == 733930)
            val digest = MessageDigest.getInstance("SHA-256").digest(jar)
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            check(digest == SERVER_HASH) { "Servidor scrcpy adulterado ou inválido" }
            withTimeout(30_000) {
                jar.inputStream().use { client.push(it, ServerCommand.PATH) }
                val remote = client.shell("sha256sum " + ServerCommand.PATH).text().trim().substringBefore(' ')
                check(remote == SERVER_HASH) { "SHA-256 remoto não confere" }
            }
            val shell = withTimeout(5_000) {
                client.open("shell:" + ServerCommand.launch(scid, id, profile.copy(control = true)))
            }
            process = shell
            val serverLog = launch(Dispatchers.IO) {
                val buffer = ByteArray(2048)
                while (shell.read(buffer) >= 0) { ensureActive() }
                throw IOException("Servidor scrcpy encerrou")
            }
            val watchActivator = launch {
                activator.ended.await()
                throw IOException("Ativador DeX encerrou")
            }
            val v = withTimeout(12_000) { openSocket(scid) }
            video = v
            // Server accepts all enabled sockets before sending device/codec metadata.
            val a = if (profile.audio) withTimeout(12_000) { openSocket(scid) } else null
            audio = a
            val c = withTimeout(12_000) { openSocket(scid) }
            control = c
            val controlWriter = launch(Dispatchers.IO) {
                for (message in controls) c.write(message)
            }
            val controlReader = launch(Dispatchers.IO) {
                val source = WireSource { b, o, n -> c.read(b, o, n) }
                while (isActive) {
                    when (val type = source.exact(1)[0].toInt() and 255) {
                        0 -> {
                            val size = ByteBuffer.wrap(source.exact(4)).int
                            check(size in 0..262139)
                            source.exact(size) // Clipboard intentionally not exposed in this client.
                        }
                        1 -> source.exact(8)
                        2 -> {
                            val meta = ByteBuffer.wrap(source.exact(4))
                            meta.short
                            val size = meta.short.toInt() and 65535
                            source.exact(size) // Output reports (rumble/LED) are not implemented yet.
                        }
                        else -> throw IOException("Unsupported device message " + type)
                    }
                }
            }
            val source = WireSource { b, o, n -> v.read(b, o, n) }
            val codec = withTimeout(12_000) {
                StreamProtocol.firstSocket(source)
                StreamProtocol.videoCodec(source)
            }
            val audioJob = a?.let { channel ->
                launch(Dispatchers.IO) {
                    RawAudio.play(WireSource { b, o, n -> channel.read(b, o, n) },clock) { size -> metrics.audioBytes(size) }
                }
            }
            val frames = Channel<Frame>(1)
            val receive = launch(Dispatchers.IO) {
                try {
                    while (isActive) {
                        val header = StreamProtocol.readHeader(source, true)
                        val payload = (header as? StreamHeader.Media)?.let { source.exact(it.size) }
                        if (payload != null) metrics.videoBytes(payload.size)
                        frames.send(Frame(header, payload))
                    }
                } finally {
                    frames.close()
                }
            }
            // A single decoder worker owns MediaCodec. Periodic draining also presents
            // the last frame when the remote display becomes static.
            withContext(Dispatchers.IO) {
                SurfaceDecoder(surface,clock).use { decoder ->
                    var configured = false
                    var rendered = false
                    var firstFrameDeadline = System.nanoTime() + 15_000_000_000L
                    var previousRendered = 0L
                    while (isActive) {
                        val frame = select<Frame?> {
                            frames.onReceiveCatching { it.getOrThrow() }
                            onTimeout(10) { null }
                        }
                        if (frame != null) {
                            when (val header = frame.header) {
                                is StreamHeader.Session -> {
                                    decoder.configure(codec, header)
                                    metrics.decoder(decoder.codecName)
                                    previousRendered = 0L
                                    firstFrameDeadline = System.nanoTime() + 15_000_000_000L
                                    onGeometry(header.width, header.height)
                                    rendered = false
                                    configured = true
                                    onStatus("DeX " + header.width + "x" + header.height + " — aguardando imagem")
                                }
                                is StreamHeader.Media -> {
                                    check(configured) { "Quadro antes do cabeçalho de sessão" }
                                    decoder.submit(header, checkNotNull(frame.payload))
                                }
                            }
                        }
                        if (configured) {
                            decoder.drain()
                            val delta = decoder.renderedFrames - previousRendered
                            if (delta > 0) metrics.frames(delta)
                            previousRendered = decoder.renderedFrames
                        }
                        metrics.snapshot(clock.skewMs())?.let(onMetrics)
                        if (!rendered && System.nanoTime() >= firstFrameDeadline)
                            throw IOException("Nenhuma imagem DeX em 15 segundos")
                        if (configured && decoder.renderedFrames > 0 && !rendered) {
                            rendered = true
                            onStatus("DeX conectado")
                        }
                    }
                }
            }
            controlWriter.cancelAndJoin()
            controlReader.cancelAndJoin()
            receive.cancelAndJoin()
            audioJob?.cancelAndJoin()
            watchActivator.cancelAndJoin()
            serverLog.cancelAndJoin()
        } finally {
            // Close streams first to unblock their workers and terminate the owned server.
            runCatching { control?.close() }
            runCatching { audio?.close() }
            runCatching { video?.close() }
            runCatching { process?.close() }
            runCatching { activator.stop() }
        }
    }

    private suspend fun openSocket(scid: Int): AdbChannel {
        while (currentCoroutineContext().isActive) {
            try {
                return client.open(ServerCommand.socket(scid))
            } catch (e: AdbException) {
                delay(100)
            }
        }
        throw CancellationException()
    }

    companion object {
        private const val SERVER_HASH = "764eb6f79811d5211fe9df341120882ba9994c7a61b897d7bf3fb662e53bc536"
    }
}
