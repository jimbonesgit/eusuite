package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The readable files in the record folder lost their long dashes on
 * 2026-12-22. These hold the three promises made with that change: both forms
 * are one file to the backup, a file is rewritten once and then settles, and a
 * device on an older build and one on this build never rewrite each other in
 * turns. Every record here is made up.
 */
class RecordProseTest {
    private val d = "\u2014"

    // ── the same made-up record, as an older build drew it and as it is drawn now ──

    private fun session(old: Boolean, note: String = "slept badly") = buildString {
        appendLine(if (old) "# Lab $d session" else RecordProse.sessionHeading("Lab"))
        appendLine()
        appendLine("2026/12/20 10:00  \u2192  2026/12/20 10:30  \u00b7  30.0 min")
        appendLine()
        appendLine("## entries")
        appendLine("- 2026/12/20 10:05 \u00b7 mood: 7" + (if (old) "  $d  $note" else RecordProse.noteTail(note)) + " (recorded by ab12cd34)")
        appendLine("- 2026/12/20 10:06 \u00b7 coffee: 2")
        appendLine()
        appendLine("## captures")
        appendLine("- 2026/12/20 10:07 \u00b7 pulse 4" + if (old) "  $d  calm" else RecordProse.noteTail("calm"))
        appendLine("- 2026/12/20 10:08 \u00b7 audio a.m4a (0:12)" + if (old) "  $d  a thought" else RecordProse.noteTail("a thought"))
    }

    private fun outside(old: Boolean) = buildString {
        appendLine(if (old) "# Lab $d outside sessions" else RecordProse.outsideSessionsHeading("Lab"))
        appendLine()
        appendLine("Recorded in this room while no session ran.")
        appendLine("- 2026/12/20 12:00 \u00b7 pulse 2" + if (old) "  $d  tired" else RecordProse.noteTail("tired"))
    }

    private fun allNotes(old: Boolean) = buildString {
        appendLine(if (old) "# quick notes $d all together" else RecordProse.QUICK_NOTES_HEADING)
        appendLine()
        appendLine("1 notes here \u00b7 written by install ab12cd34")
        appendLine()
        appendLine("---")
        appendLine("## 2026/12/20 09:00")
        appendLine()
        appendLine("buy bread")
    }

    private fun roomNotes(old: Boolean) = buildString {
        appendLine(if (old) "# Lab $d quick notes, all together" else RecordProse.roomQuickNotesHeading("Lab"))
        appendLine()
        appendLine("1 note(s) \u00b7 this room's own copy \u00b7 written by install ab12cd34")
    }

    private fun textLog(old: Boolean, note: String = "at the desk") = buildString {
        appendLine("---")
        appendLine("metric: Doing")
        appendLine("type: Text")
        appendLine("---")
        appendLine()
        appendLine("## 2026-12-20")
        appendLine("- 09:15 reading" + if (old) " $d $note" else RecordProse.noteTail(note))
        appendLine("- 08:00 two lines\n  of text" + if (old) " $d $note" else RecordProse.noteTail(note))
    }

    private val kinds: List<(Boolean) -> String> =
        listOf({ o -> session(o) }, ::outside, ::allNotes, ::roomNotes, { o -> textLog(o) })

    @Test fun `what is written now holds no long dash`() {
        kinds.forEach { assertFalse(it(false), d in it(false)) }
        assertEquals("", RecordProse.noteTail(null))
        assertEquals("", RecordProse.noteTail("  "))
        assertEquals(", note: calm", RecordProse.noteTail("calm"))
    }

    @Test fun `the older form and today's are one file`() {
        kinds.forEach { k ->
            assertTrue(RecordProse.isOurs(k(true)))
            assertTrue(RecordProse.isOurs(k(false)))
            assertEquals(k(false), RecordProse.inTodaysWords(k(true)))
            // today's form is a fixed point
            assertEquals(k(false), RecordProse.inTodaysWords(k(false)))
            assertTrue(RecordProse.sameButForDash(k(true), k(false), wroteThisBefore = true))
        }
    }

    @Test fun `a room named with a colon or a dash keeps its name`() {
        val old = "# Work $d home: Tuesdays $d session\n\nx\n"
        assertEquals("# Work $d home: Tuesdays: session\n\nx\n", RecordProse.inTodaysWords(old))
    }

    @Test fun `a real change is still a change`() {
        assertFalse(RecordProse.sameButForDash(session(true, "slept badly"), session(false, "slept well"), true))
        assertFalse(RecordProse.sameButForDash(textLog(true, "at the desk"), textLog(false, "on the train"), true))
        // an entry more
        assertFalse(RecordProse.sameButForDash(session(true), session(false) + "- 2026/12/20 10:09 \u00b7 hue #FF000000\n", true))
    }

    @Test fun `other files are never held back`() {
        // a note's own document: front matter without a type line
        val noteOld = "---\nmetric: Diary\nupdated: 2026-12-20\n---\n\nrain $d all day\n"
        val noteNew = "---\nmetric: Diary\nupdated: 2026-12-20\n---\n\nrain, note: all day\n"
        assertFalse(RecordProse.isOurs(noteNew))
        assertFalse(RecordProse.sameButForDash(noteOld, noteNew, true))
        // one quick note's file, the record itself, a table
        listOf("buy bread $d and milk\n", "{\"entries\":[]}", "timestamp,value\n1,2\n").forEach {
            assertFalse(RecordProse.isOurs(it))
        }
    }

    // ── the backup's decision for one file, as BackupUseCase.writeTextFile takes it ──

    /** One device: what it last wrote of each file (its manifest), and whether it draws the older form. */
    private class Device(val old: Boolean) {
        var wrote: String? = null
        var writes = 0

        /** One backup of the file whose made-up record renders to [render] on this device; [verify] = a run that reads every file. */
        fun backup(disk: String?, render: (Boolean) -> String, verify: Boolean = false): String {
            val content = render(old)
            val wroteThisBefore = wrote == content
            if (disk != null && wroteThisBefore && !verify) return disk             // the list says it is written
            if (disk != null) {
                val same = disk == content ||
                    (!old && RecordProse.sameButForDash(disk, content, wroteThisBefore))  // the older build has no such rule
                if (same) { wrote = content; return disk }
            }
            wrote = content; writes++
            return content
        }
    }

    @Test fun `a file is rewritten once and a second backup changes nothing`() {
        kinds.forEach { k ->
            val phone = Device(old = false)
            var disk: String? = k(true)                       // written before the change
            disk = phone.backup(disk, k)
            assertEquals(k(false), disk); assertEquals(1, phone.writes)
            repeat(3) { disk = phone.backup(disk, k, verify = it == 1) }
            assertEquals(k(false), disk); assertEquals(1, phone.writes)
        }
    }

    @Test fun `two devices on this build write the same bytes and do not rewrite each other`() {
        kinds.forEach { k ->
            val a = Device(false); val b = Device(false)
            var disk: String? = k(true)
            disk = a.backup(disk, k)
            val afterA = disk
            disk = b.backup(disk, k, verify = true)
            disk = a.backup(disk, k, verify = true)
            assertEquals(afterA, disk)
            assertEquals(1, a.writes); assertEquals(0, b.writes)
            // and from nothing, each alone draws the same file
            assertEquals(Device(false).backup(null, k), Device(false).backup(null, k))
        }
    }

    @Test fun `an older build and this one never take turns`() {
        kinds.forEach { k ->
            val newer = Device(old = false); val older = Device(old = true)
            var disk: String? = older.backup(null, k)         // the older build wrote it first
            disk = newer.backup(disk, k)                      // rewritten once, today's words
            assertEquals(k(false), disk)
            // ordinary runs: the older build trusts its list and leaves the file
            disk = older.backup(disk, k)
            assertEquals(k(false), disk)
            // a run of the older build that reads every file puts its dash back, once…
            disk = older.backup(disk, k, verify = true)
            assertEquals(k(true), disk)
            // …and from there nobody writes, whoever runs, however thoroughly
            val n = newer.writes; val o = older.writes
            repeat(4) {
                disk = newer.backup(disk, k, verify = it % 2 == 0)
                disk = older.backup(disk, k, verify = it % 2 == 1)
            }
            assertEquals(k(true), disk)
            assertEquals(n, newer.writes); assertEquals(o, older.writes)
        }
    }

    @Test fun `what the record says next is written whole, in today's words`() {
        val newer = Device(false); val older = Device(true)
        val before = { o: Boolean -> session(o, "slept badly") }
        val after = { o: Boolean -> session(o, "slept well") }
        var disk: String? = older.backup(null, before)
        disk = newer.backup(disk, before)
        disk = older.backup(disk, before, verify = true)      // the dash is back
        disk = newer.backup(disk, before, verify = true)      // left alone
        assertEquals(before(true), disk)
        disk = newer.backup(disk, after)                      // the note changed
        assertEquals(after(false), disk)
    }
}
