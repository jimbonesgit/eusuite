package com.eumeter.ui.room

import com.eumeter.ui.survey.Survey
import com.eumeter.ui.survey.SurveyAnswer
import com.eumeter.ui.survey.SurveyQuestion
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * A room's START SURVEY FILLED IN AHEAD (Jim, 2026-11-19: "pre-fill the
 * session survey so then its just a matter of hitting start").
 *
 * WHERE IT LIVES: on this device only, outside every record. A prepared
 * survey is not yet a fact about any sitting — it becomes one, as the ONE
 * real survey response linked to the session (startSurveyResponseId /
 * startSurveyResponseUid), at the moment Start is pressed. That is the
 * only route a start response has into the room's record (RoomScope
 * closes over responses through sessions), so a response row written at
 * prepare time would have had no session to chain through and would have
 * stayed in the MAIN record — room content where it must never be. Kept
 * here instead, nothing exists twice and nothing leaks: Start writes the
 * row once, with [answeredAt] as its time ("the time of survey of course
 * can be remembered"), and clears the draft.
 *
 * [surveyKey] names the survey the answers were given to (the platform's
 * own handle for the room's start survey). The room's survey changing
 * after preparing is handled by [decide]: answers to questions that no
 * longer exist, or values the question no longer accepts, are dropped, and
 * Start asks again whenever what is left does not answer every required
 * question.
 */
data class PreparedStartSurvey(
    val surveyKey: String,
    val answeredAt: Long,
    val answers: List<SurveyAnswer>,
)

object PreparedStartSurveys {

    fun encode(p: PreparedStartSurvey): String = JSONObject()
        .put("v", 1)
        .put("surveyKey", p.surveyKey)
        .put("answeredAt", p.answeredAt)
        .put("answers", JSONArray().also { arr ->
            p.answers.forEach { a ->
                arr.put(JSONObject().apply {
                    put("questionId", a.questionId)
                    a.valueNumeric?.let { put("valueNumeric", it) }
                    a.valueText?.let { put("valueText", it) }
                })
            }
        })
        .toString()

    fun decode(s: String?): PreparedStartSurvey? {
        if (s.isNullOrBlank()) return null
        return runCatching {
            val o = JSONObject(s)
            val arr = o.optJSONArray("answers") ?: JSONArray()
            PreparedStartSurvey(
                surveyKey = o.getString("surveyKey"),
                answeredAt = o.getLong("answeredAt"),
                answers = (0 until arr.length()).mapNotNull { i ->
                    val a = arr.optJSONObject(i) ?: return@mapNotNull null
                    SurveyAnswer(
                        questionId = a.optLong("questionId", -1L).takeIf { it > 0 } ?: return@mapNotNull null,
                        valueNumeric = if (a.has("valueNumeric")) a.optDouble("valueNumeric") else null,
                        valueText = a.optString("valueText", "").takeIf { a.has("valueText") },
                    )
                },
            )
        }.getOrNull()
    }

    /** Does [a] still answer [q] as the survey stands now? */
    fun stillFits(q: SurveyQuestion, a: SurveyAnswer): Boolean = when (q.type) {
        SurveyQuestion.Type.LIKERT -> {
            val v = a.valueNumeric
            v != null && v == Math.floor(v) && v.toInt() in q.scaleMin..q.scaleMax
        }
        SurveyQuestion.Type.NUMERIC -> a.valueNumeric?.isFinite() == true
        SurveyQuestion.Type.MULTIPLE_CHOICE -> {
            val picked = splitChoices(a.valueText)
            picked.isNotEmpty() && picked.all { it in q.options } &&
                (q.allowMultiple || picked.size == 1)
        }
        else -> !a.valueText.isNullOrBlank()
    }

    /** A stored multiple-choice value's picks ("|" from the start sheet, "; " from the take screen). */
    fun splitChoices(text: String?): List<String> =
        text.orEmpty().split("|").flatMap { it.split("; ") }.map { it.trim() }.filter { it.isNotEmpty() }

    /** The prepared answers that still fit [survey], in the survey's question order. */
    fun fit(prepared: PreparedStartSurvey, survey: Survey): List<SurveyAnswer> {
        val byQ = prepared.answers.associateBy { it.questionId }
        return survey.questions.mapNotNull { q -> byQ[q.id]?.takeIf { stillFits(q, it) } }
    }

    /** What pressing Start does, given what is prepared. */
    sealed interface Decision {
        /** Start now, with these answers recorded at [answeredAt]. */
        data class StartNow(val answers: List<SurveyAnswer>, val answeredAt: Long) : Decision
        /** Show the survey, filled with [initial]; [preparedAt] when something was prepared. */
        data class Ask(val initial: List<SurveyAnswer>, val preparedAt: Long?) : Decision
    }

    /**
     * Start with [prepared] when it was given to THIS survey ([surveyKey])
     * and still answers every required question; otherwise ask, carrying
     * over whatever still fits. Nothing prepared, or nothing that fits at
     * all, asks with an empty survey as before.
     */
    fun decide(prepared: PreparedStartSurvey?, surveyKey: String, survey: Survey): Decision {
        if (prepared == null || prepared.surveyKey != surveyKey) return Decision.Ask(emptyList(), null)
        val kept = fit(prepared, survey)
        val answered = kept.map { it.questionId }.toSet()
        val requiredMet = survey.questions.filter { it.isRequired }.all { it.id in answered }
        return if (requiredMet && kept.isNotEmpty()) Decision.StartNow(kept, prepared.answeredAt)
        else Decision.Ask(kept, prepared.answeredAt.takeIf { kept.isNotEmpty() })
    }

    /** "14:05" today, "Tue 14:05" this week, "12 Nov 14:05" before. */
    fun whenLabel(answeredAt: Long, now: Long = System.currentTimeMillis()): String {
        val a = Calendar.getInstance().apply { timeInMillis = answeredAt }
        val n = Calendar.getInstance().apply { timeInMillis = now }
        val sameDay = a.get(Calendar.YEAR) == n.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == n.get(Calendar.DAY_OF_YEAR)
        // the clock hidden (EuClock): the day alone
        val hidden = com.eumeter.look.EuClock.hidden
        if (hidden && sameDay) return "today"
        val pattern = when {
            sameDay -> "HH:mm"
            now - answeredAt in 0 until 6L * 24 * 3_600_000 -> if (hidden) "EEE" else "EEE HH:mm"
            a.get(Calendar.YEAR) == n.get(Calendar.YEAR) -> if (hidden) "yyyy/MM/dd" else "yyyy/MM/dd HH:mm"
            else -> if (hidden) com.eumeter.common.EuDate.PATTERN else com.eumeter.common.EuDate.withTime()
        }
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(answeredAt))
    }
}
