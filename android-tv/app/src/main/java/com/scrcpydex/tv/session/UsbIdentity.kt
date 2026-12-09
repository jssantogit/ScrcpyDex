package com.scrcpydex.tv.session

/** Reconnect only to the exact previously authorized USB descriptor identity. In-memory only. */
internal data class UsbIdentity private constructor(val vendor: Int,val product: Int,val serial: String) {
    companion object {
        fun create(vendor: Int,product: Int,serial: String): UsbIdentity? =
            if (vendor !in 1..65535 || product !in 1..65535 || serial.isBlank() ||
                serial.length > 128 || serial.all { it == '0' } ||
                serial.equals("unknown",true)) null else UsbIdentity(vendor,product,serial)
    }
}
