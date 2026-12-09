package com.scrcpydex.tv.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.scrcpydex.tv.protocol.ContentRect
import com.scrcpydex.tv.protocol.PointerProtocol

/** Main-thread owner. Keyboard and pointer use scrcpy SDK injection on the DeX display. */
internal class DesktopInput(private val send: (ByteArray) -> Boolean) {
    private val keys = mutableMapOf<Int,Int>()
    private var last: Pair<Int,Int>? = null
    private var buttons = 0
    private var remoteWidth = 0
    private var remoteHeight = 0
    fun geometry(width: Int,height: Int) {
        if (remoteWidth != width || remoteHeight != height) {
            releaseAll()
            remoteWidth = width
            remoteHeight = height
            last = null
        }
    }
    fun key(event: KeyEvent): Boolean {
        val device = event.device ?: return false
        if (device.isVirtual || device.keyboardType != InputDevice.KEYBOARD_TYPE_ALPHABETIC ||
            !event.isFromSource(InputDevice.SOURCE_KEYBOARD) ||
            event.action !in 0..1 ||
            event.keyCode in listOf(KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_HOME,KeyEvent.KEYCODE_POWER,
                KeyEvent.KEYCODE_VOLUME_UP,KeyEvent.KEYCODE_VOLUME_DOWN,KeyEvent.KEYCODE_VOLUME_MUTE)) return false
        if (event.action == KeyEvent.ACTION_DOWN) keys[event.keyCode] = event.metaState
        else keys.remove(event.keyCode)
        send(PointerProtocol.key(event.action,event.keyCode,event.repeatCount,event.metaState))
        return true
    }
    fun motion(event: MotionEvent, rect: ContentRect): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_MOUSE) || remoteWidth <= 0 || remoteHeight <= 0) return false
        val pos = rect.position(event.x,event.y,remoteWidth,remoteHeight)
            ?: if (buttons != 0 && last != null) last!! else return false
        last = pos
        val (x,y) = pos
        when (event.actionMasked) {
            MotionEvent.ACTION_SCROLL -> {
                val h = event.getAxisValue(MotionEvent.AXIS_HSCROLL)
                val v = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                if (h.isFinite() && v.isFinite())
                    send(PointerProtocol.scroll(x,y,remoteWidth,remoteHeight,h,v,buttons))
            }
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_MOVE,
            MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE,
            MotionEvent.ACTION_CANCEL -> {
                val previous = buttons
                val next = if (event.actionMasked == MotionEvent.ACTION_CANCEL) 0 else event.buttonState
                val released = previous and next.inv()
                val pressed = next and previous.inv()
                // scrcpy generates Android BUTTON_PRESS/RELEASE itself from DOWN/UP.
                // Deduplicate Android's paired DOWN/BUTTON_PRESS and UP/BUTTON_RELEASE.
                var current = previous
                for (bit in listOf(1,2,4,8,16)) {
                    if (released and bit != 0) {
                        current = current and bit.inv()
                        send(PointerProtocol.touch(MotionEvent.ACTION_UP,x,y,remoteWidth,remoteHeight,current != 0,bit,current))
                    }
                    if (pressed and bit != 0) {
                        current = current or bit
                        send(PointerProtocol.touch(MotionEvent.ACTION_DOWN,x,y,remoteWidth,remoteHeight,true,bit,current))
                    }
                }
                buttons = next
                if (event.actionMasked == MotionEvent.ACTION_MOVE || event.actionMasked == MotionEvent.ACTION_HOVER_MOVE)
                    send(PointerProtocol.touch(if (buttons == 0) MotionEvent.ACTION_HOVER_MOVE else MotionEvent.ACTION_MOVE,
                        x,y,remoteWidth,remoteHeight,buttons != 0,0,buttons))
            }
            else -> return false
        }
        return true
    }
    fun releaseAll() {
        keys.toMap().forEach { (code,meta) -> send(PointerProtocol.key(1,code,0,meta)) }
        keys.clear()
        if (buttons != 0) last?.let { (x,y) ->
            var current = buttons
            for (bit in listOf(1,2,4,8,16)) if (current and bit != 0) {
                current = current and bit.inv()
                send(PointerProtocol.touch(MotionEvent.ACTION_UP,x,y,remoteWidth,remoteHeight,current != 0,bit,current))
            }
        }
        buttons = 0
    }
}
