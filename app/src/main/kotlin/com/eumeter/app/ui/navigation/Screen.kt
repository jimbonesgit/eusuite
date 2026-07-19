package com.eumeter.app.ui.navigation

/**
 * Navigation destinations for eumeter.
 *
 * Nav model (confirmed): Home is the primary surface. No bottom nav tabs.
 * Secondary screens are reached via the corner icon on the Home screen.
 */
sealed class Screen(val route: String) {

    // ── Primary ───────────────────────────────────────────────────────────────
    data object Home : Screen("home")

    // ── Secondary (corner icon) ───────────────────────────────────────────────
    /** Optional [metricId] pre-filters the log to that metric's entries. */
    data object Log      : Screen("log?metricId={metricId}") {
        val baseRoute = "log"
        fun route(metricId: Long) = "log?metricId=$metricId"
    }

    /** The manage hub: Metrics / Surveys / Tags sections; `tab` picks the landing section. */
    data object Manage   : Screen("manage?tab={tab}") {
        val baseRoute = "manage"
        fun route(tab: String) = "manage?tab=$tab"
    }

    data object Settings : Screen("settings")

    // ── Manage sub-routes ─────────────────────────────────────────────────────
    data object MetricDetail : Screen("manage/metric/{metricId}") {
        fun route(metricId: Long) = "manage/metric/$metricId"
    }

    data object CreateMetric : Screen("manage/metric/create?targetPanelId={targetPanelId}") {
        /** Route with no compound-panel target (creates a standalone panel). */
        val baseRoute = "manage/metric/create"
        /** Route that adds the new metric directly into [panelId]. */
        fun routeInPanel(panelId: Long) = "manage/metric/create?targetPanelId=$panelId"
    }

    // ── Settings sub-routes ──────────────────────────────────────────────────
    data object ManageTags : Screen("settings/tags")

    // ── Note editor ──────────────────────────────────────────────────────────
    data object NoteEditor : Screen("note/{metricId}") {
        fun route(metricId: Long) = "note/$metricId"
    }

    // ── Surveys ──────────────────────────────────────────────────────────────
    // Hub reached from Settings; survey panels on Home open SurveyTake; survey
    // response rows in the Log open SurveyResponse.
    data object Surveys : Screen("surveys")

    data object SurveyBuilder : Screen("surveys/builder?surveyId={surveyId}") {
        /** Route for building a brand-new survey. */
        val baseRoute = "surveys/builder"
        /** Route for editing an existing survey. */
        fun route(surveyId: Long) = "surveys/builder?surveyId=$surveyId"
    }

    data object SurveyTake : Screen("surveys/{surveyId}/take") {
        fun route(surveyId: Long) = "surveys/$surveyId/take"
    }

    data object SurveyResponse : Screen("surveys/response/{responseId}") {
        fun route(responseId: Long) = "surveys/response/$responseId"
    }
}
