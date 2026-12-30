package com.eumeter.ui.reminder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.common.EuLink
import com.eumeter.common.FamilyClock
import com.eumeter.common.FamilyClock.RemindersAct
import com.eumeter.look.EuClock
import com.eumeter.look.EuLabel
import com.eumeter.look.EuLinkedText
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuSwitch
import com.eumeter.look.EuTopBar
import com.eumeter.look.LocalEuOpen
import com.eumeter.ui.time.parseReminders
import com.eumeter.ui.time.scheduleSummary
import com.eumeter.ui.time.toSpec
import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.ReminderEditItem
import com.eumeter.ui.util.ReminderExtraTime
import com.eumeter.ui.util.parseReminderEditItems
import com.eumeter.ui.util.remindersToJson
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One line of writing to eumeter for the whole process: an act asked for as a page is left is still carried out, and in order. */
private val lane = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val inOrder = Mutex()

/** The page as eumeter last gave it, and the acts on their way. */
private class FamilyReminders(val uid: String, val ask: (RemindersAct) -> FamilyClock.RemindersPage?, val say: (String) -> Unit) {
    var page by mutableStateOf<FamilyClock.RemindersPage?>(null)
    /** eumeter did not answer the first time it was asked (not there, or too old to). */
    var silent by mutableStateOf(false)
    private val pending = AtomicInteger(0)

    fun send(act: RemindersAct) {
        pending.incrementAndGet()
        lane.launch {
            inOrder.withLock {
                val r = runCatching { ask(act) }.getOrNull()
                // a reply is only shown when nothing newer is on its way: it must never put back what was just changed
                val last = pending.decrementAndGet() == 0
                when {
                    r == null -> if (act.act == "read" && page == null) silent = true else if (act.act != "read") say("eumeter didn't take the change. Nothing was lost: try again.")
                    else -> {
                        if (last || page == null) { page = r; silent = false }
                        if (!r.ok && r.why == "moved") say("That reminder has changed or gone since. Here it is as it stands now.")
                    }
                }
            }
        }
    }
    fun read() { if (pending.get() == 0) send(RemindersAct(uid)) }
}

private fun stored(items: List<ReminderEditItem>): String = remindersToJson(items).toString()

/**
 * A REMINDER, WHERE IT WAS TAPPED (Jim, 2026-12-20, of eucalendar: "i tap
 * it- it shows me … the name of the manager but NONE of the CONTENT … or
 * ability to edit or work with or get context"). The same page in eucalendar
 * and eutime, phone and computer. On top the reminder that was tapped: its
 * words in full, the day and time, how it repeats, what it is about, what
 * came of it, and what can be done with it here: Done, Later, Edit, its
 * switch. Under it the set it belongs to, every reminder of it editable in
 * place, with the history: eumeter's own manager ([ReminderManagerContent]),
 * not a likeness of it. Every act is carried out by eumeter, which keeps the
 * reminders and reminds ([FamilyClock.OP_REMINDERS] through [ask], which may
 * block); nothing is kept here.
 *
 * [line] / [words]: which reminder was tapped, by its place and what it said
 * (null = the set was opened, not one of it); [at]: the moment tapped on.
 */
@Composable
fun FamilyReminderPage(
    uid: String,
    line: Int?,
    words: String?,
    at: Long?,
    ask: (RemindersAct) -> FamilyClock.RemindersPage?,
    onBack: () -> Unit,
    onOpenEumeter: () -> Unit,
    say: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** The host's own button for this page (eutime: "Put on home"). */
    foot: @Composable (name: String) -> Unit = {},
) {
    val c = MaterialTheme.colorScheme
    val asking by rememberUpdatedState(ask)
    val saying by rememberUpdatedState(say)
    val door = remember(uid) { FamilyReminders(uid, { asking(it) }, { saying(it) }) }
    LaunchedEffect(door) { while (true) { door.read(); delay(20_000L) } }

    val page = door.page
    Column(modifier.fillMaxSize()) {
        EuTopBar(if (page == null || page.single || page.name.isBlank()) "Reminder" else page.name, onBack = onBack)
        when {
            page == null && door.silent -> Column(Modifier.padding(16.dp)) {
                if (!words.isNullOrBlank()) { SelectionContainer { Text(words, style = MaterialTheme.typography.headlineSmall) }; Spacer(Modifier.height(10.dp)) }
                Text("eumeter keeps this reminder and isn't answering here. It may be closed, or older than this app: bring it up to date, then this page shows the reminder and lets you change it.",
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { door.silent = false; door.read() }) { EuLabel("Try again") }
                    TextButton(onClick = onOpenEumeter) { EuLabel("Open in eumeter") }
                }
            }
            page == null -> Text(words?.ifBlank { null } ?: "Asking eumeter…", Modifier.padding(16.dp), style = MaterialTheme.typography.headlineSmall,
                color = if (words.isNullOrBlank()) c.onSurfaceVariant else c.onSurface)
            page.why == "gone" -> Text("This reminder has been deleted or archived in eumeter since.", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
            else -> Loaded(door, page, line, words, at, onOpenEumeter, foot)
        }
    }
}

@Composable
private fun Loaded(door: FamilyReminders, page: FamilyClock.RemindersPage, line: Int?, words: String?, at: Long?, onOpenEumeter: () -> Unit, foot: @Composable (String) -> Unit) {
    val uid = page.uid
    val config = "{\"reminders\":${page.reminders}}"
    val items = remember(page.reminders) { parseReminderEditItems(config) }
    val history = remember(page.history) { page.history.map { reminderFiringOf(it.at, it.text, it.secs, it.note, it.entry, it.restorable) } }

    // WHICH REMINDER IS MEANT: the one that says what the tapped one said; edited here since, the one in its place.
    var said by remember(uid) { mutableStateOf(if (words == null && line == null && !page.single) null else (words ?: items.getOrNull(line ?: 0)?.text)) }
    var place by remember(uid) { mutableStateOf(line ?: 0) }
    var moment by remember(uid) { mutableStateOf(at) }
    var done by remember(uid) { mutableStateOf<Pair<String, String>?>(null) }
    var size by remember(uid) { mutableStateOf(items.size) }
    val which = said?.let { s ->
        place.takeIf { items.getOrNull(it)?.text == s } ?: items.indexOfFirst { it.text == s }.takeIf { it >= 0 }
            ?: place.takeIf { items.size == size && it in items.indices }
    }
    LaunchedEffect(items) { which?.let { place = it; said = items[it].text }; size = items.size }
    var openAsk by remember(uid) { mutableStateOf<ReminderOpenAsk?>(null) }

    ReminderManagerContent(
        title = page.name,
        items = items,
        onItemsChange = { base, next -> door.send(RemindersAct(uid, "set", base = stored(base), items = stored(next))) },
        onToggleArmed = { i, on -> door.send(RemindersAct(uid, "arm", index = i, on = on)) },
        onDone = { i -> UUID.randomUUID().toString().also { door.send(RemindersAct(uid, "done", index = i, entry = it)) } },
        onRestore = { door.send(RemindersAct(uid, "restore", entry = it)) },
        onBack = {}, onOpenSettings = {},
        history = history,
        onHistoryNote = { entry, text -> door.send(RemindersAct(uid, "note", entry = entry, text = text)) },
        draftKey = "f:$uid",
        bar = false,
        single = page.single,
        openAsk = openAsk,
        header = {
            val d = done
            val item = which?.let { items.getOrNull(it) }
            when {
                d != null && (which == null || items.none { it.text == d.second }) -> DoneCard(d.second) { door.send(RemindersAct(uid, "restore", entry = d.first)); done = null }
                item != null && which != null -> TappedReminder(
                    item, config, which, moment, history,
                    onDone = { entry ->
                        val id = entry ?: UUID.randomUUID().toString()
                        done = id to item.text
                        door.send(if (entry != null) RemindersAct(uid, "answer", entry = entry) else RemindersAct(uid, "done", index = which, text = item.text, entry = id))
                    },
                    onLater = { to ->
                        val next = items.remindedLater(which, to, System.currentTimeMillis())
                        moment = to
                        door.send(RemindersAct(uid, "set", base = stored(items), items = stored(next)))
                    },
                    onEdit = { openAsk = ReminderOpenAsk(which) },
                    onArm = { on -> door.send(RemindersAct(uid, "arm", index = which, text = item.text, on = on)) },
                )
                said != null -> Text("“$said” is not in this set any more.", Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (said != null && !page.single) Text(
                "All reminders in ${page.name.ifBlank { "this set" }}", Modifier.padding(start = 4.dp, top = 16.dp, bottom = 4.dp),
                style = MaterialTheme.typography.titleMedium,
            ) else Spacer(Modifier.height(8.dp))
        },
        footer = {
            Spacer(Modifier.height(16.dp))
            foot(page.name)
            TextButton(onClick = onOpenEumeter) { EuLabel("Open in eumeter") }
        },
    )
}

@Composable
private fun DoneCard(words: String, undo: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(words, style = MaterialTheme.typography.titleMedium)
                Text("Done", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = undo) { EuLabel("Undo") }
        }
    }
}

/** The reminder that was tapped, whole, and what can be done with it. [onDone]: the past ring it answers, or null to take the reminder off as done. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TappedReminder(
    item: ReminderEditItem, config: String, index: Int, at: Long?, history: List<ReminderFiring>,
    onDone: (String?) -> Unit, onLater: (Long) -> Unit, onEdit: () -> Unit, onArm: (Boolean) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val open = LocalEuOpen.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(15_000L) } }
    val spec = remember(config, index) { parseReminders(config).getOrNull(index) }
    val next = spec?.nextAt(now)
    val mine = remember(history, item.text) { history.filter { it.text == item.text.trim() && it.uid.isNotBlank() } }
    // the ring of the moment tapped on, or, tapped on nothing in particular, the last one
    val ring = if (at != null) mine.firstOrNull { kotlin.math.abs(it.at - at) < 60_000L } else mine.firstOrNull()
    val once = item.allSchedules.all { it.type == "none" || it.type == "once" }
    val shown = at ?: next ?: ring?.at
    Surface(shape = MaterialTheme.shapes.large, color = c.surfaceVariant.copy(alpha = 0.5f), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(16.dp)) {
            SelectionContainer {
                Column {
                    EuLinkedText(item.text, style = MaterialTheme.typography.headlineSmall)
                    if (shown != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(reminderMoment(shown, now), style = MaterialTheme.typography.bodyLarge)
                    }
                    val state = when {
                        ring != null && (shown == null || shown <= now) && ring.outcome.isNotBlank() -> ring.outcome
                        shown != null && shown <= now && once -> "Passed, not done"
                        shown == null && item.allSchedules.all { it.type == "none" } -> "No time set"
                        shown == null -> "Nothing to come"
                        else -> null
                    }
                    if (state != null) Text(state, style = MaterialTheme.typography.bodyMedium, color = if (state.startsWith("Not") || state.startsWith("Passed")) c.error else c.onSurfaceVariant)
                    // EVERY time it has, each in its own words, when they say more than the moment above
                    // (a long run of single days: the next few, and how many follow)
                    val coming = item.allSchedules.filter { it.type != "none" }.let { all -> if (all.size <= TIMES_SAID) all else all.filter { s -> s.type != "once" || (s.toSpec()?.nextAt(now) != null) } }
                    val times = coming.take(TIMES_SAID).map { scheduleSummary(it) }.filter { it.isNotBlank() } + listOfNotNull((coming.size - TIMES_SAID).takeIf { it > 0 }?.let { "and $it more" })
                    if (times.isNotEmpty() && (!once || times.size > 1)) {
                        Spacer(Modifier.height(8.dp))
                        times.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
                    }
                    if (next != null && next != shown) Text("Next: " + reminderMoment(next, now), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    val last = mine.firstOrNull { it !== ring && it.at < (at ?: Long.MAX_VALUE) && it.outcome.isNotBlank() }
                    if (last != null) Text("Last time: " + reminderMoment(last.at, now) + ", " + last.outcome.replaceFirstChar { it.lowercase() }, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    if (ring?.note?.isNotBlank() == true) { Spacer(Modifier.height(8.dp)); Text(ring.note, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            val about = EuLink.parse(item.link)
            if (about != null) TextButton(onClick = { open(about) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                EuLabel(about.label?.takeIf { it.isNotBlank() }?.let { "$it, in ${about.app}" } ?: "Open in ${about.app}")
            }
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // a repeating one is not finished by one Done: there it answers the ring that was tapped, when it rang and waits
                val waits = ring?.takeIf { !it.answered && it.at <= now }
                val done = tappedDone(once, next, waits != null, shown, now)
                if (done != TappedDone.NONE) FilledTonalButton(onClick = { onDone(if (done == TappedDone.RING) waits?.uid else null) }) { EuLabel("Done") }
                Later(shown, now, onLater, onEdit)
                FilledTonalButton(onClick = onEdit) { EuLabel("Edit") }
            }
            if (item.allSchedules.any { it.type != "none" }) Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (item.armed) "Reminds you" else "Off: it does not remind you", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                EuSwitch(checked = item.armed, onCheckedChange = onArm)
            }
        }
    }
}

/** How many of a reminder's times its page writes out. */
private const val TIMES_SAID = 6

/** What Done on a tapped reminder does: answers the ring that waits, takes the reminder off as done, or is not offered. */
internal enum class TappedDone { RING, REMINDER, NONE }

/**
 * A RING THAT WAITS IS WHAT DONE ANSWERS, also of a reminder with single times still to come (a monthly event's, handed
 * over by eucalendar: Done on January's took every month away). With none waiting, one made of single times is taken
 * off as done: ahead of its time, or when nothing is left to come. One that repeats is never finished by one Done.
 */
internal fun tappedDone(once: Boolean, next: Long?, waits: Boolean, shown: Long?, now: Long): TappedDone = when {
    waits -> TappedDone.RING
    once && (next == null || (shown ?: next) > now) -> TappedDone.REMINDER
    else -> TappedDone.NONE
}

@Composable
private fun Later(shown: Long?, now: Long, onLater: (Long) -> Unit, onEdit: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        FilledTonalButton(onClick = { menu = true }) { EuLabel("Later") }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            for ((label, to) in laterChoices(shown, now)) EuMenuItem(text = { Text(label) }, onClick = { menu = false; onLater(to) })
            EuMenuItem(text = { Text("Another time…") }, onClick = { menu = false; onEdit() })
        }
    }
}

/** When a reminder can be put off to: in an hour, this evening, the same time tomorrow and in a week. */
internal fun laterChoices(shown: Long?, now: Long, hidden: Boolean = EuClock.hidden): List<Pair<String, Long>> {
    fun at(days: Int, h: Int, m: Int) = Calendar.getInstance().apply {
        timeInMillis = now; add(Calendar.DAY_OF_YEAR, days); set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val c = Calendar.getInstance().apply { timeInMillis = shown ?: now }
    val h = if (shown == null) 9 else c.get(Calendar.HOUR_OF_DAY); val m = if (shown == null) 0 else c.get(Calendar.MINUTE)
    fun clock(ms: Long) = if (hidden) "" else ", " + SimpleDateFormat("HH:mm", Locale.US).format(Date(ms))
    val hour = (now / 60_000L + 60) * 60_000L
    val evening = at(0, 19, 0)
    return listOfNotNull(
        ("In 1 hour" + clock(hour)) to hour,
        if (evening > now + 90 * 60_000L) ("This evening" + clock(evening)) to evening else null,
        at(1, h, m).let { ("Tomorrow" + clock(it)) to it },
        at(7, h, m).let { (SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(it)) + " in a week" + clock(it)) to it },
    )
}

/**
 * The same reminder, also (or now) at [to]. One that was only for a moment is
 * moved there; one that repeats keeps its times and gets this once besides.
 * Times of a moment that has passed are not carried along.
 */
internal fun ReminderEditItem.remindedAt(to: Long, now: Long): ReminderEditItem {
    val once = AlarmEditItem(type = "once", time = SimpleDateFormat("HH:mm", Locale.US).format(Date(to)), date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(to)))
    fun passed(a: AlarmEditItem) = a.type == "none" || a.type == "once" && a.date.isNotBlank() &&
        (runCatching { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse(a.date + " " + a.time)!!.time }.getOrNull() ?: Long.MAX_VALUE) <= now
    if (schedule.type == "none" || schedule.type == "once") return copy(schedule = once, armed = true, mainArmed = true, also = also.filter { !passed(it.schedule) })
    val kept = also.filter { !passed(it.schedule) }
    // switched off as a whole: this one time rings, the rest stays as quiet as it was
    return if (armed) copy(also = kept + ReminderExtraTime(once)) else copy(armed = true, mainArmed = false, also = kept.map { it.copy(armed = false) } + ReminderExtraTime(once))
}

/**
 * "Later" on the [which]-th reminder. AN EVENT'S REMINDER WITH MORE TO COME IS LEFT AS IT IS: the later time is a
 * reminder of its own beside it, once, so the event's next times stay and it still follows its event.
 */
fun List<ReminderEditItem>.remindedLater(which: Int, to: Long, now: Long): List<ReminderEditItem> {
    val item = this[which]; val later = item.remindedAt(to, now)
    val event = com.eumeter.common.FamilyCapture.ReminderSet.isOf(com.eumeter.common.EuApps.EUCALENDAR.name, item.link)
    val more = com.eumeter.ui.time.parseReminders(org.json.JSONObject().put("reminders", com.eumeter.ui.util.remindersToJson(listOf(item))).toString())
        .firstOrNull()?.let { r -> r.schedules.any { it.spec.nextAt(now) != null } } == true
    if (!event || !more) return toMutableList().also { it[which] = later }
    val once = if (item.schedule.type == "once") later.schedule else later.also.last().schedule
    return this + ReminderEditItem(text = item.text, schedule = once, link = item.link)
}

/** "Today 18:00 · in 2 h 5 min", "Tuesday 2026/12/22, 18:00", with no time while the clock is hidden. */
fun reminderMoment(ms: Long, now: Long, hidden: Boolean = EuClock.hidden): String {
    fun day(t: Long) = Calendar.getInstance().apply { timeInMillis = t; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    val days = Math.round((day(ms) - day(now)) / 86_400_000.0).toInt()
    val name = when (days) { 0 -> "Today"; 1 -> "Tomorrow"; -1 -> "Yesterday"; else -> SimpleDateFormat("EEEE yyyy/MM/dd", Locale.getDefault()).format(Date(ms)) }
    if (hidden) return name
    val mins = (ms - now + 59_999L) / 60_000L
    val wait = when {
        ms <= now || mins >= 24 * 60 -> ""
        mins < 60 -> " · in $mins min"
        mins % 60 == 0L -> " · in ${mins / 60} h"
        else -> " · in ${mins / 60} h ${mins % 60} min"
    }
    return name + (if (days in -1..1) " " else ", ") + SimpleDateFormat("HH:mm", Locale.US).format(Date(ms)) + wait
}
