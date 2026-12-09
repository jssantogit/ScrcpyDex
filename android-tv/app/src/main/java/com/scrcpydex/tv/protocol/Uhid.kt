package com.scrcpydex.tv.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** scrcpy v5.0.1 ControlMessageReader: message fields are big-endian. */
internal object Uhid {
    fun create(id: Int, vendor: Int, product: Int, name: String, descriptor: ByteArray): ByteArray {
        require(id in 1..65535 && vendor in 0..65535 && product in 0..65535)
        val encoded = name.toByteArray(Charsets.UTF_8)
        require(encoded.size in 1..127 && descriptor.size in 1..4096)
        return ByteBuffer.allocate(10 + encoded.size + descriptor.size)
            .put(12.toByte()).putShort(id.toShort()).putShort(vendor.toShort())
            .putShort(product.toShort()).put(encoded.size.toByte()).put(encoded)
            .putShort(descriptor.size.toShort()).put(descriptor).array()
    }
    fun input(id: Int, report: ByteArray): ByteArray {
        require(id in 1..65535 && report.size in 1..4096)
        return ByteBuffer.allocate(5 + report.size).put(13.toByte())
            .putShort(id.toShort()).putShort(report.size.toShort()).put(report).array()
    }
    fun destroy(id: Int): ByteArray {
        require(id in 1..65535)
        return ByteBuffer.allocate(3).put(14.toByte()).putShort(id.toShort()).array()
    }
}

/*
 * HID report descriptor and button layout adapted from Genymobile scrcpy v5.0.1
 * app/src/hid/hid_gamepad.c (Apache License 2.0).
 * https://github.com/Genymobile/scrcpy/blob/v5.0.1/app/src/hid/hid_gamepad.c
 * Modified: Kotlin representation and normalized Android-axis input.
 */
internal object GamepadReport {
    val descriptor: ByteArray get() = intArrayOf(
        0x05,0x01,0x09,0x05,0xA1,0x01,0xA1,0x00,
        0x05,0x01,0x09,0x30,0x09,0x31,0x09,0x33,0x09,0x34,
        0x15,0x00,0x27,0xFF,0xFF,0x00,0x00,0x75,0x10,0x95,0x04,0x81,0x02,
        0x05,0x01,0x09,0x32,0x09,0x35,0x15,0x00,0x26,0xFF,0x7F,
        0x75,0x10,0x95,0x02,0x81,0x02,
        0x05,0x09,0x19,0x01,0x29,0x10,0x15,0x00,0x25,0x01,
        0x95,0x10,0x75,0x01,0x81,0x02,
        0x05,0x01,0x09,0x39,0x15,0x01,0x25,0x08,0x75,0x04,
        0x95,0x01,0x81,0x42,0xC0,0xC0
    ).map { it.toByte() }.toByteArray()

    const val SOUTH = 0x0001
    const val EAST = 0x0002
    const val WEST = 0x0008
    const val NORTH = 0x0010
    const val L1 = 0x0040
    const val R1 = 0x0080
    const val BACK = 0x0400
    const val START = 0x0800
    const val GUIDE = 0x1000
    const val L3 = 0x2000
    const val R3 = 0x4000

    fun hat(x: Int, y: Int): Int {
        require(x in -1..1 && y in -1..1)
        return when {
            y < 0 -> if (x < 0) 8 else if (x > 0) 2 else 1
            y > 0 -> if (x < 0) 6 else if (x > 0) 4 else 5
            x < 0 -> 7
            x > 0 -> 3
            else -> 0
        }
    }

    private fun axis(value: Float): Short {
        require(value.isFinite())
        val v = value.coerceIn(-1f, 1f)
        return (32768 + (v * if (v < 0) 32768 else 32767).toInt()).toShort()
    }
    private fun trigger(value: Float): Short {
        require(value.isFinite())
        return (value.coerceIn(0f, 1f) * 32767).toInt().toShort()
    }
    fun encode(lx: Float = 0f, ly: Float = 0f, rx: Float = 0f, ry: Float = 0f,
        lt: Float = 0f, rt: Float = 0f, buttons: Int = 0, dpadX: Int = 0, dpadY: Int = 0): ByteArray {
        require(buttons in 0..65535)
        return ByteBuffer.allocate(15).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(axis(lx)).putShort(axis(ly)).putShort(axis(rx)).putShort(axis(ry))
            .putShort(trigger(lt)).putShort(trigger(rt)).putShort(buttons.toShort())
            .put(hat(dpadX, dpadY).toByte()).array()
    }
}
