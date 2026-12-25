package com.eumeter.app.data.local.entity

import org.json.JSONObject

/**
 * data.json/journal row → entity builders for sync ingestion
 * (SYNC_ENGINE_SPEC.md §6). The inverse of the export blocks in
 * BackupUseCase, with every cross-device reference already RESOLVED by the
 * caller (uid twin → local id) and passed in explicitly — a codec never
 * guesses what a foreign device-local id meant.
 *
 * All builders produce id = 0 (insert form); the applier `.copy(id = …)`s
 * for in-place updates. A required field missing throws
 * IllegalArgumentException — the applier skips that row and reports it,
 * never writes a guess.
 */
object SyncRowCodec {

    private fun JSONObject.str(k: String): String? =
        if (has(k) && !isNull(k)) getString(k) else null

    private fun JSONObject.lng(k: String): Long? =
        if (has(k) && !isNull(k)) (opt(k) as? Number)?.toLong() else null

    private fun JSONObject.intOrNull(k: String): Int? =
        if (has(k) && !isNull(k)) (opt(k) as? Number)?.toInt() else null

    private fun JSONObject.dbl(k: String): Double? =
        if (has(k) && !isNull(k)) (opt(k) as? Number)?.toDouble() else null

    private fun JSONObject.boolOrNull(k: String): Boolean? =
        if (has(k) && !isNull(k)) optBoolean(k) else null

    private fun JSONObject.boolOr(k: String, default: Boolean): Boolean =
        boolOrNull(k) ?: default

    private fun JSONObject.req(k: String, table: String): Any {
        if (!has(k) || isNull(k)) throw IllegalArgumentException("$table row missing $k")
        return get(k)
    }

    private fun JSONObject.reqLong(k: String, table: String): Long =
        ((req(k, table)) as? Number)?.toLong()
            ?: throw IllegalArgumentException("$table row: $k is not a number")

    private fun JSONObject.reqInt(k: String, table: String): Int = reqLong(k, table).toInt()

    private fun JSONObject.reqStr(k: String, table: String): String = req(k, table).toString()

    private fun JSONObject.stamp(): Long = lng("updatedAt") ?: 0L

    private fun JSONObject.writer(): String = str("writerId") ?: ""

    /**
     * Rewrites one device-local id reference INSIDE a JSON config string to
     * its resolved local value ([newId]; null removes the key — an
     * unresolvable embedded ref must not point at an arbitrary local row).
     * Unparseable config is returned untouched.
     */
    fun rewriteEmbeddedId(configJson: String?, key: String, newId: Long?): String? {
        if (configJson == null) return null
        val o = runCatching { JSONObject(configJson) }.getOrNull() ?: return configJson
        if (!o.has(key)) return configJson
        if (newId != null) o.put(key, newId) else o.remove(key)
        return o.toString()
    }

    fun pulse(row: JSONObject, sessionId: Long?, roomId: Long?, uid: String) = PulseEntity(
        score = row.reqInt("score", "pulses"),
        timestamp = row.reqLong("timestamp", "pulses"),
        editLockedAt = row.lng("editLockedAt"),
        note = row.str("note"),
        tags = row.str("tags"),
        deletedAt = row.lng("deletedAt"),
        tzOffsetMin = row.intOrNull("tzOffsetMin"),
        tzId = row.str("tzId"),
        sessionId = sessionId,
        roomId = roomId,
        inRoomOnly = row.boolOr("inRoomOnly", false),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )

    fun note(row: JSONObject, sessionId: Long?, roomId: Long?, uid: String) = NoteEntity(
        text = row.reqStr("text", "notes"),
        timestamp = row.reqLong("timestamp", "notes"),
        type = row.str("type") ?: NoteType.FREE_NOTE.name,
        tags = row.str("tags"),
        deletedAt = row.lng("deletedAt"),
        tzOffsetMin = row.intOrNull("tzOffsetMin"),
        tzId = row.str("tzId"),
        sessionId = sessionId,
        roomId = roomId,
        inRoomOnly = row.boolOr("inRoomOnly", false),
        periodAnchor = row.str("periodAnchor"),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )

    fun hue(row: JSONObject, sessionId: Long?, roomId: Long?, uid: String) = HueEntity(
        colorArgb = row.reqInt("colorArgb", "hues"),
        timestamp = row.reqLong("timestamp", "hues"),
        tags = row.str("tags"),
        deletedAt = row.lng("deletedAt"),
        tzOffsetMin = row.intOrNull("tzOffsetMin"),
        tzId = row.str("tzId"),
        sessionId = sessionId,
        roomId = roomId,
        inRoomOnly = row.boolOr("inRoomOnly", false),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )

    /** Audio METADATA. [filePath] is device-local — inserts store the folder-
     *  relative "audio/<name>" so a later device-side resolution (stage 3)
     *  can find the media in the backup folder; playback of a not-yet-local
     *  file simply fails gracefully today. What a carried row says here is
     *  kept word for word and is NOT a place to read from: every use asks
     *  [com.eumeter.app.data.audio.OwnRecordings] first (a row put into the
     *  storage by someone else once named any file of the app). */
    fun audio(row: JSONObject, sessionId: Long?, roomId: Long?, uid: String) = AudioEntity(
        filePath = row.str("audioFile") ?: row.str("legacyFilePath") ?: "",
        durationMs = row.reqLong("durationMs", "audioRecordings"),
        timestamp = row.reqLong("timestamp", "audioRecordings"),
        tags = row.str("tags"),
        text = row.str("text"),
        deletedAt = row.lng("deletedAt"),
        tzOffsetMin = row.intOrNull("tzOffsetMin"),
        tzId = row.str("tzId"),
        sessionId = sessionId,
        roomId = roomId,
        inRoomOnly = row.boolOr("inRoomOnly", false),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )

    fun metric(row: JSONObject, surveyId: Long?, name: String, uid: String) = MetricEntity(
        name = name,
        inputType = row.reqStr("inputType", "metrics"),
        surveyId = surveyId,
        config = row.str("config"),
        unit = row.str("unit"),
        icon = row.str("icon"),
        completeColorHex = row.str("completeColorHex"),
        incompleteColorHex = row.str("incompleteColorHex"),
        description = row.str("description"),
        groupTag = row.str("groupTag"),
        tags = row.str("tags"),
        editLockMode = row.str("editLockMode") ?: "GRACE_WINDOW",
        editGraceMinutes = row.intOrNull("editGraceMinutes"),
        isArchived = row.boolOr("isArchived", false),
        createdAt = row.lng("createdAt") ?: 0L,
        lifecycleLog = row.str("lifecycleLog"),
        deletedAt = row.lng("deletedAt"),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )

    fun metricEntry(row: JSONObject, metricId: Long, sessionId: Long?, uid: String) = MetricEntryEntity(
        metricId = metricId,
        timestamp = row.reqLong("timestamp", "metricEntries"),
        valueNumeric = row.dbl("valueNumeric"),
        valueInt = row.lng("valueInt"),
        valueBool = row.boolOrNull("valueBool"),
        valueText = row.str("valueText"),
        note = row.str("note"),
        editLockedAt = row.lng("editLockedAt"),
        isSummary = row.boolOr("isSummary", false),
        isReset = row.boolOr("isReset", false),
        isBackfill = row.boolOr("isBackfill", false),
        tags = row.str("tags"),
        deletedAt = row.lng("deletedAt"),
        tzOffsetMin = row.intOrNull("tzOffsetMin"),
        tzId = row.str("tzId"),
        sessionId = sessionId,
        basedOnUids = row.str("basedOnUids"),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )

    fun tag(row: JSONObject, uid: String) = TagEntity(
        name = row.reqStr("name", "tags"),
        deletedAt = row.lng("deletedAt"),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )

    fun survey(row: JSONObject, uid: String) = SurveyEntity(
        title = row.reqStr("title", "surveys"),
        description = row.str("description"),
        createdAt = row.lng("createdAt") ?: 0L,
        isArchived = row.boolOr("isArchived", false),
        deletedAt = row.lng("deletedAt"),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )

    fun question(row: JSONObject, surveyId: Long, uid: String) = QuestionEntity(
        surveyId = surveyId,
        prompt = row.reqStr("prompt", "surveyQuestions"),
        type = row.reqStr("type", "surveyQuestions"),
        config = row.str("config") ?: "{}",
        sortOrder = row.intOrNull("sortOrder") ?: 0,
        isRequired = row.boolOr("isRequired", false),
        deletedAt = row.lng("deletedAt"),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )

    fun surveyResponse(row: JSONObject, surveyId: Long, metricId: Long?, uid: String) = SurveyResponseEntity(
        surveyId = surveyId,
        metricId = metricId,
        completedAt = row.reqLong("completedAt", "surveyResponses"),
        deletedAt = row.lng("deletedAt"),
        tzOffsetMin = row.intOrNull("tzOffsetMin"),
        tzId = row.str("tzId"),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )

    fun answer(row: JSONObject, responseId: Long, questionId: Long, uid: String) = AnswerEntity(
        responseId = responseId,
        questionId = questionId,
        valueNumeric = row.dbl("valueNumeric"),
        valueText = row.str("valueText"),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )

    fun surveyVersion(row: JSONObject, surveyId: Long, uid: String) = SurveyVersionEntity(
        surveyId = surveyId,
        snapshotJson = row.reqStr("snapshotJson", "surveyVersions"),
        effectiveFrom = row.reqLong("effectiveFrom", "surveyVersions"),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )

    /** [config] arrives already rewritten (startSurveyId → local id). */
    fun drawer(row: JSONObject, uid: String) = DrawerEntity(
        name = row.reqStr("name", "drawers"),
        // Both refs are uids and travel verbatim — no resolution pass, no
        // ordering hazard (the parentRoomUid argument, applied here).
        parentUid = (row.opt("parentUid") as? String)?.takeIf { it.isNotBlank() },
        roomUid = (row.opt("roomUid") as? String)?.takeIf { it.isNotBlank() },
        createdAt = row.lng("createdAt") ?: 0L,
        deletedAt = row.lng("deletedAt"),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
        folderLink = (row.opt("folderLink") as? String)?.takeIf { it.isNotBlank() },
    )

    fun room(row: JSONObject, config: String, uid: String) = RoomEntity(
        name = row.reqStr("name", "rooms"),
        config = config,
        createdAt = row.lng("createdAt") ?: 0L,
        isArchived = row.boolOr("isArchived", false),
        deletedAt = row.lng("deletedAt"),
        // Containment: kept as the uid it already is — a child can arrive
        // before its parent exists locally without a dangling foreign key.
        parentRoomUid = (row.opt("parentRoomUid") as? String)?.takeIf { it.isNotBlank() },
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )

    /**
     * A session's own fields as the record carries them: the other half of
     * [roomSession], kept beside it so a field added to one is seen missing
     * from the other (the round trip is tested). The writer adds the sync
     * stamp and the uid references.
     */
    fun roomSessionFields(rs: RoomSessionEntity): JSONObject = JSONObject().apply {
        put("id", rs.id)
        put("roomId", rs.roomId)
        put("startedAt", rs.startedAt)
        put("endedAt", rs.endedAt ?: JSONObject.NULL)
        put("pausedAccumMs", rs.pausedAccumMs)
        put("pauseStartedAt", rs.pauseStartedAt ?: JSONObject.NULL)
        if (rs.pauses != null) put("pauses", rs.pauses)       // each finished pause with its times (SessionPauses)
        put("paramsJson", rs.paramsJson ?: JSONObject.NULL)
        put("deletedAt", rs.deletedAt ?: JSONObject.NULL)
        put("tzOffsetMin", rs.tzOffsetMin ?: JSONObject.NULL)
        put("tzId", rs.tzId ?: JSONObject.NULL)
    }

    /** [paramsJson] arrives already rewritten (startSurveyResponseId → local id). */
    fun roomSession(row: JSONObject, roomId: Long, paramsJson: String?, uid: String) = RoomSessionEntity(
        roomId = roomId,
        startedAt = row.reqLong("startedAt", "roomSessions"),
        endedAt = row.lng("endedAt"),
        pausedAccumMs = row.lng("pausedAccumMs") ?: 0L,
        pauseStartedAt = row.lng("pauseStartedAt"),
        pauses = row.str("pauses"),
        paramsJson = paramsJson,
        deletedAt = row.lng("deletedAt"),
        tzOffsetMin = row.intOrNull("tzOffsetMin"),
        tzId = row.str("tzId"),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )

    fun annotation(row: JSONObject, entryId: Long, uid: String) = AnnotationEntity(
        entryKind = row.reqStr("entryKind", "annotations"),
        entryId = entryId,
        text = row.str("text") ?: "",
        tags = row.str("tags"),
        createdAt = row.lng("createdAt") ?: 0L,
        updatedAt = row.lng("updatedAt") ?: 0L,
        deletedAt = row.lng("deletedAt"),
        uid = uid, writerId = row.writer(),
    )

    fun goalExprHistory(row: JSONObject, metricId: Long, uid: String) = MetricGoalExprHistoryEntity(
        metricId = metricId,
        exprJson = row.reqStr("exprJson", "goalExprHistory"),
        effectiveFrom = row.reqLong("effectiveFrom", "goalExprHistory"),
        uid = uid, updatedAt = row.stamp(), writerId = row.writer(),
    )
}
