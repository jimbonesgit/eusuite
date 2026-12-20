package com.eumeter.app.ui.screens.manage

import com.eumeter.look.EuLabel
import com.eumeter.look.euBarBleed
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import com.eumeter.look.EuSwitch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.domain.model.Metric

/** How far the pulled form moves per unit of finger travel: a rubber band, not a slide. */
private const val PULL_FOLLOW = 0.5f

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CreateMetricScreen(
    onBack: () -> Unit,
    onCreateSurvey: () -> Unit = {},
    /** Room start-survey path: builder opens WITHOUT popping this screen, so
     *  the in-progress room draft survives the round trip. */
    onCreateSurveyForRoom: () -> Unit = onCreateSurvey,
    /** InputType name decided BY THE ADD MENU (room / standing note / alarm
     *  / spacer). When set, the form opens already being that thing: no type
     *  picker, the title names it, only its own fields show. Null = the
     *  ordinary "New metric" form, whose picker then lists only the
     *  measurement types — the menu-door types would be clutter there. */
    initialType: String? = null,
    viewModel: CreateMetricViewModel = hiltViewModel(),
) {
    val state             by viewModel.uiState.collectAsStateWithLifecycle()
    val saveFocus = androidx.compose.ui.platform.LocalFocusManager.current
    val availableTagNames by viewModel.availableTagNames.collectAsStateWithLifecycle()
    val availableSurveys  by viewModel.availableSurveys.collectAsStateWithLifecycle()

    LaunchedEffect(state.savedSuccessfully) {
        if (state.savedSuccessfully) onBack()
    }

    // The menu already decided what this is — seed once, exactly as tapping
    // the type's chip would have (defaults + prefills included).
    val lockedType = remember(initialType) {
        initialType?.let { runCatching { Metric.InputType.valueOf(it) }.getOrNull() }
    }
    // "START:<type>": the ordinary form with that type already chosen and every other one still offered (a family
    // app's "New metric in eumeter…" knows what it can be linked to, but the person decides)
    val startType = remember(initialType) {
        initialType?.takeIf { it.startsWith("START:") }?.let { runCatching { Metric.InputType.valueOf(it.removePrefix("START:")) }.getOrNull() }
    }
    var started by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(startType) {
        if (startType != null && !started) { started = true; viewModel.update { if (inputType == startType) this else copy(inputType = startType).withTypeDefaults() } }
    }
    LaunchedEffect(lockedType) {
        if (lockedType != null) {
            viewModel.update {
                if (inputType == lockedType) this
                else copy(inputType = lockedType).withTypeDefaults()
            }
            if (lockedType == Metric.InputType.ROOM) viewModel.prefillRoomColour()
            if (lockedType == Metric.InputType.ALARM) viewModel.prefillAlarmSound()
        }
    }

    // ── Swipe-down-to-cancel ──────────────────────────────────────────────
    // Drag down anywhere on the scrolling form (while it's at its top) to
    // pull the screen down, and release past the threshold to dismiss
    // without saving. The ViewModel is scoped to this NavBackStackEntry, so
    // closing and re-opening "New Metric" yields a fresh, empty form.
    //
    // A DELIBERATE pull, not a twitch (Jim, 2026-10-09: "pull down is too
    // easily triggered to discard stuff being made, it's just too trigger
    // happy"). Three guards: the form follows the finger at half speed, so
    // it reads as a rubber band rather than a page sliding away; the
    // release threshold is a third of the screen (never under 200dp)
    // instead of 80dp; and a form that already has anything typed in it
    // asks before it goes — a blank form still just closes.
    val density = LocalDensity.current
    var containerHeightPx by remember { mutableStateOf(0f) }
    val dismissThresholdPx = with(density) { maxOf(200.dp.toPx(), containerHeightPx * 0.35f) }
    var pulledDown by remember { mutableStateOf(0f) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val nestedScrollConn = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y < 0f && pulledDown > 0f) {
                    val consume = kotlin.math.max(available.y, -pulledDown)
                    pulledDown += consume
                    return Offset(0f, consume)
                }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    pulledDown += available.y
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }
        }
    }
    if (confirmDiscard) {
        val what = when (lockedType) {
            Metric.InputType.ROOM     -> "room"
            Metric.InputType.NOTE     -> "standing note"
            Metric.InputType.TODO     -> "to-do list"
            Metric.InputType.ALARM    -> "alarm"
            Metric.InputType.TIMER    -> "timer"
            Metric.InputType.REMINDER -> "reminder"
            else                      -> "metric"
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this new $what?") },
            text  = { Text("What you have filled in so far will be lost.") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; onBack() }) { EuLabel("Discard", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { EuLabel("Keep editing") } },
        )
    }

    // Rendered as a regular in-NavHost screen (NOT a ModalBottomSheet).
    // ModalBottomSheet lives in its own Android Window, which would sit above
    // the root-level `PulseOverlay` and obstruct the always-visible
    // note/pulse/hue buttons — including the home-via-pulse-tap shortcut.
    // Keeping this inside the NavHost lets PulseOverlay (z-above the host)
    // remain on top, per the design rule that those buttons are always
    // available on every screen.
    androidx.compose.material3.Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { containerHeightPx = it.height.toFloat() }
                // Half speed: the form lags the finger, a rubber band.
                .graphicsLayer { translationY = pulledDown * PULL_FOLLOW }
                .nestedScroll(nestedScrollConn)
                .pointerInput(Unit) {
                    // Observer-only: detect when all pointers lift and decide
                    // whether to dismiss (past threshold) or snap back.
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Final)
                            val allUp = ev.changes.all { !it.pressed }
                            if (allUp && pulledDown > 0f) {
                                val past = pulledDown > dismissThresholdPx
                                pulledDown = 0f
                                if (past) {
                                    if (state.hasUserContent()) confirmDiscard = true else onBack()
                                }
                            }
                        }
                    }
                }
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                // Leave room at the bottom for the always-visible pulse / note
                // / hue button row so content can't scroll under them.
                .padding(bottom = 112.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Visual drag handle — swipe gesture is handled by the
            // NestedScrollConnection above; this is purely an affordance.
            Box(
                modifier         = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.euBarBleed().fillMaxWidth()
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = when (lockedType) {
                        Metric.InputType.ROOM   -> "New room"
                        Metric.InputType.NOTE   -> "New standing note"
                        Metric.InputType.TODO   -> "New to-do list"
                        Metric.InputType.ALARM  -> "New alarm"
                        Metric.InputType.TIMER  -> "New timer"
                        Metric.InputType.REMINDER -> "New reminder"
                        Metric.InputType.SPACER -> "New spacer"
                        else                    -> "New metric"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(12.dp))

            // An alarm's name is optional and lives behind its "More" —
            // "just an uncategorised alarm is fine as its own thing" (Jim).
            if (state.inputType != Metric.InputType.SPACER && state.inputType != Metric.InputType.ALARM &&
                state.inputType != Metric.InputType.TIMER && !state.isSingleReminder
            ) {
                OutlinedTextField(
                    value         = state.name,
                    onValueChange = { viewModel.update { copy(name = it) } },
                    label         = { Text("Name") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                    isError       = state.error != null && state.name.isBlank(),
                )
                Spacer(Modifier.height(12.dp))
            }

            // Input type picker — hidden entirely when the add menu already
            // decided the type (a "New room" form offering to become a
            // spacer is exactly the clutter the menu split removes).
            var typeMenuExpanded by remember { mutableStateOf(false) }
            if (lockedType == null) {
                // Type picker as a compact GRID of chips. Only the
                // measurement types: room / standing note / alarm / spacer
                // have their own doors on the add menu now, so listing them
                // here too just made every list longer.
                Text(
                    text  = "Type",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement   = Arrangement.spacedBy(2.dp),
                    modifier              = Modifier.fillMaxWidth(),
                ) {
                    listOf(
                        Metric.InputType.BOOLEAN,
                        Metric.InputType.NUMERIC,
                        Metric.InputType.DURATION,
                        Metric.InputType.STRING,
                        Metric.InputType.MULTIPLE_CHOICE,
                        Metric.InputType.SURVEY,
                    ).forEach { type ->
                        androidx.compose.material3.FilterChip(
                            selected = state.inputType == type,
                            onClick  = {
                                // A tap on the already-selected chip must not
                                // reapply switch-defaults over explicit settings.
                                viewModel.update {
                                    if (inputType == type) this
                                    else copy(inputType = type).withTypeDefaults()
                                }
                            },
                            label    = { EuLabel(type.displayName) },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            // Plain-language guidance for the chosen type — always visible so
            // potentially confusing names ("Standing Note", "Spacer") explain
            // themselves without a tap.
            Text(
                text  = state.inputType.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(12.dp))

            // Type-specific + shared config fields (goal, period, editLock, description, etc.)
            MetricTypeFields(
                onCreateTag      = { viewModel.addTag(it) },
                state            = state,
                onUpdate         = viewModel::update,
                roomHex          = viewModel.roomColorHex.collectAsStateWithLifecycle().value,
                availableTags    = availableTagNames,
                availableSurveys = availableSurveys,
                onCreateSurvey   = onCreateSurvey,
                onCreateSurveyForRoom = onCreateSurveyForRoom,
            )

            state.error?.let { err ->
                Spacer(Modifier.height(8.dp))
                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            if (state.inputType != Metric.InputType.SPACER && state.inputType != Metric.InputType.ALARM &&
                state.inputType != Metric.InputType.TIMER && state.inputType != Metric.InputType.ROOM
            ) {
                Spacer(Modifier.height(24.dp))
                Row(
                    modifier             = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment    = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        if (state.inputType.isNoteLike) "Show note preview" else "Show current value",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    EuSwitch(
                        checked         = state.showValue,
                        onCheckedChange = { viewModel.update { copy(showValue = it) } },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            FilledTonalButton(
                // A TYPED TIME COUNTS ON SAVE. The quiet time and day fields commit
                // when they lose focus, and a tap on a button does not take focus
                // on a phone: "5pm" then Save stored a reminder with no time,
                // which never fires (Jim, 2026-10-02). Clearing focus first
                // commits whatever is typed, synchronously, before save() reads it.
                onClick  = { saveFocus.clearFocus(); viewModel.save() },
                enabled  = !state.isSaving,
                modifier = Modifier.fillMaxWidth(),
            ) {
                EuLabel(
                    if (state.isSaving) "Saving…"
                    else if (state.targetPanelId > 0L) "Add to compound tile"
                    // The button names what is being made, like the title above.
                    else when (lockedType) {
                        Metric.InputType.ROOM     -> "Create room"
                        Metric.InputType.NOTE     -> "Create standing note"
                        Metric.InputType.TODO     -> "Create to-do list"
                        Metric.InputType.ALARM    -> "Create alarm"
                        Metric.InputType.TIMER    -> "Create timer"
                        Metric.InputType.REMINDER -> "Create reminder"
                        Metric.InputType.SPACER   -> "Create spacer"
                        else                      -> "Create metric & tile"
                    }
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
