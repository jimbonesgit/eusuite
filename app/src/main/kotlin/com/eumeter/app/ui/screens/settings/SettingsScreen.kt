package com.eumeter.app.ui.screens.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForwardIos
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    onBack         : () -> Unit,
    onManageTags   : () -> Unit,
    onManageSurveys: () -> Unit,
    onHowRecorded  : () -> Unit = {},
    onTutorial     : () -> Unit = {},
    viewModel      : SettingsViewModel = hiltViewModel(),
    backupViewModel: BackupViewModel   = hiltViewModel(),
) {
    val context             = LocalContext.current
    val pulseGraceMinutes   by viewModel.pulseGraceMinutes.collectAsStateWithLifecycle()
    val defaultEditLockMode by viewModel.defaultEditLockMode.collectAsStateWithLifecycle()
    val isDarkTheme         by viewModel.isDarkTheme.collectAsStateWithLifecycle()
    val storageFolderUri    by viewModel.storageFolderUri.collectAsStateWithLifecycle()
    val backupSchedule      by viewModel.backupSchedule.collectAsStateWithLifecycle()
    val dayChangeTime       by viewModel.dayChangeTime.collectAsStateWithLifecycle()
    val backupState         by backupViewModel.state.collectAsStateWithLifecycle()

    // Resolve display name for the chosen folder
    val folderDisplayName = storageFolderUri?.let { uriStr ->
        runCatching {
            DocumentFile.fromTreeUri(context, Uri.parse(uriStr))?.name
        }.getOrNull()
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            viewModel.setStorageFolderUri(uri.toString())
        }
    }

    // Auto-dismiss success/error after a moment — user can also tap to dismiss
    LaunchedEffect(backupState) {
        if (backupState is BackupState.Success || backupState is BackupState.Error) {
            kotlinx.coroutines.delay(4_000)
            backupViewModel.acknowledge()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text("Settings", style = MaterialTheme.typography.titleLarge)
        }

        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

        // ── Day change time ───────────────────────────────────────────────
        Text(
            text  = "Day change time",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = "Entries logged before this time are grouped with the previous day in the log.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value         = dayChangeTime,
            onValueChange = { viewModel.setDayChangeTime(it) },
            label         = { Text("Time (HH:MM)") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(16.dp))
        val weekStartDay by viewModel.weekStartDay.collectAsStateWithLifecycle()
        Text(
            text  = "Week starts on",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = "The calendar week used everywhere weeks are compared — the habit grid and by-week data views. Metrics with their own weekly reset keep their exact anchor in their \"By period\" view.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier              = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN").forEach { day ->
                androidx.compose.material3.FilterChip(
                    selected = weekStartDay == day,
                    onClick  = { viewModel.setWeekStartDay(day) },
                    label    = { Text(day.lowercase().replaceFirstChar { it.uppercase() }) },
                )
            }
        }

        Spacer(Modifier.height(24.dp))
        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

        // ── Pulse grace window ────────────────────────────────────────────
        Text(
            text  = "Pulse grace window",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = "How long after logging a Pulse you can add or edit a note.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text  = "$pulseGraceMinutes minutes",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Slider(
            value         = pulseGraceMinutes.toFloat(),
            onValueChange = { viewModel.setPulseGraceMinutes(it.roundToInt()) },
            valueRange    = 1f..60f,
            steps         = 58,
            modifier      = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(24.dp))
        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

        // ── Default edit-lock mode (I8) ───────────────────────────────────
        Text(
            text  = "Default metric edit-lock",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = "Applied to new metrics when created.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        listOf(
            "GRACE_WINDOW"    to "Grace window",
            "ALWAYS_EDITABLE" to "Always editable",
        ).forEach { (value, label) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier          = Modifier.fillMaxWidth(),
            ) {
                RadioButton(
                    selected = defaultEditLockMode == value,
                    onClick  = { viewModel.setDefaultEditLockMode(value) },
                )
                Text(
                    text  = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        Spacer(Modifier.height(24.dp))
        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

        // ── Theme toggle (I9) ─────────────────────────────────────────────
        Text(
            text  = "Appearance",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier.fillMaxWidth(),
        ) {
            Text(
                text     = if (isDarkTheme) "Dark theme" else "Light theme",
                style    = MaterialTheme.typography.bodyMedium,
                color    = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked         = isDarkTheme,
                onCheckedChange = { viewModel.setIsDarkTheme(it) },
            )
        }

        Spacer(Modifier.height(24.dp))
        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

        // ── Tag management ────────────────────────────────────
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier
                .fillMaxWidth()
                .clickable(onClick = onManageTags)
                .padding(vertical = 12.dp),
        ) {
            Text(
                text     = "Manage tags",
                style    = MaterialTheme.typography.bodyMedium,
                color    = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector        = Icons.AutoMirrored.Outlined.ArrowForwardIos,
                contentDescription = null,
                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // ── Surveys ───────────────────────────────────────────
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier
                .fillMaxWidth()
                .clickable(onClick = onManageSurveys)
                .padding(vertical = 12.dp),
        ) {
            Text(
                text     = "Manage surveys",
                style    = MaterialTheme.typography.bodyMedium,
                color    = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector        = Icons.AutoMirrored.Outlined.ArrowForwardIos,
                contentDescription = null,
                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // ── How data is recorded (power-user transparency docs) ───────────
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier
                .fillMaxWidth()
                .clickable(onClick = onHowRecorded)
                .padding(vertical = 12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text  = "How data is recorded",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text  = "Field-by-field, per metric type — your rows, transparently",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
            Icon(
                imageVector        = Icons.AutoMirrored.Outlined.ArrowForwardIos,
                contentDescription = null,
                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // ── Tutorial (replayable any time) ────────────────────────────────
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier
                .fillMaxWidth()
                .clickable(onClick = onTutorial)
                .padding(vertical = 12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text  = "Tutorial",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text  = "The two-minute tour — panels, gestures, metric types",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
            Icon(
                imageVector        = Icons.AutoMirrored.Outlined.ArrowForwardIos,
                contentDescription = null,
                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(24.dp))
        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

        // ── Storage folder ────────────────────────────────────────────────
        Text(
            text  = "Storage folder",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = "Audio recordings are saved here. Required for backup.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier
                .fillMaxWidth()
                .clickable { folderPickerLauncher.launch(null) }
                .padding(vertical = 12.dp),
        ) {
            Text(
                text     = folderDisplayName ?: "Not set",
                style    = MaterialTheme.typography.bodyMedium,
                color    = if (folderDisplayName != null)
                    MaterialTheme.colorScheme.onSurface
                else
                    MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector        = Icons.AutoMirrored.Outlined.ArrowForwardIos,
                contentDescription = "Choose folder",
                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(24.dp))
        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

        // ── Back up now ───────────────────────────────────────────────────
        Text(
            text  = "Backup",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(8.dp))

        // Schedule
        listOf(
            "manual"   to "Manual only",
            "on_open"  to "On app open",
            "daily"    to "Daily (background)",
        ).forEach { (value, label) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier          = Modifier.fillMaxWidth(),
            ) {
                RadioButton(
                    selected = backupSchedule == value,
                    onClick  = { viewModel.setBackupSchedule(value) },
                )
                Text(
                    text  = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        val isBackupRunning = backupState is BackupState.InProgress
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier
                .fillMaxWidth()
                .clickable(
                    enabled = storageFolderUri != null && !isBackupRunning,
                    onClick = { backupViewModel.startBackup() },
                )
                .padding(vertical = 12.dp),
        ) {
            val labelText = when (val s = backupState) {
                is BackupState.Idle       -> "Back up now"
                is BackupState.InProgress -> "Backing up\u2026"
                is BackupState.Success    -> {
                    val changed = s.filesWritten + s.filesCopied
                    if (changed == 0) "Backup complete \u2014 nothing changed"
                    else "Backup complete \u2014 $changed file${if (changed == 1) "" else "s"} updated"
                }
                is BackupState.Error      -> "Error: ${s.message}"
            }
            val labelColor = when (backupState) {
                is BackupState.Error   -> MaterialTheme.colorScheme.error
                is BackupState.Success -> MaterialTheme.colorScheme.primary
                else -> if (storageFolderUri != null)
                    MaterialTheme.colorScheme.onSurface
                else
                    MaterialTheme.colorScheme.onSurfaceVariant
            }
            Text(
                text     = labelText,
                style    = MaterialTheme.typography.bodyMedium,
                color    = labelColor,
                modifier = Modifier.weight(1f),
            )
            if (isBackupRunning) {
                CircularProgressIndicator(modifier = Modifier.padding(end = 4.dp))
            }
        }

        // What the most recent backup (manual OR nightly worker) actually
        // touched — the answer to "why did my cloud sync upload files".
        val lastBackupReport by viewModel.lastBackupReport.collectAsStateWithLifecycle()
        lastBackupReport?.let { report ->
            Text(
                text  = "Last backup: $report",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(24.dp))
        Text(
            text     = "eumeter · know thyself",
            style    = MaterialTheme.typography.labelSmall,
            color    = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.height(96.dp))
    }
}
