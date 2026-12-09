package com.scrcpydex.tv.protocol

import java.nio.ByteBuffer
import kotlin.math.roundToInt

internal data class ContentRect(val left: Int, val top: Int, val width: Int, val height: Int) {
    fun position(x: Float, y: Float, remoteWidth: Int, remoteHeight: Int): Pair<Int,Int>? {
        if (!x.isFinite() || !y.isFinite() || width <= 0 || height <= 0 ||
            remoteWidth !in 1..65535 || remoteHeight !in 1..65535 ||
            x < left || y < top || x >= left+width || y >= top+height) return null
        return ((x-left)/width*remoteWidth).toInt().coerceIn(0,remoteWidth-1) to
            ((y-top)/height*remoteHeight).toInt().coerceIn(0,remoteHeight-1)
    }
    companion object {
        fun fit(width: Int, height: Int, remoteWidth: Int, remoteHeight: Int): ContentRect {
            require(width > 0 && height > 0 && remoteWidth > 0 && remoteHeight > 0)
            val scale = minOf(width.toDouble()/remoteWidth,height.toDouble()/remoteHeight)
            val w = (remoteWidth*scale).roundToInt().coerceIn(1,width)
            val h = (remoteHeight*scale).roundToInt().coerceIn(1,height)
            return ContentRect((width-w)/2,(height-h)/2,w,h)
        }
    }
}

/** scrcpy 5.0.1 ControlMessageReader. All protocol fields big-endian. */
internal object PointerProtocol {
    fun key(action: Int, code: Int, repeat: Int, meta: Int): ByteArray {
        require(action in 0..1 && code >= 0 && repeat >= 0)
        return ByteBuffer.allocate(14).put(0).put(action.toByte()).putInt(code)
            .putInt(repeat).putInt(meta).array()
    }
    fun touch(action: Int,x: Int,y: Int,w: Int,h: Int,pressure: Boolean,actionButton: Int,buttons: Int): ByteArray {
        require(action in 0..12 && w in 1..65535 && h in 1..65535 && x in 0 until w && y in 0 until h)
        // Mouse pointer id is -1; Android mouse button mask is transmitted without remapping.
        return ByteBuffer.allocate(32).put(2).put(action.toByte()).putLong(-1L)
            .putInt(x).putInt(y).putShort(w.toShort()).putShort(h.toShort())
            .putShort(if (pressure) (-1).toShort() else 0.toShort())
            .putInt(actionButton).putInt(buttons).array()
    }
    fun scroll(x: Int,y: Int,w: Int,h: Int,horizontal: Float,vertical: Float,buttons: Int): ByteArray {
        require(w in 1..65535 && h in 1..65535 && x in 0 until w && y in 0 until h)
        fun fixed(value: Float): Short {
            require(value.isFinite())
            return (value.coerceIn(-16f,16f)/16f*32768f).roundToInt().coerceIn(-32768,32767).toShort()
        }
        return ByteBuffer.allocate(21).put(3).putInt(x).putInt(y)
            .putShort(w.toShort()).putShort(h.toShort()).putShort(fixed(horizontal))
            .putShort(fixed(vertical)).putInt(buttons).array()
    }
}
