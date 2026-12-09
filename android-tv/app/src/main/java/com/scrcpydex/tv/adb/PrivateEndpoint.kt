package com.scrcpydex.tv.adb

/** Explicit numeric RFC1918 IPv4 only. Never connect to arbitrary DNS or public endpoints. */
internal object PrivateEndpoint {
    fun valid(host: String,port: Int): Boolean {
        if (port !in 1024..65535 || port == 5555) return false
        val parts = host.split('.')
        if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 ||
                it.any { char -> char !in '0'..'9' } || (it.length > 1 && it.startsWith('0')) }) return false
        val values = parts.map { it.toIntOrNull() ?: return false }
        if (values.any { it !in 0..255 } || values.last() in listOf(0,255)) return false
        return values[0] == 10 || (values[0] == 172 && values[1] in 16..31) ||
            (values[0] == 192 && values[1] == 168)
    }
    fun validCode(code: String): Boolean = code.length == 6 && code.all { it in '0'..'9' }
}
