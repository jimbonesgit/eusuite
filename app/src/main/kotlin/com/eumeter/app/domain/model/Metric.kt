package com.eumeter.app.domain.model

data class Metric(
    val id: Long = 0,
    val name: String,
    val inputType: InputType,
    val surveyId: Long? = null,
    val config: String? = null,
    val unit: String? = null,
    val icon: String? = null,
    val colorHex: String? = null,
    val description: String? = null,
    val groupTag: String? = null,
    val editLockMode: EditLockMode = EditLockMode.GRACE_WINDOW,
    val editGraceMinutes: Int? = 5,
    val isArchived: Boolean = false,
) {
    enum class InputType {
        BOOLEAN, NUMERIC, INTEGER, STRING, MULTIPLE_CHOICE, SURVEY;

        val displayName: String get() = when (this) {
            BOOLEAN         -> "Yes / No"
            NUMERIC         -> "Number"
            INTEGER         -> "Number"   // treated as NUMERIC with accumulate; hidden from picker
            STRING          -> "Text"
            MULTIPLE_CHOICE -> "Multiple Choice"
            SURVEY          -> "Survey"
        }
    }

    enum class EditLockMode {
        GRACE_WINDOW, ALWAYS_EDITABLE
    }
}
