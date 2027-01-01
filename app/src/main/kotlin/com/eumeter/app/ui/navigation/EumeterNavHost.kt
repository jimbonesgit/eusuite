package com.eumeter.app.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import com.eumeter.ui.PanelOriginStore
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.eumeter.app.ui.screens.home.HomeScreen

import com.eumeter.app.ui.screens.log.LogScreen
import com.eumeter.app.ui.screens.manage.CreateMetricScreen
import com.eumeter.app.ui.screens.manage.ManageScreen
import com.eumeter.app.ui.screens.manage.MetricDetailScreen
import com.eumeter.app.ui.screens.note.NoteEditorScreen
import com.eumeter.app.ui.screens.settings.ManageTagsScreen
import com.eumeter.app.ui.screens.settings.SettingsScreen
import com.eumeter.app.ui.screens.survey.SurveyBuilderScreen
import com.eumeter.app.ui.screens.survey.SurveyResponseScreen
import com.eumeter.app.ui.screens.survey.SurveyTakeScreen
import com.eumeter.app.ui.screens.survey.SurveysScreen

@Composable
fun EumeterNavHost(navController: NavHostController, modifier: Modifier = Modifier) {
    // SEARCH EVERYTHING from a screen that isn't home: back to home (in the
    // work task that is leaving it), and home opens its search.
    fun searchEverything() {
        com.eumeter.app.ui.screens.home.HomeNudge.openSearch.value = System.currentTimeMillis()
        if (!navController.popBackStack(Screen.Home.route, inclusive = false)) navController.navigate(Screen.Home.route)
    }
    // A routine tile's "Edit the routine" (its tile sheet): the routine's own editor.
    androidx.compose.runtime.DisposableEffect(navController) {
        com.eumeter.ui.routine.RoutineTiles.edit = { uid -> navController.navigate(Screen.RoutineEditor.route(uid)) }
        onDispose { com.eumeter.ui.routine.RoutineTiles.edit = null }
    }
    NavHost(
        navController      = navController,
        startDestination   = Screen.Home.route,
        modifier           = modifier,
        // Defaults: a quick fade-over. The incoming screen fades in ABOVE the
        // outgoing one, which stays stationary (exit None → no black flash;
        // a heavy first composition hides behind the alpha ramp instead of
        // reading as a hang between two screens). Pops fade the leaving
        // screen away. Destinations with their own character (slide-up
        // forms, the note pop-out) override these.
        // As simple as possible (Jim): a plain, quick, SYMMETRIC crossfade
        // both ways — no asymmetric None branches (their instant swaps read
        // as glitches on heavier screens like Settings).
        enterTransition    = { if (com.eumeter.app.WorkTask.skipEnter()) EnterTransition.None else fadeIn(tween(150)) },
        exitTransition     = { fadeOut(tween(150)) },
        popEnterTransition = { fadeIn(tween(150)) },
        popExitTransition  = { fadeOut(tween(150)) },
    ) {
        composable(Screen.Home.route) {
            // While eumeter is the phone's home, what opens from the grid
            // opens in the work task so Recents can switch back to it
            // (see WorkTask); otherwise it navigates in place as ever.
            val homeCtx = androidx.compose.ui.platform.LocalContext.current
            fun go(route: String) {
                if (!com.eumeter.app.WorkTask.openFromHome(homeCtx, route)) navController.navigate(route)
            }
            HomeScreen(
                onNavigateToManage    = { go(Screen.Manage.baseRoute) },
                onCreatePanel         = { type ->
                    go(
                        if (type == null) Screen.CreateMetric.baseRoute
                        else Screen.CreateMetric.routeForType(type),
                    )
                },
                onCreateMetricInPanel = { panelId -> go(Screen.CreateMetric.routeInPanel(panelId)) },
                onNavigateToLog       = { go(Screen.Log.baseRoute) },
                onNavigateToSettings  = { go(Screen.Settings.route) },
                onEditMetric          = { id -> go(Screen.MetricDetail.route(id)) },
                onCreateSurvey        = { go(Screen.SurveyBuilder.baseRoute) },
                onEditSurvey          = { id -> go(Screen.SurveyBuilder.route(id)) },
                onOpenRoomData        = { id -> go(Screen.RoomDetail.route(id)) },
                onOpenSession         = { id -> go(Screen.SessionDetail.route(id)) },
                // A tile's double-tap opens its history, always — eutime included (Jim, 2026-11-20).
                onViewMetricLog       = { id -> go(Screen.MetricData.route(id)) },
                onOpenNote            = { id -> go(Screen.NoteEditor.route(id)) },
                onOpenReminders       = { id -> go(Screen.ReminderManager.route(id)) },
                onTakeSurvey          = { surveyId -> go(Screen.SurveyTake.route(surveyId)) },
                onNavigateToSurveys   = { go(Screen.Manage.route("surveys")) },
                onNavigateToTags      = { go(Screen.Manage.route("tags")) },
                onNavigateToGoals     = { go(Screen.ManageGoals.route) },
                onNavigateToRoutines  = { go(Screen.Routines.route) },
                onNavigateToTracked   = { go(Screen.Tracked.route) },
            )
        }

        composable(
            route     = Screen.Log.route,
            arguments = listOf(
                navArgument("metricId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("tag") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("surveyId") { type = NavType.LongType; defaultValue = -1L },
            ),
        ) { backStack ->
            LogScreen(
                onBack               = { navController.popBackStack() },
                onOpenSurveyResponse = { id -> navController.navigate(Screen.SurveyResponse.route(id)) },
                onOpenMetricData     = { id -> navController.navigate(Screen.MetricData.route(id)) },
                onOpenSession        = { id -> navController.navigate(Screen.SessionDetail.route(id)) },
                onOpenQuickNotes     = { navController.navigate(Screen.QuickNotes.route) },
                onOpenPeriodReports  = { navController.navigate(Screen.PeriodReports.route) },
                onOpenRoomDetail     = { id -> navController.navigate(Screen.RoomDetail.route(id)) },
                onOpenNoteVersion    = { metricId, entryId ->
                    navController.navigate(Screen.NoteEditor.routeVersion(metricId, entryId))
                },
                initialMetricId      = backStack.arguments?.getLong("metricId")?.takeIf { it > 0L },
                initialTag           = backStack.arguments?.getString("tag")?.takeIf { it.isNotBlank() },
                initialSurveyId      = backStack.arguments?.getLong("surveyId")?.takeIf { it > 0L },
                onSearchEverything   = { searchEverything() },
            )
        }

        composable(
            route     = Screen.Manage.route,
            arguments = listOf(navArgument("tab") {
                type         = NavType.StringType
                defaultValue = "metrics"
            }),
        ) { backStack ->
            ManageScreen(
                onBack              = { navController.popBackStack() },
                onCreateMetric      = { navController.navigate(Screen.CreateMetric.route) },
                onEditMetric        = { id -> navController.navigate(Screen.MetricDetail.route(id)) },
                onCreateSurvey      = { navController.navigate(Screen.SurveyBuilder.baseRoute) },
                onEditSurvey        = { id -> navController.navigate(Screen.SurveyBuilder.route(id)) },
                onTakeSurvey        = { id -> navController.navigate(Screen.SurveyTake.route(id)) },
                // a tap in Manage shows what belongs to the thing tapped (Jim, 2026-12-28)
                onSeeSurvey         = { id -> navController.navigate(Screen.Log.routeForSurvey(id)) },
                onSeeTag            = { tag -> navController.navigate(Screen.Log.routeForTag(tag)) },
                onSeeRoom           = { id -> navController.navigate(Screen.RoomDetail.route(id)) },
                initialSection      = backStack.arguments?.getString("tab") ?: "metrics",
            )
        }

        composable(
            route             = Screen.CreateMetric.route,
            arguments         = listOf(
                navArgument("targetPanelId") {
                    type         = NavType.LongType
                    defaultValue = -1L
                },
                navArgument("initialType") {
                    type         = NavType.StringType
                    defaultValue = ""
                },
            ),
            // Slides up from the bottom on open, slides back down on
            // close. Underlying screen (Home / Manage) sits still
            // behind it thanks to the NavHost None defaults.
            enterTransition   = { if (com.eumeter.app.WorkTask.skipEnter()) EnterTransition.None else slideInVertically(tween(280)) { fullHeight -> fullHeight } },
            popExitTransition = { slideOutVertically(tween(240)) { fullHeight -> fullHeight } },
        ) { backStack ->
            CreateMetricScreen(
                onBack         = { navController.popBackStack() },
                initialType    = backStack.arguments?.getString("initialType")
                    ?.takeIf { it.isNotBlank() },
                // Saving a survey from THIS flow auto-creates its metric +
                // panel (the user asked for a survey metric), so this screen
                // is done — hand the flow to the builder outright.
                onCreateSurvey = {
                    navController.popBackStack()
                    navController.navigate(Screen.SurveyBuilder.autoPanelRoute)
                },
                // A room's start survey is just a survey: no pop (the room
                // draft stays alive underneath), no auto metric/panel.
                onCreateSurveyForRoom = {
                    navController.navigate(Screen.SurveyBuilder.baseRoute)
                },
            )
        }

        composable(
            route     = Screen.MetricData.route,
            arguments = listOf(navArgument("metricId") { type = NavType.LongType }),
        ) {
            com.eumeter.app.ui.screens.data.MetricDataScreen(
                onBack         = { navController.popBackStack() },
                onOpenTimeline = { id -> navController.navigate(Screen.Log.route(id)) },
                onSearchEverything = { searchEverything() },
            )
        }

        composable(
            route = Screen.MetricDetail.route,
            arguments = listOf(navArgument("metricId") { type = NavType.LongType }),
        ) { backStack ->
            val metricId = backStack.arguments?.getLong("metricId") ?: return@composable
            MetricDetailScreen(
                metricId  = metricId,
                onBack    = { navController.popBackStack() },
                onViewLog = { id -> navController.navigate(Screen.MetricData.route(id)) },
                onMakeRoutine = { id -> navController.navigate(Screen.RoutineEditor.routeForAlarm(id)) },
            )
        }

        composable(Screen.Settings.route) {
            SettingsScreen(
                onTutorial = { navController.navigate(Screen.Tutorial.route) },
                onHowRecorded = { navController.navigate(Screen.DataDocs.route) },
                onBack          = { navController.popBackStack() },
                // Same destinations as the home gear icon's manage hub — the
                // settings entries are just alternate doors, never a second UI.
                onManageTags    = { navController.navigate(Screen.Manage.route("tags")) },
                onManageSurveys = { navController.navigate(Screen.Manage.route("surveys")) },
                onManageCabinets = { navController.navigate(Screen.ManageCabinets.route) },
                onManageGoals = { navController.navigate(Screen.ManageGoals.route) },
                onRoutines = { navController.navigate(Screen.Routines.route) },
                onTracked = { navController.navigate(Screen.Tracked.route) },
            )
        }

        // ── What is recorded (docs/TRACKED.md) ───────────────────────────────
        composable(Screen.Tracked.route) {
            com.eumeter.app.ui.screens.settings.TrackedScreen(
                onBack = { navController.popBackStack() },
                // the one choice that isn't a switch (the bell's copy) is set in Settings
                onOpenSettings = {
                    // it is in Settings › Notifications: open the settings there (EuSettings)
                    com.eumeter.app.ui.screens.settings.SettingsAt.open("notifications", "Notifications")
                    navController.navigate(Screen.Settings.route) { launchSingleTop = true }
                },
            )
        }

        // ── Routines (docs/ROUTINES.md) ──────────────────────────────────────
        composable(Screen.Routines.route) {
            com.eumeter.app.ui.screens.routine.RoutinesScreen(
                onBack = { navController.popBackStack() },
                onOpen = { uid -> navController.navigate(Screen.RoutineEditor.route(uid)) },
                onNew = { navController.navigate(Screen.RoutineEditor.newRoute) },
            )
        }
        composable(
            route = Screen.RoutineEditor.route,
            arguments = listOf(
                navArgument("uid") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("alarm") { type = NavType.LongType; defaultValue = -1L },
            ),
        ) { backStack ->
            com.eumeter.app.ui.screens.routine.RoutineEditorScreen(
                uid = backStack.arguments?.getString("uid")?.takeIf { it.isNotBlank() },
                alarmMetricId = backStack.arguments?.getLong("alarm")?.takeIf { it > 0L },
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = Screen.RoutineAsk.route,
            arguments = listOf(
                navArgument("metricId") { type = NavType.LongType },
                navArgument("routine") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) { backStack ->
            com.eumeter.app.ui.screens.routine.RoutineAskScreen(
                metricId = backStack.arguments?.getLong("metricId") ?: return@composable,
                routineUid = backStack.arguments?.getString("routine"),
                onBack = { navController.popBackStack() },
            )
        }

        composable(Screen.Tutorial.route) {
            com.eumeter.app.ui.screens.docs.TutorialScreen(
                onDone = { navController.popBackStack() },
            )
        }
        composable(Screen.DataDocs.route) {
            com.eumeter.app.ui.screens.docs.DataRecordingScreen(
                onBack = { navController.popBackStack() },
            )
        }
        composable(Screen.ManageTags.route) {
            ManageTagsScreen(onBack = { navController.popBackStack() }, onSeeTag = { tag -> navController.navigate(Screen.Log.routeForTag(tag)) })
        }
        composable(Screen.ManageCabinets.route) {
            com.eumeter.app.ui.screens.settings.ManageCabinetsScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.ManageGoals.route) {
            com.eumeter.app.ui.screens.settings.ManageGoalsScreen(
                onBack = { navController.popBackStack() },
                onEditMetric = { id -> navController.navigate(Screen.MetricDetail.route(id)) },
            )
        }

        composable(
            route     = Screen.NoteEditor.route,
            arguments = listOf(
                navArgument("metricId") { type = NavType.LongType },
                navArgument("entryId") { type = NavType.LongType; defaultValue = -1L },
            ),
            // A standing note LIVES in its panel: the editor pops OUT of the
            // tapped panel (grow from its on-screen spot) and settles back
            // into it on close — never an external sheet from the bottom.
            enterTransition   = {
                if (com.eumeter.app.WorkTask.skipEnter()) EnterTransition.None
                else fadeIn(tween(150)) + scaleIn(
                    animationSpec   = tween(230),
                    initialScale    = 0.45f,
                    transformOrigin = PanelOriginStore.origin,
                )
            },
            popExitTransition = {
                fadeOut(tween(160)) + scaleOut(
                    animationSpec   = tween(200),
                    targetScale     = 0.6f,
                    transformOrigin = PanelOriginStore.origin,
                )
            },
        ) { backStack ->
            backStack.arguments?.getLong("metricId") ?: return@composable
            com.eumeter.app.ui.screens.note.NoteOrTodoEditor(
                onBack = { navController.popBackStack() },
                // A wiki link opens that note as its OWN destination, so
                // back returns to the note you followed it from — the trail
                // a reader expects when walking a set of linked notes.
                onOpenNote = { id -> navController.navigate(Screen.NoteEditor.route(id)) },
                onOpenVersion = { metricId, entryId -> navController.navigate(Screen.NoteEditor.routeVersion(metricId, entryId)) },
                // The gear inside the todo goes to the SAME metric editor as
                // every other gear in the app — one icon, one destination.
                onOpenMetricSettings = { id ->
                    navController.navigate(Screen.MetricDetail.route(id))
                },
            )
        }

        composable(
            route     = Screen.ReminderManager.route,
            arguments = listOf(navArgument("metricId") { type = NavType.LongType }),
            // Like a standing note, the manager pops OUT of its panel.
            enterTransition   = {
                if (com.eumeter.app.WorkTask.skipEnter()) EnterTransition.None
                else fadeIn(tween(150)) + scaleIn(
                    animationSpec   = tween(230),
                    initialScale    = 0.45f,
                    transformOrigin = PanelOriginStore.origin,
                )
            },
            popExitTransition = {
                fadeOut(tween(160)) + scaleOut(
                    animationSpec   = tween(200),
                    targetScale     = 0.6f,
                    transformOrigin = PanelOriginStore.origin,
                )
            },
        ) { backStack ->
            backStack.arguments?.getLong("metricId") ?: return@composable
            com.eumeter.app.ui.screens.reminder.ReminderManagerScreen(
                onBack = { navController.popBackStack() },
                onOpenMetricSettings = { id ->
                    navController.navigate(Screen.MetricDetail.route(id))
                },
            )
        }

        // ── Surveys ──────────────────────────────────────────────────────────
        // Hub reached from Settings; survey panels on Home open SurveyTake;
        // survey response rows in the Log open SurveyResponse.
        composable(Screen.Surveys.route) {
            SurveysScreen(
                onBack         = { navController.popBackStack() },
                onCreateSurvey = { navController.navigate(Screen.SurveyBuilder.baseRoute) },
                onEditSurvey   = { id -> navController.navigate(Screen.SurveyBuilder.route(id)) },
                onTakeSurvey   = { id -> navController.navigate(Screen.SurveyTake.route(id)) },
                onSeeSurvey    = { id -> navController.navigate(Screen.Log.routeForSurvey(id)) },
            )
        }

        composable(
            route     = Screen.SurveyBuilder.route,
            arguments = listOf(
                navArgument("surveyId") {
                    type         = NavType.LongType
                    defaultValue = -1L
                },
                navArgument("autoPanel") {
                    type         = NavType.BoolType
                    defaultValue = false
                },
            ),
            enterTransition   = { if (com.eumeter.app.WorkTask.skipEnter()) EnterTransition.None else slideInVertically(tween(280)) { fullHeight -> fullHeight } },
            popExitTransition = { slideOutVertically(tween(240)) { fullHeight -> fullHeight } },
        ) {
            SurveyBuilderScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route     = Screen.SurveyTake.route,
            arguments = listOf(navArgument("surveyId") { type = NavType.LongType }),
            enterTransition   = { if (com.eumeter.app.WorkTask.skipEnter()) EnterTransition.None else slideInVertically(tween(280)) { fullHeight -> fullHeight } },
            popExitTransition = { slideOutVertically(tween(240)) { fullHeight -> fullHeight } },
        ) {
            SurveyTakeScreen(
                onBack      = { navController.popBackStack() },
                onSubmitted = { navController.popBackStack() },
            )
        }

        composable(
            route     = Screen.RoomDetail.route,
            arguments = listOf(navArgument("roomId") { type = NavType.LongType }),
        ) {
            com.eumeter.app.ui.screens.log.RoomDetailScreen(
                onBack           = { navController.popBackStack() },
                onOpenSession    = { id, at, find -> navController.navigate(Screen.SessionDetail.route(id, at, find)) },
                onOpenMetricData = { id -> navController.navigate(Screen.MetricData.route(id)) },
            )
        }

        composable(Screen.PeriodReports.route) {
            com.eumeter.app.ui.screens.log.PeriodReportsScreen(
                onBack = { navController.popBackStack() },
            )
        }

        composable(Screen.QuickNotes.route) {
            com.eumeter.app.ui.screens.log.QuickNotesScreen(
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route     = Screen.SessionDetail.route,
            arguments = listOf(
                navArgument("sessionId") { type = NavType.LongType },
                navArgument("at") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("find") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) {
            com.eumeter.app.ui.screens.log.SessionDetailScreen(
                onBack           = { navController.popBackStack() },
                onOpenMetricData = { id -> navController.navigate(Screen.MetricData.route(id)) },
                onOpenNoteVersion = { metricId, entryId -> navController.navigate(Screen.NoteEditor.routeVersion(metricId, entryId)) },
            )
        }

        composable(
            route     = Screen.SurveyResponse.route,
            arguments = listOf(navArgument("responseId") { type = NavType.LongType }),
        ) {
            SurveyResponseScreen(onBack = { navController.popBackStack() })
        }
    }
}
