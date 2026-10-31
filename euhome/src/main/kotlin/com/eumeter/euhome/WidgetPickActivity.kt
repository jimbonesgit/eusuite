package com.eumeter.euhome

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp

/**
 * Choosing another app's widget for eumeter (Jim, 2026-10-30). eumeter
 * starts this for a result; here the widget is bound — Android asks the
 * person once, in its own words, the first time — and the widget's own
 * setup screen runs if it has one. The result names the widget for
 * eumeter's panel: its id here, its provider, its label.
 *
 * Only our own signed apps can start it (HOME_SEAM).
 */
class WidgetPickActivity : ComponentActivity() {
    private var pendingId = 0
    private var pendingInfo: AppWidgetProviderInfo? = null

    private val bind = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) configureOrFinish() else cancel()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let { pendingId = it.getInt("id") }
        val mgr = AppWidgetManager.getInstance(this)
        val providers = mgr.installedProviders
            .filter { it.provider.packageName != packageName }
            .sortedWith(compareBy({ appLabel(it).lowercase() }, { it.loadLabel(packageManager).lowercase() }))
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFF6B73C), background = Color(0xFF0D0A08), surface = Color(0xFF0D0A08),
                ),
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp, vertical = 24.dp)) {
                        Text("Add a widget", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                        Text(
                            "It shows live on your eumeter home. Android asks once to let euhome host widgets.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFB8AC9C),
                            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                        )
                        if (providers.isEmpty()) Text("No widgets on this phone.", color = Color(0xFFE4DACD))
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            items(providers, key = { it.provider.flattenToString() }) { info -> ProviderRow(info) { pick(info) } }
                        }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("id", pendingId)
    }

    private fun appLabel(info: AppWidgetProviderInfo): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(info.provider.packageName, 0)).toString()
    }.getOrDefault(info.provider.packageName)

    @Composable
    private fun ProviderRow(info: AppWidgetProviderInfo, onClick: () -> Unit) {
        val icon = remember(info) { runCatching { info.loadIcon(this, resources.displayMetrics.densityDpi) }.getOrNull()?.toBitmapOrNull() }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        ) {
            if (icon != null) Image(icon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(36.dp))
            else Spacer(Modifier.size(36.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text(info.loadLabel(packageManager), style = MaterialTheme.typography.bodyLarge, color = Color(0xFFE4DACD))
                Text(
                    appLabel(info),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFB8AC9C),
                )
            }
        }
    }

    private fun pick(info: AppWidgetProviderInfo) {
        val host = Hosted.host(this)
        pendingId = host.allocateAppWidgetId()
        pendingInfo = info
        val mgr = AppWidgetManager.getInstance(this)
        if (mgr.bindAppWidgetIdIfAllowed(pendingId, info.provider)) configureOrFinish()
        else bind.launch(
            Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider),
        )
    }

    private fun configureOrFinish() {
        val info = pendingInfo ?: AppWidgetManager.getInstance(this).getAppWidgetInfo(pendingId)
        if (info?.configure != null) {
            runCatching { Hosted.host(this).startAppWidgetConfigureActivityForResult(this, pendingId, 0, REQ_CONFIGURE, null) }
                .onFailure { finishOk() }
        } else finishOk()
    }

    @Deprecated("The widget host's configure call reports here")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CONFIGURE) { if (resultCode == Activity.RESULT_OK) finishOk() else cancel() }
    }

    private fun finishOk() {
        val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(pendingId)
        setResult(
            Activity.RESULT_OK,
            Intent()
                .putExtra(EXTRA_ID, pendingId)
                .putExtra(EXTRA_PROVIDER, info?.provider?.flattenToString() ?: "")
                .putExtra(EXTRA_PACKAGE, info?.provider?.packageName ?: "")
                .putExtra(EXTRA_LABEL, info?.loadLabel(packageManager) ?: "Widget"),
        )
        finish()
    }

    private fun cancel() {
        if (pendingId != 0) runCatching { Hosted.host(this).deleteAppWidgetId(pendingId) }
        pendingId = 0
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    companion object {
        private const val REQ_CONFIGURE = 41
        const val EXTRA_ID = "com.eumeter.euhome.widget.ID"
        const val EXTRA_PROVIDER = "com.eumeter.euhome.widget.PROVIDER"
        const val EXTRA_PACKAGE = "com.eumeter.euhome.widget.PACKAGE"
        const val EXTRA_LABEL = "com.eumeter.euhome.widget.LABEL"
    }
}

private fun Drawable.toBitmapOrNull(): android.graphics.Bitmap? = runCatching {
    val w = intrinsicWidth.coerceIn(1, 256); val h = intrinsicHeight.coerceIn(1, 256)
    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    setBounds(0, 0, w, h); draw(c); bmp
}.getOrNull()
