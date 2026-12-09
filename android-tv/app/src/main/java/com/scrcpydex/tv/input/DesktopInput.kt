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
                buttons = if (event.actionMasked == MotionEvent.ACTION_CANCEL) 0 else event.buttonState
                send(PointerProtocol.touch(event.actionMasked,x,y,remoteWidth,remoteHeight,
                    buttons != 0,event.actionButton,buttons))
            }
            else -> return false
        }
        return true
    }
    fun releaseAll() {
        keys.toMap().forEach { (code,meta) -> send(PointerProtocol.key(1,code,0,meta)) }
        keys.clear()
        if (buttons != 0) last?.let { (x,y) ->
            send(PointerProtocol.touch(MotionEvent.ACTION_CANCEL,x,y,remoteWidth,remoteHeight,false,0,0))
        }
        buttons = 0
    }
}
