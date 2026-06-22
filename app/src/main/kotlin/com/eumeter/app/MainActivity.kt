package com.eumeter.app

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                EumeterRoot()
            }
        }
    }
}

@Composable
private fun EumeterRoot() {
    val navController = rememberNavController()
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
        EumeterNavHost(navController = navController)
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
                                .clickable {
                                    when (chip.phase) {
                                        is UndoChip.Phase.Pending -> undoVm.undo(chip.id)
                                        is UndoChip.Phase.Undone  -> undoVm.redo(chip.id)
                                    }
                                }
                                .wrapContentWidth(),
                        ) {
                            Text(
                                text     = chipText(chip),
                                style    = MaterialTheme.typography.labelLarge,
                                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun chipText(chip: UndoChip): String {
    val name = chip.metricLabel.ifBlank { "Entry" }
    return when (chip.phase) {
        is UndoChip.Phase.Pending ->
            if (chip.isRedo) "$name  ·  Redone — tap to undo" else "$name  ·  Undo"
        is UndoChip.Phase.Undone  -> "$name  ·  Undone — tap to redo"
    }
}
