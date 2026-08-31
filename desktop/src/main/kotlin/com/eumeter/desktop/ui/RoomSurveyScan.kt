package com.eumeter.desktop.ui

import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Prefs
import com.eumeter.ui.survey.Survey
import com.eumeter.ui.survey.SurveyCodec
import com.eumeter.ui.survey.SurveyQuestion
import org.json.JSONObject
import java.io.File

/**
 * SURVEYS THAT LIVE IN ROOMS, offered to the main record.
 *
 * Under full physical separation a room folder is the sole record of its
 * room, and the separation strip moves a survey out of the personal record
 * the moment a room-owned metric references it — the room's start survey
 * being the ordinary case. That is right for the room's SITTINGS: who
 * answered what, inside that room, is room content and belongs nowhere else.
 *
 * It is wrong for the QUESTIONNAIRE. A set of questions is a thing you
 * wrote, reusable anywhere, and having used it once as a room's start survey
 * should not be how you lose it from your own list. But the answer is not to
 * weaken the strip — a copy that silently appeared in two records would make
 * "which one am I editing?" unanswerable, and in a SHARED room it would mean
 * one person's edit reaching a record the others never agreed to share.
 *
 * So this reads, and copies ON REQUEST. It finds the surveys sitting in room
 * folders this device can reach, and the hub offers each as something you can
 * take a copy of. The copy is a NEW survey with its own uid, made out of the
 * same portable "eumeter.survey" string that Import already speaks — so a
 * survey copied from a room and one pasted from a friend arrive by exactly
 * the same door, and the room's own survey is untouched.
 */
object RoomSurveyScan {

    /** One survey found in a room folder, with where it came from. */
    data class Found(
        val survey: Survey,
        /** The room's display name, for saying where this came from. */
        val roomName: String,
        /** The survey's uid IN THE ROOM record — identity, for dedupe. */
        val sourceUid: String,
        /** Whether the room is one this device merely joined (someone
         *  else's share) rather than one of your own. */
        val joined: Boolean,
        /** Sittings recorded against it IN THAT ROOM. Shown for the same
         *  reason the main list shows "taken n×": a questionnaire with
         *  answers behind it is a different thing from a blank one. */
        val responses: Int,
        /** True when this room names it as the survey that starts a visit. */
        val isStartSurvey: Boolean,
    )

    /**
     * Every survey in every room folder reachable from [store]'s record,
     * plus any explicitly linked room directories.
     *
     * Read-only: nothing here opens a room store or writes a byte. A room's
     * data.json is parsed directly, which is all that reading a list of
     * questionnaires needs and avoids standing up a second writer against a
     * folder the user is not in.
     */
    fun scan(store: DesktopStore): List<Found> {
        val out = mutableListOf<Found>()
        val seen = mutableSetOf<String>()

        fun readRoom(dir: File, joined: Boolean) {
            val record = runCatching {
                JSONObject(File(dir, "data.json").readText())
            }.getOrNull() ?: return
            if (record.optString("kind") != "eumeter-room-data") return
            val roomRow = record.optJSONArray("rooms")?.optJSONObject(0)
            val roomName = roomRow?.optString("name").orEmpty().ifBlank { dir.name }
            val startUid = roomRow?.optString("startSurveyUid").orEmpty()
            val questions = record.optJSONArray("surveyQuestions")
            val responses = record.optJSONArray("surveyResponses")
            val surveys = record.optJSONArray("surveys") ?: return
            for (i in 0 until surveys.length()) {
                val row = surveys.optJSONObject(i) ?: continue
                if (!row.isNull("deletedAt")) continue
                val uid = row.optString("uid").takeIf { it.isNotBlank() } ?: continue
                if (!seen.add(uid)) continue
                var taken = 0
                if (responses != null) {
                    for (j in 0 until responses.length()) {
                        val r = responses.optJSONObject(j) ?: continue
                        if (r.isNull("deletedAt") && r.optString("surveyUid") == uid) taken++
                    }
                }
                out += Found(
                    survey = toSurvey(row, questions),
                    roomName = roomName,
                    sourceUid = uid,
                    joined = joined,
                    responses = taken,
                    isStartSurvey = startUid.isNotBlank() && startUid == uid,
                )
            }
        }

        fun walk(dir: File, depth: Int, joined: Boolean) {
            if (depth > 8 || !dir.isDirectory) return
            readRoom(dir, joined)
            val nested = File(dir, "rooms").takeIf { it.isDirectory } ?: return
            (nested.listFiles() ?: emptyArray()).filter { it.isDirectory }
                .forEach { walk(it, depth + 1, joined) }
        }

        val root = File(store.folder, "rooms")
        (root.listFiles() ?: emptyArray()).filter { it.isDirectory }
            .sortedBy { it.name.lowercase() }
            .forEach { walk(it, 1, joined = false) }
        Prefs.linkedRoomDirs().map { File(it) }.forEach { walk(it, 1, joined = true) }
        return out
    }

    /**
     * The room's survey as the shared model, questions attached.
     *
     * Matched by `surveyUid` and falling back to the numeric `surveyId` for
     * the same reason [SurveyAdapter] does: a record written before the
     * portable twin existed still has readable questions, and matching only
     * on the uid would show the survey with none and say nothing about why.
     */
    private fun toSurvey(row: JSONObject, questionArr: org.json.JSONArray?): Survey {
        val uid = row.optString("uid")
        val id = row.optLong("id")
        val all = buildList {
            val arr = questionArr ?: return@buildList
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(it) }
        }.filter { it.isNull("deletedAt") }
        val byUid = all.filter { uid.isNotBlank() && it.optString("surveyUid") == uid }
        val rows = byUid.ifEmpty {
            all.filter { it.optString("surveyUid").isBlank() && it.optLong("surveyId") == id }
        }
        return Survey(
            id = id,
            title = row.optString("title"),
            description = row.optString("description").takeIf { it.isNotBlank() },
            questions = rows.sortedBy { it.optInt("sortOrder") }.map { q ->
                SurveyCodec.applyQuestionConfig(
                    SurveyQuestion(
                        id = q.optLong("id"),
                        prompt = q.optString("prompt"),
                        type = runCatching {
                            SurveyQuestion.Type.valueOf(q.optString("type"))
                        }.getOrDefault(SurveyQuestion.Type.FREE_RESPONSE),
                        isRequired = q.optBoolean("isRequired"),
                    ),
                    q.optString("config").ifBlank { "{}" },
                )
            },
            isArchived = row.optBoolean("isArchived"),
            createdAt = row.optLong("createdAt"),
        )
    }
}
