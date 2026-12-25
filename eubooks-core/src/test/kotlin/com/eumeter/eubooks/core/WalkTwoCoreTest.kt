package com.eumeter.eubooks.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The second walk's findings that are decided here, with no screen: readings over words (ruby) stay out of the
 * chapter's text, and words chosen over a highlight join it.
 */
class WalkTwoCoreTest {
    private fun read(body: String) = XhtmlReader.read("""<html xmlns="http://www.w3.org/1999/xhtml"><body>$body</body></html>""", "c.xhtml")

    @Test fun aReadingOverWordsIsNotRunIntoThem() {
        val ch = read("<p>彼は<ruby>漢字<rp>(</rp><rt>かんじ</rt><rp>)</rp></ruby>を<ruby>読<rt>よ</rt></ruby>む。</p>")
        // the words are the book's words: what Find looks through, what a highlight from Kindle carries (it ran together as 漢字(かんじ)を読よむ)
        assertEquals("彼は漢字を読む。", ch.text)
        val p = ch.blocks.single() as Para
        assertEquals(listOf(Ruby(2, 4, "かんじ"), Ruby(5, 6, "よ")), p.rubies)
        assertEquals(listOf("漢字", "読"), p.rubies.map { p.text.substring(it.start, it.end) })
    }

    @Test fun aReadingForEachPartOfOneRuby() {
        val ch = read("<p><ruby>東<rt>とう</rt>京<rt>きょう</rt></ruby>へ行く</p>")
        assertEquals("東京へ行く", ch.text)
        assertEquals(listOf(Ruby(0, 1, "とう"), Ruby(1, 2, "きょう")), (ch.blocks.single() as Para).rubies)
    }

    @Test fun aParagraphsLeadingSpaceMovesItsReadingsWithIt() {
        val ch = read("<p>  <b>さて</b>、<ruby>今日<rt>きょう</rt></ruby>は</p><p>next</p>")
        val p = ch.blocks[0] as Para
        assertEquals("さて、今日は", p.text); assertEquals(listOf(Ruby(3, 5, "きょう")), p.rubies)
        assertTrue((ch.blocks[1] as Para).rubies.isEmpty())
    }

    private fun hl(uid: String, ch: Int, s: Int, e: Int, deleted: Boolean = false, placement: Placement = Placement.PLACED) =
        Annotation(uid = uid, book = "b", kind = Kind.HIGHLIGHT, anchor = Anchor("x", chapter = ch, start = s, end = e), placement = placement, deleted = deleted)

    @Test fun wordsChosenOverHighlightsJoinThem() {
        val notes = listOf(hl("a", 0, 10, 20), hl("b", 0, 30, 40), hl("c", 1, 10, 20), hl("d", 0, 12, 18, deleted = true), hl("e", 0, 0, 100, placement = Placement.UNPLACED), hl("f", 0, 38, 55))
        // the very same words: that one highlight, its own range
        assertEquals(Triple(10, 20, listOf("a")), Highlights.join(notes, 0, 10, 20).let { Triple(it.first, it.second, it.third.map { a -> a.uid }) })
        // a run over the first's end: one stretch from the first word of either to the last
        assertEquals(Triple(10, 25, listOf("a")), Highlights.join(notes, 0, 15, 25).let { Triple(it.first, it.second, it.third.map { a -> a.uid }) })
        // a run that reaches a second one takes in what that one overlaps too
        assertEquals(Triple(10, 55, listOf("a", "b", "f")), Highlights.join(notes, 0, 18, 32).let { Triple(it.first, it.second, it.third.map { a -> a.uid }) })
        // side by side is not over: two highlights end to start stay two
        assertEquals(Triple(20, 30, emptyList<String>()), Highlights.join(notes, 0, 20, 30).let { Triple(it.first, it.second, it.third.map { a -> a.uid }) })
        // another chapter's, a removed one and one with no place are never joined
        assertEquals(Triple(60, 70, emptyList<String>()), Highlights.join(notes, 0, 60, 70).let { Triple(it.first, it.second, it.third.map { a -> a.uid }) })
    }

    @Test fun highlightsMadeTwiceOverTheSameWordsGoTogether() {
        val notes = listOf(hl("a", 0, 10, 20), hl("b", 0, 10, 20), hl("c", 0, 10, 21), hl("d", 1, 10, 20))
        assertEquals(listOf("b"), Highlights.twins(notes, notes[0]).map { it.uid })
    }
}
