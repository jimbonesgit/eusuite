package com.eumeter.eufiles.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.ui.filesmanager.FilesManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * PICTURES OF EUMETER'S RECORD IN EUFILES, over a SYNTHETIC record (never a real one): a room with sessions — two
 * ended, the note blank between them — then the same room with a session open (only in the journal, as eumeter
 * writes it first). The real screens, off screen. EUFILES_SHOTS=<a folder> turns it on; the pictures land there.
 * It also proves that looking writes nothing into the record.
 */
@OptIn(ExperimentalComposeUiApi::class)
class RecordPicturesTest {
    private val out = System.getenv("EUFILES_SHOTS")?.let(::File)

    private val h = 3_600_000L
    private val now = System.currentTimeMillis()
    private val lab = "room-lab-uid"
    private fun arr(vararg o: JSONObject) = JSONArray().apply { o.forEach { put(it) } }
    private fun metric(uid: String, name: String, type: String = "NOTE") = JSONObject()
        .put("uid", uid).put("name", name).put("inputType", type).put("isArchived", false).put("drawerUid", JSONObject.NULL)
        .put("createdAt", 10).put("updatedAt", now - 80 * h).put("config", JSONObject.NULL).put("deletedAt", JSONObject.NULL)
    private fun entry(uid: String, metric: String, ts: Long, session: String? = null, reset: Boolean = false) = JSONObject()
        .put("uid", uid).put("metricUid", metric).put("timestamp", ts).put("valueText", if (reset) JSONObject.NULL else "text")
        .put("isReset", reset).put("sessionUid", session ?: JSONObject.NULL).put("updatedAt", ts).put("deletedAt", JSONObject.NULL)
    private fun session(uid: String, start: Long, end: Long?, writer: String = "w-phone") = JSONObject()
        .put("uid", uid).put("roomUid", lab).put("startedAt", start).put("endedAt", end ?: JSONObject.NULL).put("pausedAccumMs", if (end != null) 6 * 60_000 else 0)
        .put("pauseStartedAt", JSONObject.NULL).put("deletedAt", JSONObject.NULL).put("writerId", writer).put("updatedAt", end ?: start)
    private fun panel(id: Long, row: Int, col: Int, roomUid: String? = null, door: String? = null) = JSONObject()
        .put("id", id).put("gridPage", 0).put("gridRow", row).put("gridCol", col).put("roomUid", roomUid ?: JSONObject.NULL)
        .put("drawerUid", JSONObject.NULL).put("parentPanelId", JSONObject.NULL).put("displayConfig", "{}").apply { door?.let { put("doorRoomUid", it) } }

    private val s1 = now - 50 * h
    private val s2 = now - 26 * h

    /** The synthetic eumeter folder: a main record with a door to the Lab, and the Lab's own record. */
    private fun record(dir: File, openSession: Boolean) {
        dir.deleteRecursively(); dir.mkdirs()
        File(dir, "data.json").writeText(JSONObject()
            .put("metrics", arr(metric("m-diary", "Diary"))).put("drawers", JSONArray())
            .put("metricEntries", arr(entry("d1", "m-diary", now - 3 * h)))
            .put("rooms", arr(JSONObject().put("uid", lab).put("name", "Lab").put("deletedAt", JSONObject.NULL).put("updatedAt", 5)))
            .put("layouts", arr(JSONObject().put("writerId", "w").put("updatedAt", 9).put("panels", arr(panel(1, 0, 0), panel(2, 0, 2, door = lab)))
                .put("panelMetrics", arr(JSONObject().put("panelId", 1).put("metricUid", "m-diary")))))
            .toString())
        val room = File(dir, "rooms/Lab").apply { mkdirs() }
        File(room, "data.json").writeText(JSONObject()
            .put("rooms", arr(JSONObject().put("uid", lab).put("name", "Lab").put("deletedAt", JSONObject.NULL)
                .put("config", JSONObject().put("requireSession", true).put("sessionCleanSlate", true).toString())))
            .put("metrics", arr(metric("n-lab", "Lab notes"), metric("n-plan", "Protocol"), metric("c-cups", "Cups of coffee", "INTEGER")))
            .put("roomSessions", arr(session("s1", s1, s1 + 2 * h), session("s2", s2, s2 + h)))
            .put("writers", arr(JSONObject().put("writerId", "w-phone").put("name", "Pixel").put("updatedAt", 1)))
            .put("roomLayouts", arr(JSONObject().put("writerId", "w").put("roomUid", lab).put("updatedAt", 9)
                .put("panels", arr(panel(1, 0, 0, lab), panel(2, 0, 2, lab), panel(3, 2, 0, lab)))
                .put("panelMetrics", arr(JSONObject().put("panelId", 1).put("metricUid", "n-lab"), JSONObject().put("panelId", 2).put("metricUid", "c-cups"),
                    JSONObject().put("panelId", 3).put("metricUid", "n-plan")))))
            .put("metricEntries", arr(
                entry("p1", "n-plan", now - 90 * h),
                entry("r1", "n-lab", s1, reset = true), entry("v1", "n-lab", s1 + 600_000, "s1"), entry("v2", "n-lab", s1 + h, "s1"),
                entry("r2", "n-lab", s1 + 2 * h, reset = true), entry("r3", "n-lab", s2, reset = true), entry("v3", "n-lab", s2 + 1_800_000, "s2"),
                entry("r4", "n-lab", s2 + h, reset = true),
                entry("r1c", "c-cups", s1, reset = true), entry("k1", "c-cups", s1 + h, "s1"), entry("k2", "c-cups", s1 + h + 9, "s1"), entry("r2c", "c-cups", s1 + 2 * h, reset = true),
                entry("r3c", "c-cups", s2, reset = true), entry("k3", "c-cups", s2 + 10, "s2"), entry("r4c", "c-cups", s2 + h, reset = true),
            )).toString())
        if (openSession) {
            val s3 = now - 42 * 60_000
            File(room, "journal").mkdirs()
            File(room, "journal/w-desk.jsonl").writeText(listOf(
                JSONObject().put("kind", "eumeter-journal").put("writer", "w-desk"),
                JSONObject().put("table", "writers").put("row", JSONObject().put("writerId", "w-desk").put("name", "Desk").put("updatedAt", 2)),
                JSONObject().put("table", "roomSessions").put("row", session("s3", s3, null, "w-desk")),
                JSONObject().put("table", "metricEntries").put("row", entry("r5", "n-lab", s3, reset = true)),
                JSONObject().put("table", "metricEntries").put("row", entry("r5c", "c-cups", s3, reset = true)),
                JSONObject().put("table", "metricEntries").put("row", entry("v4", "n-lab", s3 + 15 * 60_000, "s3")),
            ).joinToString("\n") + "\n")
        }
    }

    private fun snapshot(dir: File) = dir.walk().filter { it.isFile }.associate { it.relativeTo(dir).path to it.readBytes().contentHashCode() }

    private fun shot(name: String, place: String?, w: Int, hgt: Int, openSession: Boolean = false) {
        val work = File(out!!, "work").apply { mkdirs() }
        val home = File(work, "home").apply { mkdirs() }
        System.setProperty("user.home", home.absolutePath)
        val eumeter = File(work, "eumeter")
        record(eumeter, openSession)
        val before = snapshot(eumeter)
        val cfgFile = File(work, "cfg-$name.properties").apply { delete() }
        val cfg = DeskConfig(cfgFile).apply { eumeterFolder = eumeter.absolutePath }
        // the window reopens where it was: eufiles' top, then the record place (the desktop keeps its tabs)
        cfg.setPref("tabs", "0|" + JSONArray().put(JSONArray().put("home").apply { if (place != null) put(JSONObject().put("k", "record").put("place", place).toString()) }))
        runBlocking(Dispatchers.Swing) {
            val lib = DesktopLibrary(CoroutineScope(Dispatchers.Swing + SupervisorJob()), cfg)
            val scene = ImageComposeScene(w, hgt, Density(1f), coroutineContext = Dispatchers.Swing) {
                com.eumeter.look.EuFamily(true) { Surface(color = MaterialTheme.colorScheme.background) { FilesManager(lib) } }
            }
            try {
                val end = System.currentTimeMillis() + 2500
                while (System.currentTimeMillis() < end) { scene.render(System.nanoTime()).close(); delay(16) }
                scene.render(System.nanoTime()).use { im -> File(out, "$name.png").writeBytes(im.encodeToData()!!.bytes) }
            } finally { scene.close() }
        }
        // looking is never writing: data.json, the journals, every file of the record as it was (eufiles' own folder aside)
        assertEquals(before, snapshot(eumeter).filterKeys { !it.startsWith("eufiles") && !it.startsWith(".") })
    }

    @Test fun pictures() {
        assumeTrue(out != null)
        out!!.mkdirs()
        shot("record-0-eufiles-home", null, 420, 860)
        shot("record-1-room-no-session", "room:$lab", 1100, 720)
        shot("record-2-note-sessions", "per:n-lab", 1100, 720)
        shot("record-3-session", "session:s1", 1100, 720)
        shot("record-4-sessions", "sessions:$lab", 1100, 720)
        shot("record-5-room-session-open", "room:$lab", 1100, 720, openSession = true)
        shot("record-6-note-session-open", "per:n-lab", 1100, 720, openSession = true)
        shot("record-7-room-phone-width", "room:$lab", 420, 860)
    }
}
