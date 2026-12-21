package com.eumeter.ui.time

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow
import kotlinx.coroutines.delay

/**
 * "…AND IN OTHER APPS (EUHOME)": the second, plain choice under "Hide the
 * clock" (Jim, 2026-11-22, answers 14 and 15; docs/ROUTINES.md §11.4), one
 * row for the routine's step and the room's rule.
 *
 * Shown only where a helper can do it ([ClockHide.outsideHost]: euhome on
 * this phone), or where it is already on (a rule that came from another
 * device, so it can be read and switched off). Switching it on while the
 * helper's access is still off takes the person straight to the helper's own
 * page, which explains it and leads to Android's switch: that is the one ask.
 * Refused, "Hide the clock" keeps working on eumeter's own screens.
 */
@Composable
fun ClockHideOutsideRow(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val host = ClockHide.outsideHost
    val here = remember(host) { host?.available() == true }
    if (!here && !checked) return
    var ready by remember(host) { mutableStateOf(host?.ready() == true) }
    // the access is switched on in Android's settings, away from this screen: look again until it is
    LaunchedEffect(checked, ready, here) {
        while (here && checked && !ready) { delay(1_000L); ready = host?.ready() == true }
    }
    Column(modifier.fillMaxWidth()) {
        EuSwitchRow(
            label = "…and in other apps (euhome)",
            checked = checked,
            onChange = { on ->
                onChange(on)
                if (on && here) { ready = host?.ready() == true; if (!ready) host?.setUp() }
            },
            about = when {
                !checked -> "euhome can cover the status bar's clock and notification icons while other apps are open, and the lock screen's clock."
                !here -> "On a phone with euhome. Nothing is covered on this device."
                !ready -> "euhome's “Hide the clock” access is off, so nothing is covered in other apps yet. Everything else works without it."
                else -> "euhome covers the clock in the status bar, and the notification icons beside it, while other apps are open, and the clock on the lock screen and in the pulled-down shade where this phone lets it find it. Battery and signal stay. Not covered: times shown inside other apps' own screens (eubrowser, eumail and euoffice too: a mail's time, a page's clock), the always-on display, and a notification's time where the phone gives it no name of its own. The times on notifications in the shade and on the lock screen are covered too. euhome's notification has “Show the clock”."
            },
        )
        if (checked && here && !ready) TextButton(onClick = { host?.setUp() }, contentPadding = PaddingValues(0.dp)) { EuLabel("Turn on in euhome…") }
    }
}
