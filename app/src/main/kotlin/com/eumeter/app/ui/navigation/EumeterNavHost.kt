package com.eumeter.app.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
    NavHost(
        navController      = navController,
        startDestination   = Screen.Home.route,
        modifier           = modifier,
        // Default: no transition. Individual destinations opt in to a
        // slide where it makes sense. Keeping siblings stationary means
        // the underlying screen stays visible (no black flash) while
        // the foreground screen slides in/out.
        enterTransition    = { EnterTransition.None },
        exitTransition     = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition  = { ExitTransition.None },
    ) {
        composable(Screen.Home.route) {
            HomeScreen(
                onNavigateToManage    = { navController.navigate(Screen.Manage.baseRoute) },
                onCreatePanel         = { navController.navigate(Screen.CreateMetric.baseRoute) },
                onCreateMetricInPanel = { panelId -> navController.navigate(Screen.CreateMetric.routeInPanel(panelId)) },
                onNavigateToLog       = { navController.navigate(Screen.Log.baseRoute) },
                onNavigateToSettings  = { navController.navigate(Screen.Settings.route) },
                onEditMetric          = { id -> navController.navigate(Screen.MetricDetail.route(id)) },
                onViewMetricLog       = { id -> navController.navigate(Screen.Log.route(id)) },
                onOpenNote            = { id -> navController.navigate(Screen.NoteEditor.route(id)) },
                onTakeSurvey          = { surveyId -> navController.navigate(Screen.SurveyTake.route(surveyId)) },
                onNavigateToSurveys   = { navController.navigate(Screen.Manage.route("surveys")) },
                onNavigateToTags      = { navController.navigate(Screen.Manage.route("tags")) },
            )
        }

        composable(
            route     = Screen.Log.route,
            arguments = listOf(navArgument("metricId") {
                type         = NavType.LongType
                defaultValue = -1L
            }),
        ) { backStack ->
            LogScreen(
                onBack               = { navController.popBackStack() },
                onOpenSurveyResponse = { id -> navController.navigate(Screen.SurveyResponse.route(id)) },
                initialMetricId      = backStack.arguments?.getLong("metricId")?.takeIf { it > 0L },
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
                initialSection      = backStack.arguments?.getString("tab") ?: "metrics",
            )
        }

        composable(
            route             = Screen.CreateMetric.route,
            arguments         = listOf(navArgument("targetPanelId") {
                type         = NavType.LongType
                defaultValue = -1L
            }),
            // Slides up from the bottom on open, slides back down on
            // close. Underlying screen (Home / Manage) sits still
            // behind it thanks to the NavHost None defaults.
            enterTransition   = { slideInVertically(tween(280)) { fullHeight -> fullHeight } },
            popExitTransition = { slideOutVertically(tween(240)) { fullHeight -> fullHeight } },
        ) {
            CreateMetricScreen(
                onBack         = { navController.popBackStack() },
                // Saving a survey auto-creates its metric + panel, so this
                // screen is done — hand the flow to the builder outright.
                onCreateSurvey = {
                    navController.popBackStack()
                    navController.navigate(Screen.SurveyBuilder.baseRoute)
                },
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
                onViewLog = { id -> navController.navigate(Screen.Log.route(id)) },
            )
        }

        composable(Screen.Settings.route) {
            SettingsScreen(
                onBack          = { navController.popBackStack() },
                // Same destinations as the home gear icon's manage hub — the
                // settings entries are just alternate doors, never a second UI.
                onManageTags    = { navController.navigate(Screen.Manage.route("tags")) },
                onManageSurveys = { navController.navigate(Screen.Manage.route("surveys")) },
            )
        }

        composable(Screen.ManageTags.route) {
            ManageTagsScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route     = Screen.NoteEditor.route,
            arguments = listOf(navArgument("metricId") { type = NavType.LongType }),
            enterTransition   = { slideInVertically(tween(280)) { fullHeight -> fullHeight } },
            popExitTransition = { slideOutVertically(tween(240)) { fullHeight -> fullHeight } },
        ) { backStack ->
            val metricId = backStack.arguments?.getLong("metricId") ?: return@composable
            NoteEditorScreen(onBack = { navController.popBackStack() })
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
            )
        }

        composable(
            route     = Screen.SurveyBuilder.route,
            arguments = listOf(navArgument("surveyId") {
                type         = NavType.LongType
                defaultValue = -1L
            }),
            enterTransition   = { slideInVertically(tween(280)) { fullHeight -> fullHeight } },
            popExitTransition = { slideOutVertically(tween(240)) { fullHeight -> fullHeight } },
        ) {
            SurveyBuilderScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route     = Screen.SurveyTake.route,
            arguments = listOf(navArgument("surveyId") { type = NavType.LongType }),
            enterTransition   = { slideInVertically(tween(280)) { fullHeight -> fullHeight } },
            popExitTransition = { slideOutVertically(tween(240)) { fullHeight -> fullHeight } },
        ) {
            SurveyTakeScreen(
                onBack      = { navController.popBackStack() },
                onSubmitted = { navController.popBackStack() },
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
