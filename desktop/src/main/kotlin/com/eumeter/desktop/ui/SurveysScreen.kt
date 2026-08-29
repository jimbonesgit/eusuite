package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.formatAt
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.SurveyOps
import com.eumeter.ui.survey.Survey
import com.eumeter.ui.survey.SurveyCodec
import com.eumeter.ui.survey.display

/** Where the surveys screen currently is. */
private sealed interface SurveyRoute {
    data object Hub : SurveyRoute
    data class Build(val surveyId: Long?) : SurveyRoute
    data class Take(val surveyId: Long) : SurveyRoute
    data class Responses(val surveyUid: String) : SurveyRoute
}

/**
 * Surveys: the hub, the builder, taking one, and reading past sittings.
 *
 * Surveys have always synced to this device — they are five of the fifteen
 * tables the store already merges and journals. What was missing was any way
 * to SEE them, which is why a survey panel on the desktop home grid drew
 * correctly and then did nothing when clicked.
 *
 * Import/export go through the same portable "eumeter.survey" string the
 * phone uses, so a validated questionnaire (PHQ-9, GAD-7) pasted in here is
 * the same survey on both devices.
 */
@Composable
fun SurveysScreen(
    store: DesktopStore,
    initialSurveyId: Long? = null,
    onConsumedInitial: () -> Unit = {},
    /**
     * How to leave the sub-screen this is showing (builder, a survey being
     * taken, a response list), or null on the hub. The app's back button
     * uses it, so back leaves the survey before it leaves the tab.
     */
    onInnerBackChange: ((() -> Unit)?) -> Unit = {},
) {
    val revision by store.revision.collectAsState()
    val adapter = remember(store) { SurveyAdapter(store) }
    var route by remember { mutableStateOf<SurveyRoute>(SurveyRoute.Hub) }

    // A survey panel on the home grid asks for one specific survey.
    androidx.compose.runtime.LaunchedEffect(initialSurveyId) {
        initialSurveyId?.let { route = SurveyRoute.Take(it); onConsumedInitial() }
    }

    val surveys = remember(revision) { adapter.surveys() }

    // Report the way out to the app's back button — anywhere but the hub,
    // back means "return to the list of surveys".
    val onHub = route is SurveyRoute.Hub
    androidx.compose.runtime.DisposableEffect(onHub) {
        onInnerBackChange(if (onHub) null else ({ route = SurveyRoute.Hub }))
        onDispose { onInnerBackChange(null) }
    }

    when (val r = route) {
        is SurveyRoute.Hub -> SurveyHub(
            store = store,
            surveys = surveys,
            responseCount = { uid -> adapter.responseCount(uid) },
            onNew = { route = SurveyRoute.Build(null) },
            onEdit = { route = SurveyRoute.Build(it.id) },
            onTake = { route = SurveyRoute.Take(it.id) },
            onResponses = { uid -> route = SurveyRoute.Responses(uid) },
        )

        is SurveyRoute.Build -> SurveyBuilderScreen(
            store = store,
            existing = r.surveyId?.let { id -> surveys.firstOrNull { it.id == id } },
            onDone = { route = SurveyRoute.Hub },
        )

        is SurveyRoute.Take -> {
            val survey = surveys.firstOrNull { it.id == r.surveyId }
            if (survey == null) {
                EmptyHint("That survey is no longer in this record.")
            } else {
                SurveyTakeScreen(store, survey) { route = SurveyRoute.Hub }
            }
        }

        is SurveyRoute.Responses -> SurveyResponsesScreen(
            store = store,
            surveyUid = r.surveyUid,
            onBack = { route = SurveyRoute.Hub },
        )
    }
}

@Composable
private fun SurveyHub(
    store: DesktopStore,
    surveys: List<Survey>,
    responseCount: (String) -> Int,
    onNew: () -> Unit,
    onEdit: (Survey) -> Unit,
    onTake: (Survey) -> Unit,
    onResponses: (String) -> Unit,
) {
    val adapter = remember(store) { SurveyAdapter(store) }
    var importing by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmDelete by remember { mutableStateOf<Survey?>(null) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // The phone calls this "manage surveys", and it is the same
            // thing: EVERY survey in the record, not the ones a metric
            // happens to point at. Matching the name matters — "Surveys"
            // beside a "Tags" screen that does mean manage-tags reads as a
            // different, narrower thing.
            Text("Manage surveys", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(12.dp))
            IconButton(onClick = onNew, modifier = Modifier.size(28.dp).handCursor()) {
                Icon(Icons.Outlined.Add, contentDescription = "New survey")
            }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { importing = true }, modifier = Modifier.handCursor()) {
                Text("Import…")
            }
        }
        Spacer(Modifier.height(12.dp))

        if (surveys.isEmpty()) {
            // Says what was actually looked at, so a missing survey is
            // diagnosable instead of just absent.
            val surveyRows = store.rows(com.eumeter.desktop.model.T.SURVEYS).size
            EmptyHint(
                if (surveyRows > 0) {
                    "This record contains $surveyRows survey" +
                        (if (surveyRows == 1) "" else "s") +
                        " that could not be read — deleted, or missing the sync id " +
                        "every row needs. Backing up once from the phone rewrites them."
                } else {
                    "No surveys in this record. Build one, or paste a shared survey " +
                        "with “Import…”. A survey made on the phone appears here once " +
                        "the phone has backed up and this device has synced."
                },
            )
            return@Column
        }

        ScrollableList {
          items(surveys) { survey ->
            val uid = adapter.rowOf(survey)?.optString("uid").orEmpty()
            val taken = if (uid.isBlank()) 0 else responseCount(uid)
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Row(
                    Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(survey.title, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            buildString {
                                append(survey.questions.size)
                                append(if (survey.questions.size == 1) " question" else " questions")
                                append(" · ")
                                append(if (taken == 0) "never taken" else "taken $taken×")
                                if (survey.isArchived) append(" · archived")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(onClick = { onTake(survey) }, modifier = Modifier.handCursor()) {
                        Text("Take")
                    }
                    Spacer(Modifier.width(8.dp))
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menu = true }, modifier = Modifier.handCursor()) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "More")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(if (taken == 0) "No responses yet" else "Responses ($taken)") },
                                enabled = taken > 0,
                                onClick = { menu = false; onResponses(uid) },
                            )
                            DropdownMenuItem(
                                text = { Text("Edit") },
                                onClick = { menu = false; onEdit(survey) },
                            )
                            DropdownMenuItem(
                                text = { Text("Copy shareable text") },
                                onClick = {
                                    menu = false
                                    exporting = survey.title to SurveyCodec.encode(survey)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Put on home grid") },
                                enabled = adapter.rowOf(survey)?.let {
                                    SurveyOps.metricForSurvey(store, it)
                                } == null,
                                onClick = {
                                    menu = false
                                    adapter.rowOf(survey)?.let {
                                        SurveyOps.createMetricForSurvey(store, it)
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(if (survey.isArchived) "Unarchive" else "Archive") },
                                onClick = {
                                    menu = false
                                    adapter.rowOf(survey)?.let {
                                        SurveyOps.archiveSurvey(store, it, !survey.isArchived)
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Delete") },
                                onClick = { menu = false; confirmDelete = survey },
                            )
                        }
                    }
                }
            }
        }
        }
    }

    if (importing) {
        ImportSurveyDialog(
            onDismiss = { importing = false },
            onImport = { text ->
                val ok = SurveyOps.importSurvey(store, text) != null
                if (ok) importing = false
                ok
            },
        )
    }

    exporting?.let { (title, text) ->
        ShareSurveyDialog(title, text) { exporting = null }
    }

    confirmDelete?.let { survey ->
        val uid = adapter.rowOf(survey)?.optString("uid").orEmpty()
        val taken = if (uid.isBlank()) 0 else responseCount(uid)
        ConfirmDialog(
            title = "Delete “${survey.title}”?",
            // Responses are RECORD — what someone actually answered, on a day.
            // Deleting the questionnaire must not delete the answers.
            body = if (taken > 0) {
                "The survey stops being offered. Its $taken recorded " +
                    (if (taken == 1) "response stays" else "responses stay") +
                    " in your record — answers you gave are not deleted with the form."
            } else {
                "The survey stops being offered. Nothing has been recorded with it yet."
            },
            confirmLabel = "Delete",
            onDismiss = { confirmDelete = null },
            onConfirm = {
                adapter.rowOf(survey)?.let { SurveyOps.deleteSurvey(store, it) }
                confirmDelete = null
            },
        )
    }
}

@Composable
private fun ImportSurveyDialog(onDismiss: () -> Unit, onImport: (String) -> Boolean) {
    var text by remember { mutableStateOf("") }
    var rejected by remember { mutableStateOf(false) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import a survey") },
        text = {
            Column {
                Text(
                    "Paste a shared survey. It arrives as its own copy — editing it " +
                        "here does not change anyone else's.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; rejected = false },
                    minLines = 5,
                    isError = rejected,
                    supportingText = if (rejected) {
                        { Text("That is not a survey — check the whole text was copied.") }
                    } else null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (!onImport(text)) rejected = true },
                enabled = text.isNotBlank(),
                modifier = Modifier.handCursor(),
            ) { Text("Import") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ShareSurveyDialog(title: String, text: String, onDismiss: () -> Unit) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share “$title”") },
        text = {
            Column {
                Text(
                    "Anyone can paste this into their own eumeter to get the same survey.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = {},
                    readOnly = true,
                    minLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
                    onDismiss()
                },
                modifier = Modifier.handCursor(),
            ) { Text("Copy") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** Past sittings of one survey, newest first. */
@Composable
private fun SurveyResponsesScreen(store: DesktopStore, surveyUid: String, onBack: () -> Unit) {
    val revision by store.revision.collectAsState()
    val adapter = remember(store) { SurveyAdapter(store) }
    val survey = remember(revision, surveyUid) { adapter.surveyByUid(surveyUid) }
    val responses = remember(revision, surveyUid) { adapter.responsesFor(surveyUid) }
    val questionsByUid = remember(revision) { adapter.questionsByUid() }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, modifier = Modifier.handCursor()) { Text("← Surveys") }
            Spacer(Modifier.width(8.dp))
            Text(survey?.title ?: "Responses", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(12.dp))

        if (responses.isEmpty()) {
            EmptyHint("No responses recorded yet.")
            return@Column
        }

        ScrollableList {
          items(responses) { response ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        formatAt(response.completedAt, null),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (response.answers.isEmpty()) {
                        Text(
                            "No answers recorded.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    response.answers.forEach { answer ->
                        // Answers are matched to the question they were GIVEN
                        // to, by uid — a question edited or removed since must
                        // not silently re-label an old answer.
                        val qUid = adapter.questionUidOfAnswer(
                            adapter.rowUidOfResponse(response) ?: "", answer,
                        )
                        val question = qUid?.let { questionsByUid[it] }
                        Column(Modifier.padding(vertical = 3.dp)) {
                            Text(
                                question?.prompt ?: "(question no longer in this survey)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                answer.display(question),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
        }
    }
}
