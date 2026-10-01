package com.eumeter.ui.reminder

import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.ReminderEditItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** The manager's copy carried onto a record that moved under it. */
class ReminderRebaseTest {

    private fun r(text: String, time: String? = null, armed: Boolean = true) = ReminderEditItem(
        text = text, armed = armed,
        schedule = if (time == null) AlarmEditItem(type = "none") else AlarmEditItem(type = "once", time = time),
    )
    private val blank = ReminderEditItem()

    @Test
    fun `an unmoved record leaves the copy alone`() {
        val base = listOf(r("water"))
        val mine = listOf(r("water"), blank)
        assertSame(mine, rebaseReminderItems(base, mine, base))
    }

    @Test
    fun `a reminder the record gained survives a half-made row`() {
        val base = listOf(r("water"))
        val mine = listOf(r("water"), r("call mom"))
        val theirs = listOf(r("water"), r("from the phone", "09:00"))
        assertEquals(
            listOf("water", "from the phone", "call mom"),
            rebaseReminderItems(base, mine, theirs).map { it.text },
        )
    }

    @Test
    fun `a blank row stays where it was, after the record's new row`() {
        val base = listOf(r("water"))
        val out = rebaseReminderItems(base, listOf(r("water"), blank), listOf(r("water"), r("phone")))
        assertEquals(listOf("water", "phone", ""), out.map { it.text })
    }

    @Test
    fun `a one-off that stood down elsewhere stays stood down`() {
        val base = listOf(r("bins", "07:00"), r("water"))
        val mine = listOf(r("bins", "07:00"), r("water", "18:00"))
        val theirs = listOf(r("bins", "07:00", armed = false), r("water"))
        val out = rebaseReminderItems(base, mine, theirs)
        assertEquals(listOf(false, true), out.map { it.armed })
        assertEquals("18:00", out[1].schedule.time)
        assertEquals(2, out.size)
    }

    @Test
    fun `a row removed elsewhere goes, a row removed here stays gone`() {
        val base = listOf(r("a"), r("b"), r("c"))
        val mine = listOf(r("a"), r("c"))                  // I removed b
        val theirs = listOf(r("b"), r("c"))                // they removed a
        assertEquals(listOf("c"), rebaseReminderItems(base, mine, theirs).map { it.text })
    }

    @Test
    fun `my own write coming back is not a second row`() {
        val base = listOf(r("a"))
        val mine = listOf(r("a"), r("b "))                 // typed, not yet trimmed
        val theirs = listOf(r("a"), r("b"), r("phone"))
        assertEquals(listOf("a", "b ", "phone"), rebaseReminderItems(base, mine, theirs).map { it.text })
    }

    @Test
    fun `both sides rewriting one row keeps both`() {
        val base = listOf(r("dentist"))
        val mine = listOf(r("dentist", "16:30"))
        val theirs = listOf(r("dentist appointment"))
        assertEquals(
            listOf("dentist appointment", "dentist"),
            rebaseReminderItems(base, mine, theirs).map { it.text },
        )
    }

    @Test
    fun `my order stands`() {
        val base = listOf(r("a"), r("b"))
        val mine = listOf(r("b"), r("a"))
        val theirs = listOf(r("a"), r("b"), r("c"))
        assertEquals(listOf("b", "a", "c"), rebaseReminderItems(base, mine, theirs).map { it.text })
    }
}
