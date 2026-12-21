package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * TRAVEL (docs/EUSAFE.md §14.19): what is not taken is OFF the device (no byte of it in the device's copy),
 * nothing is lost by it, it is refused where something would be, and choosing the folder again brings
 * everything back with what was written on the trip.
 */
class TravelTest {
    @get:Rule val tmp = TemporaryFolder()
    private val keys get() = VaultKeys.of(ByteArray(32) { (it * 5 + 2).toByte() })
    private var clock = 1_800_000_000_000L
    private fun open(local: File, sync: File?, device: String = "dev000000000000a") =
        VaultSession(keys, device, FileFolder(local), sync?.let { FileFolder(it) }, { clock += 1000; clock }, Hard.Seeded(clock)).also { it.refresh() }
    private fun login(t: String, pw: String) = EntryDraft(title = t, user = "me", password = pw, urls = listOf("https://$t.example.com"))
    /** Every sealed line under [dir], opened: the titles and passwords a holder of the key could read there. */
    private fun readable(dir: File): Set<String> = dir.walkTopDown().filter { it.isFile }.flatMap { f -> f.readLines().asSequence() }
        .mapNotNull { (Seal.open(keys, it) as? Seal.Opened.Ok)?.plain?.let { b -> String(b) } }.toSet()

    @Test fun whatIsNotTakenIsOffTheDeviceAndComesBack() {
        val root = tmp.newFolder("w"); val local = File(root, "local"); val sync = File(root, "sync/eulock")
        // a second device wrote some of it, so this one holds another device's file too
        val other = open(File(root, "other"), sync, "dev000000000000b")
        val secret = other.save(null, login("bank", "BANK-SECRET-1"))
        val s = open(local, sync)
        val mail = s.save(null, login("mail", "old-mail-pw"))
        s.save(mail, login("mail", "MAIL-NOW"))
        val wiki = s.save(null, login("wiki", "WIKI-SECRET"), marks = Marks(favourite = true))
        s.addFile(mail, "ticket.pdf", ByteArray(3000) { 7 }.inputStream())
        s.addFile(secret, "deed.pdf", ByteArray(3000) { 9 }.inputStream())
        s.setMyName("Jim")
        s.refresh()
        assertNull(s.travelRefusal())
        val before = Hard.tree(sync)

        val t = s.travel(setOf(mail))
        assertEquals("the folder was not written", before, Hard.tree(sync))
        assertEquals(listOf("mail"), t.state.entries.map { it.current.title })
        assertEquals("MAIL-NOW", t.state.entry(mail)!!.current.password)
        assertEquals("its file came along", listOf("ticket.pdf"), t.state.entry(mail)!!.files.map { it.name })
        // NOTHING of the rest is in the device's copy: no line that opens to it, no file but the one taken
        val here = readable(local)
        assertEquals("one line, the entry as it is", 1, here.size)
        assertFalse(here.any { "BANK-SECRET-1" in it || "WIKI-SECRET" in it || "old-mail-pw" in it || "Jim" in it || "bank" in it })
        assertEquals(listOf(Layout.ownFile("dev000000000000a")), FileFolder(local).vaultFiles())
        assertEquals(1, FileFolder(local).blobs().size)
        assertTrue(FileFolder(local).shareIds().isEmpty())
        assertTrue("nothing is said to be wrong or missing", t.state.problems.isEmpty())
        assertEquals(VaultSession.FolderStatus.NotChosen, t.folderStatus)

        // on the trip: a change, and a new entry. A fresh start of the app reads the same.
        t.save(mail, login("mail", "MAIL-ON-TRIP"))
        val hotel = t.save(null, login("hotel", "HOTEL"))
        assertEquals(setOf("mail", "hotel"), open(local, null).state.entries.map { it.current.title }.toSet())
        // meanwhile at home
        other.refresh(); other.save(wiki, login("wiki", "WIKI-AT-HOME"))

        // back: the folder chosen again
        val back = open(local, sync)
        assertEquals(setOf("bank", "mail", "wiki", "hotel"), back.state.kept.map { it.current.title }.toSet())
        assertEquals("MAIL-ON-TRIP", back.state.entry(mail)!!.current.password)
        assertEquals("WIKI-AT-HOME", back.state.entry(wiki)!!.current.password)
        assertTrue("the history is back", back.state.entry(mail)!!.versions.any { it.password == "old-mail-pw" })
        assertEquals("Jim", back.myName)
        assertTrue(back.state.problems.toString(), back.state.problems.isEmpty())
        assertNotNull(back.state.entry(hotel))
        // and the other device sees the trip
        other.refresh()
        assertEquals("MAIL-ON-TRIP", other.state.entry(mail)!!.current.password)
        assertTrue(other.state.problems.isEmpty())
        // Recover's reader of the folder alone agrees
        assertEquals(Hard.fingerprint(back.state), Hard.fingerprint(VaultReader.read(keys, FileFolder(sync).let { f -> f.vaultFiles().map { it to f.readVault(it).orEmpty() } })))
    }

    @Test fun refusedWhereSomethingWouldBeLost() {
        val root = tmp.newFolder("r"); val local = File(root, "local"); val sync = File(root, "sync/eulock")
        val alone = open(local, null)
        val a = alone.save(null, login("a", "pw"))
        assertTrue("kept nowhere but" in alone.travelRefusal()!!)
        try { alone.travel(setOf(a)); fail() } catch (e: IllegalStateException) {}
        assertEquals(1, open(local, null).state.entries.size)

        val s = open(local, sync)
        // the folder loses this device's file behind its back: the look at the folder itself refuses
        val own = File(sync, Layout.VAULT + "/" + Layout.ownFile("dev000000000000a"))
        assertTrue(own.isFile)
        val kept = own.readText()
        s.save(null, login("b", "pw-b"))
        own.writeText(kept)
        val t = try { s.travel(setOf(a)); null } catch (e: IllegalStateException) { e.message }
        // (the fresh read puts the line back first; had it not, the line-by-line look refuses: either way nothing is lost)
        val all = readable(sync)
        assertTrue("b is in the folder before anything is taken off", t != null || all.any { "pw-b" in it })
    }

    @Test fun onlyTheVaultsOwnEntriesCanBeTaken() {
        val root = tmp.newFolder("o"); val local = File(root, "local"); val sync = File(root, "sync/eulock")
        val s = open(local, sync)
        val a = s.save(null, login("a", "pw"))
        s.setMyName("Jim")
        val person = s.state.people.single().uid
        val gone = s.save(null, login("gone", "pw")); s.delete(gone)
        assertEquals(listOf(a), s.travelChoices().map { it.uid })
        val t = s.travel(setOf(a, person, gone, "nothing"))
        assertEquals(listOf("a"), t.state.entries.map { it.current.title })
    }
}
