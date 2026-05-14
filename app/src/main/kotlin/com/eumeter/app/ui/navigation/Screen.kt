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

    // ── Log sub-routes ────────────────────────────────────────────────────────
    data object EntryDetail : Screen("log/entry/{entryId}") {
        fun route(entryId: Long) = "log/entry/$entryId"
    }

    // ── Manage sub-routes ─────────────────────────────────────────────────────
    data object MetricDetail : Screen("manage/metric/{metricId}") {
        fun route(metricId: Long) = "manage/metric/$metricId"
    }

    data object CreateMetric : Screen("manage/metric/create")
}
