package com.eumeter.desktop.ui

import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import com.eumeter.look.EuLabel
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.eumeter.desktop.model.showAt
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
    /** The survey being taken or read, as a restorable token
     *  ("survey:<id>", "responses:<uid>"); see HomeScreen. */
    onDeepChanged: (String?) -> Unit = {},
    initialDeep: String? = null,
    onConsumedDeep: () -> Unit = {},
    /** "+ New survey" from a room's settings or a survey metric's form. */
    openBuilder: Boolean = false,
    onConsumedBuilder: () -> Unit = {},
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
    androidx.compose.runtime.LaunchedEffect(initialDeep) {
        val d = initialDeep ?: return@LaunchedEffect
        when {
            d.startsWith("survey:") -> d.removePrefix("survey:").toLongOrNull()?.let { route = SurveyRoute.Take(it) }
            d.startsWith("responses:") -> route = SurveyRoute.Responses(d.removePrefix("responses:"))
        }
        onConsumedDeep()
    }
    val deep: String? = when (val r = route) {
        is SurveyRoute.Take -> "survey:${r.surveyId}"
        is SurveyRoute.Responses -> "responses:${r.surveyUid}"
        else -> null
    }
    androidx.compose.runtime.LaunchedEffect(deep, initialDeep, initialSurveyId) {
        if (initialDeep == null && initialSurveyId == null) onDeepChanged(deep)
    }
    androidx.compose.runtime.LaunchedEffect(openBuilder) {
        if (openBuilder) { route = SurveyRoute.Build(null); onConsumedBuilder() }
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
    // EVERY SURVEY, WHEREVER IT LIVES.
    //
    // Under full physical separation a room folder is the sole record of its
    // room, so a questionnaire used inside one is genuinely not in the main
    // record. That is right, and it is also no reason for this screen to
    // pretend those surveys do not exist: "manage surveys" that shows a
    // fraction of your surveys is the thing that sent someone hunting for a
    // survey they could plainly see on the phone.
    //
    // So the list is consolidated and SAYS WHERE EACH ONE LIVES — yours
    // first, then a section per room — and each row carries its own action
    // to copy itself into the main record. Nothing is hidden behind a
    // toggle and nothing is taken in bulk.
    var roomSurveys by remember { mutableStateOf<List<RoomSurveyScan.Found>>(emptyList()) }
    // Re-scanned whenever the main record's surveys change, so a copy just
    // taken is reflected on both sides without a manual refresh.
    androidx.compose.runtime.LaunchedEffect(store, surveys.size) {
        roomSurveys = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { RoomSurveyScan.scan(store) }.getOrDefault(emptyList())
        }
    }
    // Titles already in the main record. Used ONLY to label a room survey as
    // already copied — never to hide it. Matching on title rather than uid
    // because a copy is a new survey with a new uid by design, so uid could
    // never match; the label is a hint, and copying again is allowed.
    val haveTitles = remember(surveys) { surveys.map { it.title.trim().lowercase() }.toSet() }
    val byRoom = remember(roomSurveys) { roomSurveys.groupBy { it.roomName } }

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
            TextButton(onClick = { importing = true }, modifier = Modifier.handCursor()) {
                EuLabel("Import…")
            }
        }
        Spacer(Modifier.height(12.dp))

        // NOTHING AT ALL, anywhere — the only genuinely empty case.
        if (surveys.isEmpty() && roomSurveys.isEmpty()) {
            // Says what was actually looked at, so a missing survey is
            // diagnosable instead of just absent.
            val surveyRows = store.rows(com.eumeter.desktop.model.T.SURVEYS).size
            EmptyHint(
                if (surveyRows > 0) {
                    "This record contains $surveyRows survey" +
                        (if (surveyRows == 1) "" else "s") +
                        " that could not be read: deleted, or missing the sync id " +
                        "every row needs. Backing up once from the phone rewrites them."
                } else {
                    "No surveys here or in any room. Build one, or paste a shared " +
                        "survey with “Import…”. A survey made on the phone appears " +
                        "here once the phone has backed up and this device has synced."
                },
            )
            return@Column
        }

        ScrollableList {
          // WHERE THIS ONE LIVES, said once per group rather than repeated
          // on every row. The heading is what turns a flat list into an
          // answer to "where is it?".
          if (roomSurveys.isNotEmpty()) {
              item {
                  SurveyPlaceHeading(
                      "Yours",
                      "In your own record: usable anywhere, on every device.",
                  )
              }
          }
          if (surveys.isEmpty()) {
              item {
                  EmptyHint(
                      "None of your own yet: the surveys below live in rooms. " +
                          "“Copy to mine” takes one into your record.",
                  )
              }
          }
          items(surveys) { survey ->
            val uid = adapter.rowOf(survey)?.optString("uid").orEmpty()
            val taken = if (uid.isBlank()) 0 else responseCount(uid)
            // a tap shows the answers given to it, as on the phone
            Surface(
                onClick = { onResponses(uid) },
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
                    FilledTonalButton(onClick = { onTake(survey) }, modifier = Modifier.handCursor()) {
                        EuLabel("Take")
                    }
                    Spacer(Modifier.width(8.dp))
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menu = true }, modifier = Modifier.handCursor()) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "More")
                        }
                        com.eumeter.look.EuMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            com.eumeter.look.EuMenuItem(
                                text = { EuLabel(if (taken == 0) "No responses yet" else "Responses ($taken)") },
                                enabled = taken > 0,
                                onClick = { menu = false; onResponses(uid) },
                            )
                            com.eumeter.look.EuMenuItem(
                                text = { EuLabel("Edit") },
                                onClick = { menu = false; onEdit(survey) },
                            )
                            com.eumeter.look.EuMenuItem(
                                text = { EuLabel("Copy shareable text") },
                                onClick = {
                                    menu = false
                                    exporting = survey.title to SurveyCodec.encode(survey)
                                },
                            )
                            com.eumeter.look.EuMenuItem(
                                text = { EuLabel("Put on home") },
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
                            com.eumeter.look.EuMenuItem(
                                text = { EuLabel(if (survey.isArchived) "Unarchive" else "Archive") },
                                onClick = {
                                    menu = false
                                    adapter.rowOf(survey)?.let {
                                        SurveyOps.archiveSurvey(store, it, !survey.isArchived)
                                    }
                                },
                            )
                            com.eumeter.look.EuMenuItem(
                                text = { EuLabel("Delete", color = MaterialTheme.colorScheme.error) },
                                onClick = { menu = false; confirmDelete = survey },
                            )
                        }
                    }
                }
            }
        }

          // ── One section per room ────────────────────────────────────────
          //
          // Each room's surveys under that room's name, each row with its own
          // "Copy to mine". A room's questionnaire is shown whether or not
          // you already hold a copy — this screen's job is to say what exists
          // and where, and hiding a room's survey because a same-named one
          // sits in your record would be answering a different question.
          byRoom.forEach { (roomName, found) ->
              item {
                  val joined = found.any { it.joined }
                  SurveyPlaceHeading(
                      roomName + if (joined) " · joined" else "",
                      "In this room's own record. Its sittings stay in the room; " +
                          "a copy of the questionnaire can live in yours too.",
                  )
              }
              items(found) { f ->
                  val already = f.survey.title.trim().lowercase() in haveTitles
                  Surface(
                      color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                      shape = MaterialTheme.shapes.small,
                      modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                  ) {
                      Row(
                          Modifier.padding(12.dp),
                          verticalAlignment = Alignment.CenterVertically,
                      ) {
                          Column(Modifier.weight(1f)) {
                              Text(
                                  f.survey.title.ifBlank { "(untitled)" },
                                  style = MaterialTheme.typography.bodyLarge,
                              )
                              Text(
                                  buildString {
                                      append(f.survey.questions.size)
                                      append(
                                          if (f.survey.questions.size == 1) " question"
                                          else " questions",
                                      )
                                      append(" · ")
                                      append(
                                          if (f.responses == 0) "never taken"
                                          else "taken ${f.responses}× here",
                                      )
                                      if (f.isStartSurvey) append(" · starts a visit")
                                      if (already) append(" · you have a copy")
                                  },
                                  style = MaterialTheme.typography.bodySmall,
                                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                              )
                          }
                          // THE SAME DOOR AS IMPORT. The copy travels as the
                          // portable "eumeter.survey" string, so one taken
                          // from a room and one pasted from a friend arrive
                          // by a single code path — and the copy is a NEW
                          // survey with its own uid, never a second claim on
                          // the room's row, which is what keeps "which one am
                          // I editing?" answerable.
                          FilledTonalButton(
                              onClick = {
                                  SurveyOps.importSurvey(
                                      store, SurveyCodec.encode(f.survey),
                                  )
                              },
                              modifier = Modifier.handCursor(),
                          ) { EuLabel(if (already) "Copy again" else "Copy to mine") }
                          Spacer(Modifier.width(8.dp))
                          // Sharing a room's survey onward needs no copy in
                          // your record first — it is the same portable text.
                          var rmenu by remember(f.sourceUid) { mutableStateOf(false) }
                          Box {
                              IconButton(
                                  onClick = { rmenu = true },
                                  modifier = Modifier.handCursor(),
                              ) {
                                  Icon(Icons.Outlined.MoreVert, contentDescription = "More")
                              }
                              com.eumeter.look.EuMenu(
                                  expanded = rmenu,
                                  onDismissRequest = { rmenu = false },
                              ) {
                                  com.eumeter.look.EuMenuItem(
                                      text = { EuLabel("Copy shareable text") },
                                      onClick = {
                                          rmenu = false
                                          exporting = f.survey.title to
                                              SurveyCodec.encode(f.survey)
                                      },
                                  )
                              }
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
                    " in your record: answers you gave are not deleted with the form."
            } else {
                "The survey stops being offered. Nothing has been recorded with it yet."
            },
            confirmLabel = "Delete",
            destructive = true,
            onDismiss = { confirmDelete = null },
            onConfirm = {
                adapter.rowOf(survey)?.let { SurveyOps.deleteSurvey(store, it) }
                confirmDelete = null
            },
        )
    }
}

/**
 * A group heading naming WHERE the surveys under it live.
 *
 * Its whole job is to make the consolidated list answer "where is it?" —
 * a survey in a room and one in your own record are different things, and a
 * flat list of titles would say they were the same.
 */
@Composable
private fun SurveyPlaceHeading(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "Paste a shared survey. It arrives as its own copy: editing it " +
                        "here does not change anyone else's.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                com.eumeter.look.EuOutlinedTextField(
                    value = text,
                    onValueChange = { text = it; rejected = false },
                    minLines = 5,
                    isError = rejected,
                    supportingText = if (rejected) {
                        { Text("That is not a survey: check the whole text was copied.") }
                    } else null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            FilledTonalButton(
                onClick = { if (!onImport(text)) rejected = true },
                enabled = text.isNotBlank(),
                modifier = Modifier.handCursor(),
            ) { EuLabel("Import") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

@Composable
private fun ShareSurveyDialog(title: String, text: String, onDismiss: () -> Unit) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share “$title”") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "Anyone can paste this into their own eumeter to get the same survey.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                com.eumeter.look.EuOutlinedTextField(
                    value = text,
                    onValueChange = {},
                    readOnly = true,
                    minLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            FilledTonalButton(
                onClick = {
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
                    onDismiss()
                },
                modifier = Modifier.handCursor(),
            ) { EuLabel("Copy") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Close") } },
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
            TextButton(onClick = onBack, modifier = Modifier.handCursor()) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); EuLabel("Surveys") }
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
                        showAt(response.completedAt, null),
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
