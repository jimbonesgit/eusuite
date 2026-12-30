package com.eumeter.eureferences.desktop

import androidx.compose.ui.graphics.toComposeImageBitmap
import com.eumeter.eureferences.ZoteroFetch
import com.eumeter.eureferences.shared.NoteAsk
import com.eumeter.eureferences.shared.Side
import com.eumeter.eureferences.shared.Store
import com.eumeter.look.LowBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

/**
 * eureferences' small editor (`Small`, every ask of the app) is the family's box for a field, `EuFieldBox` (FAMILY_UI §7):
 * on a phone on its side with its keyboard up 122 dp are left, and the note names its work, shows what is typed and has
 * Keep in sight (eu-look LowBox draws it with no window). With the material box put back it is higher than what is left
 * and this fails. A made-up work in a temp folder, nothing fetched.
 */
class LowBoxTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private val side = object : Side {
        override val phone = true
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(null)
        override fun copy(plain: String, html: String?) {}
        override fun open(address: String) {}
        override fun picture(bytes: ByteArray) = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
        override fun worker(name: String) = now
    }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private val bib = "@article{okafor2019, author = {Okafor, Jane A.}, title = {Tidal memory in estuarine sediments}, journal = {Journal of Coastal Studies}, year = {2019}}"

    /** The field has the keys as the ask opens, with nothing pressed: where there is room too, as with the material box. */
    @Test fun `with room a note is written at once`() {
        val st = Store(File(tmp.root, "data"), side, now, now, never); st.fromText(bib); st.brought = null
        val w = Store.Noting(st.rows[0].id, com.eumeter.eureferences.Note("", "")); st.noting = w
        LowBox(low = false, h = 900) { NoteAsk(st, w) { st.noting = null } }.use { b -> b.type("a made up note"); assertTrue(b.has("a made up note") && b.has("A note")) }
    }

    @Test fun `a note names its work and is kept in what the keyboard leaves`() {
        val st = Store(File(tmp.root, "data"), side, now, now, never); st.fromText(bib); st.brought = null
        val id = st.rows[0].id; val w = Store.Noting(id, com.eumeter.eureferences.Note("", "")); st.noting = w
        LowBox { NoteAsk(st, w) { st.noting = null } }.use { b ->
            assertFalse("the box has no name over it where it is low", b.has("A note"))
            b.type("a made up note"); b.shot("low-eureferences-note")
            assertTrue(b.words().joinToString { it.first }, b.has("On “Tidal memory in estuarine sediments”"))
            b.fits("On “Tidal memory in estuarine sediments”", "a made up note", "Keep", "Cancel"); b.press("Keep"); b.pump()
            assertEquals("a made up note", st.row(id)!!.about.notes.single().text)
        }
    }
}
