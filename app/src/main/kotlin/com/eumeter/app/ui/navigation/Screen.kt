package com.eumeter.app.ui.navigation

/**
 * All navigation destinations in the app.
 *
 * Structure mirrors the bottom-nav sections:
 *   Home (quick check-in) → Log → Surveys → Insights
 *
 * Nested routes (e.g. survey editor, entry detail) live under their parent.
 */
sealed class Screen(val route: String) {
    // ── Bottom nav roots ─────────────────────────────────────────────────────
    data object Home        : Screen("home")
    data object Log         : Screen("log")
    data object Surveys     : Screen("surveys")
    data object Insights    : Screen("insights")

    // ── Log sub-routes ────────────────────────────────────────────────────────
    data object EntryDetail : Screen("log/entry/{entryId}") {
        fun route(entryId: Long) = "log/entry/$entryId"
    }

    // ── Survey sub-routes ─────────────────────────────────────────────────────
    data object SurveyEditor   : Screen("surveys/editor/{surveyId}") {
        fun create()               = "surveys/editor/new"
        fun edit(surveyId: Long)   = "surveys/editor/$surveyId"
    }
    data object SurveyFill     : Screen("surveys/fill/{surveyId}") {
        fun route(surveyId: Long) = "surveys/fill/$surveyId"
    }
}
