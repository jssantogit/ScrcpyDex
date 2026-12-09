package com.scrcpydex.tv.adb

/** AOSP USB host framing: a packet-aligned non-empty transfer needs a short terminator. */
internal object UsbTransferPolicy {
    fun needsZlp(length: Int,maxPacketSize: Int): Boolean {
        require(length >= 0 && maxPacketSize > 0)
        return length > 0 && length % maxPacketSize == 0
    }
}
