package com.eumeter.euweather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun Header(title: String, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = onDone) { Text("Done") }
    }
}

@Composable
internal fun Section(title: String) {
    Text(title, Modifier.padding(start = 8.dp, top = 20.dp, bottom = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}

/**
 * PLACES: the saved ones (in the order they were added — never A–Z), a
 * search by name, and "Use my location". A search is sent only when asked
 * for (Search / the keyboard's search key), never per keystroke: half-typed
 * names are nobody's business and the geocoder is a shared, free service.
 */
@Composable
fun PlacesScreen(store: Store, onDone: () -> Unit) {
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
        onFound = { lat, lon -> store.add(Place("Here", "", roundCoord(lat), roundCoord(lon), here = true)); onDone() },
        onFail = { note = it },
    )

    // Each saved place's weather, for the list: what is kept, at once; then
    // anything older than an hour renewed, one place at a time.
    var glance by remember { mutableStateOf<Map<String, Forecast>>(emptyMap()) }
    var arranging by remember { mutableStateOf(false) }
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
    val cool = if (LocalDark.current) Color(0xFF6FA8FF) else Color(0xFF2F5FB3)

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Places", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (store.places.isNotEmpty()) TextButton(onClick = { arranging = !arranging }) { Text(if (arranging) "Finish" else "Arrange") }
            TextButton(onClick = onDone) { Text("Done") }
        }

        for ((n, p) in store.places.withIndex()) {
            val chosen = p.key == store.selected?.key
            val f = glance[p.key]
            val nowF = f?.indexAt(System.currentTimeMillis()) ?: Float.NaN
            Row(
                Modifier.fillMaxWidth().clickable { store.select(p); onDone() }.heightIn(min = 60.dp).padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (f != null && !nowF.isNaN()) SkyGlyph(skyOf(f.hourly.code[nowF.toInt()]), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary, cool, Modifier.size(32.dp))
                else Spacer(Modifier.size(32.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(p.name, style = MaterialTheme.typography.bodyLarge, color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    // Today's range where known; else where the place is.
                    val today = f?.takeIf { !nowF.isNaN() }?.let { fc -> fc.days.firstOrNull { it.date == fc.hourly.time[nowF.toInt()].toLocalDate() } }
                    val under = listOfNotNull(
                        today?.takeIf { !it.min.isNaN() && !it.max.isNaN() }?.let { "${store.units.temp(it.min)} to ${store.units.temp(it.max)}" },
                        p.detail.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    if (under.isNotBlank()) Text(under, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (arranging) {
                    TextButton(onClick = { store.moveUp(p) }, enabled = n > 0) { Text("Up") }
                    TextButton(onClick = { store.remove(p) }) { Text("Remove") }
                } else if (f != null && !nowF.isNaN()) {
                    Text(store.units.temp(f.hourly.temp.at(nowF)), Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        if (store.places.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 8.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                label = { Text("Town or city") }, modifier = Modifier.weight(1f).padding(start = 8.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
            )
            TextButton(onClick = { search() }, enabled = query.trim().length >= 2 && !searching) { Text(if (searching) "…" else "Search") }
        }
        results?.let { found ->
            if (found.isEmpty()) Text("No place by that name.", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (p in found) Column(
                Modifier.fillMaxWidth().clickable { store.add(p); onDone() }.heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(p.name, style = MaterialTheme.typography.bodyLarge)
                if (p.detail.isNotBlank()) Text(p.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        TextButton(onClick = { note = null; locate() }, modifier = Modifier.padding(top = 4.dp)) { Text("Use my location") }
        note?.let { Text(it, Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * MORE: how the forecast is shown and where it comes from — the settings,
 * each a fold headed by what it is set to now, so the closed list reads as
 * the current state. (What the data SAYS — climate, the models' scores,
 * around, source — is in folds on the weather screen itself.)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoreScreen(store: Store, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var editing by remember { mutableStateOf<Condition?>(null) }
    var removing by remember { mutableStateOf<Condition?>(null) }
    // Bumped when the notification permission is answered, to re-read it.
    var asked by remember { mutableStateOf(0) }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked++ }
    fun telling() {
        // The moment something is first asked to be told is the moment to ask for the means.
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        Refresher.arm(ctx)
    }

    editing?.let { c ->
        ConditionEditor(c, store.units, isNew = store.conditions.none { it.id == c.id }, onCancel = { editing = null }) { saved ->
            store.putCondition(saved); editing = null
            if (saved.notify) telling() else Refresher.arm(ctx)
        }
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Header("More", onDone)

        Fold("Lines on the graph", store.lines.sortedBy { it.ordinal }.joinToString(", ") { it.title }.ifBlank { "Temperature and rain only" }, key = "more-lines") {
            FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (l in Line.entries) FilterChip(selected = l in store.lines, onClick = { store.setLine(l, l !in store.lines) }, label = { Text(l.title) })
            }
            Note(
                "“How sure” draws where ECMWF's 51 ensemble runs lie around the forecast: the middle half, and nine in ten. " +
                    "“Air quality” is the European index from the Copernicus atmosphere models. Each is one more request beside the forecast, only while it is on.",
            )
        }

        // WHOSE forecast this is — said plainly, and the person's to choose.
        Fold("Forecast from", store.source?.title ?: "Best match of models", key = "more-source") {
            FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = store.source == null, onClick = { store.useSource(null) }, label = { Text("Best match") })
                for (m in Model.entries) FilterChip(selected = store.source == m, onClick = { store.useSource(m) }, label = { Text(m.title) })
            }
            Note(store.source?.about ?: BEST_MATCH_ABOUT)
            Note("Which has been closest at your place is measured under “Which model does best here” on the weather screen.")
        }

        Fold("Compare models", store.models.sortedBy { it.ordinal }.joinToString(", ") { it.title }.ifBlank { "None drawn" }, key = "more-compare") {
            FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in Model.entries) FilterChip(selected = m in store.models, onClick = { store.useModel(m, m !in store.models) }, label = { Text(m.title) })
            }
            Note("Each model's temperature is drawn over the forecast. Where they agree the forecast is firm; where they fan out it is not.")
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
                TextButton(onClick = { removing = c }) { Text("Remove") }
            }
            TextButton(onClick = { editing = Condition(java.util.UUID.randomUUID().toString(), "") }) { Text("New condition") }
            if (store.conditions.isEmpty()) Note("Say, a run: 8–18°, dry, wind under 20. The graph marks the hours it holds, and the days name its windows.")
        }

        val telling = listOfNotNull(if (store.tellRain) "rain within two hours" else null, if (store.tellFrost) "frost tonight" else null) + store.conditions.filter { it.notify }.map { it.name }
        Fold("Tell me", telling.joinToString(", ").replaceFirstChar { it.uppercase() }.ifBlank { "Nothing" }, key = "more-tell") {
            store.selected?.let { Note("About ${it.name}, the place shown. Worked out on this phone from the forecast it already has.") }
            SwitchRow("Rain within two hours", store.tellRain) { store.useTellRain(it); if (it) telling() else Refresher.arm(ctx) }
            SwitchRow("Frost tonight", store.tellFrost) { store.useTellFrost(it); if (it) telling() else Refresher.arm(ctx) }
            val blocked = remember(asked, store.anyTelling) {
                store.anyTelling && !ctx.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()
            }
            if (blocked) Note("Notifications are off for euweather in the phone's settings, so nothing can be told yet.")
            Note("A condition tells you when one of its windows opens — switch that on in the condition itself.")
        }

        val u = store.units
        Fold("Units", "${u.temp.label} · ${u.wind.label} · ${u.rain.label}", key = "more-units") {
            FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (t in TempUnit.entries) FilterChip(selected = u.temp == t, onClick = { store.useUnits(u.copy(temp = t)) }, label = { Text(t.label) })
            }
            FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (w in WindUnit.entries) FilterChip(selected = u.wind == w, onClick = { store.useUnits(u.copy(wind = w)) }, label = { Text(w.label) })
            }
            FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in RainUnit.entries) FilterChip(selected = u.rain == r, onClick = { store.useUnits(u.copy(rain = r)) }, label = { Text(r.label) })
            }
        }

        // The home-screen widget, offered from here: the launcher's own "add" sheet does the placing.
        val widgets = remember { android.appwidget.AppWidgetManager.getInstance(ctx) }
        if (widgets != null && widgets.isRequestPinAppWidgetSupported) Fold("Widget", "The temperature and what is coming, on a home screen", key = "more-widget") {
            Note("Place, temperature and the one sentence; made taller, it adds the next day as a graph. While one is placed, the forecast is renewed about hourly.")
            TextButton(onClick = { runCatching { widgets.requestPinAppWidget(android.content.ComponentName(ctx, WeatherWidget::class.java), null, null) } }) { Text("Add to the home screen") }
        }

        Fold("Appearance", store.theme.label, key = "more-theme") {
            FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (t in ThemeMode.entries) FilterChip(selected = store.theme == t, onClick = { store.useTheme(t) }, label = { Text(t.label) })
            }
        }

        Fold("What leaves this phone", "Only the shown place's coordinates, rounded to about a kilometre", key = "more-data") {
            SelectionContainer {
                Text(
                    "The forecast comes from Open-Meteo (open-meteo.com), which serves the open weather models of national " +
                        "weather services, under CC BY 4.0. There is no account and no key.\n\n" +
                        "euweather sends it one thing: the coordinates of the place shown, rounded to two decimals. " +
                        "Your location is read only when you tap Use my location. What you ask to be told is worked out on this " +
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
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${c.name.ifBlank { "this condition" }}?") },
            confirmButton = { TextButton(onClick = { store.removeCondition(c.id); removing = null; Refresher.arm(ctx) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep") } },
        )
    }
}

@Composable
private fun LinkRow(title: String, about: String, go: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = go).heightIn(min = 60.dp).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun Note(text: String) {
    Text(text, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SwitchRow(title: String, on: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { set(!on) }.heightIn(min = 52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = on, onCheckedChange = set)
    }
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
        Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (isNew) "New condition" else "Condition", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text("Cancel") }
            TextButton(
                enabled = name.isNotBlank(),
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
            ) { Text("Save") }
        }
        val field = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
        OutlinedTextField(name, { name = it }, field, singleLine = true, label = { Text("Name") })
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
private fun rememberLocate(onFound: (Double, Double) -> Unit, onFail: (String) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) locate(ctx, onFound, onFail) else onFail("Location wasn't allowed.")
    }
    return {
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) locate(ctx, onFound, onFail)
        else ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}

@SuppressLint("MissingPermission")
private fun locate(ctx: Context, onFound: (Double, Double) -> Unit, onFail: (String) -> Unit) {
    val lm = ctx.getSystemService(LocationManager::class.java) ?: return onFail("This phone has no location service.")
    val providers = runCatching { lm.getProviders(true) }.getOrDefault(emptyList())
    val last: Location? = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
    // Weather doesn't move with a street: a fix from the last two hours will do.
    if (last != null && System.currentTimeMillis() - last.time < 2 * 3_600_000L) return onFound(last.latitude, last.longitude)
    val provider = listOf(LocationManager.NETWORK_PROVIDER, "fused", LocationManager.GPS_PROVIDER).firstOrNull { it in providers }
    if (provider == null) return if (last != null) onFound(last.latitude, last.longitude) else onFail("Location is switched off.")
    val gaveUp = { if (last != null) onFound(last.latitude, last.longitude) else onFail("Couldn't find where you are.") }
    runCatching {
        if (Build.VERSION.SDK_INT >= 30) {
            lm.getCurrentLocation(provider, null, ctx.mainExecutor) { loc -> if (loc != null) onFound(loc.latitude, loc.longitude) else gaveUp() }
        } else {
            @Suppress("DEPRECATION")
            lm.requestSingleUpdate(provider, { loc -> onFound(loc.latitude, loc.longitude) }, Looper.getMainLooper())
        }
    }.onFailure { gaveUp() }
}
