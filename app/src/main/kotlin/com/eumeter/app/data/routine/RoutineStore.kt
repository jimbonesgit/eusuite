package com.eumeter.app.data.routine

import android.content.Context
import com.eumeter.app.domain.sync.MergeCore
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.ui.routine.Routine
import com.eumeter.ui.routine.Routines
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * THIS DEVICE'S COPY OF THE RECORD'S ROUTINES (docs/ROUTINES.md). Each
 * routine is one row of the record's `settings` array (uid = key =
 * "routine:<uid>", value = its JSON, LWW by updatedAt — see ui-core
 * routine/Routine.kt), so this store holds those ROWS exactly as they
 * travel, tombstones included: edits made here are stamped here, rows
 * harvested from the folder (BackupUseCase.harvestRecordSettings) replace
 * ours only when newer, and every backup exports them all
 * (BackupUseCase.settingsRows). Not a Room table — the removed-panels
 * shelf's shape: a small file, whole.
 *
 * Also keeps, per device and never synced, the RECENT list: what each
 * routine recorded here, so its editor can show it with an Undo.
 */
@Singleton
class RoutineStore @Inject constructor(@ApplicationContext context: Context) {
    private val file = File(context.filesDir, "routines.json")
    private val recentFile = File(context.filesDir, "routine-recent.json")

    private val _rows = MutableStateFlow(load())
    /** Every row, tombstones included — what travels. */
    val rows: StateFlow<List<JSONObject>> get() = _rows

    private val _routines = MutableStateFlow(live(_rows.value))
    /** The live routines, in creation order (never alphabetical). */
    val routines: StateFlow<List<Routine>> get() = _routines

    private fun load(): List<JSONObject> = runCatching {
        val a = JSONArray(file.readText()); (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }.getOrDefault(emptyList())

    private fun live(rows: List<JSONObject>): List<Routine> =
        rows.mapNotNull { Routines.routineOfRow(it) }.sortedWith(compareBy({ it.createdAt }, { it.uid }))

    private fun write(list: List<JSONObject>) {
        _rows.value = list
        _routines.value = live(list)
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(JSONArray().apply { list.forEach { put(it) } }.toString())
            if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
        }
    }

    fun get(uid: String): Routine? = _routines.value.firstOrNull { it.uid == uid }

    /** Saves [r] as the person made it here: a fresh stamp, so it wins over older copies anywhere. */
    @Synchronized
    fun save(r: Routine): Routine {
        val stamp = SyncStamp.now()
        val saved = r.copy(updatedAt = stamp)
        val key = Routines.keyOf(r.uid)
        val row = Routines.rowOf(saved, stamp, SyncStamp.writerId)
        write(_rows.value.filter { keyOf(it) != key } + row)
        return saved
    }

    /** Deleted here: a tombstone that travels, so no device keeps or revives it. */
    @Synchronized
    fun delete(uid: String) {
        val key = Routines.keyOf(uid)
        val now = System.currentTimeMillis()
        write(_rows.value.map { r ->
            if (keyOf(r) != key || Routines.isDeletedRow(r)) r
            else Routines.tombstoneOf(r, now, SyncStamp.now(), SyncStamp.writerId)
        })
    }

    /** Rows from other devices (record copies, journals): the newer version of each key wins. */
    @Synchronized
    fun upsertFromSync(foreign: List<JSONObject>): Int {
        if (foreign.isEmpty()) return 0
        val byKey = LinkedHashMap<String, JSONObject>()
        _rows.value.forEach { byKey[keyOf(it)] = it }
        var changed = 0
        for (r in foreign) {
            val key = keyOf(r)
            if (!Routines.isRoutineKey(key)) continue
            val cur = byKey[key]
            if (cur == null || MergeCore.stampOf(r) > MergeCore.stampOf(cur)) {
                byKey[key] = JSONObject(r.toString()).put("uid", key).put("key", key)
                SyncStamp.observe(MergeCore.stampOf(r))
                changed++
            }
        }
        if (changed > 0) write(byKey.values.toList())
        return changed
    }

    /** Every row, tombstones included — appended to data.json's `settings`. */
    fun exportRows(): List<JSONObject> = _rows.value.map { JSONObject(it.toString()) }

    private fun keyOf(row: JSONObject): String =
        (row.opt("key") as? String)?.takeIf { it.isNotBlank() } ?: row.optString("uid")

    // ── Recent (this device only) ────────────────────────────────────────

    data class Recent(val routineUid: String, val entryUid: String, val metricName: String, val what: String, val at: Long)

    private val _recent = MutableStateFlow(loadRecent())
    val recent: StateFlow<List<Recent>> get() = _recent

    private fun loadRecent(): List<Recent> = runCatching {
        val a = JSONArray(recentFile.readText())
        (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let { o ->
                Recent(o.optString("routine"), o.optString("entry"), o.optString("metric"), o.optString("what"), o.optLong("at"))
            }
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun addRecent(item: Recent) {
        val list = (listOf(item) + _recent.value.filter { it.entryUid != item.entryUid })
            .groupBy { it.routineUid }.values.flatMap { it.take(RECENT_PER_ROUTINE) }
            .sortedByDescending { it.at }
        _recent.value = list
        runCatching {
            recentFile.writeText(JSONArray().apply {
                list.forEach {
                    put(JSONObject().put("routine", it.routineUid).put("entry", it.entryUid)
                        .put("metric", it.metricName).put("what", it.what).put("at", it.at))
                }
            }.toString())
        }
    }

    private companion object { const val RECENT_PER_ROUTINE = 20 }
}
