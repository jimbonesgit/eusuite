package com.eumeter.app.domain.model

/**
 * The result of evaluating a [GoalExpr]. See docs/GOAL_LOGIC_SPEC.md §1.1.
 *
 * @param saturation [0.0, 1.0] — how far toward the goal being met.
 * @param met        saturation >= 1.0.
 * @param dimState   UI-only signal. True when [met] but no qualifying entry exists in the
 *                   current reset period of the owning metric/panel. Never persisted;
 *                   never used as an analytic signal (see GOAL_LOGIC_SPEC.md §1.1).
 */
data class GoalResult(
    val saturation: Float,
    val met:        Boolean,
    val dimState:   Boolean,
) {
    companion object {
        val UNMET = GoalResult(saturation = 0f, met = false, dimState = false)
        val MET   = GoalResult(saturation = 1f, met = true,  dimState = false)
        val DIM   = GoalResult(saturation = 0.85f, met = true, dimState = true)
    }
}
