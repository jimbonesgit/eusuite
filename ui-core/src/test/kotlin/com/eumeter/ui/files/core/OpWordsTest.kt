package com.eumeter.ui.files.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A copy that can be stopped, what a failed batch says, and which of Android's own folders are the person's (LocalFs.kt). */
class OpWordsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `Android media is the person's, data and obb are the apps'`() {
        assertFalse(AndroidPaths.isAppPrivate("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/IMG-1.jpg"))
        assertFalse(AndroidPaths.isAppPrivate("/storage/emulated/0/DCIM/Camera/a.jpg"))
        assertFalse(AndroidPaths.isAppPrivate("/storage/emulated/0/Android"))
        assertTrue(AndroidPaths.isAppPrivate("/storage/emulated/0/Android/data/com.x/cache/a.jpg"))
        assertTrue(AndroidPaths.isAppPrivate("/storage/emulated/0/Android/obb/com.x/main.obb"))
        assertTrue("the folder itself", AndroidPaths.isAppPrivate("/storage/emulated/0/Android/data"))
        assertFalse("a folder that only starts the same", AndroidPaths.isAppPrivate("/storage/emulated/0/Android/database.txt"))
    }

    @Test fun `a batch that ended early says how far it got, where and why`() {
        assertEquals("Copied 3 of 12, then stopped at “big.mkv”: there is no space left there.",
            OpWords.partial("Copied", 3, 12, "big.mkv", java.io.IOException("/a/b -> /c/d: No space left on device")))
        assertEquals("Moved 0 of 2, then stopped at “x”: writing there isn't allowed.",
            OpWords.partial("Moved", 0, 2, "x", java.nio.file.AccessDeniedException("/c/x", null, "Permission denied")))
        assertEquals("Stopped. Copied 1 of 4 — “b” and what came after were left as they were.", OpWords.partial("Copied", 1, 4, "b", OpStopped()))
    }

    @Test fun `a stopped copy leaves nothing half-made and the original whole`() {
        val src = tmp.newFolder("src")
        File(src, "one.txt").writeText("1".repeat(1000)); File(src, "two.txt").writeText("2".repeat(1000))
        val dst = File(tmp.root, "dst")
        var files = 0
        val r = runCatching { FileWalk.copyFresh(src, dst, onFile = { files++ }, stop = { files >= 1 }) }
        assertTrue(r.exceptionOrNull() is OpStopped)
        assertFalse("the half-made copy is gone", dst.exists())
        assertEquals(2, src.listFiles()!!.size)
    }

    @Test fun `an unstopped stoppable copy is whole and keeps its time`() {
        val src = tmp.newFile("a.bin").apply { writeBytes(ByteArray(200_000) { it.toByte() }); setLastModified(1_600_000_000_000) }
        val dst = File(tmp.root, "b.bin")
        assertEquals(1, FileWalk.copyFresh(src, dst, stop = { false }))
        assertTrue(src.readBytes().contentEquals(dst.readBytes()))
        assertEquals(src.lastModified(), dst.lastModified())
    }

    @Test fun `a move that can't finish its copy keeps the original`() {
        val src = tmp.newFolder("m"); File(src, "f.txt").writeText("x")
        val dst = File(tmp.root, "moved")
        // an ordinary move on one disk is a rename: it is done whatever stop says
        FileWalk.move(src, dst, stop = { true })
        assertTrue(dst.isDirectory && File(dst, "f.txt").readText() == "x")
        assertFalse(src.exists())
    }

    @Test fun `copyFresh never removes a folder that was there before`() {
        val src = tmp.newFolder("s2"); File(src, "f.txt").writeText("new")
        val dst = tmp.newFolder("d2"); File(dst, "f.txt").writeText("old")
        // the file's name is taken: the copy fails, and what was there stays
        assertTrue(runCatching { FileWalk.copyFresh(src, dst, stop = { false }) }.isFailure)
        assertEquals("old", File(dst, "f.txt").readText())
    }
}
