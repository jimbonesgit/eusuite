package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException

class SoundStoreTest {

    @get:Rule val tmp = TemporaryFolder()

    private val bytes = "RIFF....WAVEfmt a little alarm".toByteArray()
    private val hash = SoundStore.sha256(bytes)

    private fun lib() = SoundStore.Library(tmp.newFolder("sounds"))

    // ── hashing ───────────────────────────────────────────────────────────

    @Test fun sha256IsTheKnownDigest() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", SoundStore.sha256(ByteArray(0)))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", SoundStore.sha256("abc".toByteArray()))
    }

    @Test fun aSoundIsKeptUnderItsHash() {
        val l = lib()
        val ref = l.put(ByteArrayInputStream(bytes), "Morning bell", "wav")
        assertEquals(hash, ref.hash)
        assertEquals("wav", ref.ext)
        assertTrue(l.has(ref))
        assertEquals(bytes.toList(), l.file(ref).readBytes().toList())
        assertEquals("Morning bell", l.name(ref))
    }

    // ── dedupe ────────────────────────────────────────────────────────────

    @Test fun theSameBytesAreOneFileWhateverTheirName() {
        val l = lib()
        val a = l.put(ByteArrayInputStream(bytes), "First", "wav")
        val b = l.put(ByteArrayInputStream(bytes), "Second", "mp3")
        assertEquals(a, b)
        assertEquals(1, l.list().size)
        assertEquals("First", l.name(a))   // the first name stays
        assertEquals(0, l.dir.listFiles()!!.count { it.name.endsWith(".part") })
    }

    @Test fun differentBytesAreDifferentSounds() {
        val l = lib()
        l.put(ByteArrayInputStream(bytes), "a", "wav")
        l.put(ByteArrayInputStream("another".toByteArray()), "b", "ogg")
        assertEquals(2, l.list().size)
    }

    @Test fun anEmptyStreamIsRefusedAndLeavesNothing() {
        val l = lib()
        try { l.put(ByteArrayInputStream(ByteArray(0)), "x", "wav"); fail() } catch (_: IOException) {}
        assertTrue(l.list().isEmpty())
        assertEquals(0, l.dir.listFiles()!!.size)
    }

    // ── a copy over the seam must be what it says ─────────────────────────

    @Test fun aSeamCopyIsCheckedAgainstItsName() {
        val l = lib()
        val ref = SoundStore.Ref(hash, "wav")
        assertEquals(ref, l.putExpecting(ByteArrayInputStream(bytes), ref, "Bell"))
        assertTrue(l.has(ref))
    }

    @Test fun aSeamCopyThatIsntWhatItSaysIsDropped() {
        val l = lib()
        val ref = SoundStore.Ref(hash, "wav")
        try { l.putExpecting(ByteArrayInputStream("tampered".toByteArray()), ref, "Bell"); fail() } catch (_: IOException) {}
        assertFalse(l.has(ref))
        assertEquals(0, l.dir.listFiles()!!.size)
    }

    // ── the reference format ──────────────────────────────────────────────

    @Test fun theReferenceRoundTrips() {
        val ref = SoundStore.Ref(hash, "mp3")
        assertEquals("eusound:$hash.mp3", ref.toString())
        assertTrue(SoundStore.isRef(ref.toString()))
        assertEquals(ref, SoundStore.parse(ref.toString()))
        assertEquals(ref, SoundStore.ofFileName("$hash.mp3"))
    }

    @Test fun onlyAPlainReferenceParses() {
        assertNull(SoundStore.parse("content://media/external/audio/1"))
        assertNull(SoundStore.parse(""))
        assertNull(SoundStore.parse("system"))
        assertNull(SoundStore.parse("eusound:abc.mp3"))                 // not a sha-256
        assertNull(SoundStore.parse("eusound:${hash.uppercase()}.mp3"))  // lowercase only
        assertNull(SoundStore.parse("eusound:$hash"))                    // no extension
        assertNull(SoundStore.parse("eusound:$hash.tar.gz"))             // one dot
        assertNull(SoundStore.ofFileName("../$hash.mp3"))
        assertNull(SoundStore.ofFileName("$hash.mp3/../../x"))
        assertNull(SoundStore.ofFileName("$hash.MP3"))
    }

    @Test fun extensionsComeFromTheNameThenTheType() {
        assertEquals("mp3", SoundStore.extOf("Song.MP3"))
        assertEquals("ogg", SoundStore.extOf("noext", "audio/ogg"))
        assertEquals("m4a", SoundStore.extOf(null, "audio/mp4"))
        assertEquals("audio", SoundStore.extOf("weird.name!", "application/octet-stream"))
        assertEquals("Song", SoundStore.nameOf("Song.mp3"))
        assertEquals("Custom sound", SoundStore.nameOf(null))
    }

    // ── the lazy migration's notes ────────────────────────────────────────

    @Test fun anOldPickerUriRemembersItsCopy() {
        val l = lib()
        val ref = l.put(ByteArrayInputStream(bytes), "Bell", "wav")
        val old = "content://com.android.providers.media.documents/document/audio%3A42"
        assertNull(l.alias(old))
        l.setAlias(old, ref)
        assertEquals(ref, l.alias(old))
        assertEquals(1, l.list().size)   // the notes file isn't a sound
        assertNotNull(SoundStore.Library(l.dir).alias(old))
    }
}
