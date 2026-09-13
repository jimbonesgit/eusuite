package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * THE AGREEMENT MUST RECORD WHAT THE SERVER HAS, NOT WHAT WE SENT.
 *
 * The stuck-journal bug (2026-09-11): Drive's uploadUpdate returned a hash
 * of the bytes the client handed it, computed locally and never checked
 * against the server. A PATCH that Drive committed but whose response was
 * lost — a tunnel, a wifi handoff, Doze killing the socket — was retried,
 * and by then eumeter had appended another row, so the retry carried
 * DIFFERENT bytes. eusync wrote down one hash, Drive held the other, and
 * `existing.sig != known.remoteSig` was true from then on FOREVER: every
 * quick push declined and the journal only came unstuck if a full walk
 * happened to run.
 *
 * The window is the upload's duration, so it selected for the LARGEST
 * journal — the oldest metric on the oldest device, exactly the data you
 * would least expect to be fragile (Jim).
 *
 * These pin the fix: the sig in the agreement always comes from the
 * endpoint's own report of what it stored.
 */
class UploadChecksumTest {

    private lateinit var dir: File
    @org.junit.Before fun setUp() {
        dir = Files.createTempDirectory("upload-sig").toFile()
    }
    @org.junit.After fun tearDown() { dir.deleteRecursively() }

    /**
     * A server that quietly ends up holding bytes OTHER than the ones this
     * call handed it — the lost-response retry, reproduced deterministically.
     */
    private class DivergingEndpoint(
        val inner: PersistedFastPathTest.MemEndpointForPersist =
            PersistedFastPathTest.MemEndpointForPersist(),
    ) : Endpoint {
        /** Appended by the "retry" before the server commits. */
        var extraOnWrite: ByteArray? = null
        override val rootRef get() = inner.rootRef
        override fun list(dirRef: String) = inner.list(dirRef)
        override fun download(ref: String) = inner.download(ref)
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray) =
            inner.uploadNew(dirRef, name, bytes + (extraOnWrite ?: ByteArray(0)))
        override fun uploadUpdate(ref: String, bytes: ByteArray) =
            inner.uploadUpdate(ref, bytes + (extraOnWrite ?: ByteArray(0)))
        override fun createDir(parentRef: String, name: String) = inner.createDir(parentRef, name)
        override fun delete(ref: String) = inner.delete(ref)
    }

    /**
     * THE REGRESSION. The server stores something other than what we sent;
     * the recorded agreement must still match the server, so the NEXT quick
     * push does not decline.
     */
    @Test fun `an agreement matches the server even when it stored different bytes`() {
        File(dir, "journal").mkdirs()
        File(dir, "journal/me.jsonl").writeText("row one\n")

        val remote = DivergingEndpoint()
        remote.extraOnWrite = "row two\n".toByteArray()

        val state = mutableMapOf<String, FileState>()
        val pushed = MirrorSync(FileTree(dir), remote).syncOnePath(state, "journal/me.jsonl")
        assertNotNull("the push itself should succeed", pushed)

        // What the endpoint reports in a listing IS what a later run compares
        // against. The agreement must already equal it.
        val listed = remote.list("mem:journal").single { it.name == "me.jsonl" }
        assertEquals(
            "agreement disagrees with the server — this is the stuck journal",
            listed.sig,
            state["journal/me.jsonl"]!!.remoteSig,
        )
    }

    /**
     * And therefore the next push does not decline. This is the user-visible
     * half: a declining quick push is what stopped desktop changes reaching
     * the phone for days.
     */
    @Test fun `the next quick push is not refused after a diverging write`() {
        File(dir, "journal").mkdirs()
        val f = File(dir, "journal/me.jsonl")
        f.writeText("row one\n")

        val remote = DivergingEndpoint()
        remote.extraOnWrite = "row two\n".toByteArray()
        val state = mutableMapOf<String, FileState>()
        MirrorSync(FileTree(dir), remote).syncOnePath(state, "journal/me.jsonl")

        // A later, ordinary append — no divergence this time.
        remote.extraOnWrite = null
        f.appendText("row three\n")
        val again = MirrorSync(FileTree(dir), remote).syncOnePath(state, "journal/me.jsonl")
        assertNotNull(
            "declined — the journal is stuck and only a full walk can free it",
            again,
        )
    }

    /** An endpoint that reports no checksum records NO agreement, rather
     *  than one we made up — the safe direction: the next walk settles it. */
    @Test fun `no reported checksum means no invented one`() {
        File(dir, "journal").mkdirs()
        File(dir, "journal/me.jsonl").writeText("row one\n")

        val silent = object : Endpoint {
            val inner = PersistedFastPathTest.MemEndpointForPersist()
            override val rootRef get() = inner.rootRef
            override fun list(dirRef: String) = inner.list(dirRef)
            override fun download(ref: String) = inner.download(ref)
            override fun uploadNew(dirRef: String, name: String, bytes: ByteArray) =
                inner.uploadNew(dirRef, name, bytes).first to null
            override fun uploadUpdate(ref: String, bytes: ByteArray): String? {
                inner.uploadUpdate(ref, bytes); return null
            }
            override fun createDir(parentRef: String, name: String) =
                inner.createDir(parentRef, name)
            override fun delete(ref: String) = inner.delete(ref)
        }
        val state = mutableMapOf<String, FileState>()
        MirrorSync(FileTree(dir), silent).syncOnePath(state, "journal/me.jsonl")
        assertEquals("", state["journal/me.jsonl"]!!.remoteSig)
    }
}
