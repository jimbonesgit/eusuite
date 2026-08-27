package com.eumeter.ui.survey

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Filling a survey in: the draft, what counts as answered, and the answer
 * each draft becomes.
 *
 * These rules are the survey's MEANING, not any one platform's rendering —
 * whether a Likert question is answered, how a multi-select is joined into a
 * stored value, what a date looks like once written down. Lifted out of the
 * Android take-screen ViewModel so the desktop take screen reaches the same
 * answers rather than a second opinion about them; the value conventions are
 * documented once on [SurveyAnswer] and implemented once here.
 */

/** A partly-filled answer, before it becomes a [SurveyAnswer]. */
data class AnswerDraft(
    /** LIKERT: the chosen scale point. */
    val scalePoint: Int? = null,
    /** FREE_RESPONSE. */
    val text: String = "",
    /** NUMERIC — held as text so a half-typed number is not lost. */
    val numericText: String = "",
    /** MULTIPLE_CHOICE: option indices. */
    val selected: Set<Int> = emptySet(),
    /** DATE: UTC-midnight millis, as date pickers report. */
    val dateMillis: Long? = null,
    /** TIME. */
    val timeHour: Int? = null,
    val timeMinute: Int? = null,
)

/** Has [question] been given an answer that can actually be stored? */
fun SurveyQuestion.isAnsweredBy(draft: AnswerDraft?): Boolean {
    if (draft == null) return false
    return when (type) {
        SurveyQuestion.Type.LIKERT          -> draft.scalePoint != null
        SurveyQuestion.Type.MULTIPLE_CHOICE -> draft.selected.isNotEmpty()
        SurveyQuestion.Type.FREE_RESPONSE   -> draft.text.isNotBlank()
        SurveyQuestion.Type.NUMERIC         -> draft.numericText.trim().toDoubleOrNull() != null
        SurveyQuestion.Type.DATE            -> draft.dateMillis != null
        SurveyQuestion.Type.TIME            -> draft.timeHour != null && draft.timeMinute != null
    }
}

/**
 * The required questions still unanswered, in the order they are asked.
 *
 * Only REQUIRED questions block submission — an optional question left blank
 * is a legitimate answer of "nothing", and recording it as an empty row
 * would be a fact the person never stated.
 */
fun Survey.missingRequired(drafts: Map<Long, AnswerDraft>): List<SurveyQuestion> =
    questions.filter { it.isRequired && !it.isAnsweredBy(drafts[it.id]) }

/** The message shown when submission is blocked, or null when it is not. */
fun Survey.validationMessage(drafts: Map<Long, AnswerDraft>): String? {
    val missing = missingRequired(drafts)
    if (missing.isEmpty()) return null
    val which = missing.joinToString { "#${questions.indexOf(it) + 1}" }
    return "Please answer the required question" +
        (if (missing.size > 1) "s" else "") + ": " + which
}

/**
 * Every answered question's answer. Unanswered questions produce nothing —
 * a survey records what was said, not a row per prompt.
 */
fun Survey.answersFrom(drafts: Map<Long, AnswerDraft>): List<SurveyAnswer> =
    questions.mapNotNull { q ->
        drafts[q.id]?.takeIf { q.isAnsweredBy(it) }?.let { q.toAnswer(it) }
    }

/** One draft, as the answer it will be stored as (see [SurveyAnswer]). */
fun SurveyQuestion.toAnswer(draft: AnswerDraft): SurveyAnswer = when (type) {
    SurveyQuestion.Type.LIKERT -> {
        val point = draft.scalePoint!!
        SurveyAnswer(
            questionId   = id,
            valueNumeric = point.toDouble(),
            // The label is stored alongside the number so a past sitting still
            // reads in words after the scale's labels are edited.
            valueText    = pointLabels.getOrNull(point - scaleMin),
        )
    }
    SurveyQuestion.Type.MULTIPLE_CHOICE -> {
        val picked = draft.selected.sorted()
        SurveyAnswer(
            questionId   = id,
            // A single pick is also a number, so single-select surveys stay
            // analysable; a multi-pick has no single number and stores none.
            valueNumeric = picked.singleOrNull()?.toDouble(),
            valueText    = picked.mapNotNull { options.getOrNull(it) }.joinToString("; "),
        )
    }
    SurveyQuestion.Type.FREE_RESPONSE -> SurveyAnswer(
        questionId = id,
        valueText  = draft.text.trim(),
    )
    SurveyQuestion.Type.NUMERIC -> SurveyAnswer(
        questionId   = id,
        valueNumeric = draft.numericText.trim().toDouble(),
    )
    SurveyQuestion.Type.DATE -> SurveyAnswer(
        questionId = id,
        valueText  = isoDate(draft.dateMillis!!),
    )
    SurveyQuestion.Type.TIME -> SurveyAnswer(
        questionId = id,
        valueText  = String.format(Locale.US, "%02d:%02d", draft.timeHour, draft.timeMinute),
    )
}

/** The scale points of a Likert question, low to high. */
val SurveyQuestion.scalePoints: List<Int> get() = (scaleMin..scaleMax).toList()

/** The label for [point], or its number when the scale is unlabelled. */
fun SurveyQuestion.labelForPoint(point: Int): String =
    pointLabels.getOrNull(point - scaleMin)?.takeIf { it.isNotBlank() } ?: point.toString()

/** How an answer reads back to a person. */
fun SurveyAnswer.display(question: SurveyQuestion?): String = when {
    !valueText.isNullOrBlank() -> valueText
    valueNumeric != null -> {
        val n = valueNumeric
        if (n == n.toLong().toDouble()) n.toLong().toString() else n.toString()
    }
    else -> "—"
}.let { shown ->
    // A Likert answer reads best as "2 · Several days" when it has both.
    if (question?.type == SurveyQuestion.Type.LIKERT &&
        valueNumeric != null && !valueText.isNullOrBlank()
    ) "${valueNumeric.toLong()} · $valueText" else shown
}

// Date pickers report UTC-midnight millis, so the ISO date is formatted in
// UTC — formatting locally would shift the date by a day west of Greenwich.
private fun isoDate(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }
        .format(Date(millis))
