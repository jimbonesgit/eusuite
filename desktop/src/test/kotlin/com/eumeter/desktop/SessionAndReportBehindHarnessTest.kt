package com.eumeter.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.ui.data.DataBehind
import com.eumeter.ui.data.DataBehindPage
import com.eumeter.ui.data.PeriodReportPage
import com.eumeter.ui.data.ReportMetric
import com.eumeter.ui.data.SessionDuringLine
import com.eumeter.ui.data.SessionUse
import com.eumeter.ui.data.parsePeriodReport
import com.eumeter.ui.data.reportBehind
import com.eumeter.ui.model.PanelEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A session's "During it" line and a period report, drawn off screen and
 * driven with real pointer events: each figure is clicked and what opens is
 * checked against the rows it was counted from. Pictures under
 * build/icon-preview/during-*.png and report-*.png. Invented rows only:
 * nothing here reads a record.
 */
class SessionAndReportBehindHarnessTest {
    private val m = 60_000L
    private val W = 520
    private val H = 700
    private val fmt = SimpleDateFormat("MMM d, HH:mm:ss", Locale.US)

    private inner class Stage(content: @Composable (Stage) -> Unit) {
        var behind by mutableStateOf<DataBehind?>(null)
        val scene = ImageComposeScene(width = W, height = H, density = Density(1f)) {
            EumeterTheme {
                Surface(Modifier.fillMaxSize()) {
                    val b = behind
                    if (b != null) DataBehindPage(b, duration = false, alarm = false, onBack = { behind = null },
                        whenText = { fmt.format(Date(it.timestamp)) }, modifier = Modifier.padding(16.dp))
                    else content(this)
                }
            }
        }
        private var ms = 0L
        fun frames(n: Int = 4) = repeat(n) { ms += 16; scene.render(ms * 1_000_000L).close() }
        fun click(x: Float, y: Float) {
            val at = Offset(x, y)
            scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = ms, type = PointerType.Mouse); frames(1)
            scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = ms, type = PointerType.Mouse,
                buttons = PointerButtons(isPrimaryPressed = true), button = PointerButton.Primary); frames(2)
            scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = ms, type = PointerType.Mouse,
                buttons = PointerButtons(), button = PointerButton.Primary); frames(4)
        }
        fun save(name: String) {
            frames(6)
            val dir = File("build/icon-preview").apply { mkdirs() }
            File(dir, name).writeBytes(scene.render((ms + 16) * 1_000_000L).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        }
    }

    private fun stage(content: @Composable (Stage) -> Unit, act: Stage.() -> Unit) {
        val s = Stage(content)
        try { s.frames(12); s.act() } finally { s.scene.close() }
    }

    @Test fun `every figure of During it opens the rows it was counted from`() {
        val from = 1_800_000_000_000L
        val to = from + 60 * m
        val events = listOf(
            SessionUse.Event("screen", "", from - 10 * m, from + 12 * m), SessionUse.Event("screen", "", from + 30 * m, from + 41 * m),
            SessionUse.Event("app", "org.example.reader", from + 1 * m, from + 12 * m), SessionUse.Event("app", "org.example.maps", from + 30 * m, from + 34 * m),
            SessionUse.Event("unlock", "", from + 30 * m, from + 30 * m), SessionUse.Event("unlock", "", from + 2 * m, from + 2 * m),
        )
        val arrivals = listOf(SessionUse.Event("arrival", "org.example.chat", from + 5 * m, from + 5 * m),
            SessionUse.Event("arrival", "org.example.chat", from + 6 * m, from + 6 * m), SessionUse.Event("arrival", "org.example.post", from + 40 * m, from + 40 * m))
        val summary = SessionUse.summarise(events, from, to, arrivals)
        val label = { pkg: String -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() } }
        val tapped = mutableListOf<SessionUse.Figure>()
        // kept by the host, as the log and the session page keep it: back from the rows, More is as it was left
        val more = mutableStateOf(false)
        stage({ s ->
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                SessionDuringLine(summary, label, more) { f ->
                    tapped += f
                    s.behind = SessionUse.behind(f, summary.window!!, label) { fmt.format(Date(it)) }
                }
            }
        }) {
            save("during-line.png")
            // Along the line: each figure opens its own rows, in the order they stand; the words between open nothing.
            val seen = mutableListOf<SessionUse.FigureKind>()
            var x = 16f
            while (x < W - 90f) {
                click(x, 40f)
                behind?.let { b ->
                    val f = tapped.last()
                    if (seen.lastOrNull() != f.kind) {
                        seen += f.kind
                        when (f.kind) {
                            SessionUse.FigureKind.SCREEN -> { assertEquals(summary.screenMs.toDouble(), b.figure!!, 0.0); save("during-screen.png") }
                            SessionUse.FigureKind.UNLOCKS -> assertEquals(summary.unlocks, b.rows.size)
                            else -> { assertEquals(summary.messageCount, b.rows.size); save("during-messages.png") }
                        }
                    }
                    behind = null; frames()
                }
                x += 6f
            }
            assertEquals(listOf(SessionUse.FigureKind.SCREEN, SessionUse.FigureKind.UNLOCKS, SessionUse.FigureKind.MESSAGES), seen)
            // More: the apps and the messages by app, each a door of its own.
            click(W - 16f - 30f, 40f)
            save("during-more.png")
            val under = LinkedHashSet<SessionUse.Figure>()
            var y = 60f
            while (y < 200f) {
                click(30f, y)
                behind?.let { b ->
                    val f = tapped.last()
                    if (under.add(f)) when (f.kind) {
                        SessionUse.FigureKind.APP -> assertEquals(summary.apps.first { it.first == f.subject }.second.toDouble(), b.figure!!, 0.0)
                        else -> assertEquals(summary.messages!![f.subject], b.rows.size)
                    }
                    behind = null; frames()
                }
                y += 5f
            }
            assertEquals(
                summary.apps.map { SessionUse.Figure(SessionUse.FigureKind.APP, it.first) } +
                    listOf("org.example.chat", "org.example.post").map { SessionUse.Figure(SessionUse.FigureKind.MESSAGES_FROM, it) },
                under.toList(),
            )
        }
    }

    @Test fun `a report's totals open their entries, and a figure with nothing to show stays text`() {
        val start = 1_800_000_000_000L
        val text = listOf(
            "# Period Report", "Mon 1 Jan 2027 → Mon 1 Jan 2027", "",
            "## coffee (cups)", "- Mon 1 Jan  8:00 AM · 2.000", "- Mon 1 Jan  3:00 PM · 1.000", "**Total: 3.000 cups**", "",
            "## gone", "- Mon 1 Jan  9:00 AM · 4", "**Total: 4**", "",
            "## stretched", "- Mon 1 Jan  7:00 AM · yes", "**1 / 1 yes**", "",
            "---", "*Generated by Eumeter on Tue 2 Jan 2027 04:00*",
        ).joinToString("\n")
        val parsed = parsePeriodReport(text)
        val coffee = ReportMetric(1, "coffee", "cups", "NUMERIC", "04:00")
        val stretched = ReportMetric(3, "stretched", null, "BOOLEAN", "04:00")
        val rows = mapOf(
            0 to listOf(PanelEntry(id = 1, metricId = 1, timestamp = start + m, valueNumeric = 2.0), PanelEntry(id = 2, metricId = 1, timestamp = start + 2 * m, valueNumeric = 1.0)),
            2 to listOf(PanelEntry(id = 3, metricId = 3, timestamp = start + m, valueBool = true)),
        )
        val opened = mutableListOf<Int>()
        stage({ s ->
            PeriodReportPage("Period report · Mon 2027/01/01", text, onBack = {}, modifier = Modifier.padding(16.dp),
                canOpen = { it != 1 },                                   // "gone" names no metric any more
                onFigure = { i ->
                    opened += i
                    s.behind = reportBehind(parsed.sections[i], if (i == 0) coffee else stretched, rows.getValue(i), start..(start + 60 * m), "from A to B")
                })
        }) {
            save("report-page.png")
            var y = 60f
            while (y < 420f) {
                click(40f, y)
                behind?.let { b ->
                    if (opened.size == 1 && opened.last() == 0) { assertEquals(3.0, b.figure!!, 0.0); assertEquals(2, b.rows.size); save("report-total.png") }
                    behind = null; frames()
                }
                y += 4f
            }
            assertEquals(listOf(0, 2), opened.distinct())
            assertTrue(1 !in opened)
            assertNull(behind)
        }
    }
}
