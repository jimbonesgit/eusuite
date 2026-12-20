package com.eumeter.eumessages

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.MarkChatRead
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSelection
import com.eumeter.look.EuSelectionBar
import com.eumeter.look.EuSelections
import com.eumeter.look.EuTouchTooltip
import com.eumeter.look.EuTooltipBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * SEVERAL CONVERSATIONS AT ONCE (Jim, 2026-11-20: "eumessages multiselect
 * from long press on list view"). A long press on a row of the list picks
 * it; then taps pick and unpick; the family's selection bar (eu-look
 * [EuSelectionBar]) replaces the inbox's bar with what can be done to all
 * of them: read / unread, notifications, archive, delete, and behind More
 * select all, pin, and — for one — everything its own menu has. Close or
 * Back leaves. Mark read is a read of several: held for its chip's Undo
 * as Mark all read is ([HeldRead]), by the same rule as opening the thread.
 */
@Composable
internal fun InboxSelectionBar(
    store: Store,
    selection: EuSelection<String>,
    shown: List<Conv>,
    roomy: Boolean,
    /** eumail's threads the list shows: picked like any conversation ([Picks]). */
    shownMail: List<MailView.Thread> = emptyList(),
    oneMenu: @Composable (c: Conv, expanded: Boolean, dismiss: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chips = LocalChips.current
    val picked = Picks.convs(selection.keys, shown) { it.id }
    val pickedMail = Picks.threads(selection.keys, shownMail)
    val everything = Picks.all(shown, { it.id }, shownMail)
    var more by remember { mutableStateOf(false) }
    var notifying by remember { mutableStateOf(false) }
    var one by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    val anyUnread = picked.any { it.unread > 0 } || pickedMail.any { it.unread > 0 }
    val anyRead = picked.any { it.unread == 0 } || pickedMail.any { it.unread == 0 }
    val allArchived = picked.isNotEmpty() && picked.all { it.archived }
    val allPinned = picked.isNotEmpty() && picked.all { it.pinned }
    /** Does [block] to every picked conversation off the main thread; [end] leaves the selection (the rows may go). */
    fun each(end: Boolean = true, block: (Conv) -> Unit) {
        val list = picked
        if (end) selection.clear()
        scope.launch(Dispatchers.IO) { for (c in list) runCatching { block(c) } }
    }
    /** Unread again: conversations here (and the phone's texts), eumail's threads in eumail — or said that it can't. */
    fun markUnread() {
        val list = picked.filter { it.unread == 0 }; val threads = pickedMail.filter { it.unread == 0 }.map { it.id }
        scope.launch {
            val mailCant = withContext(Dispatchers.IO) {
                for (c in list) runCatching { Reading.markUnread(context, store, c) }
                if (threads.isEmpty()) false
                else if (!Eumail.canMarkRead(context)) true
                else { Eumail.markUnread(context, threads); store.bump(); false }
            }
            if (mailCant) chips.say(ReadReach.mailLine(false))
        }
    }
    val tip = EuTouchTooltip
    EuSelectionBar(selection.size, onClose = { selection.clear() }, tooltip = tip) {
        if (roomy) EuIconAction(Icons.Outlined.SelectAll, "Select all", { selection.selectAll(everything) },
            enabled = !EuSelections.allPicked(selection.keys, everything), tooltip = tip)
        // read while any picked is unread; once all are read, the same place turns them unread
        // a read of several: as Mark all read — here at once, the rest (eumail too) held for the chip's Undo (HeldRead)
        if (anyUnread) EuIconAction(Icons.Outlined.MarkChatRead, "Mark read", {
            val list = picked; val threads = pickedMail
            scope.launch {
                val done = withContext(Dispatchers.IO) { HeldRead.markAllRead(context, store, list, threads) }
                offerUndo(chips, context, store, done)
            }
        }, tooltip = tip)
        else EuIconAction(Icons.Outlined.MarkChatUnread, "Mark unread", { markUnread() }, tooltip = tip)
        // what only a conversation eumessages keeps has (eumail's threads are eumail's: read / unread and open)
        if (picked.isNotEmpty()) {
            Box {
                EuIconAction(Icons.Outlined.Notifications, "Notifications", { notifying = true }, tooltip = tip)
                DropdownMenu(expanded = notifying, onDismissRequest = { notifying = false }) {
                    for ((state, label) in listOf(0 to "As usual", 2 to "Always through", 1 to "Quiet")) {
                        val all = picked.isNotEmpty() && picked.all { it.notify == state }
                        EuMenuItem({ EuLabel(label, color = if (all) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                            { notifying = false; each(end = false) { store.setNotify(it.id, state) } })
                    }
                }
            }
            if (allArchived) EuIconAction(Icons.Outlined.Unarchive, "Unarchive", { each { store.setArchived(it.id, false) } }, tooltip = tip)
            else EuIconAction(Icons.Outlined.Archive, "Archive", { each { store.setArchived(it.id, true) } }, tooltip = tip)
            EuTooltipBox("Delete", mouse = false) {
                androidx.compose.material3.IconButton(onClick = { askDelete = true }) { EuDeleteIcon("Delete") }
            }
        }
        Box {
            EuIconAction(Icons.Outlined.MoreVert, "More", { more = true }, tooltip = tip)
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                if (!roomy) EuMenuItem({ EuLabel("Select all") }, { more = false; selection.selectAll(everything) },
                    enabled = !EuSelections.allPicked(selection.keys, everything))
                if (anyUnread && anyRead) EuMenuItem({ EuLabel("Mark unread") }, { more = false; markUnread() })
                if (picked.isNotEmpty()) EuMenuItem({ EuLabel(if (allPinned) "Unpin" else "Pin to top") }, { more = false; val on = !allPinned; each(end = false) { store.setPinned(it.id, on) } })
                if (picked.size == 1 && pickedMail.isEmpty()) EuMenuItem({ EuLabel("More for ${picked[0].title}…") }, { more = false; one = true })
                if (pickedMail.size == 1 && picked.isEmpty()) EuMenuItem({ EuLabel("Open in eumail") }, { more = false; selection.clear(); Eumail.open(context, pickedMail[0]) })
                // a mail row's way out of mail altogether (both of Settings › Mail's switches off; the chip has Undo)
                if (pickedMail.isNotEmpty() || picked.any { it.kind == Rules.EMAILS }) EuMenuItem({ EuLabel(MailView.STOP_TITLE) }, { more = false; selection.clear(); stopShowingMail(context, store, chips) })
            }
            picked.singleOrNull()?.let { c -> oneMenu(c, one) { one = false } }
        }
    }
    if (askDelete) {
        val n = picked.size
        val texts = picked.any { it.pkg == Sms.PKG }
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text(if (n == 1) "Delete this conversation?" else "Delete $n conversations?") },
            text = { Text(deleteWords(picked.map { it.title }, texts, from = "the apps they came from") + (if (pickedMail.isNotEmpty()) " eumail's mail is not touched." else "")) },
            // gone from the list at once; the chip that says so has Undo for its few seconds (Deleting)
            confirmButton = { TextButton({ askDelete = false; val going = picked; selection.clear(); Deleting.delete(store, chips, going) }) { EuLabel("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ askDelete = false }) { EuLabel("Cancel") } },
        )
    }
}

/**
 * WHAT DELETING SAYS, one sentence for the row menu and the selection bar
 * alike: deleting is eumessages forgetting its copy — it never deletes
 * from the phone's SMS store (Store.deleteConv touches only eumessages'
 * own tables and files), so a text conversation says exactly that.
 */
internal fun deleteWords(titles: List<String>, texts: Boolean, from: String): String {
    val what = if (titles.size == 1) "“${titles[0]}”" else "them"
    return if (texts && titles.size == 1) "Removes $what from eumessages only. The texts stay in the phone's message store, where other text apps still show them."
    else "Removes what eumessages kept of $what. Nothing changes in $from" +
        (if (texts) "; text messages stay in the phone's message store." else ".")
}

/** The chip after a read of several: where it went and what stays unread there, with Undo ([HeldRead]). */
internal fun offerUndo(chips: com.eumeter.look.EuChips, context: android.content.Context, store: Store, done: HeldRead.Marked) {
    if (done.size > 0) chips.offer(done.words()) {
        // the undo outlives whatever screen is showing by then
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { HeldRead.undo(context, store, done.batch) }
    } else if (done.stays.isNotEmpty() || done.mailCant) chips.say(ReadReach.chip(0, emptyList(), done.stays, done.mailCant).substringAfter(" · ").replaceFirstChar { it.uppercase() })
}

/**
 * MARK ALL READ (Jim, 2026-11-20: "eumessages mark all as read button
 * available"): every conversation in the list as it stands — the side, the
 * filter, the search — and eumail's threads it shows, read. Ghosted while
 * nothing there is unread.
 *
 * 2026-11-21 (Jim: "too easy to misclick and has no undo"; "do it on a 5
 * second delay so the undo can work before its sent"): an item in the gear's
 * menu, not a bar button; read here at once, the world outside told only
 * when the chip's Undo has gone ([HeldRead]). Undo puts each conversation
 * back to the unread count it had, and nothing ever left the phone.
 */
@Composable
internal fun com.eumeter.look.EuGearMenuScope.MarkAllRead(
    store: Store, shown: List<Conv>?, mail: List<MailView.Thread>, enabled: Boolean,
    /** The inbox's scope: the menu's own goes with the menu, which closes as this is pressed. */
    scope: kotlinx.coroutines.CoroutineScope,
) {
    val context = LocalContext.current.applicationContext
    val chips = LocalChips.current
    val unread = shown.orEmpty().count { it.unread > 0 } + mail.count { it.unread > 0 }
    Action("Mark all read", enabled = enabled && unread > 0) {
        val list = shown.orEmpty()
        scope.launch {
            val done = withContext(Dispatchers.IO) { HeldRead.markAllRead(context, store, list, mail) }
            offerUndo(chips, context, store, done)
        }
    }
}
