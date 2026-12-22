package com.eumeter.eumessages.desktop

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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuMouseTooltip
import com.eumeter.look.EuSelection
import com.eumeter.look.EuSelectionBar
import com.eumeter.look.EuSelections
import com.eumeter.look.EuTooltipBox
import com.eumeter.eumessages.MailView
import kotlinx.coroutines.launch

/**
 * READ ON THE COMPUTER, by one path: the count here goes, whatever the
 * desktop still shows for it closes ([Bus.seen]), and — for what the phone
 * carries ([Link.read]) — the phone is told, which marks it read there by the
 * phone's own route (its Reading: the phone's texts while eumessages is the
 * SMS app, a read receipt and read sync for a linked Signal, the app's own
 * "mark as read" button where the phone's switch says so). Unread is here
 * only: the phone keeps its own.
 */
internal object Reading {
    fun markRead(store: Store, bus: Bus?, link: Link?, c: Conv) {
        if (c.unread <= 0) return
        store.markRead(c.id)
        link?.read(c)
        bus?.seen(c.id)
    }
}

/**
 * SEVERAL CONVERSATIONS AT ONCE — the phone's selection (Jim, 2026-11-20:
 * "eumessages multiselect from long press on list view"), with the family's
 * bar (eu-look [EuSelectionBar]). A long press or a Ctrl+click on a row picks
 * it; then clicks pick and unpick; Close or Escape leaves.
 */
@Composable
internal fun InboxSelectionBar(
    store: Store, bus: Bus?, link: Link?, selection: EuSelection<String>, shown: List<Conv>,
    /** eumail's threads the list shows, picked like any conversation (Picks), and its door. */
    shownMail: List<MailView.Thread> = emptyList(), mail: DeskEumail? = null,
    /** Delete, by the window's one path (Deleting.kt): out of sight at once, Undo on the chip. */
    delete: (List<Conv>) -> Unit,
) {
    val chips = LocalChips.current
    val picked = com.eumeter.eumessages.Picks.convs(selection.keys, shown) { it.id }
    val pickedMail = com.eumeter.eumessages.Picks.threads(selection.keys, shownMail)
    val everything = com.eumeter.eumessages.Picks.all(shown, { it.id }, shownMail)
    var more by remember { mutableStateOf(false) }
    var notifying by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    val anyUnread = picked.any { it.unread > 0 } || pickedMail.any { it.unread > 0 }
    val anyRead = picked.any { it.unread == 0 } || pickedMail.any { it.unread == 0 }
    /** Unread again: conversations here, eumail's threads in eumail — or said that it can't. */
    fun markUnread() {
        val list = picked.filter { it.unread == 0 }; val threads = pickedMail.filter { it.unread == 0 }.map { it.id }
        // one that would not change is said, not skipped in silence
        val missed = list.count { c -> runCatching { store.markUnread(c.id) }.isFailure }
        if (missed > 0) chips.say(couldNot(missed))
        if (threads.isNotEmpty()) kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            if (mail?.canMarkRead() == true) { mail.markUnread(threads); store.bump() }
            else chips.say(com.eumeter.eumessages.ReadReach.mailLine(false))
        }
    }
    val allArchived = picked.isNotEmpty() && picked.all { it.archived }
    val allPinned = picked.isNotEmpty() && picked.all { it.pinned }
    fun each(end: Boolean = true, block: (Conv) -> Unit) {
        val list = picked
        if (end) selection.clear()
        val missed = list.count { c -> runCatching { block(c) }.isFailure }
        if (missed > 0) chips.say(couldNot(missed))
    }
    val tip = EuMouseTooltip
    EuSelectionBar(selection.size, onClose = { selection.clear() }, tooltip = tip) {
        EuIconAction(Icons.Outlined.SelectAll, "Select all", { selection.selectAll(everything) },
            enabled = !EuSelections.allPicked(selection.keys, everything), tooltip = tip)
        // a read of several: as Mark all read — here at once, the rest held for the chip's Undo (DeskHeldRead)
        if (anyUnread) EuIconAction(Icons.Outlined.MarkChatRead, "Mark read", {
            val list = picked; val threads = pickedMail
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { offerUndo(chips, store, DeskHeldRead.markAllRead(store, bus, link, mail, list, threads)) }
        }, tooltip = tip)
        else EuIconAction(Icons.Outlined.MarkChatUnread, "Mark unread", { markUnread() }, tooltip = tip)
        // what only a conversation eumessages keeps has (eumail's threads are eumail's: read / unread and open)
        if (picked.isNotEmpty()) Box {
            EuIconAction(Icons.Outlined.Notifications, "Notifications", { notifying = true }, tooltip = tip)
            DropdownMenu(expanded = notifying, onDismissRequest = { notifying = false }) {
                for ((state, label) in com.eumeter.eumessages.LaterWords.NOTIFY.map { it.first to it.second }) {
                    val all = picked.isNotEmpty() && picked.all { it.notify == state }
                    com.eumeter.look.EuMenuItem({ Text(label, color = if (all) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                        { notifying = false; each(end = false) { store.setNotify(it.id, state) } })
                }
            }
        }
        if (picked.isNotEmpty()) {
            if (allArchived) EuIconAction(Icons.Outlined.Unarchive, "Unarchive", { each { store.setArchived(it.id, false) } }, tooltip = tip)
            else EuIconAction(Icons.Outlined.Archive, "Archive", { each { store.setArchived(it.id, true) } }, tooltip = tip)
            EuTooltipBox("Delete", mouse = true) { IconButton(onClick = { askDelete = true }) { EuDeleteIcon("Delete") } }
        }
        Box {
            EuIconAction(Icons.Outlined.MoreVert, "More", { more = true }, tooltip = tip)
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                if (anyUnread && anyRead) com.eumeter.look.EuMenuItem({ Text("Mark unread") }, { more = false; markUnread() })
                if (picked.isNotEmpty()) com.eumeter.look.EuMenuItem({ Text(if (allPinned) "Unpin" else "Pin") }, { more = false; val on = !allPinned; each(end = false) { store.setPinned(it.id, on) } })
                if (pickedMail.size == 1 && picked.isEmpty()) com.eumeter.look.EuMenuItem({ Text("Open in eumail") }, { more = false; selection.clear(); mail?.open(pickedMail[0]) })
            }
        }
    }
    if (askDelete) {
        val n = picked.size
        // the family's ask (eu-look EuConfirm); after it the chip offers Undo for a few seconds (Deleting.kt)
        com.eumeter.look.EuConfirm(
            title = if (n == 1) "Delete ${picked[0].title}?" else "Delete $n conversations?", confirm = "Delete", destructive = true,
            text = "Their messages are removed from eumessages on this computer. Nothing changes in the apps they came from." +
                (if (pickedMail.isNotEmpty()) " eumail's mail is not touched." else "") + " Undo is offered for a few seconds; after that it is final.",
            onConfirm = { askDelete = false; val list = picked; selection.clear(); delete(list) }, onDismiss = { askDelete = false },
        )
    }
}

/** Said when a change to some picked conversations did not take (the store refused it). */
private fun couldNot(n: Int) = if (n == 1) "One conversation could not be changed." else "$n conversations could not be changed."

/** The chip after a read of several: where it went and what stays unread there, with Undo ([DeskHeldRead]). */
internal fun offerUndo(chips: com.eumeter.look.EuChips, store: Store, done: DeskHeldRead.Marked) {
    if (done.size > 0) chips.offer(done.words()) { DeskHeldRead.undo(store, done.batch) }
    else if (done.stays.isNotEmpty() || done.mailCant) chips.say(com.eumeter.eumessages.ReadReach.chip(0, emptyList(), done.stays, done.mailCant).substringAfter(" · ").replaceFirstChar { it.uppercase() })
}

/**
 * MARK ALL READ: every conversation the list shows (its filter, its search) and eumail's threads it shows,
 * read. An item in the gear's menu, as on the phone (Jim, 2026-11-21: "consistency for desktop of
 * course"); ghosted while nothing shown is unread. Read here at once, the rest held for the chip's Undo
 * ([DeskHeldRead]).
 */
@Composable
internal fun com.eumeter.look.EuGearMenuScope.MarkAllRead(store: Store, bus: Bus?, link: Link?, mail: DeskEumail?, shown: List<Conv>, threads: List<MailView.Thread>) {
    val chips = LocalChips.current
    val unread = shown.count { it.unread > 0 } + threads.count { it.unread > 0 }
    Action("Mark all read", enabled = unread > 0) {
        // the door to eumail may take a moment: off the window's thread
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            val done = DeskHeldRead.markAllRead(store, bus, link, mail, shown, threads)
            offerUndo(chips, store, done)
        }
    }
}
