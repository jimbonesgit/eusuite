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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip

/**
 * Choosing another app's widget for eumeter (Jim, 2026-10-30). eumeter
 * starts this for a result; here the widget is bound — Android asks the
 * person once, in its own words, the first time — and the widget's own
 * setup screen runs if it has one. The result names the widget for
 * eumeter's panel: its id here, its provider, its label.
 *
 * Only our own signed apps can start it (HOME_SEAM).
 *
 * Two more ways in, both without the list (2026-11-17):
 *  - [EXTRA_DIRECT] names one provider: an app asked Android to pin its
 *    widget ("Add to the home screen") and eumeter, the home app, passes
 *    the ask on — bound here exactly as a pick from the list would be.
 *  - [EXTRA_CONFIGURE] names a widget already hosted: its own set-up
 *    screen is opened again (colours, what it shows).
 */
class WidgetPickActivity : ComponentActivity() {
    private var pendingId = 0
    private var pendingInfo: AppWidgetProviderInfo? = null
    /** Re-opening a hosted widget's set-up: leaving it must never release the widget. */
    private var reconfiguring = false

    private val bind = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) configureOrFinish() else cancel()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let { pendingId = it.getInt("id"); reconfiguring = it.getBoolean("reconfiguring") }
        val mgr = AppWidgetManager.getInstance(this)
        val configureId = intent.getIntExtra(EXTRA_CONFIGURE, 0)
        if (configureId != 0) {
            if (savedInstanceState == null) {
                reconfiguring = true; pendingId = configureId
                val info = mgr.getAppWidgetInfo(configureId)
                if (info?.configure == null) {
                    android.widget.Toast.makeText(this, "This widget has no settings of its own", android.widget.Toast.LENGTH_SHORT).show()
                    cancel()
                }
                else runCatching { Hosted.host(this).startAppWidgetConfigureActivityForResult(this, configureId, 0, REQ_CONFIGURE, null) }
                    // said, not a sheet that flashes and goes (F1)
                    .onFailure { say("This widget's settings didn't open"); cancel() }
            }
            return
        }
        val direct = intent.getStringExtra(EXTRA_DIRECT)?.let { android.content.ComponentName.unflattenFromString(it) }
        if (direct != null) {
            if (savedInstanceState == null) {
                val info = mgr.installedProviders.firstOrNull { it.provider == direct }
                // the app asked for a widget this phone no longer lists (updated or removed meanwhile): said, not a silent nothing
                if (info == null) { say("That widget isn't on this phone any more"); cancel() } else pick(info)
            }
            return
        }
        // BY APP, each app's widgets side by side (Jim, 2026-10-31: "just a
        // big thick list and not clear what it would look like"). Apps in the
        // phone's own A–Z, as any app list.
        val byApp = mgr.installedProviders
            .filter { it.provider.packageName != packageName }
            .groupBy { it.provider.packageName }
            // The family's own widgets lead: they are drawn for this home.
            .entries.sortedWith(compareBy({ !it.key.startsWith("com.eumeter.") }, { appLabel(it.value.first()).lowercase() }))
            .map { it.value.first() to it.value }
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFF6B73C), background = Color(0xFF0D0A08), surface = Color(0xFF17120E),
                ),
            ) {
                // A SHEET OVER YOUR EUMETER HOME (the window is see-through):
                // the home stays in view behind it, dimmed; a tap above closes.
                // kept when the phone is turned
                var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
                Box(
                    Modifier.fillMaxSize().clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                    ) { cancel() },
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.86f)
                            .clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null,
                            ) {},
                    ) {
                        Column(Modifier.fillMaxSize().navigationBarsPadding().padding(top = 18.dp)) {
                            Text(
                                "Add a widget", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 20.dp),
                            )
                            Text(
                                "It shows live on your eumeter home. Android asks once to let euhome host widgets.",
                                style = MaterialTheme.typography.bodySmall, color = Color(0xFFB8AC9C),
                                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 10.dp),
                            )
                            OutlinedTextField(
                                value = query, onValueChange = { query = it }, singleLine = true,
                                placeholder = { Text("Search") },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            )
                            val q = query.trim()
                            val shown = if (q.isEmpty()) byApp else byApp.mapNotNull { (first, list) ->
                                if (appLabel(first).contains(q, true)) first to list
                                else list.filter { it.loadLabel(packageManager).contains(q, true) }.takeIf { it.isNotEmpty() }?.let { first to it }
                            }
                            if (shown.isEmpty()) Text(
                                if (byApp.isEmpty()) "No widgets on this phone." else "Nothing matches.",
                                color = Color(0xFFE4DACD), modifier = Modifier.padding(20.dp),
                            )
                            LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                                items(shown, key = { it.first.provider.packageName }) { (first, list) ->
                                    AppGroup(first, list)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** One app: its name, then its widgets as preview cards in a row. */
    @Composable
    private fun AppGroup(first: AppWidgetProviderInfo, list: List<AppWidgetProviderInfo>) {
        val icon = remember(first) { runCatching { first.loadIcon(this, resources.displayMetrics.densityDpi) }.getOrNull()?.toBitmapOrNull(64) }
        Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp)) {
                if (icon != null) Image(icon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(appLabel(first), style = MaterialTheme.typography.titleSmall, color = Color(0xFFE4DACD))
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(horizontal = 20.dp),
                modifier = Modifier.padding(top = 8.dp),
            ) {
                items(list, key = { it.provider.flattenToString() }) { info -> PreviewCard(info) { pick(info) } }
            }
        }
    }

    /**
     * What the widget will look like: the app's own preview picture, framed
     * at the widget's shape, with its name and its size in home cells.
     */
    @Composable
    private fun PreviewCard(info: AppWidgetProviderInfo, onClick: () -> Unit) {
        val preview = remember(info) {
            runCatching { info.loadPreviewImage(this, resources.displayMetrics.densityDpi) }.getOrNull()?.toBitmapOrNull(720)
        }
        val fallback = remember(info) { runCatching { info.loadIcon(this, resources.displayMetrics.densityDpi) }.getOrNull()?.toBitmapOrNull(96) }
        val (cw, ch) = cellsOf(info)
        // Framed in the widget's own proportions, at most 220×150.
        val ratio = cw.toFloat() / ch
        val boxW = if (ratio >= 1.47f) 220.dp else (150 * ratio).dp
        val boxH = if (ratio >= 1.47f) (220 / ratio).dp else 150.dp
        Column(
            Modifier.width(maxOf(boxW, 96.dp)).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(4.dp),
        ) {
            Box(
                Modifier.size(boxW, boxH).clip(RoundedCornerShape(12.dp)).background(Color(0xFF2A221C)),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    preview != null -> Image(
                        preview.asImageBitmap(), contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(6.dp),
                    )
                    // No picture, but a preview LAYOUT (Android 12+, the family's widgets): the real face, inert.
                    android.os.Build.VERSION.SDK_INT >= 31 && info.previewLayout != 0 -> androidx.compose.ui.viewinterop.AndroidView(
                        factory = { c ->
                            android.widget.FrameLayout(c).also { frame ->
                                runCatching {
                                    frame.addView(android.widget.RemoteViews(info.provider.packageName, info.previewLayout).apply(c.applicationContext, frame))
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize().padding(6.dp),
                    )
                    fallback != null -> Image(fallback.asImageBitmap(), contentDescription = null, modifier = Modifier.size(44.dp))
                }
            }
            Text(
                info.loadLabel(packageManager), style = MaterialTheme.typography.labelLarge, color = Color(0xFFE4DACD),
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text("$cw × $ch", style = MaterialTheme.typography.labelSmall, color = Color(0xFFB8AC9C))
        }
    }

    /** The widget's size in home cells: its own target where it states one,
     *  else worked out from its minimum size the way launchers do. */
    private fun cellsOf(info: AppWidgetProviderInfo): Pair<Int, Int> {
        if (android.os.Build.VERSION.SDK_INT >= 31 && info.targetCellWidth > 0 && info.targetCellHeight > 0)
            return info.targetCellWidth to info.targetCellHeight
        val d = resources.displayMetrics.density
        fun cells(px: Int) = (((px / d) + 30f) / 70f).toInt().coerceIn(1, 4)
        return cells(info.minWidth) to cells(info.minHeight)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("id", pendingId)
        outState.putBoolean("reconfiguring", reconfiguring)
    }

    private fun appLabel(info: AppWidgetProviderInfo): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(info.provider.packageName, 0)).toString()
    }.getOrDefault(info.provider.packageName)

    private fun pick(info: AppWidgetProviderInfo) {
        // a tap on a widget must end in the widget or in words: Android refusing to
        // hand out a place, or having no way to ask, used to crash or close in silence
        val ok = runCatching {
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
        }.isSuccess
        if (!ok) { say("Android didn't let euhome add this widget"); cancel() }
    }

    private fun say(words: String) = android.widget.Toast.makeText(this, words, android.widget.Toast.LENGTH_LONG).show()

    private fun configureOrFinish() {
        val info = pendingInfo ?: AppWidgetManager.getInstance(this).getAppWidgetInfo(pendingId)
        // A widget that says its set-up can wait (Android 12's "configuration
        // optional") lands at once, as on any launcher; it is set up later from its panel.
        val optional = android.os.Build.VERSION.SDK_INT >= 31 && info != null && (info.widgetFeatures and 4) != 0
        if (info?.configure != null && !optional) {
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
                .putExtra(EXTRA_LABEL, info?.loadLabel(packageManager) ?: "Widget")
                .putExtra(EXTRA_CELLS_W, info?.let { cellsOf(it).first } ?: 0)
                .putExtra(EXTRA_CELLS_H, info?.let { cellsOf(it).second } ?: 0)
                .putExtra(EXTRA_CAN_CONFIGURE, info?.configure != null),
        )
        finish()
    }

    private fun cancel() {
        if (pendingId != 0 && !reconfiguring) runCatching { Hosted.host(this).deleteAppWidgetId(pendingId) }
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
        /** Result: the widget's size in LAUNCHER cells (a 4-column home), 0 when unknown. */
        const val EXTRA_CELLS_W = "com.eumeter.euhome.widget.CELLS_W"
        const val EXTRA_CELLS_H = "com.eumeter.euhome.widget.CELLS_H"
        /** Result: the widget has a set-up screen of its own. */
        const val EXTRA_CAN_CONFIGURE = "com.eumeter.euhome.widget.CAN_CONFIGURE"
        /** In: bind this one provider ("pkg/.Cls"), no list. */
        const val EXTRA_DIRECT = "com.eumeter.euhome.widget.DIRECT"
        /** In: open this hosted widget's own set-up screen again. */
        const val EXTRA_CONFIGURE = "com.eumeter.euhome.widget.CONFIGURE"
    }
}

private fun Drawable.toBitmapOrNull(max: Int = 256): android.graphics.Bitmap? = runCatching {
    // Scaled to fit [max] on its long side, never stretched.
    val iw = intrinsicWidth.coerceAtLeast(1); val ih = intrinsicHeight.coerceAtLeast(1)
    val k = minOf(1f, max.toFloat() / maxOf(iw, ih))
    val w = (iw * k).toInt().coerceAtLeast(1); val h = (ih * k).toInt().coerceAtLeast(1)
    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    setBounds(0, 0, w, h); draw(c); bmp
}.getOrNull()
