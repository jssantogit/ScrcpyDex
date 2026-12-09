package com.scrcpydex.tv.protocol

import org.junit.Assert.*
import org.junit.Test

class UhidTest {
    @Test fun neutralReport() {
        assertArrayEquals(byteArrayOf(0,-128,0,-128,0,-128,0,-128,0,0,0,0,0,0,0), GamepadReport.encode())
    }
    @Test fun endpointsAndButtons() {
        assertArrayEquals(byteArrayOf(0,0,-1,-1,0,-128,0,-128,-1,127,0,0,1,8,2),
            GamepadReport.encode(lx=-1f,ly=1f,lt=1f,buttons=GamepadReport.SOUTH or GamepadReport.START,dpadX=1,dpadY=-1))
    }
    @Test fun hatValues() {
        assertEquals(listOf(8,1,2,7,0,3,6,5,4), (-1..1).flatMap { y -> (-1..1).map { x -> GamepadReport.hat(x,y) } })
    }
    @Test fun controlMessageLayout() {
        assertArrayEquals(byteArrayOf(12,0,7,0,1,0,2,1,65,0,2,5,6), Uhid.create(7,1,2,"A",byteArrayOf(5,6)))
        assertArrayEquals(byteArrayOf(13,0,7,0,2,4,5), Uhid.input(7,byteArrayOf(4,5)))
        assertArrayEquals(byteArrayOf(14,0,7), Uhid.destroy(7))
    }
    @Test fun rejectInvalidData() {
        assertThrows(IllegalArgumentException::class.java) { GamepadReport.encode(lx=Float.NaN) }
        assertThrows(IllegalArgumentException::class.java) { Uhid.create(0,1,2,"A",byteArrayOf(5)) }
    }
}
