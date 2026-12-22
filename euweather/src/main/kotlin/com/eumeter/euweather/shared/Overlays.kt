package com.eumeter.euweather

import androidx.compose.material3.FilledTonalButton
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.GlyphIcon
import androidx.compose.ui.text.input.KeyboardType
import com.eumeter.euweather.core.BEST_MATCH_ABOUT
import com.eumeter.euweather.core.Condition
import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.Units
import kotlin.math.roundToInt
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.eumeter.look.EuSetting
import com.eumeter.look.EuSettingAnchor
import com.eumeter.look.EuSettingsGroup
import com.eumeter.look.EuSettingsPages
import com.eumeter.look.rememberEuSettingsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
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
 * CHIPS ON AS MANY LINES AS THEIR TILE HAS ROOM FOR (Jim, 2026-11-23: "go
 * onto multiple lines if box for them is big enough"). One line is
 * [ChipRow], as it always was. Given more ([lines]: one per row the person
 * made the tile taller), the chips fill the first line, then the next
 * (core's `chipLines`); the strip is always that many lines tall — the room
 * the person gave it — and scrolls sideways only if the chips still do not
 * fit. [gap] between chips and between lines.
 */
@Composable
internal fun ChipLines(lines: Int, modifier: Modifier = Modifier, gap: androidx.compose.ui.unit.Dp = 8.dp, lineGap: androidx.compose.ui.unit.Dp = 0.dp, content: @Composable () -> Unit) {
    if (lines <= 1) { ChipRow(modifier) { content() }; return }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth()) {
        val avail = (constraints.maxWidth - with(androidx.compose.ui.platform.LocalDensity.current) { 16.dp.roundToPx() }).coerceAtLeast(0)
        androidx.compose.ui.layout.Layout(content, Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) { measurables, _ ->
            val placeables = measurables.map { it.measure(androidx.compose.ui.unit.Constraints()) }
            val (width, lineOf) = com.eumeter.euweather.core.chipLines(placeables.map { it.width }, gap.roundToPx(), avail, lines)
            val lineH = placeables.maxOfOrNull { it.height } ?: 0
            layout(width, lines * lineH + (lines - 1) * lineGap.roundToPx()) {
                var x = 0
                var line = 0
                placeables.forEachIndexed { i, p ->
                    if (lineOf[i] != line) { line = lineOf[i]; x = 0 }
                    p.placeRelative(x, line * (lineH + lineGap.roundToPx()) + (lineH - p.height) / 2)
                    x += p.width + gap.roundToPx()
                }
            }
        }
    }
}

/**
 * Something has just been asked to be told: the moment to ask for the means
 * (the notification permission, once) and to arm the hourly job. Shared by
 * the settings page and the gear's quick switches.
 */
@Composable
internal fun rememberTelling(onAnswered: () -> Unit = {}): () -> Unit = LocalHost.current.rememberTelling(onAnswered)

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
    // A name half typed is kept across leaving and coming back (the system may end the app in between).
    var query by rememberSaveable { mutableStateOf("") }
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
                results = null; note = "The search couldn't be reached: " + OpenMeteo.whyFailed(e) + "."
            } finally {
                searching = false
            }
        }
    }
    val host = LocalHost.current
    val locate = host.rememberLocate(
        onFound = { lat, lon -> onAdded(store.moveHere(roundCoord(lat), roundCoord(lon), asked = true)) },
        onFail = { note = it },
    )

    Column(modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.eumeter.look.EuOutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                label = { Text("Town or city") }, modifier = Modifier.weight(1f).padding(start = 8.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
            )
            TextButton(onClick = { search() }, enabled = query.trim().length >= 2 && !searching) { EuLabel(if (searching) "Searching…" else "Search") }
        }
        results?.let { found ->
            if (found.isEmpty()) Text("No place by that name. Try the nearest larger town, or another spelling.", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (p in found) Column(
                Modifier.fillMaxWidth().clickable { store.add(p); query = ""; results = null; onAdded(p) }.heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(p.name, style = MaterialTheme.typography.bodyLarge)
                if (p.detail.isNotBlank()) Text(p.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Only where the device can say where it is (the phone); the desktop adds places by name or from the map's spots.
        if (host.canLocate) Row(Modifier.padding(start = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill(if (store.places.any { it.here }) "Update “Here”" else "Use my location", onClick = { note = null; locate() }, glyph = Glyph.HERE, filled = store.places.isEmpty())
        }
        if (host.canLocate && store.places.none { it.here }) Note("Once allowed, “Here” is the first page and follows the phone: its position is read when euweather is opened, rounded to about a kilometre before anything is asked for it.")
        // Why the location or the search gave nothing — with the way on, and in the colour of something that went wrong.
        note?.let { SelectionContainer { Text(it, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error) } }
        if (host.hasMap) Note("A spot without a name can be held on the map (Map, in Explore's bar or a place's Radar) and saved from there.")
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
    val host = LocalHost.current
    val places = store.places
    // HOME: the one place the widgets and the notices are about — chosen here, not by whichever page was last looked at.
    val home = store.home
    val homeFor = if (host.background) "the widgets and the notices" else "the notices"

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
                        if (p == home && places.size > 1) "Home" else null,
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
                        host.PlaceMenuItems(p) { menu = false }
                        if (p != home) com.eumeter.look.EuMenuItem(text = { EuLabel("Make home (for $homeFor)") }, onClick = { menu = false; store.useHome(p) })
                        // A place goes with everything kept for it (its forecasts, its thirty years): asked first, and said in red.
                        com.eumeter.look.EuMenuItem(text = { EuLabel("Remove…", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; removing = p })
                    }
                }
            }
        }
        if (places.size > 1) Note("Drag a place by its grip to change the order of the pages." + if (places.any { it.here }) " “Here” stays first." else "")
        if (places.size > 1 && home != null) Note("Home is ${if (home.here) "Here" else home.name}: $homeFor are about it, whichever page is being looked at. Another place's ⋮ › Make home changes that.")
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
 * Settings › Units and appearance › Appearance: the family's own two rows and nothing of euweather's
 * (docs/FAMILY_UI.md §19; until 2026-12-22 the theme was a row of chips of its own here, worded
 * "As the phone" / "As the computer"). The choice is still kept by the store, in the words it always was.
 */
@Composable
internal fun AppearanceChoices(store: Store) {
    // the family's one theme control (eu-look): its own heading "Theme", then Dark, Light, As the device
    com.eumeter.look.EuThemeRow(store.theme, { store.useTheme(it) }, Modifier.padding(horizontal = 8.dp))
    com.eumeter.look.EuTonesRow(Modifier.padding(horizontal = 8.dp))
}

/**
 * MORE: how the forecast is shown and where it comes from — the settings,
 * each a fold headed by what it is set to now, so the closed list reads as
 * the current state. (What the data SAYS — climate, the models' scores,
 * around, source — is in folds on the weather screen itself.)
 */
@Composable
fun MoreScreen(store: Store, onDone: () -> Unit) {
    val host = LocalHost.current
    // The condition being edited, kept as its JSON so the editor (and, in it, what was typed) outlives the app being ended.
    var editingJson by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = editingJson?.let { runCatching { Condition.fromJson(org.json.JSONObject(it)) }.getOrNull() }
    var removing by remember { mutableStateOf<Condition?>(null) }
    // Bumped when the notification permission is answered, to re-read it.
    var asked by remember { mutableStateOf(0) }
    val tell = rememberTelling { asked++ }

    editing?.let { c ->
        ConditionEditor(c, store.units, isNew = store.conditions.none { it.id == c.id }, onCancel = { editingJson = null }) { saved ->
            store.putCondition(saved); editingJson = null
            if (saved.notify) tell() else host.arm()
        }
        return
    }

    // SETTINGS, ORGANISED (Jim, 2026-11-23, FAM-6; eu-look EuSettings): the folds that stood in one long column,
    // each unchanged, in four groups with a search over them all. A search that lands on a fold opens it.
    val pages = rememberEuSettingsState()
    BackHandler(enabled = pages.open != null || pages.query.isNotEmpty()) { pages.back() }
    // CARRIED BY EUSYNC (stage 8): the saved places on every device the person carries
    // only once eusync says it carries the family's folders (its "carrier" offer) — never a switch that does nothing
    val carrier by androidx.compose.runtime.produceState(store.carrying) {
        value = value || kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            host.carrierPresent()
        }
    }
    val leaves = "What leaves this ${host.device}"
    val groups = listOf(
        EuSettingsGroup(
            "forecast", "The forecast", "Lines on the graph, whose forecast it is, the chance of rain.", Icons.AutoMirrored.Outlined.ShowChart,
            listOf(
                EuSetting("Lines on the graph", "lines models chips likely range ensemble air quality"),
                EuSetting("Forecast from", "model source best match"),
                EuSetting("Chance of rain", "precipitation probability day rows"),
            ),
        ) {
            EuSettingAnchor("Lines on the graph") {
                Fold("Lines on the graph", store.lines.sortedBy { it.ordinal }.joinToString(", ") { it.title }.ifBlank { "Temperature and rain only" }, key = "more-lines") {
                    ChipRow {
                        for (l in store.lineOrder) FilterChip(selected = l in store.lines, onClick = { store.setLine(l, l !in store.lines) }, label = { EuLabel(l.title) })
                    }
                    // Which of the other models are drawn over the forecast — the same switches as the chips under the graph.
                    Note("The other models' lines:")
                    ChipRow {
                        for (m in store.modelOrder) FilterChip(selected = m !in store.hiddenModels, onClick = { store.hideModel(m, m !in store.hiddenModels) }, label = { EuLabel(m.title) })
                    }
                    Note(
                        "A model's line can also be picked out or put away by its chip under the graph. " +
                            "“Likely range” draws where ECMWF's 51 ensemble runs lie around the forecast: the middle half, and nine in ten. " +
                            "“Air quality” is the European index from the Copernicus atmosphere models. Each is one more request beside the forecast, only while it is on.",
                    )
                }
            }
            EuSettingAnchor("Forecast from") {
                // WHOSE forecast this is — said plainly, and the person's to choose.
                Fold("Forecast from", store.source?.title ?: com.eumeter.euweather.core.BEST_MATCH_LONG, key = "more-source") {
                    ChipRow {
                        FilterChip(selected = store.source == null, onClick = { store.useSource(null) }, label = { EuLabel(com.eumeter.euweather.core.BEST_MATCH) })
                        for (m in Model.entries) FilterChip(selected = store.source == m, onClick = { store.useSource(m) }, label = { EuLabel(m.title) })
                    }
                    Note(store.source?.about ?: BEST_MATCH_ABOUT)
                    Note("Which has been closest at your place is measured under “Which model does best here” on the weather screen.")
                }
            }
            EuSettingAnchor("Chance of rain") {
                // The day rows' chance of rain: from what chance it is shown (2026-11-21, Jim: "in settings or somewhere not too obtrusive").
                val from = store.dayChanceFrom
                Fold("Chance of rain", if (from <= 0) "Always shown" else "Shown from $from%", key = "more-chance") {
                    Note("Show chance of rain from")
                    ChipRow {
                        for (c in com.eumeter.euweather.core.DAY_CHANCE_CHOICES) FilterChip(selected = from == c, onClick = { store.useDayChanceFrom(c) },
                            label = { EuLabel(com.eumeter.euweather.core.dayChanceChoice(c)) })
                    }
                    Note("On each day's row, before its rain amount: the day's highest hourly chance of at least 0.1 mm, " +
                        "Open-Meteo's precipitation_probability_max, worked out from ensemble models. Below the chosen figure the row shows " +
                        "the amount only. A day the service gives no chance for shows none, whatever is chosen.")
                }
            }
        },
        EuSettingsGroup(
            "lookout", "Look out for", "Weather you wait for, and what notifies you.", Icons.Outlined.NotificationsActive,
            listOf(
                EuSetting("Weather to look out for", "conditions run dry wind daylight"),
                EuSetting("Notify me", "notifications rain within two hours frost tonight tell"),
            ),
        ) {
            EuSettingAnchor("Weather to look out for") {
                Fold("Weather to look out for", store.conditions.joinToString(", ") { it.name }.ifBlank { "Say what you want (a run: 8–18°, dry) and see when it holds" }, key = "more-conditions") {
                    for (c in store.conditions) Row(Modifier.fillMaxWidth().clickable { editingJson = c.toJson().toString() }.heightIn(min = 52.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                c.summary(store.units) + if (c.notify) " · notifies you" else "",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { removing = c }) { EuLabel("Remove", color = MaterialTheme.colorScheme.error) }
                    }
                    FilledTonalButton(onClick = { editingJson = Condition(java.util.UUID.randomUUID().toString(), "").toJson().toString() }, modifier = Modifier.padding(start = 8.dp)) { EuLabel("New…") }
                    if (store.conditions.isEmpty()) Note("Say, a run: 8–18°, dry, wind under 20. Give it a name; the graph then marks the hours it holds, the days name when it begins and ends, and it can notify you.")
                }
            }
            EuSettingAnchor("Notify me") {
                val telling = listOfNotNull(if (store.tellRain) "rain within two hours" else null, if (store.tellFrost) "frost tonight" else null) + store.conditions.filter { it.notify }.map { it.name }
                Fold("Notify me", telling.joinToString(", ").replaceFirstChar { it.uppercase() }.ifBlank { "Nothing" }, key = "more-tell") {
                    store.home?.let { Note("About ${if (it.here) "Here" else it.name}, your home place (Places chooses it). Worked out on this ${host.device} from the forecast it already has." +
                        if (host.background) "" else " Notified while euweather is open, which renews the forecast about hourly.") }
                    SwitchRow("Rain within two hours", store.tellRain) { store.useTellRain(it); if (it) tell() else host.arm() }
                    SwitchRow("Frost tonight", store.tellFrost) { store.useTellFrost(it); if (it) tell() else host.arm() }
                    val blocked = remember(asked, store.anyTelling) { store.anyTelling && host.notificationsBlocked() }
                    if (blocked) Text("Notifications are off for euweather in the ${host.device}'s settings, so nothing can be shown yet. Allow them there, then come back.", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Note("Weather you look out for (the fold above) can notify you when it begins — switch that on in the one you made.")
                }
            }
        },
        EuSettingsGroup(
            "show", "Units and appearance", "Units and clock, dark or light" + (if (host.hasWidgets) ", ${host.widgetsTitle.lowercase()}." else "."), Icons.Outlined.Palette,
            listOf(
                EuSetting("Units and clock", "temperature celsius fahrenheit wind rain mm inches 24-hour 12-hour"),
                EuSetting("Appearance", "theme dark light tones colours"),
            ) + (if (host.hasWidgets) listOf(EuSetting(host.widgetsTitle, host.widgetsWords)) else emptyList()),
        ) {
            EuSettingAnchor("Units and clock") {
                val u = store.units
                Fold("Units and clock", "${u.temp.label} · ${u.wind.label} · ${u.rain.label} · " + when (store.clock) { ClockMode.SYSTEM -> "clock as the ${host.device}"; ClockMode.H24 -> "24-hour clock"; ClockMode.H12 -> "12-hour clock" }, key = "more-units") {
                    ChipRow {
                        for (t in TempUnit.entries) FilterChip(selected = u.temp == t, onClick = { store.useUnits(u.copy(temp = t)) }, label = { EuLabel(t.label) })
                    }
                    ChipRow {
                        for (w in WindUnit.entries) FilterChip(selected = u.wind == w, onClick = { store.useUnits(u.copy(wind = w)) }, label = { EuLabel(w.label) })
                    }
                    ChipRow {
                        for (r in RainUnit.entries) FilterChip(selected = u.rain == r, onClick = { store.useUnits(u.copy(rain = r)) }, label = { EuLabel(r.label) })
                    }
                    // 14:05 or 2:05 pm: the device's own way until chosen otherwise — everywhere a time is written, the widgets and notices too.
                    ChipRow {
                        for (c in ClockMode.entries) FilterChip(selected = store.clock == c, onClick = { store.useClock(c) }, label = { EuLabel(c.label(host.device)) })
                    }
                }
            }
            EuSettingAnchor("Appearance") {
                Fold("Appearance", store.theme.label, key = "more-theme") { AppearanceChoices(store) }
            }
            EuSettingAnchor(host.widgetsTitle) {
                // The home-screen widgets, offered from here (the phone's launcher's own "add" sheet does the placing); the desktop's tray icon.
                host.WidgetsFold()
            }
        },
        EuSettingsGroup(
            "kept", "What is kept", "Weather history, your other devices, what leaves this ${host.device}.", Icons.Outlined.Inventory2,
            listOf(
                EuSetting("Weather history", "lived through record eumeter forget hours"),
            ) + (if (carrier) listOf(EuSetting("Your other devices", "carry places eusync")) else emptyList()) + listOf(
                EuSetting(leaves, "privacy coordinates location Open-Meteo RainViewer network data"),
            ),
        ) {
            EuSettingAnchor("Weather history") {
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
                        (if (host.background) "While this is on, euweather records in the background about every six hours, whether or not you open it. "
                        else "While this is on, euweather records while it is open, and from what it fetches. ") +
                        "Days it missed are filled in from the service's recent past when it can, up to about three months back. " +
                        "Those are for the spot " + (if (forHere) "Here" else "the place") + " is at now. A later reading of the same hour replaces it. " +
                        "Kept on this ${host.device} only; no coordinates are written to the history.")
                    // The one switch that reads the location with the app closed (the phone only).
                    if (keeping && forHere && store.hereFollows) host.HistoryFollow(store)
                    if (keeping) {
                        val eumeter = remember { host.eumeterPresent() }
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
                            // what loses data is a red text button, never a tonal one (docs/FAMILY_UI.md §10)
                            TextButton(onClick = { store.clearHistory(); store.useKeepingHistory(false); forgetting = false }) {
                                EuLabel("Forget", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
            EuSettingAnchor("Your other devices") {
                if (carrier) {
                    var carrying by remember { mutableStateOf(store.carrying) }
                    Fold("Your other devices", if (carrying) "Places carried" else "Off", key = "more-carry") {
                        SwitchRow("Carry places with eusync", carrying) { store.useCarrying(it); carrying = it }
                        Note("Your saved places (not \"here\") kept also in a folder eusync carries, so a place added, renamed or removed on one device shows on the others. Nothing else of euweather goes; eusync decides where it is carried.")
                    }
                }
            }
            EuSettingAnchor(leaves) {
                Fold("What leaves this ${host.device}", "Only the shown place's coordinates, rounded to about a kilometre", key = "more-data") {
                    SelectionContainer {
                        Text(
                            "The forecast comes from Open-Meteo (open-meteo.com), which serves the open weather models of national " +
                                "weather services, under CC BY 4.0. There is no account and no key.\n\n" +
                                "euweather sends it one thing: the coordinates of the place shown, rounded to two decimals. " +
                                (if (host.canLocate) "Your location is read only once you have tapped Use my location and allowed it; from then on it is read when euweather " +
                                    "is opened, so that “Here” is where the phone is. What you ask to be told is worked out on this " +
                                    "phone; with nothing to tell and no widget placed, euweather fetches only while it is open. "
                                else "This ${host.device}'s location is never read: places are found by name. What you ask to be told is worked out on this " +
                                    "${host.device}, and euweather fetches only while it is open. ") +
                                "Radar (a place's Radar fold, or the ${if (host.hasMap) "map" else "Radar page"}) asks RainViewer for the radar tiles round the place: each tile is about 200 km across, so it learns no finer position than that. " +
                                (if (host.hasMap) "The map asks its tile services for the tiles in view, as any map does. " else "") +
                                "Measuring the models against a thermometer " +
                                "— only if you ask for it — sends aviationweather.gov a box about 150 km across around the place.\n\n" +
                                "Where each figure comes from is under Source, on every view.",
                            Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
    )
    CompositionLocalProvider(LocalFoldReveal provides pages.focus) {
        EuSettingsPages(groups, pages, onDone)
    }

    // A condition is something the person wrote: it never goes without an ask.
    removing?.let { c ->
        EuConfirm(
            title = if (c.name.isBlank()) "Remove this condition?" else "Remove “${c.name}”?",
            text = "Its limits go with it; nothing else changes.",
            confirm = "Remove", destructive = true,
            onConfirm = { store.removeCondition(c.id); removing = null; host.arm() },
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
internal fun SwitchRow(title: String, on: Boolean, set: (Boolean) -> Unit) {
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
    // What is typed outlives the app being ended in the background (rememberSaveable), keyed by the condition.
    val was = listOf(c.name, shown(c.tempMin?.let(units::tempValue)), shown(c.tempMax?.let(units::tempValue)), c.dry.toString(), shown(c.windMax?.let(units::windValue)), c.daylight.toString(), if (c.minHours > 1) c.minHours.toString() else "", c.notify.toString())
    var name by rememberSaveable(c.id) { mutableStateOf(was[0]) }
    var min by rememberSaveable(c.id) { mutableStateOf(was[1]) }
    var max by rememberSaveable(c.id) { mutableStateOf(was[2]) }
    var dry by rememberSaveable(c.id) { mutableStateOf(c.dry) }
    var wind by rememberSaveable(c.id) { mutableStateOf(was[4]) }
    var daylight by rememberSaveable(c.id) { mutableStateOf(c.daylight) }
    var hours by rememberSaveable(c.id) { mutableStateOf(was[6]) }
    var notify by rememberSaveable(c.id) { mutableStateOf(c.notify) }
    fun num(s: String): Float? = s.trim().replace(',', '.').replace('−', '-').toFloatOrNull()
    // Back with something changed ASKS (the family's rule: work is never dropped silently); unchanged, it just leaves.
    val changed = listOf(name, min, max, dry.toString(), wind, daylight.toString(), hours, notify.toString()) != was
    var leaving by remember { mutableStateOf(false) }
    val leave = { if (changed) leaving = true else onCancel() }
    BackHandler(onBack = leave)
    if (leaving) EuConfirm(
        title = "Leave without saving?", text = "What you changed here is dropped.",
        confirm = "Leave", dismiss = "Keep editing", onConfirm = { leaving = false; onCancel() }, onDismiss = { leaving = false },
    )
    // A limit that is not a number is SAID, not silently saved as "no limit".
    val bad = listOfNotNull(
        "From".takeIf { min.isNotBlank() && num(min) == null }, "Up to".takeIf { max.isNotBlank() && num(max) == null },
        "Wind under".takeIf { wind.isNotBlank() && num(wind) == null }, "Shortest window".takeIf { hours.isNotBlank() && hours.trim().toIntOrNull() == null },
    )

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        // Back leaves without saving (as the Back key does); Save is the bar's one action.
        Header(if (isNew) "New: look out for" else "Look out for", leave) {
            FilledTonalButton(
                enabled = name.isNotBlank() && bad.isEmpty(),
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
        // Why Save is greyed, in words: it was a dead button with no reason given.
        if (name.isBlank()) Note("Give it a name to save it (say, “Run”).")
        if (bad.isNotEmpty()) Text("Not a number: ${bad.joinToString(", ")}. Leave a limit empty for none.", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        com.eumeter.look.EuOutlinedTextField(name, { name = it }, field, singleLine = true, label = { EuLabel("Name") })
        Row {
            // Plain text keyboards: a number pad has no minus, and frost has.
            com.eumeter.look.EuOutlinedTextField(min, { min = it }, Modifier.weight(1f).padding(start = 8.dp, end = 4.dp, top = 4.dp), singleLine = true, label = { Text("From ${units.temp.label}") })
            com.eumeter.look.EuOutlinedTextField(max, { max = it }, Modifier.weight(1f).padding(start = 4.dp, end = 8.dp, top = 4.dp), singleLine = true, label = { Text("Up to ${units.temp.label}") })
        }
        SwitchRow("Dry", dry) { dry = it }

        Section("More")
        com.eumeter.look.EuOutlinedTextField(
            wind, { wind = it }, field, singleLine = true, label = { Text("Wind under (${units.wind.label})") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        SwitchRow("Daylight only", daylight) { daylight = it }
        com.eumeter.look.EuOutlinedTextField(
            hours, { hours = it }, field, singleLine = true, label = { Text("Shortest window (hours)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        SwitchRow("Notify me when it begins", notify) { notify = it }
        Spacer(Modifier.height(24.dp))
    }
}
