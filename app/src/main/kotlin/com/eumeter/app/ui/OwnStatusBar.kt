package com.eumeter.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.eumeter.app.data.launcher.Euhome
import com.eumeter.look.EuStatusStrip
import com.eumeter.seam.PhoneBar
import com.eumeter.ui.time.ClockHide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * EUMETER'S OWN STATUS BAR WHILE THE CLOCK IS HIDDEN (Jim, 2026-11-22,
 * answer 14: "status bar we still want like battery and signal i think as
 * info, so with no notifs and no time nothing else on the status bar needs
 * to go"; docs/ROUTINES.md §11.4). Android cannot take only the clock out of
 * its status bar, so while [ClockHide.hidden] eumeter hides the whole bar
 * over its own window (no permission) and draws the family's slim one
 * (eu-look EuStatusStrip) in its place: battery and signal, no time, no
 * notification icons. A swipe down from the top edge still brings Android's
 * bar back for a moment: that is the system's, and the way to the shade.
 *
 * HOW IT STAYS CLEAR OF THE 2026-09-16 FREEZE (HomeScreen's long comment):
 * that was an insets MODIFIER put into and taken out of a chain. Nothing of
 * the kind happens here. This is one box above the whole app, always in
 * place, with a plain height: the status bar's full height minus what of it
 * shows right now. While Android's bar shows, that is 0; as it slides away
 * the box grows by exactly what the inset below shrinks, so nothing under
 * it moves and no screen's own modifier chain changes shape. No insets
 * modifier is added, removed or made conditional anywhere.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OwnStatusBar(window: android.view.Window) {
    val hidden = ClockHide.hidden
    val view = LocalView.current
    val context = LocalContext.current
    // Android's bar goes while the clock is hidden, and comes back the moment it is shown again.
    // Only a bar this hid is ever shown again: nothing is asked of the window otherwise.
    val weHid = remember { mutableStateOf(false) }
    DisposableEffect(hidden, view) {
        val bars = WindowCompat.getInsetsController(window, view)
        if (hidden) {
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.statusBars())
            weHid.value = true
        } else if (weHid.value) {
            bars.show(WindowInsetsCompat.Type.statusBars())
            weHid.value = false
        }
        onDispose { }
    }
    val density = LocalDensity.current
    val full = WindowInsets.statusBarsIgnoringVisibility.getTop(density)
    val shown = WindowInsets.statusBars.getTop(density)
    val gap = (full - shown).coerceAtLeast(0)
    var bar by remember { mutableStateOf(PhoneBar.State()) }
    val drawn = hidden && gap > 0
    LaunchedEffect(drawn) {
        while (drawn) {
            bar = withContext(Dispatchers.IO) {
                // battery, airplane mode and the mobile signal need no permission; Wi-Fi is euhome's to read
                val own = runCatching { PhoneBar.read(context) }.getOrDefault(PhoneBar.State())
                own.copy(wifi = own.wifi ?: runCatching { Euhome.barWifi(context) }.getOrNull())
            }
            delay(10_000L)
        }
    }
    // a camera cut-out in the end corner: the marks stand clear of it
    val endInset = remember(view.width, gap) {
        val cut = runCatching { view.rootWindowInsets?.displayCutout?.boundingRects.orEmpty() }.getOrDefault(emptyList())
        val w = view.width
        val reach = with(density) { 132.dp.roundToPx() }
        cut.filter { it.top <= gap && it.right > w - reach && it.left > w / 2 }.minOfOrNull { it.left }?.let { w - it } ?: 0
    }
    Box(Modifier.fillMaxWidth().height(with(density) { gap.toDp() }).background(MaterialTheme.colorScheme.background)) {
        if (drawn) EuStatusStrip(
            battery = bar.battery, charging = bar.charging, airplane = bar.airplane, mobile = bar.mobile, wifi = bar.wifi,
            modifier = Modifier.fillMaxSize(), endInset = with(density) { endInset.toDp() },
        )
    }
}
