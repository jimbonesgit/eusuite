package com.eumeter.ui.reminder

import com.eumeter.common.FamilyClock
import com.eumeter.ui.data.reportEntryText
import com.eumeter.ui.data.saidEntry
import com.eumeter.ui.data.saidNote
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.time.ClockConfig
import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.ReminderEditItem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/**
 * WHAT A PERSON READS ABOUT A PAST REMINDER (Jim, 2026-12-20: "just zeros
 * and numbers and checkmarks from nowhere … it has NONE of the info i set").
 * The reminder's own words first, what came of it in words, never the number
 * kept for it nor the engine's stamp, anywhere an entry is listed.
 */
class ReminderHistoryTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val noon = 1_800_014_400_000L   // 2027/01/15, 12:00 UTC
    private val hour = 3_600_000L

    @Test fun `a row says the reminder's words and what came of it`() {
        assertEquals("Take the bins out · Done", reminderRowText("Take the bins out", 0, "✓ done 09:10"))
        assertEquals("Call Anna · Answered right away", reminderRowText("Call Anna", 12, "🔔 09:00 · seen 09:00"))
        assertEquals("Call Anna · Answered 12 min later", reminderRowText("Call Anna", 720, "🔔 09:00 · seen 09:12"))
        assertEquals("Call Anna · Answered 10 h later", reminderRowText("Call Anna", 35_120, "🔔 09:00"))
        assertEquals("Call Anna · Answered 3 days later", reminderRowText("Call Anna", 3 * 86_400L, "🔔 09:00"))
        assertEquals("Call Anna · Not answered", reminderRowText("Call Anna", null, "🔔 09:00"))
        assertEquals("written by hand: nothing is made up", "Call Anna", reminderRowText("Call Anna", null, "she rang"))
    }

    @Test fun `the seconds saved over a reminder's words are not shown as its words`() {
        assertEquals("Reminder · Done", reminderRowText("0", 0, "✓ done 09:10"))
        assertEquals("Reminder · Answered 10 h later", reminderRowText("35120", 35_120, "🔔 09:00"))
        assertEquals("a reminder that really says a number keeps it", "42 · Not answered", reminderRowText("42", null, "🔔 09:00"))
    }

    @Test fun `every list of entries says a reminder alike, and its note without the stamp`() {
        val e = PanelEntry(id = 1, metricId = 1, timestamp = noon, valueInt = 720, valueText = "Call Anna", note = "🔔 09:00 · seen 09:12\nno answer")
        assertEquals("Call Anna · Answered 12 min later", saidEntry(PanelInputType.REMINDER, e))
        assertEquals("Call Anna · Answered 12 min later", reportEntryText("REMINDER", e))
        assertEquals("no answer", saidNote(PanelInputType.REMINDER, e.note))
        assertNull(saidNote(PanelInputType.REMINDER, "🔔 09:00"))
        assertEquals("the other types keep their note whole", "🔔 mine", saidNote(PanelInputType.STRING, "🔔 mine"))
        assertNull("and their own rule", saidEntry(PanelInputType.STRING, e))
        assertEquals("1m 30s", saidEntry(PanelInputType.DURATION, PanelEntry(id = 1, metricId = 1, timestamp = noon, valueInt = 90)))
    }

    private fun f(at: Long, words: String, answered: Boolean = true, note: String = "", back: Boolean = false) =
        reminderFiringOf(at, words, if (answered) 0 else null, if (note.isBlank()) "🔔 09:00" else "🔔 09:00\n$note", "u$at", back)

    @Test fun `the history goes by day, and one that rang all day is one line`() {
        val rows = listOf(f(noon, "Drink water"), f(noon - hour, "Call Anna"), f(noon - 2 * hour, "Drink water", answered = false), f(noon - 3 * hour, "Drink water"),
            f(noon - 24 * hour, "Bins"), f(noon - 72 * hour, "Post"))
        val days = reminderDays(rows, noon + hour, utc)
        assertEquals(listOf("Today", "Yesterday"), days.map { it.title }.take(2))
        assertTrue(days[2].title, days[2].title.endsWith("2027/01/12"))
        assertEquals(listOf("Drink water", "Call Anna"), days[0].lines.map { it.words })
        assertEquals("3 times, 2 answered", days[0].lines[0].summary)
        assertFalse(days[0].lines[1].many)
    }

    @Test fun `what the person wrote on, or can bring back, keeps a line of its own`() {
        val rows = listOf(f(noon, "Drink water"), f(noon - 1, "Drink water", note = "two glasses"), f(noon - 2, "Drink water"), f(noon - 3, "Drink water", back = true), f(noon - 4, "Drink water"))
        assertEquals(listOf(3, 1, 1), reminderDays(rows, noon, utc).single().lines.map { it.firings.size })
    }

    // ---- what eutime and eucalendar do with it ---------------------------------

    private fun set(vararg words: String) = JSONObject().put("reminders", com.eumeter.ui.util.remindersToJson(words.map { ReminderEditItem(it) })).toString()
    private fun arr(config: String) = JSONObject(config).getJSONArray("reminders").toString()
    private fun said(config: String) = com.eumeter.ui.util.parseReminderEditItems(config).map { it.text }

    @Test fun `a change made here never drops one made elsewhere meanwhile`() {
        val began = set("Bins", "Post")
        assertEquals(setOf("Bins on Monday", "Post", "Call Anna"), said(ClockConfig.withReminderSet(set("Bins", "Post", "Call Anna"), arr(began), arr(set("Bins on Monday", "Post")))).toSet())
    }

    @Test fun `a reminder is found by its words when the set has moved`() {
        val c = set("New", "Bins", "Post")
        assertEquals(1, ClockConfig.reminderAt(c, 0, "Bins")); assertEquals(2, ClockConfig.reminderAt(c, 2, null))
        assertNull(ClockConfig.reminderAt(c, 0, "Gone")); assertNull(ClockConfig.reminderAt(c, 9, null))
    }

    @Test fun `later moves the one time and keeps the words`() {
        val to = noon + 5 * hour
        val one = ReminderEditItem("Call Anna", armed = false, schedule = AlarmEditItem(type = "once", time = "09:00", date = "2027-01-15"), link = "eu://eumessages/thread/1").remindedAt(to, noon)
        assertEquals("Call Anna", one.text); assertEquals("eu://eumessages/thread/1", one.link); assertTrue(one.armed)
        val next = com.eumeter.ui.time.parseReminders(JSONObject().put("reminders", com.eumeter.ui.util.remindersToJson(listOf(one))).toString()).single().nextAt(noon)
        assertEquals(to, next)
    }

    @Test fun `later on one that repeats adds a time and keeps the repeat`() {
        val to = noon + 5 * hour
        val one = ReminderEditItem("Water plants", schedule = AlarmEditItem(type = "daily", time = "09:00")).remindedAt(to, noon)
        assertTrue(one.allSchedules.any { it.type == "daily" }); assertTrue(one.allSchedules.any { it.type == "once" })
    }

    @Test fun `every moment offered for later is still to come`() {
        for (shown in listOf(null, noon - 30 * hour, noon, noon + 30 * hour)) for ((label, to) in laterChoices(shown, noon, hidden = false)) assertTrue(label, to > noon)
    }

    @Test fun `the family's words for it survive the way there and back`() {
        val act = FamilyClock.RemindersAct("m", "done", index = 2, text = "Bins", entry = "e1")
        assertEquals(act, FamilyClock.RemindersAct.parse(act.toJson()))
        assertNull("a note needs its entry", FamilyClock.RemindersAct.parse(FamilyClock.RemindersAct("m", "note", text = "x").toJson()))
        assertNull(FamilyClock.RemindersAct.parse(FamilyClock.RemindersAct("m", "set", base = "[]", items = "not json").toJson()))
        assertNull(FamilyClock.RemindersAct.parse("""{"uid":"m","do":"wipe"}"""))
        val page = ClockConfig.remindersPage("m", "House", set("Bins"), listOf(FamilyClock.Happened("e1", noon, "Bins", null, "🔔 09:00"), FamilyClock.Happened("e2", noon, "Post", 0)))
        assertEquals(page, FamilyClock.RemindersPage.parse(page.toJson()))
        assertNull("silence is not a page", FamilyClock.RemindersPage.parse("""{"ok":true}"""))
    }
}
