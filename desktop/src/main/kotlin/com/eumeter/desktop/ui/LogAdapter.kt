package com.eumeter.desktop.ui

import com.eumeter.desktop.model.metricLabel
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.renderId
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Prefs
import java.io.File
import com.eumeter.ui.log.LogAnnotation
import com.eumeter.ui.log.LogAudio
import com.eumeter.ui.log.LogHue
import com.eumeter.ui.log.LogNote
import com.eumeter.ui.log.LogPulse
import com.eumeter.ui.log.LogSession
import com.eumeter.ui.log.LogSource
import com.eumeter.ui.log.LogSurveyResponse
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import org.json.JSONObject

/**
 * Builds the shared [LogSource] from the folder's export rows.
 *
 * The desktop half of the log, and deliberately nothing more: it reads rows
 * and shapes them. Which entries belong in the timeline, what Browse counts,
 * how the grid buckets — all of that is the shared engine's, because the
 * desktop log answering those questions for itself is how it ended up 191
 * lines against the phone's 3,594.
 *
 * Ids follow the same convention as [HomeAdapter]: the record is uid-keyed,
 * the shared models are id-keyed, so row ids are used where present with a
 * stable positional fallback. The mapping is local to rendering and never
 * written back.
 */
class LogAdapter(private val store: DesktopStore) {

    private fun inputTypeOf(raw: String?): PanelInputType =
        runCatching { PanelInputType.valueOf((raw ?: "").uppercase()) }
            .getOrDefault(PanelInputType.STRING)

    private fun idOf(row: JSONObject, index: Int): Long =
        row.lngOrNull("id") ?: (index + 1).toLong()

    private val metricsMemo = com.eumeter.desktop.store.RowsMemo(store, listOf(T.METRICS)) { buildMetrics() }
    private fun metrics(): Pair<List<PanelMetric>, Map<String, Long>> = metricsMemo.get()

    private fun buildMetrics(): Pair<List<PanelMetric>, Map<String, Long>> {
        val idByUid = mutableMapOf<String, Long>()
        val list = store.rows(T.METRICS).filter { it.isLive }.mapIndexed { i, row ->
            // Metrics render under their uid-derived id (Rows.renderId) —
            // the home grid, the log and the editors must agree on it.
            val id = row.renderId.takeIf { it != 0L } ?: (i + 1).toLong()
            row.strOrNull("uid")?.let { idByUid[it] = id }
            PanelMetric(
                id = id,
                name = row.metricLabel(),
                inputType = inputTypeOf(row.strOrNull("inputType")),
                surveyId = row.lngOrNull("surveyId"),
                config = row.strOrNull("config"),
                unit = row.strOrNull("unit"),
                icon = row.strOrNull("icon"),
                completeColorHex = row.strOrNull("completeColorHex"),
                incompleteColorHex = row.strOrNull("incompleteColorHex"),
                description = row.strOrNull("description"),
                groupTag = row.strOrNull("groupTag"),
                tags = row.strOrNull("tags"),
                isArchived = row.optBoolean("isArchived"),
                lifecycleLog = row.strOrNull("lifecycleLog"),
                editLockMode = row.strOrNull("editLockMode"),
                editGraceMinutes = row.intOrNull("editGraceMinutes"),
            )
        }
        return list to idByUid
    }

    /** The id the log renders [metricUid] under — for narrowing the timeline to one metric. */
    fun metricIdOf(metricUid: String): Long? = metrics().second[metricUid]

    /** The config of the room the log knows as [roomId] (its house rules ride there), or null. */
    fun roomConfigOf(roomId: Long): String? =
        store.rows(T.ROOMS).filter { it.isLive && !it.optBoolean("isArchived") }
            .withIndex().firstOrNull { (i, row) -> idOf(row, i) == roomId }?.value?.optString("config")

    /** The uid of the room the log knows as [roomId]. */
    fun roomUidOf(roomId: Long): String? = rooms().first.entries.firstOrNull { it.value == roomId }?.key

    /** roomUid -> id, and the names browse folders and session rows show. */
    private fun rooms(): Pair<Map<String, Long>, Map<Long, String>> {
        val idByUid = mutableMapOf<String, Long>()
        val names = mutableMapOf<Long, String>()
        store.rows(T.ROOMS)
            .filter { it.isLive && !it.optBoolean("isArchived") }
            .forEachIndexed { i, row ->
                val id = idOf(row, i)
                row.strOrNull("uid")?.let { idByUid[it] = id }
                names[id] = row.optString("name").ifBlank { "Room" }
            }
        return idByUid to names
    }

    /**
     * The log's whole source, memoised on every table it reads: the screen
     * asked for it on each revision, and each build converts every entry,
     * note, hue, pulse and recording in the record. A revision that moved
     * none of those tables (a layout write, a settings row) now costs the
     * log nothing.
     */
    private val sourceMemo = com.eumeter.desktop.store.RowsMemo(
        store,
        listOf(
            T.METRICS, T.ROOMS, T.ENTRIES, T.NOTES, T.HUES, T.AUDIO, T.PULSES,
            T.SESSIONS, "surveys", "surveyResponses", T.ANNOTATIONS,
        ),
    ) { buildSource() }

    fun source(): LogSource = sourceMemo.get()

    private fun buildSource(): LogSource {
        val (metricList, metricIdByUid) = metrics()
        val (roomIdByUid, roomNames) = rooms()

        fun roomIdOf(row: JSONObject): Long? =
            row.strOrNull("roomUid")?.let { roomIdByUid[it] } ?: row.lngOrNull("roomId")

        val entries = store.rows(T.ENTRIES).filter { it.isLive }.mapNotNull { row ->
            val metricId = metricIdByUid[row.strOrNull("metricUid") ?: return@mapNotNull null]
                ?: return@mapNotNull null
            PanelEntry(
                metricId = metricId,
                timestamp = row.timestampMs,
                valueNumeric = row.opt("valueNumeric")?.takeIf { !row.isNull("valueNumeric") }
                    ?.let { (it as? Number)?.toDouble() },
                valueInt = row.lngOrNull("valueInt"),
                valueBool = row.opt("valueBool")?.takeIf { !row.isNull("valueBool") } as? Boolean,
                valueText = row.strOrNull("valueText"),
                note = row.strOrNull("note"),
                isSummary = row.optBoolean("isSummary"),
                isReset = row.optBoolean("isReset"),
                isBackfill = row.optBoolean("isBackfill"),
                tags = row.strOrNull("tags"),
                sessionId = row.lngOrNull("sessionId"),
                tzOffsetMin = row.intOrNull("tzOffsetMin"),
                uid = row.strOrNull("uid"),
                editLockedAt = row.lngOrNull("editLockedAt"),
            )
        }

        val notes = store.rows(T.NOTES).filter { it.isLive }.mapIndexed { i, row ->
            LogNote(
                id = idOf(row, i),
                uid = row.optString("uid"),
                text = row.optString("text"),
                timestamp = row.timestampMs,
                type = row.strOrNull("type") ?: "FREE_NOTE",
                tags = row.strOrNull("tags"),
                tzOffsetMin = row.intOrNull("tzOffsetMin"),
                sessionId = row.lngOrNull("sessionId"),
                roomId = roomIdOf(row),
                inRoomOnly = row.optBoolean("inRoomOnly"),
                periodAnchor = row.strOrNull("periodAnchor"),
            )
        }

        val hues = store.rows(T.HUES).filter { it.isLive }.mapIndexed { i, row ->
            LogHue(
                id = idOf(row, i),
                uid = row.optString("uid"),
                colorArgb = row.optInt("colorArgb"),
                timestamp = row.timestampMs,
                tags = row.strOrNull("tags"),
                tzOffsetMin = row.intOrNull("tzOffsetMin"),
                sessionId = row.lngOrNull("sessionId"),
                roomId = roomIdOf(row),
                inRoomOnly = row.optBoolean("inRoomOnly"),
            )
        }

        val audio = store.rows(T.AUDIO).filter { it.isLive }.mapIndexed { i, row ->
            LogAudio(
                id = idOf(row, i),
                uid = row.optString("uid"),
                // BACKUP_SPEC's portable reference is `audioFile`
                // ("audio/<name>", relative to the folder). `filePath` is
                // the phone's own absolute path and means nothing here, so
                // it is only a last resort for pre-spec rows.
                filePath = row.strOrNull("audioFile")
                    ?: row.strOrNull("legacyFilePath")
                    ?: row.optString("filePath"),
                durationMs = row.optLong("durationMs"),
                timestamp = row.timestampMs,
                text = row.strOrNull("text"),
                tags = row.strOrNull("tags"),
                tzOffsetMin = row.intOrNull("tzOffsetMin"),
                sessionId = row.lngOrNull("sessionId"),
                roomId = roomIdOf(row),
                inRoomOnly = row.optBoolean("inRoomOnly"),
            )
        }

        val pulses = store.rows(T.PULSES).filter { it.isLive }.mapIndexed { i, row ->
            LogPulse(
                id = idOf(row, i),
                uid = row.optString("uid"),
                timestamp = row.timestampMs,
                editLockedAt = row.lngOrNull("editLockedAt"),
                // "score" is the field name every writer uses — the phone's
                // export (BackupUseCase) and Ops.logPulse here. Reading
                // "value" meant no pulse in the desktop log ever showed the
                // score it was logged with.
                value = row.opt("score")?.takeIf { !row.isNull("score") }
                    ?.let { (it as? Number)?.toDouble() },
                note = row.strOrNull("note"),
                tags = row.strOrNull("tags"),
                tzOffsetMin = row.intOrNull("tzOffsetMin"),
                sessionId = row.lngOrNull("sessionId"),
                roomId = roomIdOf(row),
                inRoomOnly = row.optBoolean("inRoomOnly"),
            )
        }

        // Sessions live in the ROOM'S OWN FOLDER, never in the main record —
        // a room folder is the sole machine record of that room. Reading only
        // the main record therefore found zero sessions no matter how many
        // visits had been made, which is exactly what it did.
        val sessions = if (store.roomUid.isNotBlank()) {
            // Already inside a room's record: its sessions are right here.
            val recorded = recordedIn { store.rows(it) }
            store.rows(T.SESSIONS).filter { it.isLive }.mapIndexed { i, row ->
                val roomId = roomIdOf(row) ?: 0L
                sessionOf(row, i, roomId, roomNames[roomId] ?: "Room", recorded)
            }
        } else {
            roomSessionsFromFolders(roomIdByUid, roomNames)
        }

        val surveyIdByUid = mutableMapOf<String, Long>()
        val surveyTitles = store.rows("surveys").filter { it.isLive }
            .mapIndexed { i, row ->
                val id = idOf(row, i)
                row.strOrNull("uid")?.let { surveyIdByUid[it] = id }
                id to row.optString("title")
            }
            .toMap()
        // Surveys a room uses as its START SURVEY. Their sittings are room
        // data — the engine keeps them out of the general streams, the same
        // way it keeps a room's metric entries out.
        val roomStartSurveyIds = store.rows(T.ROOMS)
            .filter { it.isLive }
            .mapNotNull { room -> room.strOrNull("startSurveyUid")?.let { surveyIdByUid[it] } }
            .toSet()
        val responses = store.rows("surveyResponses").filter { it.isLive }
            .mapIndexed { i, row ->
                val surveyId = row.lngOrNull("surveyId") ?: 0L
                LogSurveyResponse(
                    id = idOf(row, i),
                    uid = row.optString("uid"),
                    surveyId = surveyId,
                    surveyTitle = surveyTitles[surveyId] ?: "Survey",
                    timestamp = row.lngOrNull("completedAt") ?: row.timestampMs,
                    tzOffsetMin = row.intOrNull("tzOffsetMin"),
                    roomId = roomIdOf(row),
                )
            }

        val annotations = store.rows(T.ANNOTATIONS).filter { it.isLive }.mapIndexed { i, row ->
            LogAnnotation(
                id = idOf(row, i),
                uid = row.optString("uid"),
                // The export's field names are entryKind/entryId (see
                // AnnotationEntity and BackupUseCase) — reading target*
                // matched nothing, so the desktop's annotation count was
                // permanently zero however many annotations existed.
                targetKind = row.optString("entryKind"),
                targetId = row.optLong("entryId"),
                text = row.optString("text"),
                // Annotations carry createdAt, not timestamp.
                timestamp = row.lngOrNull("createdAt") ?: row.timestampMs,
            )
        }

        return LogSource(
            metrics = metricList,
            entries = entries,
            notes = notes,
            hues = hues,
            audio = audio,
            pulses = pulses,
            sessions = sessions,
            surveyResponses = responses,
            annotations = annotations,
            roomNames = roomNames,
            roomStartSurveyIds = roomStartSurveyIds,
        )
    }

    /** When things were recorded in each session (its uid): what a pause left open is read against (core-sync SessionLength). */
    private fun recordedIn(rows: (String) -> List<JSONObject>): Map<String, List<Long>> {
        val out = HashMap<String, MutableList<Long>>()
        for (t in listOf(T.ENTRIES, T.NOTES, T.HUES, T.AUDIO, T.PULSES)) for (r in rows(t)) {
            val s = r.strOrNull("sessionUid") ?: continue
            if (r.isLive && !r.optBoolean("isReset") && !r.optBoolean("isBackfill") && !r.optBoolean("isSummary")) out.getOrPut(s) { ArrayList() } += r.timestampMs
        }
        return out
    }

    private fun sessionOf(row: JSONObject, index: Int, roomId: Long, roomName: String, recorded: Map<String, List<Long>>) =
        LogSession(
            id = idOf(row, index),
            uid = row.optString("uid"),
            roomId = roomId,
            roomName = roomName,
            startedAt = row.lngOrNull("startedAt") ?: row.timestampMs,
            endedAt = row.lngOrNull("endedAt"),
            note = row.strOrNull("note"),
            tzOffsetMin = row.intOrNull("tzOffsetMin"),
            pausedAccumMs = row.lngOrNull("pausedAccumMs") ?: 0L,
            paramsJson = row.strOrNull("paramsJson"),
            pauseStartedAt = row.lngOrNull("pauseStartedAt"),
            pauses = row.strOrNull("pauses"),
            recordedAt = recorded[row.optString("uid")].orEmpty(),
        )

    /**
     * Every room's sessions, read from the room folders themselves.
     *
     * Walks the record's rooms/ tree (rooms can contain rooms) and any
     * linked directories, reading each folder's own data.json. Rooms are
     * matched by their record uid, so a folder that has been renamed still
     * lines up with its row.
     */
    private fun roomSessionsFromFolders(
        roomIdByUid: Map<String, Long>,
        roomNames: Map<Long, String>,
    ): List<LogSession> = buildList {
        fun readFolder(dir: File) {
            val record = File(dir, "data.json").takeIf { it.isFile } ?: return
            val json = runCatching { JSONObject(record.readText()) }.getOrNull() ?: return
            if (json.optString("kind") != "eumeter-room-data") return

            // The folder names its own room; that uid maps to the row the
            // main record holds, and so to the id the log renders under.
            val roomUid = json.optJSONArray("rooms")?.optJSONObject(0)?.optString("uid").orEmpty()
            val roomId = roomIdByUid[roomUid] ?: return
            val name = roomNames[roomId] ?: "Room"

            val arr = json.optJSONArray(T.SESSIONS) ?: return
            val recorded = recordedIn { t -> json.optJSONArray(t)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty() }
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                if (!row.isNull("deletedAt")) continue
                add(sessionOf(row, i, roomId, name, recorded))
            }
        }
        fun walk(dir: File, depth: Int) {
            if (depth > 4 || !dir.isDirectory) return
            readFolder(dir)
            File(dir, "rooms").takeIf { it.isDirectory }
                ?.listFiles()?.filter { it.isDirectory }
                ?.forEach { walk(it, depth + 1) }
        }
        (File(store.folder, "rooms").listFiles() ?: emptyArray())
            .filter { it.isDirectory }
            .forEach { walk(it, 1) }
        Prefs.linkedRoomDirs().map { File(it) }.forEach { walk(it, 1) }
    }

    /**
     * Metrics owned by a room, whose entries belong to that room rather than
     * the general streams. Mirrors the phone's rule; without it, room data
     * leaks into the main timeline and breaks the separation the record
     * itself keeps.
     */
    fun roomOwnedMetricIds(): Set<Long> {
        val (_, metricIdByUid) = metrics()
        return store.rows(T.METRICS)
            .filter { it.isLive && it.strOrNull("roomUid") != null }
            .mapNotNull { metricIdByUid[it.strOrNull("uid") ?: return@mapNotNull null] }
            .toSet()
    }
}
