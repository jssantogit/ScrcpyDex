package com.scrcpydex.tv.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.scrcpydex.tv.protocol.GamepadReport
import com.scrcpydex.tv.protocol.Uhid

/** Main-thread owner. Sends ordered reports; overload is handled by session cancellation. */
internal class GamepadInput(private val send: (ByteArray) -> Boolean) {
    private data class Pad(
        val id: Int, var buttons: Int = 0, var lx: Float = 0f, var ly: Float = 0f,
        var rx: Float = 0f, var ry: Float = 0f, var lt: Float = 0f, var rt: Float = 0f,
        var keyHat: Int = 0, var hatX: Int = 0, var hatY: Int = 0,
        var last: ByteArray? = null
    )
    private val pads = mutableMapOf<Int, Pad>()
    private fun isGamepad(device: InputDevice): Boolean =
        device.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            device.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK

    private fun get(device: InputDevice): Pad? {
        if (!isGamepad(device) || device.isVirtual) return null
        pads[device.id]?.let { return it }
        val id = (10..17).firstOrNull { candidate -> pads.values.none { it.id == candidate } } ?: return null
        val pad = Pad(id)
        if (!send(Uhid.create(id, 0, 0, "ScrcpyDeX Gamepad", GamepadReport.descriptor))) return null
        pads[device.id] = pad
        report(pad)
        return pad
    }

    private fun report(pad: Pad) {
        val x = if (pad.keyHat and 4 != 0) -1 else if (pad.keyHat and 8 != 0) 1 else pad.hatX
        val y = if (pad.keyHat and 1 != 0) -1 else if (pad.keyHat and 2 != 0) 1 else pad.hatY
        val bytes = GamepadReport.encode(pad.lx,pad.ly,pad.rx,pad.ry,pad.lt,pad.rt,pad.buttons,x,y)
        if (pad.last?.contentEquals(bytes) == true) return
        if (send(Uhid.input(pad.id, bytes))) pad.last = bytes
    }

    fun key(event: KeyEvent): Boolean {
        val device = event.device ?: return false
        if (!isGamepad(device) || event.action !in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) return false
        val bit = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> GamepadReport.SOUTH
            KeyEvent.KEYCODE_BUTTON_B -> GamepadReport.EAST
            KeyEvent.KEYCODE_BUTTON_X -> GamepadReport.WEST
            KeyEvent.KEYCODE_BUTTON_Y -> GamepadReport.NORTH
            KeyEvent.KEYCODE_BUTTON_L1 -> GamepadReport.L1
            KeyEvent.KEYCODE_BUTTON_R1 -> GamepadReport.R1
            KeyEvent.KEYCODE_BUTTON_SELECT -> GamepadReport.BACK
            KeyEvent.KEYCODE_BUTTON_START -> GamepadReport.START
            KeyEvent.KEYCODE_BUTTON_MODE -> GamepadReport.GUIDE
            KeyEvent.KEYCODE_BUTTON_THUMBL -> GamepadReport.L3
            KeyEvent.KEYCODE_BUTTON_THUMBR -> GamepadReport.R3
            else -> 0
        }
        val hat = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> 1
            KeyEvent.KEYCODE_DPAD_DOWN -> 2
            KeyEvent.KEYCODE_DPAD_LEFT -> 4
            KeyEvent.KEYCODE_DPAD_RIGHT -> 8
            else -> 0
        }
        if (bit == 0 && hat == 0 && event.keyCode !in listOf(KeyEvent.KEYCODE_BUTTON_L2,KeyEvent.KEYCODE_BUTTON_R2)) return false
        val pad = get(device) ?: return false
        val down = event.action == KeyEvent.ACTION_DOWN
        if (bit != 0) pad.buttons = if (down) pad.buttons or bit else pad.buttons and bit.inv()
        if (hat != 0) pad.keyHat = if (down) pad.keyHat or hat else pad.keyHat and hat.inv()
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_L2) pad.lt = if (down) 1f else 0f
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_R2) pad.rt = if (down) 1f else 0f
        report(pad)
        return true
    }

    fun motion(event: MotionEvent): Boolean {
        val device = event.device ?: return false
        if (event.actionMasked != MotionEvent.ACTION_MOVE || !event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false
        val pad = get(device) ?: return false
        fun axis(vararg axes: Int, trigger: Boolean = false): Float {
            val range = axes.asSequence().mapNotNull { axis -> device.getMotionRange(axis, event.source) }.firstOrNull() ?: return 0f
            val raw = event.getAxisValue(range.axis)
            if (!raw.isFinite() || range.max <= range.min) return 0f
            if (trigger) return ((raw - range.min) / (range.max - range.min)).coerceIn(0f,1f)
            if (kotlin.math.abs(raw) <= range.flat) return 0f
            return if (raw < 0 && range.min < 0) (raw / -range.min).coerceIn(-1f,1f)
                else if (range.max > 0) (raw / range.max).coerceIn(-1f,1f) else 0f
        }
        pad.lx = axis(MotionEvent.AXIS_X); pad.ly = axis(MotionEvent.AXIS_Y)
        pad.rx = axis(MotionEvent.AXIS_Z,MotionEvent.AXIS_RX)
        pad.ry = axis(MotionEvent.AXIS_RZ,MotionEvent.AXIS_RY)
        if (device.getMotionRange(MotionEvent.AXIS_LTRIGGER,event.source) != null ||
            device.getMotionRange(MotionEvent.AXIS_BRAKE,event.source) != null)
            pad.lt = axis(MotionEvent.AXIS_LTRIGGER,MotionEvent.AXIS_BRAKE,trigger=true)
        if (device.getMotionRange(MotionEvent.AXIS_RTRIGGER,event.source) != null ||
            device.getMotionRange(MotionEvent.AXIS_GAS,event.source) != null)
            pad.rt = axis(MotionEvent.AXIS_RTRIGGER,MotionEvent.AXIS_GAS,trigger=true)
        pad.hatX = axis(MotionEvent.AXIS_HAT_X).let { if (it < -.5f) -1 else if (it > .5f) 1 else 0 }
        pad.hatY = axis(MotionEvent.AXIS_HAT_Y).let { if (it < -.5f) -1 else if (it > .5f) 1 else 0 }
        report(pad)
        return true
    }

    fun remove(deviceId: Int) {
        val pad = pads.remove(deviceId) ?: return
        send(Uhid.input(pad.id,GamepadReport.encode()))
        send(Uhid.destroy(pad.id))
    }
    fun releaseAll() { pads.keys.toList().forEach { remove(it) } }
}
