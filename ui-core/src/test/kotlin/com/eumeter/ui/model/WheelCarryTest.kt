package com.eumeter.ui.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The time wheel's carry arithmetic.
 *
 * Every case here is a real edit someone makes to a recorded time, and an
 * off-by-one in any of them silently records the wrong moment — the kind of
 * bug nobody notices until the data is already wrong.
 */
class WheelCarryTest {

    /** THE ASKED-FOR CASE: scroll past 8:59 and land on 9:00. */
    @Test
    fun `scrolling one past the last minute carries into the next hour`() {
        // 60 minutes, currently :59, landed one row beyond the real range.
        val r = WheelCarry.settle(rawIndex = 60 + 60, size = 60, selected = 59, carry = true)
        assertEquals(WheelCarry.Result.Carry(1), r)
    }

    /** And the other way: below :00 goes back an hour. */
    @Test
    fun `scrolling one before the first minute carries back an hour`() {
        // Landing on the last row of the lap BELOW the real range = :59.
        val r = WheelCarry.settle(rawIndex = 59, size = 60, selected = 0, carry = true)
        assertEquals(WheelCarry.Result.Carry(-1), r)
    }

    /** A carry reports the DISTANCE TRAVELLED, not the difference in face
     *  value — :58 to :01 across the boundary is +3, never -57. */
    @Test
    fun `a carry measures distance travelled, not face value`() {
        val r = WheelCarry.settle(rawIndex = 60 + 61, size = 60, selected = 58, carry = true)
        assertEquals(WheelCarry.Result.Carry(3), r)
    }

    @Test
    fun `a carry backwards across the boundary measures distance too`() {
        // From :01 down to :58 of the previous hour = -3.
        val r = WheelCarry.settle(rawIndex = 58, size = 60, selected = 1, carry = true)
        assertEquals(WheelCarry.Result.Carry(-3), r)
    }

    /** Ordinary movement inside the range is not a carry. */
    @Test
    fun `staying inside the range is a plain value`() {
        val r = WheelCarry.settle(rawIndex = 60 + 30, size = 60, selected = 15, carry = true)
        assertEquals(WheelCarry.Result.Value(30), r)
    }

    @Test
    fun `landing where you started reports nothing`() {
        val r = WheelCarry.settle(rawIndex = 60 + 15, size = 60, selected = 15, carry = true)
        assertEquals(WheelCarry.Result.None, r)
    }

    /** Hours wrap into days by exactly the same rule. */
    @Test
    fun `hours carry past midnight`() {
        val r = WheelCarry.settle(rawIndex = 24 + 24, size = 24, selected = 23, carry = true)
        assertEquals(WheelCarry.Result.Carry(1), r)
    }

    /** DATE COLUMNS MUST NOT ROLL. A day wheel that rolls into the next
     *  month, while the month wheel beside it still shows the old month, is
     *  a picker arguing with itself. */
    @Test
    fun `non-carrying columns clamp instead of rolling`() {
        val r = WheelCarry.settle(rawIndex = 40, size = 31, selected = 5, carry = false)
        assertEquals(WheelCarry.Result.Value(30), r)
    }

    @Test
    fun `non-carrying columns report nothing when unchanged`() {
        val r = WheelCarry.settle(rawIndex = 5, size = 31, selected = 5, carry = false)
        assertEquals(WheelCarry.Result.None, r)
    }

    /** A carrying wheel's home position is the middle lap, so there is room
     *  to scroll off either end. */
    @Test
    fun `a carrying wheel sits in the middle lap`() {
        assertEquals(60 + 30, WheelCarry.indexOf(30, 60, carry = true))
        assertEquals(30, WheelCarry.indexOf(30, 60, carry = false))
    }

    /** A full lap in either direction is a whole unit, not zero. */
    @Test
    fun `a full lap carries the whole unit`() {
        val up = WheelCarry.settle(rawIndex = 60 + 60 + 30, size = 60, selected = 30, carry = true)
        assertEquals(WheelCarry.Result.Carry(60), up)
        val down = WheelCarry.settle(rawIndex = 30, size = 60, selected = 30, carry = true)
        assertEquals(WheelCarry.Result.Carry(-60), down)
    }

    @Test
    fun `a zero-size column is inert`() {
        assertEquals(WheelCarry.Result.None, WheelCarry.settle(0, 0, 0, carry = true))
    }
}
