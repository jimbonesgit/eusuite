package com.eumeter.eusync.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** eusafe's vault goes with every sync (VaultPass; docs/EUSUITE.md §2). Everything here is made up. */
class VaultPassTest {

    /** The folder both devices sync to. [down]: the connection is gone. [lists]: how many listings were asked for. */
    private class Cloud : Endpoint {
        val files = sortedMapOf<String, ByteArray>()
        private val dirs = sortedSetOf<String>()
        var lists = 0; var moved = 0; var down = false
        /** Transfers let through before the connection goes. */
        var left = Int.MAX_VALUE
        override val rootRef = ""
        private fun at(dir: String, name: String) = if (dir.isEmpty()) name else "$dir/$name"
        private fun net() { if (down) throw java.io.IOException("No internet connection") }
        private fun transfer() { net(); if (left-- <= 0) throw java.io.IOException("No internet connection"); moved++ }
        override fun list(dirRef: String): List<Endpoint.Entry> {
            net(); lists++
            val under = (files.keys + dirs.map { "$it/" }).filter { dirRef.isEmpty() || it.startsWith("$dirRef/") }.map { if (dirRef.isEmpty()) it else it.removePrefix("$dirRef/") }.filter { it.isNotEmpty() }
            val subs = under.filter { '/' in it }.map { it.substringBefore('/') }.distinct().map { Endpoint.Entry(at(dirRef, it), it, true, null) }
            return subs + under.filter { '/' !in it }.map { Endpoint.Entry(at(dirRef, it), it, false, Digest.md5(files.getValue(at(dirRef, it)))) }
        }
        override fun download(ref: String): ByteArray { transfer(); return files.getValue(ref) }
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { transfer(); val p = at(dirRef, name); files[p] = bytes; return p to Digest.md5(bytes) }
        override fun uploadUpdate(ref: String, bytes: ByteArray): String? { transfer(); files[ref] = bytes; return Digest.md5(bytes) }
        override fun createDir(parentRef: String, name: String): String { net(); return at(parentRef, name).also { dirs += it } }
        override fun delete(ref: String) { net(); files.remove(ref) }
        fun text(p: String) = files[p]?.let { String(it) }
    }

    private class Folder : LocalTree {
        val files = sortedMapOf<String, ByteArray>(); private val stamp = HashMap<String, Int>(); private var clock = 0
        override fun files() = files.keys.toSet()
        override fun read(relpath: String) = files[relpath]
        override fun write(relpath: String, bytes: ByteArray) { files[relpath] = bytes; stamp[relpath] = ++clock }
        override fun delete(relpath: String) { files.remove(relpath) }
        override fun siblingNames(relpath: String) = files.keys.filter { it.substringBeforeLast('/', "") == relpath.substringBeforeLast('/', "") }.map { it.substringAfterLast('/') }.toSet()
        override fun stat(relpath: String) = files[relpath]?.let { "${it.size}:${stamp[relpath]}" }
        fun put(p: String, t: String) = write(p, t.toByteArray())
        fun text(p: String) = files[p]?.let { String(it) }
    }

    /** One device: eusafe's carry folder (null: eusafe not here, or its door shut), eusync's own keeping, its agreements. */
    private class Device(var eusafe: Folder? = Folder()) {
        val kept = Folder(); val state = HashMap<String, FileState>()
        fun quick(c: Cloud) = VaultPass.run(eusafe, kept, c, state)
        val waiting get() = VaultPass.waiting(eusafe!!, state)
    }

    private fun computerWithVault() = Device().apply {
        eusafe!!.put("eulock.json", """{"kind":"eulock-vault","keyId":"abc"}""")
        eusafe!!.put("vault/desk.eulock", "line-1\nline-2\n")
        eusafe!!.put("files/a.eufile.0001", "a picture, sealed")
    }

    @Test fun `a new vault leaves the computer and reaches a phone that never heard of one`() {
        val c = Cloud(); val desk = computerWithVault()
        assertEquals(true, desk.waiting)
        assertEquals(3, desk.quick(c).result!!.pushed)
        assertEquals("sent, and eusafe can say so", false, desk.waiting)

        // the phone's eusafe has not been opened yet, so eusync may not reach its folder: what arrives waits
        val phone = Device(eusafe = null)
        assertEquals(3, phone.quick(c).result!!.pulled)
        assertEquals("line-1\nline-2\n", phone.kept.text("eulock/vault/desk.eulock"))
        // "Bring it back with eusync" opens the door, and the same ask hands it over
        phone.eusafe = Folder()
        val o = phone.quick(c)
        assertEquals(3, o.adopted); assertTrue(o.moved); assertFalse(o.failed)
        assertEquals("line-1\nline-2\n", phone.eusafe!!.text("vault/desk.eulock"))
        assertNotNull(phone.eusafe!!.files["files/a.eufile.0001"]); assertNotNull(phone.eusafe!!.files["eulock.json"])
        assertTrue(phone.kept.files.isEmpty())
        assertNull("nothing was sent back over it", o.result!!.pushed.takeIf { it > 0 })
    }

    @Test fun `a change on either side is on the other after a quick sync of each`() {
        val c = Cloud(); val desk = computerWithVault(); val phone = Device()
        desk.quick(c); phone.quick(c)
        // the computer
        desk.eusafe!!.put("vault/desk.eulock", "line-1\nline-2\nnew password\n")
        desk.quick(c); phone.quick(c)
        assertEquals("line-1\nline-2\nnew password\n", phone.eusafe!!.text("vault/desk.eulock"))
        // the phone, in its own file
        phone.eusafe!!.put("vault/phone.eulock", "from the phone\n")
        assertEquals(true, phone.waiting)
        phone.quick(c); desk.quick(c)
        assertEquals("from the phone\n", desk.eusafe!!.text("vault/phone.eulock"))
        assertEquals(false, desk.waiting); assertEquals(false, phone.waiting)
    }

    @Test fun `it runs minutes after a family pass, whose agreements it shares`() {
        val c = Cloud(); val desk = computerWithVault(); val state = desk.state
        SuitePass(SuiteTree(mapOf("eulock" to desk.eusafe!!), desk.kept), c).run(state)
        val moved = c.moved
        desk.quick(c); assertEquals("nothing is sent twice", moved, c.moved)
        desk.eusafe!!.put("vault/desk.eulock", "line-1\nline-2\nafter the pass\n")
        desk.quick(c)
        assertEquals("line-1\nline-2\nafter the pass\n", c.text("eusuite/eulock/vault/desk.eulock"))
        val before = c.moved
        SuitePass(SuiteTree(mapOf("eulock" to desk.eusafe!!), desk.kept), c).run(state)
        assertEquals(before, c.moved)
    }

    @Test fun `quiet, it lists the vault's own folders and moves nothing`() {
        val c = Cloud(); val desk = computerWithVault()
        // a big record and a big family folder beside it
        for (i in 1..300) { c.files["cabinets/f$i/n.md"] = ByteArray(1); c.files["eusuite/euweather/p$i/x.jsonl"] = ByteArray(1); c.files["eusuite/eulock/backups/b$i/part"] = ByteArray(1) }
        desk.quick(c); c.lists = 0; c.moved = 0
        val o = desk.quick(c)
        assertFalse(o.moved); assertEquals(0, c.moved)
        assertEquals("the root, eusuite, eulock, vault, files", 5, c.lists)
        assertNull(VaultPass.note(o))
    }

    @Test fun `backups and what is kept for single rooms are left alone, both ways`() {
        val c = Cloud(); val desk = computerWithVault()
        desk.eusafe!!.put("backups/eumeter/1", "large"); desk.eusafe!!.put("with/room/x.eushare", "for a room"); desk.eusafe!!.put("with/.on", "")
        c.files["eusuite/eulock/backups/other"] = ByteArray(3)
        desk.quick(c)
        assertTrue(c.files.keys.filter { it.startsWith("eusuite/") }.all { "/vault/" in it || "/files/" in it || it.endsWith("eulock.json") || it.endsWith("backups/other") })
        assertNull(desk.eusafe!!.files["backups/other"])
        assertEquals(false, desk.waiting)
        assertTrue(desk.state.keys.none { "backups" in it })
    }

    @Test fun `no connection is said, and the next run carries on`() {
        val c = Cloud().apply { down = true }; val desk = computerWithVault()
        val o = desk.quick(c)
        assertTrue(o.failed); assertTrue(VaultPass.problem(o)!!.contains("NOT carried")); assertTrue(VaultPass.note(o)!!.contains("No internet connection"))
        assertEquals("still waiting, not called kept", true, desk.waiting)
        c.down = false
        assertFalse(desk.quick(c).failed); assertEquals(false, desk.waiting)
    }

    @Test fun `cut short by a large attachment, the passwords are already across`() {
        val c = Cloud().apply { left = 2 }; val desk = computerWithVault()
        assertTrue(desk.quick(c).failed)
        assertNotNull(c.files["eusuite/eulock/vault/desk.eulock"]); assertNotNull(c.files["eusuite/eulock/eulock.json"])
        assertNull(c.files["eusuite/eulock/files/a.eufile.0001"])
    }

    /** eusafe did not answer for one run, so that run's news waited with eusync. It must reach eusafe, and never be undone by eusafe's older copy. */
    @Test fun `news that waited is joined to eusafe's own copy, not dropped and then overwritten`() {
        val c = Cloud(); val desk = computerWithVault(); val phone = Device()
        desk.quick(c); phone.quick(c)
        desk.eusafe!!.put("vault/desk.eulock", "line-1\nline-2\nnew\n"); desk.quick(c)
        val safe = phone.eusafe; phone.eusafe = null; phone.quick(c)          // the run it missed
        phone.eusafe = safe; phone.quick(c)
        assertEquals("line-1\nline-2\nnew\n", safe!!.text("vault/desk.eulock"))
        assertEquals("line-1\nline-2\nnew\n", c.text("eusuite/eulock/vault/desk.eulock"))
    }

    @Test fun `an erased file stays erased`() {
        assertArrayEquals(ByteArray(0), MirrorSync.mergeCarried("eulock/files/a.eufile.0001", ByteArray(0), "x".toByteArray()))
        assertNull(MirrorSync.mergeCarried("eulock/eulock.json", "a".toByteArray(), "b".toByteArray()))
    }

    @Test fun `with no vault anywhere it finds nothing and says nothing`() {
        val c = Cloud(); c.files["data.json"] = ByteArray(2)
        val phone = Device(eusafe = null); val o = phone.quick(c)
        assertFalse(o.failed); assertFalse(o.moved); assertEquals(1, c.lists); assertNull(VaultPass.note(o))
        assertNull(VaultPass.waiting(Folder(), phone.state))
    }
}
