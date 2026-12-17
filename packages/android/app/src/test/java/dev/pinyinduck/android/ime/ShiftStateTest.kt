package dev.pinyinduck.android.ime

import org.junit.Assert.assertEquals
import org.junit.Test

/** Shift and caps lock as a phone keyboard has them (#100). */
class ShiftStateTest {
    private val off = ShiftState()
    private val on = ShiftState(shift = true)
    private val caps = ShiftState(shift = true, capsLock = true)

    @Test
    fun aTapWhenOffTurnsShiftOn() {
        assertEquals(on, off.tapped(sinceLastTapMillis = null))
        assertEquals(on, off.tapped(sinceLastTapMillis = 50))
    }

    @Test
    fun aSlowSecondTapTurnsShiftOff() {
        assertEquals(off, on.tapped(sinceLastTapMillis = ShiftState.DOUBLE_TAP_MILLIS + 1))
        assertEquals(off, on.tapped(sinceLastTapMillis = null))
    }

    @Test
    fun aQuickSecondTapIsCapsLock() {
        assertEquals(caps, on.tapped(sinceLastTapMillis = ShiftState.DOUBLE_TAP_MILLIS))
        assertEquals(caps, on.tapped(sinceLastTapMillis = 80))
    }

    @Test
    fun aTapInCapsLockTurnsItOff() {
        assertEquals(off, caps.tapped(sinceLastTapMillis = 50))
        assertEquals(off, caps.tapped(sinceLastTapMillis = null))
    }

    @Test
    fun aLetterEndsOneShotShiftButNotCapsLock() {
        assertEquals(off, on.afterLetter())
        assertEquals(caps, caps.afterLetter())
        assertEquals(off, off.afterLetter())
    }
}
