package com.eumeter.look

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration

/**
 * THE PHONE'S BARS ARE THE APP'S OWN FROM THE FIRST FRAME (docs/FIRST_FRAME_2026-12.md).
 *
 * Every family app draws edge to edge, with the clock and the navigation bar over its own ground, so their
 * icons must be light on a dark app and dark on a light one. They were set twice: `enableEdgeToEdge()` with
 * its defaults in onCreate (which follow the PHONE: on a phone in light mode, dark icons over the dark app and
 * a white veil behind three-button navigation) and then, from a LaunchedEffect, the app's own choice. A
 * LaunchedEffect starts after the first frame has been drawn, so the wrong bars showed first and then corrected.
 *
 * [euBarsAtStart] in onCreate sets them as the family's default (dark) before anything is drawn;
 * [EuBars] in the content sets the app's own choice while the first frame is composed (a DisposableEffect runs
 * as the composition is applied, before the frame is drawn), and again whenever it changes.
 */
fun euBarsAtStart(activity: ComponentActivity, dark: Boolean = true) {
    if (EuOthers.list == null) EuOthersPhone.bind(activity)     // the gear's "Other eu apps"
    val style = euBarStyle(dark)
    activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
}

@Composable
fun EuBars(activity: ComponentActivity, dark: Boolean) {
    DisposableEffect(activity, dark) {
        euBarsAtStart(activity, dark)
        onDispose { }
    }
}

/**
 * WINDOWS OF THEIR OWN FOLLOW THE APP TOO (the light-look bars, docs/FIRST_FRAME_2026-12.md G4).
 *
 * Material's ModalBottomSheet opens its own full-screen window and sets that window's bar icons from
 * `isSystemInDarkTheme()`, which is the PHONE's mode, read from [LocalConfiguration]. In an app whose own look
 * differs from the phone's (eumeter light on a dark phone, or dark on a light one) the clock and navigation icons
 * went the wrong colour while a sheet was open. Inside [content] the configuration's night bit is the app's own,
 * so such windows choose the same icons [EuBars] gives the activity. Nothing else in the configuration changes.
 */
@Composable
fun EuBarsFollow(dark: Boolean, content: @Composable () -> Unit) {
    val base = LocalConfiguration.current
    val night = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    val config = remember(base, night) {
        if (base.uiMode and Configuration.UI_MODE_NIGHT_MASK == night) base
        else Configuration(base).apply { uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night }
    }
    CompositionLocalProvider(LocalConfiguration provides config, content = content)
}

private fun euBarStyle(dark: Boolean): SystemBarStyle =
    SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
