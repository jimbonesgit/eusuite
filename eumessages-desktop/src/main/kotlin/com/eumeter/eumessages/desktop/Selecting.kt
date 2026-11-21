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
internal fun InboxSelectionBar(store: Store, bus: Bus?, link: Link?, selection: EuSelection<Long>, shown: List<Conv>) {
    val chips = LocalChips.current
    val picked = shown.filter { it.id in selection }
    var more by remember { mutableStateOf(false) }
    var notifying by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    val anyUnread = picked.any { it.unread > 0 }
    val allArchived = picked.isNotEmpty() && picked.all { it.archived }
    val allPinned = picked.isNotEmpty() && picked.all { it.pinned }
    fun each(end: Boolean = true, block: (Conv) -> Unit) {
        val list = picked
        if (end) selection.clear()
        for (c in list) runCatching { block(c) }
    }
    val tip = EuMouseTooltip
    EuSelectionBar(selection.size, onClose = { selection.clear() }, tooltip = tip) {
        EuIconAction(Icons.Outlined.SelectAll, "Select all", { selection.selectAll(shown.map { it.id }) },
            enabled = !EuSelections.allPicked(selection.keys, shown.map { it.id }), tooltip = tip)
        // a read of several: as Mark all read — here at once, the rest held for the chip's Undo (DeskHeldRead)
        if (anyUnread) EuIconAction(Icons.Outlined.MarkChatRead, "Mark read", {
            val list = picked
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { offerUndo(chips, store, DeskHeldRead.markAllRead(store, bus, link, null, list, emptyList())) }
        }, tooltip = tip)
        else EuIconAction(Icons.Outlined.MarkChatUnread, "Mark unread", { each(end = false) { store.markUnread(it.id) } }, tooltip = tip)
        Box {
            EuIconAction(Icons.Outlined.Notifications, "Notifications", { notifying = true }, tooltip = tip)
            DropdownMenu(expanded = notifying, onDismissRequest = { notifying = false }) {
                for ((state, label) in NotifyChoices.map { it.first to it.second }) {
                    val all = picked.isNotEmpty() && picked.all { it.notify == state }
                    DropdownMenuItem({ Text(label, color = if (all) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                        { notifying = false; each(end = false) { store.setNotify(it.id, state) } })
                }
            }
        }
        if (allArchived) EuIconAction(Icons.Outlined.Unarchive, "Unarchive", { each { store.setArchived(it.id, false) } }, tooltip = tip)
        else EuIconAction(Icons.Outlined.Archive, "Archive", { each { store.setArchived(it.id, true) } }, tooltip = tip)
        EuTooltipBox("Delete", mouse = true) { IconButton(onClick = { askDelete = true }) { EuDeleteIcon("Delete") } }
        Box {
            EuIconAction(Icons.Outlined.MoreVert, "More", { more = true }, tooltip = tip)
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                if (anyUnread && picked.any { it.unread == 0 }) DropdownMenuItem({ Text("Mark unread") }, { more = false; each(end = false) { store.markUnread(it.id) } })
                DropdownMenuItem({ Text(if (allPinned) "Unpin" else "Pin") }, { more = false; val on = !allPinned; each(end = false) { store.setPinned(it.id, on) } })
            }
        }
    }
    if (askDelete) {
        val n = picked.size
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text(if (n == 1) "Delete ${picked[0].title}?" else "Delete $n conversations?") },
            text = { Text("Their messages are removed from eumessages on this computer. Nothing changes in the apps they came from.") },
            confirmButton = { TextButton({ askDelete = false; each { store.deleteConv(it.id) } }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ askDelete = false }) { Text("Cancel") } },
        )
    }
}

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
