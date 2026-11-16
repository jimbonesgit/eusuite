package com.eumeter.desktop

import com.eumeter.app.domain.sync.BrowserUseFormat
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.BrowserUseFiles
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.PhoneUseFiles
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** eumeter's half of the eubrowser hand-off (Jim, 2026-11-13): opt-in, outbox → sealed days, read as entries. */
class BrowserUseFilesTest {
    private lateinit var home: File
    private fun store() = DesktopStore(Files.createTempDirectory("rec").toFile(), "desk").also { it.load() }
    private fun seam(name: String) = File(File(home, "eumeter"), name)
    private fun day(date: String, vararg lines: String) = File(seam("outbox").apply { mkdirs() }, "$date.csv")
        .writeText(BrowserUseFormat.HEADER + "\n" + lines.joinToString("\n") + "\n")

    @Before fun setUp() {
        home = Files.createTempDirectory("eub").toFile()
        File(home, "eumeter_outbox.py").writeText("")          // "an eubrowser is installed"
        BrowserUseFiles.homeForTests = home
    }
    @After fun tearDown() { BrowserUseFiles.homeForTests = null }

    @Test fun `nothing is asked for until the person opts in, and off leaves no trace`() {
        assertFalse(BrowserUseFiles.choice().any)
        assertFalse(seam("request.json").exists())
        BrowserUseFiles.setChoice(BrowserUseFiles.Choice(visit = "site", session = true))
        val req = JSONObject(seam("request.json").readText())
        assertEquals("site", req.getJSONObject("kinds").getString("visit"))
        assertTrue(req.getJSONObject("kinds").getBoolean("session"))
        assertFalse(req.getJSONObject("kinds").has("download"))
        val since = req.getLong("since")
        assertTrue(since > 0)
        // going deeper later keeps the moment of first opting in: the past is not handed over
        BrowserUseFiles.setChoice(BrowserUseFiles.Choice(visit = "page"))
        assertEquals(since, JSONObject(seam("request.json").readText()).getLong("since"))
        assertEquals(BrowserUseFiles.Choice(visit = "page"), BrowserUseFiles.choice())
        BrowserUseFiles.setChoice(BrowserUseFiles.Choice())
        assertFalse(seam("request.json").exists())
    }

    @Test fun `each kind becomes one archived metric, once`() {
        val s = store()
        val c = BrowserUseFiles.Choice(visit = "site", blocked = true, session = true)
        BrowserUseFiles.ensureMetrics(s, c); BrowserUseFiles.ensureMetrics(s, c)
        val made = s.rows(T.METRICS).filter { BrowserUseFormat.keyOf(it.optString("config")) != null }
        assertEquals(3, made.size)
        assertTrue(made.all { it.optBoolean("isArchived") })
        assertEquals("DURATION", s.row(T.METRICS, BrowserUseFormat.metricUid("open"))!!.optString("inputType"))
        assertEquals("NUMERIC", s.row(T.METRICS, BrowserUseFormat.metricUid("visits"))!!.optString("inputType"))
    }

    @Test fun `finished days are sealed into the record once and today is read from the outbox`() {
        val s = store()
        val today = PhoneUseFiles.dateDaysAgo(0); val yesterday = PhoneUseFiles.dateDaysAgo(1)
        day(yesterday, "visit,example.com,1000,1000,60,Europe/Berlin,,,", "visit,other.org,2000,2000,60,Europe/Berlin,,https://other.org/a,A page")
        day(today, "visit,example.com,3000,3000,60,Europe/Berlin,,,", "session,,3000,63000,60,Europe/Berlin,,,")
        BrowserUseFiles.ensureMetrics(s, BrowserUseFiles.Choice(visit = "site", session = true))

        assertEquals(1, BrowserUseFiles.takeFinishedDays(s))
        val sealed = File(s.folder, "browser-use/desk/$yesterday.csv")
        assertTrue(sealed.isFile)
        assertFalse(File(s.folder, "browser-use/desk/$today.csv").exists())           // not over yet
        assertEquals(listOf(yesterday), JSONObject(seam("taken.json").readText()).getJSONArray("days").let { a -> (0 until a.length()).map { a.getString(it) } })
        // eubrowser now drops the taken day from its outbox; a sealed file is never rewritten
        seam("outbox").resolve("$yesterday.csv").writeText("changed")
        assertEquals(0, BrowserUseFiles.takeFinishedDays(s))
        assertTrue(sealed.readText().startsWith(BrowserUseFormat.HEADER))
        seam("outbox").resolve("$yesterday.csv").delete()

        val visits = BrowserUseFiles.entryRows(s.folder, s.row(T.METRICS, BrowserUseFormat.metricUid("visits"))!!)!!
        assertEquals(3, visits.size)                                                  // two sealed + today's from the outbox
        assertEquals("A page", visits.first { it.optLong("timestamp") == 2000L }.optString("note"))
        assertEquals("example.com", visits.first { it.optLong("timestamp") == 1000L }.optString("note"))
        assertTrue(visits.all { it.optBoolean("isBackfill") && it.optLong("valueInt") == 1L })
        val open = BrowserUseFiles.entryRows(s.folder, s.row(T.METRICS, BrowserUseFormat.metricUid("open"))!!)!!
        assertEquals(listOf(60L), open.map { it.optLong("valueInt") })
        // A WEBSITE TILE THAT COUNTS (2026-11-14): its entries are the visits to its own site, nobody else's
        val tile = JSONObject().put("uid", "t").put("id", 7).put("inputType", "WIDGET").put(
            "config", com.eumeter.ui.widget.WidgetSpec(com.eumeter.ui.widget.WidgetKind.WEB, url = "https://www.example.com/start", visits = com.eumeter.ui.widget.VISITS_WEEK).toConfig(),
        )
        assertEquals(listOf(1000L, 3000L), BrowserUseFiles.entryRows(s.folder, tile)!!.map { it.optLong("timestamp") }.sorted())
        // an ordinary metric is not a browser-use metric
        assertNull(BrowserUseFiles.entryRows(s.folder, JSONObject().put("config", "{}")))
    }
}
