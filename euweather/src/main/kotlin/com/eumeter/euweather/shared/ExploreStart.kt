package com.eumeter.euweather

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import com.eumeter.euweather.core.Deep
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.BoxCol
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.ELSEWHERE
import com.eumeter.euweather.core.Exploration
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.GlyphIcon
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.Preset
import com.eumeter.euweather.core.SkyGlyph
import com.eumeter.euweather.core.TOPICS
import com.eumeter.euweather.core.World
import com.eumeter.euweather.core.climateBox
import com.eumeter.euweather.core.climateRows
import com.eumeter.euweather.core.roundCoord
import com.eumeter.euweather.core.say
import com.eumeter.euweather.core.unitOf
import com.eumeter.look.EuLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import com.eumeter.look.EuShapes

/**
 * WHERE EXPLORE BEGINS: pictures to press, not a list to read (Jim, 2026-12-20: "why does it only have one of my saved
 * places … make it more open ended to start … make it pertty and use icons and allow exploration and visuals maps
 * analogy"). Top to bottom:
 *
 *  - WHERE: every saved place as a chip ([PlaceChips]), and the world to tap ([WorldMap]);
 *  - WHEN ([WhenChooser], since 2026-12-23): the whole year, which is everything below, or a window of it (a
 *    visit's dates, the next two weeks, a season, a month), which is answered by [VisitPanel] in their place;
 *  - THAT PLACE'S YEAR as a dial ([YearDial]), its figures as a table one fold down;
 *  - WHAT: a card for each subject ([TOPICS]), its picture drawn from the place's own days; a card opens the subject's
 *    questions, each with the kind of picture that answers it;
 *  - SOMEWHERE ELSE: places with a weather of their own, and "Surprise me";
 *  - the last question, one's own question, this date, how the forecasts did.
 *
 * Asked of the archive here: the thirty years the Climate page keeps anyway, every daily column in the one request,
 * once for each place looked at (a file kept from before snow came with the rest is filled up by one more).
 */
@Composable
internal fun ExploreStart(
    store: Store, where: List<Place>, onWhere: (List<Place>) -> Unit, left: Exploration?, leftSaid: String,
    onLeft: () -> Unit, onAsk: (Preset) -> Unit, onOwn: () -> Unit,
    onClimate: () -> Unit, onModels: () -> Unit, today: LocalDate, preloaded: Map<String, Loaded>? = null, openFolds: Boolean = false,
    compare: Boolean = false, onCompare: (Boolean) -> Unit = {}, topic: String? = null, onTopic: (String?) -> Unit = {},
    /** This page is the one looked at (Back is ours to answer). */
    live: Boolean = true,
    /** Drawn already gone down (the previews): a [Dive]'s code; and the map's tools open. */
    diveAt: String? = null, mapTools: Boolean = false, mapLayer: MapLayer = MapLayer.DAY,
    /** The previews: the visit's last days handed in, its date fields drawn open. */
    visitPreview: VisitPreview? = null, visitDates: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val locale = remember { Locale.getDefault() }
    var adding by remember { mutableStateOf(false) }
    val p = where.firstOrNull() ?: return
    // the place's thirty years: kept ones at once, else fetched this once
    var got by remember(p.key) { mutableStateOf(preloaded?.get(p.key)) }
    var failed by remember(p.key) { mutableStateOf(false) }
    if (preloaded == null) LaunchedEffect(p.key) {
        try {
            // what is kept first; then what it lacks (snow, sunshine, wind), so snow is there wherever rain is
            val base = loadDays(store, p, today, extras = false, older = false, fetch = true); if (base != null) got = base
            if (base != null && !base.table.has(Measure.SNOW)) loadDays(store, p, today, extras = true, older = false, fetch = true)?.let { got = it }
            failed = got == null
        } catch (e: CancellationException) { throw e } catch (e: Exception) { failed = got == null }
    }
    // the compared places' days, as their small dials load them
    val others = remember { mutableStateMapOf<String, Loaded>() }
    // GOING DOWN from a picture (ExploreDive.kt): where the dive stands, kept as a word across rotation and returning
    var diveCode by rememberSaveable { mutableStateOf(diveAt) }
    val dive = Dive.of(diveCode)?.takeIf { d -> where.any { it.key == d.place } }
    fun open(place: Place, stop: Stop) { diveCode = Dive(place.key, listOf(stop)).code }
    // a picture that needs a column not had yet: asked for, then opened when it has come
    var wanted by remember(p.key) { mutableStateOf<Deep?>(null) }
    LaunchedEffect(wanted, got) { val w = wanted; val t = got?.table; if (w != null && t != null && t.has(w.measure)) { open(p, Stop.Months(w)); wanted = null } }
    @Composable fun divePanel() {
        val d = dive ?: return
        val at = where.first { it.key == d.place }
        val days = (if (at.key == p.key) got else others[at.key] ?: preloaded?.get(at.key)) ?: return
        val beside = where.filter { it.key != at.key }.mapNotNull { q -> (if (q.key == p.key) got else others[q.key] ?: preloaded?.get(q.key))?.let { DivePlace(q, it) } }
        DivePanel(d, { diveCode = it?.code }, DivePlace(at, days), beside, store.units, today, live = live)
    }
    val look by produceState<PlaceLook?>(null, got) { value = got?.table?.let { t -> withContext(Dispatchers.Default) { lookOf(t, today) } } }
    fun spotAt(lat: Double, lon: Double): Place { val la = roundCoord(lat); val lo = roundCoord(lon); return Place(World.spoken(la, lo), "a spot on the map", la, lo) }
    fun spot(lat: Double, lon: Double) { val s = spotAt(lat, lon); onWhere(if (compare && where.size < MAX_PLACES) where + s else listOf(s)) }
    // a hold on the map: that place, or that spot, beside the ones looked at
    fun pin(q: Place?, lat: Double, lon: Double) { val s = q ?: spotAt(lat, lon); if (where.none { it.key == s.key }) { onCompare(true); onWhere((where + s).takeLast(MAX_PLACES)) } }
    fun go(q: Place) = onWhere(if (!compare) listOf(q) else if (where.any { it.key == q.key }) where.filterNot { it.key == q.key }.ifEmpty { where } else (where + q).takeLast(MAX_PLACES))

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        val across = if (maxWidth >= 560.dp) 3 else 2
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
            PlaceChips(store, where, compare, onCompare, adding, { adding = it }, onWhere)
            if (adding) PlacePicker(store, where, onPick = { q -> adding = false; if (where.none { it.key == q.key }) go(q) }, onClose = { adding = false })

            // WHEN (Jim, 2026-12-23: "very year focused … a narrower time range"): the whole year, as below, or a
            // window of it; with a window the page is the visit's answer (Visit.kt), and the year's pictures wait
            // behind "Whole year".
            val visit = store.visit
            WhenChooser(visit, p.lat, today, { store.useVisit(it); onTopic(null); diveCode = null }, datesOpen = visitDates)
            if (visit != null) {
                VisitPanel(store, where, visit, today, preloaded, visitPreview, openFolds)
                Spacer(Modifier.height(24.dp))
                return@Column
            }

            val subject = topic?.let { id -> TOPICS.firstOrNull { it.id == id } }
            if (subject != null) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(Glyph.BACK, "All of Explore", { onTopic(null) })
                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(subject.title, style = MaterialTheme.typography.titleLarge, color = scheme.onBackground)
                        Text(subject.about, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                }
                // the subject's picture is a way down: its twelve months as spreads (warming: every year's mean)
                val down: Stop = when (subject.id) { "rain" -> Stop.Months(Deep.RAIN); "snow" -> Stop.Months(Deep.SNOW); "frost" -> Stop.Months(Deep.FROST_DAYS); "sky" -> Stop.Months(Deep.SUN); "wind" -> Stop.Months(Deep.WIND); "change" -> Stop.Years(0, Deep.MEAN); else -> Stop.Months(Deep.HIGH) }
                val table = got?.table
                fun goDown() {
                    val d = (down as? Stop.Months)?.deep
                    if (table == null) return
                    if (d != null && !table.has(d.measure)) { if (preloaded == null) wanted = d } else open(p, down)
                }
                Column(Modifier.fillMaxWidth().widthIn(max = 420.dp).clip(EuShapes.Card).clickable(enabled = table != null, role = Role.Button, onClickLabel = "Every year behind this picture") { if (dive != null) diveCode = null else goDown() }.padding(horizontal = 8.dp)) {
                    TopicPicture(subject.id, look, Modifier.fillMaxWidth())
                    if (table != null) DownLine(if (down is Stop.Years) "Every year behind this" else "Each month and its spread", dive != null)
                }
                if (wanted != null) Note("Getting snowfall, sunshine and wind for ${p.name}, once; they are kept after this.")
                divePanel()
                Spacer(Modifier.height(14.dp))
                CardGrid(subject.presets.size, across) { i, m ->
                    val q = subject.presets[i]
                    PictureCard(q.title, "", { onAsk(q) }, m) { pm -> Box(pm) { FormPicture(q.query.form, q.query.trend && q.query.across == com.eumeter.euweather.core.Across.TIME, topicColor(subject.id)) } }
                }
                Spacer(Modifier.height(24.dp))
                return@Column
            }

            @Composable fun world(m: Modifier) = WorldBox(store, where, today, ::go, ::spot, ::pin, m, toolsOpen = mapTools, firstLayer = mapLayer)
            @Composable fun year(m: Modifier) = Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(p.name + if (p.detail.isNotBlank() && !p.here) ", ${p.detail.substringAfterLast(", ")}" else "", style = MaterialTheme.typography.titleMedium, color = scheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val l = look
                var month by rememberSaveable { mutableStateOf(today.monthValue) }
                // the month picked, tapped again (or the figures in the middle): down into that month; the line under the dial says so
                val mine = dive?.takeIf { it.place == p.key }
                fun again(m: Int) { if (mine != null && mine.stops.first() == Stop.Month(m)) diveCode = null else open(p, Stop.Month(m)) }
                if (l != null) {
                    YearDial(l.box, store.units, month, { month = it },
                        { Month.of(it).getDisplayName(TextStyle.FULL_STANDALONE, locale) }, { Month.of(it).getDisplayName(TextStyle.NARROW_STANDALONE, locale) }, Modifier.widthIn(max = 340.dp).fillMaxWidth().padding(8.dp), sameScale = where.size > 1, roomy = true, onAgain = ::again)
                    Box(Modifier.clip(EuShapes.Card).clickable(role = Role.Button) { again(month) }) { DownLine("${Month.of(month).getDisplayName(TextStyle.FULL_STANDALONE, locale)}, year by year", mine != null && mine.stops.first() == Stop.Month(month)) }
                }
                else Box(Modifier.widthIn(max = 340.dp).fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                    if (failed) Note("The archive couldn't be reached.") else if (got == null) Note("Getting $CLIMATE_YEARS years of daily weather, once.") else Note("Reading the years…")
                }
            }
            if (wide) Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { world(Modifier.weight(1.4f)); year(Modifier.weight(1f)) }
            else { world(Modifier.fillMaxWidth().padding(vertical = 8.dp)); year(Modifier.fillMaxWidth()) }
            // two places and more: each one's year beside the others', small
            if (where.size > 1) Others(store, where.drop(1), today, preloaded, { k, l -> others[k] = l }) { q, m -> open(q, Stop.Month(m)) }
            if (subject == null) divePanel()

            Spacer(Modifier.height(8.dp))
            CardGrid(TOPICS.size, across) { i, m -> val t = TOPICS[i]; PictureCard(t.title, look?.let { saidOf(t.id, it, store.units, locale) } ?: t.about, { onTopic(t.id) }, m) { TopicPicture(t.id, look, it) } }

            Text("Somewhere else", Modifier.padding(start = 8.dp, top = 10.dp, bottom = 8.dp), style = MaterialTheme.typography.titleSmall, color = scheme.onBackground)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PictureCard("Surprise me", "Any place, any question", {
                    val to = (ELSEWHERE.map { it.place } + store.places).filterNot { it.key == p.key }.random(); onWhere(listOf(to)); onAsk(TOPICS.flatMap { it.presets }.random())
                }, Modifier.width(150.dp).fillMaxHeight()) { Box(it.height(44.dp), contentAlignment = Alignment.CenterStart) { GlyphIcon(Glyph.REFRESH, scheme.primary, Modifier.size(34.dp)) } }
                for (e in ELSEWHERE) PictureCard(e.place.name, e.like, { go(e.place) }, Modifier.width(150.dp).fillMaxHeight()) {
                    Box(it.height(44.dp), contentAlignment = Alignment.CenterStart) { SkyGlyph(e.sky, Color(0xFFFD5F3A), Color(0xFFFBB82E), Color(0xFF7FD1E8), Modifier.size(44.dp)) }
                }
            }
            Spacer(Modifier.height(14.dp))
            val doors = listOfNotNull(
                left?.let { Door("As you left it", leftSaid, Glyph.BACK, onLeft) },
                Door("Ask your own", "Any quantity, any days", Glyph.CHART, onOwn),
                Door("This date, this year", "What today usually brings", Glyph.NOW, onClimate),
                Door("How the forecasts did", "Each model, 30 days back", Glyph.INFO, onModels),
            )
            CardGrid(doors.size, across) { i, m -> val d = doors[i]; PictureCard(d.title, d.said, d.go, m) { GlyphIcon(d.glyph, scheme.primary, Modifier.size(26.dp)) } }

            Fold("${p.name}, month by month", "The whole table: records, means, rain, snow, sunshine", key = "explore-box", initiallyOpen = openFolds) { ClimateBoxOf(store, p, today, preloaded) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private class Door(val title: String, val said: String, val glyph: Glyph, val go: () -> Unit)

/** The quiet line under a picture that can be gone down from: what is there, and the family's fold arrow. */
@Composable
private fun DownLine(said: String, open: Boolean) {
    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(said, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        GlyphIcon(if (open) Glyph.UP else Glyph.DOWN, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.padding(start = 2.dp).size(18.dp))
    }
}

/** The colour a subject's little drawings are in. */
private fun topicColor(id: String): Color = when (id) { "rain" -> Color(0xFF7FD1E8); "snow" -> Color(0xFFB8E4F0); "frost" -> Color(0xFF8FB8FF); "sky" -> Color(0xFFD6E05A); "wind" -> Color(0xFFCFC6BA); "change" -> Color(0xFFE5683B); else -> Color(0xFFFBB82E) }

/** The last thirty whole years of [t], for the pictures. */
internal fun lookOf(t: DayTable, today: LocalDate): PlaceLook {
    val first = today.year - CLIMATE_YEARS; val last = today.year - 1
    val mean = t.col(Measure.MEAN); val sum = DoubleArray(last - first + 1); val n = IntArray(last - first + 1)
    for (i in 0 until t.size) { val k = t.dates[i].year - first; if (k in sum.indices && !mean[i].isNaN()) { sum[k] += mean[i].toDouble(); n[k]++ } }
    return PlaceLook(climateBox(t, first, last), sum.indices.filter { n[it] >= 330 }.map { first + it to (sum[it] / n[it]).toFloat() })
}

/** What a subject's picture says here, in a few words; null where the days kept do not tell it. */
internal fun saidOf(id: String, look: PlaceLook, units: com.eumeter.euweather.core.Units, locale: Locale): String? {
    fun top(c: BoxCol): Pair<String, Float>? = look.box.of(c)?.let { v -> v.indices.filter { !v[it].isNaN() }.maxByOrNull { v[it] }?.let { Month.of(it + 1).getDisplayName(TextStyle.FULL_STANDALONE, locale) to v[it] } }
    return when (id) {
        "warmth" -> top(BoxCol.HIGH)?.let { (m, v) -> "Warmest in $m, ${units.say(BoxCol.HIGH.kind, v)}°" }
        "rain" -> top(BoxCol.RAIN)?.let { (m, v) -> "Wettest in $m, ${units.say(BoxCol.RAIN.kind, v)} ${units.unitOf(BoxCol.RAIN.kind)}" }
        "snow" -> look.box.of(BoxCol.SNOW)?.let { v -> if (v.none { it >= 0.05f }) "No snow in $CLIMATE_YEARS years" else top(BoxCol.SNOW)?.let { (m, x) -> "Snowiest in $m, ${units.say(BoxCol.SNOW.kind, x)} ${units.unitOf(BoxCol.SNOW.kind)}" } }
        "frost" -> look.box.of(BoxCol.RECORD_LOW)?.let { v ->
            val m = v.indices.filter { v[it] < 0 }
            when { m.isEmpty() -> "No frost in $CLIMATE_YEARS years"; m.size == 12 -> "Frost can come in any month"; else -> "Frost has come in ${m.size} of the 12 months" }
        }
        "change" -> look.years.takeIf { it.size >= 20 }?.let { y ->
            val d = y.takeLast(10).map { it.second }.average() - y.take(10).map { it.second }.average()
            val shown = units.say(com.eumeter.euweather.core.Kind.TEMP_DIFF, kotlin.math.abs(d).toFloat())
            "${y.last().first - 9}–${y.last().first}: $shown° ${if (d < 0) "cooler" else "warmer"} than ${y.first().first}–${y.first().first + 9}"
        }
        else -> null
    }
}

/** The other places being compared: each one's year as a small dial. */
@Composable
private fun Others(store: Store, places: List<Place>, today: LocalDate, preloaded: Map<String, Loaded>?, onLoaded: (String, Loaded) -> Unit, onAgain: (Place, Int) -> Unit) {
    val locale = remember { Locale.getDefault() }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (q in places) androidx.compose.runtime.key(q.key) {
            val look by produceState<PlaceLook?>(null, q.key) {
                val l = preloaded?.get(q.key) ?: try { loadDays(store, q, today, extras = true, older = false, fetch = true) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                if (l != null) onLoaded(q.key, l)
                value = l?.table?.let { t -> withContext(Dispatchers.Default) { lookOf(t, today) } }
            }
            var month by rememberSaveable(q.key) { mutableStateOf(today.monthValue) }
            Column(Modifier.width(250.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(q.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                look?.let { YearDial(it.box, store.units, month, { m -> month = m }, { m -> Month.of(m).getDisplayName(TextStyle.SHORT_STANDALONE, locale) }, { m -> Month.of(m).getDisplayName(TextStyle.NARROW_STANDALONE, locale) }, Modifier.width(250.dp).padding(6.dp), sameScale = true, onAgain = { m -> onAgain(q, m) }) }
                    ?: Note("Getting its years, once.")
            }
        }
    }
}

/** The climate table of [p]: what is kept at once; the thirty years fetched once if they are not; snow and sunshine by an ask (one request more). */
@Composable
private fun ClimateBoxOf(store: Store, p: Place, today: LocalDate, preloaded: Map<String, Loaded>?) {
    var got by remember(p.key) { mutableStateOf(preloaded?.get(p.key)) }
    var failed by remember(p.key) { mutableStateOf<String?>(null) }
    if (preloaded == null) LaunchedEffect(p.key) {
        try {
            // what was fetched before for another question is used, its extra columns too, with nothing asked
            val l = loadDays(store, p, today, extras = true, older = false, fetch = true)
            failed = if (l == null) "The archive couldn't be reached." else l.problems.firstOrNull()
            if (l != null) got = l
        } catch (e: CancellationException) { throw e } catch (e: Exception) { failed = "The archive couldn't be reached." }
    }
    val units = store.units
    val last = today.year - 1
    val first = today.year - CLIMATE_YEARS
    val table = got?.table
    val made by produceState<Pair<List<com.eumeter.euweather.core.TableCol>, List<List<com.eumeter.euweather.core.TableCell>>>?>(null, table, units) {
        value = table?.let { t -> withContext(Dispatchers.Default) { climateRows(climateBox(t, first, last), units) } }
    }
    failed?.let { Note(it) }
    val m = made
    if (m == null) { if (failed == null) Note("Getting $CLIMATE_YEARS years of daily weather for ${p.name}, once; it is kept after this."); return }
    DataTable("explore-box", "Climate of ${p.name}", m.first, m.second, first = 64.dp, pinned = setOf(12), look = { if (it == 12) RowLook(strong = true) else RowLook() },
        about = listOf("euweather · climate of ${p.name}, $first–$last · ERA5 reanalysis via the Open-Meteo archive (${OpenMeteo.ATTRIBUTION}, CC BY 4.0)"))
    Note("$first–$last, from the Open-Meteo archive (ERA5 reanalysis): the grid square's weather, not a station's, so a record a station noted can lie beyond these. Wet days: 1 mm or more; snow days: any fresh snow. Tap a column's name for the warmest month, the wettest…")
}
