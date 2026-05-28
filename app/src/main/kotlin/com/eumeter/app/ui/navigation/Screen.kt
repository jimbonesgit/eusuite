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
    data object Log      : Screen("log")
    data object Manage   : Screen("manage")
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
}
