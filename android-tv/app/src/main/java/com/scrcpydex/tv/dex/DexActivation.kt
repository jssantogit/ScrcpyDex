package com.scrcpydex.tv.dex

import ernest.ascrcpy.adb.AdbClient
import ernest.ascrcpy.adb.AdbChannel
import java.io.Closeable
import java.io.InputStream
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.*

/** Recognizes the exact success token emitted by the shared helper, not generic Desktop displays. */
internal object DexMarker {
    private val pattern = Regex("^DEX_ACTIVATED_DISPLAY_ID=([0-9]+)$")
    fun id(line: String): Int? = pattern.matchEntire(line.trim())?.groupValues?.get(1)
        ?.toIntOrNull()?.takeIf { it > 0 }
}

/** Caller must have an exclusive DeX session on the target. No broad pkill or global disconnect. */
internal class DexActivation(private val client: AdbClient, private val scope: CoroutineScope, private val store: RecoveryStore) : Closeable {
    companion object {
        const val PATH = "/data/local/tmp/scrcpydex-tv-activator.jar"
        private const val MAX_LINE = 8192
    }
    private val processName = "scrcpydex.tv." + UUID.randomUUID().toString().replace("-", "")
    @Volatile private var processId: Int? = null
    private var shell: AdbChannel? = null
    private var reader: Job? = null
    private val ready = CompletableDeferred<Int>()
    private var started = false
    val ended = CompletableDeferred<Unit>()

    suspend fun start(helper: InputStream): Int {
        check(!started)
        started = true
        try {
            store.recover(client)
            // The shared helper checks existing displays itself, so refuse to start over an active
            // ScrcpyDeX display. This guard is best effort; callers must avoid concurrent hosts.
            val displays = client.shell("dumpsys display").text()
            check(displays.isNotBlank() && !displays.contains("ScrcpyDeX", ignoreCase = true)) {
                "Existing ScrcpyDeX display or unavailable display inventory"
            }
            client.push(helper, PATH)
            val channel = client.open("shell:" + OwnedProcess.launch(processName, PATH))
            shell = channel
            reader = scope.launch(Dispatchers.IO) {
                try {
                    val buffer = ByteArray(2048)
                    val line = StringBuilder()
                    while (isActive) {
                        val count = channel.read(buffer)
                        if (count < 0) break
                        if (count !in 1..buffer.size) throw IOException("Invalid activator read")
                        for (i in 0 until count) {
                            val c = (buffer[i].toInt() and 255).toChar()
                            if (c == '\n') {
                                OwnedProcess.pid(line.toString())?.let { pid ->
                                    if (processId == null) {
                                        processId = pid
                                        store.remember(OwnedRecord(processName,pid))
                                    }
                                }
                                DexMarker.id(line.toString())?.let { ready.complete(it) }
                                line.setLength(0)
                            } else {
                                if (line.length >= MAX_LINE) throw IOException("Activator line too long")
                                line.append(c)
                            }
                        }
                    }
                    if (!ready.isCompleted) ready.completeExceptionally(IOException("Activator exited before DeX ready"))
                } catch (e: CancellationException) {
                    ready.cancel(e)
                    throw e
                } catch (e: Exception) {
                    ready.completeExceptionally(e)
                } finally {
                    ended.complete(Unit)
                }
            }
            return withTimeout(25_000) { ready.await() }.also {
                check(!ended.isCompleted && processId != null) { "Activator exited or PID unavailable" }
            }
        } catch (e: Throwable) {
            stop()
            throw e
        }
    }

    suspend fun stop() {
        // A named, PID-verified process is the only remote process we may signal.
        // On a detached cable the best-effort command fails and the shell is still closed.
        try {
            val pid = processId
            if (pid != null) withContext(NonCancellable) {
                withTimeoutOrNull(4000) {
                    runCatching { store.finish(client,OwnedRecord(processName,pid)) }
                }
            }
        } finally {
            close()
        }
    }

    override fun close() {
        // Closing the owned shell terminates the helper; its shutdown hook handles Samsung cleanup.
        // Verify physical teardown before production, as shell closure is not proof of remote exit.
        shell?.close()
        shell = null
        reader?.cancel()
        reader = null
        ready.cancel()
        ended.complete(Unit)
    }
}
