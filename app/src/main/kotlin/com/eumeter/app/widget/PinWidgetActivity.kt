package com.eumeter.app.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.eumeter.app.data.launcher.Euhome
import com.eumeter.app.ui.theme.EumeterTheme
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec

/**
 * "ADD TO THE HOME SCREEN", ANSWERED (2026-11-17). An app that offers its
 * widget from inside itself (euweather's More › Widget, and any other app
 * on the phone) asks Android to pin it; Android passes the ask to the home
 * app's activity for CONFIRM_PIN_APPWIDGET — and reports pinning as
 * unsupported when the home app has none, which is why that entry was
 * hidden while eumeter was the home screen.
 *
 * This is that activity. It asks the person once (the ask comes from another
 * app, so it is never taken as given), then hands the provider to euhome —
 * the widget host, which binds it exactly as a pick from "New widget" —
 * tells Android it is done, and leaves the widget for the home to place on
 * the page being looked at (PinInbox).
 *
 * It adds no permission to eumeter: Android hands the request to the home
 * app as such, and the binding (with Android's consent for it) stays in euhome.
 */
class PinWidgetActivity : ComponentActivity() {
    private var request: LauncherApps.PinItemRequest? = null

    private val bind = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        val id = data?.getIntExtra(Euhome.EXTRA_WIDGET_ID, 0) ?: 0
        if (r.resultCode == Activity.RESULT_OK && id != 0) {
            // Android tells the asking app its widget is placed (its own callback, if it gave one).
            runCatching { request?.accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, id) }) }
            val label = data!!.getStringExtra(Euhome.EXTRA_WIDGET_LABEL) ?: "Widget"
            PinInbox.offer(
                PinInbox.Pending(
                    label,
                    WidgetSpec(
                        WidgetKind.HOSTED,
                        packageName = data.getStringExtra(Euhome.EXTRA_WIDGET_PACKAGE) ?: "",
                        hostedId = id,
                        hostedProvider = data.getStringExtra(Euhome.EXTRA_WIDGET_PROVIDER) ?: "",
                    ),
                    hostedSpan(data.getIntExtra(Euhome.EXTRA_WIDGET_CELLS_W, 0), data.getIntExtra(Euhome.EXTRA_WIDGET_CELLS_H, 0)),
                ),
            )
            Toast.makeText(this, "$label is on your home", Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val apps = getSystemService(LauncherApps::class.java)
        val req = runCatching { apps?.getPinItemRequest(intent) }.getOrNull()
        val info = req?.takeIf { it.isValid && it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET }
            ?.let { runCatching { it.getAppWidgetProviderInfo(this) }.getOrNull() }
        if (req == null || info == null) { finish(); return }
        request = req
        val problem = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> "App widgets need Android 11 or newer"
            !Euhome.installed(this) -> "This needs euhome — the small separate app that holds the home-screen accesses"
            else -> null
        }
        if (problem != null) { Toast.makeText(this, problem, Toast.LENGTH_LONG).show(); finish(); return }
        // Asked once; the binding in euhome is already under way after a rotation.
        if (savedInstanceState != null) return
        val widget = runCatching { info.loadLabel(packageManager) }.getOrNull() ?: "Widget"
        val app = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(info.provider.packageName, 0)).toString()
        }.getOrDefault(info.provider.packageName)
        setContent {
            EumeterTheme {
                AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text("Add to your home?") },
                    text = { Text(if (widget.equals(app, ignoreCase = true)) "The $app widget, on the page you were on." else "$widget, from $app, on the page you were on.") },
                    confirmButton = {
                        TextButton(onClick = {
                            setContent { }
                            runCatching { bind.launch(Euhome.widgetPinIntent(info.provider.flattenToString())) }
                                .onFailure {
                                    Toast.makeText(this, "euhome needs updating for widgets", Toast.LENGTH_SHORT).show()
                                    finish()
                                }
                        }) { Text("Add", maxLines = 1, softWrap = false) }
                    },
                    dismissButton = { TextButton(onClick = { finish() }) { Text("Cancel", maxLines = 1, softWrap = false) } },
                )
            }
        }
    }
}
