package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.Person
import com.eumeter.keys.core.PersonCode
import com.eumeter.keys.core.ShareView
import com.eumeter.look.EuShapes

/**
 * SHARING (docs/EUSAFE.md §14.11), the same pages on the phone and the computer. The plain case is plain: who
 * shares what with you, what you share, the people you know, your own code. Everything else (a file to hand
 * over, a sealed page for someone without eusafe, leaving, renaming) is behind one "More" on its page.
 *
 * Nothing here is ordered by name: collections and people stand the most recent first.
 */

/** Ten words in two columns, selectable: they are public, and are read aloud or compared, not hidden. */
@Composable
private fun CheckWords(words: List<String>) {
    SelectionContainer {
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, EuShapes.Card).padding(14.dp)) {
            for (col in 0..1) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in col * 5 until minOf(words.size, col * 5 + 5))
                    Text("${(i + 1).toString().padStart(2)}.  ${words[i]}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
            }
        }
    }
}

private fun checkedWords(how: Pair<String, Long>): String = when (how.first) {
    "scan" -> "Checked: scanned from their own screen, ${madeWhen(how.second)}"
    "words" -> "Checked: you compared the ten words, ${madeWhen(how.second)}"
    else -> "Not checked yet"
}

/** The quiet mark on a shared entry's row: with whom, shortly. */
internal fun sharedWith(model: LockModel, v: ShareView): String {
    val others = v.members.filter { it.eKey != model.myKey() }.map { model.nameOf(it) }
    return when (others.size) { 0 -> "shared"; 1 -> "with ${others[0]}"; else -> "with ${others[0]} +${others.size - 1}" }
}

private fun membersWords(model: LockModel, v: ShareView): String {
    val others = v.members.filter { it.eKey != model.myKey() }.map { model.nameOf(it) }
    return when {
        others.isEmpty() -> "Only you so far"
        else -> "With " + others.take(3).joinToString(", ") + (if (others.size > 3) " and ${others.size - 3} more" else "")
    }
}

/** What someone else shares with this person and they have not answered: the one thing on these pages that is news. */
@Composable
private fun OfferCard(model: LockModel, v: ShareView, open: () -> Unit) {
    val owner = v.owner
    val known = owner?.let { o -> model.people().firstOrNull { it.second.eKey == o.eKey } }
    val checked = known?.let { model.checkedHow(it.first).first.isNotEmpty() } == true
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, EuShapes.Card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SelectionContainer {
            Column {
                Text("${owner?.let { model.nameOf(it) } ?: "Someone"} shares “${v.name}” with you", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text(counted(v.entries.count { !it.deleted }, "entry", "entries"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!checked) Hint("You have not checked who this is. The name is only what they typed. Before you rely on what is in it, compare the ten words with them (open it to see how).")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { model.change { it.acceptShare(v.cid) } }, enabled = !model.readOnly) { Label("Accept") }
            TextButton(onClick = open) { Label("Look first") }
            TextButton(onClick = { model.change { it.declineShare(v.cid) } }, enabled = !model.readOnly) { Label("No") }
        }
    }
}

@Composable
fun SharingPage(model: LockModel, back: () -> Unit, go: (Route) -> Unit, fromHome: Boolean = false) {
    val p = model.platform
    val vault = model.vault
    val can = !model.readOnly
    var naming by remember { mutableStateOf(false) }
    var name by remember(model.myName()) { mutableStateOf(model.myName()) }
    val here = Route.Sharing(fromHome)
    Page("Sharing", onBack = back) {
        vault.offered.forEach { v -> OfferCard(model, v) { go(Route.Collection(v.cid)) } }

        Section("Shared")
        // newest first: by when its newest key line was written
        val joined = vault.joined.sortedByDescending { it.tip?.at ?: 0L }
        if (joined.isEmpty()) Hint("Nothing is shared yet. To share one entry, open it and choose Share. For several entries with the same people, make a collection here.")
        joined.forEach { v ->
            NavRow(v.name.ifBlank { "(no name)" }, membersWords(model, v) + " · " + counted(v.entries.count { !it.deleted }, "entry", "entries"),
                if (v.shutOut) "You are no longer in it" else null) { go(Route.Collection(v.cid)) }
        }
        FilledTonalButton(onClick = { naming = true }, enabled = can) { Label("New shared collection") }

        Section("People")
        val people = model.people()
        if (people.isEmpty()) Hint("Nobody yet. To share with someone who has eusafe, add them by their code: they show it under Sharing, You.")
        people.forEach { (h, person) ->
            NavRow(h.current.title.ifBlank { person.name.ifBlank { "(no name)" } }, checkedWords(model.checkedHow(h))) { go(Route.Person(h.uid)) }
        }
        FilledTonalButton(onClick = { go(Route.AddPerson) }, enabled = can) { Label("Add a person") }

        if (p.eusyncHere) {
            Section("Through eusync")
            val on = model.peopleCarry == true
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("eusync carries what you share", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                LockSwitch(on, { model.setPeopleCarry(it) }, enabled = can)
            }
            Hint(if (on) "What you share with people travels locked through a room you both have in eusync, so offers and changes arrive by themselves. " +
                "eusync and the room's storage see that something is shared and when, never what. Which room: on each person's page."
            else "Off: what you share goes as a file you hand over, and eusync sees nothing of it. On, eusync carries it locked and it arrives by itself.")
        }

        Section("You")
        Hint("This is what someone adds you by. It holds no secret: it lets them seal things for you, and nothing else.")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.eumeter.look.EuOutlinedTextField(name, { name = it.take(64) }, label = { Label("Your name, as others will see it") }, singleLine = true, modifier = Modifier.weight(1f))
            TextButton(onClick = { model.change { it.setMyName(name) } }, enabled = can && name.trim() != model.myName()) { Label("Save") }
        }
        val code = model.myCode()
        if (code.isNotEmpty()) {
            QrCode(code, "Your code, to be scanned by the person adding you")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box1(Modifier.weight(1f)) { SelectionContainer { Text(code, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 3) } }
                IconAction(Icons.Outlined.ContentCopy, "Copy your code", onClick = { model.copy(code, sensitive = false, what = "Your code is copied") })
            }
            Text("Your ten words", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            CheckWords(model.myWords())
            Hint("When someone has added you from a code that was sent, read them these words (in person or on a call where you know the voice). " +
                "If their eusafe shows the same ten for you, they have your real code and nobody changed it on the way.")
        }

        Fold("More", "A file someone gave you, someone without eusafe, what you said no to") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Hint("A shared collection also travels as a file (.eushare), for when you and the other person have no eusync room together. It is sealed: only its members open it.")
                if (can) p.FileButton("Take in a file someone gave you") { _, open -> model.importShare(open) { go(Route.Collection(it)) } }
                NavRow("For someone without eusafe", "A sealed page: one file that opens in any browser, with twelve words you tell them") { go(Route.SealedPage(emptyList(), here)) }
                val quiet = vault.shares.filter { it.tip != null && vault.shareState(it.cid) in setOf(com.eumeter.keys.core.Sharing.DECLINED, com.eumeter.keys.core.Sharing.LEFT) }
                quiet.forEach { v -> NavRow(v.name.ifBlank { "(no name)" }, if (vault.shareState(v.cid) == com.eumeter.keys.core.Sharing.LEFT) "You left it" else "You said no") { go(Route.Collection(v.cid)) } }
                val unread = vault.shares.count { it.tip == null }
                if (unread > 0) Hint("${counted(unread, "collection is", "collections are")} on this ${p.deviceWord} that nothing here opens: nobody has sealed ${if (unread == 1) "it" else "them"} for you (yet).")
            }
        }
    }
    PeopleCarryAsk(model)
    if (naming) NameDialog("New shared collection", "Its name", "", "Make", onDismiss = { naming = false }) { n ->
        naming = false
        var cid = ""
        model.change(then = { if (cid.isNotEmpty()) go(Route.Collection(cid)) }) { cid = it.createShare(n) }
    }
}

/**
 * THE QUESTION, ONCE (Jim, 2026-12-15: "just make sure people are informed"): asked when there is a person to
 * share with and eusync is here, on whichever sharing page is open. Until yes, nothing of what is shared is
 * there for eusync. Both answers are remembered; the switch under Sharing changes it.
 */
@Composable
internal fun PeopleCarryAsk(model: LockModel) {
    if (!model.platform.eusyncHere || model.peopleCarry != null || model.readOnly || model.people().isEmpty()) return
    // BACK FROM A TRIP, OR A DEVICE NEW TO THE VAULT (2026-12-22): people here have a room chosen, and it is off on this
    // device. The same question, in the words of that case; the answer is the same switch.
    val again = model.roomsToSwitchOn
    AlertDialog(
        onDismissRequest = {},
        title = { Text(if (again) "Switch sharing through a room on again?" else "Let eusync carry what you share?") },
        text = { Text(if (again) "People you share with have a room chosen in eusync, and on this ${model.platform.deviceWord} sharing through a room is off: " +
            "it is off after Travel, and on a ${model.platform.deviceWord} that is new to your vault. Until it is on, what they change does not arrive here and what you change does not reach them.\n\n" +
            "Yes: eusync carries it again, locked, and what was shared comes back by itself. You can change this any time under Sharing."
        else "eusync will carry what you share with people, locked, so offers and changes arrive by themselves. " +
            "eusync and the storage of the room you share see that something is shared and when, never what.\n\n" +
            "Without it, sharing still works: you hand over a file. You can change this any time under Sharing.") },
        confirmButton = { TextButton(onClick = { model.setPeopleCarry(true) }) { Label("Yes") } },
        dismissButton = { TextButton(onClick = { model.setPeopleCarry(false) }) { Label("Not now") } },
    )
}

/**
 * HOW IT REACHES A PERSON, ASKED ONCE PER PERSON (Jim, 2026-12-15: "usually will be that but give users the
 * freedom"): eusafe proposes a room and never picks one in silence. [onPick]: a room's tag,
 * [com.eumeter.keys.core.Sharing.ROOM_FILE], or null for "a new room" (nothing is settled: asked again next time).
 */
@Composable
private fun RoomAskDialog(model: LockModel, h: EntryHistory, person: Person, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    val rooms = model.rooms()
    val who = h.current.title.ifBlank { person.name.ifBlank { "them" } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (rooms.size == 1) "Carry it to $who through “${rooms[0].name}”?" else "How should it reach $who?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (rooms.isEmpty()) Text("You and they have no shared room in eusync on this ${model.platform.deviceWord} yet.", style = MaterialTheme.typography.bodyMedium)
                else Text("Through a room you both have in eusync it arrives by itself, locked, and so does every later change.", style = MaterialTheme.typography.bodyMedium)
                rooms.forEachIndexed { i, r ->
                    if (i == 0) FilledTonalButton(onClick = { onPick(r.tag) }, modifier = Modifier.fillMaxWidth()) { Label("Through “${r.name}”") }
                    else TextButton(onClick = { onPick(r.tag) }) { Label("Through “${r.name}”") }
                }
                TextButton(onClick = { onPick(null) }) { Label("A new room for this (made in eusync)") }
                Text("In eusync, make a shared room with them and sync once. Then choose it on their page here. Until then it goes as a file.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { onPick(com.eumeter.keys.core.Sharing.ROOM_FILE) }) { Label("Hand it over as a file instead") }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Label("Cancel") } },
    )
}

/** Who of [people] still has to be asked how things reach them: only where eusync carries what is shared. */
internal fun roomUnasked(model: LockModel, people: List<Person>): List<Pair<EntryHistory, Person>> =
    if (model.peopleCarry != true || !model.platform.eusyncHere) emptyList()
    else model.people().filter { (_, q) -> people.any { it.eKey == q.eKey } && !model.roomAsked(q) }

/** Returns "share with these people": asks for each who was not asked, then runs the action with what was said (person uid to room). */
@Composable
private fun rememberRoomAsk(model: LockModel): (List<Person>, (Map<String, String>) -> Unit) -> Unit {
    var queue by remember { mutableStateOf(listOf<Pair<EntryHistory, Person>>()) }
    val picks = remember { LinkedHashMap<String, String>() }
    var then by remember { mutableStateOf<((Map<String, String>) -> Unit)?>(null) }
    queue.firstOrNull()?.let { (h, q) ->
        RoomAskDialog(model, h, q, onDismiss = { queue = emptyList(); then = null; picks.clear() }) { pick ->
            if (pick != null) picks[h.uid] = pick else model.platform.openEusync()
            val rest = queue.drop(1); queue = rest
            if (rest.isEmpty()) { val t = then; then = null; val said = LinkedHashMap(picks); picks.clear(); t?.invoke(said) }
        }
    }
    return { people, action ->
        val need = roomUnasked(model, people)
        if (need.isEmpty()) action(emptyMap()) else { picks.clear(); then = action; queue = need }
    }
}

@Composable
private fun Box1(modifier: Modifier, content: @Composable () -> Unit) = androidx.compose.foundation.layout.Box(modifier) { content() }

@Composable
private fun NameDialog(title: String, label: String, start: String, action: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { com.eumeter.look.EuOutlinedTextField(text, { text = it.take(64) }, label = { Label(label) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onDone(text.trim()) }, enabled = text.isNotBlank()) { Label(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Label("Cancel") } },
    )
}

/** Adding someone by their code: scanned from their own screen (checked at once), or pasted (checked when the words are compared). */
@Composable
fun AddPersonPage(model: LockModel, back: () -> Unit, done: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    var scanned by remember { mutableStateOf(false) }
    val scan = model.platform.codeScanner { t -> if (t.trim().startsWith(PersonCode.PREFIX)) { text = t.trim(); scanned = true } else model.fail("That is not a person's eusafe code.") }
    val person: Person? = remember(text) { PersonCode.parse(text.trim()) }
    val own = person != null && person.eKey == model.myKey()
    fun keep(checked: String) {
        val q = person ?: return
        var uid = ""
        model.change(then = { if (uid.isNotEmpty()) done(uid) }) { uid = it.addPerson(q, checked) }
    }
    Page("Add a person", onBack = back) {
        Hint("They open eusafe, Sharing, You. Scan the code on their screen, or have them send it to you and paste it here.")
        if (scan != null) FilledTonalButton(onClick = scan, modifier = Modifier.fillMaxWidth()) { IconLabel(Icons.Outlined.QrCodeScanner, "Scan their code") }
        com.eumeter.look.EuOutlinedTextField(text, { text = it; scanned = false }, label = { Label("Their code") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        when {
            text.isBlank() -> Unit
            person == null -> Warning("That is not a whole eusafe code. It begins with eusafe-person and is one long line; copy all of it.")
            own -> Warning("That is your own code.")
            else -> {
                Text(person.name.ifBlank { "(they gave no name)" }, style = MaterialTheme.typography.titleMedium)
                Text("Their ten words", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                CheckWords(person.words)
                Hint("A code says a name; it does not prove who sent it. Either of these does, and they are worth the same: " +
                    "you scanned it from their own screen with them beside you, or they read you their ten words and they are the ten above.")
                if (scanned) FilledTonalButton(onClick = { keep("scan") }, enabled = !model.readOnly, modifier = Modifier.fillMaxWidth()) { Label("Keep: I scanned it from their own screen") }
                FilledTonalButton(onClick = { keep("words") }, enabled = !model.readOnly, modifier = Modifier.fillMaxWidth()) { Label("Keep: they read me these ten words") }
                TextButton(onClick = { keep("") }, enabled = !model.readOnly) { Label("Keep, and check later") }
            }
        }
    }
}

@Composable
fun PersonPage(model: LockModel, uid: String, back: () -> Unit) {
    val found = model.people().firstOrNull { it.first.uid == uid }
    if (found == null) { androidx.compose.runtime.LaunchedEffect(uid) { back() }; return }
    val (h, person) = found
    var renaming by remember { mutableStateOf(false) }
    var askRemove by remember { mutableStateOf(false) }
    val how = model.checkedHow(h)
    val can = !model.readOnly
    val inWith = model.vault.shares.filter { v -> v.tip != null && v.members.any { it.eKey == person.eKey } }
    Page(h.current.title.ifBlank { person.name.ifBlank { "(no name)" } }, onBack = back) {
        if (person.name.isNotBlank() && person.name != h.current.title) Hint("They call themselves ${person.name}.")
        Text(checkedWords(how), style = MaterialTheme.typography.titleMedium)
        Text("Their ten words", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        CheckWords(person.words)
        if (how.first.isEmpty()) {
            Hint("Ask them to read you the ten words their eusafe shows under Sharing, You (in person, or on a call where you know the voice). " +
                "If they are these ten, this is their real code. If even one differs, someone changed the code on its way: remove this person and share nothing with them.")
            FilledTonalButton(onClick = { model.change { it.addPerson(person, "words") } }, enabled = can, modifier = Modifier.fillMaxWidth()) { Label("They read me these ten words") }
        }
        if (inWith.isNotEmpty()) {
            Section("Shared with them")
            inWith.forEach { v -> Text("“${v.name}”", style = MaterialTheme.typography.bodyMedium) }
        }
        if (model.platform.eusyncHere && model.peopleCarry != true) {
            Section("Through eusync")
            Hint("eusync is not carrying what you share: it goes as a file you hand over. To let it arrive by itself, turn that on under Sharing, Through eusync.")
        } else if (model.platform.eusyncHere) {
            Section("Through eusync")
            val rooms = model.rooms()
            val chosen = model.roomOf(person)
            if (rooms.isEmpty()) Hint("When you and they both have eusync and share a room in it, what you share with them arrives by itself. " +
                "eusync has not named a shared room on this ${model.platform.deviceWord} yet: one shows here after eusync has next synced it.")
            else {
                rooms.forEach { r ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            SelectionContainer { Text(r.name, style = MaterialTheme.typography.bodyLarge) }
                            if (r.tag == chosen) Text("What you share with them goes through this room", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (r.tag == chosen) TextButton(onClick = { model.change { it.setRoom(uid, com.eumeter.keys.core.Sharing.ROOM_FILE) } }, enabled = can) { Label("Stop") }
                        else TextButton(onClick = { model.change { it.setRoom(uid, r.tag) } }, enabled = can) { Label("Use") }
                    }
                }
                Hint(if (chosen.isEmpty()) "Choose the room you and they are both in. From then on, what you share with them arrives by itself each time eusync syncs, and so do their changes. Nothing to hand over."
                else "It travels locked: eusync and the room's storage see sealed lines and no more. Everyone in that room carries those lines; only the people in a collection open them.")
            }
        }
        Fold("More", "Your name for them, removing them") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { renaming = true }, enabled = can) { Label("Change your name for them") }
                TextButton(onClick = { askRemove = true }, enabled = can) { Text("Remove from your people", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) }
            }
        }
    }
    PeopleCarryAsk(model)
    if (renaming) NameDialog("Your name for them", "Name", h.current.title, "Save", onDismiss = { renaming = false }) { n ->
        renaming = false; model.change { it.addPerson(person, "", n) }
    }
    if (askRemove) AlertDialog(
        onDismissRequest = { askRemove = false },
        title = { Text("Remove from your people?") },
        text = { Text("They go from this list. This does not take them out of any collection: do that on the collection's page, where it also changes its key.") },
        confirmButton = { TextButton(onClick = { askRemove = false; model.delete(uid); back() }) { Text("Remove", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) } },
        dismissButton = { TextButton(onClick = { askRemove = false }) { Label("Cancel") } },
    )
}

/**
 * ENTRIES HIDDEN BECAUSE TWO PLACES CLAIM THEM (2026-12-25, docs/EUSAFE.md §14.51): news of its own, on home and on every
 * sheet that fills or saves, whatever else there is to say there: one short sentence for each pair of collections, what
 * it means one press under it, and the way out beside it. Leaving is asked about here in place, never in a dialog (a
 * dialog is a window of its own, which the fill sheet's guard does not see). [go]: null on a sheet, which leads nowhere.
 */
@Composable
fun HiddenAsk(model: LockModel, list: List<com.eumeter.keys.core.HiddenEntries> = model.vault.hiddenNews, go: ((Route) -> Unit)? = null) {
    for (h in list) androidx.compose.runtime.key(h.why, h.from.joinToString { it.cid }, h.shownIn?.cid) {
        // (asked in place, one at a time: leave this one, join that one again, or say that the shown ones are right)
        var leaving by remember { mutableStateOf<com.eumeter.keys.core.HiddenEntries.Place?>(null) }
        var joining by remember { mutableStateOf<com.eumeter.keys.core.HiddenEntries.Place?>(null) }
        var trusting by remember { mutableStateOf(false) }
        var more by remember { mutableStateOf(false) }
        var look by remember { mutableStateOf(false) }
        val on = MaterialTheme.colorScheme.onSecondaryContainer
        val small = MaterialTheme.typography.bodySmall
        val can = !model.busy && !model.readOnly
        val unsure = h.why == com.eumeter.keys.core.HiddenEntries.Why.UNSURE
        val places = h.from + listOfNotNull(h.shownIn)
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, EuShapes.Card).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SelectionContainer { Text(h.said, style = MaterialTheme.typography.titleSmall, color = on) }
            // WHO MADE EACH, AND SINCE WHEN (2026-12-26, §14.54): a collection's name is its owner's to change, to the other's too
            SelectionContainer { Column { places.forEach { Text(it.full, style = small, color = on) } } }
            val l = leaving; val j = joining
            when {
                l != null -> {
                    SelectionContainer { Text("Leave ${l.full}? Its entries go from your lists and nothing more is written to it from here. " +
                        (if (h.why == com.eumeter.keys.core.HiddenEntries.Why.EITHER) "The other collection's entries are back at once, and are filled once you say they are right. " else "Yours stay as they are. ") +
                        "Nothing is deleted: you can join it again on its page, under Sharing.", style = small, color = on) }
                    FilledTonalButton(onClick = { leaving = null }, modifier = Modifier.fillMaxWidth()) { Label("Stay in it") }
                    TextButton(onClick = { leaving = null; model.change { it.leaveShare(l.cid) } }, enabled = can) { Text("Leave ${l.short}", color = MaterialTheme.colorScheme.error, maxLines = 3) }
                }
                j != null -> {
                    SelectionContainer { Text("Join ${j.full} again? Then neither collection's entries of these are shown until you leave one of the two.", style = small, color = on) }
                    FilledTonalButton(onClick = { joining = null }, modifier = Modifier.fillMaxWidth()) { Label("Leave it as it is") }
                    TextButton(onClick = { joining = null; model.change { it.acceptShare(j.cid) } }, enabled = can) { Text("Join ${j.short} again", maxLines = 3) }
                }
                trusting -> {
                    SelectionContainer { Text("These are right, in ${h.shownIn?.full}? From then on they are filled like any other, and what you change in them goes to everyone in it.", style = small, color = on) }
                    FilledTonalButton(onClick = { trusting = false }, modifier = Modifier.fillMaxWidth()) { Label("Not yet") }
                    TextButton(onClick = { trusting = false; model.change { it.vouch(h.shownIn!!.cid, h.from.map { f -> f.cid }) } }, enabled = can) { Label("They are right") }
                }
                else -> {
                    if (more) SelectionContainer { Text(h.whatToDo + (if (h.titles.isEmpty()) "" else " Among them: " + h.titles.joinToString(", ") + (if (h.count > h.titles.size) ", …" else "") + "."), style = small, color = on) }
                    if (look) HiddenLook(model, h, on)
                    // (a name is somebody else's to choose and may be long: each button has a line of its own)
                    if (h.ids.isNotEmpty()) TextButton(onClick = { look = !look }) { Label(if (look) "Hide what each holds" else "Look at what each holds") }
                    if (unsure) {
                        TextButton(onClick = { trusting = true }, enabled = can) { Label("They are right…") }
                        h.from.forEach { p -> TextButton(onClick = { joining = p }, enabled = can) { Text("Join ${p.short} again…", maxLines = 3) } }
                    } else {
                        h.from.filter { !it.mine }.forEach { p -> TextButton(onClick = { leaving = p }, enabled = can) { Text("Leave ${p.short}…", maxLines = 3) } }
                        if (go != null) h.from.filter { it.mine }.forEach { p -> TextButton(onClick = { go(Route.Collection(p.cid)) }) { Text("Who is in ${p.short}", maxLines = 3) } }
                    }
                    TextButton(onClick = { more = !more }) { Label(if (more) "Less" else "What this means") }
                }
            }
        }
    }
}

/** What each of the collections holds under the first few of the ids they both claim: enough to know one's own by. No password is shown, only whether they are the same. */
@Composable
private fun HiddenLook(model: LockModel, h: com.eumeter.keys.core.HiddenEntries, on: androidx.compose.ui.graphics.Color) {
    val places = (listOfNotNull(h.shownIn) + h.from)
    SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        h.ids.take(LOOK).forEach { id ->
            val held = places.map { p -> p to (if (p.cid.isEmpty()) null else model.vault.share(p.cid)?.entries?.firstOrNull { it.uid == id }) }
            Column {
                held.forEach { (p, e) ->
                    val c = e?.current
                    Text("In ${p.short}: " + (if (c == null) "nothing" else listOf(com.eumeter.keys.core.Shown.name(c.title.ifBlank { "(no name)" }), com.eumeter.keys.core.Shown.name(c.user),
                        c.urls.firstOrNull()?.let { com.eumeter.keys.core.Import.hostOf(it) }?.let { com.eumeter.keys.core.Shown.hostShown(it, 40) }.orEmpty(),
                        model.vault.writtenBy(e).let { w -> if (w.isEmpty()) "" else "last changed by $w, ${madeWhen(c.at)}" }).filter { it.isNotBlank() }.joinToString(" · ")),
                        style = MaterialTheme.typography.bodySmall, color = on)
                }
                val pw = held.mapNotNull { it.second?.current?.password }
                if (pw.size > 1) Text(if (pw.distinct().size == 1) "Their passwords are the same." else "Their passwords differ.", style = MaterialTheme.typography.bodySmall, color = on)
            }
        }
        if (h.ids.size > LOOK) Text("and ${h.ids.size - LOOK} more", style = MaterialTheme.typography.bodySmall, color = on)
    } }
}
private const val LOOK = 6

@Composable
fun CollectionPage(model: LockModel, cid: String, back: () -> Unit, go: (Route) -> Unit) {
    val p = model.platform
    val v = model.vault.share(cid)
    if (v == null) { androidx.compose.runtime.LaunchedEffect(cid) { back() }; return }
    val state = model.vault.shareState(cid)
    val joined = state == com.eumeter.keys.core.Sharing.JOINED
    val can = !model.readOnly && !v.newer
    var removing by remember { mutableStateOf<Person?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var askLeave by remember { mutableStateOf(false) }
    var askStop by remember { mutableStateOf(false) }
    val here = Route.Collection(cid)
    val askRoom = rememberRoomAsk(model)
    Page(v.name.ifBlank { "Shared" }, onBack = back) {
        if (v.tip == null) { Hint("Nothing on this ${p.deviceWord} opens this collection: nobody has sealed it for you. Send its owner your code (Sharing, You) and ask to be added."); return@Page }
        if (v.newer) Warning("This collection was written by a newer eusafe. It is shown as far as this one reads it; update eusafe to change it.")
        if (v.shutOut) Warning("You are no longer in this collection: its owner made a new key that was not handed to you. What you had of it stays readable here. Nothing new arrives, and you cannot write to it.")
        if (!joined && !v.mine) {
            if (state.isEmpty()) OfferCard(model, v) {}
            else {
                Hint(if (state == com.eumeter.keys.core.Sharing.LEFT) "You left this collection. Its entries are not among yours." else "You said no to this collection. Its entries are not among yours.")
                FilledTonalButton(onClick = { model.change { it.acceptShare(cid) } }, enabled = can && v.member) { Label("Join after all") }
            }
        }

        Section("Who is in it")
        v.members.forEach { m ->
            val known = model.people().firstOrNull { it.second.eKey == m.eKey }
            val isOwner = m.eKey == v.owner?.eKey
            val me = m.eKey == model.myKey()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                    SelectionContainer { Text(model.nameOf(m) + (if (isOwner) " (made it)" else ""), style = MaterialTheme.typography.bodyLarge) }
                    if (!me) Text(if (known == null) "Not among your people: you have not checked who this is" else checkedWords(model.checkedHow(known.first)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!me && known == null && !model.readOnly) TextButton(onClick = { var uid = ""; model.change(then = { if (uid.isNotEmpty()) go(Route.Person(uid)) }) { uid = it.addPerson(m) } }) { Label("Check") }
                if (v.mine && !me && can) TextButton(onClick = { removing = m }) { Label("Remove") }
            }
        }
        if (v.mine && can) {
            val addable = model.people().filter { (_, q) -> v.members.none { it.eKey == q.eKey } }
            if (addable.isNotEmpty()) {
                Text("Add", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                addable.forEach { (h, q) ->
                    val checked = model.checkedHow(h).first.isNotEmpty()
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(h.current.title.ifBlank { q.name }, style = MaterialTheme.typography.bodyLarge)
                            if (!checked) Text("Not checked yet: you would be sharing with whoever sent that code", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { askRoom(listOf(q)) { said -> model.change { s -> said.forEach { (u, t) -> s.setRoom(u, t) }; s.changeShare(cid, add = listOf(q)) } } }) { Label("Add") }
                    }
                }
            } else Hint("To add someone, add them to your people first (Sharing, Add a person).")
            Hint("Everyone in it reads every entry in it, and can change and delete them. Every change is signed by who made it and kept in the entry's history.")
        } else if (!v.mine) Hint("Only ${v.owner?.let { model.nameOf(it) } ?: "whoever made it"} adds and removes people.")

        Section("In it")
        val entries = v.entries.filter { h -> !h.deleted && (!joined || model.vault.entry(h.uid)?.share == cid) }.sortedByDescending { it.current.at }
        HiddenAsk(model, model.vault.hidden.filter { x -> x.from.any { it.cid == cid } || x.shownIn?.cid == cid })
        if (entries.isEmpty()) Hint("Nothing yet. Open an entry and choose Share to put it here.")
        if (joined) entries.forEach { h -> EntryRow(h, model, copies = false) { go(Route.View(h.uid)) } }
        else entries.forEach { h -> SelectionContainer { Text(h.current.title.ifBlank { "(no name)" }, style = MaterialTheme.typography.bodyLarge) } }
        if (v.problems.isNotEmpty()) Fold("Lines that were not taken (${v.problems.size})", "Nothing is deleted; everything else is shown") {
            SelectionContainer { Column { v.problems.forEach { Text(it, style = MaterialTheme.typography.bodySmall) } } }
        }

        Section("How it gets to them")
        val carrying = model.roomsCarrying(cid)
        val files: @Composable () -> Unit = {
            p.SaveButton("Save it as a file to hand over", (v.name.ifBlank { "shared" }).replace(Regex("[^\\p{L}\\p{N} _.-]"), "_").take(40) + ".eushare", weighty = false, enabled = true,
            make = { model.exportShare(cid) }, onDone = { w, e -> if (w != null) model.notice = "Saved: $w" else if (e != null) model.fail("Not saved: $e.") })
            if (!model.readOnly) p.FileButton("Take in their file") { _, open -> model.importShare(open) }
        }
        val own = if (model.withEusync) "Your own devices get this collection with your vault, through eusync. " else "Your own devices get this collection with your vault's backup folder. "
        if (carrying.isNotEmpty()) {
            Hint(own + "To the other people it goes by itself through eusync, by the room " + carrying.joinToString(", ") { "“$it”" } +
                ": each change arrives the next time eusync has synced on both sides, sealed all the way. Nothing to hand over.")
            val outside = v.members.filter { it.eKey != model.myKey() }.filter { m -> model.people().firstOrNull { it.second.eKey == m.eKey }?.let { model.roomOf(it.second) }.isNullOrEmpty() }
            if (v.mine && outside.isNotEmpty()) Hint("No room is chosen for " + outside.joinToString(", ") { model.nameOf(it) } + ". If they are in that room too it reaches them the same way; if not, hand them the file (More).")
        } else {
            Hint(own + "To the other people it goes as a file: save it here and send it any way you like. It is sealed, and only the people in it open it. " +
                "After a change on either side, hand the file over again; when both changed, both changes are kept." +
                (if (p.eusyncHere) " If you and they share a room in eusync, choose it on their page (Sharing, the person) and it arrives by itself from then on." else ""))
            files()
        }

        Fold("More", if (carrying.isNotEmpty()) "Handing it over as a file, " + (if (v.mine) "its name, ending it" else "leaving it") else if (v.mine) "Its name, ending it" else "Leaving it") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (carrying.isNotEmpty()) {
                    Hint("For someone without eusync, or not in that room: save it as a file and send it any way you like. It is sealed, and only the people in it open it.")
                    files()
                }
                if (v.mine) {
                    TextButton(onClick = { renaming = true }, enabled = can) { Label("Change its name") }
                    TextButton(onClick = { askStop = true }, enabled = can) { Text("Stop sharing", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) }
                } else if (joined) TextButton(onClick = { askLeave = true }, enabled = !model.readOnly) { Text("Leave", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) }
                Hint("Its name in its files: $cid. It is no secret.")
            }
        }
    }
    PeopleCarryAsk(model)
    removing?.let { m ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${model.nameOf(m)}?") },
            text = { Text("From now on a new key is used that they are not handed, so they read nothing that is written after. " +
                "They keep everything they have already seen: removing cannot take that back. Change any password in it that matters.") },
            confirmButton = { TextButton(onClick = { removing = null; model.change { it.changeShare(cid, remove = setOf(m.eKey)) } }) { Text("Remove", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Label("Cancel") } },
        )
    }
    if (renaming) NameDialog("Change its name", "Name", v.name, "Save", onDismiss = { renaming = false }) { n -> renaming = false; model.change { it.changeShare(cid, name = n) } }
    if (askLeave) AlertDialog(
        onDismissRequest = { askLeave = false },
        title = { Text("Leave “${v.name}”?") },
        text = { Text("Its entries go from your lists and nothing more is written to it from here. Its owner still counts you in until they remove you; you can join again from Sharing, More.") },
        confirmButton = { TextButton(onClick = { askLeave = false; model.change(then = back) { it.leaveShare(cid) } }) { Text("Leave", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) } },
        dismissButton = { TextButton(onClick = { askLeave = false }) { Label("Cancel") } },
    )
    if (askStop) AlertDialog(
        onDismissRequest = { askStop = false },
        title = { Text("Stop sharing “${v.name}”?") },
        text = { Text("Every entry in it comes back into your vault alone, and everyone else is removed. They keep what they have already seen: change any password in it that matters.") },
        confirmButton = { TextButton(onClick = { askStop = false; model.change(then = back) { it.stopSharing(cid) } }) { Text("Stop sharing", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) } },
        dismissButton = { TextButton(onClick = { askStop = false }) { Label("Cancel") } },
    )
}

/** "Share" on one entry: with people (a collection of one), into a collection there is, or as a sealed page for someone without eusafe. */
@Composable
fun ShareEntryPage(model: LockModel, uid: String, back: () -> Unit, go: (Route) -> Unit) {
    val h: EntryHistory? = model.vault.entry(uid)
    if (h == null) { androidx.compose.runtime.LaunchedEffect(uid) { back() }; return }
    val can = !model.readOnly
    val here = Route.ShareEntry(uid)
    val title = h.current.title.ifBlank { "(no name)" }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    val askRoom = rememberRoomAsk(model)
    PeopleCarryAsk(model)
    Page("Share “$title”", onBack = back) {
        val inShare = h.share?.let { model.vault.share(it) }
        if (inShare != null) {
            Hint("This entry is shared: it is in “${inShare.name}”. ${membersWords(model, inShare)}.")
            NavRow("“${inShare.name}”", "Who is in it, handing it over") { go(Route.Collection(inShare.cid)) }
            if (can && inShare.canWrite) {
                TextButton(onClick = { var to = ""; model.change(then = { if (to.isNotEmpty()) go(Route.View(to)) }) { to = it.moveToVault(uid) } }) { Label("Take it back into your vault alone") }
                Hint("It is yours alone again, where it was. The others no longer have it among their entries; they keep what they have already seen.")
            }
        } else {
            val people = model.people()
            Section("With people who have eusafe")
            if (people.isEmpty()) {
                Hint("Add the person first: they show you their code under Sharing, You.")
                FilledTonalButton(onClick = { go(Route.AddPerson) }, enabled = can) { Label("Add a person") }
            } else {
                people.forEach { (ph, q) ->
                    val checked = model.checkedHow(ph).first.isNotEmpty()
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(q.eKey in chosen, { on -> chosen = if (on) chosen + q.eKey else chosen - q.eKey }, enabled = can)
                        Column(Modifier.weight(1f)) {
                            Text(ph.current.title.ifBlank { q.name }, style = MaterialTheme.typography.bodyLarge)
                            if (!checked) Text("Not checked yet: you would be sharing with whoever sent that code", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                FilledTonalButton(onClick = {
                    val with = people.map { it.second }.filter { it.eKey in chosen }
                    askRoom(with) { said ->
                        var cid = ""
                        model.change(then = { if (cid.isNotEmpty()) go(Route.Collection(cid)) }) { s -> said.forEach { (u, t) -> s.setRoom(u, t) }; cid = s.shareEntry(uid, with) }
                    }
                }, enabled = can && chosen.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Label("Share") }
                Hint("It stays one entry, in your lists, in search and in filling as before, now marked as shared. They can read it, change it and delete it, and you see who did. " +
                    "Its earlier history stays with it on your side only. Stop sharing brings it back as yours alone. Files and passkeys are not shared.")
            }
            val into = model.vault.joined.filter { it.canWrite && !it.single && !it.newer }.sortedByDescending { it.tip?.at ?: 0L }
            if (into.isNotEmpty()) {
                Section("Into a collection")
                into.forEach { v ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(v.name, style = MaterialTheme.typography.bodyLarge)
                            Text(membersWords(model, v), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { model.change(then = { go(Route.Collection(v.cid)) }) { it.moveToShare(uid, v.cid) } }, enabled = can) { Label("Put it there") }
                    }
                }
            }
        }
        Fold("More", "Someone without eusafe") {
            NavRow("A sealed page", "One file that opens in any browser, with twelve words you tell them. A copy: the entry stays yours alone.") { go(Route.SealedPage(listOf(uid), here)) }
        }
    }
}

private val UNTIL_DAYS = listOf(1, 7, 30, 0)

/** A sealed page for someone without eusafe ([com.eumeter.keys.core.Outsider]): what goes in, the twelve words, the file. */
@Composable
fun SealedPagePage(model: LockModel, uids: List<String>, back: () -> Unit) {
    val p = model.platform
    var proven by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(uids.toSet()) }
    var note by remember { mutableStateOf("") }
    var days by remember { mutableStateOf(7) }
    var made by remember { mutableStateOf<com.eumeter.keys.core.Outsider.Made?>(null) }
    var saved by remember { mutableStateOf<String?>(null) }
    val day = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date()) }
    Page("A sealed page", onBack = back) {
        val m = made
        if (m != null) {
            Text("1. Save the file and send it", style = MaterialTheme.typography.titleMedium)
            saved?.let { Hint(it) }
            p.SaveButton("Save the sealed page", "eusafe-sealed-$day.html", weighty = false, enabled = true,
                make = { m.html.toByteArray(Charsets.UTF_8) }, onDone = { w, e -> if (w != null) saved = "Saved: $w" else if (e != null) model.fail("Not saved: $e.") })
            Text("2. Tell them these twelve words another way", style = MaterialTheme.typography.titleMedium)
            WordGrid(m.code.split(' '))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Say them, or send them in a different app than the file.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                IconAction(Icons.Outlined.ContentCopy, "Copy the twelve words", onClick = { model.copy(m.code, sensitive = true, what = "The twelve words are copied") })
            }
            Warning("Whoever has the file and the words reads everything in it, and it cannot be taken back. eusafe does not keep the words: they are shown here only, now.")
            Hint("They open the file in any browser and type the words. The page asks nothing of the internet and works offline." +
                (if (days > 0) " After ${counted(days, "day", "days")} the page declines to open; someone who kept the file and the words could still open it with other tools, so the date is a courtesy, not a lock." else ""))
            return@Page
        }
        Hint("For someone who does not have eusafe: one file that opens in any browser, and twelve words that open it. A copy of what you choose; nothing in your vault changes.")
        if (!proven) {
            Reconfirm(model, "First, show it is you: a sealed page takes passwords out of eusafe.", action = "Continue") { e -> e.fill(0); proven = true }
            return@Page
        }
        Section("What goes in")
        val all = model.byUse(model.vault.kept)
        if (uids.isNotEmpty()) all.filter { it.uid in uids }.forEach { h -> Text(h.current.title.ifBlank { "(no name)" }, style = MaterialTheme.typography.bodyLarge) }
        else all.forEach { h ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(h.uid in chosen, { on -> chosen = if (on) chosen + h.uid else chosen - h.uid })
                Text(h.current.title.ifBlank { "(no name)" }, modifier = Modifier.weight(1f))
            }
        }
        Hint("Usernames, passwords, websites, notes and fields go in; one-time code keys too. Files and passkeys do not.")
        com.eumeter.look.EuOutlinedTextField(note, { note = it.take(2000) }, label = { Label("A note for them (sealed too)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        Text("The page opens for", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            UNTIL_DAYS.forEach { d ->
                androidx.compose.material3.FilterChip(days == d, onClick = { days = d }, label = { Label(when (d) { 0 -> "No end"; 1 -> "1 day"; else -> "$d days" }) })
            }
        }
        FilledTonalButton(onClick = {
            val until = if (days > 0) System.currentTimeMillis() + days * 86_400_000L else null
            made = model.sealedPage(all.map { it.uid }.filter { it in chosen }, note.trim(), until)
        }, enabled = chosen.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Label("Make the sealed page") }
    }
}
