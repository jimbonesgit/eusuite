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
    data object Log      : Screen("log?metricId={metricId}&tag={tag}&surveyId={surveyId}") {
        val baseRoute = "log"
        fun route(metricId: Long) = "log?metricId=$metricId"
        /** The log on the entries that carry [tag] (Manage tags). */
        fun routeForTag(tag: String) = "log?tag=${android.net.Uri.encode(tag)}"
        /** The log on the answers given to one survey (Manage surveys). */
        fun routeForSurvey(surveyId: Long) = "log?surveyId=$surveyId"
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

    data object CreateMetric : Screen(
        "manage/metric/create?targetPanelId={targetPanelId}&initialType={initialType}",
    ) {
        /** Route with no compound-panel target (creates a standalone panel). */
        val baseRoute = "manage/metric/create"
        /** Route that adds the new metric directly into [panelId]. */
        fun routeInPanel(panelId: Long) = "manage/metric/create?targetPanelId=$panelId"
        /** Route with the type DECIDED BY THE MENU — the add chooser names
         *  room / standing note / alarm / spacer directly, so the form opens
         *  already being that thing and never shows a type picker. */
        fun routeForType(type: String) = "manage/metric/create?initialType=$type"
    }

    // ── Settings sub-routes ──────────────────────────────────────────────────
    data object ManageTags : Screen("settings/tags")
    data object ManageCabinets : Screen("settings/cabinets")
    /** Every goal in the record, by where things live (ui-core goal/ManageGoals). */
    data object ManageGoals : Screen("settings/goals")

    // ── Routines (docs/ROUTINES.md) ──────────────────────────────────────────
    /** Settings › Routines: every routine, in the order they were made. */
    data object Routines : Screen("settings/routines")

    /** One routine's editor; no uid = a new one, [alarm] = pre-filled "when this alarm is turned off". */
    data object RoutineEditor : Screen("settings/routines/edit?uid={uid}&alarm={alarm}") {
        fun route(uid: String) = "settings/routines/edit?uid=$uid"
        val newRoute = "settings/routines/edit"
        fun routeForAlarm(metricId: Long) = "settings/routines/edit?alarm=$metricId"
    }

    /** A routine's Ask: the metric's input on its own, opened from the routine's notification. */
    data object RoutineAsk : Screen("routines/ask/{metricId}?routine={routine}") {
        fun route(metricId: Long, routineUid: String) = "routines/ask/$metricId?routine=$routineUid"
    }

    /** Power-user docs: exactly how each metric type records its rows. */
    data object DataDocs : Screen("settings/how-data-is-recorded")

    /** Settings › What is recorded (docs/TRACKED.md): every kind of data the family keeps or sends, with its switch. */
    data object Tracked : Screen("settings/what-is-recorded")

    /** First-launch tour; replayable from Settings. */
    data object Tutorial : Screen("tutorial")

    // ── Per-metric data view ─────────────────────────────────────────────────
    data object MetricData : Screen("data/metric/{metricId}") {
        fun route(metricId: Long) = "data/metric/$metricId"
    }

    // ── Note editor ──────────────────────────────────────────────────────────
    data object NoteEditor : Screen("note/{metricId}?entryId={entryId}") {
        fun route(metricId: Long) = "note/$metricId"
        /** The SAME editor on one past version (a submitted day): what it
         *  saves goes into that version, in place. */
        fun routeVersion(metricId: Long, entryId: Long) = "note/$metricId?entryId=$entryId"
    }

    // ── Reminder manager ─────────────────────────────────────────────────────
    /** The set of reminders behind one reminder panel — a tap on the panel opens it. */
    data object ReminderManager : Screen("reminders/{metricId}") {
        fun route(metricId: Long) = "reminders/$metricId"
    }

    // ── Surveys ──────────────────────────────────────────────────────────────
    // Hub reached from Settings; survey panels on Home open SurveyTake; survey
    // response rows in the Log open SurveyResponse.
    data object Surveys : Screen("surveys")

    data object SurveyBuilder : Screen("surveys/builder?surveyId={surveyId}&autoPanel={autoPanel}") {
        /** Route for building a brand-new survey (no metric/panel attached). */
        val baseRoute = "surveys/builder"
        /** Route for editing an existing survey. */
        fun route(surveyId: Long) = "surveys/builder?surveyId=$surveyId"
        /** Create-metric flow: the survey also creates its metric + panel. */
        val autoPanelRoute = "surveys/builder?autoPanel=true"
    }

    /** One room session's own record: its entries and captures, editable. */
    data object SessionDetail : Screen("log/session/{sessionId}?at={at}&find={find}") {
        fun route(sessionId: Long) = "log/session/$sessionId"
        /** From a find: open at the place the words are, and light them. */
        fun route(sessionId: Long, at: String?, find: String) =
            if (at == null) route(sessionId) else "log/session/$sessionId?at=${android.net.Uri.encode(at)}&find=${android.net.Uri.encode(find)}"
    }

    /** The quick-notes navigator: every loose thought, searchable together. */
    data object QuickNotes : Screen("log/quick-notes")

    /** Period reports, navigable by the period shapes the user defined. */
    data object PeriodReports : Screen("log/period-reports")

    /** A room's own data space: sessions on top, its metrics a tier below. */
    data object RoomDetail : Screen("log/room/{roomId}") {
        fun route(roomId: Long) = "log/room/$roomId"
    }

    data object SurveyTake : Screen("surveys/{surveyId}/take") {
        fun route(surveyId: Long) = "surveys/$surveyId/take"
    }

    data object SurveyResponse : Screen("surveys/response/{responseId}") {
        fun route(responseId: Long) = "surveys/response/$responseId"
    }
}
