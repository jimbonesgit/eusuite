package com.eumeter.ui.routine

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.eumeter.common.AppBlocks
import com.eumeter.common.LetThrough
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuSelectionBar
import com.eumeter.look.EuSelections
import com.eumeter.ui.cabinet.FoldGroup
import com.eumeter.ui.cabinet.FoldRow
import com.eumeter.ui.cabinet.FoldSearchField
import com.eumeter.ui.cabinet.FoldedGroups
import com.eumeter.ui.cabinet.foldMatches
import com.eumeter.ui.time.TimePickerField
import kotlinx.coroutines.delay

/*
 * THE BLOCK APPS STEP (docs/ROUTINES.md §8), shared by the phone and the
 * desktop: its small editor, the app chooser, and the line a routine shows
 * while one of its blocks runs. What a device can do comes from its
 * [RoutineBlocking] (the phone's, through euhome); a computer has none and
 * keeps the step as it is.
 */

/** One app on this device, as the launcher lists it. */
data class RoutineApp(val pkg: String, val label: String)

/** Where euhome stands for blocking. */
enum class BlockReadiness { NO_EUHOME, NEEDS_ACCESS, READY }

/** The platform's side of a Block apps step (the phone: eumeter's euhome client). */
interface RoutineBlocking {
    /** This device's apps, in the launcher's order. */
    suspend fun apps(): List<RoutineApp>
    /** This device's own always-open apps beyond [AppBlocks.ALWAYS_OPEN] (its dialer, SMS app, home screens, keyboards). */
    fun essentials(): Set<String>
    /** Read afresh on each look: is euhome here, and has it the access? */
    fun readiness(): BlockReadiness
    /** Where to go for what [readiness] lacks: euhome's own page at its switch, or — absent — a way to get euhome. */
    fun setUp()
    /** The blocks routine [routineUid] has running now (euhome's word; empty when it can't be asked). */
    suspend fun active(routineUid: String): List<AppBlocks.Block>
    /**
     * End a gentle block early, the way euhome ends it (H4): this opens
     * euhome's own ask for that block, which waits out the pause "Open
     * anyway" takes; nothing ends at once from eumeter. (A firm block has
     * no End here: only euhome's screen ends it, as an emergency.)
     */
    fun end(blockId: String)
    /**
     * LET THROUGH (§8.6): the sets and people that can be chosen, and what
     * euhome has to apply a choice — names and keys only (euhome alone reads
     * contacts). Null when euhome can't be asked.
     */
    suspend fun people(): LetThrough.Offer? = null
    /** Where to go for what let through lacks: euhome's page at its section, each grant explained there. */
    fun setUpThrough() {}
}

private val PRESET_MINUTES = listOf(15, 30, 60, 120, 240)
/** Firm: how long the emergency end counts down first (Jim, 2026-11-21). */
private val EMERGENCY_MINUTES = listOf(1, 5, 15)

/**
 * A Block apps step's editor: WHAT (everything but the essentials, or a
 * chosen list blocked or allowed), FOR HOW LONG (minutes from the run, or
 * until a time), HOW FIRM. Plain until asked: the list's chooser opens
 * only for a list; euhome's state shows only while something is missing.
 */
@Composable
internal fun BlockStepDialog(
    step: RoutineStep.BlockApps,
    blocking: RoutineBlocking?,
    device: String,
    onDone: (RoutineStep.BlockApps) -> Unit,
    onDismiss: () -> Unit,
) {
    var s by remember(step) { mutableStateOf(step) }
    var picking by remember { mutableStateOf(false) }
    var pickingPeople by remember { mutableStateOf(false) }
    // let through: what euhome offers, looked at again while the section is on (a grant given meanwhile shows)
    val offer by produceState<LetThrough.Offer?>(null, blocking, s.through) {
        while (blocking != null && s.through) { value = runCatching { blocking.people() }.getOrNull(); delay(3_000L) }
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // euhome's state, looked at again every few seconds while this is open:
    // the person goes to Android's switch and comes back to a changed line.
    val readiness by produceState(blocking?.readiness(), blocking) {
        while (blocking != null) { value = blocking.readiness(); delay(2_000L) }
    }
    val listed = s.what != AppBlocks.What.ESSENTIALS
    val ready = (!listed || s.packages.isNotEmpty()) && when (s.length) {
        AppBlocks.Length.FOR -> s.minutes in 1..(AppBlocks.MAX_MS / 60_000L).toInt()
        AppBlocks.Length.UNTIL -> Routines.parseHhmm(s.until) != null
    }
    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = "Block apps",
        content = { _ ->
            Column {
                // WHO DOES IT: only while something is missing (sleek until asked).
                when {
                    blocking == null -> Note(
                        "Blocking apps runs on the phone, through euhome. On $device this step is kept as it is and skipped.",
                    )
                    readiness == BlockReadiness.NO_EUHOME -> {
                        Note("euhome keeps the apps closed: it is the small separate app that holds the phone's accesses eumeter never has. " +
                            "It isn't on $device. Without it this step does nothing; the rest of the routine still runs.")
                        TextButton(onClick = blocking::setUp) { EuLabel("Get euhome") }
                    }
                    readiness == BlockReadiness.NEEDS_ACCESS -> {
                        Note("euhome needs its “App blocking” access (in Android's Accessibility settings). " +
                            "It sees only which app comes to the front and acts only while a block runs; it reads nothing on screen.")
                        TextButton(onClick = blocking::setUp) { EuLabel("Turn on in euhome") }
                    }
                }

                EuSection("What")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(s.what == AppBlocks.What.ESSENTIALS, { s = s.copy(what = AppBlocks.What.ESSENTIALS) }, label = { EuLabel("All but essentials") })
                    FilterChip(s.what == AppBlocks.What.BLOCK, { s = s.copy(what = AppBlocks.What.BLOCK) }, label = { EuLabel("Block these") })
                    FilterChip(s.what == AppBlocks.What.ALLOW, { s = s.copy(what = AppBlocks.What.ALLOW) }, label = { EuLabel("Allow only these") })
                }
                if (listed) {
                    OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
                        EuLabel(
                            when (s.packages.size) {
                                0 -> "Choose apps…"
                                1 -> s.labels[s.packages.first()] ?: s.packages.first()
                                else -> "${s.packages.size} apps"
                            },
                        )
                    }
                }
                Note("Always open: calls and emergency calls, texts, the clock and alarms, eumeter, eutime, euhome, Android's Settings, the home screen and the keyboard.")

                Spacer(Modifier.height(12.dp))
                HowLongFields(step.id, s.length, s.minutes, s.until, "A day at most.") { l, m, u -> s = s.copy(length = l, minutes = m, until = u) }

                Spacer(Modifier.height(12.dp))
                EuSection("How firm")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(s.firm, { s = s.copy(firm = true) }, label = { EuLabel("Firm") })
                    FilterChip(!s.firm, { s = s.copy(firm = false) }, label = { EuLabel("Gentle") })
                }
                Note(
                    if (s.firm) "No way out until it ends. The essentials stay open. An emergency end is on euhome's block screen: it counts down ${Routines.minutesLabel(s.emergencyMinutes)} first, and is recorded."
                    else "A pause screen first; after ${AppBlocks.GENTLE_WAIT_S} seconds “Open anyway” opens the app for ${AppBlocks.GENTLE_PASS_MIN} minutes. Can be ended at any time.",
                )

                if (s.firm) {
                    Text("Emergency end waits", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EMERGENCY_MINUTES.forEach { m ->
                            FilterChip(s.emergencyMinutes == m, { s = s.copy(emergencyMinutes = m) }, label = { EuLabel(Routines.minutesLabel(m)) })
                        }
                    }
                }

                // LET THROUGH (§8.6): off by default — then a block only keeps apps closed.
                Spacer(Modifier.height(12.dp))
                EuSection("Calls and messages")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!s.through, { s = s.copy(through = false) }, label = { EuLabel("As usual") })
                    FilterChip(s.through, { s = s.copy(through = true) }, label = { EuLabel("Only from chosen people") })
                }
                if (!s.through) Note("Calls and messages come as usual while apps are blocked.")
                else {
                    OutlinedButton(onClick = { pickingPeople = true }, modifier = Modifier.fillMaxWidth()) {
                        EuLabel(if (s.let.isEmpty()) "Choose people and groups…" else LetThrough.describe(s.let, s.letNames))
                    }
                    Note(
                        (if (s.let.isEmpty()) "Nobody is chosen yet, so every call and message waits. " else "Calls and messages from these come as usual. ") +
                            "Everyone else's wait quietly: a call still shows but doesn't ring, a message waits in the bell, " +
                            "and when the block ends one notification says what came. Alarms always ring, and a second call from the same number within 15 minutes rings.",
                    )
                    val o = offer
                    when {
                        blocking == null -> Unit
                        o == null && readiness == BlockReadiness.READY -> Note("Asking euhome…")
                        o != null && !o.ready -> {
                            Note("euhome needs " + o.missing().let { m -> if (m.size == 1) m[0] else m.dropLast(1).joinToString(", ") + " and " + m.last() } +
                                " for this, each asked on its own page with what it is for. Without them the apps are still blocked, and calls and messages come as usual.")
                            TextButton(onClick = blocking::setUpThrough) { EuLabel("Set up in euhome") }
                        }
                    }
                }
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onDone(s) }, enabled = ready) { EuLabel("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
    if (pickingPeople) PeoplePickDialog(
        offer = offer,
        picked = s.let,
        names = s.letNames,
        onDone = { keys, names -> s = s.copy(let = keys, letNames = names); pickingPeople = false },
        onDismiss = { pickingPeople = false },
    )
    if (picking) AppPickDialog(
        title = if (s.what == AppBlocks.What.ALLOW) "Allow only these" else "Block these",
        blocking = blocking,
        picked = s.packages,
        labels = s.labels,
        onDone = { pkgs, labels -> s = s.copy(packages = pkgs, labels = labels); picking = false },
        onDismiss = { picking = false },
    )
}

/**
 * FOR HOW LONG, the one control every step with a duration uses (Block apps,
 * Hide the clock; docs/ROUTINES.md §10): for a while (presets and any number
 * of minutes) from when the routine runs, or until a time of day.
 */
@Composable
internal fun HowLongFields(
    key: Any,
    length: AppBlocks.Length,
    minutes: Int,
    until: String,
    limitNote: String,
    onChange: (AppBlocks.Length, Int, String) -> Unit,
) {
    EuSection("For how long")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(length == AppBlocks.Length.FOR, { onChange(AppBlocks.Length.FOR, minutes, until) }, label = { EuLabel("For a while") })
        FilterChip(length == AppBlocks.Length.UNTIL, { onChange(AppBlocks.Length.UNTIL, minutes, until) }, label = { EuLabel("Until a time") })
    }
    when (length) {
        AppBlocks.Length.FOR -> {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PRESET_MINUTES.forEach { m ->
                    FilterChip(minutes == m, { onChange(length, m, until) }, label = { EuLabel(Routines.minutesLabel(m)) })
                }
            }
            var text by remember(key) { mutableStateOf(minutes.toString()) }
            LaunchedEffect(minutes) { if (text.toIntOrNull() != minutes) text = minutes.toString() }
            com.eumeter.look.EuOutlinedTextField(
                value = text,
                onValueChange = { v -> text = v; v.trim().toIntOrNull()?.let { onChange(length, it, until) } },
                label = { Text("Minutes") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Note("From when the routine runs. $limitNote")
        }
        AppBlocks.Length.UNTIL -> {
            TimePickerField("Until", until) { v -> if (Routines.parseHhmm(v) != null) onChange(length, minutes, v) }
            Note("The next $until after the routine runs.")
        }
    }
}

/** A step's "for how long" is usable: 1 minute to a day, or a readable time. */
internal fun howLongReady(length: AppBlocks.Length, minutes: Int, until: String): Boolean = when (length) {
    AppBlocks.Length.FOR -> minutes in 1..(AppBlocks.MAX_MS / 60_000L).toInt()
    AppBlocks.Length.UNTIL -> Routines.parseHhmm(until) != null
}

/**
 * HIDE THE CLOCK, a step (docs/ROUTINES.md §11.4): how long, and plainly
 * what it does and does not reach.
 */
@Composable
internal fun HideClockStepDialog(
    step: RoutineStep.HideClock,
    device: String,
    onDone: (RoutineStep.HideClock) -> Unit,
    onDismiss: () -> Unit,
) {
    var s by remember(step) { mutableStateOf(step) }
    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = "Hide the clock",
        content = { _ ->
            Column {
                Note("No family app shows the time of day on $device meanwhile: eumeter, eutime, eumessages, euweather and the others show “–:–” or leave the time out; dates and lengths stay. On a phone a slim bar of their own (battery, signal) stands in for the status bar. Alarms and timers still ring, a running timer still counts, and a time you are setting still shows in its own field.")
                Spacer(Modifier.height(8.dp))
                HowLongFields(step.id, s.length, s.minutes, s.until, "A day at most.") { l, m, u -> s = s.copy(length = l, minutes = m, until = u) }
                Spacer(Modifier.height(8.dp))
                // "…and in other apps (euhome)": only where euhome is (ClockHide.outsideHost)
                com.eumeter.ui.time.ClockHideOutsideRow(s.outside, { s = s.copy(outside = it) })
                Note(
                    (if (s.outside) "" else "Outside eumeter the system's own clock (other apps' status bar, the lock screen) and other apps' notifications still show the time: those are Android's. ") +
                        "“Show the clock” ends it early: in the gear on home, and on that bar in every family app.",
                )
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onDone(s) }, enabled = howLongReady(s.length, s.minutes, s.until)) { EuLabel("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}

/**
 * THE APP CHOOSER: the launcher's own list (in its order), each with a
 * tick; Select all / Deselect all in the family's selection bar; a search.
 * The always-open apps sit in their own group, untickable. Without a list
 * (a computer) it shows what the step already names, to untick.
 */
@Composable
private fun AppPickDialog(
    title: String,
    blocking: RoutineBlocking?,
    picked: List<String>,
    labels: Map<String, String>,
    onDone: (List<String>, Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val apps by produceState<List<RoutineApp>?>(null, blocking) {
        value = blocking?.apps() ?: picked.map { RoutineApp(it, labels[it] ?: it) }
    }
    val deviceEssentials = remember(blocking) { blocking?.essentials().orEmpty() }
    var keys by remember { mutableStateOf(picked.toSet()) }
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val list = apps.orEmpty()
    // Apps the step names that this device doesn't have stay listed (by their kept name), so nothing is dropped unseen.
    val all = remember(list, picked) { list + picked.filter { p -> list.none { it.pkg == p } }.map { RoutineApp(it, labels[it] ?: it) } }
    val choosable = remember(all, deviceEssentials) { all.filterNot { AppBlocks.isEssential(it.pkg, deviceEssentials) } }
    val essential = remember(all, deviceEssentials) { all.filter { AppBlocks.isEssential(it.pkg, deviceEssentials) } }
    val shownKeys = remember(choosable, q) { choosable.filter { foldMatches(q, it.label, it.pkg) }.map { it.pkg } }
    val groups = remember(choosable, essential, q) {
        listOf(
            FoldGroup("apps", "Apps", choosable.filter { foldMatches(q, it.label, it.pkg) }, startsOpen = true),
            FoldGroup("always", "Always open", essential.filter { foldMatches(q, it.label, it.pkg) }),
        )
    }
    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = title,
        content = { _ ->
            Column {
                // THE FAMILY'S SELECTION BAR: what is picked, and the two bulk acts.
                EuSelectionBar(
                    count = keys.size,
                    onClose = { keys = keys - shownKeys.toSet() },
                    subtitle = if (q.isBlank()) null else "Select all and deselect all act on what the search shows",
                ) {
                    EuIconAction(EuIcons.Done, "Select all", onClick = { keys = keys + shownKeys }, enabled = !EuSelections.allPicked(keys, shownKeys))
                }
                Spacer(Modifier.height(6.dp))
                FoldSearchField(query, { query = it }, placeholder = "Find an app")
                Spacer(Modifier.height(6.dp))
                if (apps == null) Text("Reading this phone's apps…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else FoldedGroups(
                    groups = groups, query = q,
                    itemKey = { it.pkg },
                    maxHeight = 360.dp,
                    emptyText = "No apps to choose from here.", noMatchText = "Nothing matches “$q”.",
                ) { app ->
                    val always = AppBlocks.isEssential(app.pkg, deviceEssentials)
                    if (always) FoldRow(app.label, detail = "always open", onClick = {})
                    else FoldRow(
                        app.label,
                        onClick = { keys = EuSelections.toggle(keys, app.pkg) },
                        trailing = { Checkbox(checked = app.pkg in keys, onCheckedChange = { keys = EuSelections.toggle(keys, app.pkg) }) },
                    )
                }
            }
        },
        confirmButton = {
            FilledTonalButton(onClick = {
                // in the launcher's order; names kept for a device without the apps
                val order = all.map { it.pkg }
                val chosen = order.filter { it in keys && !AppBlocks.isEssential(it, deviceEssentials) }
                onDone(chosen, all.filter { it.pkg in chosen }.associate { it.pkg to it.label })
            }) { EuLabel("Done") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/**
 * WHO GETS THROUGH (§8.6): the person's own groups ("Family", "Friends"),
 * starred contacts and eumessages' always-through conversations as sets,
 * then people — each with a tick, Select all / Deselect all in the family's
 * selection bar, a search; the same chooser as the apps'. Names and keys
 * only, as euhome hands them; a choice it no longer knows stays listed by
 * its kept name, to untick.
 */
@Composable
private fun PeoplePickDialog(
    offer: LetThrough.Offer?,
    picked: List<String>,
    names: Map<String, String>,
    onDone: (List<String>, Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var keys by remember { mutableStateOf(picked.toSet()) }
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val offered = remember(offer) { offer?.sets.orEmpty() + offer?.people.orEmpty() }
    val kept = remember(offered, picked) {
        picked.filter { p -> offered.none { it.key == p } }.map { LetThrough.Choosable(it, names[it] ?: LetThrough.label(it)) }
    }
    val sets = remember(offer, kept) { offer?.sets.orEmpty() + kept.filter { !it.key.startsWith("p:") } }
    val people = remember(offer, kept) { offer?.people.orEmpty() + kept.filter { it.key.startsWith("p:") } }
    val all = sets + people
    val shownKeys = remember(all, q) { all.filter { foldMatches(q, it.name) }.map { it.key } }
    val groups = remember(sets, people, q) {
        listOf(
            FoldGroup("sets", "Groups", sets.filter { foldMatches(q, it.name) }, startsOpen = true),
            FoldGroup("people", "People", people.filter { foldMatches(q, it.name) }),
        )
    }
    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = "Who gets through",
        content = { _ ->
            Column {
                EuSelectionBar(
                    count = keys.size,
                    onClose = { keys = keys - shownKeys.toSet() },
                    subtitle = if (q.isBlank()) null else "Select all and deselect all act on what the search shows",
                ) {
                    EuIconAction(EuIcons.Done, "Select all", onClick = { keys = keys + shownKeys }, enabled = !EuSelections.allPicked(keys, shownKeys))
                }
                Spacer(Modifier.height(6.dp))
                FoldSearchField(query, { query = it }, placeholder = "Find a group or a person")
                Spacer(Modifier.height(6.dp))
                if (offer != null && !offer.contacts) Text(
                    "euhome may not read contacts yet, so only what was chosen before is listed. Allow it on euhome's page to choose your groups and people.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FoldedGroups(
                    groups = groups, query = q,
                    itemKey = { it.key },
                    maxHeight = 360.dp,
                    emptyText = "No groups or people to choose from here.", noMatchText = "Nothing matches “$q”.",
                ) { c ->
                    FoldRow(
                        c.name,
                        detail = if (!c.key.startsWith("p:") && c.count > 0) (if (c.count == 1) "1 person" else "${c.count} people") else "",
                        onClick = { keys = EuSelections.toggle(keys, c.key) },
                        trailing = { Checkbox(checked = c.key in keys, onCheckedChange = { keys = EuSelections.toggle(keys, c.key) }) },
                    )
                }
            }
        },
        confirmButton = {
            FilledTonalButton(onClick = {
                // sets first, then people, in euhome's order; names kept for the step's line
                val chosen = all.map { it.key }.filter { it in keys }
                onDone(chosen, all.filter { it.key in keys }.associate { it.key to it.name })
            }) { EuLabel("Done") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/**
 * A ROUTINE'S RUNNING BLOCKS, under its name in the editor: "Blocking 12
 * apps until 18:30" — and, for a gentle one, End. A firm one has no End
 * here (only euhome's block screen ends it early, as an emergency).
 */
@Composable
internal fun ActiveBlocksLine(routineUid: String, blocking: RoutineBlocking) {
    var tick by remember { mutableStateOf(0) }
    val blocks by produceState(emptyList<AppBlocks.Block>(), routineUid, tick) {
        // after End… was pressed the answer is given in euhome: looked at again sooner, so the line goes when the block does
        while (true) { value = runCatching { blocking.active(routineUid) }.getOrDefault(emptyList()); delay(if (tick > 0) 3_000L else 30_000L) }
    }
    blocks.forEach { b ->
        val end = remember(b.endAt) {
            java.time.Instant.ofEpochMilli(b.endAt).atZone(java.time.ZoneId.systemDefault()).let { "%02d:%02d".format(it.hour, it.minute) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                // the clock hidden (EuClock): euhome's own words for an end with no time
                AppBlocks.line(b, com.eumeter.look.EuClock.time(end, "its time is up")) + if (b.firm) " · firm" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f).padding(vertical = 4.dp),
            )
            // "End…": it opens euhome's ask, it does not end the block by itself
            if (!b.firm) TextButton(onClick = { blocking.end(b.id); tick++ }) { EuLabel("End…") }
        }
    }
}

/**
 * WHICH ROUTINE goes on home as a tile ("+ › More › A routine"): every
 * routine in the order it was made (never A–Z), each with what starts it.
 */
@Composable
fun RoutinePickDialog(
    routines: List<Routine>,
    onPick: (Routine) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val shown = remember(routines, q) { routines.filter { foldMatches(q, it.name) } }
    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = "A routine",
        content = { _ ->
            Column {
                Text(
                    "A tile that runs the routine now when tapped, and says when it last ran.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                if (routines.size > 8) {
                    FoldSearchField(query, { query = it }, placeholder = "Find a routine")
                    Spacer(Modifier.height(6.dp))
                }
                if (routines.isEmpty()) Text(
                    "No routines yet. Make one in Settings › Routines.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    shown.forEach { r ->
                        FoldRow(
                            r.name.ifBlank { "Untitled routine" } + if (r.enabled) "" else " (off)",
                            detail = Routines.describeTriggers(r) { null },
                            onClick = { onPick(r) },
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}
