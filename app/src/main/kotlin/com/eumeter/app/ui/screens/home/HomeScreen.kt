package com.eumeter.app.ui.screens.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.ui.components.grid.PanelGridItem
import com.eumeter.app.ui.components.grid.PanelGridLayout
import com.eumeter.app.ui.components.panel.PanelCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign

@Composable
fun HomeScreen(
    onNavigateToManage: () -> Unit,
    onNavigateToLog: () -> Unit,
    onNavigateToSettings: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            // Extra bottom padding so panels aren't hidden behind the Pulse button
            .padding(bottom = 128.dp),
    ) {
        Spacer(Modifier.height(16.dp))
        HomeHeader(onSettingsClick = onNavigateToSettings)
        Spacer(Modifier.height(24.dp))

        when (val state = uiState) {
            is HomeUiState.Loading -> { /* Empty — grid appears as data loads */ }

            is HomeUiState.Success -> {
                if (state.panels.isEmpty()) {
                    HomeEmptyState(onCreatePanel = onNavigateToManage)
                } else {
                    HomePanelGrid(
                        panels  = state.panels,
                        viewModel = viewModel,
                    )
                }
            }

            is HomeUiState.Error -> {
                Text(
                    text  = state.message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun HomeHeader(onSettingsClick: () -> Unit) {
    Row(
        modifier          = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text  = timeAwareGreeting(),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text  = todayDateString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onSettingsClick) {
            Icon(
                imageVector        = Icons.Outlined.Settings,
                contentDescription = "Settings",
                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HomeEmptyState(onCreatePanel: () -> Unit) {
    Box(
        modifier          = Modifier
            .fillMaxWidth()
            .height(320.dp),
        contentAlignment  = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text      = "Welcome to eumeter",
                style     = MaterialTheme.typography.headlineMedium,
                color     = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text      = "Create your first panel to start tracking.\nOr use the Pulse button below to log how you feel.",
                style     = MaterialTheme.typography.bodyLarge,
                color     = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            androidx.compose.material3.FilledTonalButton(onClick = onCreatePanel) {
                Text("Add a panel")
            }
        }
    }
}

@Composable
private fun HomePanelGrid(
    panels: List<PanelWithMetrics>,
    viewModel: HomeViewModel,
) {
    val items = panels.map { pwm ->
        PanelGridItem(
            panel   = pwm.panel,
            content = {
                PanelCard(
                    panelWithMetrics = pwm,
                    onTapBoolean     = { metricId, current ->
                        viewModel.tapBoolean(metricId, current)
                    },
                    onTapIncrement   = { metricId, current, increment ->
                        viewModel.tapIncrementNumeric(metricId, current, increment)
                    },
                    onTapIncrementInt = { metricId, current, increment ->
                        viewModel.tapIncrement(metricId, current, increment)
                    },
                    onLogString      = { metricId, text ->
                        viewModel.logString(metricId, text)
                    },
                    onLogChoice      = { metricId, selected ->
                        viewModel.logMultipleChoice(metricId, selected)
                    },
                    onSliderRelease  = { metricId, value ->
                        viewModel.logNumericValue(metricId, value)
                    },
                    onSliderReleaseInt = { metricId, value ->
                        viewModel.logIntValue(metricId, value)
                    },
                )
            },
        )
    }
    PanelGridLayout(items = items)
}

private fun timeAwareGreeting(): String {
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    return when {
        hour < 12 -> "Good morning"
        hour < 17 -> "Good afternoon"
        hour < 21 -> "Good evening"
        else      -> "Good night"
    }
}

private fun todayDateString(): String =
    SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date())
