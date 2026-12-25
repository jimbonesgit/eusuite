package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * WHAT A MEMBER OF A SHARED ROOM CAN PUT ON THE OTHERS' DEVICES (docs/EUSYNC_SPEC.md §17; [PeoplePass]): sealed lines of a
 * collection, bounded, and nothing else; and nothing of one room goes on into another. Made-up rooms, folders as storage.
 */
class PeopleBoundTest {
    @get:Rule val tmp = TemporaryFolder()
    private val cid = "c".repeat(32); private val mine = "a".repeat(32)
    private class Room(val root: File) : Endpoint {
        val fetched = ArrayList<String>(); var claims: Long? = null
        fun put(path: String, bytes: ByteArray = "ESK1 made up\n".toByteArray()) { File(root, path).apply { parentFile.mkdirs() }.writeBytes(bytes) }
        fun all() = root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).path }.toSortedSet()
        override val rootRef = ""
        private fun f(ref: String) = if (ref.isEmpty()) root else File(root, ref)
        private fun ref(d: String, n: String) = if (d.isEmpty()) n else "$d/$n"
        override fun list(dirRef: String) = f(dirRef).listFiles().orEmpty().map { Endpoint.Entry(ref(dirRef, it.name), it.name, it.isDirectory, if (it.isDirectory) null else Digest.md5(it.readBytes()), claims ?: it.length()) }
        override fun download(ref: String) = f(ref).readBytes().also { fetched += ref }
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { f(ref(dirRef, name)).writeBytes(bytes); return ref(dirRef, name) to Digest.md5(bytes) }
        override fun uploadUpdate(ref: String, bytes: ByteArray): String? { f(ref).writeBytes(bytes); return Digest.md5(bytes) }
        override fun createDir(parentRef: String, name: String) = ref(parentRef, name).also { f(it).mkdirs() }
        override fun delete(ref: String) { f(ref).delete() }
    }

    @Test fun `what is not a collection's file is not fetched, not kept, and never goes on into another room`() {
        val a = Room(tmp.newFolder("room-a")); val b = Room(tmp.newFolder("room-b")); val carry = tmp.newFolder("carry"); val keptDir = tmp.newFolder("people-elsewhere"); val kept = FileTree(keptDir)
        val eusafe = CarryFolderTree(carry)
        a.put("eusuite/eulock/$cid/devb.eushare"); a.put("eusuite/eulock/$cid/devb.eushare.0002")
        for (p in listOf("eusuite/other/film.bin", "eusuite/euweather/places/x.jsonl", "eusuite/eulock/$cid/deep/er/x.eushare", "eusuite/eulock/$cid/x.bin", "eusuite/eulock/$cid/.lent", "eusuite/eulock/loose.eushare",
            "eusuite/eulock/vault/x.eulock", "eusuite/eulock/not-a-collection/x.eushare", "eusuite/top.bin")) a.put(p, ByteArray(50_000))
        // what an older eusync had already taken from a room
        File(keptDir, "other").mkdirs(); File(keptDir, "other/before.bin").writeText("junk")
        File(carry, "with/${PeoplePass.tag("b")}/$mine").mkdirs(); File(carry, "with/${PeoplePass.tag("b")}/$mine/me.eushare").writeText("ESK1 mine\n")
        val sa = hashMapOf("eusuite/other/before.bin" to FileState("r", "s", "m")); val sb = HashMap<String, FileState>()
        repeat(2) { assertNull(PeoplePass.run(eusafe, "a", kept, a, sa).error); assertNull(PeoplePass.run(eusafe, "b", kept, b, sb).error) }
        assertEquals(listOf("eusuite/eulock/$cid/devb.eushare", "eusuite/eulock/$cid/devb.eushare.0002"), a.fetched.sorted())
        assertEquals("room b holds what this person shares there, and nothing of room a", setOf("eusuite/eulock/$mine/me.eushare"), b.all().toSet())
        assertEquals("eusync keeps nothing of a room", emptySet<String>(), kept.files())
        assertEquals("nothing is said of it either", emptySet<String>(), sa.keys.filter { !it.startsWith("eusuite/eulock/$cid/") }.toSet())
        assertEquals(11, a.all().size)
        assertEquals(setOf("with/${PeoplePass.tag("a")}/$cid/devb.eushare", "with/${PeoplePass.tag("a")}/$cid/devb.eushare.0002", "with/${PeoplePass.tag("b")}/$mine/me.eushare"), eusafe.files())
    }

    @Test fun `a room keeps no more than its bound on this device, whatever it holds, and says so`() {
        val a = Room(tmp.newFolder("room-a")); a.claims = PeoplePass.MAX_FILE   // (each says it is 8 MB: nothing of that size is written)
        for (c in 0 until 20) for (n in 0 until 4) a.put("eusuite/eulock/%032x/d$n.eushare".format(c))
        val said = ArrayList<String>(); val eusafe = CarryFolderTree(tmp.newFolder("carry"))
        assertNull(PeoplePass.run(eusafe, "a", FileTree(tmp.newFolder("kept")), a, HashMap(), onRefused = { said += it }).error)
        assertEquals((PeoplePass.MAX_ROOM / PeoplePass.MAX_FILE).toInt(), a.fetched.size)
        assertTrue("$said", said.isNotEmpty() && said.all { "256 MB a room" in it }); assertEquals(80, a.all().size)
    }

    /** eusafe's Travel: the vault's names, sizes and hashes go from what eusync agreed, and stay gone at every run until it is taken again. */
    @Test fun `a pass on a device the vault has left forgets what was agreed about it and keeps the rest`() {
        val c = Room(tmp.newFolder("record")); c.put("eusuite/eulock/vault/x.eulock"); c.put("eusuite/eulock/backups/b.euc"); c.put("eusuite/euweather/places/p.jsonl", "{}\n".toByteArray())
        val carry = tmp.newFolder("carry"); val kept = FileTree(tmp.newFolder("kept")); val state = HashMap<String, FileState>()
        fun suite() = SuitePass(SuiteTree(mapOf("eulock" to PeoplePass.own(CarryFolderTree(carry))), kept), c).run(state)
        assertFalse(suite().vaultLeft); assertTrue(state.keys.any(VaultPass::isVault)); assertEquals(true, VaultPass.stored(state, 5))
        assertTrue(VaultPass.leave(kept)); File(carry, "vault").deleteRecursively()
        assertTrue(suite().vaultLeft); assertTrue(VaultPass.run(CarryFolderTree(carry), kept, c, state).vaultLeft)
        assertEquals(setOf("eusuite/eulock/backups/b.euc", "eusuite/euweather/places/p.jsonl"), state.keys)
        assertFalse("nothing of the vault came back", File(carry, "vault/x.eulock").exists()); assertTrue("eusuite/eulock/vault/x.eulock" in c.all())
        VaultPass.take(kept); assertFalse(VaultPass.run(CarryFolderTree(carry), kept, c, state).vaultLeft)
        assertTrue(File(carry, "vault/x.eulock").isFile); assertEquals(true, VaultPass.stored(state, 5))
    }
}
