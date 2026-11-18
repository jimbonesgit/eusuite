package com.eumeter.common

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarryJournalTest {
    private fun o(vararg kv: Pair<String, Any>) = JSONObject().apply { kv.forEach { put(it.first, it.second) } }

    @Test fun latestLineWinsAcrossDevices() {
        val a = CarryJournal.line("p1", 100, "A", o("name" to "Home")) + "\n"
        val b = CarryJournal.line("p1", 200, "B", o("name" to "House")) + "\n"
        assertEquals("House", CarryJournal.live(listOf(a, b))["p1"]!!.getString("name"))
        assertEquals("House", CarryJournal.live(listOf(b, a))["p1"]!!.getString("name"))
    }

    @Test fun tiesBreakTheSameWayEverywhere() {
        val a = CarryJournal.line("p1", 100, "A", o("v" to 1)) + "\n"
        val b = CarryJournal.line("p1", 100, "B", o("v" to 2)) + "\n"
        assertEquals(2, CarryJournal.live(listOf(a, b))["p1"]!!.getInt("v"))
        assertEquals(2, CarryJournal.live(listOf(b, a))["p1"]!!.getInt("v"))
    }

    @Test fun tombstoneHidesButIsKnown() {
        val f = CarryJournal.line("p1", 100, "A", o("v" to 1)) + "\n" + CarryJournal.line("p1", 150, "A", null) + "\n"
        assertTrue(CarryJournal.live(listOf(f)).isEmpty())
        assertTrue(CarryJournal.fold(listOf(f))["p1"]!!.gone)
    }

    @Test fun tornLastLineIsSkipped() {
        val f = CarryJournal.line("p1", 100, "A", o("v" to 1)) + "\n{\"uid\":\"p2\",\"at\":12"
        assertEquals(setOf("p1"), CarryJournal.live(listOf(f)).keys)
    }

    @Test fun diffWritesOnlyChangesAndNeverDeletesOthersAdditions() {
        val other = CarryJournal.line("theirs", 100, "B", o("v" to 1)) + "\n"
        val mine = CarryJournal.line("mine", 100, "A", o("v" to 1, "w" to "x")) + "\n"
        val seen = CarryJournal.fold(listOf(other, mine))
        // same content, keys in another order: nothing to write
        assertTrue(CarryJournal.diff(seen, mapOf("mine" to o("w" to "x", "v" to 1)), "A", 300).isEmpty())
        val changed = CarryJournal.diff(seen, mapOf("mine" to o("v" to 2)), "A", 300)
        assertEquals(1, changed.size)
        assertFalse(changed.single().contains("theirs"))
    }

    @Test fun deletionsOnlyForLiveRows() {
        val f = CarryJournal.line("p1", 100, "A", o("v" to 1)) + "\n" + CarryJournal.line("p2", 100, "A", null) + "\n"
        val seen = CarryJournal.fold(listOf(f))
        val del = CarryJournal.deletions(seen, listOf("p1", "p2", "p3"), "A", 200)
        assertEquals(1, del.size)
        assertTrue(CarryJournal.live(listOf(f + del.single() + "\n")).isEmpty())
    }

    @Test fun compactKeepsTheStandingLines() {
        val f = listOf(
            CarryJournal.line("p1", 100, "A", o("v" to 1)),
            CarryJournal.line("p1", 300, "A", o("v" to 3)),
            CarryJournal.line("p2", 200, "A", null),
        ).joinToString("\n") + "\n"
        val c = CarryJournal.compact(f)
        assertEquals(2, c.trim().lines().size)
        assertEquals(CarryJournal.fold(listOf(f)).mapValues { it.value.text() }, CarryJournal.fold(listOf(c)).mapValues { it.value.text() })
    }

    @Test fun fileNamesStayInsideTheirFolder() {
        assertEquals("places/dev-1.jsonl", CarryJournal.file("places", "dev-1"))
        assertFalse(CarryJournal.file("../x", "../../etc").contains(".."))
    }
}
