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
import com.eumeter.app.ui.screens.settings.ManageTagsScreen
import com.eumeter.app.ui.screens.settings.SettingsScreen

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
                onNavigateToManage    = { navController.navigate(Screen.Manage.route) },
                onCreatePanel         = { navController.navigate(Screen.CreateMetric.baseRoute) },
                onCreateMetricInPanel = { panelId -> navController.navigate(Screen.CreateMetric.routeInPanel(panelId)) },
                onNavigateToLog       = { navController.navigate(Screen.Log.route) },
                onNavigateToSettings  = { navController.navigate(Screen.Settings.route) },
                onEditMetric          = { id -> navController.navigate(Screen.MetricDetail.route(id)) },
            )
        }

        composable(Screen.Log.route) {
            LogScreen(onBack = { navController.popBackStack() })
        }

        composable(Screen.Manage.route) {
            ManageScreen(
                onBack              = { navController.popBackStack() },
                onCreateMetric      = { navController.navigate(Screen.CreateMetric.route) },
                onEditMetric        = { id -> navController.navigate(Screen.MetricDetail.route(id)) },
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
            CreateMetricScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route = Screen.MetricDetail.route,
            arguments = listOf(navArgument("metricId") { type = NavType.LongType }),
        ) { backStack ->
            val metricId = backStack.arguments?.getLong("metricId") ?: return@composable
            MetricDetailScreen(metricId = metricId, onBack = { navController.popBackStack() })
        }

        composable(Screen.Settings.route) {
            SettingsScreen(
                onBack       = { navController.popBackStack() },
                onManageTags = { navController.navigate(Screen.ManageTags.route) },
            )
        }

        composable(Screen.ManageTags.route) {
            ManageTagsScreen(onBack = { navController.popBackStack() })
        }
    }
}
