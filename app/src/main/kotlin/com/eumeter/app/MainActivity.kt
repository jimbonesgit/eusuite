package com.eumeter.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PulseRepository
import com.eumeter.app.ui.components.pulse.PulseOverlay
import com.eumeter.app.ui.navigation.EumeterNavHost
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
    // Root-level Box: NavHost behind, PulseOverlay always on top.
    // This matches the confirmed architecture: Pulse lives above all navigation content.
    Box(modifier = Modifier.fillMaxSize()) {
        EumeterNavHost(navController = navController)
        PulseOverlay(modifier = Modifier.align(Alignment.BottomCenter))
    }
}
