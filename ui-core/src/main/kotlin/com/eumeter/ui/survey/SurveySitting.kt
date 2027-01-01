package com.eumeter.ui.survey

/**
 * ONE SITTING READ BACK: its questions with what was answered (2027-01-01). Plain, so it can be tested.
 */
object SurveySitting {
    data class Asked(val question: SurveyQuestion, /** Taken out of the survey since. */ val gone: Boolean)
    data class Said(val prompt: String, /** null: skipped. */ val answer: String?)

    /**
     * The questions of a sitting. An answer keeps its question also when the survey was edited since: editing a
     * survey on the computer writes its questions anew, and a page that knew only today's showed a dash for every
     * answer given before. A sitting with an answer to a question that is gone shows what was answered; what the
     * survey asks today was not asked then.
     */
    fun items(asked: List<Asked>, answers: List<SurveyAnswer>): List<Pair<SurveyQuestion, SurveyAnswer?>> {
        val byQuestion = answers.associateBy { it.questionId }
        val old = asked.any { it.gone && it.question.id in byQuestion }
        return asked.filter { it.question.id in byQuestion || (!it.gone && !old) }
            .map { it.question to byQuestion[it.question.id] }
    }

    /** What was answered, in words; null when nothing was. Whatever column holds it: a type lost on the way loses no answer. */
    fun answer(question: SurveyQuestion, a: SurveyAnswer?): String? {
        if (a == null) return null
        val text = a.valueText?.takeIf { it.isNotBlank() }
        val number = a.valueNumeric?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }
        return when (question.type) {
            SurveyQuestion.Type.LIKERT -> if (number != null && text != null && text != number) "$number: $text" else number ?: text
            SurveyQuestion.Type.NUMERIC -> number ?: text
            SurveyQuestion.Type.MULTIPLE_CHOICE -> text ?: a.valueNumeric?.toInt()?.let { question.options.getOrNull(it) } ?: number
            else -> text ?: number
        }
    }

    fun said(asked: List<Asked>, answers: List<SurveyAnswer>): List<Said> =
        items(asked, answers).map { (q, a) -> Said(q.prompt, answer(q, a)) }
}
