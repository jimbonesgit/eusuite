package com.eumeter.ui.note

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Links draw as links: brackets and targets hidden, the label coloured and
 * recorded so a click can follow it. Obsidian's [[wiki links]] included —
 * an imported vault is full of them, and they must at least READ correctly
 * even before anything resolves them to another note.
 */
class LinkRenderTest {

    private fun render(source: String) = renderLiveMarkdown(
        source = source,
        accent = Color.Blue,
        onSurface = Color.Black,
        codeBackground = Color.Gray,
        revealRange = null,
    )

    @Test fun `a wiki link shows its name without the brackets`() {
        val r = render("see [[Some Note]] here")
        assertEquals("see Some Note here", r.text.text)
        val hit = r.links.single()
        assertEquals("Some Note", hit.target)
        assertTrue("wiki links are marked as such", hit.isWiki)
    }

    @Test fun `a wiki alias is what the reader sees`() {
        val r = render("see [[Some Note|that one]] here")
        assertEquals("see that one here", r.text.text)
        // But it still points at the note, not at the alias.
        assertEquals("Some Note", r.links.single().target)
    }

    @Test fun `a markdown link hides its target`() {
        val r = render("read [the docs](https://example.com/x) now")
        assertEquals("read the docs now", r.text.text)
        val hit = r.links.single()
        assertEquals("https://example.com/x", hit.target)
        assertTrue("external links are not wiki links", !hit.isWiki)
    }

    @Test fun `a bare url is a link and keeps its text`() {
        val r = render("go to https://example.com/x now")
        assertEquals("go to https://example.com/x now", r.text.text)
        assertEquals("https://example.com/x", r.links.single().target)
    }

    @Test fun `the hit spans exactly the label`() {
        val r = render("see [[Some Note]] here")
        val hit = r.links.single()
        assertEquals("Some Note", r.text.text.substring(hit.transStart, hit.transEnd))
    }

    @Test fun `links work on a bullet line alongside emphasis`() {
        val r = render("- **bold** and [[A Note]]")
        // "• " uses an EN SPACE so the bullet maps one-to-one onto "- ".
        assertEquals("• bold and A Note", r.text.text)
        assertEquals("A Note", r.links.single().target)
    }

    @Test fun `several links on one line are all found`() {
        val r = render("[[One]] then [[Two]] then [three](https://e.com)")
        assertEquals(listOf("One", "Two", "https://e.com"), r.links.map { it.target })
    }

    @Test fun `a url containing underscores is not italicised apart`() {
        val src = "see https://example.com/a_b_c end"
        val r = render(src)
        assertEquals(src, r.text.text)
        assertEquals("https://example.com/a_b_c", r.links.single().target)
    }

    /** Hiding a link's target must not break editing anywhere in the doc. */
    @Test fun `offset mapping stays total and monotonic with links`() {
        val src = "# T\n- [[A Note]] and [x](https://e.com/y)\n- [ ] task with https://e.com\nplain"
        val r = render(src)
        var prev = -1
        for (o in 0..src.length) {
            val t = r.mapping.originalToTransformed(o)
            assertTrue("not monotonic at $o", t >= prev)
            prev = t
            assertTrue("transformed $t out of range at $o", t in 0..r.text.text.length)
            val back = r.mapping.transformedToOriginal(t)
            assertTrue("original $back out of range at $o", back in 0..src.length)
        }
    }

    /**
     * The target text a link hands to a resolver. Both platforms trim an
     * Obsidian-style path and a ".md" suffix off it before matching a note
     * by name, so the renderer must hand over the raw target unchanged.
     */
    @Test fun `a wiki target keeps its path and suffix for the resolver to trim`() {
        val r = render("see [[notes/Some Note.md]] here")
        assertEquals("notes/Some Note.md", r.links.single().target)
        // What the READER sees is still the whole inner text, as Obsidian shows it.
        assertEquals("see notes/Some Note.md here", r.text.text)
    }

    @Test fun `the caret's own line still shows link syntax so it can be edited`() {
        val src = "see [[Some Note]] here"
        val r = renderLiveMarkdown(
            source = src,
            accent = Color.Blue,
            onSurface = Color.Black,
            codeBackground = Color.Gray,
            revealRange = 0..src.length,
            caretRange = 0..0,
        )
        assertEquals(src, r.text.text)
    }
}
