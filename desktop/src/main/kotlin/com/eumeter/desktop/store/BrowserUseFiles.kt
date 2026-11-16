package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.BrowserUseFormat
import com.eumeter.desktop.model.T
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * eumeter's half of the eubrowser hand-off (Jim, 2026-11-13;
 * [BrowserUseFormat], eubrowser/docs/eumeter-data.md).
 *
 * NOTHING IS RECORDED BY DEFAULT. The person opts in HERE, per kind, and
 * that choice is a small file eubrowser looks for ([setChoice]); without
 * it eubrowser reads nothing and writes nothing. eubrowser then leaves raw
 * rows in an outbox in ITS folder. eumeter is the only writer of its
 * record and reaches no network: it copies each finished day out of the
 * outbox into the record as a sealed file ([takeFinishedDays]) and tells
 * eubrowser which days it has, so they leave the outbox.
 *
 * Reads are the phone-use pattern ([PhoneUseFiles]): on demand, each file
 * parsed once while unchanged. The current day is read straight from the
 * outbox, so it shows before it is sealed.
 */
object BrowserUseFiles {
    /** eubrowser's own folder — where the two apps meet. Never the record. */
    val eubrowser: File get() = homeForTests
        ?: File(System.getenv("EUBROWSER_HOME") ?: (System.getProperty("user.home") + "/.local/share/eubrowser"))
    /** Tests point this at a temp folder; never set in the app. */
    @Volatile internal var homeForTests: File? = null
    private val seam get() = File(eubrowser, "eumeter")
    private val requestFile get() = File(seam, "request.json")
    private val takenFile get() = File(seam, "taken.json")
    private val outbox get() = File(seam, "outbox")
    private val exporter get() = File(eubrowser, "eumeter_outbox.py")

    /** Is there an eubrowser on this computer that can hand anything over? */
    fun available(): Boolean = exporter.isFile

    /** What the person opted into. A level is "site" (the basic one: the site's name) or "page" (address and title too); null = off. */
    data class Choice(
        val visit: String? = null, val download: String? = null, val bookmark: String? = null,
        val session: Boolean = false, val blocked: Boolean = false,
    ) {
        val any get() = visit != null || download != null || bookmark != null || session || blocked
        /** The metric config values this choice gives rise to. */
        val metrics: List<String> get() = listOfNotNull(
            "visits".takeIf { visit != null }, "downloads".takeIf { download != null }, "bookmarks".takeIf { bookmark != null },
            "open".takeIf { session }, "blocked".takeIf { blocked },
        )
    }

    fun choice(): Choice {
        val k = runCatching { JSONObject(requestFile.readText()).optJSONObject("kinds") }.getOrNull() ?: return Choice()
        fun level(n: String) = k.optString(n).takeIf { it == "site" || it == "page" }
        return Choice(level("visit"), level("download"), level("bookmark"), k.optBoolean("session"), k.optBoolean("blocked"))
    }

    /**
     * Record the person's choice where eubrowser reads it. Everything off =
     * no file at all, which is what makes "off" cost eubrowser nothing.
     * `since` is the moment of FIRST opting in and is kept from then on:
     * history from before it is never handed over.
     */
    fun setChoice(c: Choice) {
        if (!c.any) { requestFile.delete(); return }
        val since = runCatching { JSONObject(requestFile.readText()).optLong("since") }.getOrDefault(0L)
            .takeIf { it > 0 } ?: System.currentTimeMillis()
        val kinds = JSONObject()
        c.visit?.let { kinds.put("visit", it) }; c.download?.let { kinds.put("download", it) }; c.bookmark?.let { kinds.put("bookmark", it) }
        if (c.session) kinds.put("session", true)
        if (c.blocked) kinds.put("blocked", true)
        seam.mkdirs()
        writeWhole(requestFile, JSONObject().put("kinds", kinds).put("since", since).toString(2))
    }

    /** The archived metric rows a choice stands for — made once, by derived uid, so nothing is ever made twice. */
    fun ensureMetrics(store: DesktopStore, c: Choice) {
        val names = mapOf("visits" to "Pages visited", "downloads" to "Downloads", "bookmarks" to "Bookmarks made", "open" to "Browser open", "blocked" to "Trackers blocked")
        val have = store.rows(T.METRICS).map { it.optString("uid") }.toSet()      // every row, deleted ones too: a deleted metric stays deleted
        for (v in c.metrics) {
            val uid = BrowserUseFormat.metricUid(v)
            if (uid in have) continue
            store.newRow(T.METRICS) {
                val now = System.currentTimeMillis()
                put("uid", uid)
                put("name", Ops.freeMetricName(store, names.getValue(v)))
                put("inputType", if (v == "open") "DURATION" else "NUMERIC")
                put("config", JSONObject().put(BrowserUseFormat.CONFIG_KEY, v).apply { if (v != "open") put("accumulate", true) }.toString())
                put("isArchived", true)
                put("createdAt", now)
                put("editLockMode", "GRACE_WINDOW")
                put("editGraceMinutes", 5)
                put("lifecycleLog", JSONArray().put(JSONObject().put("event", "CREATED").put("timestamp", now)).toString())
            }
        }
    }

    /** Ask eubrowser to bring its outbox up to date. Safe while it is running; a no-op if nothing is opted in. */
    fun refreshOutbox() {
        if (!available() || !requestFile.isFile) return
        runCatching {
            val p = ProcessBuilder("python3", exporter.path)
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            if (!p.waitFor(60, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly()
        }
    }

    /**
     * Copy every FINISHED day (its date is before today on this computer's
     * clock) from the outbox into the record, once, then tell eubrowser.
     * A sealed file is never rewritten: if the record already has that day
     * from this device, the outbox copy is simply released.
     */
    fun takeFinishedDays(store: DesktopStore): Int {
        val files = outbox.listFiles { f -> f.isFile && BrowserUseFormat.dateOfFile(f.name) != null }.orEmpty()
        if (files.isEmpty()) return 0
        val today = PhoneUseFiles.dateDaysAgo(0)
        val dir = File(File(store.folder, BrowserUseFormat.DIR), store.writerId)
        val taken = runCatching { JSONObject(takenFile.readText()).optJSONArray("days") }.getOrNull()
            ?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty().toMutableSet()
        var n = 0
        for (f in files.sortedBy { it.name }) {
            val date = BrowserUseFormat.dateOfFile(f.name)!!
            if (date >= today) continue
            val to = File(dir, f.name)
            if (!to.exists()) {
                dir.mkdirs()
                val tmp = File(dir, f.name + ".writing")
                runCatching {
                    Files.copy(f.toPath(), tmp.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    Files.move(tmp.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
                }.onFailure { tmp.delete() }
                if (!to.exists()) continue
                n++
            }
            taken += date
        }
        seam.mkdirs()
        writeWhole(takenFile, JSONObject().put("days", JSONArray(taken.sorted())).toString())
        return n
    }

    /** Bring the outbox up to date and take what is finished — off the UI thread. */
    fun sync(store: DesktopStore) { refreshOutbox(); takeFinishedDays(store) }

    private fun writeWhole(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".writing")
        tmp.writeText(text)
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    // ── Reading ──────────────────────────────────────────────────────────

    private data class Parsed(val sig: String, val events: List<BrowserUseFormat.Event>)
    private val cache = HashMap<String, Parsed>()

    private fun dayFiles(folder: File, sinceDate: String?): List<File> =
        (File(folder, BrowserUseFormat.DIR).listFiles { f -> f.isDirectory }.orEmpty()
            .flatMap { dir -> dir.listFiles { f -> f.isFile && f.name.endsWith(".csv") }.orEmpty().toList() } +
            outbox.listFiles { f -> f.isFile && f.name.endsWith(".csv") }.orEmpty())      // days not sealed yet
            .filter { f -> (BrowserUseFormat.dateOfFile(f.name) ?: return@filter false).let { sinceDate == null || it >= sinceDate } }

    @Synchronized
    fun events(folder: File, key: BrowserUseFormat.Key, sinceDate: String? = null): List<BrowserUseFormat.Event> =
        dayFiles(folder, sinceDate).flatMap { f ->
            val sig = "${f.length()}:${f.lastModified()}"
            val parsed = cache[f.path]?.takeIf { it.sig == sig }
                ?: Parsed(sig, runCatching { BrowserUseFormat.parse(f.readText()) }.getOrDefault(emptyList()))
                    .also { cache[f.path] = it }
            parsed.events
        }.filter { key.takes(it) }
            .distinctBy { it.uid }

    /** A signature of the files a home view reads, so it recomputes when rows land. */
    fun signature(folder: File, sinceDate: String?): String =
        dayFiles(folder, sinceDate).joinToString("|") { "${it.name}:${it.length()}:${it.lastModified()}" }

    /** The rows as entry rows of [metricRow] — read-only, backfilled, locked. Null if it is not a browser-use metric. */
    fun entryRows(folder: File, metricRow: JSONObject, sinceDate: String? = null): List<JSONObject>? {
        val key = BrowserUseFormat.keyOf(metricRow.optString("config")) ?: return null
        return events(folder, key, sinceDate).map { e ->
            JSONObject()
                .put("uid", e.uid)
                .put("metricUid", metricRow.optString("uid"))
                .put("metricId", metricRow.optLong("id"))
                .put("timestamp", e.end)
                .put("valueInt", e.value)
                .put("isBackfill", true)
                .put("editLockedAt", e.end)
                .apply {
                    e.tzOffsetMin?.let { put("tzOffsetMin", it) }
                    e.tzId?.let { put("tzId", it) }
                    // What the row was, where the person chose the deeper level; the site's name otherwise.
                    (e.title.ifBlank { e.url }.ifBlank { e.site }).takeIf { it.isNotBlank() }?.let { put("note", it) }
                }
        }
    }
}
