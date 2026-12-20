package com.eumeter.ui.note

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Normalizer

class NoteFindTest {
    private fun found(text: String, q: String) = NoteFind.matches(text, q).map { text.substring(it.start, it.end) }
    private fun at(text: String, q: String) = NoteFind.matches(text, q).map { it.start to it.end }

    @Test fun `case does not count`() {
        assertEquals(listOf("The", "the", "THE"), found("The cat, the dog, THE end", "tHe"))
    }

    @Test fun `accents do not count, either way round`() {
        assertEquals(listOf("Café", "cafe", "CAFÉ"), found("Café cafe CAFÉ", "cafe"))
        assertEquals(listOf("cafe", "café"), found("cafe café", "CAFÉ"))
        assertEquals(listOf("Žluťoučký"), found("xx Žluťoučký", "zlutoucky"))
    }

    @Test fun `an accent written as its own character belongs to its letter`() {
        val d = Normalizer.normalize("né à Zürich, née", Normalizer.Form.NFD)
        for (m in NoteFind.matches(d, "ne")) {
            assertTrue("the range ends after the accent", m.end == d.length || d[m.end] !in '̀'..'ͯ')
        }
        assertEquals("né", Normalizer.normalize(found(d, "ne").first(), Normalizer.Form.NFC))
        assertEquals(2, found(d, "né").size)
        assertEquals("Zürich", Normalizer.normalize(found(d, "zurich").single(), Normalizer.Form.NFC))
    }

    @Test fun `offsets hold after characters that change length`() {
        val t = "İstanbul ß Straße ŉ ﬁn x"
        assertEquals(listOf("x"), found(t, "x"))
        assertEquals(listOf(t.lastIndex to t.length), at(t, "x"))
        assertEquals(listOf("Straße"), found(t, "strasse"))
        assertEquals(listOf("İstanbul"), found(t, "istanbul"))
        assertEquals(listOf("ﬁn"), found(t, "fin"))
    }

    @Test fun `half a character is never a match`() {
        assertEquals(emptyList<String>(), found("aß", "as"))
        assertEquals(listOf("ß"), found("ß", "ss"))
        assertEquals(emptyList<String>(), found("각", "가"))
    }

    @Test fun `scripts whose marks spell other words keep them`() {
        assertEquals(listOf("かき"), found("かき がき", "かき"))
        assertEquals(listOf("がき"), found("かき がき", "がき"))
        assertEquals(listOf("σοφός", "ΣΟΦΟΣ"), found("σοφός ΣΟΦΟΣ", "σοφοσ"))
    }

    @Test fun `emoji and characters beyond the first plane`() {
        val t = "😀 naïve 😀😀 end"
        assertEquals(listOf("naïve"), found(t, "naive"))
        assertEquals(listOf(0 to 2, 9 to 11, 11 to 13), at(t, "😀"))
        assertEquals(listOf("𐐀"), found("x𐐀", "𐐨"))
    }

    @Test fun `quotes, spaces and what cannot be seen`() {
        assertEquals(listOf("don’t"), found("I don’t", "don't"))
        assertEquals(listOf("a b"), found("a b", "a b"))
        assertEquals(listOf("hy­phen"), found("hy­phen", "hyphen"))
        assertEquals(emptyList<String>(), found("anything", "​"))
    }

    @Test fun `nothing, no match, never overlapping, the limit`() {
        assertEquals(emptyList<String>(), found("abc", ""))
        assertEquals(emptyList<String>(), found("", "a"))
        assertEquals(emptyList<String>(), found("abc", "abcd"))
        assertEquals(listOf(0 to 2, 2 to 4), at("aaaaa", "aa"))
        assertEquals(3, NoteFind.matches("aaaaaaa", "a", limit = 3).size)
        assertEquals(listOf("."), found("a.b", "."))
    }

    @Test fun `every match is found again at its own range, on mixed text`() {
        val rnd = java.util.Random(7)
        val bits = listOf("a", "é", "é", "ß", "S", "ﬁ", "\n", " ", "😀", "İ", "が", "​", "-", "각")
        repeat(400) {
            val t = (0 until 60).joinToString("") { bits[rnd.nextInt(bits.size)] }
            for (q in listOf("a", "e", "ss", "s", "fi", "i", " ", "😀")) {
                var last = 0
                for (m in NoteFind.matches(t, q)) {
                    assertTrue(m.start >= last && m.end > m.start && m.end <= t.length)
                    last = m.end
                    assertEquals(listOf(0 to m.end - m.start), at(t.substring(m.start, m.end), q))
                }
            }
        }
    }

    @Test fun `the nearest match from the caret, round to the first`() {
        val m = NoteFind.matches("x a x a x", "x")
        assertEquals(0, NoteFind.nearest(m, 0))
        assertEquals(1, NoteFind.nearest(m, 1))
        assertEquals(0, NoteFind.nearest(m, 9))
        assertEquals(-1, NoteFind.nearest(emptyList(), 0))
    }

    @Test fun `the caret goes on the match and selects nothing`() {
        assertEquals(TextRange(4), NoteFind.matches("the cat", "cat").single().caretIn("the cat"))
        assertEquals(TextRange(2), TextMatch(9, 12).caretIn("ab"))
    }

    // ── shown, with nothing changed ────────────────────────────────────

    private val doc = "# Head\nplain bold word\n- a bullet word\n    - nested Wörd\n- [ ] task word\nsee [[Some Note]] and **word** end"

    private fun live(folded: Set<String> = emptySet(), ref: RenderedMarkdownRef = RenderedMarkdownRef()): Pair<VisualTransformation, RenderedMarkdownRef> =
        LiveMarkdownTransformation(Color.Blue, Color.Black, Color.Gray, revealRange = null, foldedKeys = folded, prefixWidthSp = { 10f }) { ref.value = it } to ref

    @Test fun `highlighting keeps every character and every offset, hanging lines included`() {
        val (inner, ref) = live()
        val plain = inner.filter(AnnotatedString(doc))
        assertTrue("the stand-ins are there", plain.text.text.contains('​'))
        val ms = NoteFind.matches(doc, "word")
        assertEquals(5, ms.size)
        val lit = FindHighlight(inner, ms, 2, Color.Red, Color.Green) { ref.value?.links.orEmpty() }.filter(AnnotatedString(doc))
        assertEquals(plain.text.text, lit.text.text)
        assertEquals(plain.text.paragraphStyles, lit.text.paragraphStyles)
        for (i in 0..doc.length) assertEquals(plain.offsetMapping.originalToTransformed(i), lit.offsetMapping.originalToTransformed(i))
        for (i in 0..lit.text.length) assertEquals(plain.offsetMapping.transformedToOriginal(i), lit.offsetMapping.transformedToOriginal(i))
        val spans = lit.text.spanStyles.filter { it.item.background == Color.Red || it.item.background == Color.Green }
        assertEquals(listOf("word", "word", "Wörd", "word", "word"), spans.map { lit.text.text.substring(it.start, it.end) })
        assertEquals(1, spans.count { it.item.background == Color.Green })
        assertEquals("Wörd", spans.single { it.item.background == Color.Green }.let { lit.text.text.substring(it.start, it.end) })
    }

    @Test fun `a match in a link lights the label`() {
        val (inner, ref) = live()
        val lit = FindHighlight(inner, NoteFind.matches(doc, "note"), 0, Color.Red, Color.Green) { ref.value?.links.orEmpty() }.filter(AnnotatedString(doc))
        val s = lit.text.spanStyles.single { it.item.background == Color.Green }
        assertEquals("Some Note", lit.text.text.substring(s.start, s.end))
    }

    @Test fun `a match inside a fold paints nothing and breaks nothing`() {
        val line = doc.split("\n").indexOf("- a bullet word")
        val (inner, ref) = live(setOf(foldKeyOf(line, "- a bullet word")))
        val ms = NoteFind.matches(doc, "nested")
        val lit = FindHighlight(inner, ms, 0, Color.Red, Color.Green) { ref.value?.links.orEmpty() }.filter(AnnotatedString(doc))
        assertTrue(!lit.text.text.contains("nested"))
        assertTrue(lit.text.spanStyles.none { it.item.background == Color.Green })
    }

    @Test fun `stale matches past a shorter text are left out`() {
        val lit = FindHighlight(VisualTransformation.None, listOf(TextMatch(0, 2), TextMatch(50, 60)), 1, Color.Red, Color.Green).filter(AnnotatedString("abc"))
        assertEquals(1, lit.text.spanStyles.size)
    }

    // ── the session ────────────────────────────────────────────────────

    @Test fun `opening takes a short selection as the query, a long or broken one not`() {
        fun q(sel: TextRange, text: String = "one two\nthree") = NoteFindSession().apply { open(TextFieldValue(text, sel)) }.bar.query
        assertEquals("two", q(TextRange(4, 7)))
        assertEquals("", q(TextRange(4)))
        assertEquals("", q(TextRange(4, 10)))
        assertEquals("", q(TextRange(0, 200), "x".repeat(200)))
    }

    @Test fun `steps go round`() {
        val f = NoteFindSession().apply { open(TextFieldValue("")); matches = NoteFind.matches("x x x", "x") }
        f.step(false); assertEquals(2, f.bar.current)
        f.step(true); assertEquals(0, f.bar.current)
        f.close(); assertEquals(null, f.current); f.step(true); assertEquals(0, f.bar.current)
    }

    // ── a list ─────────────────────────────────────────────────────────

    @Test fun `a list's matches come back to their own lines`() {
        val l = LinesFind(listOf("buy milk", "", "Milk the cow", "end"))
        val ms = NoteFind.matches(l.text, "milk")
        assertEquals(listOf(0, 2), ms.map { l.lineOf(it) })
        assertEquals(listOf(TextMatch(4, 8)), l.matchesIn(0, ms))
        assertEquals(emptyList<TextMatch>(), l.matchesIn(1, ms))
        assertEquals(listOf(TextMatch(0, 4)), l.matchesIn(2, ms))
        assertEquals(TextMatch(0, 4), l.inLine(ms[1]))
        assertEquals(emptyList<TextMatch>(), LinesFind(emptyList()).matchesIn(0, ms))
    }

    @Test fun `a basic keeps its own icon whatever app it opens, and an app wears the app's`() {
        for (kind in com.eumeter.ui.widget.WidgetKind.basics) {
            val w = com.eumeter.ui.widget.WidgetSpec(kind, packageName = "some.app", desktopTarget = "some-program")
            assertTrue(kind.key, w.keepsOwnFace)
            assertEquals(w, com.eumeter.ui.widget.WidgetSpec.parse(w.toConfig()))
        }
        assertTrue(!com.eumeter.ui.widget.WidgetSpec(com.eumeter.ui.widget.WidgetKind.APP, packageName = "some.app").keepsOwnFace)
    }

    @Test fun `changing the app a tile opens leaves the icon chosen for it`() {
        val before = """{"widget":"app","package":"a.b","icon":"star","drawerUid":"d"}"""
        val after = org.json.JSONObject(com.eumeter.ui.widget.WidgetSpec.parse(before)!!.copy(packageName = "c.d").toConfig(before))
        assertEquals("star", after.getString("icon")); assertEquals("d", after.getString("drawerUid")); assertEquals("c.d", after.getString("package"))
    }
}
