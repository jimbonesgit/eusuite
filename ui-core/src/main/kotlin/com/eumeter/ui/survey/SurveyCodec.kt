package com.eumeter.ui.survey

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Compact, portable survey format ("eumeter.survey" v1).
 *
 * A survey definition round-trips through a single JSON string so it can be copied,
 * shared, and imported anywhere. Short keys keep the payload small enough to paste
 * in a message. Example:
 *
 * ```json
 * {"fmt":"eumeter.survey","v":1,"title":"PHQ-9","desc":"…","q":[
 *   {"t":"likert","p":"Little interest or pleasure in doing things","min":0,"max":3,
 *    "labels":["Not at all","Several days","More than half the days","Nearly every day"]},
 *   {"t":"choice","p":"…","opts":["A","B"],"multi":false},
 *   {"t":"text","p":"Anything else?"},
 *   {"t":"num","p":"Hours of sleep last night"},
 *   {"t":"date","p":"Date of last appointment"},
 *   {"t":"time","p":"Usual bedtime"}
 * ]}
 * ```
 *
 * Decoding is tolerant: unknown keys are ignored, missing optionals fall back to
 * defaults. Database ids are never part of the portable form.
 */
object SurveyCodec {

    const val FORMAT = "eumeter.survey"
    const val VERSION = 1

    // ── Portable survey string ──────────────────────────────────────────────────

    fun encode(survey: Survey): String {
        val root = JSONObject()
        root.put("fmt", FORMAT)
        root.put("v", VERSION)
        root.put("title", survey.title)
        survey.description?.takeIf { it.isNotBlank() }?.let { root.put("desc", it) }
        val questions = JSONArray()
        survey.questions.forEach { questions.put(encodeQuestion(it)) }
        root.put("q", questions)
        return root.toString()
    }

    /** Returns the decoded survey (with all ids zeroed), or null if [text] is not a valid survey. */
    fun decode(text: String): Survey? {
        val root = try { JSONObject(text.trim()) } catch (e: JSONException) { return null }
        if (root.optString("fmt") != FORMAT) return null
        val title = root.optString("title").trim()
        if (title.isEmpty()) return null
        val questionsJson = root.optJSONArray("q") ?: JSONArray()
        val questions = buildList {
            for (i in 0 until questionsJson.length()) {
                val q = questionsJson.optJSONObject(i) ?: continue
                add(decodeQuestion(q) ?: continue)
            }
        }
        return Survey(
            title       = title,
            description = root.optString("desc").takeIf { it.isNotBlank() },
            questions   = questions,
        )
    }

    // ── Question ↔ JSON (also used for QuestionEntity.config storage) ───────────

    fun encodeQuestion(q: SurveyQuestion): JSONObject {
        val obj = JSONObject()
        obj.put("t", typeTag(q.type))
        obj.put("p", q.prompt)
        if (q.isRequired) obj.put("req", true)
        when (q.type) {
            SurveyQuestion.Type.LIKERT -> {
                obj.put("min", q.scaleMin)
                obj.put("max", q.scaleMax)
                if (q.pointLabels.isNotEmpty()) {
                    obj.put("labels", JSONArray(q.pointLabels))
                }
            }
            SurveyQuestion.Type.MULTIPLE_CHOICE -> {
                obj.put("opts", JSONArray(q.options))
                if (q.allowMultiple) obj.put("multi", true)
            }
            else -> Unit
        }
        return obj
    }

    fun decodeQuestion(obj: JSONObject): SurveyQuestion? {
        val type = typeFromTag(obj.optString("t")) ?: return null
        val prompt = obj.optString("p").trim()
        if (prompt.isEmpty()) return null
        return SurveyQuestion(
            prompt        = prompt,
            type          = type,
            isRequired    = obj.optBoolean("req", false),
            scaleMin      = obj.optInt("min", 1),
            scaleMax      = obj.optInt("max", 5),
            pointLabels   = obj.optJSONArray("labels").toStringList(),
            options       = obj.optJSONArray("opts").toStringList(),
            allowMultiple = obj.optBoolean("multi", false),
        )
    }

    /** Type-specific config for QuestionEntity.config (prompt/type/required live in columns). */
    fun encodeQuestionConfig(q: SurveyQuestion): String {
        val obj = JSONObject()
        when (q.type) {
            SurveyQuestion.Type.LIKERT -> {
                obj.put("min", q.scaleMin)
                obj.put("max", q.scaleMax)
                if (q.pointLabels.isNotEmpty()) obj.put("labels", JSONArray(q.pointLabels))
            }
            SurveyQuestion.Type.MULTIPLE_CHOICE -> {
                obj.put("opts", JSONArray(q.options))
                if (q.allowMultiple) obj.put("multi", true)
            }
            else -> Unit
        }
        return obj.toString()
    }

    fun applyQuestionConfig(q: SurveyQuestion, config: String): SurveyQuestion {
        val obj = try { JSONObject(config) } catch (e: JSONException) { return q }
        return q.copy(
            scaleMin      = obj.optInt("min", q.scaleMin),
            scaleMax      = obj.optInt("max", q.scaleMax),
            pointLabels   = obj.optJSONArray("labels").toStringList(),
            options       = obj.optJSONArray("opts").toStringList(),
            allowMultiple = obj.optBoolean("multi", false),
        )
    }

    fun typeTag(type: SurveyQuestion.Type): String = when (type) {
        SurveyQuestion.Type.LIKERT          -> "likert"
        SurveyQuestion.Type.MULTIPLE_CHOICE -> "choice"
        SurveyQuestion.Type.FREE_RESPONSE   -> "text"
        SurveyQuestion.Type.NUMERIC         -> "num"
        SurveyQuestion.Type.DATE            -> "date"
        SurveyQuestion.Type.TIME            -> "time"
    }

    /** The type a stored [tag] names. The computer wrote the type's own name ("LIKERT") until 2027-01-01, so a survey
     *  made there lost its types on the phone and the other way round, and its answers read as blank: both are read. */
    fun typeFromTag(tag: String): SurveyQuestion.Type? = when (tag) {
        "likert" -> SurveyQuestion.Type.LIKERT
        "choice" -> SurveyQuestion.Type.MULTIPLE_CHOICE
        "text"   -> SurveyQuestion.Type.FREE_RESPONSE
        "num"    -> SurveyQuestion.Type.NUMERIC
        "date"   -> SurveyQuestion.Type.DATE
        "time"   -> SurveyQuestion.Type.TIME
        else     -> SurveyQuestion.Type.entries.firstOrNull { it.name == tag }
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList { for (i in 0 until length()) add(optString(i)) }
    }
}
