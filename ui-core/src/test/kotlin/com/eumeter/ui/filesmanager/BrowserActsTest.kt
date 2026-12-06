package com.eumeter.ui.filesmanager

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The plain parts of the browser's 2026-12-06 additions (docs/FILES_ROADMAP.md
 * §9.2–9.3): a search narrowed by kind and by date, "Move to… / Copy to…"
 * (what the chooser hands the paster), "Remove from Recent", a tab's own menu.
 */
class BrowserActsTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0) =
        ZonedDateTime.of(LocalDate.of(y, m, d), LocalTime.of(h, min), zone).toInstant().toEpochMilli()
    /** Sunday 6 December 2026, mid-afternoon. */
    private val now = at(2026, 12, 6, 15, 30)

    private fun dir(path: String, modified: Long = 0L) = Item(Loc("fs", path), path.substringAfterLast('/'), true, modified = modified)
    private fun file(path: String, modified: Long = 0L, mime: String? = null) = Item(Loc("fs", path), path.substringAfterLast('/'), false, modified = modified, mime = mime)

    // ── narrowed by kind ──

    @Test fun `nothing chosen narrows nothing`() {
        val c = SearchNarrow.Choice()
        assertFalse(c.on)
        for (i in listOf(file("/a/x.bin"), dir("/a/d"), file("/a/p.jpg", now))) assertTrue(SearchNarrow.matches(i, c, now, zone))
        // "Dates…" opened with no day typed yet narrows nothing either
        assertFalse(SearchNarrow.Choice(span = SearchNarrow.Span.CUSTOM).on)
        assertTrue(SearchNarrow.matches(file("/a/x.bin"), SearchNarrow.Choice(span = SearchNarrow.Span.CUSTOM), now, zone))
    }

    @Test fun `each kind takes its own files, by name or by what the host says they are`() {
        fun takes(k: SearchNarrow.Kind, i: Item) = SearchNarrow.matches(i, SearchNarrow.Choice(kinds = setOf(k)), now, zone)
        assertTrue(takes(SearchNarrow.Kind.PICTURES, file("/a/p.JPG")))
        assertTrue(takes(SearchNarrow.Kind.PICTURES, file("/a/noext", mime = "image/png")))
        assertFalse(takes(SearchNarrow.Kind.PICTURES, file("/a/clip.mp4")))
        assertTrue(takes(SearchNarrow.Kind.VIDEO, file("/a/clip.mp4")))
        assertTrue(takes(SearchNarrow.Kind.AUDIO, file("/a/song.flac")))
        for (n in listOf("letter.docx", "tax.pdf", "talk.pptx", "sums.xlsx", "notes.txt", "notes.md", "rows.csv"))
            assertTrue(n, takes(SearchNarrow.Kind.DOCUMENTS, file("/a/$n")))
        assertFalse(takes(SearchNarrow.Kind.DOCUMENTS, file("/a/p.jpg")))
        assertFalse(takes(SearchNarrow.Kind.DOCUMENTS, file("/a/archive.zip")))
        // a folder is only ever a folder, whatever it is called
        assertTrue(takes(SearchNarrow.Kind.FOLDERS, dir("/a/Pictures.jpg")))
        assertFalse(takes(SearchNarrow.Kind.PICTURES, dir("/a/Pictures.jpg")))
        assertFalse(takes(SearchNarrow.Kind.FOLDERS, file("/a/p.jpg")))
    }

    @Test fun `several kinds take any of them`() {
        val c = SearchNarrow.Choice().toggled(SearchNarrow.Kind.PICTURES).toggled(SearchNarrow.Kind.VIDEO)
        assertTrue(SearchNarrow.matches(file("/a/p.jpg"), c, now, zone))
        assertTrue(SearchNarrow.matches(file("/a/v.mkv"), c, now, zone))
        assertFalse(SearchNarrow.matches(file("/a/t.txt"), c, now, zone))
        // tapped again, a kind goes off
        assertEquals(setOf(SearchNarrow.Kind.VIDEO), c.toggled(SearchNarrow.Kind.PICTURES).kinds)
    }

    // ── narrowed by date ──

    @Test fun `today, this week, this month and this year start where the day, week, month and year do`() {
        fun inSpan(s: SearchNarrow.Span, modified: Long, weekStart: DayOfWeek = DayOfWeek.MONDAY) =
            SearchNarrow.matches(file("/a/f.txt", modified), SearchNarrow.Choice(span = s), now, zone, weekStart)
        assertTrue(inSpan(SearchNarrow.Span.TODAY, at(2026, 12, 6, 0, 0)))
        assertFalse(inSpan(SearchNarrow.Span.TODAY, at(2026, 12, 5, 23, 59)))
        // the week of Sunday 6 December began on Monday 30 November
        assertTrue(inSpan(SearchNarrow.Span.WEEK, at(2026, 11, 30, 0, 0)))
        assertFalse(inSpan(SearchNarrow.Span.WEEK, at(2026, 11, 29, 23, 59)))
        // where the week starts on Sunday, it began today
        assertFalse(inSpan(SearchNarrow.Span.WEEK, at(2026, 12, 5, 12, 0), weekStart = DayOfWeek.SUNDAY))
        assertTrue(inSpan(SearchNarrow.Span.WEEK, at(2026, 12, 6, 1, 0), weekStart = DayOfWeek.SUNDAY))
        assertTrue(inSpan(SearchNarrow.Span.MONTH, at(2026, 12, 1, 0, 0)))
        assertFalse(inSpan(SearchNarrow.Span.MONTH, at(2026, 11, 30, 23, 59)))
        assertTrue(inSpan(SearchNarrow.Span.YEAR, at(2026, 1, 1, 0, 0)))
        assertFalse(inSpan(SearchNarrow.Span.YEAR, at(2025, 12, 31, 23, 59)))
    }

    @Test fun `a thing whose time isn't known passes no span`() {
        assertFalse(SearchNarrow.matches(file("/a/f.txt", 0L), SearchNarrow.Choice(span = SearchNarrow.Span.YEAR), now, zone))
    }

    @Test fun `one span at a time, and the one that is on goes off when tapped again`() {
        val c = SearchNarrow.Choice().toggled(SearchNarrow.Span.TODAY).toggled(SearchNarrow.Span.MONTH)
        assertEquals(SearchNarrow.Span.MONTH, c.span)
        assertNull(c.toggled(SearchNarrow.Span.MONTH).span)
    }

    @Test fun `two days named take both days whole, either end may be left open, and the wrong way round is read the right way`() {
        fun c(from: String?, to: String?) = SearchNarrow.Choice(span = SearchNarrow.Span.CUSTOM, from = from?.let(SearchNarrow::parseDay), to = to?.let(SearchNarrow::parseDay))
        fun takes(ch: SearchNarrow.Choice, modified: Long) = SearchNarrow.matches(file("/a/f.txt", modified), ch, now, zone)
        val both = c("2026-11-10", "2026-11-12")
        assertTrue(both.on)
        assertTrue(takes(both, at(2026, 11, 10, 0, 0)))
        assertTrue(takes(both, at(2026, 11, 12, 23, 59)))
        assertFalse(takes(both, at(2026, 11, 9, 23, 59)))
        assertFalse(takes(both, at(2026, 11, 13, 0, 0)))
        val swapped = c("2026-11-12", "2026-11-10")
        assertTrue(takes(swapped, at(2026, 11, 11)))
        assertFalse(takes(swapped, at(2026, 11, 13)))
        assertTrue(takes(c("2026-11-10", null), at(2026, 12, 1)))
        assertFalse(takes(c("2026-11-10", null), at(2026, 11, 9)))
        assertTrue(takes(c(null, "2026-11-10"), at(2020, 1, 1)))
        assertFalse(takes(c(null, "2026-11-10"), at(2026, 11, 11, 0, 0)))
    }

    @Test fun `a day is read as typed or not at all`() {
        assertEquals(LocalDate.of(2026, 12, 6), SearchNarrow.parseDay("2026-12-06"))
        assertEquals(LocalDate.of(2026, 12, 6), SearchNarrow.parseDay(" 2026-12-6 "))
        assertEquals(LocalDate.of(2026, 12, 6), SearchNarrow.parseDay("6.12.2026"))
        assertEquals(LocalDate.of(2026, 12, 6), SearchNarrow.parseDay("06/12/2026"))
        for (bad in listOf("", "yesterday", "2026-13-01", "2026-02-30", "12-06", "31.2.2026")) assertNull(bad, SearchNarrow.parseDay(bad))
    }

    @Test fun `kind and date narrow together, and the words say what was chosen`() {
        val c = SearchNarrow.Choice(kinds = setOf(SearchNarrow.Kind.VIDEO, SearchNarrow.Kind.PICTURES), span = SearchNarrow.Span.WEEK)
        assertTrue(SearchNarrow.matches(file("/a/p.jpg", at(2026, 12, 2)), c, now, zone))
        assertFalse(SearchNarrow.matches(file("/a/p.jpg", at(2026, 11, 2)), c, now, zone))
        assertFalse(SearchNarrow.matches(file("/a/t.txt", at(2026, 12, 2)), c, now, zone))
        assertEquals("pictures and video, this week", SearchNarrow.words(c))
        assertEquals("folders", SearchNarrow.words(SearchNarrow.Choice(kinds = setOf(SearchNarrow.Kind.FOLDERS))))
        assertEquals("since 2026-11-10", SearchNarrow.words(SearchNarrow.Choice(span = SearchNarrow.Span.CUSTOM, from = LocalDate.of(2026, 11, 10))))
        assertEquals("", SearchNarrow.words(SearchNarrow.Choice()))
    }

    // ── the narrowed walk (the existing search path, NameSearch) ──

    private val tree = mapOf(
        "/s" to listOf(dir("/s/Old", at(2020, 1, 1)), dir("/s/Trip", at(2026, 12, 5)), file("/s/tax 2026.pdf", at(2026, 3, 1))),
        "/s/Old" to listOf(file("/s/Old/beach.jpg", at(2026, 12, 6, 9, 0)), file("/s/Old/tax.txt", at(2019, 1, 1))),
        "/s/Trip" to listOf(file("/s/Trip/beach.mp4", at(2026, 12, 5)), file("/s/Trip/hill.jpg", at(2026, 11, 1))),
    )
    private val list: suspend (Loc) -> List<Item> = { l -> tree[l.path] ?: error("can't read") }
    private fun only(c: SearchNarrow.Choice): (Item) -> Boolean = { SearchNarrow.matches(it, c, now, zone) }

    @Test fun `a narrowed walk finds only what passes, and still goes into folders that don't`() = runBlocking {
        // "Old" was last changed in 2020 and is no picture, yet today's picture inside it is found
        val today = SearchNarrow.Choice(kinds = setOf(SearchNarrow.Kind.PICTURES), span = SearchNarrow.Span.TODAY)
        assertEquals(listOf("beach.jpg"), NameSearch.run(listOf(Loc("fs", "/s")), "beach", list, only = only(today)).hits.map { it.name })
        // words and kind together
        val videos = SearchNarrow.Choice(kinds = setOf(SearchNarrow.Kind.VIDEO))
        assertEquals(listOf("beach.mp4"), NameSearch.run(listOf(Loc("fs", "/s")), "beach", list, only = only(videos)).hits.map { it.name })
    }

    @Test fun `narrowed, no words are needed - without a narrowing an empty search still looks nowhere`() = runBlocking {
        val pictures = SearchNarrow.Choice(kinds = setOf(SearchNarrow.Kind.PICTURES))
        assertEquals(setOf("beach.jpg", "hill.jpg"), NameSearch.run(listOf(Loc("fs", "/s")), "", list, only = only(pictures)).hits.map { it.name }.toSet())
        val folders = SearchNarrow.Choice(kinds = setOf(SearchNarrow.Kind.FOLDERS), span = SearchNarrow.Span.WEEK)
        assertEquals(listOf("Trip"), NameSearch.run(listOf(Loc("fs", "/s")), "", list, only = only(folders)).hits.map { it.name })
        val none = NameSearch.run(listOf(Loc("fs", "/s")), "", list)
        assertEquals(0, none.folders); assertTrue(none.hits.isEmpty())
    }

    @Test fun `an untouched search finds what it found before the chips existed`() = runBlocking {
        assertEquals(listOf("tax 2026.pdf", "tax.txt"), NameSearch.run(listOf(Loc("fs", "/s")), "tax", list).hits.map { it.name })
    }

    // ── Move to… / Copy to…: what the chooser hands the paster ──

    private val a = file("/home/docs/a.txt")
    private val sub = dir("/home/docs/sub")

    @Test fun `the chooser opens where the things are, and its words name them`() {
        assertEquals(Loc("fs", "/home/docs"), MoveTo.start(listOf(a, sub), here = Loc("fs", "/elsewhere")))
        assertEquals(Loc("fs", "/elsewhere"), MoveTo.start(emptyList(), here = Loc("fs", "/elsewhere")))
        assertEquals("Move “a.txt” to…", MoveTo.title(listOf(a), move = true))
        assertEquals("Copy 2 items to…", MoveTo.title(listOf(a, sub), move = false))
        assertEquals("Move here", MoveTo.verb(true)); assertEquals("Copy here", MoveTo.verb(false))
    }

    @Test fun `the choice becomes a paste of those things there - a move or a copy as asked`() {
        val into = Loc("fs", "/home/pictures")
        assertEquals(Clip(listOf(a, sub), move = true), MoveTo.plan(listOf(a, sub), move = true, into = into, closed = false))
        assertEquals(Clip(listOf(a), move = false), MoveTo.plan(listOf(a), move = false, into = into, closed = false))
    }

    @Test fun `a move to where they already are, into themselves, or into a closed place is refused with its reason`() {
        assertEquals("Already here", MoveTo.refused(listOf(a, sub), move = true, into = Loc("fs", "/home/docs"), closed = false))
        assertNull(MoveTo.plan(listOf(a), move = true, into = Loc("fs", "/home/docs"), closed = false))
        // a copy beside the original is fine (it is kept as a second copy)
        assertNull(MoveTo.refused(listOf(a), move = false, into = Loc("fs", "/home/docs"), closed = false))
        assertNotNull(MoveTo.plan(listOf(a), move = false, into = Loc("fs", "/home/docs"), closed = false))
        // a folder into itself or below itself, moved or copied
        for (move in listOf(true, false)) {
            assertEquals("Not into itself", MoveTo.refused(listOf(sub), move, Loc("fs", "/home/docs/sub"), closed = false))
            assertEquals("Not into itself", MoveTo.refused(listOf(a, sub), move, Loc("fs", "/home/docs/sub/deeper"), closed = false))
        }
        // "subway" is not inside "sub"
        assertNull(MoveTo.refused(listOf(sub), true, Loc("fs", "/home/docs/subway"), closed = false))
        assertEquals("Nothing can be put here", MoveTo.refused(listOf(a), true, Loc("cat:images", ""), closed = true))
        assertEquals("Nothing chosen", MoveTo.refused(emptyList(), true, Loc("fs", "/home"), closed = false))
    }

    @Test fun `the places to jump to stand as the side list has them, never by name`() {
        fun p(id: String, label: String) = MoveTo.Place(id, label, Loc("fs", "/$label"))
        val home = listOf(p("p:home", "Home"))
        val bookmarks = listOf(p("b:work", "Work"), p("b:archive", "Archive"))
        val usual = listOf(p("p:downloads", "Downloads"), p("p:documents", "Documents"))
        // suggested: home, the person's bookmarks as they added them, then the usual places as the host lists them
        assertEquals(listOf("Home", "Work", "Archive", "Downloads", "Documents"), MoveTo.places(home, bookmarks, usual, stored = null).map { it.label })
        // the side list dragged into another order: that order
        assertEquals(listOf("Downloads", "Home", "Work", "Archive", "Documents"),
            MoveTo.places(home, bookmarks, usual, stored = listOf("p:downloads", "p:home", "b:work", "b:archive", "p:documents")).map { it.label })
        // one place bookmarked and listed among the usual ones shows once
        val twice = MoveTo.places(home, listOf(MoveTo.Place("b:dl", "My downloads", Loc("fs", "/Downloads"))), usual, null)
        assertEquals(listOf("Home", "My downloads", "Documents"), twice.map { it.label })
    }

    // ── Remove from Recent ──

    @Test fun `a row taken out of Recent is left out of the list and nothing else`() {
        val one = file("/home/a.txt", at(2026, 12, 1)); val two = file("/home/b.txt", at(2026, 12, 2))
        val hidden = RecentHidden.hide(emptyList(), one)
        assertEquals(listOf(two), RecentHidden.shown(listOf(one, two), hidden))
        // Undo shows it again
        assertEquals(listOf(one, two), RecentHidden.shown(listOf(one, two), RecentHidden.show(hidden, one)))
        // nothing hidden: the list as the system gave it
        assertEquals(listOf(one, two), RecentHidden.shown(listOf(one, two), emptyList()))
    }

    @Test fun `changed again, the file is a new thing in Recent and shows again`() {
        val one = file("/home/a.txt", at(2026, 12, 1))
        val hidden = RecentHidden.hide(emptyList(), one)
        val later = one.copy(modified = at(2026, 12, 6))
        assertEquals(listOf(later), RecentHidden.shown(listOf(later), hidden))
    }

    @Test fun `what is left out is remembered as text, each once, the oldest let go`() {
        val one = file("/home/a.txt", 5L)
        val twice = RecentHidden.hide(RecentHidden.hide(emptyList(), one), one)
        assertEquals(1, twice.size)
        assertEquals(twice, RecentHidden.decode(RecentHidden.encode(twice)))
        assertNull(RecentHidden.encode(emptyList()))
        assertEquals(emptyList<String>(), RecentHidden.decode(null))
        assertEquals(emptyList<String>(), RecentHidden.decode("not json"))
        var many = emptyList<String>()
        repeat(RecentHidden.MAX + 10) { n -> many = RecentHidden.hide(many, file("/home/f$n", 1L)) }
        assertEquals(RecentHidden.MAX, many.size)
        assertFalse(RecentHidden.keyOf(file("/home/f0", 1L)) in many)
        assertTrue(RecentHidden.keyOf(file("/home/f${RecentHidden.MAX + 9}", 1L)) in many)
    }

    // ── a tab's own menu ──

    @Test fun `a tab's menu duplicates it, closes it, and closes the others when there are any`() {
        assertEquals(listOf("Duplicate tab", "Close tab"), TabActs.words(count = 1, i = 0))
        assertEquals(listOf("Duplicate tab", "Close tab", "Close other tabs"), TabActs.words(count = 3, i = 1))
        assertTrue(TabActs.words(count = 3, i = 3).isEmpty())
        assertTrue(TabActs.words(count = 0, i = 0).isEmpty())
    }

    @Test fun `close other tabs closes every tab but that one, last first so each index holds`() {
        assertEquals(listOf(3, 2, 0), TabActs.others(count = 4, keep = 1))
        assertTrue(TabActs.others(count = 1, keep = 0).isEmpty())
        assertTrue(TabActs.others(count = 3, keep = 7).isEmpty())
        // run against a list as the manager runs it
        val tabs = mutableListOf("a", "b", "c", "d")
        TabActs.others(tabs.size, 1).forEach { tabs.removeAt(it) }
        assertEquals(listOf("b"), tabs)
        assertEquals("3 tabs closed · Ctrl+Shift+T brings one back", TabActs.closedNote(3))
        assertEquals("1 tab closed · Ctrl+Shift+T brings one back", TabActs.closedNote(1))
    }

    @Test fun `the menu's rows run the acts the manager set, for that tab`() {
        val did = ArrayList<String>()
        val acts = TabActs().apply {
            count = { 2 }; duplicate = { did += "dup$it" }; close = { did += "close$it" }; closeOthers = { did += "others$it" }
        }
        acts.menu(1).forEach { (_, run) -> run() }
        assertEquals(listOf("dup1", "close1", "others1"), did)
        assertTrue(acts.menu(5).isEmpty())
    }
}
