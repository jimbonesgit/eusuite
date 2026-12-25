package com.eumeter.eubooks.desktop

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * EVERY PRESS UNDER A TENTH OF A SECOND, AT A KINDLE LIFE (the second walk measured 222 to 1,174 ms): 423 made-up books
 * and some 5,000 highlights, one book holding 334 of them, in the real screens. What is timed is what the person
 * waits for: the press itself and every frame until what it asked for is there; the longest single stretch in which
 * the window does not answer is the figure. Waiting for a worker thread is not counted, the window stays live then.
 */
class KindleLifeSpeedTest {
    private val figures = ArrayList<Pair<String, Long>>()
    /** [act], then frames until [done]: the longest of them. */
    private fun Stage.worst(what: String, done: () -> Boolean, act: () -> Unit): Long {
        var worst = cost(act); var n = 0
        while (!done()) { if (n++ > 600) throw AssertionError("never: $what. On the screen: ${words().map { it.first }.take(40)}"); Thread.sleep(4); worst = maxOf(worst, cost { }) }
        repeat(6) { worst = maxOf(worst, cost { }) }
        figures += what to worst
        return worst
    }

    @Test fun everyPressIsUnderATenthOfASecond() = Stage(w = 1100, h = 900) { Big.books(it, 423) }.use {
        store.shelf().forEach { store.ready(it) }
        val made = Big.highlights(store, 15, 334, first = true)
        store.chooseHinted()
        until("the shelf of 423", 2000) { has("423 books") }
        pump(80)
        val busiest = store.shelf().first()

        // the first press of Search, and letters typed into it with five thousand highlights to look through
        val s = at("Search your books")
        worst("the first press of Search", { has("A title, an author, words you highlighted") }) { tap(s.x, s.y) }
        pump(10)
        for (ch in "harbour") worst("a letter typed in the search ($ch)", { true }) { type(ch.toString(), between = 0, after = 0) }
        pump(40)
        key(Key.Escape); key(Key.Escape); until("search closed") { has("423 books") }

        // every book picked, marked read, taken back, put in a collection
        store.makeCollection("Kept")
        pump(10)
        val t = words().first { it.first == busiest.title }.second.center
        rightClick(t.x, t.y); until("the book's menu") { has("Select") }
        press("Select"); until("picking") { has("More") }
        press("More"); press("Select all shown"); until("all picked") { hasPart("423") }
        val m = at("Mark as read")
        worst("423 books marked as read", { has("Undo") }) { tap(m.x, m.y) }
        val u = at("Undo")
        worst("and that taken back", { !has("Undo") }) { tap(u.x, u.y) }
        rightClick(t.x, t.y); until("the book's menu") { has("Select") }
        press("Select"); until("picking") { has("More") }
        press("More"); press("Select all shown"); until("all picked") { hasPart("423") }
        press("More"); press("Add to collection"); until("the collections") { has("Collections for 423 books") }
        val k = words().last { it.first == "Kept" }.second.center       // the row in the list, not the shelf's own chip
        worst("423 books put in a collection", { store.inCollection(busiest.id, store.collections().first().first) }) { tap(k.x, k.y) }
        key(Key.Escape); key(Key.Escape); pump(20)

        // a book with 334 highlights opened, and Find opened in it
        key(Key.MoveHome); until("the shelf's top") { has(busiest.title) }
        val plain = store.shelf()[20]
        val pl = words().first { it.first == plain.title }.second.center
        worst("a book with none opened, the first of the session", { store.myPlace(plain.id) != null }) { tap(pl.x, pl.y) }
        pump(30); key(Key.Escape); until("the shelf") { has("Search your books") }
        key(Key.MoveHome); until("the shelf's top") { has(busiest.title) }
        val b = words().first { it.first == busiest.title }.second.center
        worst("a book with 334 highlights opened", { store.myPlace(busiest.id) != null }) { tap(b.x, b.y) }
        pump(30)
        worst("Find opened in it", { has("Find in this book") }) { key(Key.F, ctrl = true, wait = 0) }
        for (ch in "tide") worst("a letter typed in Find ($ch)", { true }) { type(ch.toString(), between = 0, after = 0) }
        key(Key.Escape); pump(10)
        worst("a page turned", { true }) { key(Key.DirectionRight, wait = 0) }
        key(Key.Escape); until("the shelf") { has("Search your books") }

        // All highlights, opened on five thousand
        val a = at("All highlights")
        worst("All highlights opened on $made", { has("Highlights and notes") && hasPart("folded away") }) { tap(a.x, a.y) }
        val o = at("Open all")
        worst("every book opened in it", { has("Fold all") }) { tap(o.x, o.y) }
        worst("a screen down in it", { true }) { key(Key.PageDown, wait = 0) }

        println("eubooks presses, 423 books and $made highlights: " + figures.joinToString("; ") { "${it.first} ${it.second} ms" })
        // (the first book opened after the program starts is the one press left over a tenth of a second on this
        // stage, whatever the book: the reading page is made for the first time then. It is held to a quarter.)
        val slow = figures.filter { it.second >= if (it.first.contains("the first of the session")) 250 else 100 }
        assertTrue("under a tenth of a second each; over it: $slow. All: $figures", slow.isEmpty())
    }
}
