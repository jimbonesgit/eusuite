package com.eumeter.ui.cabinet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FilingTest {

    @Test fun `a title names the note before its text does`() {
        assertEquals("Garden plan", NoteNaming.fromText("  Garden plan ", "# Something else\nbody"))
    }

    @Test fun `first non-blank line, markdown scaffolding stripped`() {
        assertEquals("Buy seeds", NoteNaming.fromText(null, "\n\n## Buy seeds\n- carrots"))
        assertEquals("Call the vet", NoteNaming.fromText(null, "- [ ] Call the vet\n"))
        assertEquals("Call the vet", NoteNaming.fromText(null, "1. **Call** _the_ `vet`"))
        assertEquals("Ideas", NoteNaming.fromText(null, "> Ideas"))
        assertEquals("plan", NoteNaming.fromText(null, "[[plan|the plan]] is here".substringBefore(" is")))
    }

    @Test fun `path characters become spaces, nothing to name by is null`() {
        assertEquals("a b c", NoteNaming.fromText(null, "a/b:c"))
        assertNull(NoteNaming.fromText(null, "   \n\n  "))
        assertNull(NoteNaming.fromText("", "***"))
    }

    @Test fun `long lines are cut at a word boundary`() {
        val long = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen"
        val name = NoteNaming.fromText(null, long)!!
        assert(name.length <= 60)
        assert(!name.endsWith(" "))
        assert(long.startsWith(name))
        assert(long[name.length] == ' ')
    }

    @Test fun `recents come back newest first and capped`() {
        var json: String? = null
        json = FilingRecents.withUsed(json, "drawer:a")
        Thread.sleep(2)
        json = FilingRecents.withUsed(json, "unsorted")
        Thread.sleep(2)
        json = FilingRecents.withUsed(json, "drawer:b")
        Thread.sleep(2)
        json = FilingRecents.withUsed(json, "home")
        assertEquals(listOf("home", "drawer:b", "unsorted"), FilingRecents.recent(json))
        assertEquals(listOf("home"), FilingRecents.recent(json, keep = 1))
        assertEquals(emptyList<String>(), FilingRecents.recent(null))
    }

    @Test fun `filing keys round-trip`() {
        assertEquals("drawer:abc", FilingKeys.drawer("abc"))
        assertEquals("abc", FilingKeys.drawerUidOf("drawer:abc"))
        assertNull(FilingKeys.drawerUidOf("home"))
    }
}
