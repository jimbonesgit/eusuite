package com.eumeter.app.domain.model

/**
 * Survey domain model.
 *
 * A survey is an ordered list of questions of the standard entry types (Likert,
 * multiple choice, free response, numeric, date, time). Surveys are designed to be
 * portable: [com.eumeter.app.domain.SurveyCodec] encodes/decodes a survey definition
 * to a compact JSON string so validated questionnaires (PHQ-9, GAD-7, …) can be
 * shared and imported directly.
 */
data class Survey(
    val id: Long = 0,
    val title: String,
    val description: String? = null,
    val questions: List<SurveyQuestion> = emptyList(),
    val isArchived: Boolean = false,
    val createdAt: Long = 0L,
)

data class SurveyQuestion(
    val id: Long = 0,
    val prompt: String,
    val type: Type,
    val isRequired: Boolean = false,
    // ── Likert ────────────────────────────────────────────────────────────────
    // Scale runs scaleMin..scaleMax inclusive. When pointLabels is non-empty and
    // its size equals the number of scale points, each point shows its label
    // (e.g. PHQ-9's "Not at all" … "Nearly every day").
    val scaleMin: Int = 1,
    val scaleMax: Int = 5,
    val pointLabels: List<String> = emptyList(),
    // ── Multiple choice ───────────────────────────────────────────────────────
    val options: List<String> = emptyList(),
    val allowMultiple: Boolean = false,
) {
    enum class Type {
        LIKERT, MULTIPLE_CHOICE, FREE_RESPONSE, NUMERIC, DATE, TIME;

        val displayName: String get() = when (this) {
            LIKERT          -> "Likert Scale"
            MULTIPLE_CHOICE -> "Multiple Choice"
            FREE_RESPONSE   -> "Free Response"
            NUMERIC         -> "Number"
            DATE            -> "Date"
            TIME            -> "Time"
        }
    }
}

/** One completed sitting of a survey, with one answer per answered question. */
data class SurveyResponse(
    val id: Long = 0,
    val surveyId: Long,
    val metricId: Long? = null,
    val completedAt: Long,
    val answers: List<SurveyAnswer> = emptyList(),
)

/**
 * A single answer. Value conventions by question type:
 *  - LIKERT           → valueNumeric = chosen point; valueText = its label if any
 *  - MULTIPLE_CHOICE  → valueText = selected option(s), "; "-joined
 *  - FREE_RESPONSE    → valueText
 *  - NUMERIC          → valueNumeric
 *  - DATE             → valueText ISO date ("2026-07-07")
 *  - TIME             → valueText 24h clock ("14:30")
 */
data class SurveyAnswer(
    val id: Long = 0,
    val questionId: Long,
    val valueNumeric: Double? = null,
    val valueText: String? = null,
)
