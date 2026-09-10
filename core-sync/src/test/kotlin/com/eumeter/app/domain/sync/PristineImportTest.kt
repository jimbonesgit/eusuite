package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An imported note nobody has edited is its own projection.
 *
 * The file the user handed us is already the right bytes; re-rendering it
 * from the database produces a near-copy with frontmatter they never wrote,
 * and for a vault of thousands of notes that is thousands of files written,
 * hashed and carried to say nothing new. The signature recorded at import
 * is what lets a backup recognise "still exactly as given" and do nothing.
 */
class PristineImportTest {

    private val doc = "# Plan\n\n- one\n- two\n"

    @Test fun `a note still holding its imported text is pristine`() {
        val sig = VaultNotes.importSignature(doc)
        assertTrue(VaultNotes.isPristine(sig, doc))
    }

    @Test fun `an edit ends it`() {
        val sig = VaultNotes.importSignature(doc)
        assertFalse(VaultNotes.isPristine(sig, doc + "- three\n"))
        assertFalse(VaultNotes.isPristine(sig, "# Plan\n\n- one\n"))
        assertFalse("even one character", VaultNotes.isPristine(sig, "# plan\n\n- one\n- two\n"))
    }

    @Test fun `a note that was never imported is never pristine`() {
        // No signature = authored in eumeter. It has no original file to
        // protect, so it must always be projected.
        assertFalse(VaultNotes.isPristine(null, doc))
        assertFalse(VaultNotes.isPristine("", doc))
    }

    @Test fun `line endings and a trailing newline are not edits`() {
        // The same document, having crossed platforms or lost its last
        // newline in transit, is still the same document.
        val sig = VaultNotes.importSignature(doc)
        assertTrue("CRLF", VaultNotes.isPristine(sig, doc.replace("\n", "\r\n")))
        assertTrue("no trailing newline", VaultNotes.isPristine(sig, doc.trimEnd('\n')))
        assertTrue("extra trailing newlines", VaultNotes.isPristine(sig, doc + "\n\n"))
    }

    @Test fun `interior whitespace IS an edit`() {
        // Only the ends are forgiven — a blank line inserted in the middle
        // is a real change to the document.
        val sig = VaultNotes.importSignature(doc)
        assertFalse(VaultNotes.isPristine(sig, "# Plan\n\n\n- one\n- two\n"))
    }

    @Test fun `the signature is stable and distinguishes documents`() {
        assertEquals(VaultNotes.importSignature(doc), VaultNotes.importSignature(doc))
        assertTrue(VaultNotes.importSignature(doc) != VaultNotes.importSignature(doc + "x"))
        // Length rides along, so same-hash different-length texts cannot collide.
        assertTrue(VaultNotes.importSignature("a").endsWith(":1"))
        assertTrue(VaultNotes.importSignature("").endsWith(":0"))
    }

    @Test fun `an emptied note is not mistaken for its original`() {
        val sig = VaultNotes.importSignature(doc)
        assertFalse(VaultNotes.isPristine(sig, ""))
    }
}
