package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VaultTest {
    @get:Rule val tmp = TemporaryFolder()

    private var now = 1_731_700_000_000L
    private val clock = { now }

    private fun session(phrase: Phrase, device: String, local: File, folder: File?) =
        VaultSession(VaultKeys.of(phrase), device, FileFolder(local), folder?.let { FileFolder(it) }, clock)
            .also { it.refresh() }

    private fun login(title: String, password: String = "pw-$title") = EntryDraft(title = title, user = "me", password = password)

    @Test fun savesReadsAndKeepsHistory() {
        val p = Phrase.generate()
        val s = session(p, "aaaa000000000001", tmp.newFolder("local"), tmp.newFolder("sync", "eulock"))
        val uid = s.save(null, login("Bank"))
        now += 1000
        s.save(uid, login("Bank", "newer"))
        val h = s.state.entry(uid)!!
        assertEquals(2, h.versions.size)
        assertEquals("newer", h.current.password)
        assertEquals("pw-Bank", h.versions.first().password)
        assertTrue(s.folderStatus is VaultSession.FolderStatus.Ok)
        assertFalse(s.pending)
    }

    /** THE recovery promise: phrase + the synced folder alone rebuild everything. */
    @Test fun recoversFromTheFolderAloneOnANewDevice() {
        val p = Phrase.generate()
        val sync = tmp.newFolder("sync", "eulock")
        val phone = session(p, "phone00000000001", tmp.newFolder("phoneLocal"), sync)
        val a = phone.save(null, login("Mail"))
        val b = phone.save(null, EntryDraft(kind = EntryVersion.KIND_NOTE, title = "Safe", notes = "4-8-15-16"))
        phone.delete(b)
        // Every device is gone; only the synced folder and the written-down words remain.
        val typed = p.words().joinToString(" ")
        val back = PhraseReader.read(typed).phrase!!
        val fresh = session(back, "newdevice0000001", tmp.newFolder("newLocal"), sync)
        assertEquals("pw-Mail", fresh.state.entry(a)!!.current.password)
        assertTrue(fresh.state.entry(b)!!.deleted)
        assertEquals("4-8-15-16", fresh.state.entry(b)!!.versions.first().notes)
    }

    @Test fun twoDevicesNeverWriteTheSameFileAndBothSeeEverything() {
        val p = Phrase.generate()
        val sync = tmp.newFolder("sync", "eulock")
        val one = session(p, "one0000000000001", tmp.newFolder("l1"), sync)
        val two = session(p, "two0000000000002", tmp.newFolder("l2"), sync)
        one.save(null, login("A")); two.save(null, login("B"))
        one.refresh(); two.refresh()
        assertEquals(setOf("A", "B"), one.state.live.map { it.current.title }.toSet())
        assertEquals(setOf("A", "B"), two.state.live.map { it.current.title }.toSet())
        assertEquals(listOf("one0000000000001.eulock", "two0000000000002.eulock"), FileFolder(sync).vaultFiles())
    }

    @Test fun aDeviceFileMissingFromTheFolderIsPutBack() {
        val p = Phrase.generate()
        val sync = tmp.newFolder("sync", "eulock")
        val one = session(p, "one0000000000001", tmp.newFolder("l1"), sync)
        val two = session(p, "two0000000000002", tmp.newFolder("l2"), sync)
        two.save(null, login("From two"))
        one.refresh()
        val twoFile = File(sync, "vault/two0000000000002.eulock")
        val original = twoFile.readText()
        twoFile.delete()                                  // someone tidied the folder
        one.refresh()
        assertEquals(original, twoFile.readText())
        // A fresh device with only the folder still sees it.
        val three = session(p, "three00000000003", tmp.newFolder("l3"), sync)
        assertEquals(listOf("From two"), three.state.live.map { it.current.title })
    }

    @Test fun anEditWinsOverWhatItsEditorSawEvenWithAClockBehind() {
        val p = Phrase.generate()
        val sync = tmp.newFolder("sync", "eulock")
        val ahead = session(p, "ahead00000000001", tmp.newFolder("l1"), sync)
        now += 3_600_000                                   // this device's clock is an hour ahead
        val uid = ahead.save(null, login("X", "from-ahead"))
        now -= 3_600_000
        val behind = session(p, "behind0000000001", tmp.newFolder("l2"), sync)
        behind.save(uid, login("X", "edited-later"))
        ahead.refresh()
        assertEquals("edited-later", ahead.state.entry(uid)!!.current.password)
    }

    @Test fun aMissingFolderLosesNothingAndCatchesUp() {
        val p = Phrase.generate()
        val local = tmp.newFolder("local")
        val gone = File(tmp.root, "not-there-yet/eulock")
        val s = VaultSession(VaultKeys.of(p), "dev0000000000001", FileFolder(local), BrokenFolder(), clock).also { it.refresh() }
        s.save(null, login("Offline"))
        assertTrue(s.pending)
        assertTrue(s.folderStatus is VaultSession.FolderStatus.Unavailable)
        // Folder comes back (here: a real one) → the next refresh copies everything.
        gone.mkdirs()
        val s2 = session(p, "dev0000000000001", local, gone)
        assertFalse(s2.pending)
        assertEquals(1, FileFolder(gone).readVault("dev0000000000001.eulock")!!.lines().count { it.isNotBlank() })
    }

    @Test fun conflictCopiesAndCutOffLinesAreHarmless() {
        val p = Phrase.generate()
        val sync = tmp.newFolder("sync", "eulock")
        val s = session(p, "dev0000000000001", tmp.newFolder("l1"), sync)
        s.save(null, login("One")); s.save(null, login("Two"))
        val f = FileFolder(sync)
        val text = f.readVault("dev0000000000001.eulock")!!
        // A sync tool's conflict copy, and a cut-off write at the end of another copy.
        f.writeVault("dev0000000000001 (1).eulock", text)
        val lastLine = text.trim().lines().last()
        f.writeVault("dev0000000000001.conflict-1.eulock", text + lastLine.take(lastLine.length / 2) + "\n")
        val r = session(p, "reader0000000001", tmp.newFolder("l2"), sync)
        assertEquals(setOf("One", "Two"), r.state.live.map { it.current.title }.toSet())
        assertEquals(2, r.state.versionCount)
    }

    @Test fun aDamagedLineIsReportedAndItsNeighboursSurvive() {
        val p = Phrase.generate()
        val sync = tmp.newFolder("sync", "eulock")
        val s = session(p, "dev0000000000001", tmp.newFolder("l1"), sync)
        s.save(null, login("Before")); s.save(null, login("Broken")); s.save(null, login("After"))
        val f = FileFolder(sync)
        val lines = f.readVault("dev0000000000001.eulock")!!.trim().lines().toMutableList()
        lines[1] = lines[1].dropLast(8) + "AAAAAAA="
        f.writeVault("dev0000000000001.eulock", lines.joinToString("\n", postfix = "\n"))
        val r = session(p, "reader0000000001", tmp.newFolder("l2"), sync)
        assertEquals(setOf("Before", "After"), r.state.live.map { it.current.title }.toSet())
        assertTrue(r.state.problems.single().contains("1 line damaged"))
    }

    @Test fun neverWritesIntoAnotherPhrasesVault() {
        val sync = tmp.newFolder("sync", "eulock")
        session(Phrase.generate(), "dev0000000000001", tmp.newFolder("l1"), sync).save(null, login("Theirs"))
        val before = sync.walkTopDown().filter { it.isFile }.associate { it.path to it.readText() }
        val mine = session(Phrase.generate(), "dev0000000000002", tmp.newFolder("l2"), sync)
        assertTrue(mine.folderStatus is VaultSession.FolderStatus.OtherVault)
        mine.save(null, login("Mine"))
        val after = sync.walkTopDown().filter { it.isFile }.associate { it.path to it.readText() }
        assertEquals(before, after)
        assertTrue(mine.pending)
    }

    @Test fun recognisesAnotherPhrasesVaultEvenWithoutItsHeader() {
        val sync = tmp.newFolder("sync", "eulock")
        session(Phrase.generate(), "dev0000000000001", tmp.newFolder("l1"), sync).save(null, login("Theirs"))
        File(sync, Layout.HEADER).delete()
        val mine = session(Phrase.generate(), "dev0000000000002", tmp.newFolder("l2"), sync)
        assertTrue(mine.folderStatus is VaultSession.FolderStatus.OtherVault)
        assertFalse(File(sync, Layout.HEADER).exists())
    }

    @Test fun aNewerFormatIsReadOnly() {
        val p = Phrase.generate()
        val sync = tmp.newFolder("sync", "eulock")
        session(p, "dev0000000000001", tmp.newFolder("l1"), sync).save(null, login("Old"))
        File(sync, Layout.HEADER).writeText("""{"kind":"eulock-vault","format":2,"keyId":"${VaultKeys.of(p).keyId}"}""")
        val s = session(p, "dev0000000000002", tmp.newFolder("l2"), sync)
        assertTrue(s.readOnly)
        assertTrue(runCatching { s.save(null, login("New")) }.isFailure)
    }

    @Test fun unknownFieldsSurviveAnEdit() {
        val p = Phrase.generate()
        val keys = VaultKeys.of(p)
        val sync = tmp.newFolder("sync", "eulock")
        // A version written by a future eulock with a field this one doesn't know.
        val future = org.json.JSONObject(
            """{"v":1,"uid":"u1","dev":"future0000000001","seq":1,"at":1,"kind":"login","title":"F","passkey":{"id":"abc"}}""")
        FileFolder(sync).writeVault("future0000000001.eulock",
            Seal.seal(keys, future.toString().toByteArray(), java.security.SecureRandom()) + "\n")
        val s = session(p, "dev0000000000001", tmp.newFolder("l1"), sync)
        s.save("u1", EntryDraft(title = "F edited"))
        assertEquals("abc", s.state.entry("u1")!!.current.json.getJSONObject("passkey").getString("id"))
    }

    @Test fun restoreAndUndeleteAppendNewVersions() {
        val p = Phrase.generate()
        val s = session(p, "dev0000000000001", tmp.newFolder("l1"), tmp.newFolder("sync", "eulock"))
        val uid = s.save(null, login("R", "first"))
        s.save(uid, login("R", "second"))
        s.restore(s.state.entry(uid)!!.versions.first())
        assertEquals("first", s.state.entry(uid)!!.current.password)
        s.delete(uid)
        assertTrue(s.state.entry(uid)!!.deleted)
        s.undelete(uid)
        assertFalse(s.state.entry(uid)!!.deleted)
        assertEquals("first", s.state.entry(uid)!!.current.password)
        assertEquals(5, s.state.entry(uid)!!.versions.size)
    }

    @Test fun writesTheReadmeAndHeaderOnce() {
        val p = Phrase.generate()
        val sync = tmp.newFolder("sync", "eulock")
        session(p, "dev0000000000001", tmp.newFolder("l1"), sync)
        assertEquals(VaultKeys.of(p).keyId, Layout.parseHeader(File(sync, Layout.HEADER).readText())!!.keyId)
        assertTrue(File(sync, Layout.README).readText().contains("Recover.java"))
    }

    private class BrokenFolder : VaultFolder {
        override val label = "broken"
        override fun readText(name: String): String? = throw java.io.IOException("folder unavailable")
        override fun writeText(name: String, text: String) = throw java.io.IOException("folder unavailable")
        override fun vaultFiles(): List<String> = throw java.io.IOException("folder unavailable")
        override fun readVault(name: String): String? = throw java.io.IOException("folder unavailable")
        override fun writeVault(name: String, text: String) = throw java.io.IOException("folder unavailable")
    }
}
