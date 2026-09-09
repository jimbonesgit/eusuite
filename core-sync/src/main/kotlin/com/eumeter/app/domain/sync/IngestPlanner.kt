package com.eumeter.app.domain.sync

import org.json.JSONObject

/**
 * The pure decision half of ingestion (SYNC_ENGINE_SPEC.md §6): given what
 * the folder holds (snapshot rows + journal rows, any writer) and a light
 * index of the local database, decide per table what to insert, what to
 * LWW-update, and where a pre-uid row must adopt a shared identity. The
 * Room-aware applier (SyncIngestUseCase) executes the plan; this class is
 * JVM-testable with simulated multi-device histories.
 *
 * Rules (§3–§4):
 *  - Foreign rows are keyed by uid; several sources may carry the same uid —
 *    the highest updatedAt version is the candidate.
 *  - Unknown uid → INSERT, unless the row's LEGACY identity key matches a
 *    local row: that is the same logical row from before the uid upgrade
 *    (both sides backfilled different uids) — ADOPT the lexically smaller
 *    uid on both sides, then LWW between the versions.
 *  - Known uid → LWW: strictly newer foreign updatedAt wins the row;
 *    ties and older versions leave the local row standing.
 *  - uid-less foreign rows are not ingested (the snapshot retains them;
 *    after any stage-1 device's first backup the same logical rows exist
 *    WITH uids, and the pre-uid copies converge away in the merge).
 *
 * Pure Kotlin — same portability constraint as [MergeCore].
 */
object IngestPlanner {

    /** Tables ingested, in FK-safe apply order. panel_goal_expr_history is
     *  deliberately absent: its parent (panels) is device-local layout, so a
     *  foreign panelId is unresolvable — it stays export-only. */
    val APPLY_ORDER: List<String> = listOf(
        "surveys",
        "surveyQuestions",
        "metrics",
        "tags",
        "rooms",
        "roomSessions",
        // parentUid/roomUid are uids and travel verbatim — no remap, so the
        // position only has to come after rooms for readability.
        "drawers",
        "surveyResponses",
        "answers",
        "surveyVersions",
        "pulses",
        "notes",
        "hues",
        "audioRecordings",
        "metricEntries",
        "goalExprHistory",
        "annotations",
    )

    /** Light local index row — everything a decision needs, nothing more. */
    data class LocalRow(
        val id: Long,
        val uid: String,
        val updatedAt: Long,
        /** MergeCore.identityKey of the row's legacy fields. */
        val legacyKey: String,
    )

    /** Insert [row] as a new local row under [uid]. */
    data class Insert(val uid: String, val row: JSONObject)

    /** Replace local row [localId]'s content with [row]; store it under [uid]
     *  (differs from the local row's current uid only on adoption). */
    data class Update(val localId: Long, val uid: String, val row: JSONObject)

    /** Local row [localId] keeps its content but takes [uid] as identity —
     *  the local version won LWW against a same-row foreign version that
     *  carried the smaller uid. */
    data class Adopt(val localId: Long, val uid: String)

    data class TablePlan(
        val table: String,
        val inserts: List<Insert>,
        val updates: List<Update>,
        val adoptions: List<Adopt>,
    ) {
        val isEmpty: Boolean get() = inserts.isEmpty() && updates.isEmpty() && adoptions.isEmpty()
    }

    data class Plan(
        val tables: List<TablePlan>,
        /** Highest foreign stamp seen — feed to SyncStamp.observe. */
        val maxForeignStamp: Long,
        /** uid-less foreign rows skipped, per table (diagnostics). */
        val skippedNoUid: Map<String, Int>,
    )

    fun plan(
        foreign: Map<String, List<JSONObject>>,
        local: Map<String, List<LocalRow>>,
    ): Plan {
        var maxStamp = 0L
        val skipped = mutableMapOf<String, Int>()
        val tables = APPLY_ORDER.map { table ->
            val keyFields = MergeCore.MERGE_IDENTITY.getValue(table)
            val localRows = local[table].orEmpty()
            val byUid = localRows.associateBy { it.uid }.filterKeys { it.isNotBlank() }
            val byLegacy = localRows.associateBy { it.legacyKey }

            // Best foreign version per uid across all sources.
            val candidates = HashMap<String, JSONObject>()
            for (row in foreign[table].orEmpty()) {
                val uid = MergeCore.uidOf(row)
                if (uid == null) {
                    skipped[table] = (skipped[table] ?: 0) + 1
                    continue
                }
                maxStamp = maxOf(maxStamp, MergeCore.stampOf(row))
                val cur = candidates[uid]
                if (cur == null || MergeCore.stampOf(row) > MergeCore.stampOf(cur)) {
                    candidates[uid] = row
                }
            }

            val inserts = mutableListOf<Insert>()
            val updates = mutableListOf<Update>()
            val adoptions = mutableListOf<Adopt>()
            val claimedLocalIds = mutableSetOf<Long>()

            for ((uid, row) in candidates) {
                val known = byUid[uid]
                if (known != null) {
                    if (MergeCore.stampOf(row) > known.updatedAt) {
                        updates += Update(known.id, uid, row)
                    }
                    continue
                }
                val legacyMatch = byLegacy[MergeCore.identityKey(row, keyFields)]
                if (legacyMatch != null && legacyMatch.uid != uid && legacyMatch.uid.isNotBlank()) {
                    // Same logical row, two backfilled uids — a TWIN. The
                    // smaller uid is the survivor everywhere.
                    //
                    // The old guard (`legacyMatch.uid !in candidates`) meant
                    // to say "the other side already knows our row as a
                    // separate thing", but in the main folder the snapshot
                    // ALWAYS carries our own rows back to us, so after the
                    // first backup the guard failed for every twin and the
                    // losing uid was INSERTED — a duplicate, minted afresh
                    // on each cycle. A twin is never inserted: the smaller
                    // uid is adopted onto the local row, the larger is
                    // dropped here (the snapshot's retention keeps it, but
                    // no device grows a second row).
                    if (legacyMatch.id in claimedLocalIds) continue
                    claimedLocalIds += legacyMatch.id
                    val adopted = minOf(uid, legacyMatch.uid)
                    // Newer content wins under the surviving uid; otherwise
                    // only the identity moves (when ours is the larger).
                    if (MergeCore.stampOf(row) > legacyMatch.updatedAt) {
                        updates += Update(legacyMatch.id, adopted, row)
                    } else if (adopted != legacyMatch.uid) {
                        adoptions += Adopt(legacyMatch.id, adopted)
                    }
                    continue
                }
                if (legacyMatch != null && legacyMatch.uid.isBlank() && legacyMatch.id !in claimedLocalIds) {
                    // A uid-less local row: give it this uid.
                    claimedLocalIds += legacyMatch.id
                    if (MergeCore.stampOf(row) > legacyMatch.updatedAt) {
                        updates += Update(legacyMatch.id, uid, row)
                    } else {
                        adoptions += Adopt(legacyMatch.id, uid)
                    }
                    continue
                }
                inserts += Insert(uid, row)
            }
            TablePlan(table, inserts, updates, adoptions)
        }
        return Plan(tables, maxStamp, skipped)
    }
}
