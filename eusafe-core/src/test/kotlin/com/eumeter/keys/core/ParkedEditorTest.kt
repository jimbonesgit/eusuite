package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.SecureRandom

/** An unsaved editor put away when the vault locks: sealed with the vault's key, never readable as an entry. */
class ParkedEditorTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun session(entropy: ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }) =
        VaultSession(VaultKeys.of(entropy), "dev1", FileFolder(tmp.newFolder()), null)

    private val draft = EntryDraft("login", "Bank ", "me@example.org", "hunter2-PLAIN", listOf("https://bank.example", ""), "my notes", "",
        listOf(EntryVersion.Field("PIN", "4815", true)))

    @Test fun sealedAndOpenedAgainExactlyAsTyped() {
        val s = session()
        val line = s.sealDraft(ParkedEditor("uid-1", draft, 42))
        assertTrue(line.startsWith("${Seal.DRAFT} ${s.keyId} "))
        for (secret in listOf("hunter2-PLAIN", "me@example.org", "4815", "my notes", "Bank")) assertFalse(secret, line.contains(secret))
        val back = s.openDraft(line)!!
        assertEquals("uid-1", back.uid)
        assertEquals(draft, back.draft)           // not normalised: the trailing space and the empty line stay
        assertEquals(42L, back.at)
        assertNull(s.openDraft(s.sealDraft(ParkedEditor(null, draft, 1)))!!.uid)
    }

    @Test fun neverOpensUnderAnotherKeyNorAsAVaultLine() {
        val e = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val s = session(e)
        val line = s.sealDraft(ParkedEditor(null, draft, 1))
        assertNull(session().openDraft(line))                           // another vault
        assertEquals(Seal.Opened.Damaged, Seal.open(VaultKeys.of(e), line))   // the vault reader never takes it for an entry (and says a line is wrong, where it used to pass over it)
        // The same bytes relabelled as a vault line fail their check: the tag is in the associated data.
        assertEquals(Seal.Opened.Damaged, Seal.open(VaultKeys.of(e), line.replaceFirst(Seal.DRAFT, Seal.VERSION)))
        // …and a vault line is never taken for a draft.
        val vaultLine = Seal.seal(VaultKeys.of(e), "{}".toByteArray(), SecureRandom())
        assertNull(s.openDraft(vaultLine))
        assertNull(s.openDraft(line.dropLast(4)))                        // damaged
    }

    @Test fun nothingIsSealedOnceTheKeysAreWiped() {
        val s = session()
        s.lock()
        try { s.sealDraft(ParkedEditor(null, draft, 1)); fail("sealed with wiped keys") } catch (_: IllegalStateException) {}
    }
}
