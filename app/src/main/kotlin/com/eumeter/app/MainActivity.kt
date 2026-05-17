package com.eumeter.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PulseRepository
import com.eumeter.app.ui.components.pulse.PulseOverlay
import com.eumeter.app.ui.navigation.EumeterNavHost
import com.eumeter.app.ui.navigation.Screen
import com.eumeter.app.ui.theme.EumeterTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var metricRepository: MetricRepository
    @Inject lateinit var pulseRepository: PulseRepository
    @Inject lateinit var settings: SettingsDataStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Enforce edit-lock expiry on every app open.
        lifecycleScope.launch {
            val now      = System.currentTimeMillis()
            val graceMs  = settings.pulseGraceMinutes.first().toLong() * 60_000L
            metricRepository.enforceEntryLocks(now)
            pulseRepository.enforceLocks(now, graceMs)
        }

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
    var rawArcAlpha by remember { mutableFloatStateOf(0f) }
    val scrimAlpha by animateFloatAsState(
        targetValue   = rawArcAlpha,
        animationSpec = tween(180),
        label         = "scrim",
    )
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        EumeterNavHost(navController = navController)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrimAlpha)))
        PulseOverlay(
            onNavigateToLog   = { navController.navigate(Screen.Log.route) },
            onNavigateToHome  = { navController.navigate(Screen.Home.route) },
            onArcAlphaChanged = { rawArcAlpha = it },
            modifier          = Modifier.fillMaxSize(),
        )
    }
}
