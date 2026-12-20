package com.eumeter.euclock

import com.eumeter.look.LocalEuOpen
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import com.eumeter.common.FamilyCapture
import com.eumeter.euclock.core.Outgoing
import com.eumeter.look.EuTooltipBox
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.Book
import com.eumeter.euclock.core.LapRow
import com.eumeter.euclock.core.Mark
import com.eumeter.euclock.core.RunRow
import com.eumeter.euclock.core.Tags
import com.eumeter.euclock.core.Tie
import com.eumeter.euclock.core.TimeText
import com.eumeter.euclock.core.Watch
import com.eumeter.euclock.core.WatchBook
import com.eumeter.euclock.core.WatchKeeper
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import com.eumeter.ui.cabinet.FoldGroup
import com.eumeter.ui.cabinet.FoldRow
import com.eumeter.ui.cabinet.FoldSearchField
import com.eumeter.ui.cabinet.FoldedGroups
import com.eumeter.ui.cabinet.foldMatches
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

// THE STOPWATCHES, ONE SET OF SCREENS (docs/EUTIME.md §8). This folder
// (shared/) is compiled by the phone module and, as source, by
// eutime-desktop. Nothing here may touch Android: what differs is the
// [WatchHost] each hands in.

/**
 * WHAT THE STOPWATCH SCREENS NEED FROM THEIR DEVICE: the [keeper] (the book,
 * written at once), and the acts that also tell the device — a start, a
 * reset and a record fire the routine trigger; a record sends the run on its
 * way to eumeter ([flushSoon], off the main thread); the phone also puts its
 * notifications right.
 */
interface WatchHost {
    val keeper: WatchKeeper
    /** Settings › Keep every run here (off: each stopwatch keeps its last run; recorded runs live in eumeter). */
    val keepRuns: Boolean
    fun start(id: String)
    /** The run ends and goes nowhere but the stopwatch's "last run" — linked or not. */
    fun reset(id: String)
    /** The run ends and goes into the metric the stopwatch is linked to. */
    fun record(id: String)
    /** Hands what is queued to eumeter, off the main thread (nothing when eumeter isn't there: it waits). */
    fun flushSoon()
}

/** Watch figures: every digit the same width, so a running time never jitters. */
val TabularFigures = TextStyle(fontFeatureSettings = "tnum")
internal val Tabular = TabularFigures

internal fun clockTime(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))

/** The moment now, renewed every frame or so while a stopwatch runs (and once whenever the book changes). */
@Composable
fun rememberWatchNow(keeper: WatchKeeper, book: WatchBook): Mark {
    var now by remember { mutableStateOf(keeper.now()) }
    val ticking = book.anyRunning
    LaunchedEffect(book, ticking) {
        now = keeper.now()
        while (ticking) { withFrameMillis { }; now = keeper.now(); delay(40) }
    }
    return now
}

/** "Into Reading" / "This run into Reading" — what a link says on a tile and a page. */
private fun tieWords(w: Watch): String? = w.tie?.let { if (!w.linkedForGood) "This run into ${it.words}" else "Into ${it.words}" }

/** What the picker is open for: the stopwatch's link, or its last run alone. */
private enum class PickFor { TIE, LAST }

/** The link picked: for [every] run from now on, or for one run alone (the last one, or the general stopwatch's under way). */
private fun WatchHost.picked(w: Watch, why: PickFor, tie: Tie, every: Boolean) {
    if (why == PickFor.LAST) keeper.recordLast(w.id, tie)
    if (why == PickFor.TIE || every) keeper.tie(w.id, tie, stays = every)
    flushSoon()
}

// ── the grid ──────────────────────────────────────────────────────────────

/**
 * THE STOPWATCH PAGE: every stopwatch you keep, on eumeter's grid (hold to
 * arrange), the general one first. EVERYTHING A RUN NEEDS IS ON ITS TILE
 * (Jim, 2026-11-22: "what good is a panel when nothing is useful unless you
 * click it"): start / pause / resume, Lap, Reset, and Record — into the
 * metric it is linked to, or "Link…" to choose one right there.
 * Opening a tile is for depth: its laps, its last run, its name.
 */
@Composable
fun ColumnScope.StopwatchesPage(
    host: WatchHost,
    grid: ClockGridState,
    onPhone: Boolean,
    open: (String) -> Unit,
    adding: Boolean,
    onAdding: (Boolean) -> Unit,
    /** eumeter takes runs here (false: no word about recording anywhere). */
    records: Boolean = false,
    clocks: Clocks? = null,
) {
    val book by host.keeper.book.collectAsState()
    val now = rememberWatchNow(host.keeper, book)
    var picking by remember { mutableStateOf<Pair<String, PickFor>?>(null) }
    val can = records && clocks != null
    Box(Modifier.fillMaxWidth().weight(1f)) {
        ClockGrid(
            items = book.watches, keyOf = { it.id }, labelOf = { it.title },
            layout = remember { host.keeper.layout("watches") }, keep = { host.keeper.setLayout("watches", it) },
            state = grid, onPhone = onPhone, modifier = Modifier.fillMaxSize(),
        ) { w, _ ->
            WatchTile(w, now, waiting = book.waiting(w.id).isNotEmpty(), records = can, mouse = !onPhone,
                onOpen = { open(w.id) }, onHold = { grid.arranging = true },
                onToggle = { if (w.running) host.keeper.pause(w.id) else host.start(w.id) },
                onLap = { host.keeper.lap(w.id) }, onReset = { host.reset(w.id) }, onRecord = { host.record(w.id) },
                onLink = { picking = w.id to PickFor.TIE },
                onRecordLast = { w.tie?.let { host.keeper.recordLast(w.id, it); host.flushSoon() } ?: run { picking = w.id to PickFor.LAST } })
        }
    }
    if (adding) NameDialog(title = "New stopwatch", name = "", confirm = "Add",
        about = "Kept on the grid: start it, reset it, use it again.",
        onSave = { n -> onAdding(false); if (n.isNotBlank()) open(host.keeper.add(n)) }, onDismiss = { onAdding(false) })
    picking?.let { (id, why) ->
        val w = book.watch(id)
        if (w == null || clocks == null) picking = null
        else WatchPick(host, clocks, w, why) { picking = null }
    }
}

/** The metric picker, worded for [w] and [why]; a pick is kept at once ([picked]). */
@Composable
private fun WatchPick(host: WatchHost, clocks: Clocks, w: Watch, why: PickFor, onClose: () -> Unit) {
    // one run, or every run: asked where both make sense. A named stopwatch is one thing done again and again, so its
    // link is for good unless the person says otherwise; the general one is "decide later", so it is for the one run.
    // Moving a run that is recorded already never touches the link.
    val one = why == PickFor.LAST || (w.general && w.run != null)
    val askEvery = one && !(why == PickFor.LAST && w.lastTie != null)
    var every by remember { mutableStateOf(if (one) (w.linkedForGood || !w.general) && askEvery && (w.general || w.tie == null) else true) }
    MetricPickDialog(
        clocks = clocks,
        title = if (one) "Record this run into" else "Link ${w.title} to",
        every = if (askEvery) every else null, onEvery = { every = it },
        about = when {
            one && every -> "This run goes there" + (if (why == PickFor.LAST) "" else " when you press Record") + ", and so does every run you record from now on."
            why == PickFor.LAST -> "This one run goes there, with its name, laps and tags."
            one -> "When you press Record, this run goes there. Nothing else does."
            else -> "Record then puts a run there. Reset never does. Change or remove this whenever you like."
        },
        current = if (why == PickFor.LAST) w.lastTie else w.tie,
        sampleSecs = if (why == PickFor.LAST) w.last?.let { (it.elapsedMs + 500) / 1000 } else null,
        onPick = { tie -> onClose(); host.picked(w, why, tie, every) },
        onNone = when {
            why == PickFor.TIE && w.tie != null -> ({ onClose(); host.keeper.tie(w.id, null) })
            // only where eutime can name the entry (or it hasn't gone yet): one recorded before 2026-11-22 is changed in eumeter
            why == PickFor.LAST && (w.lastEntry.isNotBlank() || host.keeper.book.value.outbox.any { it.run.id == w.last?.id }) ->
                ({ onClose(); w.last?.let { host.keeper.unrecord(it.id) }; host.flushSoon() })
            else -> null
        },
        onDismiss = onClose,
    )
}

/** The "+ New stopwatch" in the page's bar (quiet: a text button with its icon). */
@Composable
fun NewThingButton(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        EuLabel(label)
    }
}

/**
 * ONE ACT ON A TILE'S FACE: its [word] (shown when the tile is wide enough
 * for every act's word), its [icon] (shown otherwise, the word then its
 * tooltip and its spoken name), and [keep]: which acts stay when even the
 * icons don't all fit — the lowest first. [main] is the round start / pause
 * button.
 */
class TileAct(val word: String, val icon: ImageVector, val keep: Int, val main: Boolean = false, val onClick: () -> Unit)

/**
 * ONE TILE OF THE CLOCK GRIDS (stopwatches and timers alike): the name, the
 * time large, a quiet line under it, and ITS ACTS ON ITS FACE ([acts]) — as
 * many as the tile holds, by size, the way eumeter's own tiles come down:
 *
 *  - roomy (the usual tile and larger): name, time, line, and a row of acts
 *    along the bottom — by their words when they all fit, by their icons
 *    when they don't; a tall tile gives them two rows;
 *  - low (two rows or so): name and time on the left, the acts beside them;
 *  - tiny (one row, or very narrow): the time alone; a tap is the switch
 *    (start when at rest), as on eumeter's one-row timer tile.
 *
 * A tap anywhere else opens it (depth only); a hold arranges the grid. The
 * time never spills: its size comes down to what the width holds.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ClockTile(
    title: String,
    time: String,
    line: String?,
    lineAccent: Boolean,
    dim: Boolean,
    alarm: Boolean = false,
    onOpen: () -> Unit,
    onHold: () -> Unit,
    acts: List<TileAct>,
    progress: Float? = null,
    /** Nothing is running or paused on it: a tap on a tile too small for a button starts it. */
    atRest: Boolean = false,
    /** A mouse is the pointer (the desktop): an icon's word shows on a rest over it. */
    mouse: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    val main = acts.firstOrNull { it.main }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val high = maxHeight
        // the person's text size counts: larger letters need a taller tile before a row of acts fits under them, or the
        // acts are cut off at its foot (Jim, 2026-12-20: "buttons/text often cut off at sizes")
        val type = androidx.compose.ui.platform.LocalDensity.current.fontScale
        fun room(plain: Int, letters: Int): Dp = (plain + letters * (type - 1f)).coerceAtLeast(plain * 0.9f).dp
        val tiny = high < 56.dp || maxWidth < 84.dp
        val tall = high >= room(104, 56)
        val side = if (tiny) 6.dp else 10.dp
        val inner = maxWidth - side - 6.dp
        val tapStarts = tiny && atRest && main != null
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (alarm) c.errorContainer else c.surfaceContainer,
            modifier = Modifier.fillMaxSize().combinedClickable(
                onClick = if (tapStarts) main!!.onClick else onOpen,
                onClickLabel = if (tapStarts) main!!.word else "Open",
                onLongClick = onHold, onLongClickLabel = "Arrange"),
        ) {
            Box(Modifier.fillMaxSize().padding(start = side, end = 6.dp, top = if (tiny) 2.dp else 6.dp, bottom = if (tiny) 2.dp else 6.dp)) {
                val density = androidx.compose.ui.platform.LocalDensity.current
                // figures are about 0.56 em wide: the size the width can hold, in sp at the person's font scale
                fun fits(width: Dp): Float = with(density) { width.toPx() / (time.length.coerceAtLeast(4) * 0.56f) / (this.density * fontScale) }
                val ink = if (dim) c.onSurfaceVariant else c.onSurface
                @Composable fun Time(wanted: Float, width: Dp) = Text(time, style = Tabular, maxLines = 1, softWrap = false,
                    fontSize = wanted.coerceAtMost(fits(width)).coerceAtLeast(11f).sp, fontWeight = FontWeight.Light, color = ink)
                @Composable fun Bar() { progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 2.dp, end = 4.dp)) } }
                when {
                    tiny -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                        if (high >= room(44, 40)) EuLabel(title, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                        Time(18f, inner)
                    }
                    tall -> Column(Modifier.fillMaxSize()) {
                        EuLabel(title, style = MaterialTheme.typography.labelLarge, color = ink)
                        Time(if (high >= room(150, 82)) 34f else 26f, inner)
                        Bar()
                        if (line != null && high >= room(122, 71)) EuLabel(line, style = MaterialTheme.typography.labelSmall, color = if (lineAccent) c.primary else c.onSurfaceVariant)
                        Spacer(Modifier.weight(1f))
                        TileActs(acts, inner, rows = if (high >= room(178, 82)) 2 else 1, mouse = mouse)
                    }
                    else -> {
                        // the acts take what the time can spare: the round button always, the next ones while they fit
                        val forActs = (inner - 76.dp).coerceAtLeast(40.dp)
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                if (high >= room(60, 46)) EuLabel(title, style = MaterialTheme.typography.labelMedium, color = ink)
                                Time(22f, inner - TileActsPlan.of(acts, forActs, 1, type).width - 4.dp)
                                Bar()
                            }
                            TileActs(acts, forActs, rows = 1, mouse = mouse)
                        }
                    }
                }
            }
        }
    }
}

/**
 * WHICH ACTS A TILE SHOWS, AND HOW (plain arithmetic, tested): every act by
 * its word when they all fit in [rows] rows of [width]; else every act by
 * its icon in one row; else as many icons as fit, the lowest [TileAct.keep]
 * first — shown in the order given.
 */
class TileActsPlan(val rows: List<List<TileAct>>, val words: Boolean, val width: Dp) {
    companion object {
        val GAP = 4.dp
        val ICON = 34.dp
        val MAIN = 40.dp
        /** The round button among icons: a little smaller, so the usual tile (half a phone's width) holds all four of a running stopwatch's acts. */
        val MAIN_SMALL = 36.dp
        /** [type] = the person's text size (1 = as designed): a word's button grows with its letters. */
        fun wordWidth(a: TileAct, type: Float = 1f): Dp = if (a.main) MAIN else (22 + a.word.length * 8 * type).dp.coerceAtLeast(48.dp)
        private fun iconWidth(a: TileAct): Dp = if (a.main) MAIN_SMALL else ICON
        private fun total(ws: List<Dp>): Dp = if (ws.isEmpty()) 0.dp else ws.fold(0.dp) { s, w -> s + w } + GAP * (ws.size - 1)

        fun of(acts: List<TileAct>, width: Dp, rows: Int, type: Float = 1f): TileActsPlan {
            fun wordWidth(a: TileAct) = wordWidth(a, type)
            if (acts.isEmpty()) return TileActsPlan(emptyList(), true, 0.dp)
            // by their words, filled row by row
            val lines = ArrayList<MutableList<TileAct>>()
            for (a in acts) {
                val cur = lines.lastOrNull()
                if (cur != null && total(cur.map { wordWidth(it) } + wordWidth(a)) <= width) cur += a else lines += arrayListOf(a)
            }
            if (lines.size <= rows && lines.all { total(it.map { wordWidth(it) }) <= width })
                return TileActsPlan(lines, true, lines.maxOf { total(it.map { wordWidth(it) }) })
            // by their icons: all of them, or the ones kept first
            var shown = acts
            while (shown.size > 1 && total(shown.map(::iconWidth)) > width) {
                val drop = shown.maxByOrNull { it.keep }!!
                shown = shown.filter { it !== drop }
            }
            return TileActsPlan(listOf(shown), false, total(shown.map(::iconWidth)))
        }
    }
}

@Composable
private fun TileActs(acts: List<TileAct>, width: Dp, rows: Int, mouse: Boolean) {
    val type = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val plan = TileActsPlan.of(acts, width, rows, type)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (row in plan.rows) Row(horizontalArrangement = Arrangement.spacedBy(TileActsPlan.GAP), verticalAlignment = Alignment.CenterVertically) {
            for (a in row) when {
                a.main -> FilledTonalIconButton(onClick = a.onClick, modifier = Modifier.size(if (plan.words) TileActsPlan.MAIN else TileActsPlan.MAIN_SMALL)) { Icon(a.icon, contentDescription = a.word) }
                plan.words -> FilledTonalButton(onClick = a.onClick, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(36.dp).width(TileActsPlan.wordWidth(a, type))) { EuLabel(a.word, style = MaterialTheme.typography.labelLarge) }
                else -> EuTooltipBox(a.word, mouse) {
                    FilledTonalIconButton(onClick = a.onClick, modifier = Modifier.size(TileActsPlan.ICON)) { Icon(a.icon, contentDescription = a.word, modifier = Modifier.size(20.dp)) }
                }
            }
        }
    }
}

/**
 * A STOPWATCH'S ACTS, BY ITS STATE (plain, tested — the tile, the page and
 * the notification all read this one list, so none can lack what another
 * has):
 *
 *  - at rest: Start; and **Record last** while its last run is recorded
 *    nowhere (a Reset meant as a Record is one tap from put right), and
 *    **Link…** while it has no link (both: until 2026-12-20 the first hid
 *    the second, so linking was offered only run by run);
 *  - running: Pause · Lap · Record (linked) or Link… · Reset;
 *  - paused: Resume · Record or Link… · Reset.
 *
 * RESET IS ALWAYS THERE while a run is in progress, linked or not: it lets
 * the run go without recording it. [records] false (no eumeter): no word
 * about recording at all.
 */
object WatchActs {
    const val TOGGLE = "toggle"; const val LAP = "lap"; const val RECORD = "record"; const val LINK = "link"
    const val RECORD_LAST = "record-last"; const val RESET = "reset"
    /** One word for it on a stopwatch and a timer alike. */
    const val LINK_WORD = "Link…"

    data class Act(val kind: String, val word: String, val keep: Int)

    fun of(w: Watch, records: Boolean, lastWaiting: Boolean = false): List<Act> = buildList {
        add(Act(TOGGLE, when { w.running -> "Pause"; w.paused -> "Resume"; else -> "Start" }, 0))
        if (w.run == null) {
            if (records) {
                if (w.last != null && w.lastTie == null && !lastWaiting) add(Act(RECORD_LAST, "Record last", 1))
                if (w.tie == null) add(Act(LINK, LINK_WORD, 2))
            }
            return@buildList
        }
        if (w.running) add(Act(LAP, "Lap", 3))
        if (records) add(if (w.tie != null) Act(RECORD, "Record", 2) else Act(LINK, LINK_WORD, 2))
        add(Act(RESET, "Reset", 1))
    }
}

@Composable
private fun WatchTile(w: Watch, now: Mark, waiting: Boolean, records: Boolean, mouse: Boolean, onOpen: () -> Unit, onHold: () -> Unit, onToggle: () -> Unit,
                      onLap: () -> Unit, onReset: () -> Unit, onRecord: () -> Unit, onLink: () -> Unit, onRecordLast: () -> Unit) {
    val line = when {
        w.paused -> "Paused" + (tieWords(w)?.let { " · $it" } ?: "")
        // a lap taken on the tile shows on the tile (a button that changes nothing in sight reads as dead)
        w.run != null && w.run.laps().isNotEmpty() -> w.run.currentLap(now).let { (n, ms) -> "Lap $n · " + TimeText.watch(ms, tenths = false) }
        w.run != null && tieWords(w) != null -> tieWords(w)
        waiting -> "Waiting for eumeter"
        w.run == null && w.last != null -> "Last " + TimeText.watch(w.last.elapsedMs, tenths = false) + (w.lastTie?.let { " · in ${it.metricName}" } ?: "")
        tieWords(w) != null -> tieWords(w)
        else -> null
    }
    ClockTile(
        title = w.title, time = TimeText.watch(w.elapsed(now), tenths = w.run != null),
        line = line, lineAccent = w.tie != null && w.running, dim = w.run == null || w.paused,
        onOpen = onOpen, onHold = onHold, atRest = w.run == null, mouse = mouse,
        acts = WatchActs.of(w, records, lastWaiting = waiting).map { a ->
            when (a.kind) {
                WatchActs.TOGGLE -> TileAct(a.word, if (w.running) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, a.keep, main = true, onClick = onToggle)
                WatchActs.LAP -> TileAct(a.word, Icons.Outlined.Flag, a.keep, onClick = onLap)
                WatchActs.RECORD -> TileAct(a.word, Icons.Outlined.Done, a.keep, onClick = onRecord)
                WatchActs.LINK -> TileAct(a.word, Icons.Outlined.AddLink, a.keep, onClick = onLink)
                WatchActs.RECORD_LAST -> TileAct(a.word, Icons.Outlined.Done, a.keep, onClick = onRecordLast)
                else -> TileAct(a.word, Icons.Outlined.RestartAlt, a.keep, onClick = onReset)
            }
        },
    )
}

/** A stopwatch's or a timer's acts on its page: every one in sight, onto a second line when one is full (never off the side). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ActsFlow(content: @Composable () -> Unit) = androidx.compose.foundation.layout.FlowRow(
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(4.dp),
    modifier = Modifier.fillMaxWidth()) { content() }

/** The time large on a page, as large as the width holds (64 sp at most): hours and tenths at a large text size are never cut off. */
@Composable
internal fun BigTime(time: String, color: androidx.compose.ui.graphics.Color) = BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val fits = with(density) { maxWidth.toPx() / (time.length.coerceAtLeast(4) * 0.56f) / (this.density * fontScale) }
    Text(time, style = Tabular, fontSize = fits.coerceIn(20f, 64f).sp, fontWeight = FontWeight.Light, maxLines = 1, softWrap = false, color = color)
}

/**
 * THE LINK TO A METRIC, on a stopwatch's page and a timer's alike: where the
 * runs go, what that means, and Change · Remove (no ask: nothing in eumeter
 * changes, and the link is one tap from back), or "Link to a metric…". The
 * buttons stand under the words, so a long metric name is not cut short by them.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun LinkSection(tie: Tie?, words: String?, about: String, onPick: () -> Unit, onRemove: () -> Unit, more: @Composable () -> Unit = {}) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        if (tie == null) {
            Text("Not linked to a metric", style = MaterialTheme.typography.bodyLarge)
            Text("Linked once, every run you record goes into that metric in eumeter.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        } else {
            Text(words.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = c.primary)
            Text(about, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val edge = PaddingValues(horizontal = 4.dp)
            if (tie == null) TextButton(onClick = onPick, contentPadding = edge) { EuLabel("Link to a metric…") }
            else {
                OpenMetric(tie.metricUid, tie.metricName)
                more()
                TextButton(onClick = onPick, contentPadding = edge) { EuLabel("Change") }
                TextButton(onClick = onRemove, contentPadding = edge) { EuLabel("Remove") }
            }
        }
    }
}

// ── one stopwatch ─────────────────────────────────────────────────────────

/**
 * ONE STOPWATCH, OPENED (depth; everything a run needs is on its tile too):
 * the time large, the lap under way, the same acts, where Record puts its
 * runs (changed or removed right there), its last run — changed, recorded,
 * moved, taken out of eumeter, deleted — and its laps. [records]: eumeter
 * answers (false hides every eumeter word: eutime alone is a whole stopwatch).
 */
@Composable
fun ColumnScope.WatchPage(
    host: WatchHost,
    id: String,
    records: Boolean,
    clocks: Clocks,
    onBack: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val book by host.keeper.book.collectAsState()
    val w = book.watch(id)
    if (w == null) { LaunchedEffect(Unit) { onBack() }; return }
    val now = rememberWatchNow(host.keeper, book)
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<PickFor?>(null) }
    var editingLast by remember { mutableStateOf(false) }
    var deletingLast by remember { mutableStateOf(false) }
    val waiting = book.waiting(id)
    EuTopBar(w.title, onBack = onBack) {
        IconButton(onClick = { renaming = true }) { Icon(EuIcons.Edit, contentDescription = if (w.general) "Tags" else "Name and tags") }
        if (!w.general) IconButton(onClick = { deleting = true }) { EuDeleteIcon("Delete this stopwatch") }
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp)) {
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                SelectionContainer {
                    BigTime(TimeText.watch(w.elapsed(now)), color = if (w.paused || w.run == null) c.onSurfaceVariant else c.onSurface)
                }
                val laps = w.run?.laps().orEmpty()
                if (laps.isNotEmpty()) {
                    val (n, lapMs) = w.run!!.currentLap(now)
                    Text("Lap $n  ${TimeText.watch(lapMs)}", style = Tabular.merge(MaterialTheme.typography.titleMedium), color = c.primary)
                }
                Text(when {
                    w.run == null -> if (w.last == null) "Ready" else "At 0 · ready again"
                    w.paused -> "Paused" + com.eumeter.look.EuClock.phrase(" · started ${clockTime(w.run.started.wall)}")
                    else -> if (com.eumeter.look.EuClock.hidden) "Running" else "Started ${clockTime(w.run.started.wall)}"
                }, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                // the tile's own acts (WatchActs), by their words
                ActsFlow {
                    for (a in WatchActs.of(w, records, lastWaiting = waiting.any { it.run.id == w.last?.id })) when (a.kind) {
                        WatchActs.TOGGLE -> FilledTonalButton(onClick = { if (w.running) host.keeper.pause(id) else host.start(id) },
                            contentPadding = if (w.run == null) PaddingValues(horizontal = 28.dp, vertical = 12.dp) else androidx.compose.material3.ButtonDefaults.ContentPadding) {
                            EuLabel(a.word, style = if (w.run == null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge)
                        }
                        WatchActs.LAP -> FilledTonalButton(onClick = { host.keeper.lap(id) }) { EuLabel(a.word) }
                        WatchActs.RECORD -> FilledTonalButton(onClick = { host.record(id) }) { EuLabel(a.word) }
                        WatchActs.RESET -> OutlinedButton(onClick = { host.reset(id) }) { EuLabel(a.word) }
                        // at rest these two stand with the link and the last run, just below
                        else -> if (w.run != null) OutlinedButton(onClick = { picking = PickFor.TIE }) { EuLabel(a.word) }
                    }
                }
                if (w.run != null) Text(
                    if (w.tie != null && records) "Record puts this run into ${w.tie.words} in eumeter. Reset lets it go: nothing is recorded, and it stays here as the last run."
                    else "Reset ends this run and starts again from 0. The run stays here as the last run.",
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        // where Record puts its runs
        if (records) item {
            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            LinkSection(w.tie, words = tieWords(w),
                about = if (w.linkedForGood) "Every run goes there when you press Record." else "When you press Record, this run goes there. The next one is yours to choose.",
                onPick = { picking = PickFor.TIE }, onRemove = { host.keeper.tie(id, null) }) {
                if (w.tie != null && !w.linkedForGood) TextButton(onClick = { host.keeper.tie(id, w.tie, stays = true) }) { EuLabel("Keep for every run") }
            }
            HorizontalDivider()
        }
        // its last run (never thrown away by a reset): changed, recorded, moved, taken out, deleted
        w.last?.let { last ->
            item {
                val going = waiting.firstOrNull { it.run.id == last.id }
                Spacer(Modifier.height(16.dp))
                Text("Last run", style = MaterialTheme.typography.titleSmall)
                RunFacts(last, large = false)
                RunWhere(
                    into = w.lastTie, reaches = w.lastEntry.isNotBlank(), going = going, records = records,
                    onRecord = { if (w.tie != null && w.lastTie == null && going == null) { host.keeper.recordLast(id, w.tie); host.flushSoon() } else picking = PickFor.LAST },
                    recordWord = if (w.tie != null) "Record into ${w.tie.metricName}" else "Record this run into…",
                    onMove = { picking = PickFor.LAST },
                    onTakeOut = { host.keeper.unrecord(last.id); host.flushSoon() },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { editingLast = true }, contentPadding = PaddingValues(horizontal = 4.dp)) { EuLabel("Change this run") }
                    TextButton(onClick = { deletingLast = true }, contentPadding = PaddingValues(horizontal = 4.dp)) { EuLabel("Delete it") }
                }
                if (w.run == null && w.lastLaps.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    LapTable(w.lastLaps.map { Triple(it.n, it.splitMs, it.totalMs) }, last.elapsedMs)
                }
            }
        }
        // the laps of the run in progress
        val live = w.run?.laps().orEmpty()
        if (live.isNotEmpty()) item {
            Spacer(Modifier.height(16.dp))
            Text("Laps", style = MaterialTheme.typography.titleSmall)
            LapTable(live.reversed().map { Triple(it.n, it.splitMs, it.totalMs) }, null)
        }
        if (waiting.any { it.run.id != w.last?.id }) item {
            Spacer(Modifier.height(12.dp))
            Text("${waiting.count { it.run.id != w.last?.id }} earlier ${if (waiting.size == 1) "run" else "runs"} waiting for eumeter",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        // its runs, READ FROM THE METRIC THEY ARE RECORDED IN (Jim, 2026-11-22: "eutime can read eumeter"): every
        // entry there can be changed or deleted here. The last run has its own section above.
        if (records) w.tie?.let { tie -> item { LinkedRuns(clocks, tie, exclude = w.lastEntry, refresh = waiting.size to w.lastEntry) } }
        // it lives here, on eutime's grid; onto a home only by this ask (a link tile that opens this stopwatch)
        item {
            Spacer(Modifier.height(12.dp))
            PutOnHome(clocks, com.eumeter.common.FamilyClock.watchLink(id), w.title)
        }
    }

    picking?.let { why -> WatchPick(host, clocks, w, why) { picking = null } }
    if (renaming) LabelDialog(w.name, w.tags, book.watches.flatMap { it.tags }.distinct(), nameShown = !w.general,
        tagsAbout = "Every new run of this stopwatch starts with these. A run's own tags are changed on the run.",
        onSave = { n, t -> host.keeper.rename(id, n, t); renaming = false }, onDismiss = { renaming = false })
    w.last?.let { last ->
        if (editingLast) RunEditDialog(last, known = book.watches.flatMap { it.tags + it.last?.tags.orEmpty() }.distinct(),
            reaches = w.lastTie?.takeIf { w.lastEntry.isNotBlank() || waiting.any { it.run.id == last.id } }?.metricName
                ?: waiting.firstOrNull { it.run.id == last.id }?.tie?.metricName,
            onSave = { started, ms, tags -> editingLast = false; host.keeper.editRun(last.id, started, ms, tags); host.flushSoon() },
            onDismiss = { editingLast = false })
        if (deletingLast) EuConfirm(
            title = "Delete this run?",
            text = deleteWords(w.lastTie, w.lastEntry.isNotBlank(), w.lastLaps.size),
            confirm = "Delete", destructive = true,
            onConfirm = { deletingLast = false; host.keeper.deleteRun(last.id); host.flushSoon() },
            onDismiss = { deletingLast = false },
        )
    }
    if (deleting) EuConfirm(
        title = "Delete ${w.title}?",
        text = buildString {
            append("It goes from the grid")
            if (w.run != null) append(", with the run in progress")
            append(". ")
            if (w.tie != null || w.lastTie != null) append("What is already in eumeter stays there. ")
            if (waiting.isNotEmpty()) append("Runs waiting for eumeter still go. ")
            append("This can't be undone.")
        },
        confirm = "Delete", destructive = true,
        onConfirm = { deleting = false; host.keeper.remove(id); onBack() },
        onDismiss = { deleting = false },
    )
}

/** What deleting a run says about eumeter: its entry goes too when eutime can name it; otherwise it says where it stays. */
private fun deleteWords(into: Tie?, reaches: Boolean, laps: Int): String =
    (if (laps == 0) "It is removed from eutime" else "It and its $laps ${if (laps == 1) "lap" else "laps"} are removed from eutime") + when {
        into == null -> "."
        reaches -> ", and its entry from ${into.metricName} in eumeter."
        else -> ". Its entry in ${into.metricName} stays in eumeter (it was recorded before eutime could change its entries): delete it there."
    } + " This can't be undone."

/** A run's figures, selectable: how long, the day, from when to when, how long paused, its own tags. */
@Composable
private fun RunFacts(run: RunRow, large: Boolean) {
    val c = MaterialTheme.colorScheme
    SelectionContainer {
        Column {
            if (large) Text(TimeText.watch(run.elapsedMs), style = Tabular, fontSize = 56.sp, fontWeight = FontWeight.Light)
            else Text(TimeText.watch(run.elapsedMs), style = Tabular.merge(MaterialTheme.typography.headlineSmall))
            Text(com.eumeter.common.EuDate.date(run.started) + com.eumeter.look.EuClock.phrase(" · ${clockTime(run.started)}–${clockTime(run.ended)}") +
                (if (run.pausedMs >= 1000) " · paused ${TimeText.length(run.pausedMs)}" else ""),
                style = if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            if (run.tags.isNotEmpty()) Text(run.tags.joinToString(", "), style = if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall, color = c.primary)
        }
    }
}

/**
 * WHERE A RUN IS IN EUMETER, AND EVERY WAY TO CHANGE THAT: not recorded →
 * record it; recorded → move it to another metric, or take it out again; on
 * its way → said so. One recorded before 2026-11-22 ([reaches] false: its
 * entry has no uid eutime knows) says so, and can still be recorded anew.
 */
@Composable
private fun RunWhere(into: Tie?, reaches: Boolean, going: Outgoing?, records: Boolean, recordWord: String,
                     onRecord: () -> Unit, onMove: () -> Unit, onTakeOut: () -> Unit) {
    val c = MaterialTheme.colorScheme
    when {
        going != null -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Going into ${going.tie.words} — waiting for eumeter", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = onTakeOut) { EuLabel("Don't record") }
        }
        into != null && reaches -> Row(verticalAlignment = Alignment.CenterVertically) {
            val open = LocalEuOpen.current
            // the name is the way there: it was in a link's colour and did nothing
            Text("In ${into.words} in eumeter", Modifier.weight(1f).clickable { open(metricLink(into.metricUid, into.metricName)) }.padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = c.primary)
            if (records) {
                TextButton(onClick = onMove) { EuLabel("Move…") }
                TextButton(onClick = onTakeOut) { EuLabel("Take out") }
            }
        }
        into != null -> Column {
            Text("In ${into.metricName} in eumeter, recorded before eutime could change its entries: change or delete that entry in eumeter.",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            OpenMetric(into.metricUid, into.metricName)
        }
        records -> TextButton(onClick = onRecord, contentPadding = PaddingValues(horizontal = 4.dp)) { EuLabel(recordWord) }
    }
}

/** Laps as a table: Lap · Split · Total, newest first while running; the stretch after the last lap when [runMs] is the whole run. */
@Composable
private fun LapTable(rows: List<Triple<Int, Long, Long>>, runMs: Long?) {
    val c = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelLarge
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp)) {
        Text("Lap", style = style, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text("Split", style = style, color = c.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        Text("Total", style = style, color = c.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
    HorizontalDivider()
    SelectionContainer {
        Column {
            for ((n, split, total) in rows) LapLine(n, split, total)
            if (runMs != null) rows.maxByOrNull { it.first }?.let { lastLap ->
                val rest = runMs - lastLap.third
                if (rest > 0) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    val s = Tabular.merge(MaterialTheme.typography.bodyMedium)
                    Text("To the end", style = s, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text(TimeText.watch(rest), style = s, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                    Text(TimeText.watch(runMs), style = s, color = c.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun LapLine(n: Int, splitMs: Long, totalMs: Long, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val style = Tabular.merge(MaterialTheme.typography.bodyMedium)
    Row(modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text("Lap $n", style = style, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(TimeText.watch(splitMs), style = style, color = c.onSurface, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        Text(TimeText.watch(totalMs), style = style, color = c.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

// ── the metric picker ─────────────────────────────────────────────────────

/** A metric the picker lists that wasn't there when it opened: one the person just made in eumeter. */
internal fun justMade(first: Set<String>?, now: List<FamilyClock.MetricChoice>): List<FamilyClock.MetricChoice> =
    if (first == null) emptyList() else now.filter { it.uid !in first }

/**
 * THE PERSON'S OWN METRICS, TO PICK ONE (the family's chooser: FoldedGroups —
 * groups by where things live, in eumeter's order: home page by page, then
 * cabinets, then no tile; every group closed until opened; a search; never
 * A–Z). Asked of eumeter right then (`clock-metrics`), so it is what eumeter
 * has now.
 *
 *  - ANY duration or number metric: a duration metric takes the length; a
 *    number metric asks one thing more — minutes, seconds or hours — with
 *    what the number would be.
 *  - **New metric in eumeter…** opens eumeter's own form: the person makes it
 *    the normal way, with their name and every field; it then stands on top
 *    here ("Just made") to pick. NOTHING IS MADE FROM HERE — the row that
 *    made a metric called "Stopwatch" at a tap (and "Stopwatch (2)" at the
 *    next) is gone (Jim, 2026-11-22).
 *  - **Every run from now on** ([every], where one run and every run both
 *    make sense): a switch at the top, so a link is made once, not run by run.
 *  - **Don't record** ([onNone], while there is a link or a record to
 *    remove): the way out that isn't another metric.
 */
@Composable
fun MetricPickDialog(
    clocks: Clocks,
    title: String,
    about: String,
    /** What is chosen now (marked in the list). */
    current: Tie? = null,
    /** The run's length when it is one run being recorded (the number shown for each unit); null: an example. */
    sampleSecs: Long? = null,
    /** The switch "Every run from now on" (null: not asked). */
    every: Boolean? = null,
    onEvery: (Boolean) -> Unit = {},
    onPick: (Tie) -> Unit,
    onNone: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var metrics by remember { mutableStateOf<List<FamilyClock.MetricChoice>?>(null) }
    var first by remember { mutableStateOf<Set<String>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var making by remember { mutableStateOf(false) }
    var notOpened by remember { mutableStateOf(false) }
    var number by remember { mutableStateOf<FamilyClock.MetricChoice?>(null) }
    LaunchedEffect(Unit) {
        val got = clocks.metrics()
        if (got == null) failed = true else { metrics = got; first = got.map { it.uid }.toSet() }
    }
    // eumeter's form is open: look again until the person is back with what they made (a seam call, nothing more)
    LaunchedEffect(making) { while (making) { delay(1500); clocks.metrics()?.let { metrics = it; failed = false } } }
    val c = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(number?.let { "Record into ${it.name} as" } ?: title) },
        text = {
            val n = number
            if (n != null) Column(Modifier.verticalScroll(rememberScrollState())) {
                val secs = sampleSecs ?: 754L
                Text("${n.name} takes numbers. " + (if (sampleSecs != null) "This run of " else "A run of ") + TimeText.length(secs * 1000) + " is recorded as:",
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                for (u in FamilyCapture.UNITS) FoldRow(
                    name = Tie.unitWords(u).replaceFirstChar { it.uppercase() },
                    detail = if (n.type == FamilyClock.TYPE_INTEGER) "${FamilyCapture.asWhole(secs, u)} (whole ${Tie.unitWords(u)})" else "${FamilyCapture.asNumber(secs, u)}",
                    onClick = { onPick(Tie(n.uid, n.name, u)) },
                    trailing = { if (current?.metricUid == n.uid && current.unit == u) Icon(Icons.Outlined.Done, contentDescription = "Chosen now", modifier = Modifier.padding(end = 8.dp)) })
            } else Column {
                Text(about, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                if (every != null) EuSwitchRow("Every run from now on", checked = every, onChange = onEvery)
                if (onNone != null) FoldRow(name = "Don't record", detail = current?.let { "Not into ${it.metricName}, nor anywhere" }.orEmpty(), onClick = onNone)
                FoldRow(name = "New metric in eumeter…", detail = "It then stands here to pick",
                    onClick = { scope.launch { if (clocks.openNewMetric()) { making = true; notOpened = false } else notOpened = true } },
                    trailing = { Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.padding(end = 8.dp)) })
                if (notOpened) Text("eumeter didn't open. Make the metric in eumeter, then pick it here.", style = MaterialTheme.typography.bodySmall, color = c.error)
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                val list = metrics
                when {
                    failed && list == null -> Text("eumeter didn't answer. Is it up to date?", style = MaterialTheme.typography.bodySmall, color = c.error)
                    list == null -> Text("Asking eumeter…", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    else -> {
                        if (list.size > 6) FoldSearchField(query, { query = it }, placeholder = "Find a metric by name or place")
                        val shown = list.filter { foldMatches(query, it.name, it.place) }
                        val fresh = justMade(first, shown)
                        // groups in eumeter's order (place by place, as it listed them), never A–Z; what was just made first
                        val groups = LinkedHashMap<String, MutableList<FamilyClock.MetricChoice>>()
                        shown.filter { it !in fresh }.forEach { groups.getOrPut(it.place.ifBlank { "No tile" }) { ArrayList() } += it }
                        FoldedGroups(
                            groups = (if (fresh.isEmpty()) emptyList() else listOf(FoldGroup("new", "Just made", fresh, startsOpen = true))) +
                                groups.map { (place, rows) -> FoldGroup("p:$place", place, rows.toList(), startsOpen = fresh.isEmpty() && place.startsWith("Home · page 1")) },
                            query = query, itemKey = { it.uid }, maxHeight = 340.dp,
                            emptyText = "No duration or number metrics in eumeter yet. Make one above.",
                        ) { m ->
                            FoldRow(name = m.name, detail = if (m.number) "A number: minutes, seconds or hours" else "",
                                onClick = { if (m.number) number = m else onPick(Tie(m.uid, m.name)) },
                                trailing = { if (current?.metricUid == m.uid) Icon(Icons.Outlined.Done, contentDescription = "Chosen now", modifier = Modifier.padding(end = 8.dp)) })
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            Row {
                if (number != null) TextButton(onClick = { number = null }) { EuLabel("Back") }
                TextButton(onClick = onDismiss) { EuLabel("Cancel") }
            }
        },
    )
}

// ── small editors ─────────────────────────────────────────────────────────

/** A name, asked for (Add / Save tonal, Cancel a text button). */
@Composable
fun NameDialog(title: String, name: String, confirm: String, about: String? = null, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var n by rememberSaveable { mutableStateOf(name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                com.eumeter.look.EuOutlinedTextField(n, { n = it }, label = { Text("Name") }, placeholder = { Text("Reading") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                about?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onSave(n.trim()) }, enabled = n.isNotBlank()) { EuLabel(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** Name and tags (the general stopwatch: tags only). */
@Composable
internal fun LabelDialog(name: String, tags: List<String>, known: List<String>, nameShown: Boolean = true, tagsAbout: String? = null, onSave: (String, List<String>) -> Unit, onDismiss: () -> Unit) {
    var n by remember { mutableStateOf(name) }
    var t by remember { mutableStateOf(Tags.join(tags).replace(";", ",")) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (nameShown) "Name and tags" else "Tags") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (nameShown) {
                    com.eumeter.look.EuOutlinedTextField(n, { n = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                }
                com.eumeter.look.EuOutlinedTextField(t, { t = it }, label = { Text("Tags") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text(tagsAbout ?: "Separate with commas") })
                val have = Tags.parse(t).map { it.lowercase() }.toSet()
                val offer = known.filter { it.lowercase() !in have }.take(12)
                if (offer.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (k in offer) SuggestionChip(onClick = { t = Tags.join(Tags.parse(t) + k).replace(";", ",") }, label = { EuLabel(k) })
                }
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onSave(n, Tags.parse(t)) }, enabled = !nameShown || n.isNotBlank()) { EuLabel("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

// ── earlier runs (the kept history) ───────────────────────────────────────

private fun dayKey(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun dayName(day: Long): String {
    val today = dayKey(System.currentTimeMillis())
    val yesterday = dayKey(today - 12 * 3_600_000L)
    return when (day) {
        today -> "Today"
        yesterday -> "Yesterday"
        else -> java.text.SimpleDateFormat(com.eumeter.common.EuDate.WITH_LONG_DAY).format(Date(day))
    }
}

/**
 * EARLIER RUNS: the runs eutime kept before the redesign, and every run
 * since while Settings › Keep every run here is on. Without it each
 * stopwatch keeps its last run and a tied one's runs live in eumeter.
 */
@Composable
fun HistoryPage(book: Book, keepRuns: Boolean, onBack: () -> Unit, open: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    EuTopBar("Earlier runs", onBack = onBack)
    if (book.runs.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Text(if (keepRuns) "Every run is kept here once it is reset." else "Each stopwatch keeps its last run. Settings › Keep every run here keeps them all.",
                color = c.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        return
    }
    val lapCounts = remember(book.laps) { book.laps.groupingBy { it.run }.eachCount() }
    val byDay = remember(book.runs) { book.runs.sortedByDescending { it.started }.groupBy { dayKey(it.started) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        for ((day, runs) in byDay) {
            item(key = "d$day") {
                Text(dayName(day), style = MaterialTheme.typography.labelLarge, color = c.primary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp))
            }
            items(runs, key = { it.id }) { r -> RunRowView(r, lapCounts[r.id] ?: 0, book.assignedTo(r.id).firstOrNull { it.at > 0 }?.metricName) { open(r.id) } }
        }
    }
}

@Composable
private fun RunRowView(r: RunRow, laps: Int, into: String?, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            EuLabel(r.name.ifBlank { "Stopwatch" }, style = MaterialTheme.typography.bodyLarge, color = if (r.name.isBlank()) c.onSurfaceVariant else c.onSurface)
            // the clock hidden (EuClock): the run's length stands at the right; its start and end times go
            EuLabel(listOfNotNull(
                "${clockTime(r.started)}–${clockTime(r.ended)}".takeIf { !com.eumeter.look.EuClock.hidden },
                if (laps > 0) "$laps ${if (laps == 1) "lap" else "laps"}" else null,
                into?.let { "in $it" },
                r.tags.takeIf { it.isNotEmpty() }?.joinToString(", "),
            ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Text(TimeText.watch(r.elapsedMs), style = Tabular.merge(MaterialTheme.typography.titleMedium))
    }
}

/**
 * One earlier run: its time, laps and own tags; where it is in eumeter —
 * record it, move it to another metric, take it out again; change it (its
 * length, when it began, its tags); delete it. A change or a delete reaches
 * eumeter's entry too, wherever eutime can name that entry.
 */
@Composable
fun ColumnScope.EarlierRunPage(host: WatchHost, run: RunRow, records: Boolean, clocks: Clocks, onBack: () -> Unit) {
    val history by host.keeper.history.collectAsState()
    val book by host.keeper.book.collectAsState()
    var deleting by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val laps: List<LapRow> = history.lapsOf(run.id)
    val given = history.assignedTo(run.id).firstOrNull { it.at > 0 }
    val into = given?.let { Tie(it.metricUid, it.metricName, it.unit) }
    val reaches = given?.entry?.isNotBlank() == true
    val going = book.outbox.firstOrNull { it.run.id == run.id }
    EuTopBar(run.name.ifBlank { "Stopwatch" }, onBack = onBack) {
        IconButton(onClick = { editing = true }) { Icon(EuIcons.Edit, contentDescription = "Change this run") }
        IconButton(onClick = { deleting = true }) { EuDeleteIcon("Delete this run") }
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(16.dp)) {
        item {
            RunFacts(run, large = true)
            Spacer(Modifier.height(8.dp))
            RunWhere(into = into, reaches = reaches, going = going, records = records, recordWord = "Record this run into…",
                onRecord = { picking = true }, onMove = { picking = true },
                onTakeOut = { host.keeper.unrecord(run.id); host.flushSoon() })
            if (laps.isNotEmpty()) { Spacer(Modifier.height(12.dp)); LapTable(laps.map { Triple(it.n, it.splitMs, it.totalMs) }, run.elapsedMs) }
        }
    }
    if (picking) MetricPickDialog(clocks, "Record this run into", "This one run goes there, with its name, laps and tags.",
        current = going?.tie ?: into, sampleSecs = (run.elapsedMs + 500) / 1000,
        onPick = { tie -> picking = false; host.keeper.recordRun(run.id, tie); host.flushSoon() },
        onNone = if (going != null || (into != null && reaches)) ({ picking = false; host.keeper.unrecord(run.id); host.flushSoon() }) else null,
        onDismiss = { picking = false })
    if (editing) RunEditDialog(run, known = history.knownTags() + book.watches.flatMap { it.tags },
        reaches = (going?.tie ?: into?.takeIf { reaches })?.metricName,
        onSave = { started, ms, tags -> editing = false; host.keeper.editRun(run.id, started, ms, tags); host.flushSoon() },
        onDismiss = { editing = false })
    if (deleting) EuConfirm(
        title = "Delete this run?",
        text = deleteWords(into, reaches, laps.size),
        confirm = "Delete", destructive = true,
        onConfirm = { deleting = false; host.keeper.deleteRun(run.id); host.flushSoon(); onBack() },
        onDismiss = { deleting = false },
    )
}

/**
 * ONE RUN, CHANGED BY HAND (a mis-tap, a stopwatch left running): how long it
 * was, when it began (the family's own time field, ui-core EntryTimeField),
 * and ITS OWN TAGS — the run's, not the stopwatch's. [reaches]: the metric
 * whose entry in eumeter changes with it (null: the run is only here).
 */
@Composable
internal fun RunEditDialog(run: RunRow, known: List<String>, reaches: String?, onSave: (started: Long, elapsedMs: Long, tags: List<String>) -> Unit, onDismiss: () -> Unit) {
    var length by rememberSaveable(run.id) { mutableStateOf(TimeText.watch(run.elapsedMs, tenths = false)) }
    var started by rememberSaveable(run.id) { mutableStateOf(run.started) }
    var tags by rememberSaveable(run.id) { mutableStateOf(run.tags.joinToString(", ")) }
    val secs = TimeText.parseLength(length)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change this run") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                com.eumeter.look.EuOutlinedTextField(length, { length = it }, singleLine = true, label = { Text("How long") }, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text(secs?.let { TimeText.set(it * 1000) } ?: "Minutes, or m:ss, or h:mm:ss") })
                Spacer(Modifier.height(4.dp))
                Text("Began", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                com.eumeter.ui.time.EntryTimeField(timestamp = started, tzOffsetMin = run.zoneMin, onApply = { started = it }, original = run.started, resetKey = run.id)
                Spacer(Modifier.height(8.dp))
                com.eumeter.look.EuOutlinedTextField(tags, { tags = it }, label = { Text("This run's tags") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Separate with commas") })
                val have = Tags.parse(tags).map { it.lowercase() }.toSet()
                val offer = known.distinct().filter { it.lowercase() !in have }.take(12)
                if (offer.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (k in offer) SuggestionChip(onClick = { tags = (Tags.parse(tags) + k).joinToString(", ") }, label = { EuLabel(k) })
                }
                reaches?.let {
                    Text("Its entry in $it in eumeter changes with it.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
        confirmButton = { FilledTonalButton(onClick = { secs?.let { onSave(started, it * 1000L, Tags.parse(tags)) } }, enabled = secs != null) { EuLabel("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** The Settings switch both devices show: keep every run, or each stopwatch's last one. */
@Composable
fun KeepRunsRow(on: Boolean, onChange: (Boolean) -> Unit) {
    EuSwitchRow("Keep every run here", on, onChange,
        about = "Off: each stopwatch keeps its last run, and recorded runs live in eumeter. On: eutime also keeps every run, under Earlier runs, where each can be changed or deleted.")
}
