package com.eumeter.keys.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * SHARING AGAINST ANOTHER IMPLEMENTATION: `fixtures/sharing/` was written by `make_share_fixtures.py` (Python's
 * `cryptography`) from docs/EUSAFE_FORMAT.md §18 to §20 alone. eusafe must derive the same keys, make the same
 * code, read the collection that program wrote, go on writing in it, and seal the same box.
 */
class ShareVectorsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dir = File(javaClass.getResource("/fixtures/sharing/vectors.json")!!.toURI()).parentFile
    private val vectors = JSONObject(File(dir, "vectors.json").readText())
    private fun hex(s: String) = Sharing.hexToBytes(s)
    private fun who(i: Int) = vectors.getJSONArray("people").getJSONObject(i)
    private fun identity(i: Int) = VaultKeys.of(hex(who(i).getString("entropy"))).share

    @Test fun theKeysTheWordsAndTheCodeOfThreePhrases() {
        for (i in 0 until 3) {
            val p = who(i); val me = identity(i)
            assertEquals(p.getString("xPub"), me.xPub.toHex()); assertEquals(p.getString("ePub"), me.ePub.toHex())
            val person = me.person(p.getString("name"))
            assertEquals(p.getString("personId"), person.id.toHex())
            assertEquals(p.getJSONArray("words").let { a -> List(a.length()) { a.getString(it) } }, person.words)
            assertEquals(p.getString("code"), PersonCode.make(me, p.getString("name")))
            val read = PersonCode.parse(p.getString("code"))!!
            assertEquals(person, read); assertEquals(p.getString("name"), read.name)
            // (the vault key of the same words is as it was: sharing took nothing from it)
            assertEquals(VaultKeys.keyIdOf(hex(p.getString("entropy"))), VaultKeys.of(hex(p.getString("entropy"))).keyId)
        }
        assertEquals("c60998f8c158339e", VaultKeys.of(ByteArray(32)).keyId)
    }

    @Test fun aCollectionWrittenByTheOtherProgramIsReadAndWrittenOn() {
        val c = vectors.getJSONObject("collection"); val cid = c.getString("cid")
        val folder = tmp.newFolder("eulock"); File(dir, "collection").copyRecursively(folder)
        val files = File(folder, "shared/$cid").listFiles()!!.sortedBy { it.name }.map { it.name to it.readText() }
        for (i in 0..1) {
            val v = ShareReader.read(identity(i), cid, files)
            assertTrue("${v.problems}", v.problems.isEmpty())
            assertEquals("Household", v.name); assertEquals(2, v.tip!!.n); assertEquals(listOf("Ada", "Ben Ö"), v.members.map { it.name })
            assertEquals(c.getJSONArray("kids").let { a -> List(a.length()) { a.getString(it) } }.toSet(), v.keyLines.values.map { it.kid }.toSet())
            assertEquals(c.getJSONArray("lineHashes").let { a -> List(a.length()) { a.getString(it) } }.toSet(), v.lines.map(Sharing::lineHash).toSet())
            val router = v.entries.first { it.uid == "11".repeat(16) }
            assertEquals(2, router.versions.size); assertEquals("second-pw", router.current.password); assertEquals("first-pw", router.versions[0].password)
            assertTrue(router.current.json.getJSONObject("later").getBoolean("kept"))
            assertEquals(identity(1).eKey, router.current.json.getString("by"))
            val wifi = v.entries.first { it.uid == "22".repeat(16) }
            assertEquals("Gästenetz", wifi.current.title); assertEquals("wlan pass ✓", wifi.current.password); assertEquals("guests", wifi.current.field("Network name"))
            assertTrue(v.mine == (i == 0)); assertTrue(v.canWrite)
        }
        val cy = ShareReader.read(identity(2), cid, files)
        assertNull(cy.tip); assertTrue(cy.entries.isEmpty())
        // Ben's eusafe takes it up from the folder and writes; Ada's reads what he wrote and what a later eusafe put there
        var now = 1_800_000_100_000L
        fun open(i: Int, dev: String) = VaultSession(VaultKeys.of(hex(who(i).getString("entropy"))), dev, FileFolder(tmp.newFolder()), FileFolder(tmp.newFolder()), { now += 5; now }, Hard.Seeded(i + 1L)).also {
            it.shareFolders = listOf(ShareDirs(File(folder, "shared"))); it.refresh() }
        val ben = open(1, "dddddddddddddddd")
        assertEquals(cid, ben.state.offered.single().cid)
        ben.acceptShare(cid)
        ben.save("11".repeat(16), EntryDraft.of(ben.state.entry("11".repeat(16))!!.current).copy(password = "third-pw"))
        val ada = open(0, "cccccccccccccccc")
        // (Ada's eusafe finds a collection it owns with no record of it: it is hers to join like any other)
        ada.acceptShare(cid)
        val e = ada.state.entry("11".repeat(16))!!
        assertEquals("third-pw", e.current.password); assertEquals(3, e.versions.size)
        assertTrue(e.current.json.getJSONObject("later").getBoolean("kept"))
        ada.changeShare(cid, remove = setOf(identity(1).eKey))
        ben.refresh()
        assertTrue(ben.shares.views[cid]!!.shutOut)
    }

    @Test fun theSealedPagesBox() {
        val o = vectors.getJSONObject("outsider")
        val d = java.util.Base64.getDecoder()
        assertEquals(o.getString("key"), Outsider.key(o.getString("code"), d.decode(o.getString("salt"))).toHex())
        val sealed = Outsider.seal(o.getString("code"), d.decode(o.getString("salt")), d.decode(o.getString("iv")), o.getString("head"), o.getString("plain").toByteArray())
        assertEquals(o.getString("box"), sealed.getString("box"))
        val page = Outsider.page(sealed)
        assertEquals(VaultReader.canon(JSONObject(o.getString("plain"))), VaultReader.canon(Outsider.open(page, "  " + o.getString("code").uppercase().replace(" ", ", ") + ".")!!))
        assertNull(Outsider.open(page, o.getString("code").replaceFirst(o.getString("code").substringBefore(' '), "zoo")))
    }
}
