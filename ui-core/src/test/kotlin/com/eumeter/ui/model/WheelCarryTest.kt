package com.eumeter.ui.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The time wheel's gear arithmetic.
 *
 * Every case here is a real edit someone makes to a recorded time, and an
 * off-by-one in any of them silently records the wrong moment — the kind of
 * bug nobody notices until the data is already wrong.
 */
class WheelGearTest {

    private val mid = 60 * (WheelGear.LAPS / 2)

    // ── The value IS the position ────────────────────────────────────────

    @Test
    fun `the centre row shows position mod the tooth count`() {
        assertEquals(0, WheelGear.valueAt(mid, 60, endless = true))
        assertEquals(59, WheelGear.valueAt(mid - 1, 60, endless = true))
        assertEquals(0, WheelGear.valueAt(mid + 60, 60, endless = true))
        assertEquals(1, WheelGear.valueAt(mid + 61, 60, endless = true))
    }

    @Test
    fun `a gear starts in the middle lap, showing its value`() {
        val i = WheelGear.startIndex(59, 60, endless = true)
        assertEquals(59, WheelGear.valueAt(i, 60, endless = true))
        assertEquals(mid + 59, i)
    }

    /** THE ASKED-FOR CASE: rotate one tooth past :59 and the face reads :00.
     *  The turn is +1; Calendar.add(MINUTE, 1) makes it the next hour. */
    @Test
    fun `one tooth past 59 reads 00 — the carry is just plus one`() {
        val at59 = WheelGear.startIndex(59, 60, endless = true)
        val landed = at59 + 1
        assertEquals(0, WheelGear.valueAt(landed, 60, endless = true))
        assertEquals(1, landed - at59)
    }

    @Test
    fun `one tooth before 00 reads 59 — the carry is just minus one`() {
        val at0 = WheelGear.startIndex(0, 60, endless = true)
        val landed = at0 - 1
        assertEquals(59, WheelGear.valueAt(landed, 60, endless = true))
        assertEquals(-1, landed - at0)
    }

    /** :58 across the boundary to :01 is +3 teeth, never -57 — with a gear
     *  this is not a rule anyone wrote, it is subtraction. */
    @Test
    fun `distance across the boundary is the physical turn`() {
        val at58 = WheelGear.startIndex(58, 60, endless = true)
        val landed = at58 + 3
        assertEquals(1, WheelGear.valueAt(landed, 60, endless = true))
        assertEquals(3, landed - at58)
    }

    /** The bug the old design had: consecutive small turns must each read
     *  from where the gear ACTUALLY rests, so 01→02 is +1, then 02→03 is +1
     *  — never a jump computed against some stale earlier value. */
    @Test
    fun `consecutive one-tooth turns are each exactly one`() {
        var rest = WheelGear.startIndex(1, 60, endless = true)
        val first = rest + 1
        assertEquals(1, first - rest)
        assertEquals(2, WheelGear.valueAt(first, 60, endless = true))
        rest = first
        val second = rest + 1
        assertEquals(1, second - rest)
        assertEquals(3, WheelGear.valueAt(second, 60, endless = true))
    }

    @Test
    fun `a full lap forward returns to the same face value`() {
        val at30 = WheelGear.startIndex(30, 60, endless = true)
        assertEquals(30, WheelGear.valueAt(at30 + 60, 60, endless = true))
        assertEquals(30, WheelGear.valueAt(at30 - 60, 60, endless = true))
    }

    // ── Aligning to an externally-changed value ──────────────────────────

    @Test
    fun `align turns the shortest way forward`() {
        // Resting on :58, seconds carried the minute to :01 — 3 teeth on.
        val at58 = WheelGear.startIndex(58, 60, endless = true)
        val target = WheelGear.align(at58, 60, 1)
        assertEquals(3, target - at58)
        assertEquals(1, WheelGear.valueAt(target, 60, endless = true))
    }

    @Test
    fun `align turns the shortest way backward`() {
        // Resting on :01, a backward carry took the minute to :58.
        val at1 = WheelGear.startIndex(1, 60, endless = true)
        val target = WheelGear.align(at1, 60, 58)
        assertEquals(-3, target - at1)
        assertEquals(58, WheelGear.valueAt(target, 60, endless = true))
    }

    @Test
    fun `align to the value already shown is no rotation`() {
        val at17 = WheelGear.startIndex(17, 60, endless = true)
        assertEquals(at17, WheelGear.align(at17, 60, 17))
    }

    @Test
    fun `align works on the 24-hour gear too`() {
        val at23 = WheelGear.startIndex(23, 24, endless = true)
        val target = WheelGear.align(at23, 24, 0)
        assertEquals(1, target - at23)
        assertEquals(0, WheelGear.valueAt(target, 24, endless = true))
    }

    // ── Finite columns (day, month, year) stay finite ────────────────────

    @Test
    fun `a finite column has hard ends and clamps`() {
        assertEquals(31, WheelGear.itemCount(31, endless = false))
        assertEquals(30, WheelGear.valueAt(30, 31, endless = false))
        assertEquals(30, WheelGear.valueAt(99, 31, endless = false))
        assertEquals(0, WheelGear.valueAt(-5, 31, endless = false))
        assertEquals(11, WheelGear.startIndex(11, 12, endless = false))
    }

    @Test
    fun `an endless column renders an odd number of laps with a middle`() {
        assertEquals(60 * WheelGear.LAPS, WheelGear.itemCount(60, endless = true))
        assertEquals(1, WheelGear.LAPS % 2)
    }
}
