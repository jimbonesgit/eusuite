package com.eumeter.app.ui.screens.manage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.domain.model.Metric

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateMetricScreen(
    onBack: () -> Unit,
    viewModel: CreateMetricViewModel = hiltViewModel(),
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
            Text("New Metric", style = MaterialTheme.typography.titleLarge)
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

        // Input type picker
        var typeMenuExpanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(
            expanded         = typeMenuExpanded,
            onExpandedChange = { typeMenuExpanded = it },
        ) {
            OutlinedTextField(
                value         = state.inputType.name,
                onValueChange = {},
                readOnly      = true,
                label         = { Text("Type") },
                trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(typeMenuExpanded) },
                modifier      = Modifier.menuAnchor().fillMaxWidth(),
            )
            ExposedDropdownMenu(
                expanded         = typeMenuExpanded,
                onDismissRequest = { typeMenuExpanded = false },
            ) {
                Metric.InputType.entries
                    .filter { it != Metric.InputType.SURVEY }
                    .forEach { type ->
                        DropdownMenuItem(
                            text    = { Text(type.name) },
                            onClick = {
                                viewModel.update { copy(inputType = type) }
                                typeMenuExpanded = false
                            },
                        )
                    }
            }
        }

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value         = state.unit,
            onValueChange = { viewModel.update { copy(unit = it) } },
            label         = { Text("Unit (optional, e.g. min, km)") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(12.dp))

        // Type-specific fields
        when (state.inputType) {
            Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> {
                OutlinedTextField(
                    value         = state.tapIncrement,
                    onValueChange = { viewModel.update { copy(tapIncrement = it) } },
                    label         = { Text("Tap increment") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value         = state.goalValue,
                    onValueChange = { viewModel.update { copy(goalValue = it) } },
                    label         = { Text("Goal value (optional)") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
            Metric.InputType.MULTIPLE_CHOICE -> {
                Text("Options", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                var newOption by remember { mutableStateOf("") }
                state.multipleChoiceOptions.forEachIndexed { index, option ->
                    Row(
                        verticalAlignment  = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text     = option,
                            modifier = Modifier.weight(1f),
                            style    = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = {
                            viewModel.update {
                                copy(multipleChoiceOptions = multipleChoiceOptions.toMutableList().also { it.removeAt(index) })
                            }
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
                                viewModel.update {
                                    copy(multipleChoiceOptions = multipleChoiceOptions + newOption.trim())
                                }
                                newOption = ""
                            }
                        },
                        modifier = Modifier.align(Alignment.CenterVertically),
                    ) { Text("Add") }
                }
            }
            else -> { /* BOOLEAN, STRING — no extra fields for now */ }
        }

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
            Text(if (state.isSaving) "Saving…" else "Create Metric & Panel")
        }
    }
}
