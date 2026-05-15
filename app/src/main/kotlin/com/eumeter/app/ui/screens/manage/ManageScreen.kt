package com.eumeter.app.ui.screens.manage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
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
            is ManageUiState.Loading -> { /* brief — Room emits almost immediately */ }
            is ManageUiState.Error   -> Text(state.message, color = MaterialTheme.colorScheme.error)
            is ManageUiState.Success -> {
                if (state.metrics.isEmpty()) {
                    Box(
                        modifier         = Modifier.fillMaxWidth().height(200.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text      = "No metrics yet.\nTap + to create your first one.",
                            style     = MaterialTheme.typography.bodyMedium,
                            color     = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    LazyColumn {
                        items(state.metrics, key = { it.id }) { metric ->
                            MetricListItem(
                                metric          = metric,
                                onEdit          = { onEditMetric(metric.id) },
                                onToggleArchive = { viewModel.toggleArchive(metric) },
                            )
                            HorizontalDivider()
                        }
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
                text  = metric.inputType.displayName + (metric.unit?.let { " · $it" } ?: ""),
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

// Full metric edit screen — shares CreateMetricUiState shape with MetricDetailViewModel
@Composable
fun MetricDetailScreen(
    metricId: Long,
    onBack: () -> Unit,
    viewModel: MetricDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(state.savedSuccessfully) {
        if (state.savedSuccessfully) onBack()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text("Edit Metric", style = MaterialTheme.typography.titleLarge)
        }

        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value         = state.name,
            onValueChange = { viewModel.update { copy(name = it) } },
            label         = { Text("Name") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
            isError       = state.error != null && state.name.isBlank(),
        )

        Spacer(Modifier.height(12.dp))

        // Type is read-only in edit mode (changing type would corrupt entries)
        OutlinedTextField(
            value         = state.inputType.displayName,
            onValueChange = {},
            readOnly      = true,
            label         = { Text("Type") },
            modifier      = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value         = state.unit,
            onValueChange = { viewModel.update { copy(unit = it) } },
            label         = { Text("Unit (optional)") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(12.dp))

        // Delegate type-specific fields to the same composable used by CreateMetricScreen
        MetricTypeFields(state = state, onUpdate = viewModel::update)

        state.error?.let { err ->
            Spacer(Modifier.height(8.dp))
            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Spacer(Modifier.height(24.dp))

        FilledTonalButton(
            onClick  = viewModel::save,
            enabled  = !state.isSaving,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.isSaving) "Saving…" else "Save Changes")
        }
    }
}

/**
 * Type-specific configuration fields shared between CreateMetricScreen and MetricDetailScreen.
 * Also includes the shared description / colorHex / editLockMode fields.
 */
@Composable
internal fun MetricTypeFields(
    state   : CreateMetricUiState,
    onUpdate: (CreateMetricUiState.() -> CreateMetricUiState) -> Unit,
) {
    when (state.inputType) {
        Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> {
            OutlinedTextField(
                value         = state.tapIncrement,
                onValueChange = { onUpdate { copy(tapIncrement = it) } },
                label         = { Text("Tap increment") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value         = state.goalValue,
                onValueChange = { onUpdate { copy(goalValue = it) } },
                label         = { Text("Goal value (optional)") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
            )
            if (state.goalValue.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text("Goal direction", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("over", "under").forEach { dir ->
                        TextButton(
                            onClick = { onUpdate { copy(goalDirection = dir) } },
                            colors  = if (state.goalDirection == dir)
                                androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                                else androidx.compose.material3.ButtonDefaults.textButtonColors(),
                        ) { Text(dir.replaceFirstChar { it.uppercase() }) }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("Check against", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("latest", "total").forEach { mode ->
                        TextButton(
                            onClick = { onUpdate { copy(goalCheckMode = mode) } },
                            colors  = if (state.goalCheckMode == mode)
                                androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                                else androidx.compose.material3.ButtonDefaults.textButtonColors(),
                        ) { Text(mode.replaceFirstChar { it.uppercase() }) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Period", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("rolling", "fixed").forEach { pm ->
                    TextButton(
                        onClick = { onUpdate { copy(periodMode = pm) } },
                        colors  = if (state.periodMode == pm)
                            androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                            else androidx.compose.material3.ButtonDefaults.textButtonColors(),
                    ) { Text(pm.replaceFirstChar { it.uppercase() }) }
                }
            }
            if (state.periodMode == "rolling") {
                OutlinedTextField(
                    value         = state.periodHours,
                    onValueChange = { onUpdate { copy(periodHours = it) } },
                    label         = { Text("Period hours") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
            } else {
                OutlinedTextField(
                    value         = state.periodResetAnchor,
                    onValueChange = { onUpdate { copy(periodResetAnchor = it) } },
                    label         = { Text("Reset anchor (e.g. MON 00:00 or 00:00)") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Enable stopwatch", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked         = state.enableStopwatch,
                    onCheckedChange = { onUpdate { copy(enableStopwatch = it, enableCountdown = if (it) false else enableCountdown) } },
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Enable countdown", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked         = state.enableCountdown,
                    onCheckedChange = { onUpdate { copy(enableCountdown = it, enableStopwatch = if (it) false else enableStopwatch) } },
                )
            }
            if (state.enableCountdown) {
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value         = state.countdownMinutes,
                    onValueChange = { onUpdate { copy(countdownMinutes = it) } },
                    label         = { Text("Countdown duration (minutes)") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
        }
        Metric.InputType.BOOLEAN -> {
            Spacer(Modifier.height(4.dp))
            Text("Tap mode", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("toggle" to "Toggle", "split" to "Split (yes/no)").forEach { (value, label) ->
                    TextButton(
                        onClick = { onUpdate { copy(tapMode = value) } },
                        colors  = if (state.tapMode == value)
                            androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                            else androidx.compose.material3.ButtonDefaults.textButtonColors(),
                    ) { Text(label) }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text("State mode", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column {
                listOf(
                    "timestamped"           to "Timestamped",
                    "daily-reset"           to "Daily reset",
                    "persist-until-changed" to "Persist until changed",
                ).forEach { (value, label) ->
                    TextButton(
                        onClick = { onUpdate { copy(stateMode = value) } },
                        colors  = if (state.stateMode == value)
                            androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                            else androidx.compose.material3.ButtonDefaults.textButtonColors(),
                    ) { Text(label) }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text("Goal (optional)", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("" to "No goal", "true" to "Goal: ON", "false" to "Goal: OFF").forEach { (value, label) ->
                    TextButton(
                        onClick = { onUpdate { copy(boolGoalValue = value) } },
                        colors  = if (state.boolGoalValue == value)
                            androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                            else androidx.compose.material3.ButtonDefaults.textButtonColors(),
                    ) { Text(label) }
                }
            }
        }
        Metric.InputType.MULTIPLE_CHOICE -> {
            Text("Options", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            var newOption by remember { mutableStateOf("") }
            state.multipleChoiceOptions.forEachIndexed { index, option ->
                Row(
                    verticalAlignment     = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier              = Modifier.fillMaxWidth(),
                ) {
                    Text(text = option, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = {
                        onUpdate { copy(multipleChoiceOptions = multipleChoiceOptions.toMutableList().also { it.removeAt(index) }) }
                    }) { Text("Remove") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value         = newOption,
                    onValueChange = { newOption = it },
                    label         = { Text("Add option") },
                    singleLine    = true,
                    modifier      = Modifier.weight(1f),
                )
                TextButton(
                    onClick  = {
                        if (newOption.isNotBlank()) {
                            onUpdate { copy(multipleChoiceOptions = multipleChoiceOptions + newOption.trim()) }
                            newOption = ""
                        }
                    },
                    modifier = Modifier.align(Alignment.CenterVertically),
                ) { Text("Add") }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value         = state.satisfactionCount,
                onValueChange = { onUpdate { copy(satisfactionCount = it) } },
                label         = { Text("Goal: entries in period") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
            )
        }
        Metric.InputType.STRING -> {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value         = state.satisfactionCount,
                onValueChange = { onUpdate { copy(satisfactionCount = it) } },
                label         = { Text("Goal: entries in period") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
            )
        }
        else -> {}
    }

    Spacer(Modifier.height(12.dp))

    // ── Shared fields for all types ─────────────────────────────────────────
    OutlinedTextField(
        value         = state.description,
        onValueChange = { onUpdate { copy(description = it) } },
        label         = { Text("Description (optional)") },
        singleLine    = false,
        maxLines      = 3,
        modifier      = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value         = state.icon,
        onValueChange = { onUpdate { copy(icon = it) } },
        label         = { Text("Icon name (optional, e.g. fitness_center)") },
        singleLine    = true,
        modifier      = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value         = state.groupTag,
        onValueChange = { onUpdate { copy(groupTag = it) } },
        label         = { Text("Group tag (optional)") },
        singleLine    = true,
        modifier      = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value         = state.colorHex,
        onValueChange = { onUpdate { copy(colorHex = it) } },
        label         = { Text("Colour hex (optional, e.g. #FF8C00)") },
        singleLine    = true,
        modifier      = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    Text("Edit lock", style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            Metric.EditLockMode.GRACE_WINDOW    to "Grace window",
            Metric.EditLockMode.ALWAYS_EDITABLE to "Always editable",
        ).forEach { (mode, label) ->
            TextButton(
                onClick = { onUpdate { copy(editLockMode = mode) } },
                colors  = if (state.editLockMode == mode)
                    androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                    else androidx.compose.material3.ButtonDefaults.textButtonColors(),
            ) { Text(label) }
        }
    }
    if (state.editLockMode == Metric.EditLockMode.GRACE_WINDOW) {
        OutlinedTextField(
            value         = state.editGraceMinutes,
            onValueChange = { onUpdate { copy(editGraceMinutes = it) } },
            label         = { Text("Grace window (minutes)") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
    }
}
