package com.eumeter.eusync.core

import com.eumeter.common.SafeFile
import com.eumeter.keys.core.CarryFolder
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.FileFolder
import com.eumeter.keys.core.VaultKeys
import com.eumeter.keys.core.VaultSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * THE VAULT'S WHOLE WAY, COMPUTER TO PHONE (2026-12-21, Jim: "I entered my 24 words mobile to sync from comp, it's
 * now acting like I never did that nothing shows anything that I did already"). Until now each half was tested
 * alone: eusafe between two folders, eusync's pass with made-up lines. Here eusafe's own code writes a vault of
 * many logins on the computer, the real vault pass carries it to a stand-in storage, the phone's pass brings it
 * through a stand-in of the phone's family door (eu-seam EuCarry: its listing, its size limit) into eusafe's carry
 * folder, and eusafe's own code opens it there with the same words. Everything is made up.
 */
class VaultToPhoneTest {
    @get:Rule val tmp = TemporaryFolder()
    private val entropy = ByteArray(32) { (it * 7 + 3).toByte() }

    /** The storage both devices sync to. */
    private class Cloud : Endpoint {
        val files = sortedMapOf<String, ByteArray>()
        private val dirs = sortedSetOf<String>()
        override val rootRef = ""
        private fun at(dir: String, name: String) = if (dir.isEmpty()) name else "$dir/$name"
        override fun list(dirRef: String): List<Endpoint.Entry> {
            val under = (files.keys + dirs.map { "$it/" }).filter { dirRef.isEmpty() || it.startsWith("$dirRef/") }.map { if (dirRef.isEmpty()) it else it.removePrefix("$dirRef/") }.filter { it.isNotEmpty() }
            val subs = under.filter { '/' in it }.map { it.substringBefore('/') }.distinct().map { Endpoint.Entry(at(dirRef, it), it, true, null) }
            return subs + under.filter { '/' !in it }.map { Endpoint.Entry(at(dirRef, it), it, false, Digest.md5(files.getValue(at(dirRef, it)))) }
        }
        override fun download(ref: String): ByteArray = files.getValue(ref)
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { val p = at(dirRef, name); files[p] = bytes; return p to Digest.md5(bytes) }
        override fun uploadUpdate(ref: String, bytes: ByteArray): String? { files[ref] = bytes; return Digest.md5(bytes) }
        override fun createDir(parentRef: String, name: String): String = at(parentRef, name).also { dirs += it }
        override fun delete(ref: String) { files.remove(ref) }
    }

    /** The phone's family door as eu-seam's EuCarry answers eusync: every file listed with "size:mtime", none over 512 KB either way. */
    private class Door(val root: File) : CarryPort {
        var open = true
        override fun list(): Map<String, String>? {
            if (!open) return null
            val out = LinkedHashMap<String, String>()
            root.walkTopDown().filter { it.isFile && !(it.name.startsWith(".") && it.name.endsWith(".part")) }.sortedBy { it.path }
                .forEach { f -> out[f.relativeTo(root).path] = "${f.length()}:${f.lastModified()}" }
            return out
        }
        override fun read(relpath: String): ByteArray? = File(root, relpath).takeIf { open && it.isFile && it.length() <= MAX }?.readBytes()
        override fun write(relpath: String, bytes: ByteArray): Boolean {
            if (!open || bytes.size > MAX) return false
            SafeFile.write(File(root, relpath), bytes); return true
        }
        override fun delete(relpath: String) { File(root, relpath).delete() }
        companion object { const val MAX = 512 * 1024 }
    }

    private class Eusync(val kept: File) { val state = HashMap<String, FileState>() }
    private fun Eusync.pass(eusafe: LocalTree?, c: Cloud) = VaultPass.run(eusafe, FileTree(kept), c, state)

    private fun computer(logins: Int): Pair<VaultSession, File> {
        val carry = tmp.newFolder()
        val s = VaultSession(VaultKeys.of(entropy), "d".repeat(16), FileFolder(tmp.newFolder()), CarryFolder(carry))
        s.refresh()
        // an import of many logins at once, each with some notes, as from another manager
        repeat(logins) { i -> s.save(null, EntryDraft(title = "site $i", user = "me$i", password = "pw-$i", urls = listOf("https://site$i.invalid"), notes = "n".repeat(300))) }
        return s to carry
    }

    private fun phoneOpens(carry: File): VaultSession =
        VaultSession(VaultKeys.of(entropy), "p".repeat(16), FileFolder(tmp.newFolder()), CarryFolder(carry)).also { it.refresh() }

    private fun live(s: VaultSession) = s.state.entries.count { !it.deleted }

    @Test fun `a phone that synced before eusafe was opened gets every login once the words are typed`() {
        val (desk, deskCarry) = computer(600)
        val c = Cloud()
        assertFalse(Eusync(tmp.newFolder()).pass(CarryFolderTree(deskCarry), c).failed)
        // the phone's eusync ran before eusafe was set up: its door shut, what came waits with eusync
        val phone = Eusync(tmp.newFolder())
        val door = Door(tmp.newFolder()).apply { open = false }
        assertFalse(phone.pass(null, c).failed)
        // "I already use eusafe on another device" › "Bring it with eusync": the door opens, eusync is asked
        door.open = true
        val o = phone.pass(PortTree(door), c)
        assertFalse(o.error?.toString() ?: "", o.failed)
        val opened = phoneOpens(door.root)
        assertEquals(live(desk), live(opened))
        assertEquals(600, live(opened))
    }

    @Test fun `a phone whose door is open from the start gets every login`() {
        val (desk, deskCarry) = computer(600)
        val c = Cloud()
        Eusync(tmp.newFolder()).pass(CarryFolderTree(deskCarry), c)
        val door = Door(tmp.newFolder())
        val o = Eusync(tmp.newFolder()).pass(PortTree(door), c)
        assertFalse(o.error?.toString() ?: "", o.failed)
        assertEquals(live(desk), live(phoneOpens(door.root)))
    }

    @Test fun `what the phone adds reaches the computer, and the computer's later logins reach the phone`() {
        val (desk, deskCarry) = computer(50)
        val c = Cloud(); val deskSync = Eusync(tmp.newFolder()); val phoneSync = Eusync(tmp.newFolder())
        val door = Door(tmp.newFolder())
        deskSync.pass(CarryFolderTree(deskCarry), c); phoneSync.pass(PortTree(door), c)
        val phone = phoneOpens(door.root)
        phone.save(null, EntryDraft(title = "from the phone", password = "p"))
        desk.save(null, EntryDraft(title = "from the computer, later", password = "c"))
        repeat(2) { phoneSync.pass(PortTree(door), c); deskSync.pass(CarryFolderTree(deskCarry), c) }
        phoneSync.pass(PortTree(door), c)
        desk.refresh(); phone.refresh()
        assertEquals(52, live(desk)); assertEquals(52, live(phone))
    }

    /**
     * Two devices that each heard "no vault" and each made one (third hostile pass, 2026-12-21): the record keeps the
     * first header sent; the second device's own is never pushed over it, it is kept beside under a conflict name,
     * and that device's eusafe then reads "a different vault" from its own folder.
     */
    @Test fun aSecondVaultsHeaderNeverReplacesTheRecordsOne() {
        val c = Cloud()
        val (first, carryA) = computer(3)
        Eusync(tmp.newFolder()).pass(CarryFolderTree(carryA), c)
        val headerA = String(c.files.getValue("eusuite/eulock/eulock.json"))
        // the other device: another vault, made before it heard of the first
        val carryB = tmp.newFolder()
        VaultSession(VaultKeys.of(ByteArray(32) { 9 }), "b".repeat(16), FileFolder(tmp.newFolder()), CarryFolder(carryB)).also { it.refresh() }
        assertFalse(Eusync(tmp.newFolder()).pass(CarryFolderTree(carryB), c).failed)
        assertEquals("the record's header stands", headerA, String(c.files.getValue("eusuite/eulock/eulock.json")))
        assertEquals("the record's header is put in place on B", headerA, File(carryB, "eulock.json").readText())
        val beside = carryB.listFiles()!!.filter { it.isFile && it.name != "eulock.json" && it.name.startsWith("eulock") }
        assertEquals("B's own header is kept beside it: ${carryB.list()!!.toList()}", 1, beside.size)
        assertTrue(beside[0].readText() != headerA)
        val b = VaultSession(VaultKeys.of(ByteArray(32) { 9 }), "b".repeat(16), FileFolder(tmp.newFolder()), CarryFolder(carryB)).also { it.refresh() }
        assertTrue(b.folderStatus is VaultSession.FolderStatus.OtherVault)
        first.refresh()
    }
}
