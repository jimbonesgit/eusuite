package com.eumeter.desktop.store

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.timestampMs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * TAP COALESCING — the phone's rule, ported whole (HomeViewModel's
 * incrementQueue). Rapid taps on one metric accumulate for 50ms and become
 * ONE entry, and the reason is the UNDO STORY, not the database: one entry
 * means the recent-strip's Undo takes the whole burst back at once, instead
 * of only the latest tap while the first accidental ones persist (Jim).
 *
 * Also the single owner of the accumulate-vs-running rule on this platform:
 * accumulate ⇒ the entry IS the increment (the panel sums the period);
 * running ⇒ latest value + increment, with latest re-read at commit time so
 * a burst never adds onto a stale snapshot.
 */
object TapLog {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private data class Key(val store: DesktopStore, val metricUid: String)

    private val intQueue = mutableMapOf<Key, Long>()
    private val numQueue = mutableMapOf<Key, Double>()
    private val jobs = mutableMapOf<Key, Job>()

    /** The label a metric wears in the UI: displayName else name. */
    fun labelOf(metricRow: JSONObject): String = (
        runCatching {
            JSONObject(metricRow.optString("config").ifBlank { "{}" })
                .optString("displayName").takeIf { it.isNotBlank() }
        }.getOrNull()
            ?: metricRow.optString("name").takeIf { it.isNotBlank() }
            ?: "metric"
        )

    fun tapInt(
        store: DesktopStore,
        metricRow: JSONObject,
        currentInt: Long?,
        increment: Long,
        onLogged: (entry: JSONObject, burstTotal: Long) -> Unit,
    ) {
        val key = Key(store, metricRow.optString("uid"))
        synchronized(this) {
            intQueue[key] = (intQueue[key] ?: 0L) + increment
            jobs.remove(key)?.cancel()
            jobs[key] = scope.launch {
                delay(50L)
                val acc = synchronized(this@TapLog) { intQueue.remove(key) } ?: return@launch
                // The phone's default: INTEGER counters accumulate.
                val isAccum = accumulateOf(metricRow, default = true)
                val value = if (isAccum) acc
                else (latestInt(store, key.metricUid) ?: currentInt ?: 0L) + acc
                onLogged(Ops.logEntry(store, metricRow, valueInt = value), acc)
            }
        }
    }

    fun tapNumeric(
        store: DesktopStore,
        metricRow: JSONObject,
        currentNumeric: Double?,
        increment: Double,
        onLogged: (entry: JSONObject, burstTotal: Double) -> Unit,
    ) {
        val key = Key(store, metricRow.optString("uid"))
        synchronized(this) {
            numQueue[key] = (numQueue[key] ?: 0.0) + increment
            jobs.remove(key)?.cancel()
            jobs[key] = scope.launch {
                delay(50L)
                val acc = synchronized(this@TapLog) { numQueue.remove(key) } ?: return@launch
                // The phone's default: NUMERIC does not accumulate.
                val isAccum = accumulateOf(metricRow, default = false)
                val value = if (isAccum) acc
                else (latestNum(store, key.metricUid) ?: currentNumeric ?: 0.0) + acc
                onLogged(Ops.logEntry(store, metricRow, valueNumeric = value), acc)
            }
        }
    }

    private fun accumulateOf(metricRow: JSONObject, default: Boolean): Boolean =
        runCatching {
            JSONObject(metricRow.optString("config").ifBlank { "{}" })
                .optBoolean("accumulate", default)
        }.getOrDefault(default)

    private fun latestInt(store: DesktopStore, metricUid: String): Long? =
        latestRow(store, metricUid)?.lngOrNull("valueInt")

    private fun latestNum(store: DesktopStore, metricUid: String): Double? =
        (latestRow(store, metricUid)?.opt("valueNumeric") as? Number)?.toDouble()

    private fun latestRow(store: DesktopStore, metricUid: String): JSONObject? =
        store.rows(T.ENTRIES)
            .filter { it.isLive && it.optString("metricUid") == metricUid }
            .maxByOrNull { it.timestampMs }
}
