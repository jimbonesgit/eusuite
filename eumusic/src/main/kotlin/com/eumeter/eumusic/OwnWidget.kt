package com.eumeter.eumusic

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * A PLAYER'S OWN WIDGET, INSIDE EUMUSIC (Jim, 2026-12-20: "can show app there or at least widget to control better").
 * Android lets any app hold another's widget once the person says yes in its own question: no permission, nothing read
 * from it, and it is drawn and worked by the app it belongs to (Spotify's shows what was played last, and plays it).
 */
object OwnWidgets {
    private const val HOST = 0x6575
    private var host: AppWidgetHost? = null
    fun host(ctx: Context): AppWidgetHost = host ?: AppWidgetHost(ctx.applicationContext, HOST).also { host = it }
    fun manager(ctx: Context): AppWidgetManager = AppWidgetManager.getInstance(ctx)

    /** The widgets [app] has to offer. */
    fun of(ctx: Context, app: String): List<AppWidgetProviderInfo> =
        runCatching { manager(ctx).getInstalledProvidersForPackage(app, null) }.getOrDefault(emptyList())

    /** The one held for [app] here, if it is still there (an app taken off the phone takes its widgets along). */
    fun held(ctx: Context, app: String): Int? = Prefs(ctx).widget(app).takeIf { it > 0 && manager(ctx).getAppWidgetInfo(it) != null }

    fun keep(ctx: Context, app: String, id: Int) { drop(ctx, app); Prefs(ctx).setWidget(app, id) }
    fun drop(ctx: Context, app: String) {
        val old = Prefs(ctx).widget(app)
        if (old > 0) runCatching { host(ctx).deleteAppWidgetId(old) }
        Prefs(ctx).setWidget(app, 0)
    }
}

/** While eumusic is in front, the widgets it holds are kept up to date. */
@Composable
fun OwnWidgetsLive() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(Unit) {
        val h = OwnWidgets.host(ctx)
        runCatching { h.startListening() }
        onDispose { runCatching { h.stopListening() } }
    }
}

/** Returns the way to add one of an app's widgets: Android's question (the first time), the app's own set-up if it has one, then [onDone]. */
@Composable
fun rememberWidgetAdder(onDone: (app: String, ok: Boolean) -> Unit): (String, AppWidgetProviderInfo) -> Unit {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var waiting by rememberSaveable { mutableIntStateOf(0) }
    var forApp by rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    fun end(ok: Boolean) {
        if (ok) OwnWidgets.keep(ctx, forApp, waiting) else if (waiting > 0) runCatching { OwnWidgets.host(ctx).deleteAppWidgetId(waiting) }
        waiting = 0; onDone(forApp, ok)
    }
    fun setUp() {
        val info = OwnWidgets.manager(ctx).getAppWidgetInfo(waiting)
        val act = ctx as? Activity
        // a set-up screen it can do without is left out; one it needs is its own app's to show (the answer is not waited for: closed, the widget stands as it is)
        if (info?.configure != null && act != null && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL == 0)
            runCatching { OwnWidgets.host(ctx).startAppWidgetConfigureActivityForResult(act, waiting, 0, 41, null as Bundle?) }
        end(true)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> if (r.resultCode == Activity.RESULT_OK) setUp() else end(false) }
    return { app, info ->
        forApp = app; waiting = OwnWidgets.host(ctx).allocateAppWidgetId()
        if (runCatching { OwnWidgets.manager(ctx).bindAppWidgetIdIfAllowed(waiting, info.provider) }.getOrDefault(false)) setUp()
        else runCatching {
            ask.launch(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, waiting).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider))
        }.onFailure { end(false) }
    }
}

/** The widget itself, told the room it has so it draws the face made for that size. */
@Composable
fun OwnWidgetView(id: Int, modifier: Modifier = Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    BoxWithConstraints(modifier) {
        val w = maxWidth.value.toInt(); val h = maxHeight.value.toInt()
        key(id) {
            val view = remember {
                OwnWidgets.manager(ctx).getAppWidgetInfo(id)?.let { info -> runCatching { OwnWidgets.host(ctx).createView(ctx.applicationContext, id, info) }.getOrNull() }
            }
            if (view != null) {
                LaunchedEffect(w, h) { runCatching { @Suppress("DEPRECATION") view.updateAppWidgetSize(null, w, h, w, h) } }
                AndroidView(factory = { (view.parent as? android.view.ViewGroup)?.removeView(view); view }, modifier = Modifier.fillMaxSize())
            }
        }
    }
}
