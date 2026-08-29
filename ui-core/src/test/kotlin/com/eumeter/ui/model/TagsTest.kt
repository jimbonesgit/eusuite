package com.eumeter.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tag format, pinned.
 *
 * The separator IS the data: the phone has always written tags
 * space-separated, and the desktop used to write them comma-separated. Each
 * device read its own back correctly and the other's as one long nonsense
 * tag — "walk, outdoors" arriving on the phone as a single tag called
 * "walk," and "walk outdoors" arriving on the desktop as "walk outdoors".
 * That is the whole reason tags appeared not to work across devices.
 *
 * One definition now, used by both platforms' pickers, displays, log filter
 * and rename cascade.
 */
class TagsTest {

    @Test
    fun `tags are separated by spaces`() {
        assertEquals(listOf("walk", "outdoors"), parseTags("walk outdoors"))
        assertEquals("walk outdoors", formatTags(listOf("walk", "outdoors")))
    }

    @Test
    fun `a comma-separated row written by an older desktop still comes apart`() {
        // Read-side tolerance only: rows already in people's folders were
        // written with commas and must not read back as one giant tag.
        assertEquals(listOf("walk", "outdoors"), parseTags("walk,outdoors"))
        assertEquals(listOf("walk", "outdoors"), parseTags("walk, outdoors"))
    }

    @Test
    fun `nothing writes commas any more`() {
        assertEquals("walk outdoors", formatTags(listOf("walk", "outdoors")))
        assertFalse(formatTags(listOf("a", "b"))!!.contains(","))
    }

    @Test
    fun `a tag with a space in it becomes one hyphenated tag`() {
        // The separator is a space, so "deep work" has to become one token
        // rather than silently becoming two tags.
        assertEquals("deep-work", tagToken("deep work"))
        assertEquals(listOf("deep-work"), parseTags(formatTags(listOf("deep work"))))
    }

    @Test
    fun `blank and whitespace-only input yields no tags`() {
        assertEquals(emptyList<String>(), parseTags(null))
        assertEquals(emptyList<String>(), parseTags(""))
        assertEquals(emptyList<String>(), parseTags("   "))
        assertNull(formatTags(emptyList()))
        assertNull(formatTags(listOf("  ")))
    }

    @Test
    fun `extra whitespace between tags is not a tag`() {
        assertEquals(listOf("a", "b"), parseTags("  a   b  "))
    }

    @Test
    fun `a round trip is stable`() {
        val raw = "walk outdoors morning"
        assertEquals(raw, formatTags(parseTags(raw)))
    }

    @Test
    fun `membership ignores case, as every tag surface does`() {
        assertTrue(listOf("Health").containsTag("health"))
        assertTrue(listOf("health").containsTag("HEALTH"))
        assertFalse(listOf("health").containsTag("work"))
    }

    @Test
    fun `the display line is what the phone shows`() {
        assertEquals("#walk #outdoors", tagsDisplay("walk outdoors"))
        assertNull(tagsDisplay(null))
        assertNull(tagsDisplay("   "))
    }
}
