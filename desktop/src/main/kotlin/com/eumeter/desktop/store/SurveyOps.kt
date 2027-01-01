package com.eumeter.desktop.store

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.nowTz
import com.eumeter.ui.survey.Survey
import com.eumeter.ui.survey.SurveyAnswer
import com.eumeter.ui.survey.SurveyCodec
import com.eumeter.ui.survey.SurveyQuestion
import org.json.JSONObject

/**
 * Writing surveys into the folder.
 *
 * Every row here matches the shape the phone's backup writes, field for
 * field, because the two are writing into the SAME tables and the merge
 * engine settles them by uid. A field named differently would not be a
 * cosmetic difference — it would be a row the phone silently ignores.
 *
 * The portable `*Uid` twins are the important part. A row's numeric ids are
 * local to whichever device minted them (this folder's survey 4 is not the
 * phone's survey 4), so every parent link is written BOTH ways: the numeric
 * id for local rendering, and the uid twin as the fact that survives the
 * trip between devices. Writing only the id is how a question ends up
 * attached to the wrong survey after a sync.
 */
object SurveyOps {

    private fun JSONObject.stampTz(): JSONObject {
        val (offMin, zone) = nowTz()
        put("tzOffsetMin", offMin)
        put("tzId", zone)
        return this
    }

    // ── Definition ──────────────────────────────────────────────────────────

    /** Create a survey and its questions. Returns the survey row. */
    fun createSurvey(
        store: DesktopStore,
        title: String,
        description: String? = null,
        questions: List<SurveyQuestion> = emptyList(),
    ): JSONObject {
        val survey = store.newRow(T.SURVEYS) {
            put("title", title.trim())
            if (!description.isNullOrBlank()) put("description", description.trim())
            put("createdAt", System.currentTimeMillis())
            put("isArchived", false)
        }
        questions.forEachIndexed { index, q -> addQuestion(store, survey, q, index) }
        return survey
    }

    /** Append one question to [survey] at [sortOrder]. */
    fun addQuestion(
        store: DesktopStore,
        survey: JSONObject,
        question: SurveyQuestion,
        sortOrder: Int,
    ): JSONObject = store.newRow(T.QUESTIONS) {
        put("surveyId", survey.optLong("id"))
        put("surveyUid", survey.optString("uid"))
        put("prompt", question.prompt.trim())
        put("type", SurveyCodec.typeTag(question.type))      // the phone's word for it
        // Scale bounds, labels and options ride in config — the same encoding
        // the phone reads, produced by the same codec.
        put("config", SurveyCodec.encodeQuestionConfig(question))
        put("sortOrder", sortOrder)
        put("isRequired", question.isRequired)
    }

    /**
     * Replace a survey's questions with [questions].
     *
     * Questions are tombstoned rather than dropped: an answer names its
     * question by uid, so a past sitting must still be able to find the
     * question it answered. Deleting the row outright would leave old
     * responses rendering against nothing.
     */
    fun updateSurvey(
        store: DesktopStore,
        survey: JSONObject,
        title: String,
        description: String?,
        questions: List<SurveyQuestion>,
    ) {
        store.editRow(T.SURVEYS, survey.optString("uid")) {
            put("title", title.trim())
            if (description.isNullOrBlank()) remove("description") else put("description", description.trim())
        }
        val surveyUid = survey.optString("uid")
        store.rows(T.QUESTIONS)
            .filter { it.isLive && it.optString("surveyUid") == surveyUid }
            .forEach { store.tombstone(T.QUESTIONS, it.optString("uid")) }
        val fresh = store.row(T.SURVEYS, surveyUid) ?: survey
        questions.forEachIndexed { index, q -> addQuestion(store, fresh, q, index) }
    }

    fun archiveSurvey(store: DesktopStore, survey: JSONObject, archived: Boolean) {
        store.editRow(T.SURVEYS, survey.optString("uid")) { put("isArchived", archived) }
    }

    /** Delete a survey. Its responses are left in place — they are RECORD. */
    fun deleteSurvey(store: DesktopStore, survey: JSONObject) {
        store.tombstone(T.SURVEYS, survey.optString("uid"))
    }

    // ── Taking one ──────────────────────────────────────────────────────────

    /**
     * Record one completed sitting.
     *
     * A survey IS a metric (the phone's rule): alongside the response, the
     * survey's own metric gets a plain `true` entry, which is what gives a
     * survey panel its goals, colours and resets like any yes/no. Skipping
     * that entry would leave the panel looking never-used no matter how many
     * times the survey was answered.
     *
     * [questionUidOf] maps a question's local id to its row uid, so each
     * answer can name its question portably.
     */
    fun submitResponse(
        store: DesktopStore,
        survey: JSONObject,
        answers: List<SurveyAnswer>,
        questionUidOf: Map<Long, String>,
        metric: JSONObject? = null,
        /** When it was answered — earlier than now for a start survey prepared ahead. */
        completedAt: Long = System.currentTimeMillis(),
    ): JSONObject {
        val response = store.newRow(T.RESPONSES) {
            stampTz()
            put("surveyId", survey.optLong("id"))
            put("surveyUid", survey.optString("uid"))
            put("completedAt", completedAt)
            if (metric != null) {
                put("metricId", metric.optLong("id"))
                put("metricUid", metric.optString("uid"))
            }
        }
        answers.forEach { a ->
            store.newRow(T.ANSWERS) {
                put("responseId", response.optLong("id"))
                put("responseUid", response.optString("uid"))
                put("questionId", a.questionId)
                questionUidOf[a.questionId]?.let { put("questionUid", it) }
                a.valueNumeric?.let { put("valueNumeric", it) }
                a.valueText?.takeIf { it.isNotBlank() }?.let { put("valueText", it) }
            }
        }
        // The sitting also logs against the survey's metric — see above.
        metric?.let { Ops.logEntry(store, it, valueBool = true) }
        return response
    }

    fun deleteResponse(store: DesktopStore, responseUid: String) {
        store.rows(T.ANSWERS)
            .filter { it.isLive && it.optString("responseUid") == responseUid }
            .forEach { store.tombstone(T.ANSWERS, it.optString("uid")) }
        store.tombstone(T.RESPONSES, responseUid)
    }

    // ── Survey ⇄ metric ─────────────────────────────────────────────────────

    /**
     * The metric that represents [survey] on the home grid, if there is one.
     *
     * Surveys are NOT automatically metrics — that pairing exists only when
     * the user asked for it. This finds the pairing; it never invents one.
     */
    fun metricForSurvey(store: DesktopStore, survey: JSONObject): JSONObject? {
        val uid = survey.optString("uid")
        val id = survey.optLong("id")
        return store.rows(T.METRICS).filter { it.isLive }.firstOrNull {
            it.optString("surveyUid") == uid ||
                (it.optString("inputType") == "SURVEY" && it.optLong("surveyId") == id)
        }
    }

    /**
     * Create the metric (and its panel entry is the phone's job) that pairs
     * with [survey], so a survey built here can be put on the home grid.
     *
     * Names are unique on the phone, so a collision is suffixed the same way
     * its dedup does — "(2)", "(3)" — rather than failing or silently
     * colliding.
     */
    fun createMetricForSurvey(store: DesktopStore, survey: JSONObject): JSONObject {
        val taken = store.rows(T.METRICS).filter { it.isLive }
            .map { it.optString("name") }.toSet()
        val base = survey.optString("title").trim().ifBlank { "Survey" }
        var name = base
        var n = 2
        while (name in taken) { name = "$base ($n)"; n++ }

        return store.newRow(T.METRICS) {
            val now = System.currentTimeMillis()
            put("name", name)
            put("inputType", "SURVEY")
            put("surveyId", survey.optLong("id"))
            put("surveyUid", survey.optString("uid"))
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
    }

    // ── Import / export ─────────────────────────────────────────────────────

    /** Import a survey from its portable string. Null when [text] is not one. */
    fun importSurvey(store: DesktopStore, text: String): JSONObject? {
        val decoded = SurveyCodec.decode(text) ?: return null
        return createSurvey(store, decoded.title, decoded.description, decoded.questions)
    }

    /** The portable form of [survey], for sharing. */
    fun exportSurvey(survey: Survey): String = SurveyCodec.encode(survey)
}
