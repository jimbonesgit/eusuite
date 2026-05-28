package com.eumeter.app.domain.model

data class Metric(
    val id: Long = 0,
    val name: String,
    val inputType: InputType,
    val surveyId: Long? = null,
    val config: String? = null,
    val unit: String? = null,
    val icon: String? = null,
    // Two-slot colour model (see docs/design-system/COLOUR.md):
    //   completeColorHex   — shown when the metric's goal is met (default amber).
    //   incompleteColorHex — shown when there is a goal and it is not met
    //                        (default warm grey — the legacy `BoolFalseDefault`).
    // For metrics with no goal defined, renderers should fall back to the
    // complete colour (the metric's identity colour).
    val completeColorHex: String? = null,
    val incompleteColorHex: String? = null,
    val description: String? = null,
    val groupTag: String? = null,
    val tags: String? = null,
    val editLockMode: EditLockMode = EditLockMode.GRACE_WINDOW,
    val editGraceMinutes: Int? = 5,
    val isArchived: Boolean = false,
    val createdAt: Long = 0L,
    val lifecycleLog: String? = null,
) {
    enum class InputType {
        BOOLEAN, NUMERIC, INTEGER, STRING, MULTIPLE_CHOICE, SURVEY, SPACER;

        val displayName: String get() = when (this) {
            BOOLEAN         -> "Yes / No"
            NUMERIC         -> "Number"
            INTEGER         -> "Number"   // treated as NUMERIC with accumulate; hidden from picker
            STRING          -> "Text"
            MULTIPLE_CHOICE -> "Multiple Choice"
            SURVEY          -> "Survey"
            SPACER          -> "Spacer"
        }
    }

    enum class EditLockMode {
        GRACE_WINDOW, ALWAYS_EDITABLE
    }
}
