package com.eumeter.app.ui.screens.manage

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.domain.model.Metric

@Composable
fun ManageScreen(
    onBack: () -> Unit,
    onCreateMetric: () -> Unit,
    onEditMetric: (Long) -> Unit,
    viewModel: ManageViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text(
                text     = "Manage Metrics",
                style    = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onCreateMetric) {
                Icon(Icons.Outlined.Add, contentDescription = "Add metric")
            }
        }

        HorizontalDivider()
        Spacer(Modifier.height(8.dp))

        when (val state = uiState) {
            is ManageUiState.Loading -> {}
            is ManageUiState.Error   -> Text(state.message, color = MaterialTheme.colorScheme.error)
            is ManageUiState.Success -> {
                LazyColumn {
                    items(state.metrics, key = { it.id }) { metric ->
                        MetricListItem(
                            metric        = metric,
                            onEdit        = { onEditMetric(metric.id) },
                            onToggleArchive = { viewModel.toggleArchive(metric) },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricListItem(
    metric: Metric,
    onEdit: () -> Unit,
    onToggleArchive: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier          = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text  = metric.name,
                style = MaterialTheme.typography.titleMedium,
                color = if (metric.isArchived)
                    MaterialTheme.colorScheme.onSurfaceVariant
                else
                    MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text  = metric.inputType.name + (metric.unit?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onEdit) { Text("Edit") }
        TextButton(onClick = onToggleArchive) {
            Text(if (metric.isArchived) "Unarchive" else "Archive")
        }
    }
}

// Placeholder detail screen — full edit form is a Phase 1g extension
@Composable
fun MetricDetailScreen(
    metricId: Long,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text("Edit Metric", style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Full metric edit form — coming in Phase 1g.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
