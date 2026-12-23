package com.eumeter.keys.desktop

import com.eumeter.common.VaultCarry
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.XdgPaths
import com.eumeter.eusync.core.FileTree
import com.eumeter.eusync.core.PeoplePass
import com.eumeter.eusync.core.VaultPass
import com.eumeter.eusync.desktop.DeskPrefs
import com.eumeter.eusync.desktop.DeskSuite
import com.eumeter.eusync.desktop.DeskVault
import com.eumeter.eusync.desktop.SyncManager
import com.eumeter.keys.ui.LockPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * THE TRAVELLING DEVICE IS THIS COMPUTER, AND EVERY PROGRAM IN IT IS THE REAL ONE (see [TravelRoomsScenarios];
 * docs/EUSAFE.md §14.31). eusafe is the installed program's own platform ([DesktopPlatform] on the folders the
 * environment names), which asks eusync over the family socket. eusync is eusync-desktop itself: the socket answers
 * with [DeskVault], which reads [DeskPrefs] and eusafe's folder ([DeskSuite]) and raises the requests that
 * [SyncManager.serveEusafe] runs, as the window does. Two things are given to it: a storage in memory for its two
 * surfaces, and the answer to "is there a connection?". No program is started and no network is used.
 *
 * It runs only in a home of its own: Gradle's test task names fresh folders for settings, data, the socket and the
 * home folder itself, and [ownHome] refuses anything else. The person's eusync settings, vault and record are never
 * read. The people it shares with are phones ([TravelRoomsScenarios.Phone]).
 */
class TravelRoomsWiringTest : TravelRoomsScenarios() {
    /** The folders these programs use are the test's own, all of them, or nothing is run. */
    private fun ownHome(): File {
        val home = File(System.getProperty("eu.test.home") ?: error("no home of the test's own: run through Gradle's test task, never on a person's settings"))
        val run = File(System.getProperty("eu.test.run") ?: error("no socket folder of the test's own"))
        check(home.path.replace('\\', '/').contains("/build/eu-test/")) { "not a build folder: $home" }
        check(System.getProperty("user.home") == home.path) { "the home folder is not the test's own" }
        check(XdgPaths.config == File(home, ".config") && XdgPaths.data == File(home, ".local/share")) { "settings or data are not the test's own" }
        check(XdgPaths.runtime == run && run.parentFile.name == "eu-test") { "the socket folder is not the test's own" }
        return home
    }

    private inner class Computer(name: String, vault: Cloud, room: Cloud) : Device(name, vault, room) {
        private val home = ownHome()
        override val word = "computer"
        override val secret = "lantern river moss"
        override val config = File(XdgPaths.config, "eusafe")
        override val data = File(XdgPaths.data, "eusafe")
        private val eusyncData = File(XdgPaths.data, "eusync")
        private val record: File = tmp.newFolder("$name-record")
        private val mirror: File = tmp.newFolder("$name-room")

        init {
            // as a computer new to all of it: no settings, no folders, nothing asked
            for (r in DeskPrefs.rooms()) DeskPrefs.removeRoom(r.key)
            for (d in listOf(config, data, eusyncData)) check(d.startsWith(home) && (d.deleteRecursively() || !d.exists()))
            DeskVault.asked = 0L; DeskVault.running = false; DeskVault.why = null; DeskVault.line = ""; DeskVault.peopleAsked = 0L; DeskVault.peopleRunning = false
            DeskVault.vaultRequests.value = 0L; DeskVault.peopleRequests.value = 0L
            // eusync carries the record and one shared room (addresses that lead nowhere: the storage is given below)
            val nowhere = JSONObject().put("url", "http://127.0.0.1:9/made-up")
            DeskPrefs.putRoom(DeskPrefs.Room(recordKey, "My record", "webdav", nowhere, record.path, hosting = true, kind = "main"))
            DeskPrefs.putRoom(DeskPrefs.Room(roomKey, roomName, "webdav", nowhere, mirror.path, hosting = false))
        }

        /** The installed eusafe's platform: its own folders, so it asks the family socket (`real`), which is the test's. */
        override val base: LockPlatform = DesktopPlatform(config, data, opened = OpenedFiles(tmp.newFolder("$name-opened")),
            // (the installed eusync is never started from here, whatever happens: there is no such file)
            eusyncProgram = File(tmp.root, "no-eusync-program"))

        val manager = SyncManager(storage = { r -> if (r.kind == "main") vaultLine else roomLine }, reachable = { !noConnection })
        // eusync's family socket, with the one line of its handler that is eusafe's (eusync-desktop Main.kt)
        private val socket = FamilySocket("eusync", offers = listOf(VaultCarry.OP)) { op, req -> if (op == VaultCarry.OP) DeskVault.answer(req) else null }
        private val serving = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        init {
            check(socket.start()) { "eusync's socket could not be opened in the test's own folder" }
            // (eusafe starts the installed eusync when none answers: one answers here for as long as the test runs)
            check(FamilySocket.isRunning("eusync"))
            serving.launch { manager.serveEusafe() }
        }

        override fun eusyncStands() = "eusync: status=${manager.status.value} error=${manager.error.value} asked=${DeskVault.asked} running=${DeskVault.running} why=${DeskVault.why} " +
            "people asked=${DeskVault.peopleAsked} running=${DeskVault.peopleRunning} requests=${DeskVault.vaultRequests.value}/${DeskVault.peopleRequests.value} " +
            "rooms=${DeskPrefs.rooms().map { it.kind }} socket=${FamilySocket.isRunning("eusync")} state=${runCatching { DeskVault.state() }}"

        override fun close() {
            super.close()
            serving.cancel(); socket.stop()
            for (r in DeskPrefs.rooms()) DeskPrefs.removeRoom(r.key)
        }

        override fun quick() { manager.syncVaultNow() }
        override fun people() { manager.syncPeopleNow() }
        override fun peopleWaiting(): Boolean = DeskVault.peopleWaiting()
        override fun agreedForgotten(): Boolean = DeskPrefs.loadSyncState(PeoplePass.stateKey(roomKey)).isEmpty() &&
            // (and the file itself is gone: DeskPrefs names it by the key's hash)
            !File(XdgPaths.config, "eusync/sync-state-${PeoplePass.stateKey(roomKey).hashCode()}.json").exists()
        override fun left(): Boolean = VaultPass.left(FileTree(DeskSuite.elsewhereDir(XdgPaths.data).apply { mkdirs() }))
        override fun wishForgotten() {
            assertNull("through a room: off, and as if never asked", base.peopleCarry)
            assertNull("eusync finds nothing of eusafe's to carry for a room", DeskSuite.eusafe(XdgPaths.data))
        }
        override fun eusyncKeeps(): List<File> = listOf(eusyncData)
    }

    override fun traveller(vault: Cloud, room: Cloud): Device = Computer("ada", vault, room)

    /** The asks really cross the socket and are really run by eusync's own collector, and eusync's history says what it did. */
    @Test fun eusafeAsksOverTheSocketAndEusyncsOwnRunsAnswer() {
        val s = shared(); val a = s.ada as Computer
        assertTrue("eusafe on its own folders sees eusync here", a.platform.eusyncHere)
        s.adaWrites("second-code"); a.sent()
        assertTrue(DeskVault.peopleWaiting())
        assertEquals(true, FamilySocket.ask(com.eumeter.common.EuApps.EUSYNC, JSONObject().put("op", VaultCarry.OP).put("act", VaultCarry.STATE))
            ?.let { VaultCarry.parse(it.optString("state")) }?.people)
        val vaultAsks = DeskVault.vaultRequests.value; val peopleAsks = DeskVault.peopleRequests.value
        s.travel().let { assertTrue(s.last, it) }
        assertTrue("the vault was asked for over the socket", DeskVault.vaultRequests.value > vaultAsks)
        assertEquals("what is shared was asked for once", peopleAsks + 1, DeskVault.peopleRequests.value)
        assertFalse(DeskVault.peopleRunning); assertEquals(0L, DeskVault.peopleAsked); assertEquals(0L, DeskVault.asked)
        saysNothingOfSharing(s)
        s.benLooks(); assertEquals("second-code", s.atBen())
        // eusync's history is left as it is (Jim, 2026-12-22): it says a pass for the room moved something, and when
        val history = DeskPrefs.syncLog().filter { it.room == roomName }
        assertTrue(history.toString(), history.any { it.ok && it.note.startsWith("eusafe, shared with people here") })
        // and the room is still one of eusync's: the trip took eusafe's part of it off, nothing else
        assertTrue(DeskPrefs.rooms().any { it.key == roomKey })
        // away, eusync's every run finds nothing of eusafe's to carry for the room and writes nothing there
        repeat(2) { a.people(); a.quick() }
        assertFalse(a.withDir().exists()); assertTrue(a.agreedForgotten())
    }

    /** With no connection eusync starts no run at all; eusafe is told, and nothing is taken off. */
    @Test fun withNoConnectionNothingRunsAndNothingIsTakenOff() {
        val s = shared(); val a = s.ada as Computer
        s.adaWrites("second-code"); a.sent()
        a.noConnection = true
        val before = a.room.files.toMap()
        assertFalse(s.travel())
        assertEquals("offline, eusync says so in its own line", com.eumeter.eusync.desktop.OFFLINE_NOTE, a.manager.status.value)
        assertEquals("nothing reached the room", before.keys, a.room.files.keys)
        assertEquals(true, a.m.peopleCarry); assertTrue(File(a.withDir(), "$tag/${s.cid}").isDirectory); assertFalse(a.left())
        // the connection is back: the same press goes through
        a.noConnection = false
        a.m.clearTravelWaits()
        s.travel().let { assertTrue(s.last, it) }
        saysNothingOfSharing(s)
        s.benLooks(); assertEquals("second-code", s.atBen())
    }
}
