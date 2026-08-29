package com.eumeter.desktop.ui

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.ui.survey.Survey
import com.eumeter.ui.survey.SurveyAnswer
import com.eumeter.ui.survey.SurveyCodec
import com.eumeter.ui.survey.SurveyQuestion
import com.eumeter.ui.survey.SurveyResponse
import org.json.JSONObject

/**
 * Surveys, read out of the folder.
 *
 * Nothing here had to be added to the sync engine: surveys, surveyQuestions,
 * surveyResponses, answers and surveyVersions have always been part of
 * IngestPlanner.APPLY_ORDER, so the desktop store has been carrying them —
 * merging them, journalling them, writing them back — since the day it
 * existed. What was missing was only a way to READ them into the shared
 * models and a UI over the result. This is that reading.
 *
 * Ids vs uids, as everywhere on this side: the record is uid-keyed, the
 * shared models are id-keyed. Rows carry BOTH — their own numeric id and a
 * `surveyUid`/`questionUid`/`responseUid` twin naming their parent portably.
 * The uid is the truth across devices (a phone's surveyId 4 is not this
 * folder's 4), so links are resolved through the twin and the numeric id is
 * used only for local rendering.
 */
class SurveyAdapter(private val store: DesktopStore) {

    /** Every live survey, questions attached, newest first. */
    fun surveys(): List<Survey> =
        liveRows(T.SURVEYS)
            .sortedByDescending { it.lngOrNull("createdAt") ?: 0L }
            .map { row -> toSurvey(row, questionRowsFor(row.optString("uid"), row.optLong("id"))) }

    fun surveyByUid(uid: String): Survey? =
        liveRows(T.SURVEYS).firstOrNull { it.optString("uid") == uid }?.let { row ->
            toSurvey(row, questionRowsFor(uid, row.optLong("id")))
        }

    /**
     * The survey a SURVEY metric points at.
     *
     * The metric row carries `surveyUid` (portable) alongside the local
     * `surveyId`; the uid is preferred for the reason above. Falling back to
     * the numeric id keeps surveys reachable in a record written before the
     * twin existed.
     */
    fun surveyForMetric(metric: JSONObject): Survey? {
        metric.strOrNull("surveyUid")?.let { uid -> surveyByUid(uid)?.let { return it } }
        val id = metric.lngOrNull("surveyId") ?: return null
        return liveRows(T.SURVEYS).firstOrNull { it.optLong("id") == id }
            ?.let { toSurvey(it, questionRowsFor(it.optString("uid"), it.optLong("id"))) }
    }

    fun surveyById(id: Long): Survey? =
        liveRows(T.SURVEYS).firstOrNull { it.optLong("id") == id }
            ?.let { toSurvey(it, questionRowsFor(it.optString("uid"), it.optLong("id"))) }

    /** The row behind a survey, for writes. */
    fun rowOf(survey: Survey): JSONObject? =
        liveRows(T.SURVEYS).firstOrNull { it.optLong("id") == survey.id }

    /** Completed sittings of [surveyUid], newest first. */
    fun responsesFor(surveyUid: String): List<SurveyResponse> =
        liveRows(T.RESPONSES)
            .filter { it.strOrNull("surveyUid") == surveyUid }
            .sortedByDescending { it.lngOrNull("completedAt") ?: 0L }
            .map { toResponse(it) }

    /** One sitting with its answers. */
    fun response(responseUid: String): SurveyResponse? =
        liveRows(T.RESPONSES).firstOrNull { it.optString("uid") == responseUid }?.let { toResponse(it) }

    /** How many times [surveyUid] has been completed — the hub's one useful number. */
    fun responseCount(surveyUid: String): Int =
        liveRows(T.RESPONSES).count { it.strOrNull("surveyUid") == surveyUid }

    /**
     * Questions as the response rows reference them.
     *
     * An answer names its question by uid, so rendering a past response needs
     * the question that was asked THEN — which is why answers are matched by
     * uid rather than by position. A question deleted since is simply absent,
     * and its answer renders without a prompt rather than against the wrong one.
     */
    fun questionsByUid(): Map<String, SurveyQuestion> =
        liveRows(T.QUESTIONS).associate { it.optString("uid") to toQuestion(it) }

    // ── Row → model ─────────────────────────────────────────────────────────

    private fun liveRows(table: String): List<JSONObject> = store.rows(table).filter { it.isLive }

    /**
     * A survey's questions, by uid where the record has one and by the
     * numeric id where it does not.
     *
     * `surveyUid` is the portable twin and is preferred — the numeric id is
     * a per-device autoincrement. But matching ONLY on the uid silently
     * lost every question in a record written before that twin existed:
     * the survey appeared with no questions and nothing said why. Falling
     * back keeps those readable, which is the whole reason the numeric id
     * is still exported.
     */
    private fun questionRowsFor(surveyUid: String, surveyId: Long? = null): List<JSONObject> {
        val byUid = liveRows(T.QUESTIONS).filter {
            surveyUid.isNotBlank() && it.strOrNull("surveyUid") == surveyUid
        }
        if (byUid.isNotEmpty() || surveyId == null) return byUid
        return liveRows(T.QUESTIONS).filter {
            it.strOrNull("surveyUid").isNullOrBlank() && it.lngOrNull("surveyId") == surveyId
        }
    }

    private fun toSurvey(row: JSONObject, questionRows: List<JSONObject>): Survey = Survey(
        id          = row.optLong("id"),
        title       = row.optString("title"),
        description = row.strOrNull("description"),
        questions   = questionRows.sortedBy { it.optInt("sortOrder") }.map { toQuestion(it) },
        isArchived  = row.optBoolean("isArchived"),
        createdAt   = row.lngOrNull("createdAt") ?: 0L,
    )

    private fun toQuestion(row: JSONObject): SurveyQuestion {
        val base = SurveyQuestion(
            id         = row.optLong("id"),
            prompt     = row.optString("prompt"),
            type       = runCatching { SurveyQuestion.Type.valueOf(row.optString("type")) }
                .getOrDefault(SurveyQuestion.Type.FREE_RESPONSE),
            isRequired = row.optBoolean("isRequired"),
        )
        // Scale bounds, point labels and options live in the row's config —
        // the same encoding the phone writes, decoded by the same codec.
        return SurveyCodec.applyQuestionConfig(base, row.strOrNull("config") ?: "{}")
    }

    private fun toResponse(row: JSONObject): SurveyResponse {
        val uid = row.optString("uid")
        return SurveyResponse(
            id          = row.optLong("id"),
            surveyId    = row.optLong("surveyId"),
            metricId    = row.lngOrNull("metricId"),
            completedAt = row.lngOrNull("completedAt") ?: 0L,
            answers     = liveRows(T.ANSWERS)
                .filter { it.strOrNull("responseUid") == uid }
                .map { toAnswer(it) },
        )
    }

    private fun toAnswer(row: JSONObject): SurveyAnswer = SurveyAnswer(
        id           = row.optLong("id"),
        questionId   = row.optLong("questionId"),
        valueNumeric = row.opt("valueNumeric")?.takeIf { !row.isNull("valueNumeric") }
            ?.let { (it as? Number)?.toDouble() },
        valueText    = row.strOrNull("valueText"),
    )

    /** The record uid of a response, for looking up its answer rows. */
    fun rowUidOfResponse(response: SurveyResponse): String? =
        liveRows(T.RESPONSES).firstOrNull { it.optLong("id") == response.id }?.optString("uid")

    /** The question uid an answer row points at — needed to render a past sitting. */
    fun questionUidOfAnswer(responseUid: String, answer: SurveyAnswer): String? =
        liveRows(T.ANSWERS)
            .firstOrNull { it.strOrNull("responseUid") == responseUid && it.optLong("id") == answer.id }
            ?.strOrNull("questionUid")
}
