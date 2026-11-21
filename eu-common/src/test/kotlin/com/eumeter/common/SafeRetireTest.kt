package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * COPY, CONFIRM, THEN REMOVE (Jim, 2026-11-20). A fake provider that can
 * fail at every step — listing, reading, copying, short writes, renaming on
 * create, refusing deletes, refusing to confirm a folder empty — and, at each
 * failure, the proof that no file's content is gone and that the next run
 * finishes the job.
 */
class SafeRetireTest {

    // ── retireCopy ─────────────────────────────────────────────────────

    private fun sig(b: ByteArray) = b.toString(Charsets.UTF_8).hashCode().toString(16)
    private val OLD = "# Plan\nbody".toByteArray()
    private val NEW = "# Plan\nbody\n".toByteArray()

    private class One(var bytes: ByteArray?, var deletable: Boolean = true) {
        var deleted = false
        fun delete(): Boolean { if (!deletable) return false; deleted = true; bytes = null; return true }
    }

    private fun retire(old: One, writtenSig: String?, replacement: SafeRetire.Replacement?) =
        SafeRetire.retireCopy({ old.bytes }, writtenSig, ::sig, replacement, old::delete)

    @Test fun `the old copy goes once the new one reads back as written`() {
        val old = One(OLD)
        val out = retire(old, sig(OLD), SafeRetire.Replacement({ NEW }, sig(NEW)))
        assertEquals(SafeRetire.Outcome.REMOVED, out)
        assertTrue(old.deleted)
    }

    @Test fun `no replacement on disk - the old copy stays and the next run retries`() {
        val old = One(OLD)
        var newOnDisk: ByteArray? = null
        val replacement = SafeRetire.Replacement({ newOnDisk }, sig(NEW))
        assertEquals(SafeRetire.Outcome.KEPT_UNCONFIRMED, retire(old, sig(OLD), replacement))
        assertFalse(old.deleted)
        newOnDisk = NEW
        assertEquals(SafeRetire.Outcome.REMOVED, retire(old, sig(OLD), replacement))
    }

    @Test fun `a torn or different replacement does not count`() {
        val old = One(OLD)
        assertEquals(SafeRetire.Outcome.KEPT_UNCONFIRMED, retire(old, sig(OLD), SafeRetire.Replacement({ NEW.copyOf(4) }, sig(NEW))))
        assertEquals(SafeRetire.Outcome.KEPT_UNCONFIRMED, retire(old, sig(OLD), SafeRetire.Replacement({ error("provider") }, sig(NEW))))
        assertEquals("nothing on record for the new copy", SafeRetire.Outcome.KEPT_UNCONFIRMED,
            retire(old, sig(OLD), SafeRetire.Replacement({ NEW }, null)))
        assertFalse(old.deleted)
    }

    @Test fun `an old copy that cannot be read stays`() {
        val old = One(null)
        assertEquals(SafeRetire.Outcome.KEPT_UNREADABLE, retire(old, sig(OLD), null))
        assertEquals(SafeRetire.Outcome.KEPT_UNREADABLE,
            SafeRetire.retireCopy({ error("io") }, sig(OLD), ::sig, null, old::delete))
        assertFalse(old.deleted)
    }

    @Test fun `an old copy someone edited is theirs and stays`() {
        val old = One("# Plan\nbody\nmy own line".toByteArray())
        assertEquals(SafeRetire.Outcome.KEPT_CHANGED, retire(old, sig(OLD), SafeRetire.Replacement({ NEW }, sig(NEW))))
        assertFalse(old.deleted)
    }

    @Test fun `a file eumeter never wrote is never removed`() {
        val old = One(OLD)
        assertEquals(SafeRetire.Outcome.KEPT_NOT_OURS, retire(old, null, null))
        assertEquals(SafeRetire.Outcome.KEPT_NOT_OURS, retire(old, "", null))
        assertFalse(old.deleted)
    }

    @Test fun `a refused delete is reported and retried`() {
        val old = One(OLD, deletable = false)
        assertEquals(SafeRetire.Outcome.KEPT_DELETE_FAILED, retire(old, sig(OLD), null))
        old.deletable = true
        assertEquals(SafeRetire.Outcome.REMOVED, retire(old, sig(OLD), null))
    }

    // ── mergeFolder: the duplicate-folder healer ───────────────────────

    /** An in-memory provider; every knob makes one step fail. */
    private class FakeDisk : SafeRetire.Disk<String> {
        val files = linkedMapOf<String, ByteArray>()
        val dirs = linkedSetOf<String>()
        val failList = mutableSetOf<String>()
        val partialList = mutableSetOf<String>()
        val failRead = mutableSetOf<String>()
        val failDelete = mutableSetOf<String>()
        val failMkdir = mutableSetOf<String>()
        val failConfirm = mutableSetOf<String>()
        var failCopy = false
        var shortCopy = false
        var renameOnCopy = false
        var throwEverywhere = false

        fun dir(p: String) { dirs += p }
        fun file(p: String, text: String) { files[p] = text.toByteArray() }
        private fun parent(p: String) = p.substringBeforeLast('/', "")
        private fun kids(d: String) = (dirs.filter { parent(it) == d } + files.keys.filter { parent(it) == d })
        private fun boom() { if (throwEverywhere) error("provider died") }

        override fun list(dir: String): List<String>? {
            boom()
            if (dir in failList || dir !in dirs) return null
            val all = kids(dir)
            return if (dir in partialList) all.take(1) else all
        }
        override fun isDir(f: String) = f in dirs
        override fun name(f: String) = f.substringAfterLast('/')
        override fun same(a: String, b: String): Boolean {
            boom()
            if (a in failRead || b in failRead) return false
            val x = files[a] ?: return false
            val y = files[b] ?: return false
            return x.contentEquals(y)
        }
        override fun copy(src: String, dir: String, name: String): String? {
            boom()
            if (failCopy || src in failRead) return null
            val bytes = files[src] ?: return null
            var n = name
            if (renameOnCopy) n = name.substringBeforeLast('.') + " (1)." + name.substringAfterLast('.')
            var p = "$dir/$n"
            // like a real provider: creating over an existing name never overwrites, it picks another name
            if (p in files || p in dirs) p = "$dir/" + n.substringBeforeLast('.') + " (2)." + n.substringAfterLast('.')
            files[p] = if (shortCopy) bytes.copyOf(bytes.size / 2) else bytes
            return p
        }
        override fun mkdir(dir: String, name: String): String? {
            boom()
            val p = "$dir/$name"
            if (p in failMkdir) return null
            dirs += p; return p
        }
        override fun delete(f: String): Boolean {
            boom()
            if (f in failDelete) return false
            if (f in dirs) {
                // a provider's folder delete takes everything inside — exactly why only confirmed-empty ones may go
                files.keys.filter { it.startsWith("$f/") }.forEach { files.remove(it) }
                dirs.removeAll { it == f || it.startsWith("$f/") }
                return true
            }
            return files.remove(f) != null
        }
        override fun confirmsEmpty(dir: String): Boolean { boom(); return dir !in failConfirm && dir in dirs && kids(dir).isEmpty() }

        /** Every file's content, as a multiset — what must survive any run. */
        fun contents(): List<String> = files.values.map { it.toString(Charsets.UTF_8) }.sorted()
    }

    private fun conflictName(name: String, taken: Set<String>): String {
        var i = 1
        while (true) {
            val n = name.substringBeforeLast('.') + ".conflict-$i." + name.substringAfterLast('.')
            if (n !in taken) return n
            i++
        }
    }
    private fun isConflictOf(n: String, of: String) =
        n.startsWith(of.substringBeforeLast('.') + ".conflict-") && n.endsWith("." + of.substringAfterLast('.'))

    private fun merge(d: FakeDisk) =
        SafeRetire.mergeFolder(d, "r/home~", "r/home", ::conflictName, ::isConflictOf)

    /** r/home (canonical) and r/home~ (its duplicate, the name a provider let exist twice). */
    private fun twoHomes(): FakeDisk = FakeDisk().apply {
        dir("r"); dir("r/home"); dir("r/home~")
        file("r/home/a.md", "A")
        file("r/home~/a.md", "A")                 // the same file in both
        file("r/home~/b.md", "B")                 // only in the duplicate
        file("r/home~/c.md", "C-dup")             // a different c in each
        file("r/home/c.md", "C")
        dir("r/home~/Work"); file("r/home~/Work/plan.md", "PLAN"); file("r/home~/Work/scan.pdf", "PDF")
        dir("r/home~/Work/Tax"); file("r/home~/Work/Tax/r.md", "R")
    }

    /** Every byte that was anywhere before is somewhere after (copies may add, nothing may vanish). */
    private fun assertNothingLost(before: List<String>, d: FakeDisk) {
        val after = d.contents().toMutableList()
        for (c in before) assertTrue("lost: $c (after: $after)", after.remove(c) || c in d.contents())
    }

    @Test fun `a duplicate folder merges in, nested folders too, and goes once empty`() {
        val d = twoHomes()
        val before = d.contents().distinct()
        val r = merge(d)
        assertTrue(r.removedDup)
        assertFalse(d.dirs.any { it.startsWith("r/home~") })
        assertEquals("A", d.files["r/home/a.md"]!!.toString(Charsets.UTF_8))
        assertEquals("B", d.files["r/home/b.md"]!!.toString(Charsets.UTF_8))
        assertEquals("C", d.files["r/home/c.md"]!!.toString(Charsets.UTF_8))
        assertEquals("both versions of c kept", "C-dup", d.files["r/home/c.conflict-1.md"]!!.toString(Charsets.UTF_8))
        assertEquals("PLAN", d.files["r/home/Work/plan.md"]!!.toString(Charsets.UTF_8))
        assertEquals("PDF", d.files["r/home/Work/scan.pdf"]!!.toString(Charsets.UTF_8))
        assertEquals("R", d.files["r/home/Work/Tax/r.md"]!!.toString(Charsets.UTF_8))
        assertNothingLost(before, d)
    }

    @Test fun `a conflict already preserved is not copied again`() {
        val d = twoHomes()
        d.file("r/home/c.conflict-1.md", "C-dup")
        merge(d)
        assertNull(d.files["r/home/c.conflict-2.md"])
        assertFalse(d.files.containsKey("r/home~/c.md"))
    }

    /** Each failure, applied on its own: nothing is lost, the duplicate stays while anything is in it, and a
     *  clean run afterwards finishes the merge. */
    @Test fun `every step failing in turn loses nothing and the next run finishes`() {
        val faults: List<Pair<String, (FakeDisk) -> Unit>> = listOf(
            "dup listing fails" to { it.failList += "r/home~" },
            "canonical listing fails" to { it.failList += "r/home" },
            "sub-folder listing fails" to { it.failList += "r/home~/Work" },
            "partial listing of the dup" to { it.partialList += "r/home~" },
            "partial listing of the canonical" to { it.partialList += "r/home" },
            "a file cannot be read" to { it.failRead += "r/home~/b.md" },
            "copies fail" to { it.failCopy = true },
            "copies land short" to { it.shortCopy = true },
            "the provider renames every copy" to { it.renameOnCopy = true },
            "deletes refused" to { d -> d.failDelete += d.files.keys.filter { it.startsWith("r/home~") } },
            "the dup folder's delete refused" to { it.failDelete += "r/home~" },
            "mkdir fails" to { it.failMkdir += "r/home/Work" },
            "empty never confirmed" to { it.failConfirm += listOf("r/home~", "r/home~/Work", "r/home~/Work/Tax") },
            "the provider dies on every call" to { it.throwEverywhere = true },
        )
        for ((what, fault) in faults) {
            val d = twoHomes()
            val before = d.contents().distinct()
            fault(d)
            runCatching { merge(d) }
            assertNothingLost(before, d)
            if (d.files.keys.any { it.startsWith("r/home~/") }) assertTrue("$what: a folder with files went", "r/home~" in d.dirs)
            // the fault clears; the next run converges
            val healed = FakeDisk().also { h -> h.files.putAll(d.files); h.dirs.addAll(d.dirs) }
            merge(healed)
            assertNothingLost(before, healed)
            assertFalse("$what: the next run finishes", healed.dirs.any { it.startsWith("r/home~") })
            for (p in listOf("a.md", "b.md", "c.md", "Work/plan.md", "Work/scan.pdf", "Work/Tax/r.md")) {
                assertTrue("$what: $p in place", healed.files.containsKey("r/home/$p"))
            }
        }
    }

    @Test fun `a file whose name is taken by a folder keeps both`() {
        val d = FakeDisk().apply {
            dir("r"); dir("r/home"); dir("r/home~")
            dir("r/home/x.md"); file("r/home~/x.md", "X")
        }
        merge(d)
        assertEquals("X", d.files["r/home/x.conflict-1.md"]!!.toString(Charsets.UTF_8))
        assertFalse("r/home~" in d.dirs)
    }
}
