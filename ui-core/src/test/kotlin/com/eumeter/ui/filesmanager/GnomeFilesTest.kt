package com.eumeter.ui.filesmanager

import com.eumeter.look.EuSort
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The plain parts of 2026-11-23's GNOME Files round: redo, drops, the rubber band, columns, zoom, permissions, searching inside files. */
class GnomeFilesTest {

    // ── undo and redo (UndoStack) ──

    private fun step(log: MutableList<String>, name: String, redo: Boolean = true) =
        Undo(name, redo = if (redo) ({ log += "redo $name" }) else null) { log += "undo $name" }

    @Test fun `an undone step can be done again, and goes back on the undo list`() {
        val log = mutableListOf<String>(); val st = UndoStack()
        st.did(step(log, "a")); st.did(step(log, "b"))
        assertEquals("b", st.undo()?.label)
        assertEquals(listOf("undo b"), log)
        assertTrue(st.canRedo)
        assertEquals("b", st.redo()?.label)
        assertEquals(listOf("undo b", "redo b"), log)
        assertEquals(listOf("a", "b"), st.undos.map { it.label })
        assertFalse(st.canRedo)
    }

    @Test fun `doing something new forgets what was undone, a redo's own step does not`() {
        val log = mutableListOf<String>(); val st = UndoStack()
        st.did(step(log, "a")); st.did(step(log, "b"))
        st.undo(); st.undo()
        assertEquals(2, st.redos.size)
        st.did(step(log, "again"), fromRedo = true)
        assertEquals(2, st.redos.size)
        st.did(step(log, "new"))
        assertEquals(0, st.redos.size)
    }

    @Test fun `a step that re-registers is not put back by the stack`() {
        val st = UndoStack()
        st.did(Undo("copy", redo = {}, reRegisters = true) {})
        st.undo(); st.redo()
        assertTrue(st.undos.isEmpty())
    }

    @Test fun `undoing a step that can't be redone forgets the redos after it`() {
        val log = mutableListOf<String>(); val st = UndoStack()
        st.did(step(log, "plain", redo = false)); st.did(step(log, "b"))
        st.undo(); assertEquals(1, st.redos.size)
        st.undo(); assertEquals(0, st.redos.size)
        assertNull(st.redo())
    }

    @Test fun `the undo list keeps its last thirty`() {
        val st = UndoStack(30)
        repeat(40) { i -> st.did(Undo("s$i") {}) }
        assertEquals(30, st.undos.size)
        assertEquals("s10", st.undos.first().label)
    }

    // ── drops (DropRules) ──

    private fun f(path: String, dir: Boolean = false) = Item(Loc("fs", path), path.substringAfterLast('/'), dir)
    private val docs = Loc("fs", "/home/a/Documents")

    @Test fun `from eufiles a drop moves on the same drive and copies to another`() {
        val a = listOf(f("/home/a/x.txt"))
        assertTrue(DropRules.decide(a, docs, fromEufiles = true, keys = DropRules.Keys(), sameDrive = true).move)
        assertFalse(DropRules.decide(a, docs, fromEufiles = true, keys = DropRules.Keys(), sameDrive = false).move)
    }

    @Test fun `Ctrl copies and Shift moves whatever the drive`() {
        val a = listOf(f("/home/a/x.txt"))
        assertFalse(DropRules.decide(a, docs, true, DropRules.Keys(ctrl = true), sameDrive = true).move)
        assertTrue(DropRules.decide(a, docs, true, DropRules.Keys(shift = true), sameDrive = false).move)
    }

    @Test fun `from another app a drop copies`() {
        val a = listOf(f("/tmp/x.txt"))
        val act = DropRules.decide(a, docs, fromEufiles = false, keys = DropRules.Keys(), sameDrive = true)
        assertFalse(act.move); assertNull(act.refused)
    }

    @Test fun `never into itself or a folder inside it`() {
        val d = listOf(f("/home/a/Documents", dir = true))
        assertEquals("Not into itself", DropRules.decide(d, docs, true, DropRules.Keys(), true).refused)
        assertEquals("Not into itself", DropRules.decide(d, Loc("fs", "/home/a/Documents/sub"), true, DropRules.Keys(), true).refused)
        // a folder whose name merely starts the same is somewhere else
        assertNull(DropRules.decide(d, Loc("fs", "/home/a/Documents2"), true, DropRules.Keys(), true).refused)
    }

    @Test fun `a move into the folder they are already in does nothing, a copy there makes copies`() {
        val here = listOf(f("/home/a/Documents/x.txt"))
        assertEquals("Already here", DropRules.decide(here, docs, true, DropRules.Keys(), true).refused)
        assertNull(DropRules.decide(here, docs, true, DropRules.Keys(ctrl = true), true).refused)
    }

    // ── the rubber band ──

    private val things = mapOf(
        "a" to RubberBand.Box(0f, 0f, 100f, 40f),
        "b" to RubberBand.Box(0f, 50f, 100f, 90f),
        "c" to RubberBand.Box(0f, 100f, 100f, 140f),
    )

    @Test fun `the box is the same whichever way it is drawn`() {
        assertEquals(RubberBand.Box(10f, 20f, 30f, 60f), RubberBand.box(30f, 60f, 10f, 20f))
    }

    @Test fun `the box picks what it touches`() {
        assertEquals(setOf("a", "b"), RubberBand.hits(RubberBand.box(50f, 30f, 60f, 60f), things))
        assertEquals(emptySet<String>(), RubberBand.hits(RubberBand.box(110f, 0f, 200f, 200f), things))
    }

    @Test fun `plain replaces, Ctrl turns over, Shift adds`() {
        val before = setOf("a", "c")
        val hits = setOf("b", "c")
        assertEquals(setOf("b", "c"), RubberBand.selection(before, hits, ctrl = false, shift = false))
        assertEquals(setOf("a", "b"), RubberBand.selection(before, hits, ctrl = true, shift = false))
        assertEquals(setOf("a", "b", "c"), RubberBand.selection(before, hits, ctrl = false, shift = true))
    }

    @Test fun `a press on a thing is not a box, a click is not a drag`() {
        assertTrue(RubberBand.onThing(10f, 60f, things))
        assertFalse(RubberBand.onThing(10f, 45f, things))
        assertFalse(RubberBand.started(2f, -3f, 8f))
        assertTrue(RubberBand.started(0f, 9f, 8f))
    }

    // ── the list's columns ──

    @Test fun `a heading sorts by its column, a second click turns the order round`() {
        val byName = EuSort(SortBy.NAME, ascending = true)
        assertEquals(EuSort(SortBy.NAME, ascending = false), ListColumns.clicked(byName, ListColumns.Col.NAME))
        // sizes and dates start biggest / newest first; types A→Z
        assertEquals(EuSort(SortBy.SIZE, ascending = false), ListColumns.clicked(byName, ListColumns.Col.SIZE))
        assertEquals(EuSort(SortBy.DATE, ascending = false), ListColumns.clicked(byName, ListColumns.Col.DATE))
        assertEquals(EuSort(SortBy.KIND, ascending = true), ListColumns.clicked(EuSort(SortBy.CUSTOM, true), ListColumns.Col.KIND))
    }

    @Test fun `column widths are kept as text`() {
        val d = ListColumns.decode(null)
        assertEquals(96, d[ListColumns.Col.SIZE]); assertNull(ListColumns.encode(d))
        val w = ListColumns.decode("SIZE:120,KIND:2400,DATE:x,NAME:300")
        assertEquals(120, w[ListColumns.Col.SIZE]); assertEquals(2400, w[ListColumns.Col.KIND]); assertEquals(150, w[ListColumns.Col.DATE]); assertEquals(300, w[ListColumns.Col.NAME])
        assertEquals(w, ListColumns.decode(ListColumns.encode(w)))
    }

    /** Jim, 2026-12-17: "cant resize column more than a limited amount". */
    @Test fun `a column gets as wide as it is dragged, and the list goes sideways past the window`() {
        val w = ListColumns.decode(null); val n = ListColumns.Col.NAME; val z = ListColumns.Col.SIZE; val k = ListColumns.Col.KIND; val t = ListColumns.Col.DATE
        val room = 1000                                                     // Name 614, Size 96, Type 140, Modified 150
        assertEquals(614, ListColumns.drawn(w, room)[n])
        // within the window the next one gives way, and the edge is where the pointer is
        ListColumns.resized(w, z, 50, room).let { r -> assertEquals(146, r[z]); assertEquals(90, r[k]); assertEquals(614, ListColumns.drawn(r, room)[n]) }
        // further than anything gives way: as wide as dragged, the list wider than the window
        val far = ListColumns.resized(w, z, 1500, room)
        assertEquals(1596, far[z]); assertEquals(ListColumns.MIN_WIDTH, far[k]); assertEquals(614, ListColumns.drawn(far, room)[n])
        // back again: what is over the window goes first, then Type takes the room
        val back = ListColumns.resized(far, z, -1500, room)
        assertEquals(96, back[z]); assertEquals(room, ListColumns.drawn(back, room).values.sum())
        // Name too, both ways, and never narrower than can be taken hold of
        assertEquals(1114, ListColumns.drawn(ListColumns.resized(w, n, 500, room), room)[n])
        assertEquals(ListColumns.MIN_WIDTH, ListColumns.drawn(ListColumns.resized(w, n, -5000, room), room)[n])
        assertEquals(ListColumns.MIN_WIDTH, ListColumns.resized(w, z, -5000, room)[z])
        assertEquals(950, ListColumns.resized(w, t, 800, room)[t])
        // a double click on the edge: both at it as they usually are
        ListColumns.reset(far, z, 600).let { r -> assertEquals(96, r[z]); assertEquals(140, r[k]) }
    }

    @Test fun `folders first, then the column's order`() {
        val l = listOf(Item(Loc("fs", "/b.txt"), "b.txt", false, size = 5, modified = 1),
            Item(Loc("fs", "/Z"), "Z", true, children = 1),
            Item(Loc("fs", "/a.txt"), "a.txt", false, size = 50, modified = 2),
            Item(Loc("fs", "/A"), "A", true, children = 9))
        assertEquals(listOf("A", "Z", "a.txt", "b.txt"), ListColumns.ordered(l, SortBy.NAME, false).map { it.name })
        assertEquals(listOf("Z", "A", "b.txt", "a.txt"), ListColumns.ordered(l, SortBy.NAME, true).map { it.name })
        // under Size, folders go by how much is in them
        assertEquals(listOf("A", "Z", "a.txt", "b.txt"), ListColumns.ordered(l, SortBy.SIZE, true).map { it.name })
        // newest first; the folders (no dates) keep the order they were listed in
        assertEquals(listOf("Z", "A", "a.txt", "b.txt"), ListColumns.ordered(l, SortBy.DATE, true).map { it.name })
        assertEquals(l.reversed(), ListColumns.ordered(l, SortBy.HOME, true))
    }

    // ── zoom ──

    @Test fun `zoom steps stop at the ends and the usual size is not stored`() {
        assertEquals(Zoom.GRID.size - 1, Zoom.stepped(Zoom.GRID.size - 1, grid = true, by = 1))
        assertEquals(0, Zoom.stepped(0, grid = false, by = -1))
        assertNull(Zoom.encode(Zoom.LIST_USUAL, grid = false))
        assertEquals(Zoom.GRID_USUAL, Zoom.decode("99", grid = true))
        assertEquals(1, Zoom.decode(Zoom.encode(1, grid = true), grid = true))
    }

    @Test fun `the grid's zoom is the size its flowing tiles take`() {
        val big = FolderLayout.place(listOf("a", "b", "c"), emptyMap(), span = 4, rows = 4)
        assertEquals(FolderLayout.Cell(0, 0, 4, 4), big["a"]); assertEquals(FolderLayout.Cell(4, 0, 4, 4), big["b"]); assertEquals(FolderLayout.Cell(0, 4, 4, 4), big["c"])
        // a tile arranged by hand keeps its own size
        val kept = FolderLayout.place(listOf("a", "b"), mapOf("a" to FolderLayout.Cell(0, 0, 2, 3)), span = 1, rows = 2)
        assertEquals(FolderLayout.Cell(0, 0, 2, 3), kept["a"]); assertEquals(FolderLayout.Cell(2, 0, 1, 2), kept["b"])
    }

    // ── permissions ──

    @Test fun `the nine switches read and write the mode`() {
        val p = Perms("me", "us", Perms.modeOf("rwxr-xr--")!!)
        assertEquals("754", p.octal); assertEquals("rwxr-xr--", p.text)
        assertTrue(p.has(Perms.Who.GROUP, Perms.Can.RUN)); assertFalse(p.has(Perms.Who.OTHERS, Perms.Can.WRITE))
        assertEquals("rwxr-xrw-", p.with(Perms.Who.OTHERS, Perms.Can.WRITE, true).text)
        assertEquals("rw-r-xr--", p.with(Perms.Who.OWNER, Perms.Can.RUN, false).text)
        assertEquals("read, open", Perms.words(p, Perms.Who.GROUP, folder = true))
        assertNull(Perms.modeOf("rwxr-xr-")); assertNull(Perms.modeOf("rwxrwxrwz"))
    }

    // ── searching inside files ──

    @Test fun `only text files of a sensible size are read`() {
        assertTrue(ContentSearch.readable("notes.md", null, 100))
        assertTrue(ContentSearch.readable("x", "text/plain", 100))
        assertFalse(ContentSearch.readable("photo.jpg", "image/jpeg", 100))
        assertFalse(ContentSearch.readable("big.txt", "text/plain", ContentSearch.MAX_BYTES + 1L))
    }

    @Test fun `every word must be in the text, never in a binary one`() {
        val terms = com.eumeter.common.Match.terms("quick fox")
        assertTrue(ContentSearch.matches("The Quick brown FOX", terms))
        assertFalse(ContentSearch.matches("the quick dog", terms))
        assertFalse(ContentSearch.matches("quick\u0000fox", terms))
    }

    @Test fun `the search finds by contents, and stays in the folder when told to`() = runBlocking {
        val root = Loc("fs", "/r")
        val tree = mapOf(
            root to listOf(f("/r/a.txt"), f("/r/sub", dir = true)),
            Loc("fs", "/r/sub") to listOf(f("/r/sub/b.txt")),
        )
        val text = mapOf("/r/a.txt" to "nothing here", "/r/sub/b.txt" to "the secret word")
        val contents: suspend (Item, List<String>) -> Boolean = { i, t -> ContentSearch.matches(text[i.loc.path].orEmpty(), t) }
        val deep = NameSearch.run(listOf(root), "secret", list = { tree[it].orEmpty() }, contents = contents)
        assertEquals(listOf("b.txt"), deep.hits.map { it.name })
        val here = NameSearch.run(listOf(root), "secret", list = { tree[it].orEmpty() }, below = false, contents = contents)
        assertTrue(here.hits.isEmpty())
    }

    @Test fun `a link's name is the first one free`() {
        assertEquals("Link to a.txt", CollisionAsk.freeName("Link to a.txt", listOf("a.txt")))
        assertEquals("Link to a (3).txt", CollisionAsk.freeName("Link to a.txt", listOf("Link to a.txt", "Link to a (2).txt")))
    }
}
