package com.eumeter.desk

import com.eumeter.common.EuApps
import com.eumeter.common.TarIn
import com.eumeter.common.TarOut
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class DeskBackupTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun backupAndRestoreGoThroughAWorkFileNeverTheSocketLine() {
        val work = tmp.newFolder("work")
        val home = tmp.newFolder("home"); File(home, "data.txt").writeText("x".repeat(200_000))   // far over a socket line
        val sockFile = tmp.root.resolve("app.sock")
        val s = FamilySocket("eutest", listOf(DeskBackup.BACKUP, DeskBackup.RESTORE), sockFile) { op, req ->
            when (op) {
                DeskBackup.BACKUP -> DeskBackup.answerBackup(req, work) { out -> TarOut(out).apply { com.eumeter.common.EuTar.writeTree(home, this, "data/"); finish() } }
                DeskBackup.RESTORE -> DeskBackup.answerRestore(req, work) { DeskBackup.stage(home, it, "eutest") }
                else -> null
            }
        }
        assertTrue(s.start())
        try {
            val ask = { r: JSONObject, t: Long -> FamilySocket.ask(sockFile, r, t) }
            val got = DeskBackup.fetch(EuApps.EUMETER, 10_000, work, ask)
            val bytes = got.stream!!.use { it.readBytes() }
            val e = TarIn(bytes.inputStream()).next()!!
            assertEquals("data/data.txt", e.path); assertEquals(200_000, e.data.readBytes().size)
            assertEquals("the work file is gone once read", 0, work.listFiles()!!.size)

            // a folder outside eulock's work folder is refused
            assertEquals("not-allowed", FamilySocket.ask(sockFile, JSONObject().put("op", "backup").put("dir", tmp.root.path))!!.getString("error"))

            // restore: staged beside the data, applied at the next start
            val said = DeskBackup.restore(EuApps.EUMETER, { out -> out.write(bytes) }, 10_000, work, ask)
            assertTrue(said.contains("next time"))
            File(home, "data.txt").writeText("newer")
            DeskBackup.applyPending(home)
            assertEquals(200_000, File(home, "data.txt").length())
            assertNull(DeskBackup.applyPending(home))
        } finally { s.stop() }
        // not running: said plainly
        val absent = DeskBackup.fetch(EuApps.EUMETER, 500, work) { _, _ -> null }
        assertNull(absent.stream); assertEquals("eumeter wasn't running", absent.why)
        try { DeskBackup.restore(EuApps.EUMETER, { it.write(1) }, 500, work) { _, _ -> null }; fail() } catch (_: IOException) {}
        assertFalse(work.listFiles()!!.any())
    }
}
