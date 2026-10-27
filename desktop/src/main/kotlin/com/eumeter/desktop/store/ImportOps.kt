package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.HabitsExport
import com.eumeter.app.domain.sync.VoiceNoteTimes
import com.eumeter.desktop.model.T
import com.eumeter.ui.importing.HabitsImportProgress
import com.eumeter.ui.importing.habitsImportForm
import com.eumeter.ui.model.toConfigJson
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.TimeZone

/**
 * The phone's two imports, on the desktop (Jim, 2026-10-02: "make sure
 * all changes are done on desktop too"). Same readers, same identities:
 * a Habits export imported here and on the phone converges on ONE set of
 * rows, because every uid is derived from the export (SyncStamp.importUid).
 */
object ImportOps {

    // ── Habits (Loop Habit Tracker export) ──────────────────────────────────

    /** The export set against this record — the confirm step's numbers.
     *  Null when the file is not a Loop export or cannot be read. */
    fun habitsPlan(store: DesktopStore, zip: File): HabitsExport.Plan? {
        val parsed = runCatching { zip.inputStream().use { HabitsExport.parse(it) } }.getOrNull() ?: return null
        if (parsed.habits.isEmpty()) return null
        return planAgainst(store, parsed)
    }

    /** Tombstones count as present throughout: a metric or a day deleted
     *  here must not come back however often the file is imported. */
    private fun planAgainst(store: DesktopStore, parsed: HabitsExport.Parsed): HabitsExport.Plan =
        HabitsExport.plan(
            parsed,
            standing = { uid ->
                val row = store.row(T.METRICS, uid)
                when {
                    row == null -> HabitsExport.Standing.NEW
                    row.has("deletedAt") && !row.isNull("deletedAt") -> HabitsExport.Standing.DELETED
                    else -> HabitsExport.Standing.HERE
                }
            },
            hasEntry = { _, entryUid -> store.row(T.ENTRIES, entryUid) != null },
        )

    /**
     * Writes what [confirmed] listed, counted again first (a sync may have
     * brought some of it in meanwhile). One archived metric per habit — no
     * panel, so archived and off-home agree — and one backfilled entry per
     * checked day at local noon. One journal append for the lot.
     */
    fun importHabits(store: DesktopStore, confirmed: HabitsExport.Plan): HabitsImportProgress {
        val plan = planAgainst(store, HabitsExport.Parsed(confirmed.habits.map { it.habit }, confirmed.warnings))
        var p = HabitsImportProgress(0, plan.fresh, alreadyHere = plan.alreadyHere)
        val now = System.currentTimeMillis()
        val zone = TimeZone.getDefault()
        store.bulk {
            for (ph in plan.habits) {
                if (ph.standing == HabitsExport.Standing.DELETED) continue
                val h = ph.habit
                val metricUid = HabitsExport.metricUid(h)
                var metric = store.row(T.METRICS, metricUid)
                if (metric == null) {
                    val form = habitsImportForm(h.numeric, h.unit)
                    metric = store.newRow(T.METRICS) {
                        put("uid", metricUid)
                        put("name", Ops.freeMetricName(store, HabitsExport.metricName(h)))
                        put("inputType", form.storedInputType.name)
                        put("config", form.toConfigJson())
                        if (form.unit.isNotBlank()) put("unit", form.unit)
                        put("tags", form.tags)
                        put("isArchived", true)
                        // NOW, not the first check-in — see the phone's importer.
                        put("createdAt", now)
                        put("editLockMode", "GRACE_WINDOW")
                        put("editGraceMinutes", 5)
                        put(
                            "lifecycleLog",
                            JSONArray()
                                .put(JSONObject().put("event", "CREATED").put("timestamp", now))
                                .put(JSONObject().put("event", "ARCHIVED").put("timestamp", now))
                                .toString(),
                        )
                    }
                }
                p = p.copy(habits = p.habits + 1)
                for (c in ph.fresh) {
                    val ts = HabitsExport.noonMillis(c.date, zone) ?: continue
                    store.newRow(T.ENTRIES) {
                        put("uid", HabitsExport.entryUid(h, c.date))
                        put("timestamp", ts)
                        // The offset the zone had ON THAT DAY.
                        put("tzOffsetMin", zone.getOffset(ts) / 60_000)
                        put("tzId", zone.id)
                        put("metricId", metric.optLong("id"))
                        put("metricUid", metricUid)
                        if (h.numeric) put("valueNumeric", c.amount ?: 0.0) else put("valueBool", true)
                        c.note?.let { put("note", it) }
                        put("isSummary", false)
                        put("isReset", false)
                        put("isBackfill", true)
                        put("inRoomOnly", false)
                    }
                    p = p.copy(done = p.done + 1, checkIns = p.checkIns + 1)
                }
            }
        }
        return p.copy(finished = true)
    }

    // ── Voice notes ─────────────────────────────────────────────────────────

    enum class TimeSource { FILE_NAME, FILE_NAME_DATE, FILE_DATE }

    /** A picked file as found: its length, and the best guess at when it was recorded. */
    data class Picked(val file: File, val durationMs: Long, val timestamp: Long, val source: TimeSource)

    /** A file as confirmed: the time, note and tags the person settled on. */
    data class Item(val file: File, val durationMs: Long, val timestamp: Long, val text: String?, val tags: String?)

    data class VoiceResult(val imported: Int, val alreadyHere: Int, val notCopied: List<String>)

    /** Read each file's length and date. Writes nothing. */
    fun inspect(files: List<File>): List<Picked> {
        val zone = TimeZone.getDefault()
        return files.distinct().map { f ->
            val named = VoiceNoteTimes.fromFileName(f.name, zone)
            val (ts, source) = when {
                named != null -> named.timestamp to (if (named.hasTime) TimeSource.FILE_NAME else TimeSource.FILE_NAME_DATE)
                else -> f.lastModified().takeIf { it > 0 }.let { (it ?: System.currentTimeMillis()) to TimeSource.FILE_DATE }
            }
            Picked(f, lengthMs(f), ts, source)
        }
    }

    /** WAV (and other PCM formats Java reads) by frames; MP4/M4A by the movie header. */
    private fun lengthMs(f: File): Long = runCatching {
        val fmt = javax.sound.sampled.AudioSystem.getAudioFileFormat(f)
        if (fmt.frameLength > 0 && fmt.format.frameRate > 0) (fmt.frameLength / fmt.format.frameRate * 1000).toLong() else null
    }.getOrNull() ?: runCatching {
        java.io.RandomAccessFile(f, "r").use { raf ->
            net.sourceforge.jaad.mp4.MP4Container(raf).movie?.duration?.let { (it * 1000.0).toLong() }
        }
    }.getOrNull() ?: 0L

    /**
     * Copies each file into the record's own audio folder, named from its
     * CONFIRMED time in the recorder's pattern (original extension kept),
     * and registers it. Originals are never touched. Same moment + same
     * length as a recording already here = already imported.
     */
    fun importVoice(store: DesktopStore, items: List<Item>): VoiceResult {
        val dir = File(store.folder, "audio").apply { mkdirs() }
        val here = store.rows(T.AUDIO)
            .filter { !it.has("deletedAt") || it.isNull("deletedAt") }
            .mapTo(HashSet()) { it.optLong("timestamp") to it.optLong("durationMs") }
        var imported = 0
        var already = 0
        val failed = ArrayList<String>()
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd_HHmmss", java.util.Locale.ROOT)
        store.bulk {
            for (item in items) {
                if ((item.timestamp to item.durationMs) in here) { already++; continue }
                val ext = item.file.extension.lowercase().takeIf { it.isNotBlank() && it.length <= 5 } ?: "m4a"
                val base = fmt.format(java.util.Date(item.timestamp))
                var name = "$base.$ext"
                var n = 2
                while (File(dir, name).exists()) name = "$base-${n++}.$ext"
                val copied = runCatching { item.file.copyTo(File(dir, name)); true }.getOrDefault(false)
                if (!copied) { failed += item.file.name; continue }
                Ops.addAudio(store, name, item.durationMs, item.text, item.tags, timestamp = item.timestamp)
                here += item.timestamp to item.durationMs
                imported++
            }
        }
        return VoiceResult(imported, already, failed)
    }
}
