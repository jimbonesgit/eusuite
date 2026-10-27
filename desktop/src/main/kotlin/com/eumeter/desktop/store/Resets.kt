package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.effectiveResetMode
import com.eumeter.ui.time.periodAnchorMs
import com.eumeter.ui.time.resetInstantFor
import com.eumeter.ui.time.wallClockMs
import com.eumeter.ui.time.wallClockPeriodOf
import org.json.JSONObject
import java.util.TimeZone

/**
 * Period resets, written by the desktop — the phone's ResetMetricsUseCase,
 * ported row for row.
 *
 * A reset is a real entry row (isReset = true) at a period boundary; the
 * home grid, goals and the standing-note editor read it like any other row.
 * The phone wrote them once a minute and the desktop only ever RECEIVED
 * them, so a desktop running past a boundary showed the old period until
 * the phone next synced. Now both write them, and the derived identity
 * ([SyncStamp.resetUid]: metric + the boundary's local calendar date) makes
 * two devices' rows for one boundary the same row.
 */
class ResetTicker(private val store: DesktopStore) {

    private val taskLine = Regex("^(\\s*)[-*] \\[( ?|x|X)]\\s?(.*)$")

    fun tick(now: Long = System.currentTimeMillis()): Int {
        var written = 0
        val all = store.rows(T.ENTRIES)
        val byMetricUid = all.groupBy { it.optString("metricUid") }
        val metrics = store.rows(T.METRICS).filter { it.isLive && !it.optBoolean("isArchived") }
        for (metric in metrics) {
            val uid = metric.optString("uid").takeIf { it.isNotBlank() } ?: continue
            val type = runCatching { PanelInputType.valueOf(metric.optString("inputType").uppercase()) }
                .getOrNull() ?: continue
            val cfg = runCatching { JSONObject(metric.optString("config").ifBlank { "{}" }) }
                .getOrDefault(JSONObject())
            val rows = byMetricUid[uid].orEmpty()
            if (!needsResetEntries(type, cfg)) {
                val live = rows.filter { it.isLive }
                // Resets withdrawn on either device: take back the automatic
                // boundaries (derived uids only — a hand "submit" stays).
                live.filter { it.optBoolean("isReset") && SyncStamp.isResetUid(it.optString("uid")) }
                    .forEach { store.tombstone(T.ENTRIES, it.optString("uid")) }
                continue
            }
            val fixedAnchor = if (effectiveResetMode(cfg, type) == "fixed")
                cfg.optString("periodResetAnchor", "04:00") else null
            val retired = if (fixedAnchor != null) retireSpuriousResets(uid, type, fixedAnchor, rows.filter { it.isLive }) else emptySet()
            val live = rows.filter { it.isLive && it.optString("uid") !in retired }
            val lastUser = live.filter { !it.optBoolean("isSummary") && !it.optBoolean("isReset") }
                .maxByOrNull { it.optLong("timestamp") } ?: continue
            val lastReset = live.filter { it.optBoolean("isReset") }.maxByOrNull { it.optLong("timestamp") }
            val resetTs = computeResetTimestamp(cfg, type, lastUser, now) ?: continue
            if (resetTs > now) continue
            if (lastReset != null && lastReset.optLong("timestamp") >= resetTs) continue
            // A backfill describes the past; it must not arm a present reset.
            if (lastUser.optBoolean("isBackfill") && lastUser.optLong("timestamp") < resetTs) continue
            if (fixedAnchor != null && lastUser.optBoolean("isBackfill") &&
                wallClockMs(lastUser.optLong("timestamp"), lastUser.tzOffsetMinOrNull()) < resetTs) continue
            val offMin = TimeZone.getDefault().getOffset(resetTs) / 60_000
            val derived = SyncStamp.resetUid(uid, resetTs, offMin)
            if (live.any { it.optString("uid") == derived }) continue
            // A retired reset under this very uid: revive it, never re-mint.
            if (rows.any { it.optString("uid") == derived }) {
                store.editRow(T.ENTRIES, derived) { put("deletedAt", JSONObject.NULL) }
                continue
            }
            store.newRow(T.ENTRIES) {
                put("uid", derived)
                put("timestamp", resetTs)
                put("tzOffsetMin", offMin)
                put("tzId", TimeZone.getDefault().id)
                put("metricId", metric.optLong("id"))
                put("metricUid", uid)
                put("isSummary", false)
                put("isReset", true)
                put("isBackfill", false)
                when (type) {
                    PanelInputType.BOOLEAN -> put("valueBool", cfg.optString("resetValue", "false") == "true")
                    PanelInputType.NUMERIC, PanelInputType.INTEGER ->
                        cfg.optString("resetValue", "").toDoubleOrNull()?.let { put("valueNumeric", it) }
                    PanelInputType.STRING, PanelInputType.MULTIPLE_CHOICE ->
                        cfg.optString("resetValue", "").takeIf { it.isNotBlank() }?.let { put("valueText", it) }
                    else -> Unit
                }
            }
            written++
            // To-do lists: the boundary clears COMPLETED tasks; the rest
            // carry into the new period as a fresh entry (phone's rule).
            if (type == PanelInputType.TODO) {
                val keepChecked = cfg.optString("todoCleanup", "reset") == "never"
                val carried = (lastUser.optString("valueText")).lines()
                    .filter { line ->
                        val m = taskLine.matchEntire(line)
                        keepChecked || m == null || !m.groupValues[2].equals("x", ignoreCase = true)
                    }
                    .joinToString("\n").trim()
                if (carried.isNotBlank()) {
                    store.newRow(T.ENTRIES) {
                        put("timestamp", resetTs + 1)
                        put("tzOffsetMin", offMin)
                        put("tzId", TimeZone.getDefault().id)
                        put("metricId", metric.optLong("id"))
                        put("metricUid", uid)
                        put("valueText", carried)
                        put("isSummary", false)
                        put("isReset", false)
                        put("isBackfill", false)
                    }
                }
            }
        }
        cleanupTodos(metrics, byMetricUid, now)
        return written
    }

    /** Finished tasks sweep out on their own cadence; no reset row. */
    private fun cleanupTodos(metrics: List<JSONObject>, byMetricUid: Map<String, List<JSONObject>>, now: Long) {
        for (metric in metrics) {
            if (metric.optString("inputType").uppercase() != "TODO") continue
            val cfg = runCatching { JSONObject(metric.optString("config").ifBlank { "{}" }) }
                .getOrDefault(JSONObject())
            val anchor = when (cfg.optString("todoCleanup", "reset")) {
                "daily" -> "04:00"
                "weekly" -> "MON 04:00"
                "monthly" -> "1 04:00"
                else -> continue
            }
            val boundary = periodAnchorMs(anchor, now)
            if (boundary > now) continue
            val latest = byMetricUid[metric.optString("uid")].orEmpty()
                .filter { it.isLive && !it.optBoolean("isSummary") && !it.optBoolean("isReset") }
                .maxByOrNull { it.optLong("timestamp") } ?: continue
            if (latest.optLong("timestamp") >= boundary) continue
            val lines = latest.optString("valueText").lines()
            val hasChecked = lines.any { l ->
                taskLine.matchEntire(l)?.groupValues?.get(2)?.equals("x", ignoreCase = true) == true
            }
            if (!hasChecked) continue
            val cleaned = lines.filter { l ->
                val m = taskLine.matchEntire(l)
                m == null || !m.groupValues[2].equals("x", ignoreCase = true)
            }.joinToString("\n").trim()
            store.newRow(T.ENTRIES) {
                put("timestamp", boundary)
                put("tzOffsetMin", TimeZone.getDefault().getOffset(boundary) / 60_000)
                put("tzId", TimeZone.getDefault().id)
                put("metricId", metric.optLong("id"))
                put("metricUid", metric.optString("uid"))
                put("valueText", cleaned)
                put("isSummary", false)
                put("isReset", false)
                put("isBackfill", false)
            }
        }
    }

    private fun needsResetEntries(type: PanelInputType, cfg: JSONObject): Boolean {
        val mode = effectiveResetMode(cfg, type)
        if (type.isNoteLike) return mode == "fixed" || mode == "rolling"
        return mode == "fixed"
    }

    private fun computeResetTimestamp(cfg: JSONObject, type: PanelInputType, lastUser: JSONObject, now: Long): Long? {
        val lastUserTs = lastUser.optLong("timestamp")
        if (type.isNoteLike && effectiveResetMode(cfg, type) == "rolling") {
            val windowMs = (cfg.optDouble("periodHours", 24.0) * 3_600_000.0).toLong()
            return lastUserTs + windowMs
        }
        val anchor = cfg.optString("periodResetAnchor", "04:00")
        val latestAnchor = periodAnchorMs(anchor, now)
        // BY WALL CLOCK (see PeriodStart): the anchor is a time on the clock
        // the entry was logged under, so the entry's recorded local time is
        // what stands against it — never the bare instant, which a zone
        // change re-files.
        val lastClock = wallClockMs(lastUserTs, lastUser.tzOffsetMinOrNull())
        // The phone's rule verbatim: the row's instant follows the entry it
        // closes, even when a zone change put the new zone's anchor before
        // it (resetInstantFor).
        return if (lastClock < latestAnchor) resetInstantFor(latestAnchor, lastUserTs) else null
    }

    private fun JSONObject.tzOffsetMinOrNull(): Int? =
        if (isNull("tzOffsetMin")) null else optInt("tzOffsetMin")

    /**
     * Withdraw automatic boundaries that SEPARATE NOTHING — the phone's rule,
     * verbatim (ResetMetricsUseCase.retireSpuriousResets): a derived reset row
     * whose immediately preceding user entry already belongs to the period it
     * opens (same derived identity for that entry's wall-clock day) was
     * conjured by a clock set back after the day's entries. Both apps reach
     * the same verdict from the same recorded offsets, so the tombstone
     * converges. A to-do's carry-over row (boundary + 1) goes with it.
     */
    private fun retireSpuriousResets(metricUid: String, type: PanelInputType, anchor: String, live: List<JSONObject>): Set<String> {
        val users = live.filter { !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
            .sortedBy { it.optLong("timestamp") }
        if (users.isEmpty()) return emptySet()
        val retired = mutableSetOf<String>()
        for (r in live) {
            val rUid = r.optString("uid")
            if (!r.optBoolean("isReset") || !SyncStamp.isResetUid(rUid)) continue
            val rTs = r.optLong("timestamp")
            val before = users.lastOrNull { it.optLong("timestamp") < rTs } ?: continue
            val periodOfBefore = wallClockPeriodOf(anchor, before.optLong("timestamp"), before.tzOffsetMinOrNull())
            val uidForThatPeriod = SyncStamp.resetUid(
                metricUid, periodOfBefore, TimeZone.getDefault().getOffset(periodOfBefore) / 60_000,
            )
            if (rUid != uidForThatPeriod) continue
            store.tombstone(T.ENTRIES, rUid); retired += rUid
            if (type == PanelInputType.TODO) {
                users.firstOrNull { it.optLong("timestamp") == rTs + 1 && !SyncStamp.isResetUid(it.optString("uid")) }
                    ?.let { store.tombstone(T.ENTRIES, it.optString("uid")); retired += it.optString("uid") }
            }
        }
        return retired
    }
}
