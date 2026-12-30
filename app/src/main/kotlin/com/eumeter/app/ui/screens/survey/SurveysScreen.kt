package com.eumeter.app.ui.screens.survey

import com.eumeter.look.EuTopBar
import com.eumeter.look.EuLabel
import com.eumeter.look.euBarBleed
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.ui.survey.Survey

/** Standalone destination (Settings → Surveys). The Manage hub embeds [SurveysManageContent] directly. */
@Composable
fun SurveysScreen(
    onBack: () -> Unit,
    onCreateSurvey: () -> Unit,
    onEditSurvey: (Long) -> Unit,
    onTakeSurvey: (Long) -> Unit,
    onSeeSurvey: (Long) -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        EuTopBar("Surveys", onBack = onBack, modifier = Modifier.euBarBleed(16.dp, 16.dp))
        SurveysManageContent(
            onCreateSurvey = onCreateSurvey,
            onEditSurvey   = onEditSurvey,
            onTakeSurvey   = onTakeSurvey,
            onSeeSurvey    = onSeeSurvey,
        )
    }
}

/**
 * The survey manager itself — prominent, labelled "New survey" / "Import"
 * buttons (never bare header icons that can vanish against the background),
 * plus the survey list with take/edit/delete. Shared between the standalone
 * screen and the Manage hub's Surveys tab. A tap on a survey shows the answers given to it ([onSeeSurvey]: the log,
 * on that survey); the pencil edits it (a tap used to, and there was no way to see what Delete would take).
 */
@Composable
fun SurveysManageContent(
    onCreateSurvey: () -> Unit,
    onEditSurvey: (Long) -> Unit,
    onTakeSurvey: (Long) -> Unit,
    onSeeSurvey: (Long) -> Unit = {},
    viewModel: SurveysViewModel = hiltViewModel(),
) {
    val surveys     by viewModel.surveys.collectAsStateWithLifecycle()
    val importError by viewModel.importError.collectAsStateWithLifecycle()

    var showImportDialog by remember { mutableStateOf(false) }
    var pendingDelete    by remember { mutableStateOf<Survey?>(null) }
    val surveyFileContext = androidx.compose.ui.platform.LocalContext.current

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment     = Alignment.CenterVertically,
            modifier              = Modifier.padding(vertical = 8.dp),
        ) {
            FilledTonalButton(onClick = onCreateSurvey) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                EuLabel("New survey")
            }
            // Survey definitions travel as small files — questions only,
            // never anyone's responses.
            val surveyImportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    val text = runCatching {
                        surveyFileContext.contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                    if (text != null) viewModel.importSurvey(text) { }
                }
            }
            TextButton(onClick = {
                surveyImportLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            }) {
                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                EuLabel("Import file")
            }
            TextButton(onClick = { showImportDialog = true }) { EuLabel("Paste") }
        }
        importError?.let {
            Text(
                text     = it,
                style    = MaterialTheme.typography.bodySmall,
                color    = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        if (surveys.isEmpty()) {
            Box(
                modifier         = Modifier.fillMaxSize().padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text      = "No surveys yet.\nBuild one with the New survey button, or import a shared survey code.",
                    style     = MaterialTheme.typography.bodyMedium,
                    color     = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            var pendingShareText by remember { mutableStateOf<String?>(null) }
            val shareLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
            ) { uri ->
                val text = pendingShareText
                pendingShareText = null
                if (uri != null && text != null) {
                    runCatching {
                        surveyFileContext.contentResolver.openOutputStream(uri)
                            ?.bufferedWriter()?.use { it.write(text) }
                    }
                }
            }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier            = Modifier.fillMaxSize().padding(vertical = 4.dp),
            ) {
                items(surveys, key = { it.id }) { survey ->
                    SurveyRow(
                        survey   = survey,
                        onClick  = { onSeeSurvey(survey.id) },
                        onEdit   = { onEditSurvey(survey.id) },
                        onTake   = { onTakeSurvey(survey.id) },
                        onDelete = { pendingDelete = survey },
                        onShare  = {
                            viewModel.exportSurveyText(survey.id) { text ->
                                if (text != null) {
                                    pendingShareText = text
                                    shareLauncher.launch("${survey.title.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim()}.eumeter-survey.json")
                                }
                            }
                        },
                    )
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    // ── Import dialog ─────────────────────────────────────────────────────────
    if (showImportDialog) {
        var pasted by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = {
                showImportDialog = false
                viewModel.clearImportError()
            },
            title = { Text("Import survey") },
            text  = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text  = "Paste a survey code shared from eumeter.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value         = pasted,
                        onValueChange = {
                            pasted = it
                            viewModel.clearImportError()
                        },
                        placeholder   = { Text("{\"fmt\":\"eumeter.survey\", …}") },
                        minLines      = 3,
                        maxLines      = 6,
                        modifier      = Modifier.fillMaxWidth(),
                        isError       = importError != null,
                    )
                    importError?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text  = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                FilledTonalButton(
                    enabled = pasted.isNotBlank(),
                    onClick = {
                        viewModel.importSurvey(pasted) { newId ->
                            showImportDialog = false
                            onEditSurvey(newId)
                        }
                    },
                ) { EuLabel("Import") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showImportDialog = false
                    viewModel.clearImportError()
                }) { EuLabel("Cancel") }
            },
        )
    }

    // ── Delete confirmation ───────────────────────────────────────────────────
    pendingDelete?.let { survey ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title            = { Text("Delete \"${survey.title}\"?") },
            text             = { Text("The survey, its metric and tile, and all recorded responses will be permanently deleted.") },
            confirmButton    = {
                TextButton(onClick = {
                    viewModel.deleteSurvey(survey.id)
                    pendingDelete = null
                }) { Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
            },
            dismissButton    = {
                TextButton(onClick = { pendingDelete = null }) { EuLabel("Keep") }
            },
        )
    }
}

@Composable
private fun SurveyRow(
    survey: Survey,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onTake: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit = {},
) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text     = survey.title,
                    style    = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                survey.description?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text     = it,
                        style    = MaterialTheme.typography.bodySmall,
                        color    = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onShare) {
                Icon(
                    imageVector        = Icons.Outlined.Share,
                    contentDescription = "Share as file",
                    tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Outlined.Edit, contentDescription = "Edit survey", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onTake) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Take survey")
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector        = Icons.Outlined.Delete,
                    contentDescription = "Delete survey",
                    tint               = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
