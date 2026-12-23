package com.eumeter.euweather

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.euweather.core.ALERT_FROST
import com.eumeter.euweather.core.ALERT_RAIN
import com.eumeter.euweather.core.Alert
import com.eumeter.euweather.core.Condition
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.ModelRun
import com.eumeter.euweather.core.parseModels
import com.eumeter.euweather.core.Line
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.RainUnit
import com.eumeter.euweather.core.TempUnit
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.WindUnit
import com.eumeter.euweather.core.parseForecast
import com.eumeter.look.EuThemeChoice
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime

/**
 * The few settings calls the store makes — SharedPreferences' own shape, so
 * the phone hands its preferences over as they are (PhoneHost.kt) and the
 * desktop keeps the same keys in a properties file (euweather-desktop).
 */
interface StorePrefs {
    fun getString(key: String, def: String?): String?
    fun getStringSet(key: String, def: Set<String>?): Set<String>?
    fun getInt(key: String, def: Int): Int
    fun getBoolean(key: String, def: Boolean): Boolean
    fun edit(): Editor

    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putStringSet(key: String, value: Set<String>?): Editor
        fun putInt(key: String, value: Int): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun apply()
    }
}

/**
 * WHERE A STORE KEEPS THINGS on its platform: the settings, the folder of
 * kept answers and history (the phone's files/, the desktop's
 * ~/.local/share/euweather), the carry folder eusync carries and its switch,
 * and the refresh to re-arm when what is kept changes.
 */
interface StoreEnv {
    val prefs: StorePrefs
    val dir: File
    val carryRoot: File
    var carryEnabled: Boolean
    /** The refresh while closed (the phone's Refresher.arm); nothing on the desktop. */
    fun arm()
}

/**
 * What euweather keeps, all of it on this device: the saved places, which
 * lines and units are on (the preferences), and the LAST forecast per
 * place as the service sent it (a file each) — so the app opens on
 * something at once and still reads with no connection.
 */
class Store(
    private val env: StoreEnv,
    /** A REAL region where there is one (the phone's SIM or network country), never the language setting; null = none. */
    private val region: java.util.Locale? = null,
    /** The device's time zone, for units before any place has a forecast (tests give their own). */
    private val systemZone: () -> String? = { runCatching { java.time.ZoneId.systemDefault().id }.getOrNull() },
) {
    private val prefs = env.prefs

    var places by mutableStateOf(loadPlaces()); private set
    var selectedKey by mutableStateOf(prefs.getString("selected", null)); private set
    var lines by mutableStateOf(
        prefs.getStringSet("lines", emptySet()).orEmpty().mapNotNull { k -> Line.entries.firstOrNull { it.key == k } }.toSet(),
    ); private set
    /**
     * How figures are shown. Until the person CHOOSES them (Settings › Units;
     * [unitsChosen]) they are worked out from where the weather is about
     * ([autoUnits]): a real region (the phone's SIM), else the home place's
     * time zone (Open-Meteo gives it with every forecast), else the device's
     * time zone, else metric — °F, mph and inches only for places in the
     * United States and the few others that use them. NEVER from the
     * language: en_US is most Linux desktops' default wherever they are
     * (Jim, in Germany, was given °F on 2026-11-27). Units written before
     * the choice was recorded count as worked out, so such a store is put
     * right at its next start.
     */
    var units by mutableStateOf(
        Units(
            TempUnit.entries.firstOrNull { it.key == prefs.getString("temp", null) } ?: TempUnit.C,
            WindUnit.entries.firstOrNull { it.key == prefs.getString("wind", null) } ?: WindUnit.KMH,
            RainUnit.entries.firstOrNull { it.key == prefs.getString("rain", null) } ?: RainUnit.MM,
        ),
    ); private set

    /** The person chose the units (any change in Settings); until then they follow the place ([followPlace]). */
    var unitsChosen by mutableStateOf(prefs.getBoolean("units_chosen", false)); private set

    /**
     * Times as 14:05 or 2:05 pm: as the device does ("system", the default),
     * or the person's own choice whatever the device says (Settings › Units).
     */
    var clock by mutableStateOf(ClockMode.entries.firstOrNull { it.key == prefs.getString("clock", null) } ?: ClockMode.SYSTEM); private set
    fun useClock(c: ClockMode) { clock = c; prefs.edit().putString("clock", c.key).apply() }

    /** Is the 24-hour clock wanted, given what the device itself uses ([system])? */
    fun h24(system: Boolean): Boolean = when (clock) { ClockMode.SYSTEM -> system; ClockMode.H24 -> true; ClockMode.H12 -> false }

    /**
     * Dark, Light or As the device: the family's one choice (eu-look [EuThemeChoice], docs/FAMILY_UI.md §19),
     * kept by euweather itself under "theme". The words kept are the ones euweather's own control wrote
     * until 2026-12-22 ("dark", "light", "system"), so a choice made then is the choice now; nothing kept,
     * or a word that is none of the three, is Dark.
     */
    var theme by mutableStateOf(EuThemeChoice.of(prefs.getString("theme", null))); private set

    fun useTheme(t: EuThemeChoice) { theme = t; prefs.edit().putString("theme", t.key).apply() }

    /** The last exploration on Explore › Data (places, days, plot) — it opens as it was left. */
    var exploration by mutableStateOf(com.eumeter.euweather.core.Exploration.parse(prefs.getString("exploration", null))); private set

    fun useExploration(e: com.eumeter.euweather.core.Exploration) { exploration = e; prefs.edit().putString("exploration", e.toJson()).apply() }

    /**
     * WHEN, in Explore (core/Visit.kt): the days of the year a visit is weighed for; null = the whole year, as
     * Explore always was. Kept as left, like the exploration.
     */
    var visit by mutableStateOf(com.eumeter.euweather.core.Window.parse(prefs.getString("visit_window", null))?.takeIf { !it.wholeYear }); private set

    fun useVisit(w: com.eumeter.euweather.core.Window?) { val v = w?.takeIf { !it.wholeYear }; visit = v; prefs.edit().putString("visit_window", v?.code).apply() }

    /** The one model the forecast is taken from; null = the service's best match (More › Forecast from). */
    var source by mutableStateOf(Model.entries.firstOrNull { it.id == prefs.getString("source", null) }); private set

    fun useSource(m: Model?) { source = m; prefs.edit().putString("source", m?.id).apply() }

    /** Moves [p] one up the list — the order is the person's, never A–Z. */
    fun moveUp(p: Place) {
        val i = places.indexOf(p)
        // "Here" keeps the first page: nothing moves above it, and it does not move.
        if (i <= 0 || p.here || places[i - 1].here) return
        places = places.toMutableList().apply { add(i - 1, removeAt(i)) }
        savePlaces()
    }

    /** Moves the place at [from] to [to] (a drag in Places) — the person's order; "Here" keeps the first page. */
    fun move(from: Int, to: Int) {
        val next = com.eumeter.euweather.core.movedWithin(places, from, to) { it.here }
        if (next == places) return
        places = next
        savePlaces()
    }

    /** How many hours the forecast graph spans (its slider); the next two days until changed. */
    var graphSpan by mutableStateOf(prefs.getInt("graph_span", com.eumeter.euweather.core.GRAPH_SPAN_DEFAULT)); private set
    fun useGraphSpan(hours: Int) { graphSpan = hours; prefs.edit().putInt("graph_span", hours).apply() }

    /**
     * HOW A PLACE'S PAGE IS ARRANGED (Jim, 2026-11-22: "a default grid arrangement by default but let users
     * customise"): which tiles are on it and where ([com.eumeter.euweather.core.Arrangement]), on this device.
     *
     * ONE ARRANGEMENT FOR EVERY PLACE ([arrangement], kept as `page_arrangement`; nothing is kept while it is
     * the suggested one) — unless the person gave a page ITS OWN (Jim: "ideally users choose if same for all
     * places or per place"). Those are kept BY PAGE, under the page's lasting id ([Place.page]):
     * [ownArrangements] (`page_arrangements`, a JSON object: page id → cells), and [ownPages]
     * (`page_arrangement_own`), the pages that are using theirs now. A page switched back to "every place"
     * leaves [ownPages] and keeps its entry: nothing arranged is thrown away by a choice, and choosing "only
     * this place" again comes back to it.
     *
     * Keyed by the PAGE, never by the city or the spot: today a place is one page, but nothing here assumes
     * so — a second page of the same city (Jim: "could even have two pages of same city with different
     * elements") would be one more page id with its own entry.
     */
    var arrangement by mutableStateOf(com.eumeter.euweather.core.Arrangement.decode(prefs.getString("page_arrangement", null))); private set
    var ownArrangements: Map<String, Map<String, com.eumeter.ui.filesmanager.FolderLayout.Cell>> by mutableStateOf(loadOwnArrangements()); private set
    var ownPages: Set<String> by mutableStateOf(prefs.getStringSet("page_arrangement_own", emptySet()).orEmpty().toSet()); private set

    /** Is [page] arranged its own way (true), or as every place is? */
    fun hasOwnArrangement(page: String): Boolean = page in ownPages && page in ownArrangements

    /** How [page] is arranged: its own way if it has been given one, else as every place. */
    fun arrangementOf(page: String): Map<String, com.eumeter.ui.filesmanager.FolderLayout.Cell> =
        if (page in ownPages) ownArrangements[page] ?: arrangement else arrangement

    /**
     * [page] arranged its own way ([own]) or as every place. The first time, its own begins as a copy of the
     * arrangement for every place (so nothing moves at the moment of choosing); after that its own is kept
     * through any number of changes of mind.
     */
    fun useOwnArrangement(page: String, own: Boolean) {
        if (own == hasOwnArrangement(page)) return
        if (own && page !in ownArrangements) { ownArrangements = ownArrangements + (page to arrangement); saveOwnArrangements() }
        ownPages = if (own) ownPages + page else ownPages - page
        prefs.edit().putStringSet("page_arrangement_own", ownPages.takeIf { it.isNotEmpty() }).apply()
    }

    /** Keeps [cells] as the arrangement for every place — or, with [page], as that page's own. */
    fun arrange(cells: Map<String, com.eumeter.ui.filesmanager.FolderLayout.Cell>, page: String? = null) {
        val sound = com.eumeter.euweather.core.Arrangement.normal(cells)
        if (page == null) {
            arrangement = sound
            prefs.edit().putString("page_arrangement", com.eumeter.euweather.core.Arrangement.encode(arrangement)).apply()
        } else {
            ownArrangements = ownArrangements + (page to sound)
            saveOwnArrangements()
        }
    }

    /**
     * A page that is gone takes its own arrangement with it — and its tiles on the other pages (a tile shows one
     * place: core/Arrangement.kt), wherever they stand; what stood under them closes up.
     */
    private fun forgetArrangement(page: String) {
        if (page in ownArrangements) { ownArrangements = ownArrangements - page; saveOwnArrangements() }
        if (page in ownPages) { ownPages = ownPages - page; prefs.edit().putStringSet("page_arrangement_own", ownPages.takeIf { it.isNotEmpty() }).apply() }
        val every = com.eumeter.euweather.core.Arrangement.withoutPlace(arrangement, page)
        if (every != arrangement) arrange(every)
        val owns = ownArrangements.mapValues { (_, c) -> com.eumeter.euweather.core.Arrangement.withoutPlace(c, page) }
        if (owns != ownArrangements) { ownArrangements = owns; saveOwnArrangements() }
    }

    private fun loadOwnArrangements(): Map<String, Map<String, com.eumeter.ui.filesmanager.FolderLayout.Cell>> = runCatching {
        val o = JSONObject(prefs.getString("page_arrangements", null) ?: return@runCatching emptyMap())
        o.keys().asSequence().associateWith { com.eumeter.euweather.core.Arrangement.decode(o.optString(it)) }
    }.getOrDefault(emptyMap())

    private fun saveOwnArrangements() {
        // a page's own arrangement is always written, the suggested one as "" (read back as the suggestion, whatever that is by then)
        val o = JSONObject()
        for ((page, cells) in ownArrangements) o.put(page, com.eumeter.euweather.core.Arrangement.encode(cells) ?: "")
        prefs.edit().putString("page_arrangements", if (ownArrangements.isEmpty()) null else o.toString()).apply()
    }

    /**
     * The models drawn over the forecast: ALL of them, by default (Jim,
     * 2026-11-17) — one request beside each fresh forecast. A model with
     * nothing for a place simply has no line there.
     */
    val models: Set<Model> get() = Model.entries.toSet()

    /** The models whose lines are put away (the chips under the graph). */
    var hiddenModels by mutableStateOf(
        prefs.getStringSet("models_hidden", emptySet()).orEmpty().mapNotNull { k -> Model.entries.firstOrNull { it.id == k } }.toSet(),
    ); private set

    /**
     * THE ORDER OF THE CHIPS under the graph (Jim, 2026-11-23: "should be able to customize their order"): the
     * lines' and the models', each the person's own, on this device (`line_order`, `model_order`; nothing is
     * kept while it is the app's order). Changed by dragging, in the list the tile's gear opens while arranging.
     */
    var lineOrder: List<Line> by mutableStateOf(com.eumeter.euweather.core.orderOf(prefs.getString("line_order", null), Line.entries) { it.key }); private set
    var modelOrder: List<Model> by mutableStateOf(com.eumeter.euweather.core.orderOf(prefs.getString("model_order", null), Model.entries) { it.id }); private set

    fun moveLine(from: Int, to: Int) {
        lineOrder = com.eumeter.euweather.core.movedWithin(lineOrder, from, to) { false }
        prefs.edit().putString("line_order", com.eumeter.euweather.core.keptOrder(lineOrder, Line.entries) { it.key }).apply()
    }

    fun moveModel(from: Int, to: Int) {
        modelOrder = com.eumeter.euweather.core.movedWithin(modelOrder, from, to) { false }
        prefs.edit().putString("model_order", com.eumeter.euweather.core.keptOrder(modelOrder, Model.entries) { it.id }).apply()
    }

    fun hideModel(m: Model, hidden: Boolean) {
        hiddenModels = if (hidden) hiddenModels + m else hiddenModels - m
        prefs.edit().putStringSet("models_hidden", hiddenModels.map { it.id }.toSet()).apply()
    }

    /** Every other model's line at once: all drawn, or all put away (the gear's switch). */
    fun showModels(on: Boolean) {
        hiddenModels = if (on) emptySet() else Model.entries.toSet()
        prefs.edit().putStringSet("models_hidden", hiddenModels.map { it.id }.toSet()).apply()
    }

    /** Your conditions, in the order they were made. */
    var conditions by mutableStateOf(
        runCatching {
            val a = JSONArray(prefs.getString("conditions", "[]"))
            (0 until a.length()).map { Condition.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList()),
    ); private set

    var tellRain by mutableStateOf(prefs.getBoolean("tell_rain", false)); private set
    var tellFrost by mutableStateOf(prefs.getBoolean("tell_frost", false)); private set

    /** Is there anything to tell unasked? (Decides whether a background refresh runs at all.) */
    val anyTelling: Boolean get() = tellRain || tellFrost || conditions.any { it.notify }

    val selected: Place? get() = places.firstOrNull { it.key == selectedKey } ?: places.firstOrNull()

    /**
     * HOME: the one place the widgets and the notices are about — chosen in
     * Places, and no longer whichever page was last looked at (2026-11-22:
     * a glance at another city moved the widget and the rain warning there).
     * Kept as the place's [Place.page]. Until one is chosen — every store
     * from before this, too — it is "Here" where there is one, else the first
     * place in the person's order; a chosen home that is removed falls back
     * to the same rule.
     */
    var homePage by mutableStateOf(prefs.getString("home", null)); private set
    val home: Place? get() = places.firstOrNull { it.page == homePage } ?: places.firstOrNull { it.here } ?: places.firstOrNull()
    fun useHome(p: Place) {
        homePage = p.page; prefs.edit().putString("home", p.page).apply()
        followPlace()
        // the widgets and the refresh are about another place now
        env.arm()
    }

    fun select(p: Place) { selectedKey = p.key; prefs.edit().putString("selected", p.key).apply() }

    // ── QUICK SEARCH (Jim, 2026-11-26: "search up a place without it getting added to list"). A place found
    // that way is LOOKED AT, never saved: its full page is shown in place of the pages until Back, and only
    // "Save" makes it one of [places]. What was fetched for it meanwhile goes when it is left ([forgetUnsaved]).

    /** The places last looked at by quick search, newest first (only on this device; Clear empties it). */
    var recentFinds by mutableStateOf(readFinds()); private set

    /** [p] was looked at: first in [recentFinds], once, at most [FINDS_KEPT] kept. */
    fun noteFound(p: Place) {
        recentFinds = (listOf(p.copy(here = false)) + recentFinds.filterNot { it.key == p.key }).take(FINDS_KEPT)
        saveFinds()
    }

    fun clearFinds() { recentFinds = emptyList(); saveFinds() }

    /** Is [p] one of the saved pages (Here included)? Then a quick search goes to that page instead of a look. */
    fun savedAt(p: Place): Place? = places.firstOrNull { it.key == p.key && !it.here } ?: places.firstOrNull { it.key == p.key }

    /**
     * Everything kept for a place that was only looked at (its forecast, its models, a climate fetched from
     * its page), once it is left unsaved — unless a page is on the same spot, or Explore compares it.
     */
    fun forgetUnsaved(p: Place) {
        if (places.any { it.key == p.key } || exploration.places.any { it.key == p.key }) return
        env.dir.listFiles()?.filter { it.name.contains("_${p.key}") }?.forEach { it.delete() }
    }

    /**
     * May the first page offer "Use my location"? Only while the person has never decided: no "Here" yet,
     * never removed it, and never turned the ask down ([declineLocation]). Never asked again after that.
     */
    val locationUndecided: Boolean get() = places.none { it.here } && hereFollows && !prefs.getBoolean("location_declined", false)

    /** The location was asked for and not given: the first page stops offering it (Add a place still does). */
    fun declineLocation() { prefs.edit().putBoolean("location_declined", true).apply() }

    private fun readFinds(): List<Place> = runCatching {
        val a = JSONArray(prefs.getString("quick_finds", null) ?: return@runCatching emptyList())
        (0 until a.length()).map { i -> val o = a.getJSONObject(i); Place(o.getString("name"), o.optString("detail"), o.getDouble("lat"), o.getDouble("lon")) }
    }.getOrDefault(emptyList())

    private fun saveFinds() {
        val a = JSONArray()
        for (p in recentFinds) a.put(JSONObject().put("name", p.name).put("detail", p.detail).put("lat", p.lat).put("lon", p.lon))
        prefs.edit().putString("quick_finds", if (recentFinds.isEmpty()) null else a.toString()).apply()
    }

    /** Adds (or re-finds) [p] and makes it the place shown. Order = the order added; "here" is always first. */
    fun add(p: Place) {
        if (p.here) { moveHere(p.lat, p.lon, asked = true); places.firstOrNull { it.here }?.let(::select); return }
        // The same spot twice is one place. A saved place on the spot "here" is at just now stays apart from it.
        if (places.none { it.key == p.key && !it.here }) { places = places + p; savePlaces() }
        select(places.first { it.key == p.key && !it.here })
        followPlace()
    }

    /**
     * "HERE" is ONE place that moves with the phone, and the FIRST page:
     * puts it at ([lat], [lon]) (already rounded), making it if there is
     * none. What was kept for the spot it left goes — unless a saved place
     * is on that spot too. If "here" was the place shown, it still is.
     * [asked] = the person tapped for it just now (which also turns following back on).
     */
    fun moveHere(lat: Double, lon: Double, asked: Boolean = false): Place {
        if (asked) { hereFollows = true; prefs.edit().putBoolean("here_follows", true).apply() }
        val old = places.firstOrNull { it.here }
        val p = Place("Here", "", lat, lon, here = true)
        if (old?.key == p.key) return old
        if (old != null && places.none { !it.here && it.key == old.key }) env.dir.listFiles()?.filter { it.name.contains("_${old.key}") }?.forEach { it.delete() }
        val wasShown = old != null && selectedKey == old.key
        places = listOf(p) + places.filterNot { it.here }
        savePlaces()
        if (wasShown || selectedKey == null) select(p)
        return p
    }

    /**
     * Does "here" follow the phone when the app is opened? Yes from the moment
     * location is first used — until the person REMOVES "here" from Places:
     * a page taken away is not put back unasked. Using the location again
     * turns it back on.
     */
    var hereFollows by mutableStateOf(prefs.getBoolean("here_follows", true)); private set

    /**
     * The same switch turned by itself (eumeter's "What is recorded", docs/TRACKED.md):
     * off, "here" stays where it last was and stops following, the page kept; on, it
     * follows again the next time euweather is open.
     */
    fun useHereFollows(on: Boolean) { hereFollows = on; prefs.edit().putBoolean("here_follows", on).apply() }

    fun remove(p: Place) {
        if (p.here) { hereFollows = false; prefs.edit().putBoolean("here_follows", false).apply() }
        places = places.filterNot { it == p }
        // Everything kept for it: forecasts (one per source), models, field, past years — unless another page is on the same spot.
        if (places.none { it.key == p.key }) env.dir.listFiles()?.filter { it.name.contains("_${p.key}") }?.forEach { it.delete() }
        savePlaces()
        if (selectedKey == p.key) { selectedKey = places.firstOrNull()?.key; prefs.edit().putString("selected", selectedKey).apply() }
        // A home taken away is not silently another place for good: back to the rule (here, else the first).
        if (homePage == p.page) { homePage = null; prefs.edit().putString("home", null).apply() }
        if (places.none { it.page == p.page }) forgetArrangement(p.page)
    }

    fun setLine(line: Line, on: Boolean) {
        lines = if (on) lines + line else lines - line
        prefs.edit().putStringSet("lines", lines.map { it.key }.toSet()).apply()
    }

    /** From what chance of rain the day rows show it ([com.eumeter.euweather.core.DAY_CHANCE_CHOICES]; 0 = always). */
    var dayChanceFrom by mutableStateOf(
        prefs.getInt("day_chance_from", com.eumeter.euweather.core.DAY_CHANCE_DEFAULT)
            .takeIf { it in com.eumeter.euweather.core.DAY_CHANCE_CHOICES } ?: com.eumeter.euweather.core.DAY_CHANCE_DEFAULT,
    ); private set

    fun useDayChanceFrom(from: Int) {
        if (from !in com.eumeter.euweather.core.DAY_CHANCE_CHOICES) return
        dayChanceFrom = from; prefs.edit().putInt("day_chance_from", from).apply()
    }

    /** The person's choice (Settings › Units): kept as it is from now on, wherever the place. */
    fun useUnits(u: Units) {
        units = u; unitsChosen = true
        prefs.edit().putString("temp", u.temp.key).putString("wind", u.wind.key).putString("rain", u.rain.key).putBoolean("units_chosen", true).apply()
    }

    /** The units where the weather is about, as [units] says; [zone] = the home place's, when just fetched. */
    fun autoUnits(zone: String? = null): Units =
        region?.country?.takeIf { it.isNotBlank() }?.let { com.eumeter.euweather.core.unitsForCountry(it) }
            ?: com.eumeter.euweather.core.unitsForZone(zone ?: home?.let { keptZone(it) })
            ?: com.eumeter.euweather.core.unitsForZone(systemZone())
            ?: Units()

    /** Not chosen: the units follow the place now (at start, a new home, home's forecast kept). */
    fun followPlace(zone: String? = null) {
        if (unitsChosen) return
        val u = autoUnits(zone)
        if (u == units && prefs.getString("temp", null) != null) return
        units = u
        prefs.edit().putString("temp", u.temp.key).putString("wind", u.wind.key).putString("rain", u.rain.key).apply()
    }

    /** The time zone in [p]'s kept forecast ("Europe/Berlin"), read from the answer's head only; null = none kept. */
    private fun keptZone(p: Place): String? = runCatching {
        val f = cacheFile(p, source)
        if (!f.exists()) return null
        val head = f.reader().use { r -> val b = CharArray(4096); val n = r.read(b); if (n <= 0) "" else String(b, 0, n) }
        zoneIn(head)
    }.getOrNull()

    /** Adds a condition, or replaces the one with its id (keeping its place in the order). */
    fun putCondition(c: Condition) {
        conditions = if (conditions.any { it.id == c.id }) conditions.map { if (it.id == c.id) c else it } else conditions + c
        saveConditions()
    }

    fun removeCondition(id: String) { conditions = conditions.filterNot { it.id == id }; saveConditions() }

    private fun saveConditions() {
        val a = JSONArray()
        for (c in conditions) a.put(c.toJson())
        prefs.edit().putString("conditions", a.toString()).apply()
    }

    fun useTellRain(on: Boolean) { tellRain = on; prefs.edit().putBoolean("tell_rain", on).apply() }
    fun useTellFrost(on: Boolean) { tellFrost = on; prefs.edit().putBoolean("tell_frost", on).apply() }

    /**
     * Has this event been told already? Rain is the same rain if it starts
     * within three hours of the one last told — forecasts shuffle a shower's
     * start by an hour between runs, and that is not news.
     */
    fun told(a: Alert): Boolean = when (a.kind) {
        ALERT_RAIN -> prefs.getString("told_rain", null)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
            ?.let { last -> !a.at.isBefore(last.minusHours(3)) && !a.at.isAfter(last.plusHours(3)) } ?: false
        ALERT_FROST -> prefs.getString("told_frost", null) == a.key
        else -> a.key in prefs.getStringSet("told_condition", emptySet()).orEmpty()
    }

    fun markTold(a: Alert) {
        when (a.kind) {
            ALERT_RAIN -> prefs.edit().putString("told_rain", a.at.toString()).apply()
            ALERT_FROST -> prefs.edit().putString("told_frost", a.key).apply()
            else -> {
                val old = prefs.getStringSet("told_condition", emptySet()).orEmpty()
                prefs.edit().putStringSet("told_condition", (if (old.size > 60) emptySet() else old) + a.key).apply()
            }
        }
    }

    private fun modelsFile(p: Place) = File(env.dir, "models_${p.key}.json")

    /** The kept model comparison for [p] laid on [onto], and when it was fetched; null if none. Blocking. */
    fun cachedModels(p: Place, models: Set<Model>, onto: Forecast): Pair<List<ModelRun>, Long>? {
        val f = modelsFile(p)
        if (!f.exists()) return null
        return runCatching { parseModels(f.readText(), models, onto) to f.lastModified() }.getOrNull()
    }

    fun keepModels(p: Place, json: String) {
        val tmp = File(env.dir, "models_${p.key}.json.tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(modelsFile(p))) tmp.delete()
    }

    private fun cacheFile(p: Place, src: Model?) = File(env.dir, "forecast_${p.key}${src?.let { "_" + it.id }.orEmpty()}.json")

    /** The last forecast kept for [p], or null (none, or unreadable). Blocking. */
    fun cached(p: Place, src: Model? = source): Forecast? {
        val f = cacheFile(p, src)
        if (!f.exists()) return null
        return runCatching { parseForecast(f.readText(), f.lastModified(), src) }.getOrNull()
    }

    /** A kept file of another kind for [p] ("field_near", "climate_2016_2025"…), or null. */
    fun readKept(p: Place, kind: String): Pair<String, Long>? {
        val f = File(env.dir, "${kind}_${p.key}.json")
        return if (f.exists()) runCatching { f.readText() to f.lastModified() }.getOrNull() else null
    }

    fun keepAs(p: Place, kind: String, json: String) {
        val tmp = File(env.dir, "${kind}_${p.key}.json.tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(File(env.dir, "${kind}_${p.key}.json"))) tmp.delete()
    }

    /** Keeps the service's answer for [p]; written whole or not at all. Blocking. */
    fun keep(p: Place, json: String, src: Model? = source) {
        val tmp = File(cacheFile(p, src).path + ".tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(cacheFile(p, src))) tmp.delete()
        // home's forecast says where home is: units not chosen follow it
        if (p.page == home?.page) zoneIn(json.take(4096))?.let { followPlace(it) }
        if (keepingHistory && p.page == historyPlace?.page) runCatching { keepHistory(json, src) }
    }

    // ── THE WEATHER YOU LIVED THROUGH (core/History.kt). Two switches, both
    // off until the person turns them on (docs/INTEGRATION.md §10.6): keeping
    // it, and letting eumeter record it.
    var keepingHistory by mutableStateOf(prefs.getBoolean("history_keep", false)); private set
    var offeringHistory by mutableStateOf(prefs.getBoolean("history_offer", false)); private set
    fun useKeepingHistory(on: Boolean) {
        keepingHistory = on; prefs.edit().putBoolean("history_keep", on).apply()
        // the forecast already on hand counts at once
        if (on) historyPlace?.let { p -> runCatching { File(cacheFile(p, source).path).takeIf { it.exists() }?.readText()?.let { keepHistory(it, source) } } }
        // keeping it is a reason for the background refresh in itself (every few hours), and no longer one once off
        env.arm()
    }

    /**
     * May the background refresh move "here" to where the phone last was
     * before it records? Off until the person turns it on — it is the one
     * thing in euweather that reads the location while the app is closed,
     * and that needs its own permission (asked only when this is switched on).
     */
    var historyFollows by mutableStateOf(prefs.getBoolean("history_follow", false)); private set
    fun useHistoryFollows(on: Boolean) { historyFollows = on; prefs.edit().putBoolean("history_follow", on).apply() }
    fun useOfferingHistory(on: Boolean) { offeringHistory = on; prefs.edit().putBoolean("history_offer", on).apply() }

    /** Whose weather is kept: "here" when euweather follows the phone, else the first saved place. */
    val historyPlace: Place? get() = places.firstOrNull { it.here } ?: places.firstOrNull()

    private fun historyDir() = File(env.dir, "history")

    /**
     * Lays the passed hours of a /v1/forecast answer over the history files.
     * Fed by [keep] (every forecast of the history place) and by the
     * background's own history ask (OpenMeteo.historyUrl) — whose answer goes
     * here ONLY, never into the forecast cache: a one-day, few-column answer
     * would leave the app opening on a stunted forecast.
     */
    fun keepHistory(json: String, src: Model?) {
        val hours = com.eumeter.euweather.core.History.passed(parseForecast(json, System.currentTimeMillis(), src), System.currentTimeMillis())
        if (hours.isEmpty()) return
        val dir = historyDir().apply { mkdirs() }
        synchronized(historyLock) {
            for ((name, part) in hours.groupBy { com.eumeter.euweather.core.History.fileOf(it.at, it.tzOffsetMin) }) {
                val f = File(dir, name)
                val text = com.eumeter.euweather.core.History.merge(f.takeIf { it.exists() }?.readText(), part)
                val tmp = File(dir, "$name.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(f)) tmp.delete()
            }
        }
    }

    /** The kept hours between [from] and [to] (epoch ms), oldest first. Blocking. */
    fun history(from: Long, to: Long): List<com.eumeter.euweather.core.History.Hour> = synchronized(historyLock) {
        historyDir().listFiles { f -> f.name.endsWith(".csv") }.orEmpty().sortedBy { it.name }
            .flatMap { f -> runCatching { com.eumeter.euweather.core.History.parse(f.readText()) }.getOrDefault(emptyList()) }
            .filter { it.at in from..to }
    }

    /** The newest kept hour (epoch ms), or null when none is kept: where the gap to fill begins. Blocking. */
    fun newestKeptHour(): Long? = synchronized(historyLock) {
        // month files sort by name; an hour kept under another zone's month can sit in the one before, so look at two
        historyDir().listFiles { f -> f.name.endsWith(".csv") }.orEmpty().sortedBy { it.name }.takeLast(2)
            .flatMap { f -> runCatching { com.eumeter.euweather.core.History.parse(f.readText()) }.getOrDefault(emptyList()) }
            .maxOfOrNull { it.at }
    }

    /** Forgets every kept hour. */
    fun clearHistory() = synchronized(historyLock) { historyDir().deleteRecursively() }

    private fun loadPlaces(): List<Place> = runCatching {
        val a = JSONArray(prefs.getString("places", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Place(o.getString("name"), o.optString("detail"), o.getDouble("lat"), o.getDouble("lon"), o.optBoolean("here"))
        }.sortedByDescending { it.here }      // "here" is the first page (a stable sort: the rest keep the person's order)
    }.getOrDefault(emptyList())

    private fun savePlaces() {
        val a = JSONArray()
        for (p in places) a.put(JSONObject().put("name", p.name).put("detail", p.detail).put("lat", p.lat).put("lon", p.lon).put("here", p.here))
        prefs.edit().putString("places", a.toString()).apply()
        runCatching { carryOut() }
    }

    // ── CARRIED BY EUSYNC (docs/INTEGRATION.md §4; core/CarryPlaces) ─────────
    // Off until the person turns "Carry with eusync" on. Then the saved places
    // (never "here") live also as this device's journal in the carry folder,
    // which eusync carries; other devices' journals arriving there are taken
    // in when euweather opens or comes back.

    val carrying: Boolean get() = env.carryEnabled
    fun useCarrying(on: Boolean) {
        env.carryEnabled = on
        if (on) runCatching { carryIn() }
    }

    private val carryDevice: String by lazy {
        prefs.getString("carryDevice", null) ?: java.util.UUID.randomUUID().toString().also { prefs.edit().putString("carryDevice", it).apply() }
    }
    private fun carryDir() = File(env.carryRoot, com.eumeter.euweather.core.CarryPlaces.KIND)
    private fun carryFold() = com.eumeter.common.CarryJournal.fold(
        carryDir().listFiles { f -> f.isFile && f.name.endsWith(".jsonl") }.orEmpty().map { runCatching { it.readText() }.getOrDefault("") },
    )
    /** The carried places this device has taken in (so a removal here never deletes one that arrived since). */
    private var carryApplied: Set<String>
        get() = prefs.getStringSet("carryApplied", emptySet()).orEmpty()
        set(v) { prefs.edit().putStringSet("carryApplied", v).apply() }

    /** Takes in what other devices carried here, then writes what is only here. Call when euweather opens or comes back. */
    fun carryIn() {
        if (!carrying) return
        val fold = carryFold()
        val merged = com.eumeter.euweather.core.CarryPlaces.apply(places, fold)
        carryApplied = fold.filterValues { !it.gone }.keys
        if (merged != places) {
            places = merged
            if (selectedKey != null && places.none { it.key == selectedKey }) { selectedKey = places.firstOrNull()?.key; prefs.edit().putString("selected", selectedKey).apply() }
        }
        savePlaces()
    }

    private fun carryOut() {
        if (!carrying) return
        val fold = carryFold()
        val lines = com.eumeter.euweather.core.CarryPlaces.lines(places, fold, carryApplied, carryDevice, System.currentTimeMillis())
        val mine = File(env.carryRoot, com.eumeter.common.CarryJournal.file(com.eumeter.euweather.core.CarryPlaces.KIND, carryDevice))
        com.eumeter.common.SafeFile.appendLines(mine, lines)
        // a long journal is rewritten to its standing lines
        if (mine.length() > 64 * 1024) com.eumeter.common.SafeFile.writeText(mine, com.eumeter.common.CarryJournal.compact(mine.readText()))
        carryApplied = places.filterNot { it.here }.map { it.key }.toSet()
    }

    // last, with everything it reads in place (the places, home, the source): units not chosen follow the place at every start
    init { followPlace() }
}

/** The "timezone" an Open-Meteo answer names ("Europe/Berlin"), from its text; null = none. */
internal fun zoneIn(json: String): String? = Regex("\"timezone\"\\s*:\\s*\"([^\"]+)\"").find(json)?.groupValues?.get(1)

/** One lock for the history files across every Store (the app, the background refresh and the family door each make their own). */
private val historyLock = Any()

/** How times are written: as the device does, or always one way. */
enum class ClockMode(val key: String) {
    SYSTEM("system"), H24("24"), H12("12");
    fun label(device: String): String = when (this) { SYSTEM -> "As the $device"; H24 -> "24-hour"; H12 -> "12-hour" }
}

/** How many places quick search remembers having looked at. */
const val FINDS_KEPT = 8
