package com.eumeter.app.domain.usecase

import com.eumeter.common.UseRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * THE PHONE READS EVERY DEVICE'S SEALED MESSAGE ROWS AND COUNTS A MESSAGE ONCE (FamilyUseSealed), so its figures
 * are the computer's for the days that are sealed. A made-up folder in memory: no record is read.
 */
class FamilyUseSealedTest {
    private val day = java.time.Instant.parse("2026-11-18T10:00:00Z").toEpochMilli()
    private fun arrival(app: String, at: Long) = UseRows.Row("arrival", app, at, at, 60, "Europe/Paris")

    /** path → text; folders are what the paths imply. */
    private class Made(val files: MutableMap<String, String> = LinkedHashMap()) : FamilyUseSealed.Folder {
        var lists = 0; var reads = 0
        var broken: String? = null
        override fun children(id: String?): List<FamilyUseSealed.Child> {
            lists++
            val under = if (id == null) "" else "$id/"
            return files.keys.filter { it.startsWith(under) }.map { it.removePrefix(under).substringBefore('/') }.distinct()
                .map { name -> FamilyUseSealed.Child(under + name, name, dir = files.keys.any { it.startsWith("$under$name/") }) }
        }
        override fun read(id: String): String? { reads++; return if (id == broken) null else files[id] }
    }

    private fun made() = Made().apply {
        files["messages-use/phone1/2026-11-17.csv"] = UseRows.file(listOf(arrival("com.whatsapp", day - 86_400_000)))
        files["messages-use/phone1/2026-11-18.csv"] = UseRows.file(listOf(arrival("com.whatsapp", day), arrival("org.thoughtcrime.securesms", day + 3_600_000)))
        files["messages-use/desk1/2026-11-18.csv"] = UseRows.file(listOf(arrival("com.whatsapp", day + 3_000), arrival("org.telegram.messenger", day + 7_200_000)))
        files["messages-use/desk1/notes.txt"] = "not a day"
        files["clock-use/desk1/2026-11-18.csv"] = UseRows.file(listOf(UseRows.Row("stopwatch", "", day, day + 60_000, 60, null, 60)))
        files["data.json"] = "{}"
    }

    @Test fun everyWritersDaysAreReadAndAMessageOnBothIsOne() {
        val f = made()
        val sealed = FamilyUseSealed.Reader(f, UseRows.MESSAGES) { 0L }.byWriter(null)
        assertEquals(setOf("phone1", "desk1"), sealed.keys); assertEquals(3, sealed["phone1"]!!.size)
        // the phone's live rows are its sealed days again, and today's, not yet in any file
        val today = arrival("com.whatsapp", day + 2 * 86_400_000)
        val live = sealed["phone1"]!! + today
        val shown = FamilyUseSealed.shown(UseRows.MESSAGES, "phone1", live, sealed)
        assertEquals("yesterday's, the one on both, Signal on the phone, Telegram on the computer, today's", 5, shown.size)
        assertEquals(1, shown.count { it.subject == "org.telegram.messenger" })
        assertEquals("what the computer makes of the same files, with today's", UseRows.folded(UseRows.MESSAGES, sealed).size + 1, shown.size)
        // eumessages on the phone switched off or gone: the sealed days still stand, as on the computer
        assertEquals(UseRows.folded(UseRows.MESSAGES, sealed), FamilyUseSealed.shown(UseRows.MESSAGES, "phone1", emptyList(), sealed))
        // a phone that has sealed nothing yet
        assertEquals(2, FamilyUseSealed.shown(UseRows.MESSAGES, "phone2", listOf(arrival("com.whatsapp", day + 1_000)), mapOf("desk1" to sealed["desk1"]!!)).size)
    }

    @Test fun aSealedFileIsReadOnceAndTheFoldersListedOnlyNowAndThen() {
        val f = made(); var clock = 0L
        val r = FamilyUseSealed.Reader(f, UseRows.MESSAGES) { clock }
        r.byWriter(null); val lists = f.lists; val reads = f.reads
        assertEquals(3, reads)
        r.byWriter(null); r.byWriter("2026-11-18")
        assertEquals(lists, f.lists); assertEquals(reads, f.reads)
        assertEquals("only the days asked for", 2, r.byWriter("2026-11-18")["phone1"]!!.size)
        // a new day arrives with the record: seen at the next listing, and only it is read
        f.files["messages-use/desk1/2026-11-19.csv"] = UseRows.file(listOf(arrival("com.whatsapp", day + 86_400_000)))
        assertEquals(2, r.byWriter(null)["desk1"]!!.size)
        clock = 15 * 60_000L
        assertEquals(3, r.byWriter(null)["desk1"]!!.size); assertEquals(reads + 1, f.reads)
    }

    @Test fun aFileThatCouldNotBeReadIsAskedForAgainAndNoFolderIsNoRows() {
        val f = made().apply { broken = "messages-use/desk1/2026-11-18.csv" }
        val r = FamilyUseSealed.Reader(f, UseRows.MESSAGES) { 0L }
        assertNull(r.byWriter(null)["desk1"])
        f.broken = null
        assertEquals(2, r.byWriter(null)["desk1"]!!.size)
        assertTrue(FamilyUseSealed.Reader(Made(), UseRows.MESSAGES) { 0L }.byWriter(null).isEmpty())
        assertTrue(FamilyUseSealed.Reader(made(), UseRows.WEATHER) { 0L }.byWriter(null).isEmpty())
    }

    @Test fun filesAreReadFromTwoDaysBeforeWhatIsAskedFor() {
        assertNull(FamilyUseSealed.sinceDate(0L))
        assertEquals("2026-11-16", FamilyUseSealed.sinceDate(day))
    }
}
