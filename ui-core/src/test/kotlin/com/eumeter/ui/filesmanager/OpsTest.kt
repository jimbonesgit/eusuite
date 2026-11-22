package com.eumeter.ui.filesmanager

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The plain parts of eufiles' operations (Ops.kt): the name-collision ask, another app's pick filter, the search walk, what is kept. */
class OpsTest {

    // ── the name-collision ask (U117) ──

    @Test fun `only names already there clash, each once`() {
        assertEquals(listOf("a.txt"), CollisionAsk.clashes(listOf("a.txt", "b.txt", "a.txt"), listOf("a.txt", "c.txt")))
        assertEquals(emptyList<String>(), CollisionAsk.clashes(listOf("b.txt"), listOf("a.txt")))
    }

    @Test fun `a copy beside its original is never a question`() {
        assertEquals(emptyList<String>(), CollisionAsk.clashes(listOf("a.txt"), listOf("a.txt"), sameFolder = setOf("a.txt")))
    }

    @Test fun `the phone's storage treats names as the same whatever their case`() {
        assertEquals(emptyList<String>(), CollisionAsk.clashes(listOf("A.TXT"), listOf("a.txt")))
        assertEquals(listOf("A.TXT"), CollisionAsk.clashes(listOf("A.TXT"), listOf("a.txt"), ignoreCase = true))
    }

    @Test fun `each clash is answered in turn`() {
        var a = CollisionAsk(listOf("a", "b", "c"))
        assertEquals("a", a.current); assertEquals(2, a.others); assertFalse(a.done)
        a = a.answer(Collide.SKIP, forAll = false)
        assertEquals("b", a.current); assertEquals(1, a.others)
        a = a.answer(Collide.REPLACE, forAll = false).answer(Collide.KEEP_BOTH, forAll = false)
        assertTrue(a.done); assertNull(a.current)
        assertEquals(mapOf("a" to Collide.SKIP, "b" to Collide.REPLACE, "c" to Collide.KEEP_BOTH), a.answers)
    }

    @Test fun `apply to all answers the rest and keeps what was already said`() {
        val a = CollisionAsk(listOf("a", "b", "c")).answer(Collide.KEEP_BOTH, forAll = false).answer(Collide.REPLACE, forAll = true)
        assertTrue(a.done)
        assertEquals(mapOf("a" to Collide.KEEP_BOTH, "b" to Collide.REPLACE, "c" to Collide.REPLACE), a.answers)
        // answering when nothing waits changes nothing
        assertEquals(a, a.answer(Collide.SKIP, forAll = true))
    }

    // ── another app asked for a file (U67) ──

    @Test fun `nothing asked or the wildcard takes anything, even a file of unknown kind`() {
        assertTrue(PickTypes.accepts(PickTypes.wanted(null, null), null))
        assertTrue(PickTypes.accepts(PickTypes.wanted("*/*", null), "application/zip"))
        assertTrue(PickTypes.accepts(PickTypes.wanted("image/*", listOf("*/*")), null))
    }

    @Test fun `a family of types takes its members only`() {
        val w = PickTypes.wanted("image/*", null)
        assertTrue(PickTypes.accepts(w, "image/png"))
        assertTrue(PickTypes.accepts(w, "IMAGE/JPEG"))
        assertFalse(PickTypes.accepts(w, "video/mp4"))
        assertFalse(PickTypes.accepts(w, "imagex/png"))
        assertFalse("an unknown kind isn't a picture", PickTypes.accepts(w, null))
    }

    @Test fun `the list of types, when given, is what counts`() {
        val w = PickTypes.wanted("*/*", listOf("application/pdf", "image/*"))
        assertTrue(PickTypes.accepts(w, "application/pdf"))
        assertTrue(PickTypes.accepts(w, "image/webp"))
        assertFalse(PickTypes.accepts(w, "text/plain"))
    }

    @Test fun `the banner says what was asked for`() {
        assertEquals("a file", PickTypes.words(emptyList(), many = false))
        assertEquals("files", PickTypes.words(listOf("*/*"), many = true))
        assertEquals("a picture", PickTypes.words(listOf("image/*"), many = false))
        assertEquals("pictures", PickTypes.words(listOf("image/png", "image/jpeg"), many = true))
        assertEquals("a PDF", PickTypes.words(listOf("application/pdf"), many = false))
        assertEquals("a file of the kind it asked for", PickTypes.words(listOf("application/pdf", "image/*"), many = false))
    }

    // ── the search walk (U63) ──

    private fun dir(path: String) = Item(Loc("fs", path), path.substringAfterLast('/'), true)
    private fun file(path: String) = Item(Loc("fs", path), path.substringAfterLast('/'), false)
    private val tree = mapOf(
        "/s" to listOf(dir("/s/Download"), dir("/s/Android"), dir("/s/locked"), file("/s/tax 2026.pdf")),
        "/s/Download" to listOf(file("/s/Download/2026 tax return.pdf"), dir("/s/Download/old")),
        "/s/Download/old" to listOf(file("/s/Download/old/tax.txt")),
        "/s/Android" to listOf(dir("/s/Android/data"), dir("/s/Android/media")),
        "/s/Android/data" to listOf(file("/s/Android/data/tax-cache.bin")),
        "/s/Android/media" to listOf(file("/s/Android/media/tax photo.jpg")),
    )
    private val list: suspend (Loc) -> List<Item> = { l -> tree[l.path] ?: error("can't read") }

    @Test fun `every folder below is searched, the nearest first, every word needed`() = runBlocking {
        val r = NameSearch.run(listOf(Loc("fs", "/s")), "tax 2026", list)
        assertEquals(listOf("tax 2026.pdf", "2026 tax return.pdf"), r.hits.map { it.name })
        assertTrue(r.done); assertFalse(r.cut)
    }

    @Test fun `what the host skips is neither shown nor entered`() = runBlocking {
        val r = NameSearch.run(listOf(Loc("fs", "/s")), "tax", list, skip = { it.loc.path.endsWith("/Android/data") })
        assertEquals(setOf("tax 2026.pdf", "2026 tax return.pdf", "tax.txt", "tax photo.jpg"), r.hits.map { it.name }.toSet())
    }

    @Test fun `a folder that can't be read is counted and said, not hidden`() = runBlocking {
        val r = NameSearch.run(listOf(Loc("fs", "/s")), "tax", list)
        assertEquals(1, r.unreadable)   // /s/locked
        assertEquals("One folder couldn't be read, so it wasn't searched.", r.note())
    }

    @Test fun `it stops by itself at its limits and says so`() = runBlocking {
        val r = NameSearch.run(listOf(Loc("fs", "/s")), "tax", list, maxFolders = 2)
        assertTrue(r.cut); assertEquals(2, r.folders)
        assertTrue(r.note()!!.startsWith("Stopped after 2 folders"))
        val few = NameSearch.run(listOf(Loc("fs", "/s")), "tax", list, maxHits = 1)
        assertEquals(1, few.hits.size); assertTrue(few.cut)
    }

    @Test fun `progress shows each find as it turns up`() = runBlocking {
        val seen = ArrayList<Int>()
        NameSearch.run(listOf(Loc("fs", "/s")), "tax", list) { seen += it.hits.size }
        assertEquals(seen.sorted(), seen)
        assertTrue(seen.first() >= 1 && seen.last() == 5)
    }

    @Test fun `an empty query looks nowhere`() = runBlocking {
        val r = NameSearch.run(listOf(Loc("fs", "/s")), "  ", list)
        assertEquals(0, r.folders); assertTrue(r.hits.isEmpty()); assertNull(r.note())
    }

    // ── what is kept when the system ends eufiles (U65) ──

    @Test fun `the clipboard comes back as it was`() {
        val c = Clip(listOf(Item(Loc("fs", "/a/b.txt"), "b.txt", false, 12, 34, "text/plain"), Item(Loc("saf:x", "d"), "d", true, children = 3)), move = true)
        val back = Kept.clip(Kept.clip(c))!!
        assertEquals(c.items, back.items); assertTrue(back.move)
        assertNull(Kept.clip(Kept.clip(null as Clip?)))
        assertNull(Kept.clip("not json"))
    }

    @Test fun `eufiles' own screens can be named as places`() {
        assertEquals(Places.ROOT, Places.RECENT.root)
        assertFalse(Places.RECENT == Places.TRASH)
    }
}
