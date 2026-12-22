package com.eumeter.keys.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * TRAVEL (docs/EUSAFE.md §14.19): for a trip, everything but what the person ticks is taken off this device,
 * and nothing left here says there was more. Nothing is remembered about it either: this page keeps no state,
 * and coming back is choosing the backup folder again, which the page says before anything is done.
 *
 * It is refused, in words and before any choosing, where it would be half true: no backup folder in step (what
 * is left behind would be gone), the words not written down, or eusync on this device (which keeps the locked
 * vault in its own storage and would fetch it again).
 */
@Composable
fun TravelPage(model: LockModel, back: () -> Unit, done: () -> Unit, backup: () -> Unit) {
    val d = model.platform.deviceWord
    var asked by remember { mutableStateOf(false) }
    var refusal by remember { mutableStateOf<String?>(null) }
    var proven by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val all = remember(model.vault) { model.travelChoices() }
    // starts with the favourites ticked: what a person keeps close is what they mostly take
    var chosen by remember { mutableStateOf(all.filter { it.current.favourite }.map { it.uid }.toSet()) }
    val folder = model.record?.folderLabel.orEmpty()
    // (what an earlier visit to this page was told is not said again as if it were news)
    LaunchedEffect(Unit) { model.clearTravelWaits(); refusal = model.travelRefusal(); asked = true }
    Page("Travel", onBack = back) {
        Hint("For a trip on which this $d might be looked through: you tick what you need with you, and everything else is taken off this $d. " +
            "What is left looks like a small vault, and nothing in eusafe here says there was ever more. The rest stays whole " + (if (model.platform.eusyncHere) "in your record's folder" else "in your backup folder") + " and on your other devices.")
        if (!asked) { Hint("Looking at where your vault is kept…"); return@Page }
        val no = refusal
        if (no != null) {
            Warning(no)
            if (model.record?.folderRef.isNullOrEmpty() && model.record?.wordsKept == true)
                FilledTonalButton(onClick = backup, modifier = Modifier.fillMaxWidth()) { Label(if (model.platform.eusyncHere) "Keep it with eusync first" else "Choose a backup folder") }
            return@Page
        }
        Section("What it does not do")
        if (model.platform.eusyncHere) Hint("It is for a look at this $d. eusync here is told to let go of the locked copy it keeps and to stop fetching your vault, and it does. " +
            "But this $d still holds your vault's key, and eusync is still signed in to the folder your record syncs to, where the rest is: someone who has this $d unlocked, with time and the know-how, could fetch it again. " +
            "For a stricter trip, sign eusync out as well. eusync's own history also still says that a vault was carried, though not what is in it. " +
            "Files that were deleted may be found on a disk by someone with the tools for it.")
        else Hint("It is for a look at this $d. This $d still holds your vault's key: someone who has this $d unlocked AND gets hold of your backup folder could open the rest. " +
            "So the folder ($folder) must not travel with it. " +
            (if (model.platform.quickNeedsSecret) "If that folder is on this computer, move it to a drive that stays at home before you leave." else "If that folder is on this phone's own storage, move it off before you leave.") +
            " Files that were deleted may also be found on a disk by someone with the tools for it.")
        // WHAT IS SHARED THROUGH A ROOM goes too (Jim, 2026-12-22): said before anything is done, with what it means for the others
        if (model.sharesThroughRooms) {
            Section("What you share through a room")
            Hint("Sharing through a room is switched off on this $d for the trip, and its folder is taken off with the rest. " +
                "First eusync sends what you last changed to the people you share with; if it cannot, you are told, and nothing is taken off unless you say so. " +
                "While you are away nothing they change arrives here and nothing leaves; they and your other devices go on as before.")
        }
        Section("Coming back")
        Hint((if (model.platform.eusyncHere) "Home › Your other devices › Keep it with eusync." else "Choose the same backup folder again (Settings › Recovery).") +
            " Everything returns, and what you changed on the trip goes home with it. eusafe will not remind you: a reminder would say what this page hides." +
            (if (model.sharesThroughRooms) " Once your vault is back, eusafe's first page offers to switch sharing through a room on again: one press, and what was shared comes back by itself." else ""))
        if (!proven) {
            Reconfirm(model, "First, show it is you: this takes entries off this $d.", action = "Continue") { e -> e.fill(0); proven = true }
            return@Page
        }
        Section("What comes with you")
        if (all.isEmpty()) { Hint("There is nothing in this vault to take or leave."); return@Page }
        val tags = remember(all) { all.flatMap { it.current.tags }.distinct().take(12) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = { chosen = all.map { it.uid }.toSet() }) { Label("All") }
            TextButton(onClick = { chosen = emptySet() }) { Label("None") }
        }
        if (tags.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.forEach { t ->
                val of = all.filter { t in it.current.tags }.map { it.uid }.toSet()
                val on = of.isNotEmpty() && chosen.containsAll(of)
                FilterChip(on, onClick = { chosen = if (on) chosen - of else chosen + of }, label = { Label(t) })
            }
        }
        if (all.size > 8) SearchField(query, { query = it }, "Find an entry")
        val q = query.trim().lowercase()
        val shown = all.filter { q.isEmpty() || it.matches(q) }
        // (a long vault is thousands of rows: a list of its own that scrolls inside the page)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
            items(shown.size) { i ->
                val h = shown[i]
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(h.uid in chosen, { on -> chosen = if (on) chosen + h.uid else chosen - h.uid })
                    Column(Modifier.weight(1f)) {
                        Text(h.current.title.ifBlank { "(no name)" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (h.current.user.isNotBlank()) Text(h.current.user, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        val stay = all.count { it.uid in chosen }
        val go = all.size - stay
        Hint("${counted(stay, "entry comes", "entries come")} with you; $go ${if (go == 1) "is" else "are"} taken off this $d, with everything shared with you, the people you share with, " +
            "what eusafe remembers per site, and the earlier versions of what you take. All of it is in your backup folder.")
        // COULD NOT BE SENT FIRST: said in full, and going on is the person's own press. Nothing was taken off.
        if (model.travelWaits != null) TravelWaits(model, chosen, done)
        else if (!sure) FilledTonalButton(onClick = { sure = true }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) { Label("Take the rest off this $d") }
        else {
            Warning("Take $go ${if (go == 1) "entry" else "entries"} off this $d now? They stay in your backup folder ($folder), which is checked once more first.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { sure = false; model.travel(chosen, then = done) }, enabled = !model.busy) { Label("Take them off") }
                TextButton(onClick = { sure = false }) { Label("Not now") }
            }
        }
    }
}

/**
 * What is shared through a room could not be sent before the trip ([LockModel.travelWaits]): why, who waits for what,
 * and the three ways on, one under the other so that none is cut short on a narrow phone. Going on without sending is
 * the person's own press, never a default.
 */
@Composable
internal fun TravelWaits(model: LockModel, chosen: Set<String>, done: () -> Unit) {
    val waits = model.travelWaits ?: return
    Warning(waits)
    FilledTonalButton(onClick = { model.travel(chosen, then = done) }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) { Label("Try to send it again") }
    TextButton(onClick = { model.travel(chosen, leaveWaiting = true, then = done) }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) { Label("Take them off without sending it") }
    TextButton(onClick = { model.clearTravelWaits() }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) { Label("Not now") }
}
