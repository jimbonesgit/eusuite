package com.eumeter.desktop

import com.eumeter.app.domain.sync.HabitsExport
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.ImportOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The phone's two imports, on the desktop (Jim, 2026-10-02). */
class ImportOpsTest {

    private fun store() = DesktopStore(Files.createTempDirectory("imp").toFile(), "w").also { it.load() }

    private fun export(dir: File): File = File(dir, "loop.zip").also { f ->
        ZipOutputStream(f.outputStream()).use { z ->
            fun put(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
            put("Habits.csv", "Position,Name,Type,Question,Description,FrequencyNumerator,FrequencyDenominator,Color,Unit,Target Type,Target Value,Archived?\n" +
                "001,Meditate,YES_NO,,,1,1,#000000,,AT_LEAST,0,false\n002,Run,NUMERICAL,,,1,1,#000000,km,AT_LEAST,5,false\n")
            put("Checkmarks.csv", "Date,Meditate,Run,\n2024-03-03,2,0,\n2024-03-02,1,5000,\n2024-03-01,2,2500,\n")
        }
    }

    @Test
    fun `habits land as archived metrics with the phone's identities, once`() {
        val s = store()
        val zip = export(Files.createTempDirectory("zip").toFile())
        val plan = ImportOps.habitsPlan(s, zip)!!
        assertEquals(2, plan.habits.size)
        val done = ImportOps.importHabits(s, plan)
        assertTrue(done.finished)
        val meditate = s.row(T.METRICS, HabitsExport.metricUid(plan.habits.first { it.habit.name == "Meditate" }.habit))!!
        assertEquals("habits-import-Meditate", meditate.optString("name"))
        assertTrue(meditate.optBoolean("isArchived"))
        assertEquals("BOOLEAN", meditate.optString("inputType"))
        assertEquals(2, s.entriesOf(meditate.optString("uid")).size)            // the two days checked by hand
        val run = s.rows(T.METRICS).first { it.optString("name") == "habits-import-Run" }
        val amounts = s.entriesOf(run.optString("uid")).map { it.optDouble("valueNumeric") }.sorted()
        assertEquals(listOf(2.5, 5.0), amounts)
        // Nothing on home: archived and off-home agree.
        val links = s.ownLayoutOrRoom()?.optJSONArray("panelMetrics")
        assertTrue(links == null || links.length() == 0)
        // A second import adds nothing.
        val again = ImportOps.habitsPlan(s, zip)!!
        assertTrue(again.nothingNew)
        val before = s.rows(T.ENTRIES).size
        ImportOps.importHabits(s, again)
        assertEquals(before, s.rows(T.ENTRIES).size)
    }

    @Test
    fun `a voice note is copied in under its confirmed time, once`() {
        val s = store()
        val src = File(Files.createTempDirectory("voice").toFile(), "2024-03-09_142501.wav")
        // One second of silence, 8 kHz mono 16-bit.
        val fmt = javax.sound.sampled.AudioFormat(8000f, 16, 1, true, false)
        val pcm = ByteArray(16000)
        javax.sound.sampled.AudioSystem.write(
            javax.sound.sampled.AudioInputStream(pcm.inputStream(), fmt, 8000),
            javax.sound.sampled.AudioFileFormat.Type.WAVE, src,
        )
        val picked = ImportOps.inspect(listOf(src)).single()
        assertEquals(ImportOps.TimeSource.FILE_NAME, picked.source)
        assertEquals(1000L, picked.durationMs)
        val item = ImportOps.Item(src, picked.durationMs, picked.timestamp, "standup", "work")
        val r = ImportOps.importVoice(s, listOf(item))
        assertEquals(1, r.imported)
        val row = s.rows(T.AUDIO).single()
        assertEquals(picked.timestamp, row.optLong("timestamp"))
        assertEquals("audio/2024-03-09_142501.wav", row.optString("audioFile"))
        assertNotNull(File(s.folder, "audio/2024-03-09_142501.wav").takeIf { it.isFile })
        assertTrue(src.isFile)                                                 // the original stays
        assertEquals(1, ImportOps.importVoice(s, listOf(item)).alreadyHere)
        assertEquals(1, s.rows(T.AUDIO).size)
    }
}
