package com.eumeter.euweather.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import com.eumeter.desk.PopPlace
import com.eumeter.look.EuLabel
import com.eumeter.look.desk.TrayPop
import com.eumeter.euweather.LocalDark
import com.eumeter.euweather.LocalHost
import com.eumeter.euweather.Store
import com.eumeter.euweather.clockText
import com.eumeter.euweather.core.Meteogram
import com.eumeter.euweather.core.SkyGlyph
import com.eumeter.euweather.graphColors
import com.eumeter.euweather.hourTickText
import com.eumeter.euweather.IconBtn
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.rainAheadText
import com.eumeter.look.EuSelectable

/** How wide the tray's panel is, and how many hours its graph shows. */
private val PANEL_W = 440.dp
private const val PANEL_HOURS = 24

/**
 * TODAY'S GRAPH FROM THE TRAY (Jim, 2026-11-27: the basics live in the tray, the window is for deep dives). The small
 * panel at the icon is the family's ([TrayPop], eu-look: where it stands, how it comes and goes, the grip); this is what
 * euweather shows in it. GRAPH FIRST: the home place's now and the rain or snow of the next hours, then the next day as
 * the app's own graph (the page's Meteogram, nothing else on it). "Details" unfolds the rest in the app's words
 * ([TrayWords]): the sentence, today, the next hours three apart, where the figures come from and when. "Open euweather"
 * for everything else; ⋮ for Open, Settings, Back under the tray icon, Quit.
 *
 * It only draws what is kept: the tray's refresh fetched it (TrayRun). Everything here runs on the AWT thread.
 */
class TrayPanel(
    private val store: Store, private val host: DeskHost,
    private val onOpen: () -> Unit, private val onSettings: () -> Unit, private val onQuit: () -> Unit,
    memory: com.eumeter.look.desk.PanelMemory = com.eumeter.look.desk.PanelMemory.None(),
) {
    /** The look, followed live (the application's composition sets it). */
    var dark by mutableStateOf(true)
    private var details by mutableStateOf(false)
    /** Which day the graph shows: 0 = from now, 1 = tomorrow, … (the arrows beside it). Back to now at every open. */
    private var day by mutableStateOf(0)

    private val pop = TrayPop(
        "euweather", runCatching { TrayPanel::class.java.getResource("/euweather-icon.png")?.let { javax.imageio.ImageIO.read(it) } }.getOrNull(),
        PANEL_W.value.toInt(), memory, atRest = { !details }, onHidden = { details = false; day = 0 },
        frame = { inside -> CompositionLocalProvider(LocalDark provides dark, LocalHost provides host) { com.eumeter.look.EuFamily(dark) { inside() } } },
    ) {
        val density = LocalDensity.current.density
        PanelBody(store, host, details, { details = !details }, day, { day = it }, menuOpen, onOpen, onSettings, onQuit, ::close,
            onBack = if (moved) ::backToTray else null) { menuStands(it, density) }
    }

    /** The icon was clicked: open at [at] (the screen point; null = the top right), or close when open. */
    fun toggle(at: Pair<Int, Int>?) = pop.toggle(at)
    /** Opened from a menu ("Today's graph"): shown, never closed by it. */
    fun show(at: Pair<Int, Int>?) = pop.show(at)
    fun close() = pop.close()
    fun dispose() = pop.dispose()
}

/** The panel's places, in euweather's settings file, beside the tray's switch (so a backup holds them too). */
class PanelInPrefs(private val prefs: com.eumeter.euweather.StorePrefs) : com.eumeter.look.desk.PanelMemory {
    override var corner: java.awt.Point?
        get() = read(CORNER)
        set(v) = write(CORNER, v)
    override var icon: java.awt.Point?
        get() = read(ICON)
        set(v) = write(ICON, v)

    private fun read(key: String): java.awt.Point? = com.eumeter.look.desk.PanelMemory.point(prefs.getString(key, null))
    private fun write(key: String, p: java.awt.Point?) { if (p != read(key)) prefs.edit().putString(key, p?.let { "${it.x},${it.y}" }).apply() }

    private companion object { const val CORNER = "tray_panel_at"; const val ICON = "tray_icon_at" }
}

/** The panel's left edge: centred under the icon's [x], kept on the screen; no [x] = the top right. (One screen's arithmetic; which screen, and its usable part, is eu-desk's PopPlace.) */
internal fun panelX(x: Int?, areaX: Int, areaW: Int, panelW: Int, margin: Int = 8): Int {
    val right = areaX + areaW - panelW - margin
    if (x == null) return right
    return (x - panelW / 2).coerceIn(areaX + margin, maxOf(areaX + margin, right))
}

/** The hours the panel's graph shows for [day] (0 = from an hour before now, [PANEL_HOURS] on; k = the k-th day after today, midnight to midnight): first hour and how many. */
internal fun panelSpan(f: com.eumeter.euweather.core.Forecast, nowIndex: Int, day: Int): Pair<Int, Int> {
    val t = f.hourly.time
    if (day <= 0 || nowIndex !in t.indices) { val start = maxOf(0, nowIndex - 1); return start to minOf(PANEL_HOURS + 1, t.size - start) }
    val date = t[nowIndex].toLocalDate().plusDays(day.toLong())
    val start = f.indexOfDay(date)
    if (start < 0) return 0 to 0
    var count = 0
    while (start + count < t.size && t[start + count].toLocalDate() == date) count++
    if (start + count < t.size) count++          // through to the next midnight, so the day's line reaches its end
    return start to count
}

/** The furthest day the arrows reach: the last one the forecast has at least half of. */
internal fun panelLastDay(f: com.eumeter.euweather.core.Forecast, nowIndex: Int): Int {
    var d = 0
    while (d < 16 && panelSpan(f, nowIndex, d + 1).second >= 12) d++
    return d
}

/** What the shown day is called: "Next 24 hours", "Tomorrow", then the weekday and date ("Wed 9 Dec"). */
internal fun panelDayName(f: com.eumeter.euweather.core.Forecast, nowIndex: Int, day: Int, locale: java.util.Locale = java.util.Locale.getDefault()): String {
    if (day <= 0 || nowIndex !in f.hourly.time.indices) return "Next $PANEL_HOURS hours"
    if (day == 1) return "Tomorrow"
    val date = f.hourly.time[nowIndex].toLocalDate().plusDays(day.toLong())
    return date.format(java.time.format.DateTimeFormatter.ofPattern("EEE yyyy/MM/dd", locale))
}

@Composable
private fun PanelBody(
    store: Store, host: DeskHost, details: Boolean, onDetails: () -> Unit, day: Int, onDay: (Int) -> Unit, menuOpen: androidx.compose.runtime.MutableState<Boolean>,
    onOpen: () -> Unit, onSettings: () -> Unit, onQuit: () -> Unit, onClose: () -> Unit,
    /** The panel was dragged somewhere: ⋮ offers the way back under the tray icon. Null: it stands there. */
    onBack: (() -> Unit)? = null,
    onMenuAt: (androidx.compose.ui.geometry.Rect) -> Unit,
) {
    val place = store.home
    val src = store.source
    // read at once (one small file): the window takes its height from what it shows, so it must be there to measure
    val kept = remember(place?.key, src, TrayRun.version) { place?.let { p -> store.cached(p, src) } }
    val now = System.currentTimeMillis()
    val h24 = host.is24Hour
    val view = TrayWords.view(place, kept, store.units, src, h24, now, TrayRun.problem)
    val scheme = MaterialTheme.colorScheme
    val colors = graphColors()
    val f: com.eumeter.euweather.core.Forecast? = kept
    val nowF = f?.indexAt(now) ?: Float.NaN
    val rain = if (f != null && !nowF.isNaN()) rainAheadText(f, nowF.toInt(), store.units) else ""
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        SelectionContainer {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(view.label.ifEmpty { "euweather" }, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Light)
                    // the place and now (the temperature is the big figure above: not said twice), then the rain or snow ahead
                    view.lines.firstOrNull()?.let { line ->
                        Text(if (view.label.isNotEmpty()) line.replace(" · " + view.label, "") else line, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    }
                    if (rain.isNotBlank()) Text(rain, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                }
                view.sky?.let { (sky, night) -> SkyGlyph(sky, colors.warmA, colors.warmB, colors.rain, Modifier.size(56.dp), night = night) }
            }
        }
        if (f != null && !nowF.isNaN()) {
            // DAY BY DAY (Jim, 2026-12-07: "an arrow on the right for next day and then on left to go back, so can
            // click thru days easily"): the graph starts as it always did, from now; → is tomorrow, midnight to
            // midnight, then the day after, as far as the forecast goes; ← comes back. Each arrow keeps its place
            // (the first day has none on the left, the last none on the right), so clicking on walks the days.
            val last = panelLastDay(f, nowF.toInt())
            val shown = day.coerceIn(0, last)
            val (start, count) = panelSpan(f, nowF.toInt(), shown)
            var cursor by remember(shown) { mutableStateOf<Int?>(null) }
            Spacer(Modifier.size(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (shown > 0) IconBtn(Glyph.LEFT, if (shown == 1) "Back to now" else "The day before", onClick = { onDay(shown - 1) }, size = 40.dp) else Spacer(Modifier.size(40.dp))
                EuSelectable(Modifier.weight(1f)) {
                    Text(panelDayName(f, nowF.toInt(), shown), style = MaterialTheme.typography.titleSmall, color = scheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                if (shown < last) IconBtn(Glyph.RIGHT, if (shown == 0) "Tomorrow" else "The next day", onClick = { onDay(shown + 1) }, size = 40.dp) else Spacer(Modifier.size(40.dp))
            }
            if (count >= 2) Meteogram(
                f, start, count, nowF, cursor, onCursor = { cursor = it }, lines = emptySet(), units = store.units,
                hourTick = { hourTickText(it, h24) },
                dayLabel = { it.toLocalDate().dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()) },
                colors = colors, clock = { clockText(it.hour, it.minute, h24) },
            )
        }
        // DETAILS: the rest of what the menu says — the sentence, today, the next hours, where the figures come from and when
        val rest = view.lines.drop(1).filterNot { it == rain }
        if (rest.any { it != null }) {
            TextButton(onClick = onDetails, modifier = Modifier.padding(top = 4.dp)) {
                EuLabel(if (details) "Fewer details" else "Details")
                com.eumeter.euweather.core.GlyphIcon(if (details) Glyph.UP else Glyph.DOWN, scheme.primary, Modifier.padding(start = 4.dp).size(18.dp))
            }
            if (details) SelectionContainer {
                Column {
                    for (line in rest) {
                        if (line == null) Spacer(Modifier.size(6.dp))
                        else Text(line, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Box {
                IconBtn(Glyph.MORE, "More", onClick = { menuOpen.value = true })
                // where the menu stands is seen too (the panel's window is cut to what it shows)
                com.eumeter.look.EuMenu(expanded = menuOpen.value, onDismissRequest = { menuOpen.value = false },
                    // (where it stands whole: while it comes in it is drawn smaller, from a corner)
                    modifier = Modifier.onGloballyPositioned { c ->
                        val b = c.boundsInWindow(); val w = c.size.width; val h = c.size.height
                        onMenuAt(androidx.compose.ui.geometry.Rect(minOf(b.left, b.right - w), minOf(b.top, b.bottom - h), maxOf(b.right, b.left + w), maxOf(b.bottom, b.top + h)))
                    }) {
                    com.eumeter.look.EuMenuItem(text = { EuLabel("Open euweather") }, onClick = { menuOpen.value = false; onOpen() })
                    com.eumeter.look.EuMenuItem(text = { EuLabel("Settings") }, onClick = { menuOpen.value = false; onSettings() })
                    if (onBack != null) com.eumeter.look.EuMenuItem(text = { EuLabel("Back under the tray icon") }, onClick = { menuOpen.value = false; onBack() })
                    com.eumeter.look.EuMenuItem(text = { EuLabel("Quit euweather") }, onClick = { menuOpen.value = false; onQuit() })
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onClose) { EuLabel("Close") }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(onClick = onOpen) { EuLabel("Open euweather") }
        }
    }
}
