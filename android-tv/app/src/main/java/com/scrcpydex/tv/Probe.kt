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
        val channel = client.open("shell:" + command)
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
            return output.toString(Charsets.UTF_8.name()).trim()
        } finally {
            channel.close()
        }
    }
}
