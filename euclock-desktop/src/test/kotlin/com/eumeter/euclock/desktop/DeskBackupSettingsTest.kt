package com.eumeter.euclock.desktop

import com.eumeter.common.TarIn
import com.eumeter.desk.DeskBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

/** euclock desktop's backup for eulock carries its settings (~/.config/euclock) beside its data, and a restore puts both back. */
class DeskBackupSettingsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun settingsTravelWithTheData() {
        val data = tmp.newFolder("data").also { File(it, "book.json").writeText("{\"runs\":[]}") }
        val settings = tmp.newFolder("config-euclock").also { File(it, "euclock.properties").writeText("tab=2\n") }
        val out = ByteArrayOutputStream()
        writeBackup(out, data, settings)
        val tar = TarIn(out.toByteArray().inputStream())
        val paths = generateSequence { tar.next()?.path }.toList()
        assertEquals(listOf("data/book.json", "settings/euclock.properties"), paths)

        // changed since, then restored: both back at the next start, what was there set aside
        File(data, "book.json").writeText("{}"); File(settings, "euclock.properties").writeText("tab=0\n")
        assertTrue(DeskBackup.stage(data, out.toByteArray().inputStream(), "euclock", settings).startsWith("2 files"))
        DeskBackup.applyPending(data, settings)
        assertEquals("{\"runs\":[]}", File(data, "book.json").readText())
        assertEquals("tab=2\n", File(settings, "euclock.properties").readText())

        // a backup made before settings travelled still restores its data
        val old = ByteArrayOutputStream()
        writeBackup(old, data, File(tmp.root, "none"))
        File(data, "book.json").writeText("{}")
        DeskBackup.stage(data, old.toByteArray().inputStream(), "euclock", settings)
        DeskBackup.applyPending(data, settings)
        assertEquals("{\"runs\":[]}", File(data, "book.json").readText())
        assertEquals("tab=2\n", File(settings, "euclock.properties").readText())
    }
}
