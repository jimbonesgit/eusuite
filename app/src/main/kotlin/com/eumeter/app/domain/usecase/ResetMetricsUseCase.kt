package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.effectiveResetMode
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.periodAnchorMs
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.ui.time.isAutomaticResetUid
import com.eumeter.ui.time.resetInstantFor
import com.eumeter.ui.time.wallClockMs
import com.eumeter.ui.time.wallClockPeriodOf
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import javax.inject.Inject

/**
 * Writes automatic reset entries to the database when a metric's period boundary passes.
 * Applies to **all** metric types — BOOLEAN, NUMERIC, INTEGER, STRING, MULTIPLE_CHOICE, and
 * SURVEY — so that "reset period" has uniform meaning regardless of type.
 *
 * - **Fixed period**: a reset entry is written at the anchor timestamp when the most recent
 *   user entry falls before that anchor and no reset entry already covers that boundary.
 * - **Rolling window**: no DB entries are written. Rolling is a pure query-time sliding
 *   window — the boundary is always `now − windowMs` computed in
 *   [ObservePanelsWithLatestEntriesUseCase]. Entries age out silently as time passes.
 *   Only fixed-period metrics receive [MetricEntry.isReset] entries.
 *
 * Not every metric receives reset entries — only those whose display/accumulation mode
 * has a concept of "starting fresh" at a period boundary:
 *
 * - **BOOLEAN `daily-reset`**: reset entry written with `valueBool = false`.
 * - **BOOLEAN `timestamped`**: no reset — each tap is a standalone event.
 * - **BOOLEAN `persist-until-changed`**: no reset — value carries forward.
 * - **NUMERIC/INTEGER `accumulate: true`** (the default): running total must clear at
 *   boundary → reset entry written.
 * - **NUMERIC/INTEGER `accumulate: false, stateMode: reset`**: entry only valid within
 *   the fixed period → reset entry written.
 * - **NUMERIC/INTEGER `accumulate: false`** (default stateMode = persist): shows latest
 *   entry regardless of period boundary → no reset entry.
 * - **STRING / MULTIPLE_CHOICE / SURVEY `stateMode: reset`**: entry only valid within
 *   fixed period → reset entry written (value fields null).
 * - **STRING / MULTIPLE_CHOICE / SURVEY** (default stateMode = persist): no reset.
 *
 * - **NOTE (standing notes)**: log-and-clear — fixed AND rolling both write reset
 *   entries (valueText null), because the editor's current content IS the latest DB
 *   entry; rolling clears once the note goes unedited for the window.
 *
 * All types except NOTE: `periodMode: "rolling"` and `periodMode: "never"` → no reset entries.
 * Rolling window boundaries are computed at read time, not stored as DB entries.
 *
 * Reset entries are excluded from period-total sums and goal evaluation queries.
 * Because they are real DB rows, [ObservePanelsWithLatestEntriesUseCase] picks them up
 * via the normal Room Flow and the home screen updates without any in-memory time tricks.
 *
 * Call [invoke] on app start and periodically (e.g. every minute) from HomeViewModel.
 */
class ResetMetricsUseCase @Inject constructor(
    private val metricRepository: MetricRepository,
    private val metricDao: com.eumeter.app.data.local.dao.MetricDao,
) {

    suspend operator fun invoke() {
        val now      = System.currentTimeMillis()
        val metrics  = metricRepository.observeActive().first()
        val entries  = metricRepository.observeAllEntries().first()
        val byMetric = entries.groupBy { it.metricId }
        // A metric's PORTABLE identity. The local row id is autoincrement
        // and differs on every device, so it can play no part in an
        // identity two devices must agree on.
        val metricUids = metricDao.getAllForBackup().associate { it.id to it.uid }

        for (metric in metrics) {
            val cfg = safeCfg(metric.config)
            if (!needsResetEntries(metric, cfg)) {
                // RESETS WITHDRAWN. This metric no longer resets — either
                // the user turned it off here, or they turned it off on
                // another device and that config has just arrived (metric
                // config is synced and settles by last-writer-wins, so the
                // two devices agree without anyone reconciling it by hand).
                //
                // The boundaries it already wrote are now wrong: they still
                // cut the metric's history into periods it no longer has,
                // so a standing note would keep clearing itself and a total
                // would keep starting over. Withdraw them.
                //
                // Soft-deleted, never hard: a tombstone is what propagates,
                // so the other device stops honouring them too instead of
                // helpfully re-sending them back.
                retireResets(byMetric[metric.id].orEmpty())
                continue
            }

            val fixedAnchor = if (effectiveResetMode(cfg, metric.inputType) == "fixed")
                cfg.optString("periodResetAnchor", "04:00") else null
            val retired = if (fixedAnchor != null)
                retireSpuriousResets(metric, fixedAnchor, metricUids[metric.id], byMetric[metric.id].orEmpty())
            else emptySet()
            val metricEntries  = byMetric[metric.id].orEmpty().filterNot { it.id in retired }
            val lastUserEntry  = metricEntries
                .filter { !it.isSummary && !it.isReset }
                .maxByOrNull { it.timestamp }

            // Nothing has ever been logged — nothing to reset.
            if (lastUserEntry == null) continue

            val lastResetEntry = metricEntries
                .filter { it.isReset }
                .maxByOrNull { it.timestamp }

            val resetTs = computeResetTimestamp(cfg, metric.inputType, lastUserEntry, now)
                ?: continue

            // Reset time hasn't arrived yet.
            if (resetTs > now) continue

            // A reset entry at or after this boundary already exists — skip.
            if (lastResetEntry != null && lastResetEntry.timestamp >= resetTs) continue

            // A BACKFILL DESCRIBES THE PAST — it must never manufacture a
            // present-tense reset. Before a backfill, a metric with no live
            // entries wrote no resets at all (lastUserEntry == null, above);
            // adding "this was true a while ago" then conjured a reset row
            // at today's boundary that read as the metric turning itself
            // off moments after the user said it turned on (Jim). Only
            // an entry actually LOGGED in the flow of time arms the
            // boundary; the next live entry resumes normal resets.
            if (lastUserEntry.isBackfill && lastUserEntry.timestamp < resetTs) continue
            // ...and by WALL CLOCK for a fixed anchor: a backfill logged at
            // 09:00 under another zone's clock is in today's period even if
            // the boundary's instant, recomputed here, sits after it.
            if (fixedAnchor != null && lastUserEntry.isBackfill &&
                wallClockMs(lastUserEntry.timestamp, lastUserEntry.tzOffsetMin) < resetTs) continue

            // ...and the same check by IDENTITY, which is what catches the
            // cross-device case the timestamp test cannot see.
            //
            // Another device's reset for THIS boundary may already have been
            // ingested with a timestamp that is not the newest (a later user
            // entry can sit after it, e.g. the to-do carry-over row, or an
            // edit made before this device caught up). The "latest reset is
            // at or after the boundary" test then reads as "no reset yet"
            // and this device writes a second one. Asking whether this exact
            // reset already exists is the question that actually matters.
            // The offset AT THE BOUNDARY, not "now": the boundary is where
            // the period actually turned over, and asking the zone about
            // that instant also gets DST right — a reset either side of a
            // clock change keeps the calendar date the person lived.
            val boundaryOffsetMin =
                com.eumeter.app.domain.currentTzOffsetMin(resetTs)
            val derivedUid = metricUids[metric.id]
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    com.eumeter.app.domain.sync.SyncStamp
                        .resetUid(it, resetTs, boundaryOffsetMin)
                }
            if (derivedUid != null && metricEntries.any { it.uid == derivedUid }) continue
            // A RETIRED reset (resets switched off, then on again) is a
            // tombstone under this very uid. Minting a second row with the
            // same uid left two local rows for one identity — foreign
            // updates then landed on whichever the export listed last.
            // Bring the tombstone back instead.
            val gone = derivedUid?.let { metricRepository.getEntryByUidIncludingDeleted(it) }
            if (gone != null) {
                metricRepository.restoreEntry(gone.id)
                continue
            }

            // DERIVED IDENTITY (see SyncStamp.resetUid). Every device works
            // out this same boundary from the same settings and writes its
            // own reset row; giving that row an identity derived from the
            // metric and the boundary is what makes those independent
            // writes converge into ONE row instead of multiplying per
            // device. Blank metric uid (pre-sync row) falls back to a
            // random uid — no worse than before, and it converges once the
            // metric itself has an identity.
            val resetUid = derivedUid
            metricRepository.insertEntry(
                MetricEntry(
                    metricId  = metric.id,
                    timestamp = resetTs,
                    uid       = resetUid,
                    // The zone AT THE BOUNDARY, matching the identity above,
                    // so the row's own wall clock reads as the anchor time.
                    tzOffsetMin = boundaryOffsetMin,
                    // Reset value: read from config if the user has set one; otherwise
                    // use the type default (false for BOOLEAN, null for all other types).
                    valueBool    = if (metric.inputType == Metric.InputType.BOOLEAN)
                        cfg.optString("resetValue", "false") == "true"
                    else null,
                    valueNumeric = if (metric.inputType == Metric.InputType.NUMERIC ||
                                       metric.inputType == Metric.InputType.INTEGER)
                        cfg.optString("resetValue", "").toDoubleOrNull()
                    else null,
                    valueText    = if (metric.inputType == Metric.InputType.STRING ||
                                       metric.inputType == Metric.InputType.MULTIPLE_CHOICE)
                        cfg.optString("resetValue", "").ifBlank { null }
                    else null,
                    isReset   = true,
                )
            )
            // TO-DO LISTS: the boundary clears COMPLETED tasks only. The full
            // pre-reset list — ticks included — is already in history; the
            // unchecked tasks (and any non-task lines) carry into the fresh
            // period as a new entry. No manual work, nothing lost.
            if (metric.inputType == Metric.InputType.TODO) {
                val taskLine = Regex("^(\\s*)[-*] \\[( ?|x|X)]\\s?(.*)$")
                // Cleanup "never": the boundary still resets, but finished
                // tasks are the user's to remove — everything carries over.
                val keepChecked = cfg.optString("todoCleanup", "reset") == "never"
                val carried = (lastUserEntry.valueText ?: "").lines()
                    .filter { line ->
                        val m = taskLine.matchEntire(line)
                        keepChecked || m == null || !m.groupValues[2].equals("x", ignoreCase = true)
                    }
                    .joinToString("\n").trim()
                if (carried.isNotBlank()) {
                    metricRepository.insertEntry(
                        MetricEntry(metricId = metric.id, timestamp = resetTs + 1, valueText = carried)
                    )
                }
            }
        }

        cleanupTodos(metrics, byMetric, now)
    }

    /**
     * Withdraw automatic boundaries that SEPARATE NOTHING.
     *
     * A reset row for a period must come after the previous period's last
     * entry. When the user entry immediately before it (by instant) already
     * belongs to the very period the row opens — same metric, same
     * wall-clock day, so the same derived identity — the row is a boundary
     * conjured by a clock that was set back after the morning's entries (the
     * instant test this code used before the wall-clock rule). It hides a
     * true switch as off, breaks sub-period counts, and once synced does so
     * on every device. Every device computes the same verdict from the same
     * recorded offsets, so the tombstone converges rather than ping-pongs.
     *
     * A to-do list's carry-over row (written at boundary + 1 with the ticked
     * tasks dropped) goes with its boundary; the full list is still the
     * newest real entry before it.
     */
    private suspend fun retireSpuriousResets(
        metric : Metric,
        anchor : String,
        metricUid: String?,
        entries: List<MetricEntry>,
    ): Set<Long> {
        val uid = metricUid?.takeIf { it.isNotBlank() } ?: return emptySet()
        val users = entries.filter { !it.isReset && !it.isSummary }.sortedBy { it.timestamp }
        if (users.isEmpty()) return emptySet()
        val retired = mutableSetOf<Long>()
        for (r in entries) {
            if (!r.isReset || !isAutomaticResetUid(r.uid)) continue
            val before = users.lastOrNull { it.timestamp < r.timestamp } ?: continue
            val periodOfBefore = wallClockPeriodOf(anchor, before.timestamp, before.tzOffsetMin)
            val uidForThatPeriod = SyncStamp.resetUid(
                uid, periodOfBefore, com.eumeter.app.domain.currentTzOffsetMin(periodOfBefore),
            )
            if (r.uid != uidForThatPeriod) continue
            runCatching { metricRepository.deleteEntry(r) }.onSuccess { retired += r.id }
            if (metric.inputType == Metric.InputType.TODO) {
                users.firstOrNull { it.timestamp == r.timestamp + 1 && !isAutomaticResetUid(it.uid) }
                    ?.let { carried ->
                        runCatching { metricRepository.deleteEntry(carried) }.onSuccess { retired += carried.id }
                    }
            }
        }
        return retired
    }

    /**
     * Withdraw automatic reset boundaries a metric no longer has.
     *
     * Only AUTOMATIC ones: a row whose uid was derived by
     * [SyncStamp.resetUid] is a boundary this code wrote, so this code may
     * take it back. A reset row with an ordinary uid was written by
     * something else — the note editor's "submit", which logs the note and
     * clears it deliberately — and that is a user's act, not a setting.
     * Deleting those would erase a real event.
     */
    private suspend fun retireResets(entries: List<MetricEntry>) {
        entries.asSequence()
            .filter { it.isReset }
            .filter { e ->
                e.uid?.let { com.eumeter.app.domain.sync.SyncStamp.isResetUid(it) } == true
            }
            .forEach { runCatching { metricRepository.deleteEntry(it) } }
    }

    /**
     * TO-DO CLEANUP CADENCE — independent of resets: finished tasks sweep
     * themselves out on their own schedule (config todoCleanup daily/weekly/
     * monthly). NO reset row is written — illumination and period semantics
     * are untouched; the sweep is just a new version with checked lines
     * removed, so history keeps the full ticked list. Fires at the first
     * boundary after the last edit; the cleaned row lands AT the boundary,
     * so it can never fire twice for one boundary.
     */
    private suspend fun cleanupTodos(
        metrics : List<Metric>,
        byMetric: Map<Long, List<MetricEntry>>,
        now     : Long,
    ) {
        val taskLine = Regex("^(\\s*)[-*] \\[( ?|x|X)]\\s?(.*)$")
        for (metric in metrics) {
            if (metric.inputType != Metric.InputType.TODO) continue
            val cfg = safeCfg(metric.config)
            val anchor = when (cfg.optString("todoCleanup", "reset")) {
                "daily"   -> "04:00"
                "weekly"  -> "MON 04:00"
                "monthly" -> "1 04:00"
                else      -> continue
            }
            val boundary = periodAnchorMs(anchor, now)
            if (boundary > now) continue
            val latest = (byMetric[metric.id] ?: emptyList())
                .filter { !it.isSummary && !it.isReset }
                .maxByOrNull { it.timestamp } ?: continue
            if (latest.timestamp >= boundary) continue
            val lines = (latest.valueText ?: "").lines()
            val hasChecked = lines.any { l ->
                taskLine.matchEntire(l)?.groupValues?.get(2)?.equals("x", ignoreCase = true) == true
            }
            if (!hasChecked) continue
            val cleaned = lines.filter { l ->
                val m = taskLine.matchEntire(l)
                m == null || !m.groupValues[2].equals("x", ignoreCase = true)
            }.joinToString("\n").trim()
            metricRepository.insertEntry(
                MetricEntry(metricId = metric.id, timestamp = boundary, valueText = cleaned)
            )
        }
    }

    // ── Eligibility ──────────────────────────────────────────────────────────

    /**
     * Only fixed-period metrics get DB reset entries. Rolling window boundaries
     * are computed at read time — no DB write is ever needed for rolling metrics.
     * See docs/METRIC_ENTRY_SEMANTICS.md §8.
     */
    private fun needsResetEntries(metric: Metric, cfg: JSONObject): Boolean {
        val mode = effectiveResetMode(cfg, metric.inputType)
        // Standing notes (NOTE) log-and-clear on BOTH fixed and rolling
        // boundaries: the note's "current value" is the latest DB entry that
        // the editor loads, so a rolling clear needs a real reset row too —
        // there is no query-time window that could hide stale content.
        if (metric.inputType.isNoteLike) return mode == "fixed" || mode == "rolling"
        return mode == "fixed"
    }

    // ── Reset timestamp computation ───────────────────────────────────────────

    /**
     * Returns the timestamp at which a reset entry should be written, or null if
     * the user's last entry is already within the current period (no reset needed).
     */
    private fun computeResetTimestamp(
        cfg          : JSONObject,
        inputType    : Metric.InputType,
        lastUserEntry: MetricEntry,
        now          : Long,
    ): Long? {
        // NOTE rolling: clear once the note has gone unedited for the window.
        if (inputType.isNoteLike &&
            effectiveResetMode(cfg, inputType) == "rolling"
        ) {
            val windowMs = (cfg.optDouble("periodHours", 24.0) * 3_600_000.0).toLong()
            return lastUserEntry.timestamp + windowMs
        }
        // Otherwise only "fixed" reaches here — rolling is excluded before this point.
        val anchor       = cfg.optString("periodResetAnchor", "04:00")
        val latestAnchor = periodAnchorMs(anchor, now)
        // Only reset if the last user entry predates the current period start
        // — BY WALL CLOCK (see PeriodStart). The entry was logged under the
        // clock of wherever the person was; "04:00" is a time on that clock.
        // Comparing instants instead is what made a phone set six hours back
        // after a morning of logging decide the morning was yesterday, write
        // a boundary after it, and show every switch off.
        val lastClock = wallClockMs(lastUserEntry.timestamp, lastUserEntry.tzOffsetMin)
        // The row's INSTANT must follow the entry it closes. A zone change
        // that crossed the anchor can put "today's 04:00" (in the new zone)
        // before the entry; the boundary then lands just after the entry
        // instead — see resetInstantFor.
        return if (lastClock < latestAnchor) resetInstantFor(latestAnchor, lastUserEntry.timestamp) else null
    }

    private fun safeCfg(config: String?): JSONObject =
        try { JSONObject(config ?: "{}") } catch (_: Exception) { JSONObject() }
}
