package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** How far each file a device seals has counted, kept inside the vault (2026-12-25, docs/EUSAFE.md §14.49). */
class LocalSealsTest {
    @get:Rule val tmp = TemporaryFolder()

    private var now = 1_797_700_000_000L
    private fun session(phrase: Phrase, device: String, local: File, folder: File?) =
        VaultSession(VaultKeys.of(phrase), device, FileFolder(local), folder?.let { FileFolder(it) }, { now }).also { it.refresh() }

    @Test fun theCountOnlyGoesUpAndIsKeptPerDeviceAndPerFile() {
        val p = Phrase.generate(); val sync = tmp.newFolder("sync", "eulock")
        val a = session(p, "aaaa000000000001", tmp.newFolder("a"), sync)
        assertEquals(0L, LocalSeals.last(a.state, a.deviceId, "bridge.json"))
        assertTrue(LocalSeals.raise(a, "bridge.json", 1)); now += 1000
        assertTrue(LocalSeals.raise(a, "device.json", 4)); now += 1000
        assertTrue(LocalSeals.raise(a, "bridge.json", 7)); now += 1000
        assertFalse("never lowered", LocalSeals.raise(a, "bridge.json", 3)); assertFalse(LocalSeals.raise(a, "bridge.json", 7))
        assertEquals(7L, LocalSeals.last(a.state, a.deviceId, "bridge.json")); assertEquals(4L, LocalSeals.last(a.state, a.deviceId, "device.json"))
        assertEquals("a file never sealed", 0L, LocalSeals.last(a.state, a.deviceId, "other.json"))

        // read again from the vault's own files: it is the vault that keeps it, not the program's memory
        val again = session(p, "aaaa000000000001", File(tmp.root, "a"), sync)
        assertEquals(7L, LocalSeals.last(again.state, again.deviceId, "bridge.json"))
        // another device of the same vault counts for itself, and sees the first one's entry as that device's only
        val b = session(p, "bbbb000000000002", tmp.newFolder("b"), sync)
        assertEquals(0L, LocalSeals.last(b.state, b.deviceId, "bridge.json"))
        assertTrue(LocalSeals.raise(b, "bridge.json", 1)); a.refresh()
        assertEquals(7L, LocalSeals.last(a.state, a.deviceId, "bridge.json")); assertEquals(1L, LocalSeals.last(a.state, b.deviceId, "bridge.json"))
    }

    @Test fun itIsAnEntryOfEusafesOwnNeverListedSharedOrTakenFromAFile() {
        val p = Phrase.generate()
        val s = session(p, "aaaa000000000001", tmp.newFolder("a"), null)
        s.save(null, EntryDraft(title = "Bank", user = "me", password = "pw"))
        LocalSeals.raise(s, "bridge.json", 2)
        val e = s.state.entry(LocalSeals.uid(s.deviceId))!!.current
        assertEquals("a kind the released eusafe hides too (§14.54)", Breach.KIND, e.kind); assertTrue(Sharing.inner(e.kind)); assertTrue(Sharing.reserved(e.uid)); assertFalse(Sharing.mayBeShared(e))
        assertEquals("not among what the person keeps", listOf("Bank"), s.state.kept.map { it.current.title })
        assertEquals(listOf("Bank"), s.state.logins.map { it.current.title })
        assertEquals("nor among what the vault holds at all", listOf("Bank"), s.state.live.map { it.current.title })
        // a count that is not a plain number is no count
        s.save(LocalSeals.uid(s.deviceId), EntryDraft(kind = LocalSeals.KIND, title = "x", fields = listOf(EntryVersion.Field("bridge.json", "-5", false), EntryVersion.Field("device.json", "9".repeat(30), false))))
        assertEquals("and takes nothing from what was counted", 2L, LocalSeals.last(s.state, s.deviceId, "bridge.json")); assertEquals(0L, LocalSeals.last(s.state, s.deviceId, "device.json"))
    }

    /** 2026-12-25, the seventh read (docs/EUSAFE.md §14.50): once per vault, "could not" is an answer, and a trip takes the count along. */
    @Test fun whetherAnyDeviceCountedWhetherItCouldAndWhatGoesOnATrip() {
        val p = Phrase.generate(); val sync = tmp.newFolder("sync", "eulock")
        val a = session(p, "aaaa000000000001", tmp.newFolder("a"), sync)
        val bank = a.save(null, EntryDraft(title = "Bank", password = "pw")); now += 1000
        assertFalse(LocalSeals.ever(a.state, "bridge.json"))
        assertTrue(LocalSeals.reached(a, "bridge.json", 3)); now += 1000
        assertTrue("there already", LocalSeals.reached(a, "bridge.json", 3)); assertFalse("past it already", LocalSeals.reached(a, "bridge.json", 2))
        assertEquals(3L, LocalSeals.last(a.state, a.deviceId, "bridge.json"))
        // another device of the vault: it never counted, the vault did; and another file never was
        val b = session(p, "bbbb000000000002", tmp.newFolder("b"), sync)
        assertEquals(0L, LocalSeals.last(b.state, b.deviceId, "bridge.json")); assertTrue(LocalSeals.ever(b.state, "bridge.json")); assertFalse(LocalSeals.ever(b.state, "device.json"))
        // a trip: the vault cut down, this device's own count with it and nothing else
        val before = a.state; val away = a.travel(setOf(bank)); now += 1000
        assertEquals("what a trip leaves without it", 0L, LocalSeals.last(away.state, away.deviceId, "bridge.json"))
        LocalSeals.carry(before, away)
        assertEquals(3L, LocalSeals.last(away.state, away.deviceId, "bridge.json"))
        assertEquals(setOf(bank, LocalSeals.uid(a.deviceId)), away.state.entries.map { it.uid }.toSet()); assertEquals(listOf("Bank"), away.state.live.map { it.current.title })
        // a vault that can only be read counts nothing, says so, and still knows what it counted
        File(sync, Layout.HEADER).let { it.writeText(it.readText().replace("\"format\": 1", "\"format\": 2")) }
        val c = session(p, "aaaa000000000001", File(tmp.root, "a"), sync)
        assertTrue(c.readOnly); assertEquals(3L, LocalSeals.last(c.state, c.deviceId, "bridge.json"))
        assertFalse(LocalSeals.reached(c, "bridge.json", 4)); assertTrue("what is there needs no writing", LocalSeals.reached(c, "bridge.json", 3))
    }
}
