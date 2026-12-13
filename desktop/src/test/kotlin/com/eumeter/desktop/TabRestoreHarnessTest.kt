package com.eumeter.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.Prefs
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.MainScaffold
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

/**
 * THE REAL SCAFFOLD, restarted onto a saved strip (Jim, 2026-09-24:
 * "after reinstall, the tab open to a reminder … yeets back to being
 * home"). A tab saved with a reminder manager open must come back on it —
 * and must still say so in the strip it saves after the restart, which is
 * what the NEXT restart reads.
 */
class TabRestoreHarnessTest {

    private fun savedDeepAfterRestart(tab: String, runMs: Long = 2_500, deepOf: (String) -> String): Pair<String, String> {
        val dir = Files.createTempDirectory("tabs").toFile()
        val s = DesktopStore(dir, writerId = "desk-1", deviceName = "desk").also { it.load() }
        s.adoptLayout(
            JSONObject().put("uid", "seed").put("writerId", "phone-1")
                .put("panels", JSONArray()).put("panelMetrics", JSONArray()),
        )
        val m = Ops.saveMetricForm(s, MetricForm(name = "Chores", inputType = PanelInputType.REMINDER))
        val deep = deepOf(m.optString("uid"))
        Prefs.setWorkspacesJson(
            JSONArray()
                .put(JSONObject().put("tab", "STANDING").put("active", false))
                .put(
                    JSONObject().put("tab", tab).put("active", true)
                        .put("deepTab", tab).put("deep", deep)
                        .put("titleTab", tab).put("title", "Chores"),
                )
                .toString(),
        )
        val scene = ImageComposeScene(width = 1200, height = 800, density = Density(1f)) {
            EumeterTheme { MainScaffold(s, onRelink = {}) }
        }
        try {
            val t0 = System.nanoTime()
            val end = System.currentTimeMillis() + runMs
            while (System.currentTimeMillis() < end) {
                scene.render(System.nanoTime() - t0).close()
                Thread.sleep(8)
            }
        } finally { scene.close() }
        val arr = JSONArray(Prefs.workspacesJson())
        val active = (0 until arr.length()).map { arr.getJSONObject(it) }.first { it.optBoolean("active") }
        return active.optString("tab") to active.optString("deep")
    }

    @Test
    fun `a home tab reopens its reminder manager and keeps saying so`() {
        var uid = ""
        val (tab, deep) = savedDeepAfterRestart("HOME") { uid = it; "reminders:$it" }
        assertEquals("HOME", tab)
        assertEquals("reminders:$uid", deep)
    }

    @Test
    fun `the reminders tab reopens its open set`() {
        var uid = ""
        val (tab, deep) = savedDeepAfterRestart("REMINDERS") { uid = it; "reminders:$it" }
        assertEquals("REMINDERS", tab)
        assertEquals("reminders:$uid", deep)
    }

    @Test
    fun `a metrics tab reopens the metric's history`() {
        var uid = ""
        val (tab, deep) = savedDeepAfterRestart("METRICS") { uid = it; "data:$it" }
        assertEquals("METRICS", tab)
        assertEquals("data:$uid", deep)
    }

    /** THE CONTROL: a saved set that no longer exists opens nothing, and
     *  the strip then says nothing is open — proof the checks above read
     *  what the screen really opened, not a pending value passed through. */
    @Test
    fun `a set that is gone comes back as plain home`() {
        val (tab, deep) = savedDeepAfterRestart("HOME", runMs = 11_500) { "reminders:no-such-uid" }
        assertEquals("HOME", tab)
        assertEquals("", deep)
    }
}
