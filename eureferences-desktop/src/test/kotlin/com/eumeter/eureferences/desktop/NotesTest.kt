package com.eumeter.eureferences.desktop

import androidx.compose.ui.graphics.toComposeImageBitmap
import com.eumeter.eureferences.ZoteroFetch
import com.eumeter.eureferences.shared.Place
import com.eumeter.eureferences.shared.Side
import com.eumeter.eureferences.shared.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

/** Notes that stand alone, on the screens of the computer and of a phone's width: made-up notes in a temp folder, nothing fetched. */
class NotesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private var copied = ""
    private val side = object : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(null)
        override fun copy(plain: String, html: String?) { copied = plain }
        override fun open(address: String) {}
        override fun picture(bytes: ByteArray) = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
        override fun worker(name: String) = now
    }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private val bib = "@article{okafor2019, author = {Okafor, Jane A.}, title = {Tidal memory in estuarine sediments}, journal = {Journal of Coastal Studies}, year = {2019}}"

    @Test fun `a note of no work has its own place, is found by a word, copied, put with a work and let stand alone again`() {
        val dir = File(tmp.root, "data"); val st = Store(dir, side, now, now, never)
        st.fromText(bib); st.brought = null
        st.looseNote(null, "Ask the harbour office about the cores"); st.looseNote(null, "Read Okafor again before the meeting")
        Screen(st, 1280, 800).use {
            pump(); assertTrue(has("Notes on their own")); press("Notes on their own"); pump()
            assertEquals(Place.Notes, s.place); assertTrue(has("2 notes")); assertTrue(has("Ask the harbour office about the cores")); assertTrue(has("Read Okafor again before the meeting")); assertTrue(has("Add a note"))
            shot("60-notes")
            assertEquals(listOf("Read Okafor again before the meeting"), s.notes("okafor meet").map { it.note.text })
            press("Copy", 0); assertEquals("the newest stands first", "Read Okafor again before the meeting", copied)
            // put with a work: it is that work's note from now on, and no longer here
            press("Put with a work…", 0); pump(); assertTrue(has("A note of which work?")); press("Tidal memory in estuarine sediments", words().count { it.first == "Tidal memory in estuarine sediments" } - 1); pump()
            assertEquals(listOf("Ask the harbour office about the cores"), s.arrangement.loose.map { it.note.text }); assertEquals(listOf("Read Okafor again before the meeting"), s.rows[0].about.notes.map { it.text })
            assertTrue(has("1 note")); assertFalse(has("Read Okafor again before the meeting"))
            // and back
            val n = s.rows[0].about.notes.single(); s.freeNote(s.rows[0].id, n.id); pump()
            assertEquals(2, s.arrangement.loose.size); assertTrue(s.rows[0].about.notes.isEmpty()); assertTrue(has("2 notes"))
            // kept empty, a note is deleted
            s.looseNote(s.arrangement.loose[0].note.id, " "); pump(); assertEquals(1, s.arrangement.loose.size)
        }
        // they are there next time
        assertEquals(1, Store(dir, side, now, now, never).arrangement.loose.size)
    }

    @Test fun `on a phone's width the notes are a place of the list like any other`() {
        val st = Store(File(tmp.root, "phone"), object : Side by side { override val phone = true }, now, now, never)
        st.fromText(bib); st.brought = null; st.looseNote(null, "Ask the harbour office about the cores")
        Screen(st, 400, 820).use {
            pump(); assertTrue("${words().map { it.first }}", has("Notes on their own")); press("Notes on their own"); pump()
            assertTrue(has("Ask the harbour office about the cores")); assertTrue(has("Add a note")); shot("61-notes-phone")
        }
    }
}
