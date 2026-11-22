package com.eumeter.eumessages.desktop

import com.eumeter.common.TarIn
import com.eumeter.desk.DeskBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

/** eumessages' part of eusafe's sealed backups: a consistent snapshot out, staged and put back at the next start. */
class BackupTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun backupHoldsTheDatabaseSnapshotAndRestoresAtTheNextStart() {
        val home = File(tmp.root, "eumessages")
        val store = Store(home)
        Bus(store).take(Note("Signal", "Ada", "see you at 7", ":1.5", 1, exe = "/opt/Signal/signal-desktop"))
        File(store.mediaDir, "p.png").writeBytes(ByteArray(10) { 1 })
        val out = ByteArrayOutputStream(); store.writeBackup(out)
        val tar = TarIn(out.toByteArray().inputStream()); val names = ArrayList<String>()
        while (true) { val e = tar.next() ?: break; names += e.path }
        assertTrue(names.toString(), "data/messages.db" in names && "data/media/p.png" in names)
        assertTrue(names.none { it.startsWith("data/messages.db-") || it == "data/lock" })

        // restore: staged now, used when it next starts
        DeskBackup.stage(home, out.toByteArray().inputStream(), "eumessages")
        assertTrue(File(home.path + ".restore/ready/data/messages.db").isFile)
        DeskBackup.applyPending(home)
        assertEquals(1, Store(home).conversations(null, "", false, false).size)
    }
}
