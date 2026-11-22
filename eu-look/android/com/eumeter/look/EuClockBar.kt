package com.eumeter.look

import android.os.Build
import android.view.Window
import android.view.WindowInsets as PlatformInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.eumeter.seam.ClockFollow
import com.eumeter.seam.PhoneBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * A FAMILY APP'S OWN STATUS BAR WHILE THE CLOCK IS HIDDEN, on the phone: the
 * ONE host every app's screen is wrapped in (Jim, 2026-11-22: "status bar
 * we still want like battery and signal … with no notifs and no time nothing
 * else on the status bar needs to go", and "hidden across all apps, all
 * all"; docs/ROUTINES.md §11.4). This folder (eu-look/android) is compiled as
 * source by each phone app, the way eu-look/kotlin is, so there is one host
 * and no copy.
 *
 * Android cannot take only the clock out of its status bar. So while the
 * clock is hidden ([EuClock.hidden]) the app hides the whole bar over its
 * own window (no permission) and draws the family's slim one
 * ([EuStatusStrip]) in its place: signal, Wi-Fi, battery; no time, no
 * notification icons. At its start it says "Clock hidden": a tap offers
 * "Show the clock", the way back in every app (never a trap). A swipe down
 * from the top edge still brings Android's bar back for a moment: that
 * gesture is the system's, and the way to the shade.
 *
 * HOW IT STAYS CLEAR OF THE 2026-09-16 FREEZE (eumeter's HomeScreen has the
 * account): that was an insets MODIFIER put into and taken out of a chain.
 * Nothing of the kind happens here. The bar is one box above the whole
 * screen, always in place, with a plain height: the status bar's full height
 * minus what of it shows right now. While Android's bar shows that is 0; as
 * it slides away the box grows by exactly what the inset below shrinks, so
 * nothing under it moves and no screen's own modifier chain changes shape.
 *
 * A CAMERA CUT-OUT: with Android's bar gone the cut-out still pushes a
 * screen that pads for it ("safe drawing") down by its height, under our
 * bar, which already stands there. So while our bar is drawn the cut-out's
 * top inset is taken out of what the screen below is told (at the window's
 * content view, Android 11+; again values only, no modifier).
 *
 * [wifi]: where the app itself may not read the network (eumeter holds no
 * such permission), who reads Wi-Fi's level for it (euhome); off the main
 * thread. [onShow]: what "Show the clock" does (eumeter: its own state; any
 * other app: asks eumeter, [ClockFollow.showAgain]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EuClockBar(
    window: Window,
    modifier: Modifier = Modifier,
    wifi: (() -> Int?)? = null,
    onShow: (() -> Unit)? = null,
    /** The app itself has taken the whole screen (a full-screen video): no bar of ours, and the system's bars are the app's to place. */
    immersive: Boolean = false,
    content: @Composable () -> Unit,
) {
    val hidden = EuClock.hidden
    val view = LocalView.current
    val context = LocalContext.current
    // Android's bar goes while the clock is hidden, and comes back the moment it is shown again.
    // Only a bar this hid is ever shown again: nothing is asked of the window otherwise.
    val weHid = remember { mutableStateOf(false) }
    DisposableEffect(hidden, view, immersive) {
        if (!immersive) {
            if (hidden) { statusBar(window, show = false); weHid.value = true }
            else if (weHid.value) { statusBar(window, show = true); weHid.value = false }
        }
        onDispose { }
    }
    val density = LocalDensity.current
    val full = WindowInsets.statusBarsIgnoringVisibility.getTop(density)
    val shown = WindowInsets.statusBars.getTop(density)
    val gap = (full - shown).coerceAtLeast(0)
    var bar by remember { mutableStateOf(PhoneBar.State()) }
    val drawn = hidden && gap > 0 && !immersive
    DisposableEffect(drawn, view) {
        if (Build.VERSION.SDK_INT >= 30) runCatching {
            val under = window.decorView.findViewById<android.view.View>(android.R.id.content)
            if (drawn) under.setOnApplyWindowInsetsListener { v, insets ->
                val cut = insets.getInsets(PlatformInsets.Type.displayCutout())
                v.onApplyWindowInsets(
                    PlatformInsets.Builder(insets)
                        .setInsets(PlatformInsets.Type.displayCutout(), android.graphics.Insets.of(cut.left, 0, cut.right, cut.bottom))
                        .build(),
                )
            } else under.setOnApplyWindowInsetsListener(null)
            under.requestApplyInsets()
        }
        onDispose { }
    }
    LaunchedEffect(drawn) {
        while (drawn) {
            bar = withContext(Dispatchers.IO) {
                val own = runCatching { PhoneBar.read(context) }.getOrDefault(PhoneBar.State())
                own.copy(wifi = own.wifi ?: runCatching { wifi?.invoke() }.getOrNull())
            }
            delay(10_000L)
        }
    }
    // a camera cut-out in the end corner: the marks stand clear of it
    val endInset = remember(view.width, gap) {
        val cut = runCatching { if (Build.VERSION.SDK_INT >= 28) view.rootWindowInsets?.displayCutout?.boundingRects.orEmpty() else emptyList() }.getOrDefault(emptyList())
        val w = view.width
        val reach = with(density) { 132.dp.roundToPx() }
        cut.filter { it.top <= gap && it.right > w - reach && it.left > w / 2 }.minOfOrNull { it.left }?.let { w - it } ?: 0
    }
    Column(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(with(density) { (if (immersive) 0 else gap).toDp() }).background(MaterialTheme.colorScheme.background)) {
            if (drawn) {
                var menu by remember { mutableStateOf(false) }
                EuStatusStrip(
                    battery = bar.battery, charging = bar.charging, airplane = bar.airplane, mobile = bar.mobile, wifi = bar.wifi,
                    modifier = Modifier.fillMaxSize(), endInset = with(density) { endInset.toDp() },
                    start = {
                        Box {
                            Text(
                                "Clock hidden",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                                modifier = Modifier.clickable(onClickLabel = "Show the clock") { menu = true },
                            )
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { EuLabel("Show the clock") },
                                    onClick = { menu = false; if (onShow != null) onShow() else ClockFollow.showAgain(context) },
                                )
                            }
                        }
                    },
                )
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}

/** Android's status bar over this window, hidden or shown; hidden, a swipe from the top edge shows it for a moment. */
private fun statusBar(window: Window, show: Boolean) {
    runCatching {
        if (Build.VERSION.SDK_INT >= 30) {
            val c = window.insetsController ?: return
            if (show) c.show(PlatformInsets.Type.statusBars())
            else {
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                c.hide(PlatformInsets.Type.statusBars())
            }
        } else {
            @Suppress("DEPRECATION")
            if (show) window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN) else window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }
    }
}
