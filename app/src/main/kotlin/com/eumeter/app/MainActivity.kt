package com.eumeter.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.usecase.BackupUseCase
import com.eumeter.app.ui.EntryUndoViewModel
import com.eumeter.app.ui.UndoChip
import com.eumeter.app.ui.components.pulse.PulseOverlay
import com.eumeter.app.ui.navigation.EumeterNavHost
import com.eumeter.app.ui.navigation.Screen
import com.eumeter.app.ui.theme.EumeterTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var settings: SettingsDataStore
    @Inject lateinit var backupUseCase: BackupUseCase

    /**
     * Survey deep link (home-screen widget → questionnaire). The extra arrives
     * either with the launching intent or via onNewIntent (launchMode is
     * singleTop); EumeterRoot observes this flow, navigates to the survey entry
     * screen, and clears it so rotation doesn't re-navigate.
     */
    private val pendingSurveyId = MutableStateFlow<Long?>(null)

    private fun readSurveyExtra(intent: Intent?) {
        intent?.getLongExtra(EXTRA_OPEN_SURVEY_ID, -1L)?.takeIf { it > 0 }?.let {
            pendingSurveyId.value = it
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readSurveyExtra(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) readSurveyExtra(intent)
        // Let Compose own all window insets (incl. IME) so imePadding() works
        // correctly with adjustNothing in the manifest.
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // Trigger backup on fresh app opens when schedule == "on_open".
        // savedInstanceState != null means the activity is being recreated
        // (e.g. rotation) — skip in that case.
        if (savedInstanceState == null) {
            lifecycleScope.launch {
                if (settings.backupSchedule.first() == "on_open") {
                    launch(Dispatchers.IO) { backupUseCase() }
                }
            }
        }

        // Lock enforcement runs once per process in EumeterApplication.onCreate().

        setContent {
            val isDark by settings.isDarkTheme.collectAsState(initial = true)
            EumeterTheme(darkTheme = isDark) {
                EumeterRoot(
                    pendingSurveyId  = pendingSurveyId,
                    onSurveyConsumed = { pendingSurveyId.value = null },
                )
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_SURVEY_ID = "openSurveyId"
    }
}

@Composable
private fun EumeterRoot(
    pendingSurveyId: StateFlow<Long?>,
    onSurveyConsumed: () -> Unit,
) {
    val navController = rememberNavController()

    // Widget survey deep link: jump straight into the questionnaire.
    val pendingSurvey by pendingSurveyId.collectAsStateWithLifecycle()
    LaunchedEffect(pendingSurvey) {
        pendingSurvey?.let { surveyId ->
            navController.navigate(Screen.SurveyTake.route(surveyId))
            onSurveyConsumed()
        }
    }

    val currentRoute by navController.currentBackStackEntryAsState()
    val isOnHome = currentRoute?.destination?.route.let { it == null || it == Screen.Home.route }
    var rawArcAlpha by remember { mutableFloatStateOf(0f) }
    val scrimAlpha by animateFloatAsState(
        targetValue   = rawArcAlpha,
        animationSpec = tween(180),
        label         = "scrim",
    )
    val undoVm: EntryUndoViewModel = hiltViewModel()
    val chips by undoVm.chips.collectAsStateWithLifecycle()

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Surface (not a bare Box) so LocalContentColor is set app-wide.
        // Without it, LocalContentColor defaults to black and every screen
        // that doesn't set explicit text/icon colors renders invisibly in
        // dark mode — the recurring "new screen is unreadable" bug.
        Surface(color = MaterialTheme.colorScheme.background) {
            EumeterNavHost(navController = navController)
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrimAlpha)))
        PulseOverlay(
            onNavigateToLog   = { navController.navigate(Screen.Log.route) },
            onNavigateToHome  = { navController.navigate(Screen.Home.route) },
            onArcAlphaChanged = { rawArcAlpha = it },
            isOnHome          = isOnHome,
            modifier          = Modifier.fillMaxSize(),
        )
        // ── Undo chip stack ─────────────────────────────────────────────────
        // Rendered above PulseOverlay so chips are never hidden behind it.
        // One chip per active metric burst, stacked vertically. Each chip:
        // swipe-X to dismiss, tap to undo (or redo if Undone).
        Column(
            modifier            = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 80.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            chips.forEach { chip ->
                key(chip.id) {
                    var swipeX by remember { mutableStateOf(0f) }
                    AnimatedVisibility(
                        visible = true,
                        enter   = fadeIn(),
                        exit    = fadeOut(),
                    ) {
                        Surface(
                            shape          = MaterialTheme.shapes.extraLarge,
                            color          = MaterialTheme.colorScheme.surfaceVariant,
                            tonalElevation = 4.dp,
                            modifier       = Modifier
                                .offset { IntOffset(swipeX.roundToInt(), 0) }
                                .pointerInput(chip.id) {
                                    detectHorizontalDragGestures(
                                        onDragEnd    = {
                                            if (abs(swipeX) > 80.dp.toPx()) undoVm.dismiss(chip.id)
                                            else swipeX = 0f
                                        },
                                        onDragCancel = { swipeX = 0f },
                                    ) { _, amount -> swipeX += amount }
                                }
                                .wrapContentWidth(),
                        ) {
                            // Two one-tap segments: "＋ Annotate" (attach an
                            // annotation to the entry) on the left, Undo on the
                            // far right end.
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (chip.phase is UndoChip.Phase.Pending) {
                                    Text(
                                        text     = "${chip.metricLabel.ifBlank { "Entry" }}  ·  ＋ Annotate",
                                        style    = MaterialTheme.typography.labelLarge,
                                        color    = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .clickable { undoVm.requestAnnotate(chip.id) }
                                            .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                                    )
                                    Box(
                                        Modifier
                                            .width(1.dp)
                                            .height(18.dp)
                                            .background(MaterialTheme.colorScheme.outlineVariant),
                                    )
                                    Text(
                                        text     = if (chip.isRedo) "Redone · Undo" else "Undo",
                                        style    = MaterialTheme.typography.labelLarge,
                                        color    = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .clickable { undoVm.undo(chip.id) }
                                            .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                                    )
                                } else {
                                    Text(
                                        text     = chipText(chip),
                                        style    = MaterialTheme.typography.labelLarge,
                                        color    = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .clickable { undoVm.redo(chip.id) }
                                            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // ── Annotate dialog ("＋ Annotate" on an undo chip) ──────────────────
        val annotateTarget by undoVm.annotateTarget.collectAsStateWithLifecycle()
        annotateTarget?.let { target ->
            // Cursor at the END when an annotation already exists (tap-to-edit).
            var noteText by remember(target.entryId) {
                mutableStateOf(
                    androidx.compose.ui.text.input.TextFieldValue(
                        target.existingNote,
                        androidx.compose.ui.text.TextRange(target.existingNote.length),
                    )
                )
            }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { undoVm.dismissAnnotate() },
                title            = { Text(target.metricLabel.ifBlank { "Entry" }) },
                text             = {
                    androidx.compose.material3.OutlinedTextField(
                        value         = noteText,
                        onValueChange = { noteText = it },
                        placeholder   = { Text("Add an annotation…") },
                        minLines      = 2,
                        maxLines      = 5,
                        modifier      = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton    = {
                    androidx.compose.material3.FilledTonalButton(
                        onClick = { undoVm.saveAnnotation(noteText.text) },
                    ) { Text("Save") }
                },
                dismissButton    = {
                    androidx.compose.material3.TextButton(onClick = { undoVm.dismissAnnotate() }) {
                        Text("Cancel")
                    }
                },
            )
        }
    }
}

private fun chipText(chip: UndoChip): String {
    val name = chip.metricLabel.ifBlank { "Entry" }
    return when (chip.phase) {
        is UndoChip.Phase.Pending -> "$name  ·  Undo" // segments are built inline; kept for exhaustiveness
        is UndoChip.Phase.Undone  -> "$name  ·  Undone — tap to redo"
    }
}
