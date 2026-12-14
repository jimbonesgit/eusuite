package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * OLD MEETS NEW (docs/EUSAFE.md §14.3). Vault folders kept as files in src/test/resources/fixtures, each with
 * what it must be read as (expected.json). The newest code opens every one of them, for ever:
 *
 *  - first-build, later-eusafe: written by ANOTHER implementation of the written format (make_fixtures.py,
 *    Python), so they also hold the format to docs/EUSAFE_FORMAT.md and not to this code's own habits;
 *  - written-2026-12-14: written by this code on that day, every kind and every mark. A change that can no
 *    longer read what was written then fails here.
 *
 * And what a LATER eusafe writes survives THIS one: a kind and keys it does not know are shown as far as
 * they can be, carried through every change it makes, and never written back poorer.
 */
class FixturesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val fixtures = File("src/test/resources/fixtures").absoluteFile

    private class Fixture(val dir: File) {
        val expected = JSONObject(File(dir, "expected.json").readText())
        val words: String = expected.getString("words")
        val keys: VaultKeys get() = VaultKeys.of((PhraseReader.read(words).phrase ?: error("the fixture's words do not read")))
    }

    private fun fixture(name: String) = Fixture(File(fixtures, name).also { assertTrue("the fixture $name is there", File(it, "expected.json").isFile) })

    /** A working copy: the fixture itself is never opened for writing. */
    private fun copy(f: Fixture): File = File(tmp.newFolder(), "eulock").also { Hard.copyTree(File(f.dir, "eulock"), it) }

    private fun open(f: Fixture, folder: File, device: String = "new0000000000009"): VaultSession {
        var now = 1_900_000_000_000L
        return VaultSession(f.keys, device, FileFolder(tmp.newFolder()), FileFolder(folder), { now++ }, Hard.Seeded(5)).also { it.refresh() }
    }

    companion object {
        /** An entry as expected.json states it. */
        fun summary(h: EntryHistory): JSONObject = h.current.let { c ->
            JSONObject().put("uid", h.uid).put("kind", c.json.optString("kind")).put("title", c.title).put("user", c.user).put("password", c.password)
                .put("notes", c.notes).put("totp", c.totp).put("urls", JSONArray(c.urls)).put("deleted", h.deleted)
                .put("fields", JSONArray(c.fields.map { JSONArray(listOf(it.name, it.value, it.hidden)) }))
                .put("fav", c.favourite).put("tags", JSONArray(c.tags)).put("archived", c.archived)
                .put("order", JSONArray(h.versions.map { "${it.dev}:${it.seq}" }))
        }
        private val STATED = setOf("uid", "kind", "title", "user", "password", "notes", "totp", "urls", "deleted", "fields", "fav", "tags", "archived", "order")
    }

    private fun assertReadsAsExpected(f: Fixture, state: VaultState, what: String) {
        assertEquals("$what: nothing reported wrong", emptyList<String>(), state.problems)
        val want = f.expected.getJSONArray("entries").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.associateBy { it.getString("uid") }
        assertEquals("$what: the entries", want.keys.toSortedSet(), state.entries.map { it.uid }.toSortedSet())
        for (h in state.entries) {
            val w = want.getValue(h.uid); val got = summary(h)
            for (k in STATED) assertEquals("$what: ${w.getString("title")}: $k", VaultReader.canon(w.get(k)), VaultReader.canon(got.get(k)))
            // every key the writer put in the entry is still there, as it was written
            w.optJSONObject("raw")?.let { raw -> for (k in raw.keySet()) assertEquals("$what: ${w.getString("title")}: the key \"$k\" as written", VaultReader.canon(raw.get(k)), VaultReader.canon(h.current.json.opt(k))) }
        }
    }

    private fun everyFixture() = fixtures.listFiles { d -> File(d, "expected.json").isFile }!!.sortedBy { it.name }.map { Fixture(it) }

    @Test fun everyFixtureOpensAsItWasWritten() {
        val all = everyFixture()
        assertTrue("the fixtures are there: ${all.map { it.dir.name }}", all.map { it.dir.name }.containsAll(listOf("first-build", "later-eusafe", "written-2026-12-14")))
        for (f in all) {
            assertEquals("${f.dir.name}: the key id of its words", f.expected.getString("keyId"), f.keys.keyId)
            val folder = copy(f)
            val before = Hard.tree(folder)
            // read where it lies, with nothing written
            val asRead = FileFolder(folder).let { d -> VaultReader.read(f.keys, d.vaultFiles().map { it to d.readVault(it).orEmpty() }) }
            assertReadsAsExpected(f, asRead, "${f.dir.name}, read in place")
            // opened by a new device with the words
            val s = open(f, folder)
            assertReadsAsExpected(f, s.state, "${f.dir.name}, opened by a new device")
            assertTrue("${f.dir.name}: taken as this vault", s.folderStatus is VaultSession.FolderStatus.Ok && !s.readOnly)
            // …which changed no byte of any file that was there
            val after = Hard.tree(folder)
            for ((path, bytes) in before) if (path != "README.txt") assertEquals("${f.dir.name}: $path is as it was", bytes, after[path])
            // and the recovery program, from the folder as it was written
            val pristine = copy(f)
            Hard.Recover.agrees("${f.dir.name}, by the recovery program", asRead, Hard.Recover.run(pristine, f.words))
            assertEquals("${f.dir.name}: the recovery program writes nothing", before.keys, Hard.tree(pristine).keys)
        }
    }

    @Test fun whatALaterEusafeWroteSurvivesEveryChangeThisOneMakes() {
        val f = fixture("later-eusafe")
        val folder = copy(f)
        val s = open(f, folder)
        val want = f.expected.getJSONArray("entries").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.associate { it.getString("uid") to it.getJSONObject("raw") }
        val ours = setOf("v", "uid", "dev", "seq", "at", "deleted", "kind", "title", "user", "password", "urls", "notes", "totp", "fields", "fav", "tags", "archived")

        fun carried(uid: String, after: String, changed: Set<String> = emptySet()) {
            val now = s.state.entry(uid)!!.current.json; val raw = want.getValue(uid)
            for (k in raw.keySet()) if (k !in setOf("dev", "seq", "at") && k !in changed)
                assertEquals("after $after: \"$k\" of \"${raw.getString("title")}\"", VaultReader.canon(raw.get(k)), VaultReader.canon(now.opt(k)))
            assertTrue("after $after: the keys this eusafe does not know are all there", now.keySet().containsAll(raw.keySet().filter { it !in ours }))
        }

        val passkey = want.keys.single { want.getValue(it).getString("kind") == "passkey" }
        val shop = want.keys.single { want.getValue(it).getString("kind") == "login" }

        // an entry of a kind this eusafe does not know: it is an entry, shown with what can be shown
        val shown = s.state.entry(passkey)!!.current
        assertEquals("Example passkey", shown.title)
        assertFalse("it is not taken for a login (it never fills)", s.state.logins.any { it.uid == passkey })

        // marks, delete, undelete: the content untouched
        s.mark(passkey) { it.copy(favourite = false, tags = it.tags + "kept") }
        carried(passkey, "a mark", setOf("fav", "tags"))
        assertEquals("an entry numbered by a later eusafe keeps its number", 2, s.state.entry(passkey)!!.current.json.getInt("v"))
        s.delete(passkey); carried(passkey, "delete", setOf("fav", "tags", "deleted"))
        s.undelete(passkey); carried(passkey, "undelete", setOf("fav", "tags"))

        // an edit of a login: what the editor knows changes, what it does not know stays, inside extra fields too
        val cur = s.state.entry(shop)!!.current
        s.save(shop, EntryDraft.of(cur).copy(password = "a new one", fields = EntryDraft.of(cur).fields.map { if (it.name == "Answer") it.copy(value = "green") else it }))
        carried(shop, "an edit", setOf("password", "fields"))
        val fields = s.state.entry(shop)!!.current.json.getJSONArray("fields")
        assertEquals("date", fields.getJSONObject(0).getString("type")); assertEquals(2, fields.getJSONObject(0).getInt("order"))
        assertEquals("text", fields.getJSONObject(1).getString("type")); assertEquals("green", fields.getJSONObject(1).getString("value"))
        // a field taken away and another put first: each remaining field keeps its own
        val e2 = EntryDraft.of(s.state.entry(shop)!!.current)
        s.save(shop, e2.copy(fields = listOf(EntryVersion.Field("New", "n", false)) + e2.fields.filter { it.name == "Answer" }))
        val f2 = s.state.entry(shop)!!.current.json.getJSONArray("fields")
        assertFalse(f2.getJSONObject(0).has("type")); assertEquals("text", f2.getJSONObject(1).getString("type"))
        // restoring the first version brings its unknown keys back as they were
        s.restore(s.state.entry(shop)!!.versions.first())
        carried(shop, "a restore")

        assertEquals(emptyList<String>(), s.state.problems)
        // and another device, and the recovery program, read all of it
        val other = open(f, folder, "other00000000008")
        assertEquals(Hard.fingerprint(s.state), Hard.fingerprint(other.state))
        val r = Hard.Recover.run(folder, f.words)
        Hard.Recover.agrees("after this eusafe's changes", other.state, r)
        assertTrue("the recovery program prints what it does not know too:\n${r.out}", r.out.contains("(passkey): ") && r.out.contains("example.org") && r.out.contains("(strength): 4"))
    }

    /**
     * Writes written-<today> when it is not there (and fails, so that it is looked at and committed). The
     * committed one is what [everyFixtureOpensAsItWasWritten] holds every later eusafe to.
     */
    @Test fun todaysFixtureIsThere() {
        val name = "written-2026-12-14"
        if (File(fixtures, "$name/expected.json").isFile) return
        val entropy = ByteArray(32) { (0xA0 + it).toByte() }
        val folder = File(fixtures, "$name/eulock")
        var now = 1_797_000_000_000L
        val keys = VaultKeys.of(entropy)
        val a = VaultSession(keys, "phone00000000001", FileFolder(tmp.newFolder()), FileFolder(folder), { now += 1000; now }, Hard.Seeded(1)).also { it.refresh() }
        val ids = Kinds.ALL.associate { k -> k.id to a.save(null, KindsTest.full(k)) }
        a.mark(ids.getValue("card")) { Marks(true, listOf("travel", "work"), false) }
        a.mark(ids.getValue("server")) { it.copy(archived = true) }
        a.delete(ids.getValue("membership"))
        a.save(ids.getValue("login"), KindsTest.full(Kinds.ALL.first { it.id == "login" }).copy(password = "changed once ✓"))
        Made.hold(a, "https://shop.example.com", null, "made-for-the-shop-1")
        SiteMemory.remember(a, "https://shop.example.com", null, Choice(18, symbols = false))
        val b = VaultSession(keys, "desk000000000002", FileFolder(tmp.newFolder()), FileFolder(folder), { now += 1000; now }, Hard.Seeded(2)).also { it.refresh() }
        b.save(ids.getValue("note"), KindsTest.full(Kinds.ALL.first { it.id == "note" }).copy(notes = "edited on the desk\nsecond line"))
        b.importItems(listOf(Import.Item("x1", EntryDraft(title = "Brought in", user = "me", password = "third", urls = listOf("https://in.example.com")), history = listOf(1_700_000_000_000L to "first", 1_750_000_000_000L to "second"), category = "Login")))
        a.refresh()
        a.restore(a.state.entry(ids.getValue("login"))!!.versions.first())
        b.refresh()
        assertEquals(emptyList<String>(), b.state.problems)
        File(fixtures, "$name/expected.json").writeText(JSONObject().put("note", "written by eusafe-core as it stood on 2026-12-14: every kind, marks, a deleted and an archived entry, a held password, a site's settings, an import with its history, two devices")
            .put("words", Phrase(entropy).words().joinToString(" ")).put("keyId", keys.keyId)
            .put("entries", JSONArray(b.state.entries.map { summary(it) })).toString(1) + "\n")
        fail("the fixture $name was not there and has been written: look at it and commit it")
    }
}
