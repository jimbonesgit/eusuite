package com.eumeter.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.ui.components.pulse.PulseOverlay
import com.eumeter.app.ui.navigation.EumeterNavHost
import com.eumeter.app.ui.navigation.Screen
import com.eumeter.app.ui.theme.EumeterTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var settings: SettingsDataStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Let Compose own all window insets (incl. IME) so imePadding() works
        // correctly with adjustNothing in the manifest.
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // Lock enforcement runs once per process in EumeterApplication.onCreate().

        setContent {
            val isDark by settings.isDarkTheme.collectAsState(initial = true)
            EumeterTheme(darkTheme = isDark) {
                EumeterRoot()
            }
        }
    }
}

@Composable
private fun EumeterRoot() {
    val navController = rememberNavController()
    val currentRoute by navController.currentBackStackEntryAsState()
    val isOnHome = currentRoute?.destination?.route.let { it == null || it == Screen.Home.route }
    var rawArcAlpha by remember { mutableFloatStateOf(0f) }
    val scrimAlpha by animateFloatAsState(
        targetValue   = rawArcAlpha,
        animationSpec = tween(180),
        label         = "scrim",
    )
    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        EumeterNavHost(navController = navController)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrimAlpha)))
        PulseOverlay(
            onNavigateToLog   = { navController.navigate(Screen.Log.route) },
            onNavigateToHome  = { navController.navigate(Screen.Home.route) },
            onArcAlphaChanged = { rawArcAlpha = it },
            isOnHome          = isOnHome,
            modifier          = Modifier.fillMaxSize(),
        )
    }
}
