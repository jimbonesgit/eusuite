package com.eumeter.app.data.local

import android.content.Context
import com.eumeter.app.domain.sync.LayoutDiff
import com.eumeter.app.domain.sync.MergeCore
import com.eumeter.app.domain.sync.SyncStamp
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * THIS DEVICE'S COPY OF THE RECORD'S `removedPanels` TABLE (LayoutDiff,
 * James 2026-11-09): rows this device noticed (HomeViewModel's layout diff)
 * and rows harvested from the folder (BackupUseCase), LWW by uid, exported
 * with every backup so the other devices see the same shelf. Not a Room
 * table — the settings table's shape: a small file, whole.
 *
 * Also keeps the LAST LAYOUT THIS DEVICE SAW, so the first diff after a
 * process start still has a before: a panel that vanished while the home
 * screen was not showing (a sync in the background) is caught on the next
 * look, not missed.
 */
@Singleton
class RemovedPanelsStore @Inject constructor(@ApplicationContext context: Context) {
    private val file = File(context.filesDir, "removed-panels.json")
    private val layoutFile = File(context.filesDir, "layout-last.json")
    private val _rows = MutableStateFlow(load())
    val rows: StateFlow<List<JSONObject>> get() = _rows

    private fun load(): List<JSONObject> = runCatching {
        val a = JSONArray(file.readText()); (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }.getOrDefault(emptyList())

    private fun write(list: List<JSONObject>) {
        val now = System.currentTimeMillis()
        // Tombstones and old rows fall off after twice the shelf life, once every device has had time to see them.
        val kept = list.filter { now - it.optLong("removedAt", it.optLong("updatedAt")) < 2 * LayoutDiff.KEEP_MS }
        _rows.value = kept
        // whole or not at all: a torn file read back as an empty list, and every removed tile's row was gone
        runCatching { com.eumeter.common.SafeFile.writeText(file, JSONArray().apply { kept.forEach { put(it) } }.toString()) }
    }

    /** Rows this device's diff produced; the same loss seen twice within a day is kept once. */
    @Synchronized
    fun add(fresh: List<JSONObject>) {
        val rows = LayoutDiff.dedupe(fresh, _rows.value, System.currentTimeMillis())
        if (rows.isEmpty()) return
        write(_rows.value + rows)
    }

    /** Rows from other devices (record copies and journals): the newer version of each uid wins. */
    @Synchronized
    fun upsertFromSync(foreign: List<JSONObject>) {
        if (foreign.isEmpty()) return
        val byUid = _rows.value.associateBy { it.optString("uid") }.toMutableMap()
        var changed = false
        for (r in foreign) {
            val uid = r.optString("uid")
            if (uid.isBlank()) continue
            val cur = byUid[uid]
            if (cur == null || MergeCore.stampOf(r) > MergeCore.stampOf(cur)) { byUid[uid] = r; changed = true }
        }
        if (changed) write(byUid.values.toList())
    }

    /** Restored (or dismissed) here: a tombstone that travels, so no device offers it again. */
    @Synchronized
    fun markRestored(uid: String) {
        val now = System.currentTimeMillis()
        write(_rows.value.map { r ->
            if (r.optString("uid") != uid) r
            else JSONObject(r.toString()).put("restoredAt", now).put("deletedAt", now)
                .put("updatedAt", SyncStamp.now()).put("writerId", SyncStamp.writerId)
        })
    }

    /** Every row, tombstones included — what travels. */
    fun exportRows(): JSONArray = JSONArray().apply { _rows.value.forEach { put(it) } }

    fun lastLayout(): JSONObject? = runCatching { JSONObject(layoutFile.readText()) }.getOrNull()
    fun setLastLayout(row: JSONObject) { runCatching { com.eumeter.common.SafeFile.writeText(layoutFile, row.toString()) } }
}
