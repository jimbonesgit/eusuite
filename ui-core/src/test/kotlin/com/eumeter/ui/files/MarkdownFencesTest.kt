package com.eumeter.ui.files

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import com.eumeter.ui.files.MarkdownFences.Code
import com.eumeter.ui.files.MarkdownFences.Prose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownFencesTest {

    @Test fun aFencedBlockComesOutWithoutItsFences() {
        val parts = MarkdownFences.split("# Title\n\n```kotlin\nval x = 1\nval y = 2\n```\n\nafter")
        assertEquals(listOf(Prose("# Title\n"), Code("val x = 1\nval y = 2", "kotlin"), Prose("\nafter")), parts)
    }

    @Test fun plainMarkdownIsOneProsePart() {
        assertEquals(listOf(Prose("a\n`inline`\nb")), MarkdownFences.split("a\n`inline`\nb"))
    }

    @Test fun tildesIndentsAndWindowsLineEndings() {
        assertEquals(listOf(Code("  x", ""), Prose("")), MarkdownFences.split("~~~\r\n  x\r\n~~~\r\n"))
        assertEquals(listOf(Prose("- item"), Code("code", "sh")), MarkdownFences.split("- item\n   ```sh\ncode\n   ```"))
    }

    @Test fun aFenceClosesOnlyOnItsOwnKindAndLength() {
        // a ``` line inside a ```` block, and a ~~~ line inside a ``` block, are code
        assertEquals(listOf(Code("```\ninner\n```", "md")), MarkdownFences.split("````md\n```\ninner\n```\n````"))
        assertEquals(listOf(Code("~~~", "")), MarkdownFences.split("```\n~~~\n```"))
    }

    @Test fun anUnclosedFenceRunsToTheEnd() {
        assertEquals(listOf(Prose("a"), Code("b\nc", "")), MarkdownFences.split("a\n```\nb\nc"))
    }

    @Test fun inlineCodeOnOneLineIsNotAFence() {
        assertEquals(listOf(Prose("```x``` and more")), MarkdownFences.split("```x``` and more"))
    }

    @Test fun markdownInsideAFenceIsLeftAlone() {
        assertEquals(listOf(Code("# not a heading\n- [ ] not a task", "")), MarkdownFences.split("```\n# not a heading\n- [ ] not a task\n```"))
    }

    @Test fun renderKeepsTheCodeAndSaysWhereItIs() {
        val mono = SpanStyle(fontFamily = FontFamily.Monospace)
        val r = MarkdownFences.render("intro\n```kotlin\nval x = 1\n```\noutro", mono) { AnnotatedString(it.uppercase()) }
        assertEquals("INTRO\nval x = 1\nOUTRO", r.text.text)
        assertEquals(listOf(6 until 15), r.blocks)
        assertEquals("val x = 1", r.text.text.substring(r.blocks[0].first, r.blocks[0].last + 1))
        assertTrue(r.text.spanStyles.any { it.item == mono && it.start == 6 && it.end == 15 })
    }

    /** The file viewer's page, through eumeter's own note renderer: no fence line, no language tag, the code intact. */
    @Test fun withTheNoteRendererNoFenceLineShows() {
        val src = "Some *text*\n\n```kotlin\nval x = 1\n```\n"
        val r = MarkdownFences.render(src, SpanStyle(fontFamily = FontFamily.Monospace)) {
            com.eumeter.ui.note.renderLiveMarkdown(it, Color.Red, Color.White, Color.Gray, revealRange = null).text
        }
        val shown = r.text.text
        assertFalse(shown, shown.contains("```") || shown.contains("`kotlin") || shown.contains("kotlin"))
        assertTrue(shown, shown.contains("val x = 1"))
        assertEquals("val x = 1", shown.substring(r.blocks.single().first, r.blocks.single().last + 1))
    }

    private val table = "Beds\n\n| Plant | Water |\n|:--|--:|\n| Mint | much |\n| Sage \\| thyme | little |\n\nEnd"

    @Test fun `a table's columns line up where they fit`() {
        val t = MarkdownFences.render(table, SpanStyle(), 40) { AnnotatedString(it) }.text.text
        assertEquals("Beds\n\nPlant         Water\nMint          much\nSage | thyme  little\n\nEnd", t)
    }

    @Test fun `a table too wide for the page is read row by row`() {
        val t = MarkdownFences.render(table, SpanStyle(), 12) { AnnotatedString(it) }.text.text
        assertEquals("Beds\n\nMint\nWater: much\n\nSage | thyme\nWater: little\n\nEnd", t)
    }

    @Test fun `bars without a line of dashes are text`() {
        val t = MarkdownFences.render("a | b\nc | d", SpanStyle()) { AnnotatedString(it) }.text.text
        assertEquals("a | b\nc | d", t)
    }
}
