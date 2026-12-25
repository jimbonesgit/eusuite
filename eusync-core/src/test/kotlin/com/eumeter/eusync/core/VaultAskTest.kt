package com.eumeter.eusync.core

import com.eumeter.common.VaultCarry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * EUSAFE'S ASK, as the phone and the computer both answer it ([VaultAsk]; docs/EUSAFE.md §14.30, §14.31): the rules
 * alone, on real folders, with each device's own part (store, runs, the way to eusafe) given by the test.
 */
class VaultAskTest {
    @get:Rule val tmp = TemporaryFolder()
    private val record = "a made-up record"; private val room = "a made-up room"; private val other = "another made-up room"
    private val shareFile = "${PeoplePass.WITH}/${PeoplePass.tag(room)}/${"c".repeat(32)}/${"d".repeat(16)}.eushare"

    private inner class Dev : VaultAsk.Host {
        val carry: File = tmp.newFolder()
        val kept = FileTree(tmp.newFolder())
        var rooms = listOf(VaultAsk.Room(record, main = true, carried = true), VaultAsk.Room(room, main = false, carried = true), VaultAsk.Room(other, main = false, carried = false))
        /** eusafe lets eusync carry what it shares; false: its door is closed to it. */
        var open = true
        var silent = false
        var broken = false
        var offlineWhy: String? = null
        val states = HashMap<String, Map<String, FileState>>()
        val askedRooms = ArrayList<List<String>>(); val askedVault = ArrayList<String>()
        var running = false
        override fun rooms() = rooms
        override fun eusafe(): LocalTree? { if (broken) throw java.io.IOException("made-up"); return if (open && !silent) FileTree(carry) else null }
        override fun eusafeSilent() = silent
        override fun vault(): LocalTree? = FileTree(carry)
        override fun elsewhere(): LocalTree = kept
        override fun agreed(stateKey: String) = states[stateKey].orEmpty()
        override fun forget(stateKey: String) { states.remove(stateKey) }
        override fun askRooms(keys: List<String>) { askedRooms += keys }
        override fun roomsRunning() = running
        override fun askVault(recordKey: String) { askedVault += recordKey }
        override fun vaultRunning() = false
        var at = 0L
        override fun vaultAt(recordKey: String) = at
        override fun forgetVault(recordKey: String) { val k = SuitePass.stateKey(recordKey); states[k]?.let { had -> states[k] = HashMap(had).also { VaultPass.forget(it) } }; at = 0L }
        override fun vaultWhy(recordKey: String): String? = null
        override fun offline() = offlineWhy
        val ask = VaultAsk(this)
        fun unsent() { File(carry, shareFile).apply { parentFile.mkdirs() }.writeText("a made-up line") }
        /** The people agreements of both rooms, as passes left them. */
        fun agreements() { for (r in listOf(room, other)) states[PeoplePass.stateKey(r)] = mapOf("x" to FileState("r", "s", "m")) }
    }

    @Test fun `nothing waits where nothing is shared, and a file with no agreement waits`() {
        val d = Dev()
        assertFalse(d.ask.peopleWaiting()); assertEquals(false, d.ask.answer(VaultCarry.STATE).people)
        d.unsent()
        assertTrue(d.ask.peopleWaiting())
        // eusafe's door closed to it: nothing of it is eusync's to send
        d.open = false; assertFalse(d.ask.peopleWaiting())
    }

    @Test fun `an eusafe that does not answer, or cannot be read, counts as waiting`() {
        val d = Dev()
        d.silent = true; assertTrue(d.ask.peopleWaiting())
        d.silent = false; d.broken = true; assertTrue(d.ask.peopleWaiting())
    }

    @Test fun `asked for what is shared, it starts a run of every room it may send to, and of no other`() {
        val d = Dev(); d.unsent()
        d.running = true
        val s = d.ask.answer(VaultCarry.PEOPLE)
        assertEquals(listOf(listOf(room)), d.askedRooms)
        assertTrue(s.running); assertEquals(true, s.people); assertTrue(d.askedVault.isEmpty())
        // a room this device was removed from: no run, and what waits there still waits (Travel then asks the person)
        d.askedRooms.clear()
        d.rooms = listOf(VaultAsk.Room(record, true, true), VaultAsk.Room(room, false, true, revoked = true))
        d.running = false
        val r = d.ask.answer(VaultCarry.PEOPLE)
        assertTrue(d.askedRooms.isEmpty()); assertEquals(true, r.people); assertFalse(r.running)
        // other words start nothing for the rooms
        for (act in listOf(VaultCarry.STATE, VaultCarry.CARRY, VaultCarry.LEAVE, VaultCarry.TAKE, null, "a word from a later eusafe")) d.ask.answer(act)
        assertTrue(d.askedRooms.isEmpty())
    }

    @Test fun `the vault is asked for at carry and take, and only where a record is carried`() {
        val d = Dev()
        d.ask.answer(VaultCarry.STATE); d.ask.answer(VaultCarry.PEOPLE); d.ask.answer(VaultCarry.LEAVE)
        assertTrue(d.askedVault.isEmpty())
        d.ask.answer(VaultCarry.CARRY); d.ask.answer(VaultCarry.TAKE)
        assertEquals(listOf(record, record), d.askedVault)
        d.rooms = listOf(VaultAsk.Room(room, false, true)); d.askedVault.clear()
        val s = d.ask.answer(VaultCarry.CARRY)
        assertTrue(d.askedVault.isEmpty()); assertFalse(s.carrying); assertNull(s.waiting)
    }

    /** What was agreed says which files the vault has and how large: it goes with the vault, and "forgotten" is never told as "the record holds none" (eusafe would then write a second header). */
    @Test fun `leave forgets what was agreed about the vault, and nobody is told the record holds none`() {
        val d = Dev(); val k = SuitePass.stateKey(record); val fs = FileState("r", "s", "m", "10:1")
        d.states[k] = mapOf("eusuite/eulock/vault/x.eulock" to fs, "eusuite/eulock/eulock.json" to fs, "eusuite/eulock/backups/b.euc" to fs, "eusuite/euweather/places/p.jsonl" to fs); d.at = 7
        assertEquals(true, d.ask.answer(VaultCarry.STATE).stored)
        assertNull(d.ask.answer(VaultCarry.LEAVE).stored)
        assertEquals(setOf("eusuite/eulock/backups/b.euc", "eusuite/euweather/places/p.jsonl"), d.states[k]!!.keys)
        // a pass that was under way as eusafe asked ends after it and says when: still nothing is claimed, before or after the take
        d.at = 9; assertNull(d.ask.answer(VaultCarry.STATE).stored)
        val t = d.ask.answer(VaultCarry.TAKE); assertNull("not looked at yet, which is not none", t.stored); assertEquals(0L, t.at)
        d.at = 10; assertEquals("a whole pass has looked", false, d.ask.answer(VaultCarry.STATE).stored)
    }

    @Test fun `the history no longer names the files of a vault that left`() {
        val log = org.json.JSONArray("""[{"room":"eusafe's vault","pulled":["eusuite/eulock/vault/x.eulock"],"pushed":[],"nPulled":1},{"room":"r","pulled":["data.json","eusuite/eulock/files/f.eufile.0001"],"deleted":["eusuite/eulock/backups/b.euc"]}]""")
        assertTrue(SyncNote.forgetPaths(log, VaultPass::isVault)); assertFalse(SyncNote.forgetPaths(log, VaultPass::isVault))
        assertEquals(0, log.getJSONObject(0).getJSONArray("pulled").length()); assertEquals(1, log.getJSONObject(0).getInt("nPulled"))
        assertEquals("""["data.json"]""", log.getJSONObject(1).getJSONArray("pulled").toString()); assertEquals(1, log.getJSONObject(1).getJSONArray("deleted").length())
    }

    @Test fun `leave sets the mark and take lifts it`() {
        val d = Dev()
        assertEquals(false, d.ask.answer(VaultCarry.STATE).left)
        assertEquals(true, d.ask.answer(VaultCarry.LEAVE).left); assertTrue(VaultPass.left(d.kept))
        assertEquals(false, d.ask.answer(VaultCarry.TAKE).left); assertFalse(VaultPass.left(d.kept))
    }

    @Test fun `the lists of shared files are forgotten only once the vault has left and eusafe carries nothing of it`() {
        val d = Dev(); d.agreements()
        fun both() = setOf(PeoplePass.stateKey(room), PeoplePass.stateKey(other))
        // not left: nothing is forgotten, open or closed
        d.ask.forgetPeople(); d.open = false; d.ask.forgetPeople()
        assertEquals(both(), d.states.keys)
        // left, and eusafe still lets it through (Travel's first leave, before the folder goes): kept
        d.open = true; d.ask.answer(VaultCarry.LEAVE)
        assertEquals(both(), d.states.keys)
        // left, and eusafe does not answer or cannot be read: not "closed", so kept
        d.silent = true; d.ask.forgetPeople(); d.silent = false; d.broken = true; d.ask.forgetPeople(); d.broken = false
        assertEquals(both(), d.states.keys)
        // left and closed (Travel's second leave): forgotten for every room, the one kept in place too; the record's own stay
        d.states[SuitePass.stateKey(record)] = mapOf("v" to FileState("r", "s", "m"))
        d.open = false; d.ask.answer(VaultCarry.LEAVE)
        assertEquals(setOf(SuitePass.stateKey(record)), d.states.keys)
    }

    @Test fun `with no connection nothing is said to be running, and why is said`() {
        val d = Dev(); d.running = true; d.offlineWhy = "No connection"
        val s = d.ask.answer(VaultCarry.CARRY)
        assertFalse(s.running); assertEquals("No connection", s.why)
        // a device removed from the record says so
        d.offlineWhy = null; d.rooms = listOf(VaultAsk.Room(record, true, true, revoked = true))
        assertEquals("this device was removed from the record", d.ask.answer(VaultCarry.STATE).why)
    }
}
