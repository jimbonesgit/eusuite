package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.StyleEdit
import com.eumeter.eureferences.ZoteroFetch
import com.eumeter.eureferences.shared.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

/**
 * THE EIGHTH WALK OF 2026-12-27, KEPT, as far as it is the window's own (the rules themselves: the core's FirstMeetingTest,
 * HandWordsTest and WalkEightCoreTest).
 */
class EighthWalkTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private inner class Desk(override val deviceName: String = "Desk") : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(null)
        override fun copy(plain: String, html: String?) {}
        override fun open(address: String) {}
        override fun worker(name: String) = now
        override val zoteroHome get() = null
    }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }

    /** 8: a new style was kept, the program ended before the half-made form was forgotten, the form came back and Save was pressed again: a second style stood beside the first. */
    @Test fun `a style kept, and kept again as its form came back, is one style`() {
        val st = Store(File(tmp.root, "data"), Desk(), now, now, never); val id = StyleEdit.slug("Harbour style")
        fun form(and: String?) = StyleEdit(st.styles.hand("apa").style.root).also { if (and != null) it.andInText = and }
        st.keepStyle(null, "Harbour style", form("text")) {}; assertNotNull(st.styles.text(id)); assertNull(st.styles.text("$id-2"))
        st.keepStyle(null, "Harbour style", form("text")) {}; assertNull("the same form kept again is the same style", st.styles.text("$id-2")); assertEquals(id, st.style.id)
        // another form under the same title is another style, as before
        st.keepStyle(null, "Harbour style", form(null)) {}; assertNotNull(st.styles.text("$id-2"))
    }
}
