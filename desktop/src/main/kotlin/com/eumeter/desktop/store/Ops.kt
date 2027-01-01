package com.eumeter.desktop.store

import com.eumeter.ui.model.isSingleReminder
import com.eumeter.ui.model.withSingleReminderNamed

import com.eumeter.desktop.model.T
import com.eumeter.ui.model.toConfigJson
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.model.nowTz
import org.json.JSONObject

/**
 * Capture and edit operations — the desktop's equivalents of the Android
 * use-case layer, producing rows in the exact export shape (uid twins
 * included, so the phone's ingestion never has to guess a reference).
 */
object Ops {

    /**
     * SESSION LINK — the phone's rule (LogMetricEntryUseCase): anything
     * recorded live while a room has a session running BELONGS to that
     * session, by explicit id, never by a time-window join. On the desktop
     * a room-mode store IS that room's record, so "metric belongs to the
     * room" is true by construction; only "is a session running" remains.
     * Written as the portable `sessionUid` twin — the numeric sessionId is a
     * per-device autoincrement the phone resolves on ingest.
     */
    private fun JSONObject.stampSession(store: DesktopStore): JSONObject {
        if (!store.roomMode) return this
        val running = activeSession(store) ?: return this
        val uid = running.optString("uid").takeIf { it.isNotBlank() } ?: return this
        put("sessionUid", uid)
        // recording ends a pause (the phone's MySessions.recorded; core-sync SessionPauses.endedByRecording)
        val now = System.currentTimeMillis()
        running.lngOrNull("pauseStartedAt")?.takeIf { com.eumeter.app.domain.sync.SessionPauses.endedByRecording(it, now) }
            ?.let { at -> store.editRow(T.SESSIONS, uid) { pauseClosed(this, at, now) } }
        return this
    }

    /**
     * The session a new version of a note belongs to (the phone's LogMetricEntryUseCase.resolveSessionNow): the
     * running one, else the one the version it changes was written in (core-sync SessionLink.ofEdit). A note left
     * open when its session ended saved the rest of the writing with no session.
     */
    private fun JSONObject.stampNoteSession(store: DesktopStore, parents: List<String>, metricUid: String): JSONObject {
        stampSession(store)
        if (!store.roomMode || has("sessionUid")) return this
        val edited = store.entriesOf(metricUid).filter { it.optString("uid") in parents && it.strOrNull("sessionUid") != null }
            .maxByOrNull { it.timestampMs }?.strOrNull("sessionUid") ?: return this
        val session = store.row(T.SESSIONS, edited)?.takeIf { it.isLive } ?: return this
        val clears = runCatching {
            JSONObject(store.row(T.ROOMS, store.roomUid)?.strOrNull("config") ?: "{}").optBoolean("sessionCleanSlate", true)
        }.getOrDefault(true)
        com.eumeter.app.domain.sync.SessionLink.ofEdit(null, edited, session.lngOrNull("endedAt") != null, clears)?.let { put("sessionUid", it) }
        return this
    }

    private fun JSONObject.stampCapture(): JSONObject {
        val (offMin, zone) = nowTz()
        put("timestamp", System.currentTimeMillis())
        put("tzOffsetMin", offMin)
        put("tzId", zone)
        return this
    }

    fun logPulse(store: DesktopStore, score: Int, note: String?, tags: String?): JSONObject =
        store.newRow(T.PULSES) {
            stampCapture()
            stampSession(store)
            put("score", score.coerceIn(1, 100))
            if (!note.isNullOrBlank()) put("note", note.trim())
            if (!tags.isNullOrBlank()) put("tags", tags.trim())
            put("inRoomOnly", false)
        }

    // ── Room sessions ───────────────────────────────────────────────────
    // A session is one visit: enter, record, save-and-end. Nothing records
    // into a room until one is running, which is the whole point of the
    // gate — so the desktop having no way to start one meant a room could
    // be entered but never used.

    /** Every running (or paused) session of the room — several people may run their own at once. */
    fun openSessions(store: DesktopStore): List<JSONObject> =
        store.rows(T.SESSIONS).filter { it.isLive && it.isNull("endedAt") }

    /**
     * The person's OWN running session in the room, if any — what this
     * computer acts on (controls, stamps, the gate). Another person's
     * session is never returned: it is view only (Jim, 2026-11-20).
     */
    fun activeSession(store: DesktopStore): JSONObject? =
        com.eumeter.ui.room.SessionsAcross.mine(openSessions(store), { SessionsHere.whoseIn(store, it) },
            { it.lngOrNull("pauseStartedAt") != null }, { it.optLong("startedAt") })

    /** Other people's sessions running in the room now, oldest first: shown, never touched. */
    fun othersSessions(store: DesktopStore): List<JSONObject> =
        openSessions(store).filter { !com.eumeter.ui.room.SessionsAcross.canControl(SessionsHere.whoseIn(store, it)) }
            .sortedBy { it.optLong("startedAt") }

    /** May this computer pause, end or discard [session]? Never another person's. */
    fun mayControl(store: DesktopStore, session: JSONObject): Boolean =
        com.eumeter.ui.room.SessionsAcross.canControl(SessionsHere.whoseIn(store, session))

    /**
     * [startResponse] is the room's START SURVEY response for this sitting,
     * linked the phone's way: `startSurveyResponseUid` on the row (what
     * RoomScope closes over, so the response travels with the room) plus
     * the `startSurveyResponseId` key in paramsJson, which the phone's
     * ingest rewrites to its own local id.
     *
     * One at a time, as on the phone: with the person's own session already running here (a second click, one that
     * has just arrived from the phone), that one is returned and nothing is made.
     */
    fun startSession(store: DesktopStore, roomUid: String, startResponse: JSONObject? = null, paramsJson: String? = null): JSONObject = store.atomically {
        activeSession(store)?.let { return@atomically it }
        writeCleanSlate(store)
        store.newRow(T.SESSIONS) {
            val (offMin, zone) = nowTz()
            put("roomUid", roomUid)
            put("startedAt", System.currentTimeMillis())
            put("pausedAccumMs", 0L)
            put("tzOffsetMin", offMin)
            put("tzId", zone)
            if (startResponse != null) {
                put("paramsJson", JSONObject().put("startSurveyId", startResponse.optLong("surveyId")).put("startSurveyResponseId", startResponse.optLong("id")).toString())
                put("startSurveyResponseUid", startResponse.optString("uid"))
            } else if (paramsJson != null) put("paramsJson", paramsJson)
        }.also {
            // Started here = followed here (docs/SESSIONS_ACROSS_DEVICES.md).
            runCatching { Prefs.followSession(it.optString("uid")) }
        }
    }

    /**
     * THE BLANK DESK at a session's start and end, the phone's writeCleanSlateResets by the same rule (core-sync
     * CleanSlate): one reset row for each thing with a tile in the room. Only where the act happens, so the two
     * devices never write it twice. While another person's session runs here the desk is theirs too: left alone.
     */
    private fun writeCleanSlate(store: DesktopStore) {
        if (!store.roomMode) return
        val slate = com.eumeter.app.domain.sync.CleanSlate
        if (!slate.on(store.row(T.ROOMS, store.roomUid)?.strOrNull("config")) || othersSessions(store).isNotEmpty()) return
        // on a tile in any device's arrangement of the room; a window out of the room shows what this record has not
        val tiled = store.rows("roomLayouts").filter { it.optString("roomUid") == store.roomUid }.flatMap { l ->
            l.optJSONArray("panelMetrics")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("metricUid") } }.orEmpty()
        }.toSet()
        val now = System.currentTimeMillis()
        val (offMin, zone) = nowTz()
        for (m in store.rows(T.METRICS)) {
            val type = m.optString("inputType")
            if (!m.isLive || m.optBoolean("isArchived") || m.optString("uid") !in tiled || !slate.clears(type)) continue
            store.newRow(T.ENTRIES) {
                // never in the same millisecond as what it closes: that would be filed after it (submitStandingNote)
                put("timestamp", if (store.entriesOf(m.optString("uid")).any { it.timestampMs == now }) now + 1 else now)
                put("tzOffsetMin", offMin); put("tzId", zone)
                put("metricId", m.optLong("id")); put("metricUid", m.optString("uid"))
                put("isSummary", false); put("isReset", true); put("isBackfill", false)
                slate.valueBool(type)?.let { put("valueBool", it) }
            }
        }
    }

    /**
     * Start with the room's start survey answered: ONE response row (at
     * [answeredAt], the time it was filled in — earlier than now when it
     * was prepared ahead), then the session linked to it. Nothing is
     * written when a session is already running.
     */
    fun startSessionWithSurvey(
        store: DesktopStore,
        roomUid: String,
        surveyRow: JSONObject,
        answers: List<com.eumeter.ui.survey.SurveyAnswer>,
        answeredAt: Long = System.currentTimeMillis(),
    ): JSONObject? {
        if (activeSession(store) != null) return null
        val questionUidOf = store.rows(T.QUESTIONS)
            .filter { it.optString("surveyUid") == surveyRow.optString("uid") }
            .associate { it.optLong("id") to it.optString("uid") }
        val response = SurveyOps.submitResponse(
            store = store,
            survey = surveyRow,
            answers = answers,
            questionUidOf = questionUidOf,
            completedAt = answeredAt,
        )
        return startSession(store, roomUid, response)
    }

    fun pauseSession(store: DesktopStore, session: JSONObject) {
        if (!mayControl(store, session)) return
        store.editRow(T.SESSIONS, session.optString("uid")) {
            // already paused (from the phone, a moment ago) or ended: that stands
            if (lngOrNull("pauseStartedAt") == null && lngOrNull("endedAt") == null) put("pauseStartedAt", System.currentTimeMillis())
        }
    }

    /**
     * The pause is read from the row AS IT STANDS when the write is made,
     * never from [session]: that is what a screen was holding, and a sync
     * may have brought pauses (or a resume) since. Written from the held
     * row, the total and the pauses of the held row replaced the newer ones.
     */
    fun resumeSession(store: DesktopStore, session: JSONObject) {
        if (!mayControl(store, session)) return
        store.atomically {
            val startedPause = store.row(T.SESSIONS, session.optString("uid"))?.lngOrNull("pauseStartedAt") ?: return@atomically
            store.editRow(T.SESSIONS, session.optString("uid")) { pauseClosed(this, startedPause, System.currentTimeMillis()) }
        }
    }

    /**
     * Save and end. Paused time still running is folded in first, so the
     * recorded duration counts only what the session was actually awake for.
     */
    fun endSession(store: DesktopStore, session: JSONObject, /** Off where the room itself goes or gives sessions up: nothing is left to clear it for. */ clear: Boolean = true): Unit = store.atomically {
        if (!mayControl(store, session)) return@atomically
        // ended on the other device a moment ago: its end stands
        if (store.row(T.SESSIONS, session.optString("uid"))?.lngOrNull("endedAt") != null) return@atomically
        val now = System.currentTimeMillis()
        store.editRow(T.SESSIONS, session.optString("uid")) {
            put("endedAt", now)
            lngOrNull("pauseStartedAt")?.let { pauseClosed(this, it, now) }
        }
        if (clear) writeCleanSlate(store)
    }

    /** The running pause closed in [row]: folded into the total and written down with its times
     *  (core-sync SessionPauses), as the phone's RoomSessionEntity.pauseClosed does. */
    private fun pauseClosed(row: JSONObject, start: Long, end: Long) {
        row.put("pauseStartedAt", JSONObject.NULL)
        val (total, pauses) = com.eumeter.app.domain.sync.SessionPauses.close(row.optLong("pausedAccumMs"), row.strOrNull("pauses"), start, end)
        row.put("pausedAccumMs", total)
        if (pauses != null) row.put("pauses", pauses)
    }

    /** Throw the visit away: it was not a data point. Ended as well as gone, and the desk left clean, as on the phone. */
    fun discardSession(store: DesktopStore, session: JSONObject): Unit = store.atomically {
        if (!mayControl(store, session)) return@atomically
        val now = System.currentTimeMillis()
        store.editRow(T.SESSIONS, session.optString("uid")) {
            if (isNull("endedAt")) put("endedAt", now)
            lngOrNull("pauseStartedAt")?.let { pauseClosed(this, it, now) }
            put("deletedAt", now)
        }
        writeCleanSlate(store)
    }

    /**
     * Create a metric.
     *
     * Written in the export's own shape so the phone ingests it as one of
     * its own — including the lifecycle CREATED entry, which is what makes
     * it appear in the log's metric-events stream rather than simply
     * existing with no history.
     *
     * Deliberately minimal: a name and a type. Goals, colours, periods and
     * the rest are configured where they are understood — on the phone, or
     * later here — and inventing a desktop-only creation wizard would be a
     * second way to make a metric that could drift from the first.
     */
    fun createMetric(
        store: DesktopStore,
        name: String,
        inputType: String,
        unit: String? = null,
    ): JSONObject = store.newRow(T.METRICS) {
        val now = System.currentTimeMillis()
        put("name", name.trim())
        put("inputType", inputType)
        if (!unit.isNullOrBlank()) put("unit", unit.trim())
        put("config", "{}")
        put("isArchived", false)
        put("createdAt", now)
        put("editLockMode", "GRACE_WINDOW")
        put("editGraceMinutes", 5)
        put(
            "lifecycleLog",
            org.json.JSONArray().put(
                JSONObject().put("event", "CREATED").put("timestamp", now),
            ).toString(),
        )
    }

    /** A single word, caught as it came — its own note type, not a short note. */
    /**
     * Create or update a metric from the SHARED editor form.
     *
     * The form is the same one the phone's editor binds to and the config it
     * produces comes from the same codec (:ui-core MetricForm), so a metric
     * defined here is indistinguishable from one defined there — which is the
     * whole point: two editors, one definition of what a metric is.
     *
     * Retyping is recorded in the lifecycle log rather than done silently: a
     * metric that changed what it measures has a history worth seeing, and the
     * log is where the phone shows it.
     */
    fun saveMetricForm(
        store: DesktopStore,
        form: com.eumeter.ui.model.MetricForm,
        existing: JSONObject? = null,
    ): JSONObject {
        val now = System.currentTimeMillis()
        // A SINGLE REMINDER IS NAMED BY ITS WORDS (or its time, when it has
        // none), deduped — never typed twice (Jim, 2026-10-01).
        val form = if (form.isSingleReminder) form.withSingleReminderNamed() else form
        val storedType = form.storedInputType.name
        // SETTINGS ARE NOT THE MANAGER: a reminder manager's set is whatever
        // the row holds NOW, never this form's snapshot (see
        // configKeepingStoredReminders).
        val config = com.eumeter.ui.time.configKeepingStoredReminders(
            form.toConfigJson(), existing?.optString("config"),
        )
        // An alarm left unnamed is called after its time, deduped —
        // "just an alarm at that time" (Jim).
        val name = when {
            form.inputType == com.eumeter.ui.model.PanelInputType.ALARM && form.name.isBlank() -> freeMetricName(
                store,
                com.eumeter.ui.time.alarmAutoName(com.eumeter.ui.util.firstAlarmTime(form.alarmItems)),
                exceptUid = existing?.optString("uid"),
            )
            // Nor does a timer need a name: left blank it is "Timer".
            form.inputType == com.eumeter.ui.model.PanelInputType.TIMER &&
                (form.name.isBlank() || com.eumeter.ui.time.isAutoTimerName(form.name)) -> freeMetricName(
                store,
                com.eumeter.ui.time.timerAutoName(form.timerMode),
                exceptUid = existing?.optString("uid"),
            )
            form.isSingleReminder -> freeMetricName(store, form.name, exceptUid = existing?.optString("uid"))
            else -> form.name.trim()
        }

        fun JSONObject.applyForm() {
            put("name", name)
            put("inputType", storedType)
            put("config", config)
            if (form.unit.isBlank()) remove("unit") else put("unit", form.unit.trim())
            if (form.icon.isBlank()) remove("icon") else put("icon", form.icon.trim())
            if (form.completeColorHex.isBlank()) remove("completeColorHex")
            else put("completeColorHex", form.completeColorHex.trim())
            if (form.incompleteColorHex.isBlank()) remove("incompleteColorHex")
            else put("incompleteColorHex", form.incompleteColorHex.trim())
            if (form.description.isBlank()) remove("description")
            else put("description", form.description.trim())
            if (form.groupTag.isBlank()) remove("groupTag") else put("groupTag", form.groupTag.trim())
            if (form.tags.isBlank()) remove("tags") else put("tags", form.tags.trim())
            if (form.surveyId > 0) put("surveyId", form.surveyId) else remove("surveyId")
            // The phone's rule: standing notes and to-do lists are always
            // editable — that is the point of a standing note.
            val noteLike = form.inputType == com.eumeter.ui.model.PanelInputType.NOTE ||
                form.inputType == com.eumeter.ui.model.PanelInputType.TODO
            put("editLockMode", if (noteLike) "ALWAYS_EDITABLE" else form.editLockMode)
            put("editGraceMinutes", form.editGraceMinutes.toIntOrNull() ?: 5)
        }

        if (existing == null) {
            val created = store.newRow(T.METRICS) {
                applyForm()
                put("isArchived", false)
                put("createdAt", now)
                put(
                    "lifecycleLog",
                    org.json.JSONArray().put(
                        JSONObject().put("event", "CREATED").put("timestamp", now),
                    ).toString(),
                )
            }
            recordGoalExprChange(store, created, null, config, now)
            return created
        }

        val uid = existing.optString("uid")
        val wasType = existing.optString("inputType")
        store.editRow(T.METRICS, uid) {
            if (wasType.isNotBlank() && wasType != storedType) {
                val log = runCatching {
                    org.json.JSONArray(existing.optString("lifecycleLog").ifBlank { "[]" })
                }.getOrDefault(org.json.JSONArray())
                log.put(
                    JSONObject()
                        .put("event", "RETYPED").put("timestamp", now)
                        .put("from", wasType).put("to", storedType),
                )
                put("lifecycleLog", log.toString())
            }
            applyForm()
        }
        val saved = store.row(T.METRICS, uid) ?: existing
        recordGoalExprChange(store, saved, existing.optString("config"), config, now)
        return saved
    }

    /** [base] if no other live metric is called that, else "base (2)",
     *  "base (3)", … — the automatic name of an unnamed alarm. */
    fun freeMetricName(store: DesktopStore, base: String, exceptUid: String? = null): String {
        val taken = store.rows(T.METRICS)
            .filter { it.isLive && it.optString("uid") != exceptUid }
            .map { it.optString("name").trim().lowercase() }
            .toSet()
        val b = base.trim()
        if (b.lowercase() !in taken) return b
        var n = 2
        while ("$b ($n)".lowercase() in taken) n++
        return "$b ($n)"
    }

    /** The `goalExpr` object of a config blob, as text, or null when there
     *  is none. Matches the phone's goalExprJsonFrom exactly — the two must
     *  agree on what counts as "the goal changed". */
    private fun goalExprJsonOf(config: String?): String? = runCatching {
        JSONObject(config ?: return null).optJSONObject("goalExpr")?.toString()
    }.getOrNull()

    /**
     * Writes a goalExprHistory row when a goal is introduced or changed —
     * the phone's rule (MetricRepositoryImpl), applied to the same table.
     *
     * A goal REMOVED writes nothing, deliberately: the phone doesn't either,
     * and inventing a desktop-only "goal cleared" row would make the two
     * records disagree about a history neither of them reads yet.
     */
    private fun recordGoalExprChange(
        store: DesktopStore,
        metric: JSONObject,
        oldConfig: String?,
        newConfig: String?,
        now: Long,
    ) {
        val newExpr = goalExprJsonOf(newConfig) ?: return
        if (newExpr == goalExprJsonOf(oldConfig)) return
        val metricUid = metric.optString("uid")
        store.newRow(T.GOAL_HISTORY) {
            put("metricId", metric.optLong("id"))
            // The uid twin is what survives a reinstall — ids are local and
            // the phone re-resolves the parent through this field.
            if (metricUid.isNotBlank()) put("metricUid", metricUid)
            put("exprJson", newExpr)
            put("effectiveFrom", now)
        }
    }

    /**
     * Permanent delete — the phone's MetricRepository.deleteMetric: the
     * metric and ALL its entries go (tombstoned, so the deletion travels),
     * and every panel that showed it leaves the grid.
     */
    fun deleteMetricPermanently(store: DesktopStore, metric: JSONObject) {
        val uid = metric.optString("uid")
        val id = metric.optLong("id")
        store.rows(T.ENTRIES)
            .filter { it.isLive && (it.optString("metricUid") == uid || (uid.isBlank() && it.optLong("metricId") == id)) }
            .forEach { store.tombstone(T.ENTRIES, it.optString("uid")) }
        val linkArr = store.ownLayoutOrRoom()?.optJSONArray("panelMetrics")
        val links: List<JSONObject> = linkArr?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        }.orEmpty()
        val panelRows = PanelOps.panelsOf(store.ownLayoutOrRoom())
        links.filter { it.optString("metricUid") == uid }.map { it.optLong("panelId") }.distinct()
            .forEach { pid ->
                // A compound keeps its other metrics; a lone panel goes — a
                // DRAWER stays, empty (DrawerPanel).
                val others = links.filter { it.optLong("panelId") == pid && it.optString("metricUid") != uid }
                val isDrawer = panelRows.firstOrNull { it.optLong("id") == pid }
                    ?.let { com.eumeter.ui.model.DrawerPanel.isDrawer(it.optString("displayConfig")) } ?: false
                if (others.isEmpty() && !isDrawer) PanelOps.removePanel(store, pid)
                else PanelOps.setMetrics(
                    store, pid, others.map { it.optString("metricUid") },
                    others.associate { it.optString("metricUid") to it.optLong("metricId") },
                )
            }
        store.tombstone(T.METRICS, uid)
    }

    /**
     * Takes a metric off this device's grid: a lone panel goes, a compound
     * keeps its other metrics, a drawer stays empty (DrawerPanel). What
     * deleting and archiving both do to the layout.
     */
    fun removePanelsOf(store: DesktopStore, uid: String) {
        val linkArr = store.ownLayoutOrRoom()?.optJSONArray("panelMetrics")
        val links: List<JSONObject> = linkArr?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        }.orEmpty()
        val panelRows = PanelOps.panelsOf(store.ownLayoutOrRoom())
        links.filter { it.optString("metricUid") == uid }.map { it.optLong("panelId") }.distinct()
            .forEach { pid ->
                val others = links.filter { it.optLong("panelId") == pid && it.optString("metricUid") != uid }
                val isDrawer = panelRows.firstOrNull { it.optLong("id") == pid }
                    ?.let { com.eumeter.ui.model.DrawerPanel.isDrawer(it.optString("displayConfig")) } ?: false
                if (others.isEmpty() && !isDrawer) PanelOps.removePanel(store, pid)
                else PanelOps.setMetrics(
                    store, pid, others.map { it.optString("metricUid") },
                    others.associate { it.optString("metricUid") to it.optLong("metricId") },
                )
            }
    }

    /** Archive / unarchive, logged in the metric's own lifecycle. */
    fun setMetricArchived(store: DesktopStore, metric: JSONObject, archived: Boolean) {
        val now = System.currentTimeMillis()
        store.editRow(T.METRICS, metric.optString("uid")) {
            put("isArchived", archived)
            val log = runCatching {
                org.json.JSONArray(metric.optString("lifecycleLog").ifBlank { "[]" })
            }.getOrDefault(org.json.JSONArray())
            log.put(
                JSONObject()
                    .put("event", if (archived) "ARCHIVED" else "UNARCHIVED")
                    .put("timestamp", now),
            )
            put("lifecycleLog", log.toString())
        }
    }

    fun addWordNote(store: DesktopStore, word: String, tags: String?): JSONObject =
        store.newRow(T.NOTES) {
            stampCapture()
            stampSession(store)
            put("text", word.trim())
            put("type", "WORD")
            if (!tags.isNullOrBlank()) put("tags", tags.trim())
            put("inRoomOnly", false)
        }

    /**
     * A recording that already exists in the folder's `audio/` directory.
     *
     * [fileName] is the bare name; the row stores `audio/<name>` exactly as
     * BACKUP_SPEC requires, so the JSON stays self-contained and the phone
     * resolves the file without guessing.
     */
    fun addAudio(
        store: DesktopStore,
        fileName: String,
        durationMs: Long,
        text: String?,
        tags: String?,
        /** When it was recorded; null = now. An imported recording keeps its
         *  own moment, with the offset the zone had then. */
        timestamp: Long? = null,
    ): JSONObject = store.newRow(T.AUDIO) {
        stampCapture()
        if (timestamp == null) stampSession(store)
        if (timestamp != null) {
            val zone = java.util.TimeZone.getDefault()
            put("timestamp", timestamp)
            put("tzOffsetMin", zone.getOffset(timestamp) / 60_000)
            put("tzId", zone.id)
        }
        put("audioFile", "audio/$fileName")
        put("durationMs", durationMs)
        if (!text.isNullOrBlank()) put("text", text.trim())
        if (!tags.isNullOrBlank()) put("tags", tags.trim())
        put("inRoomOnly", false)
    }

    /** A colour capture. [colorArgb] is the packed ARGB the phone stores. */
    fun logHue(store: DesktopStore, colorArgb: Int, tags: String?): JSONObject =
        store.newRow(T.HUES) {
            stampCapture()
            stampSession(store)
            put("colorArgb", colorArgb)
            if (!tags.isNullOrBlank()) put("tags", tags.trim())
            put("inRoomOnly", false)
        }

    fun addQuickNote(store: DesktopStore, text: String, tags: String?): JSONObject =
        store.newRow(T.NOTES) {
            stampCapture()
            stampSession(store)
            put("text", text)
            put("type", "FREE_NOTE")
            if (!tags.isNullOrBlank()) put("tags", tags.trim())
            put("inRoomOnly", false)
        }

    /** One metric entry, exactly one value field set. */
    fun logEntry(
        store: DesktopStore,
        metric: JSONObject,
        valueNumeric: Double? = null,
        valueInt: Long? = null,
        valueBool: Boolean? = null,
        valueText: String? = null,
        note: String? = null,
        /** Past moment for a backfilled entry; null = now (the default,
         *  and the only path every live capture takes). */
        timestamp: Long? = null,
        isBackfill: Boolean = false,
        /** A DERIVED uid (a routine's firing, SyncStamp.routineFireUid): two
         *  devices writing the same occurrence write the same row. Null = new. */
        uid: String? = null,
    ): JSONObject = store.newRow(T.ENTRIES) {
        logEntryFields(store, metric, valueNumeric, valueInt, valueBool, valueText, note, timestamp, isBackfill, uid)
    }.also { row ->
        // "When something is recorded" (routines, R3): told once the row is in. Never throws.
        DesktopRoutineEvents.tell(DesktopRoutineEvents.Event.Recorded(
            store, metric.optString("uid"), row.optString("uid"), row.optLong("timestamp"), isBackfill,
        ))
    }

    private fun JSONObject.logEntryFields(
        store: DesktopStore, metric: JSONObject,
        valueNumeric: Double?, valueInt: Long?, valueBool: Boolean?, valueText: String?,
        note: String?, timestamp: Long?, isBackfill: Boolean, uid: String?,
    ) {
        stampCapture()
        uid?.let { put("uid", it) }
        timestamp?.let { put("timestamp", it) }
        put("metricId", metric.optLong("id"))
        put("metricUid", metric.optString("uid"))
        if (!isBackfill) stampSession(store)      // a past entry describes the past, not this sitting (the phone's rule)
        valueNumeric?.let { put("valueNumeric", it) }
        valueInt?.let { put("valueInt", it) }
        valueBool?.let { put("valueBool", it) }
        valueText?.let { put("valueText", it) }
        if (!note.isNullOrBlank()) put("note", note.trim())
        put("isSummary", false)
        put("isReset", false)
        put("isBackfill", isBackfill)
    }

    /** Standing-note edit = APPEND a new version row (never rewrite history —
     *  the same append-only rule as the Obsidian write-back design).
     *  [parents] = the version(s) this text descends from — the loaded head
     *  plus any fork versions shown; listing a fork as a parent marks it
     *  reviewed (VersionGraph merge node). */
    fun appendStandingVersion(
        store: DesktopStore,
        metric: JSONObject,
        text: String,
        parents: List<String> = emptyList(),
        /** The entry's own title, logged with the version that carries it. */
        note: String? = null,
        /** The period's TAGS, riding every version exactly as on the phone
         *  (NoteEditorViewModel._periodTags). Dropped here, a desktop save
         *  silently stripped the tags off the note's newest version. */
        tags: String? = null,
    ): JSONObject {
        // AN IDENTICAL SAVE IS A NO-OP. Two presses of a Save button that
        // gave no feedback wrote two IDENTICAL versions two seconds apart —
        // twins with the same parent, which the version graph then reported
        // as a fork, and the editor presented as a conflict over a note
        // whose two "sides" were the same words. A save that changes
        // nothing — same text, same title, same parents as the newest
        // version — records nothing.
        // Indexed, not scanned: this runs on every autosave.
        val newest = store.entriesOf(metric.optString("uid"))
            .filter { !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
            .maxByOrNull { it.timestampMs }
        if (newest != null &&
            (newest.strOrNull("valueText") ?: "") == text &&
            (newest.strOrNull("note") ?: "") == (note?.trim() ?: "") &&
            (newest.strOrNull("tags") ?: "") == (tags?.trim() ?: "") &&
            com.eumeter.app.domain.sync.VersionGraph.parentsOf(newest.strOrNull("basedOnUids"))
                .toSet() == parents.toSet()
        ) {
            return newest
        }
        // STRICTLY AFTER anything already recorded for this metric. Period
        // scoping counts a stamp equal to a reset boundary as the OLD
        // period (<=), so a version written in the same millisecond as the
        // submit-reset that just closed a period would file INTO the closed
        // period — the fast-machine race StandingPeriodTest caught.
        // Indexed too — this ran a scan of the WHOLE entries table on the
        // UI thread at every autosave.
        val newestExistingTs = store.entriesOf(metric.optString("uid"))
            .maxOfOrNull { it.timestampMs } ?: 0L
        return store.newRow(T.ENTRIES) {
        stampCapture()
        if (optLong("timestamp") <= newestExistingTs) put("timestamp", newestExistingTs + 1)
        put("metricId", metric.optLong("id"))
        put("metricUid", metric.optString("uid"))
        put("valueText", text)
        stampNoteSession(store, parents, metric.optString("uid"))
        if (!note.isNullOrBlank()) put("note", note.trim())
        if (!tags.isNullOrBlank()) put("tags", tags.trim())
        com.eumeter.app.domain.sync.VersionGraph.parentsCsv(parents)?.let { put("basedOnUids", it) }
        put("isSummary", false)
        put("isReset", false)
        put("isBackfill", false)
        }
    }

    /**
     * A PAST VERSION CHANGED: [text] over the version [uid] holds. Into its own row, or, an older one of a session's note,
     * as a new one on top of that session's last (core-sync PastVersion; the phone's SavePastVersion). The row written.
     */
    fun savePastVersion(store: DesktopStore, uid: String, text: String): String = store.atomically {
        val row = store.row(T.ENTRIES, uid) ?: return@atomically uid
        val marks = store.entriesOf(row.optString("metricUid")).filter { !it.optBoolean("isSummary") }.map {
            com.eumeter.app.domain.sync.PastVersion.Mark(it.optString("uid"), it.timestampMs, it.strOrNull("sessionUid"), it.optBoolean("isReset"), !it.strOrNull("valueText").isNullOrBlank())
        }
        val end = row.strOrNull("sessionUid")?.let { store.row(T.SESSIONS, it) }?.lngOrNull("endedAt")
        val place = if (store.roomMode) com.eumeter.app.domain.sync.PastVersion.place(marks, uid, end) else null
        if (place == null) { store.editRow(T.ENTRIES, uid) { put("valueText", text) }; return@atomically uid }
        val last = store.row(T.ENTRIES, place.after)!!
        store.newRow(T.ENTRIES) {
            for (k in row.keys()) if (k !in setOf("id", "uid", "updatedAt", "writerId", "editLockedAt")) put(k, row.get(k))
            for (k in listOf("tzOffsetMin", "tzId")) if (last.has(k)) put(k, last.get(k))
            put("timestamp", place.at)
            put("valueText", com.eumeter.app.domain.sync.PastVersion.text(row.strOrNull("valueText").orEmpty(), text, last.strOrNull("valueText").orEmpty()))
            put("basedOnUids", com.eumeter.app.domain.sync.VersionGraph.parentsCsv(listOf(place.after, uid)))
        }.optString("uid")
    }

    /**
     * Submit a standing note: log what stands, then clear it.
     *
     * Two rows, in order — the version being submitted (so the text is in
     * history under its own uid), then a reset boundary that clears the
     * note for the next entry. That is exactly what a period reset does
     * automatically; submitting is the manual form of the same act, which
     * is why the same isReset row marks it.
     */
    fun submitStandingNote(
        store: DesktopStore,
        metric: JSONObject,
        text: String,
        parents: List<String> = emptyList(),
        note: String? = null,
        tags: String? = null,
    ) {
        val submitted =
            if (text.isNotBlank()) appendStandingVersion(store, metric, text, parents, note, tags)
            else null
        store.newRow(T.ENTRIES) {
            stampCapture()
            // STRICTLY AFTER the submitted version — the phone writes the
            // reset at t+1 for this reason. Period scoping counts a stamp
            // equal to the boundary as the NEW period, so a reset sharing
            // the version's millisecond would file the submitted text under
            // the period that follows it.
            submitted?.let { v ->
                val after = v.optLong("timestamp") + 1
                if (optLong("timestamp") < after) put("timestamp", after)
            }
            put("metricId", metric.optLong("id"))
            put("metricUid", metric.optString("uid"))
            put("isSummary", false)
            put("isReset", true)
            put("isBackfill", false)
            // The phone marks a hand submit with note="submit"; its History
            // reads that to say "Submitted" rather than "Auto-submit · reset".
            put("note", "submit")
        }
    }
}
