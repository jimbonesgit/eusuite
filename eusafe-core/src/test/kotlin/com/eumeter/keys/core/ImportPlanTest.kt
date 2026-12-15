package com.eumeter.keys.core

import com.eumeter.common.SafeFile
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * THE LOOK BEFORE THE YES, AND TAKING AN IMPORT BACK (docs/EUSAFE.md §14.6): what a batch would do is said with
 * nothing written; an unchanged file never undoes a person's own changes; what a file says anew becomes a newer
 * version with the old one kept; an import is undone as a whole through Deleted and the entries' histories, on
 * any device, and a kill at any point of it leaves a vault that opens and an undo that can be finished.
 */
class ImportPlanTest {
    @get:Rule val tmp = TemporaryFolder()
    @After fun noFaultsLeft() { SafeFile.faults = null }

    private val keys get() = VaultKeys.of(ByteArray(32) { (it * 3 + 1).toByte() })
    private class World(val root: File) { val local = File(root, "local"); val sync = File(root, "sync/eulock") }
    private var worlds = 0
    private fun world() = World(tmp.newFolder("w${worlds++}"))
    private fun copyOf(w: World) = World(File(tmp.root, "w${worlds++}")).also { Hard.copyTree(w.root, it.root) }
    private var clock = 1_800_000_000_000L
    private fun open(w: World, device: String = "dev000000000000a", local: File = w.local, seed: Long = 1): VaultSession =
        VaultSession(keys, device, FileFolder(local), FileFolder(w.sync), { clock += 1000; clock }, Hard.Seeded(seed + clock)).also { it.refresh() }

    private fun login(title: String, pw: String, user: String = "me") = EntryDraft(title = title, user = user, password = pw, urls = listOf("https://$title.example.com/login"))
    private fun item(key: String, d: EntryDraft, marks: Marks? = null, deleted: Boolean = false, history: List<Pair<Long, String>> = emptyList(), created: Long? = null, changed: Long? = null) =
        Import.Item("test:$key", d, deleted, history, "Login", marks, created, changed)
    private fun VaultSession.by(title: String) = state.entries.single { it.current.title == title }

    @Test fun theLookSaysWhatWouldHappenAndWritesNothing() {
        val w = world(); val s = open(w)
        s.save(null, login("a", "pw-a"))                       // exactly what the file's "a" says
        s.save(null, login("b", "typed-here"))                 // the file's "b" has another password
        val items = listOf(item("a", login("a", "pw-a"), Marks(true, listOf("x"), false)), item("b", login("b", "pw-b")), item("c", login("c", "pw-c")))
        val before = Hard.tree(w.root)
        val plan = s.planImport(items)
        assertEquals(listOf(VaultSession.Doing.TWIN, VaultSession.Doing.BESIDE, VaultSession.Doing.NEW), plan.map { it.doing })
        assertEquals("typed-here", plan[1].here!!.password)
        assertEquals("looking wrote nothing", before, Hard.tree(w.root))

        val r = s.importItems(items, from = "Test", strangers = true)
        assertEquals(listOf(2, 0, 0, 1, 1), listOf(r.added, r.updated, r.unchanged, r.beside, r.twins))
        assertEquals("both b's are kept", setOf("typed-here", "pw-b"), s.state.live.filter { it.current.title == "b" }.map { it.current.password }.toSet())
        assertEquals("the identical one was skipped, so nothing of it changed (no star, no tag)", false, s.by("a").current.favourite)
        assertEquals(4, s.state.entries.size)
        // again: what came from the file is known by its source; the twin is still a twin
        assertEquals(listOf(VaultSession.Doing.TWIN, VaultSession.Doing.SAME, VaultSession.Doing.SAME), s.planImport(items).map { it.doing })
        assertNull(s.importItems(items, from = "Test", strangers = true).id)
        assertEquals(4, s.state.entries.size)
    }

    @Test fun anUnchangedFileNeverUndoesWhatThePersonDidAndAChangedOneIsANewerVersion() {
        val s = open(world())
        val file = listOf(item("a", login("a", "pw-a")), item("b", login("b", "pw-b"), Marks(false, listOf("work"), false)), item("c", login("c", "pw-c")))
        s.importItems(file, from = "Test", strangers = true)
        val a = s.by("a").uid; val b = s.by("b").uid
        s.save(a, login("a", "changed-here"))
        s.mark(b) { it.copy(favourite = true, tags = it.tags + "mine") }
        assertEquals("the same file again: nothing to do", List(3) { VaultSession.Doing.SAME }, s.planImport(file).map { it.doing })
        s.importItems(file, from = "Test", strangers = true)
        assertEquals("changed-here", s.state.entry(a)!!.current.password)
        assertEquals(Marks(true, listOf("work", "mine"), false), s.state.entry(b)!!.current.marks)

        // the other manager is still in use: "a" and "c" got new passwords there
        val later = listOf(item("a", login("a", "pw-a-2")), file[1], item("c", login("c", "pw-c-2")))
        val plan = s.planImport(later)
        assertEquals(listOf(VaultSession.Doing.NEWER, VaultSession.Doing.SAME, VaultSession.Doing.NEWER), plan.map { it.doing })
        assertTrue("that the person's own change is about to go into the history is known beforehand", plan[0].overEdit); assertFalse(plan[2].overEdit)
        val r = s.importItems(later, from = "Test", strangers = true)
        assertEquals(listOf(0, 2, 1), listOf(r.added, r.updated, r.unchanged))
        assertEquals("pw-a-2", s.state.entry(a)!!.current.password)
        assertEquals("what was here is in the history", listOf("pw-a", "changed-here", "pw-a-2"), s.state.entry(a)!!.versions.map { it.password })
        assertEquals(Marks(true, listOf("work", "mine"), false), s.state.entry(b)!!.current.marks)
    }

    @Test fun timesMarksHistoryArchiveAndTheBin() {
        val s = open(world())
        val now = clock
        val r = s.importItems(listOf(
            item("old", login("old", "pw-3"), Marks(true, listOf("money", "home/bills"), false), history = listOf(1_600_000_000_000L to "pw-1", 1_650_000_000_000L to "pw-2"),
                created = 1_500_000_000_000L, changed = 1_700_000_000_000L),
            item("put-away", login("put-away", "x"), Marks(false, emptyList(), true)),
            item("binned", login("binned", "y"), deleted = true),
            item("future", login("future", "z"), created = now + 400L * 86_400_000, changed = now + 400L * 86_400_000),
        ), from = "Test", strangers = true)
        assertEquals(4, r.added)
        val old = s.by("old")
        assertEquals(listOf("pw-1", "pw-2", "pw-3"), old.versions.map { it.password })
        assertEquals(listOf(1_600_000_000_000L, 1_650_000_000_000L, 1_700_000_000_000L), old.versions.map { it.at })
        assertEquals(1_500_000_000_000L, old.current.created)
        assertEquals(Marks(true, listOf("money", "home/bills"), false), old.current.marks)
        assertEquals(listOf("put-away"), s.state.archived.map { it.current.title }); assertEquals(listOf("binned"), s.state.bin.map { it.current.title })
        assertFalse("an archived login is not offered for filling", s.state.logins.any { it.current.title == "put-away" })
        val future = s.by("future").current
        assertTrue("a time that has not come is not believed", future.at <= clock && future.created == 0L)
        // the person's next change is theirs: it is not the import's, it keeps when the entry was made, and it is the newest
        s.save(old.uid, login("old", "pw-4"))
        val cur = s.by("old").current
        assertNull(cur.imp); assertEquals(1_500_000_000_000L, cur.created); assertTrue(cur.at > 1_700_000_000_000L)
        assertEquals(1, Imports.of(s.state).single().let { it.entries - it.standing })
    }

    @Test fun anImportIsTakenBackAsAWhole() {
        val w = world(); val s = open(w)
        val first = listOf(item("a", login("a", "pw-a"), Marks(true, listOf("t"), false)), item("b", login("b", "pw-b")))
        s.importItems(first, from = "First file", strangers = true)
        val second = listOf(item("a", login("a", "pw-a-2"), Marks(false, emptyList(), true)), item("c", login("c", "pw-c")), item("d", login("d", "pw-d")), item("e", login("e", "pw-e"), deleted = true))
        val id = s.importItems(second, from = "Second file", strangers = true).id!!
        assertEquals(listOf("Second file" to 4, "First file" to 1), Imports.of(s.state).map { it.from to it.standing })
        s.save(s.by("d").uid, login("d", "changed-since"))            // the person has used "d" since

        val plan = s.planUndo(id)
        assertEquals(listOf(2, 1, 1), listOf(plan.removed, plan.putBack, plan.leftChanged)); assertEquals(listOf("d"), plan.leftNames)
        val versionsBefore = Hard.versions(s.state)
        val done = s.undoImport(id)
        assertEquals(listOf(2, 1, 1), listOf(done.removed, done.putBack, done.leftChanged))
        assertTrue("nothing is erased by an undo", Hard.versions(s.state).containsAll(versionsBefore))
        val a = s.by("a").current
        assertEquals("what it was before that import, marks and all", listOf("pw-a", "true", "[t]", "false"), listOf(a.password, a.favourite.toString(), a.tags.toString(), a.archived.toString()))
        assertTrue("what the import added is in Deleted, restorable", s.by("c").deleted && s.by("e").deleted)
        assertEquals("changed-since", s.by("d").current.password); assertFalse(s.by("d").deleted)
        assertEquals("pw-b", s.by("b").current.password)
        assertEquals("nothing is left of it to take back", 0, Imports.of(s.state).first { it.id == id }.standing)
        s.undoImport(id).let { assertEquals(listOf(0, 0), listOf(it.removed, it.putBack)) }
        assertEquals(emptyList<String>(), s.state.problems)

        // an undo is itself taken back the usual way, entry by entry …
        s.undelete(s.by("c").uid)
        assertEquals("pw-c", s.by("c").current.password)
        // … and bringing the file in again brings back what the undo took
        assertEquals(listOf(VaultSession.Doing.NEWER, VaultSession.Doing.SAME, VaultSession.Doing.SAME, VaultSession.Doing.NEWER), s.planImport(second).map { it.doing })
        s.importItems(second, from = "Second file", strangers = true)
        assertEquals("pw-a-2", s.by("a").current.password); assertTrue(s.by("a").current.archived)
        assertEquals("the person's \"d\" is still theirs", "changed-since", s.by("d").current.password)

        // another device, with the folder only, knows the imports too and can take one back
        val other = open(w, "dev000000000000b", File(w.root, "local-b"))
        assertEquals(Imports.of(s.state).map { it.id to it.standing }, Imports.of(other.state).map { it.id to it.standing })
        val firstId = Imports.of(other.state).single { it.from == "First file" }.id
        other.undoImport(firstId)
        s.refresh()
        assertTrue("taken back on one device, gone on the other", s.by("b").deleted)
    }

    /** An eusafe from before 2026-12-15 carries every key it does not know into its own versions: such a version is not the import's. */
    @Test fun aMarkCarriedByAnOlderEusafeMarksNothing() {
        val w = world(); val s = open(w)
        val id = s.importItems(listOf(item("a", login("a", "pw-a"))), from = "Test", strangers = true).id!!
        val cur = s.by("a").current
        val carried = JSONObject(cur.json.toString()).put("dev", "olddevice0000001").put("seq", 1).put("at", cur.at + 5).put("password", "edited-by-an-older-eusafe")
        assertTrue(carried.has("imp"))
        FileFolder(w.sync).appendVault(Layout.ownFile("olddevice0000001"), Seal.seal(keys, carried.toString().toByteArray(), Hard.Seeded(7)))
        s.refresh()
        assertEquals("edited-by-an-older-eusafe", s.by("a").current.password)
        assertNull("the carried mark is not this version's", s.by("a").current.imp)
        assertEquals(0, Imports.of(s.state).single().standing)
        assertEquals(listOf(0, 1), s.undoImport(id).let { listOf(it.removed, it.leftChanged) })
        assertFalse(s.by("a").deleted)
    }

    /** The undo's one write, ended before every step and after every byte: the vault opens, each entry is as before or as after, and undoing again finishes it. */
    @Test fun anUndoKilledAnywhereCanBeFinished() {
        val base = world()
        val id = open(base).let { s ->
            s.save(null, login("own", "mine"))
            s.importItems(listOf(item("a", login("a", "pw-a")), item("b", login("b", "pw-b"))), from = "First", strangers = true)
            s.importItems(listOf(item("a", login("a", "pw-a-2")), item("c", login("c", "pw-c")), item("d", login("d", "pw-d"))), from = "Second", strangers = true).id!!
        }
        fun shape(s: VaultSession) = s.state.entries.associate { it.current.title to (it.current.password + if (it.deleted) " (deleted)" else "") }
        val before = shape(open(copyOf(base)))
        val after = copyOf(base).let { v -> open(v).also { it.undoImport(id) }.let(::shape) }
        assertEquals(mapOf("own" to "mine", "a" to "pw-a", "b" to "pw-b", "c" to "pw-c (deleted)", "d" to "pw-d (deleted)"), after)

        val probe = Hard.Crash(); val pw = copyOf(base); val ps = open(pw)
        SafeFile.faults = probe; try { ps.undoImport(id) } finally { SafeFile.faults = null }
        var kills = 0
        for (k in probe.steps.indices) {
            val cuts = if (probe.steps[k].name == "write" && probe.steps[k].bytes > 0) listOf(-1) + Hard.cuts(probe.steps[k].bytes, every = false, stride = 11) else listOf(-1)
            for (cut in cuts) {
                val v = copyOf(base); val t = open(v)
                SafeFile.faults = Hard.Crash(k, cut)
                try { t.undoImport(id) } catch (_: SafeFile.Killed) {} finally { SafeFile.faults = null }
                kills++
                val at = "killed at step $k (${probe.steps[k].name} ${probe.steps[k].file.name})" + if (cut >= 0) " after $cut bytes" else ""
                val found = open(v)
                assertEquals("$at: nothing reported", emptyList<String>(), found.state.problems)
                for ((title, was) in shape(found)) assertTrue("$at: \"$title\" is as before or as after, found $was", was == before[title] || was == after[title])
                found.undoImport(id)
                assertEquals("$at: undoing again finishes it", after, shape(found))
                assertEquals("$at: the folder alone gives the same", Hard.fingerprint(found.state), Hard.fingerprint(open(v, "dev000000000000c", File(v.root, "local-c")).state))
            }
        }
        Hard.say("crash/undo an import", "$kills kills, each opened, finished and read from the folder alone")
    }
}
