package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * BOOKMARKS INTO A CABINET (Jim, 2026-11-14: "import bookmarks as eumeter
 * panels or into a cabinet… this saves time").
 *
 * eubrowser's bookmarks, read when the person presses the button (that
 * press is the consent — nothing standing, nothing kept by eubrowser),
 * become what eumeter already has: each bookmark a Website tile (the WEB
 * widget, which opens on every device), each bookmark folder a drawer,
 * all inside one cabinet with a door on home. The person's own order is
 * kept — folder order and link order are theirs, never the alphabet's.
 *
 * Every row's identity is DERIVED from what it stands for, so bringing the
 * same folder in again adds only what is new, and a tile the person
 * deleted stays deleted.
 */
object BrowserBookmarks {
    private const val SOURCE = "eubrowser-bookmarks"
    const val CABINET_NAME = "Bookmarks"

    data class Link(val title: String, val url: String)
    data class Folder(val path: List<String>, val links: List<Link>) {
        /** How the person would name it: "Bookmarks toolbar › Work". */
        val label get() = path.joinToString(" › ")
    }

    /** eubrowser's folders that hold links, in the person's order. Empty if there is no eubrowser or nothing to read. */
    fun read(): List<Folder> {
        val exporter = File(BrowserUseFiles.eubrowser, "eumeter_outbox.py")
        if (!exporter.isFile) return emptyList()
        val text = runCatching {
            val p = ProcessBuilder("python3", exporter.path, "--bookmarks").redirectError(ProcessBuilder.Redirect.DISCARD).start()
            val out = p.inputStream.bufferedReader().readText()
            if (!p.waitFor(60, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly()
            out
        }.getOrDefault("")
        return parse(text)
    }

    fun parse(json: String): List<Folder> {
        val a = runCatching { JSONObject(json).optJSONArray("folders") }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val f = a.optJSONObject(i) ?: return@mapNotNull null
            val path = f.optJSONArray("path")?.let { p -> (0 until p.length()).map { p.optString(it) } }.orEmpty()
            val links = f.optJSONArray("links")?.let { l ->
                (0 until l.length()).mapNotNull { l.optJSONObject(it) }
                    .map { Link(it.optString("title").ifBlank { it.optString("url") }, it.optString("url")) }
                    .filter { it.url.isNotBlank() }
            }.orEmpty()
            if (path.isEmpty() || links.isEmpty()) null else Folder(path, links)
        }
    }

    data class Result(val tiles: Int, val drawers: Int)

    /** Bring [folders] in. One save for the lot. */
    fun import(store: DesktopStore, folders: List<Folder>): Result = store.bulk {
        var tiles = 0; var drawers = 0
        val haveDrawers = store.rows(T.DRAWERS).associateBy { it.optString("uid") }      // deleted ones too
        val haveMetrics = store.rows(T.METRICS).map { it.optString("uid") }.toMutableSet()
        val made = HashSet<String>()

        /** The drawer for a folder path ([] = the cabinet itself), made with its door if it is not there. Null = the person deleted it. */
        fun drawer(path: List<String>): String? {
            val uid = if (path.isEmpty()) SyncStamp.importUid(SOURCE, "cabinet") else SyncStamp.importUid(SOURCE, "folder", path.joinToString("\u001F"))
            if (uid in made) return uid
            haveDrawers[uid]?.let { return if (it.isLive) uid else null }
            val parent = if (path.isEmpty()) null else (drawer(path.dropLast(1)) ?: return null)
            val name = if (path.isEmpty()) CABINET_NAME else path.last()
            store.newRow(T.DRAWERS) {
                put("uid", uid)
                put("name", name)
                put("parentUid", parent ?: JSONObject.NULL)
                put("roomUid", JSONObject.NULL)
                put("createdAt", System.currentTimeMillis())
            }
            PanelOps.addDoorPanel(store, CabinetOps.doorConfig(uid, name), parent)   // the cabinet's door is on home
            made += uid; drawers++
            return uid
        }

        for (f in folders) {
            val into = drawer(f.path) ?: continue
            for (l in f.links) {
                val uid = SyncStamp.importUid(SOURCE, "link", f.path.joinToString("\u001F"), l.url)
                if (!haveMetrics.add(uid)) continue
                val now = System.currentTimeMillis()
                val row = store.newRow(T.METRICS) {
                    put("uid", uid)
                    put("name", l.title.trim().take(120))
                    put("inputType", "WIDGET")
                    put("config", WidgetSpec(WidgetKind.WEB, url = l.url).toConfig(JSONObject().put("drawerUid", into).toString()))
                    put("isArchived", false)
                    put("createdAt", now)
                    put("editLockMode", "GRACE_WINDOW")
                    put("editGraceMinutes", 5)
                    put("lifecycleLog", JSONArray().put(JSONObject().put("event", "CREATED").put("timestamp", now)).toString())
                }
                PanelOps.addPanelForMetric(store, uid, row.optLong("id"), colSpan = 1, rowSpan = 1, drawerUid = into)
                tiles++
            }
        }
        Result(tiles, drawers)
    }
}
