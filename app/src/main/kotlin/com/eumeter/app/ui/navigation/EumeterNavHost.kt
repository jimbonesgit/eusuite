package com.eumeter.app.ui.navigation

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
import com.eumeter.app.ui.screens.settings.SettingsScreen

@Composable
fun EumeterNavHost(navController: NavHostController, modifier: Modifier = Modifier) {
    NavHost(
        navController    = navController,
        startDestination = Screen.Home.route,
        modifier         = modifier,
    ) {
        composable(Screen.Home.route) {
            HomeScreen(
                onNavigateToManage   = { navController.navigate(Screen.Manage.route) },
                onCreatePanel        = { navController.navigate(Screen.CreateMetric.route) },
                onNavigateToLog      = { navController.navigate(Screen.Log.route) },
                onNavigateToSettings = { navController.navigate(Screen.Settings.route) },
            )
        }

        composable(Screen.Log.route) {
            LogScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route = Screen.EntryDetail.route,
            arguments = listOf(navArgument("entryId") { type = NavType.LongType }),
        ) { backStack ->
            val entryId = backStack.arguments?.getLong("entryId") ?: return@composable
            // TODO: EntryDetailScreen(entryId = entryId, onBack = { navController.popBackStack() })
        }

        composable(Screen.Manage.route) {
            ManageScreen(
                onBack              = { navController.popBackStack() },
                onCreateMetric      = { navController.navigate(Screen.CreateMetric.route) },
                onEditMetric        = { id -> navController.navigate(Screen.MetricDetail.route(id)) },
            )
        }

        composable(Screen.CreateMetric.route) {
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
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
