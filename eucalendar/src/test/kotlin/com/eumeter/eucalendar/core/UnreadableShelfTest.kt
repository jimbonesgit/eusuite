package com.eumeter.eucalendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * A CALENDAR FILE THAT CANNOT BE READ IS NEVER WRITTEN OVER (2026-12-13). It
 * used to read as an empty calendar like any other, so the next event added
 * was saved as the whole calendar and everything the file still held was gone.
 * And a reminder further off than the stretch planned is still planned for.
 * Made-up events only, in a temporary folder.
 */
class UnreadableShelfTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun dir(): File = Files.createTempDirectory("eucalendar-unreadable").toFile()
    private val mine = Shelf.Cal("own-1", "Mine", Shelf.Kind.OWN, 0)
    private fun event(uid: String, date: String, reminder: Int? = null) =
        Event(uid, "Made-up $uid", start = EvTime(LocalDate.parse(date), LocalTime.of(9, 0), "Europe/Paris", "Europe/Paris"), reminderMin = reminder)

    @Test fun aFileThatIsNotACalendarReadsAsUnreadableAndIsNotWrittenOver() {
        val shelf = Shelf(dir())
        shelf.write(mine, listOf(event("a", "2026-12-20"), event("b", "2026-12-21")))
        // the file is damaged (half of it gone, from the front): no longer a calendar
        val damaged = "D:20261220T090000\r\nSUMMARY:Made-up a\r\nsomething that is not a calendar any more\r\n"
        shelf.file("own-1").writeText(damaged)

        val read = shelf.read("own-1")
        assertTrue(read.unreadable)
        assertTrue(read.events.isEmpty())
        try { shelf.write(mine, listOf(event("new", "2026-12-25"))); fail("written over a file that could not be read") }
        catch (e: Shelf.Unreadable) { assertTrue(e.message!!.contains("own-1.ics")) }
        assertEquals(damaged, shelf.file("own-1").readText())
    }

    @Test fun aFileTheDiskWillNotGiveIsUnreadableToo() {
        val shelf = Shelf(dir())
        shelf.write(mine, listOf(event("a", "2026-12-20")))
        // a folder where the file should be: reading it fails, as a disk that refuses does
        shelf.file("own-1").delete(); shelf.file("own-1").mkdirs()
        assertTrue(shelf.read("own-1").unreadable)
        try { shelf.write(mine, emptyList()); fail("written over") } catch (e: Shelf.Unreadable) { }
    }

    @Test fun noFileAnEmptyFileAndARealCalendarAreAsBefore() {
        val shelf = Shelf(dir())
        assertFalse(shelf.read("own-1").unreadable)                         // none yet
        shelf.write(mine, emptyList())
        assertFalse(shelf.read("own-1").unreadable)                         // a calendar with no events
        shelf.file("own-1").writeText("")
        assertFalse(shelf.read("own-1").unreadable)                         // nothing in it: nothing to lose
        shelf.write(mine, listOf(event("a", "2026-12-20")))
        assertEquals(listOf("a"), shelf.read("own-1").events.map { it.uid })
        // a calendar some of whose events cannot be read is still a calendar
        shelf.file("own-1").writeText("BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:x\r\nSUMMARY:no start\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n")
        assertFalse(shelf.read("own-1").unreadable)
        assertEquals(1, shelf.read("own-1").skipped)
        // …and the event that cannot be read is still in the file after the next save (it used to be gone from it)
        val read = shelf.read("own-1")
        shelf.write(mine, read.events + event("b", "2026-12-21"), read.other)
        val text = shelf.file("own-1").readText()
        assertTrue(text.contains("UID:x") && text.contains("SUMMARY:no start"))
        val again = shelf.read("own-1")
        assertEquals(listOf("b"), again.events.map { it.uid }); assertEquals(1, again.skipped)
        shelf.write(mine, again.events, again.other)
        assertEquals("kept once, not once more each save", 1, Regex("UID:x").findAll(shelf.file("own-1").readText()).count())
    }

    @Test fun removedItIsSetAsideNeverDeleted() {
        val shelf = Shelf(dir())
        File(shelf.dir, "cal").mkdirs()
        shelf.file("own-1").writeText("not a calendar")
        shelf.delete("own-1")
        assertFalse(shelf.file("own-1").exists())
        assertEquals("not a calendar", shelf.asideOf("own-1").readText())
        // and it is not found again as a calendar
        assertTrue(shelf.load().calendars.none { it.id == "own-1" && shelf.read(it.id).unreadable })
        // a readable one is deleted as ever
        shelf.write(mine.copy(id = "own-2"), emptyList()); shelf.delete("own-2")
        assertFalse(shelf.file("own-2").exists()); assertFalse(shelf.asideOf("own-2").exists())
    }

    @Test fun anIndexThatCannotBeReadIsCopiedAsideBeforeItIsWrittenAnew() {
        val shelf = Shelf(dir())
        shelf.save(Shelf.State(listOf(mine.copy(name = "Garden")), Shelf.Settings(weekStart = "SUN")))
        val index = File(shelf.dir, "calendars.json")
        index.writeText("{ this is not json")
        val state = shelf.load()
        assertEquals("MON", state.settings.weekStart)                       // read as none, as before
        shelf.save(state)                                                    // the next change writes it anew
        assertEquals("{ this is not json", File(shelf.dir, "calendars.json.unreadable").readText())
    }

    // ── a reminder further off than the stretch planned ──

    private val day = 86_400_000L
    private fun ms(s: String) = Instant.parse(s).toEpochMilli()

    @Test fun aReminderMonthsAheadIsStillReachedByTheWakes() {
        val now = ms("2026-12-13T12:00:00Z")
        val cals = listOf("own-1" to listOf(event("far", "2027-04-10", reminder = 30)))      // 09:00 Paris = 07:00Z, reminder 06:30Z
        val due = ms("2027-04-10T06:30:00Z")
        assertTrue(ReminderPlan.between("own-1", cals[0].second, now, now + 62 * day, paris).isEmpty())
        // woken again and again, each time planning from where it is, the phone arrives at the reminder itself
        var t = now; var wakes = 0
        while (true) {
            val next = ReminderPlan.nextWake(cals, t, 62 * day, paris)
            assertNotNull("nothing armed at " + Instant.ofEpochMilli(t), next)
            assertTrue(next!! > t)
            wakes++
            if (ReminderPlan.between("own-1", cals[0].second, t, next, paris).any { it.at == due }) { assertEquals(due, next); break }
            assertTrue("never arrives", wakes < 10)
            t = next
        }
        assertTrue(wakes in 2..3)
    }

    @Test fun nothingToRemindOfArmsNothingAndTheNextOneIsItsOwnMoment() {
        val now = ms("2026-12-13T12:00:00Z")
        assertNull(ReminderPlan.nextWake(listOf("own-1" to listOf(event("plain", "2027-04-10"))), now, 62 * day, paris))
        assertNull(ReminderPlan.nextWake(emptyList(), now, 62 * day, paris))
        val soon = listOf("own-1" to listOf(event("soon", "2026-12-20", reminder = 10), event("far", "2027-04-10", reminder = 30)))
        assertEquals(ms("2026-12-20T07:50:00Z"), ReminderPlan.nextWake(soon, now, 62 * day, paris))
    }

    @Test fun aReminderFoundLateIsShownOnlyWhileItsEventIsNotOver() {
        val start = ms("2026-12-14T08:00:00Z")
        fun due(endMs: Long) = ReminderPlan.Due(start - 600_000L, "Made-up", start, endMs, false, "own-1", "u", "")
        assertTrue(ReminderPlan.stillWorthShowing(due(start + 3_600_000L), start + 1_800_000L))       // still going
        assertFalse(ReminderPlan.stillWorthShowing(due(start + 3_600_000L), start + 4 * 3_600_000L))  // the computer woke hours after
        assertTrue(ReminderPlan.stillWorthShowing(due(start), start + 5 * 60_000L))                   // no length: a short grace
        assertFalse(ReminderPlan.stillWorthShowing(due(start), start + 20 * 60_000L))
    }
}
