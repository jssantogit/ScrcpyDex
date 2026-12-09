package com.scrcpydex.tv

import ernest.ascrcpy.adb.AdbClient
import java.io.ByteArrayOutputStream

internal object Probe {
    const val LIMIT = 256 * 1024
    val commands = listOf(
        "Modelo" to "getprop ro.product.model",
        "Fabricante" to "getprop ro.product.manufacturer",
        "Android" to "getprop ro.build.version.release",
        "ABI" to "getprop ro.product.cpu.abilist"
    )
    suspend fun readProperty(client: AdbClient, command: String): String {
        require(commands.any { it.second == command })
        val channel = client.open("shell:" + command + " && printf '\\nSCRCPYDEX_PROBE_OK\\n'")
        try {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val count = channel.read(buffer)
                if (count < 0) break
                check(count in 1..buffer.size) { "Leitura inválida" }
                check(output.size() <= LIMIT - count) { "Resposta excedeu o limite" }
                output.write(buffer, 0, count)
            }
            return parseProperty(output.toString(Charsets.UTF_8.name()))
        } finally {
            channel.close()
        }
    }
    internal fun parseProperty(output: String): String {
        val lines = output.trimEnd().lines()
        check(lines.lastOrNull() == "SCRCPYDEX_PROBE_OK") { "Shell não confirmou conclusão" }
        val value = lines.dropLast(1).joinToString("\n").trim()
        check(value.isNotEmpty()) { "Propriedade vazia" }
        check(value.length <= 4096) { "Propriedade inválida" }
        return value
    }
}
