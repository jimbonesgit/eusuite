package com.eumeter.euweather

import androidx.compose.material3.FilledTonalButton
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.GlyphIcon
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.ui.text.input.KeyboardType
import com.eumeter.euweather.core.BEST_MATCH_ABOUT
import com.eumeter.euweather.core.Condition
import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.Units
import kotlin.math.roundToInt
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.SkyGlyph
import com.eumeter.euweather.core.at
import com.eumeter.euweather.core.parseForecast
import com.eumeter.euweather.core.skyOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.Line
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.RainUnit
import com.eumeter.euweather.core.TempUnit
import com.eumeter.euweather.core.WindUnit
import com.eumeter.euweather.core.roundCoord
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuDragColumn
import com.eumeter.look.EuNavRow
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import com.eumeter.look.euBarBleed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * The bar at the top of every page that lies over the weather — the family's
 * own (EuTopBar): the back arrow first, the title on one line, any actions
 * at the end, a divider under it. These pages are one column in a 12 dp
 * gutter with the bar as its first row, so the bar bleeds to the edges.
 */
@Composable
internal fun Header(title: String, onDone: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    EuTopBar(title, onBack = onDone, modifier = Modifier.euBarBleed(12.dp, 12.dp), actions = actions)
}

/** A heading inside a page: what the part is, not something to tap — so not in the accent. */
@Composable
internal fun Section(title: String) {
    EuSection(title, modifier = Modifier.padding(start = 8.dp, top = 20.dp, bottom = 6.dp))
}

/** Chips in one row that scrolls sideways (docs/FAMILY_UI.md §9): a chip is never squeezed and a label never wraps. */
@Composable
internal fun ChipRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

/**
 * Something has just been asked to be told: the moment to ask for the means
 * (the notification permission, once) and to arm the hourly job. Shared by
 * the settings page and the gear's quick switches.
 */
@Composable
internal fun rememberTelling(onAnswered: () -> Unit = {}): () -> Unit {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onAnswered() }
    return {
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        Refresher.arm(ctx)
    }
}

/**
 * ADD A PLACE — the page after the last place (Jim, 2026-11-18: "swipe
 * right after the last place added should be an add place option screen;
 * adding through the top left is weird"): a search by name and "Use my
 * location". A search is sent only when asked for (Search / the keyboard's
 * search key), never per keystroke: half-typed names are nobody's business
 * and the geocoder is a shared, free service. Also the whole first screen
 * while there is no place at all.
 */
@Composable
internal fun AddPlacePage(store: Store, onAdded: (Place) -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    fun search() {
        val q = query.trim()
        if (q.length < 2 || searching) return
        // Asked: the keyboard goes, so the answers have the screen.
        focus.clearFocus(); keyboard?.hide()
        searching = true; note = null
        scope.launch {
            try {
                val json = withContext(Dispatchers.IO) { OpenMeteo.get(OpenMeteo.searchUrl(q, Locale.getDefault().language.ifBlank { "en" })) }
                results = OpenMeteo.parsePlaces(json)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                results = null; note = "The search couldn't be reached."
            } finally {
                searching = false
            }
        }
    }
    val locate = rememberLocate(
        onFound = { lat, lon -> onAdded(store.moveHere(roundCoord(lat), roundCoord(lon), asked = true)) },
        onFail = { note = it },
    )

    Column(modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                label = { Text("Town or city") }, modifier = Modifier.weight(1f).padding(start = 8.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
            )
            TextButton(onClick = { search() }, enabled = query.trim().length >= 2 && !searching) { EuLabel(if (searching) "Searching…" else "Search") }
        }
        results?.let { found ->
            if (found.isEmpty()) Text("No place by that name.", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (p in found) Column(
                Modifier.fillMaxWidth().clickable { store.add(p); query = ""; results = null; onAdded(p) }.heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(p.name, style = MaterialTheme.typography.bodyLarge)
                if (p.detail.isNotBlank()) Text(p.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.padding(start = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill(if (store.places.any { it.here }) "Update “Here”" else "Use my location", onClick = { note = null; locate() }, glyph = Glyph.HERE, filled = store.places.isEmpty())
        }
        if (store.places.none { it.here }) Note("Once allowed, “Here” is the first page and follows the phone: its position is read when euweather is opened, rounded to about a kilometre before anything is asked for it.")
        note?.let { Text(it, Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Note("A spot without a name can be held on Explore's map and saved from there.")
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * PLACES: the saved ones, in the person's order (never A–Z), each with its
 * weather now. The order is changed the family's way — the grip on a row,
 * dragged (EuDragColumn, as eumeter's reminders); "Here" keeps the top.
 * A row's ⋮ holds the rest: put it on the home screen, remove it. New
 * places are added on the page after the last one ([onAdd]).
 */
@Composable
fun PlacesScreen(store: Store, onDone: () -> Unit, onPick: (Place) -> Unit = {}, onAdd: () -> Unit = {}) {
    // Each saved place's weather, for the list: what is kept, at once; then
    // anything older than an hour renewed, one place at a time.
    var glance by remember { mutableStateOf<Map<String, Forecast>>(emptyMap()) }
    var removing by remember { mutableStateOf<Place?>(null) }
    val source = store.source
    LaunchedEffect(store.places.map { it.key }, source) {
        val kept = withContext(Dispatchers.IO) { store.places.mapNotNull { p -> store.cached(p, source)?.let { p.key to it } }.toMap() }
        glance = kept
        for (p in store.places) {
            val have = glance[p.key]
            if (have != null && System.currentTimeMillis() - have.fetchedAt < 3_600_000L) continue
            try {
                val json = withContext(Dispatchers.IO) { OpenMeteo.get(OpenMeteo.forecastUrl(p, source)) }
                val f = parseForecast(json, System.currentTimeMillis(), source)
                withContext(Dispatchers.IO) { store.keep(p, json, source) }
                glance = glance + (p.key to f)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                break   // No connection: the kept ones stand; don't knock for each place.
            }
        }
    }
    val colors = graphColors()
    val pinCtx = LocalContext.current
    val places = store.places

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Header("Places", onDone)
        EuDragColumn(places, onMove = { from, to -> store.move(from, to) }, movable = { i -> places.getOrNull(i)?.here == false }) { p ->
            val chosen = p == store.selected
            val f = glance[p.key]
            val nowF = f?.indexAt(System.currentTimeMillis()) ?: Float.NaN
            var menu by remember { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth().clickable(enabled = !dragging) { store.select(p); onPick(p); onDone() }.heightIn(min = 60.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Handle("Drag to move ${p.name}")
                if (f != null && !nowF.isNaN()) SkyGlyph(skyOf(f.hourly.code[nowF.toInt()]), colors.warmA, colors.warmB, colors.rain, Modifier.size(32.dp), night = !f.hourly.isDay[nowF.toInt()])
                else Spacer(Modifier.size(32.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (p.here) GlyphIcon(Glyph.HERE, MaterialTheme.colorScheme.primary, Modifier.padding(end = 6.dp).size(13.dp))
                        Text(p.name, style = MaterialTheme.typography.bodyLarge, color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    // Today's range where known; else where the place is.
                    val today = f?.takeIf { !nowF.isNaN() }?.let { fc -> fc.days.firstOrNull { it.date == fc.hourly.time[nowF.toInt()].toLocalDate() } }
                    val under = listOfNotNull(
                        today?.takeIf { !it.min.isNaN() && !it.max.isNaN() }?.let { "${store.units.temp(it.min)} to ${store.units.temp(it.max)}" },
                        p.detail.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    if (under.isNotBlank()) Text(under, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (f != null && !nowF.isNaN()) Text(store.units.temp(f.hourly.temp.at(nowF)), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.headlineSmall)
                Box {
                    IconBtn(Glyph.MORE, "More for ${p.name}", onClick = { menu = true })
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        // the phone's home (eumeter, or any launcher): this place's page, one tap away
                        if (com.eumeter.seam.EuPin.supported(pinCtx)) {
                            DropdownMenuItem(text = { EuLabel("Put on home screen") }, onClick = {
                                menu = false
                                com.eumeter.seam.EuPin.request(pinCtx, placeLink(p), p.name, R.mipmap.ic_launcher)
                            })
                            HorizontalDivider()
                        }
                        // A place goes with everything kept for it (its forecasts, its thirty years): asked first, and said in red.
                        DropdownMenuItem(text = { EuLabel("Remove…", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; removing = p })
                    }
                }
            }
        }
        if (places.size > 1) Note("Drag a place by its grip to change the order of the pages." + if (places.any { it.here }) " “Here” stays first." else "")
        EuNavRow("Add a place", onClick = onAdd, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), about = "Also the page after your last place: swipe on past it")
        Spacer(Modifier.height(24.dp))
    }

    removing?.let { p ->
        EuConfirm(
            title = "Remove “${p.name}”?",
            text = if (p.here) "“Here” stops following the phone until the location is asked for again. What is kept for this spot goes with it."
            else "The forecasts and the climate kept for it go with it. It can be added again by name.",
            confirm = "Remove", destructive = true,
            onConfirm = { store.remove(p); removing = null },
            onDismiss = { removing = null },
        )
    }
}

/**
 * MORE: how the forecast is shown and where it comes from — the settings,
 * each a fold headed by what it is set to now, so the closed list reads as
 * the current state. (What the data SAYS — climate, the models' scores,
 * around, source — is in folds on the weather screen itself.)
 */
@Composable
fun MoreScreen(store: Store, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var editing by remember { mutableStateOf<Condition?>(null) }
    var removing by remember { mutableStateOf<Condition?>(null) }
    // Bumped when the notification permission is answered, to re-read it.
    var asked by remember { mutableStateOf(0) }
    val tell = rememberTelling { asked++ }

    editing?.let { c ->
        ConditionEditor(c, store.units, isNew = store.conditions.none { it.id == c.id }, onCancel = { editing = null }) { saved ->
            store.putCondition(saved); editing = null
            if (saved.notify) tell() else Refresher.arm(ctx)
        }
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Header("Settings", onDone)

        Fold("Lines on the graph", store.lines.sortedBy { it.ordinal }.joinToString(", ") { it.title }.ifBlank { "Temperature and rain only" }, key = "more-lines") {
            ChipRow {
                for (l in Line.entries) FilterChip(selected = l in store.lines, onClick = { store.setLine(l, l !in store.lines) }, label = { EuLabel(l.title) })
            }
            // Which of the other models are drawn over the forecast — the same switches as the chips under the graph.
            Note("The other models' lines:")
            ChipRow {
                for (m in Model.entries) FilterChip(selected = m !in store.hiddenModels, onClick = { store.hideModel(m, m !in store.hiddenModels) }, label = { EuLabel(m.title) })
            }
            Note(
                "A model's line can also be picked out or put away by its chip under the graph. " +
                    "“How sure” draws where ECMWF's 51 ensemble runs lie around the forecast: the middle half, and nine in ten. " +
                    "“Air quality” is the European index from the Copernicus atmosphere models. Each is one more request beside the forecast, only while it is on.",
            )
        }

        // WHOSE forecast this is — said plainly, and the person's to choose.
        Fold("Forecast from", store.source?.title ?: "Best match of models", key = "more-source") {
            ChipRow {
                FilterChip(selected = store.source == null, onClick = { store.useSource(null) }, label = { EuLabel("Best match") })
                for (m in Model.entries) FilterChip(selected = store.source == m, onClick = { store.useSource(m) }, label = { EuLabel(m.title) })
            }
            Note(store.source?.about ?: BEST_MATCH_ABOUT)
            Note("Which has been closest at your place is measured under “Which model does best here” on the weather screen.")
        }

        Fold("Your conditions", store.conditions.joinToString(", ") { it.name }.ifBlank { "Weather you care about, in your own terms" }, key = "more-conditions") {
            for (c in store.conditions) Row(Modifier.fillMaxWidth().clickable { editing = c }.heightIn(min = 52.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        c.summary(store.units) + if (c.notify) " · tells you" else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { removing = c }) { EuLabel("Remove", color = MaterialTheme.colorScheme.error) }
            }
            FilledTonalButton(onClick = { editing = Condition(java.util.UUID.randomUUID().toString(), "") }, modifier = Modifier.padding(start = 8.dp)) { EuLabel("New condition") }
            if (store.conditions.isEmpty()) Note("Say, a run: 8–18°, dry, wind under 20. The graph marks the hours it holds, and the days name its windows.")
        }

        val telling = listOfNotNull(if (store.tellRain) "rain within two hours" else null, if (store.tellFrost) "frost tonight" else null) + store.conditions.filter { it.notify }.map { it.name }
        Fold("Tell me", telling.joinToString(", ").replaceFirstChar { it.uppercase() }.ifBlank { "Nothing" }, key = "more-tell") {
            store.selected?.let { Note("About ${it.name}, the place shown. Worked out on this phone from the forecast it already has.") }
            SwitchRow("Rain within two hours", store.tellRain) { store.useTellRain(it); if (it) tell() else Refresher.arm(ctx) }
            SwitchRow("Frost tonight", store.tellFrost) { store.useTellFrost(it); if (it) tell() else Refresher.arm(ctx) }
            val blocked = remember(asked, store.anyTelling) {
                store.anyTelling && !ctx.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()
            }
            if (blocked) Note("Notifications are off for euweather in the phone's settings, so nothing can be told yet.")
            Note("A condition tells you when one of its windows opens — switch that on in the condition itself.")
        }

        // CARRIED BY EUSYNC (stage 8): the saved places on every device the person carries
        // only once eusync says it carries the family's folders (its "carrier" offer) — never a switch that does nothing
        val carrier by androidx.compose.runtime.produceState(store.carrying) {
            value = value || kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.eumeter.seam.EuSeam.offers(ctx, com.eumeter.common.EuApps.EUSYNC, "carrier")
            }
        }
        if (carrier) {
            var carrying by remember { mutableStateOf(store.carrying) }
            Fold("Your other devices", if (carrying) "Places carried" else "Off", key = "more-carry") {
                SwitchRow("Carry places with eusync", carrying) { store.useCarrying(it); carrying = it }
                Note("Your saved places (not \"here\") kept also in a folder eusync carries, so a place added, renamed or removed on one device shows on the others. Nothing else of euweather goes; eusync decides where it is carried.")
            }
        }

        // ── THE WEATHER YOU LIVED THROUGH (core/History.kt): euweather's own page
        // of it, and the same rows offered to eumeter — each its own switch, off until turned on.
        val keeping = store.keepingHistory
        val lived by androidx.compose.runtime.produceState(emptyList<com.eumeter.euweather.core.History.DayLived>(), keeping) {
            value = if (!keeping) emptyList() else withContext(Dispatchers.IO) {
                com.eumeter.euweather.core.History.days(store.history(System.currentTimeMillis() - 31 * 86_400_000L, Long.MAX_VALUE))
            }
        }
        Fold("Weather history", if (!keeping) "Off" else if (lived.isEmpty()) "Kept from now on" else "${lived.size} days kept", key = "more-history") {
            SwitchRow("Keep the weather you lived through", keeping) { store.useKeepingHistory(it) }
            val forHere = store.historyPlace?.here == true
            Note("euweather keeps the weather of each hour that has passed, one line an hour, " +
                "for " + (store.historyPlace?.let { if (it.here) "Here" else it.name } ?: "your first place") + ". " +
                "It is the forecast model's own reading of that hour, for a grid point about a kilometre across — an estimate, not a weather station's measurement. " +
                "While this is on, euweather records in the background about every six hours, whether or not you open it. " +
                "Days it missed are filled in from the service's recent past when it can, up to about three months back. " +
                "Those are for the spot " + (if (forHere) "Here" else "the place") + " is at now. A later reading of the same hour replaces it. " +
                "Kept on this phone only; no coordinates are written to the history.")
            if (keeping && forHere && store.hereFollows) {
                // The one switch that reads the location with the app closed: asked for only when turned on, never before.
                var bgAsked by remember { mutableStateOf(0) }
                val bgAllowed = remember(bgAsked, store.historyFollows) { backgroundLocationAllowed(ctx) }
                val askBack = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { bgAsked++ }
                // From Android 10 the background permission can only be asked for once the ordinary one is held.
                val askFore = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
                    bgAsked++
                    if (ok && Build.VERSION.SDK_INT >= 29) askBack.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }
                val askForIt = {
                    when {
                        backgroundLocationAllowed(ctx) -> Unit
                        !locationAllowed(ctx) -> askFore.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                        // on Android 11+ the system answers this by opening euweather's location page in settings
                        Build.VERSION.SDK_INT >= 29 -> askBack.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        else -> Unit
                    }
                }
                SwitchRow("Follow the phone in the background", store.historyFollows) { on ->
                    store.useHistoryFollows(on)
                    if (on) askForIt()
                }
                if (!store.historyFollows) Note("Off: history is kept where Here was last set, when euweather was last open.")
                else if (!bgAllowed) {
                    Note("Location isn't allowed all the time, so history is kept where Here was last set, when euweather was last open. " +
                        "To follow the phone, allow euweather's location “all the time” in the phone's settings.")
                    TextButton(onClick = askForIt, modifier = Modifier.padding(start = 8.dp)) { EuLabel("Allow") }
                } else Note("Before each recording, Here moves to where the phone last was, from the position the phone already has. " +
                    "No new position is asked for, and it is rounded to about a kilometre as always.")
            }
            if (keeping) {
                val eumeter = remember { com.eumeter.seam.EuSeam.installed(ctx, com.eumeter.common.EuApps.EUMETER) }
                if (eumeter) SwitchRow("Let eumeter record these", store.offeringHistory) { store.useOfferingHistory(it) }
                if (eumeter) Note("eumeter keeps the same hours as its own data (temperature, rain, cloud, wind, pressure, humidity), " +
                    "to lay beside what you record there. Only the weather crosses, never where you were.")
                if (lived.isNotEmpty()) SelectionContainer {
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                        for (d in lived.take(31)) Text(
                            "${d.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())} ${d.date.dayOfMonth} · " +
                                "${store.units.temp(d.min)} – ${store.units.temp(d.max)} · ${store.units.rainTotal(d.rain)}" +
                                (if (!d.cloud.isNaN()) " · cloud ${d.cloud.roundToInt()}%" else "") +
                                (if (d.hours < 24) " · ${d.hours} of 24 hours" else ""),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                // forgetting can't be undone: a second tap, saying so, does it
                var forgetting by remember { mutableStateOf(false) }
                if (!forgetting) TextButton(onClick = { forgetting = true }, modifier = Modifier.padding(start = 8.dp)) { EuLabel("Forget it all") }
                else Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Forget every kept hour?", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { forgetting = false }) { EuLabel("Keep") }
                    FilledTonalButton(onClick = { store.clearHistory(); store.useKeepingHistory(false); forgetting = false }) {
                        EuLabel("Forget", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        val u = store.units
        Fold("Units","${u.temp.label} · ${u.wind.label} · ${u.rain.label}", key = "more-units") {
            ChipRow {
                for (t in TempUnit.entries) FilterChip(selected = u.temp == t, onClick = { store.useUnits(u.copy(temp = t)) }, label = { EuLabel(t.label) })
            }
            ChipRow {
                for (w in WindUnit.entries) FilterChip(selected = u.wind == w, onClick = { store.useUnits(u.copy(wind = w)) }, label = { EuLabel(w.label) })
            }
            ChipRow {
                for (r in RainUnit.entries) FilterChip(selected = u.rain == r, onClick = { store.useUnits(u.copy(rain = r)) }, label = { EuLabel(r.label) })
            }
        }

        // The home-screen widget, offered from here: the launcher's own "add" sheet does the placing.
        val widgets = remember { android.appwidget.AppWidgetManager.getInstance(ctx) }
        if (widgets != null && widgets.isRequestPinAppWidgetSupported) Fold("Widgets", "Now, or the next day as a graph, on a home screen", key = "more-widget") {
            Note("“Weather now”: the sky, the temperature and the one sentence — down to a single cell. “Weather graph”: the same over the next 24 hours as a graph, with the coming days under it. Either can be resized and given its own colours. While one is placed, the forecast is renewed about hourly.")
            FilledTonalButton(onClick = { runCatching { widgets.requestPinAppWidget(android.content.ComponentName(ctx, WeatherWidget::class.java), null, null) } }, modifier = Modifier.padding(start = 8.dp)) { EuLabel("Add “Weather now”") }
            FilledTonalButton(onClick = { runCatching { widgets.requestPinAppWidget(android.content.ComponentName(ctx, WeatherGraphWidget::class.java), null, null) } }, modifier = Modifier.padding(start = 8.dp)) { EuLabel("Add “Weather graph”") }
        }

        Fold("Appearance", store.theme.label, key = "more-theme") {
            ChipRow {
                for (t in ThemeMode.entries) FilterChip(selected = store.theme == t, onClick = { store.useTheme(t) }, label = { EuLabel(t.label) })
            }
            com.eumeter.look.EuTonesRow(Modifier.padding(horizontal = 8.dp))
        }

        Fold("What leaves this phone", "Only the shown place's coordinates, rounded to about a kilometre", key = "more-data") {
            SelectionContainer {
                Text(
                    "The forecast comes from Open-Meteo (open-meteo.com), which serves the open weather models of national " +
                        "weather services, under CC BY 4.0. There is no account and no key.\n\n" +
                        "euweather sends it one thing: the coordinates of the place shown, rounded to two decimals. " +
                        "Your location is read only once you have tapped Use my location and allowed it; from then on it is read when euweather " +
                        "is opened, so that “Here” is where the phone is. What you ask to be told is worked out on this " +
                        "phone; with nothing to tell and no widget placed, euweather fetches only while it is open. " +
                        "The map asks its tile services for the tiles in view, as any map does. Measuring the models against a thermometer " +
                        "— only if you ask for it — sends aviationweather.gov a box about 150 km across around the place.\n\n" +
                        "Where each figure comes from is under Source, on every view.",
                    Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    // A condition is something the person wrote: it never goes without an ask.
    removing?.let { c ->
        EuConfirm(
            title = if (c.name.isBlank()) "Remove this condition?" else "Remove “${c.name}”?",
            text = "Its limits go with it; nothing else changes.",
            confirm = "Remove", destructive = true,
            onConfirm = { store.removeCondition(c.id); removing = null; Refresher.arm(ctx) },
            onDismiss = { removing = null },
        )
    }
}

@Composable
internal fun Note(text: String) {
    Text(text, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A settings switch, the family's (EuSwitchRow), in this page's 8 dp inner gutter. */
@Composable
private fun SwitchRow(title: String, on: Boolean, set: (Boolean) -> Unit) {
    EuSwitchRow(title, on, set, Modifier.padding(horizontal = 8.dp))
}

/**
 * One condition, edited. Limits are typed in the person's units and kept
 * metric; an empty limit is no limit. The plain case is a name, a
 * temperature range and "dry" — the rest sits below.
 */
@Composable
private fun ConditionEditor(c: Condition, units: Units, isNew: Boolean, onCancel: () -> Unit, onSave: (Condition) -> Unit) {
    fun shown(v: Float?): String = v?.let { it.roundToInt().toString() } ?: ""
    var name by remember { mutableStateOf(c.name) }
    var min by remember { mutableStateOf(shown(c.tempMin?.let(units::tempValue))) }
    var max by remember { mutableStateOf(shown(c.tempMax?.let(units::tempValue))) }
    var dry by remember { mutableStateOf(c.dry) }
    var wind by remember { mutableStateOf(shown(c.windMax?.let(units::windValue))) }
    var daylight by remember { mutableStateOf(c.daylight) }
    var hours by remember { mutableStateOf(if (c.minHours > 1) c.minHours.toString() else "") }
    var notify by remember { mutableStateOf(c.notify) }
    fun num(s: String): Float? = s.trim().replace(',', '.').replace('−', '-').toFloatOrNull()
    BackHandler(onBack = onCancel)

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        // Back leaves without saving (as the Back key does); Save is the bar's one action.
        Header(if (isNew) "New condition" else "Condition", onCancel) {
            FilledTonalButton(
                enabled = name.isNotBlank(),
                modifier = Modifier.padding(end = 8.dp),
                onClick = {
                    onSave(
                        c.copy(
                            name = name.trim(),
                            tempMin = num(min)?.let(units::tempFromShown), tempMax = num(max)?.let(units::tempFromShown),
                            dry = dry, windMax = num(wind)?.takeIf { it > 0f }?.let(units::windFromShown),
                            daylight = daylight, minHours = hours.trim().toIntOrNull()?.coerceIn(1, 24) ?: 1, notify = notify,
                        ),
                    )
                },
            ) { EuLabel("Save") }
        }
        val field = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
        OutlinedTextField(name, { name = it }, field, singleLine = true, label = { EuLabel("Name") })
        Row {
            // Plain text keyboards: a number pad has no minus, and frost has.
            OutlinedTextField(min, { min = it }, Modifier.weight(1f).padding(start = 8.dp, end = 4.dp, top = 4.dp), singleLine = true, label = { Text("From ${units.temp.label}") })
            OutlinedTextField(max, { max = it }, Modifier.weight(1f).padding(start = 4.dp, end = 8.dp, top = 4.dp), singleLine = true, label = { Text("Up to ${units.temp.label}") })
        }
        SwitchRow("Dry", dry) { dry = it }

        Section("More")
        OutlinedTextField(
            wind, { wind = it }, field, singleLine = true, label = { Text("Wind under (${units.wind.label})") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        SwitchRow("Daylight only", daylight) { daylight = it }
        OutlinedTextField(
            hours, { hours = it }, field, singleLine = true, label = { Text("Shortest window (hours)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        SwitchRow("Tell me when a window opens", notify) { notify = it }
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * "Use my location": asks for COARSE location the moment it is tapped (never
 * before), then takes the freshest fix the phone already has, or asks for one.
 */
@Composable
internal fun rememberLocate(onFound: (Double, Double) -> Unit, onFail: (String) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) locate(ctx, onFound, onFail) else onFail("Location wasn't allowed.")
    }
    return {
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) locate(ctx, onFound, onFail)
        else ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}

/** Has "Use my location" been allowed? (Only then is the position ever read.) */
internal fun locationAllowed(ctx: Context): Boolean = ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
internal fun locate(ctx: Context, onFound: (Double, Double) -> Unit, onFail: (String) -> Unit) {
    val lm = ctx.getSystemService(LocationManager::class.java) ?: return onFail("This phone has no location service.")
    val providers = runCatching { lm.getProviders(true) }.getOrDefault(emptyList())
    val last: Location? = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
    // Weather doesn't move with a street: a fix from the last two hours will do.
    if (last != null && System.currentTimeMillis() - last.time < 2 * 3_600_000L) return onFound(last.latitude, last.longitude)
    // Each source in turn: one that is on but silent (the network one indoors with no Wi-Fi nearby, or on an emulator)
    // must not be the end of it while another could still answer.
    val order = listOf(LocationManager.NETWORK_PROVIDER, "fused", LocationManager.GPS_PROVIDER).filter { it in providers }
    if (order.isEmpty()) return if (last != null) onFound(last.latitude, last.longitude) else onFail("Location is switched off.")
    val gaveUp = { if (last != null) onFound(last.latitude, last.longitude) else onFail("Couldn't find where you are.") }
    fun tryFrom(i: Int) {
        if (i >= order.size) return gaveUp()
        runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                lm.getCurrentLocation(order[i], null, ctx.mainExecutor) { loc -> if (loc != null) onFound(loc.latitude, loc.longitude) else tryFrom(i + 1) }
            } else {
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(order[i], { loc -> onFound(loc.latitude, loc.longitude) }, Looper.getMainLooper())
            }
        }.onFailure { tryFrom(i + 1) }
    }
    tryFrom(0)
}
