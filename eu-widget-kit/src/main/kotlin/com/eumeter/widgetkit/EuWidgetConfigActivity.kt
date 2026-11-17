package com.eumeter.widgetkit

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A WIDGET'S COLOURS — the one set-up screen every family widget shares.
 * Three tones (background, accent, text), each chosen the way eumeter's own
 * colour pickers work: preset swatches, a custom colour, and FAVOURITES —
 * star a custom colour to keep it; with eumeter installed they are the very
 * favourites saved there (EuFavourites).
 *
 * A launcher opens it for one widget (EXTRA_APPWIDGET_ID); every choice
 * shows at once in the preview and Done keeps it for that widget only.
 * Setting up is optional (the widgets declare so): a widget placed without
 * this screen wears the family's own tones.
 */
class EuWidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(Activity.RESULT_CANCELED, result)
        // Only a widget of THIS app: the screen is exported (launchers open it), so the id is checked.
        val info = runCatching { AppWidgetManager.getInstance(this).getAppWidgetInfo(id) }.getOrNull()
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID || info == null || info.provider.packageName != packageName) { finish(); return }
        val name = runCatching { info.loadLabel(packageManager) }.getOrNull() ?: getString(R.string.eu_widget_colours)
        val start = EuWidgetStore.tones(this, id)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFD4860A), onPrimary = Color(0xFF14110E),
                    background = Color(0xFF0D0A08), surface = Color(0xFF1C1815), surfaceVariant = Color(0xFF2A221C),
                    onBackground = Color(0xFFE4DACD), onSurface = Color(0xFFE4DACD), onSurfaceVariant = Color(0xFFB8AC9F),
                    secondaryContainer = Color(0xFF3A2C14), onSecondaryContainer = Color(0xFFE4DACD),
                ),
            ) {
                ConfigScreen(
                    name = name, start = start,
                    onDone = { tones ->
                        EuWidgetStore.setTones(this, id, tones)
                        EuWidgets.refreshOne(this, id)
                        setResult(Activity.RESULT_OK, result)
                        finish()
                    },
                    onCancel = { finish() },
                )
            }
        }
    }
}

private enum class Slot(val title: String) { BACKGROUND("Background"), ACCENT("Accent"), TEXT("Text") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfigScreen(name: String, start: WidgetTones, onDone: (WidgetTones) -> Unit, onCancel: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var encoded by rememberSaveable { mutableStateOf(start.encode()) }
    val tones = WidgetTones.decode(encoded)
    var slot by rememberSaveable { mutableStateOf(Slot.BACKGROUND) }
    var favourites by remember { mutableStateOf<List<String>>(emptyList()) }
    var shared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { val s = EuFavourites.shared(ctx); val l = EuFavourites.list(ctx); shared = s; favourites = l }
    }
    val cs = MaterialTheme.colorScheme

    fun current(): Int = when (slot) { Slot.BACKGROUND -> tones.background; Slot.ACCENT -> tones.accent; Slot.TEXT -> tones.text }
    fun set(argbOpaque: Int) {
        encoded = when (slot) {
            // The background keeps how see-through it is while its colour changes.
            Slot.BACKGROUND -> tones.copy(background = withAlpha(argbOpaque, alphaOf(tones.background)))
            Slot.ACCENT -> tones.copy(accent = argbOpaque)
            Slot.TEXT -> tones.copy(text = argbOpaque)
        }.encode()
    }
    val presets = when (slot) { Slot.BACKGROUND -> TonePresets.background; Slot.ACCENT -> TonePresets.accent; Slot.TEXT -> TonePresets.text }
    val selectedHex = argbToHex(current())

    Column(
        Modifier.fillMaxSize().background(cs.background).systemBarsPadding().padding(horizontal = 20.dp),
    ) {
        Text(name, style = MaterialTheme.typography.titleLarge, color = cs.primary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 16.dp))
        Text("Colours for this widget", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Preview(tones, Modifier.padding(top = 16.dp, bottom = 16.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Slot.entries.forEach { s -> FilterChip(selected = slot == s, onClick = { slot = s }, label = { Text(s.title, maxLines = 1, softWrap = false) }) }
            }
            // ── Presets ────────────────────────────────────────────────
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                presets.forEach { hex -> Swatch(hex, selected = hex == selectedHex, onClick = { hexToArgb(hex)?.let(::set) }) }
            }
            // ── Custom ─────────────────────────────────────────────────
            Text("Custom", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            CustomColour(current = current(), onPick = ::set)
            // ── Favourites ─────────────────────────────────────────────
            var editing by remember { mutableStateOf(false) }
            var hexOpen by remember { mutableStateOf(false) }
            val saved = selectedHex in favourites
            val canSave = !saved && selectedHex !in presets
            Text(
                if (shared) "Favourites — the same as in eumeter" else "Favourites",
                style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (!editing) Box(
                    Modifier.padding(vertical = 4.dp).size(32.dp).clip(CircleShape).background(cs.surfaceVariant)
                        .border(if (canSave) 1.dp else 0.dp, if (canSave) cs.onSurfaceVariant else Color.Transparent, CircleShape)
                        .combinedClickableIf(canSave) { scope.launch { favourites = withContext(Dispatchers.IO) { EuFavourites.add(ctx, selectedHex) } } },
                    contentAlignment = Alignment.Center,
                ) {
                    // The family's star: filled once kept, its outline while it can be.
                    Icon(
                        if (saved) Icons.Outlined.Star else StarOutline, contentDescription = if (saved) "A favourite" else "Keep as a favourite", modifier = Modifier.size(18.dp),
                        tint = when { saved -> cs.primary; canSave -> cs.onSurface; else -> cs.onSurfaceVariant.copy(alpha = 0.4f) },
                    )
                }
                favourites.forEach { hex ->
                    Swatch(
                        hex, selected = !editing && hex == selectedHex, removing = editing,
                        onClick = {
                            if (editing) scope.launch { favourites = withContext(Dispatchers.IO) { EuFavourites.remove(ctx, hex) }; if (favourites.isEmpty()) editing = false }
                            else hexToArgb(hex)?.let(::set)
                        },
                    )
                }
            }
            Row {
                TextButton(onClick = { hexOpen = true }) { Text("Enter hex", maxLines = 1, softWrap = false) }
                if (favourites.isNotEmpty()) TextButton(onClick = { editing = !editing }) { Text(if (editing) "Done" else "Edit favourites", maxLines = 1, softWrap = false) }
            }
            if (hexOpen) HexDialog(selectedHex, onDismiss = { hexOpen = false }) { hex -> hexToArgb(hex)?.let(::set); hexOpen = false }
            // ── How see-through (the background only) ──────────────────
            if (slot == Slot.BACKGROUND) {
                Text("See-through", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1f to "Solid", 0.85f to "A little", 0.6f to "Half", 0f to "No background").forEach { (a, label) ->
                        val on = kotlin.math.abs(alphaOf(tones.background) - a) < 0.03f
                        FilterChip(selected = on, onClick = { encoded = tones.copy(background = withAlpha(tones.background, a)).encode() }, label = { Text(label, maxLines = 1, softWrap = false) })
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        // Always in reach, whatever the scroll.
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { encoded = WidgetTones().encode() }) { Text("Family colours", maxLines = 1, softWrap = false) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text("Cancel", maxLines = 1, softWrap = false) }
            FilledTonalButton(onClick = { onDone(tones) }) { Text("Done", maxLines = 1, softWrap = false) }
        }
    }
}

/** The widget's face in small, in the tones being chosen, over a mid-grey "wallpaper" so see-through shows. */
@Composable
private fun Preview(t: WidgetTones, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF5A4A3C), Color(0xFF2E3A44)))).padding(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(220.dp).clip(RoundedCornerShape(18.dp)).background(Color(t.background)).padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Row {
                Text("Title", color = Color(t.muted), fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text("3 new", color = Color(t.accent), fontSize = 12.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(26.dp).border(2.dp, Color(t.accent), CircleShape))
                Spacer(Modifier.width(8.dp))
                Text("21°", color = Color(t.text), fontSize = 28.sp)
                Spacer(Modifier.width(10.dp))
                Text("What it says", color = Color(t.text), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("A quieter line", color = Color(t.muted), fontSize = 12.sp)
            Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Color(t.accent)))
            Text("Do it now", color = Color(t.accent), fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Swatch(hex: String, selected: Boolean, removing: Boolean = false, onClick: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val argb = hexToArgb(hex) ?: return
    val mark = if (luminance(argb) > 0.6f) Color(0xFF14110E) else Color.White
    Box(
        Modifier.padding(vertical = 4.dp).size(32.dp).clip(CircleShape).background(Color(argb))
            .border(
                if (removing || selected) 2.dp else 1.dp,
                when { removing -> MaterialTheme.colorScheme.error; selected -> MaterialTheme.colorScheme.onSurface; else -> Color(0x33FFFFFF) },
                CircleShape,
            )
            .combinedClickable(
                onClick = onClick,
                // Everything shown can be copied: a long press takes the colour's hex.
                onLongClick = {
                    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("colour", hex))
                    Toast.makeText(ctx, "Copied $hex", Toast.LENGTH_SHORT).show()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (removing) Icon(Icons.Outlined.Close, contentDescription = "Remove", tint = mark, modifier = Modifier.size(16.dp))
        else if (selected) Icon(Icons.Outlined.Check, contentDescription = "Chosen", tint = mark, modifier = Modifier.size(16.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableIf(enabled: Boolean, onClick: () -> Unit): Modifier =
    if (enabled) this.combinedClickable(onClick = onClick) else this

/**
 * Any colour: a strip of hues to slide along, and under it the chosen hue
 * from dark to light. The current colour's swatch sits at the left.
 */
@Composable
private fun CustomColour(current: Int, onPick: (Int) -> Unit) {
    var hue by rememberSaveable { mutableStateOf(35f) }
    var light by rememberSaveable { mutableStateOf(0.45f) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(Color(current or 0xFF000000.toInt())).border(1.dp, Color(0x33FFFFFF), CircleShape))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Strip(
                colours = (0..12).map { Color(hslToArgb(it * 30f, 0.75f, 0.5f)) },
                at = hue / 360f,
                onAt = { hue = it * 360f; onPick(hslToArgb(hue, 0.7f, light)) },
            )
            Spacer(Modifier.height(10.dp))
            Strip(
                colours = (0..10).map { Color(hslToArgb(hue, 0.7f, it / 10f)) },
                at = light,
                onAt = { light = it; onPick(hslToArgb(hue, 0.7f, light)) },
            )
        }
    }
}

@Composable
private fun Strip(colours: List<Color>, at: Float, onAt: (Float) -> Unit) {
    var width by remember { mutableStateOf(1f) }
    Box(
        Modifier.fillMaxWidth().height(28.dp).clip(CircleShape).background(Brush.horizontalGradient(colours))
            .pointerInput(Unit) { width = size.width.toFloat(); detectTapGestures { onAt((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) { detectDragGestures { change, _ -> onAt((change.position.x / size.width).coerceIn(0f, 1f)) } },
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            Box(
                Modifier.padding(start = (maxWidth - 6.dp) * at.coerceIn(0f, 1f)).width(6.dp).height(28.dp)
                    .clip(CircleShape).background(Color.White).border(1.dp, Color(0x66000000), CircleShape),
            )
        }
    }
}

@Composable
private fun HexDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial.removePrefix("#")) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enter hex colour") },
        text = {
            Column {
                OutlinedTextField(
                    value = text, onValueChange = { text = it.trim().take(7); error = false }, singleLine = true,
                    label = { Text("e.g. 3FA9F5 or #3FA9F5") }, isError = error,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                )
                if (error) Text("Use 3 or 6 hex digits (0-9, A-F)", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = { TextButton(onClick = { val h = normaliseHex(text); if (h != null) onConfirm(h) else error = true }) { Text("OK", maxLines = 1, softWrap = false) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", maxLines = 1, softWrap = false) } },
    )
}

/** Material's StarOutline (the extended icon set has it; the core set material3 brings does not): the family's "not kept yet". */
private val StarOutline: androidx.compose.ui.graphics.vector.ImageVector by lazy {
    androidx.compose.ui.graphics.vector.ImageVector.Builder("StarOutline", 24.dp, 24.dp, 24f, 24f).addPath(
        androidx.compose.ui.graphics.vector.addPathNodes("M22,9.24l-7.19,-0.62L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21 12,17.27 18.18,21l-1.63,-7.03L22,9.24zM12,15.4l-3.76,2.27 1,-4.28 -3.32,-2.88 4.38,-0.38L12,6.1l1.71,4.04 4.38,0.38 -3.32,2.88 1,4.28L12,15.4z"),
        fill = androidx.compose.ui.graphics.SolidColor(Color.Black),
    ).build()
}
