package com.eumeter.euclock

import com.eumeter.look.LocalEuOpen
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.Upcoming
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitch
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import kotlinx.coroutines.launch

/** A metric of eumeter's, on its own page: the link behind every run's "In Reading". */
fun metricLink(uid: String, name: String) = EuLink(EuApps.EUMETER.name, "metric", uid, name)

/** "Open in eumeter", a quiet button for wherever a metric of eumeter's is named. */
@Composable
fun OpenMetric(uid: String, name: String) {
    val open = LocalEuOpen.current
    if (uid.isNotBlank()) TextButton(onClick = { open(metricLink(uid, name)) }, contentPadding = PaddingValues(horizontal = 4.dp)) { EuLabel("Open in eumeter") }
}

/**
 * ONE ALARM OR REMINDER, LOOKED AT (Jim, 2026-12-20: the links between the
 * apps "where they already appear being most sensible"): where a tap on it in
 * eucalendar, eumeter or a home tile lands. It says when it rings next and
 * how it repeats, its switch, and, for a set, every reminder in it with the
 * one that was tapped marked. Changing it is one step further (Edit). It used
 * to open the editor, and a set's editor did not even show its reminders.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.RingPage(uid: String, line: Int?, listing: FamilyClock.Listing?, eumeter: Boolean?, clocks: Clocks, place: EditorPlace,
                         onEdit: (FamilyClock.Item) -> Unit, onBack: () -> Unit, say: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val now = rememberSecond()
    val open = LocalEuOpen.current
    val item = listing?.items?.firstOrNull { it.uid == uid }
    val mine = eumeter == true && !clocks.isOwn(uid)
    // A REMINDER IS SHOWN WHOLE AND CHANGED HERE (2026-12-20): the family's one page for it, over eumeter's own manager
    if (mine && item?.kind == FamilyClock.Kind.REMINDER) {
        ReminderHere(item, line, clocks, place, onBack, say, Modifier.weight(1f))
        return
    }
    fun edit(i: FamilyClock.Item) = if (i.manager) place.openInEumeter(i, EumeterView.REMINDERS) else onEdit(i)
    EuTopBar(item?.let(::itemTitle) ?: "Not here any more", onBack = onBack) {
        if (item != null) IconButton(onClick = { edit(item) }) { Icon(EuIcons.Edit, if (item.manager) "Edit in eumeter" else "Edit") }
    }
    if (item == null) {
        Text(if (listing == null) "Asking eumeter…" else "It has been deleted or archived since.", Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        return
    }
    fun arm(on: Boolean, index: Int? = null) {
        scope.launch { if (!clocks.arm(item.uid, on, index)) say("It wasn't switched ${if (on) "on" else "off"}: " + if (mine) "eumeter didn't take the change." else "the change couldn't be kept.") }
    }
    @Composable fun link(l: FamilyClock.Line) {
        val to = EuLink.parse(l.link) ?: return
        TextButton(onClick = { open(to) }, contentPadding = PaddingValues(horizontal = 4.dp)) { EuLabel("Open in ${to.app}") }
    }
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
        SelectionContainer(Modifier.padding(horizontal = 16.dp)) {
            Column {
                val over = if (item.next == null && !item.manager) Upcoming.overdueAt(item.lines.singleOrNull()?.time ?: item.times.singleOrNull(), now) else null
                Text(
                    when {
                        item.ringing -> "Ringing now"
                        item.next != null -> whenText(item.next!!, now).replaceFirstChar { it.uppercase() }
                        over != null -> "Overdue"
                        item.armed -> "Nothing to come"
                        else -> "Off"
                    },
                    style = MaterialTheme.typography.headlineSmall, color = if (item.ringing || over != null) c.error else if (item.next != null) c.onSurface else c.onSurfaceVariant,
                )
                if (item.summary.isNotBlank()) Text(item.summary, style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                val words = item.lines.singleOrNull()?.text?.trim().orEmpty()
                if (!item.manager && words.isNotBlank() && words != itemTitle(item)) { Spacer(Modifier.height(10.dp)); Text(words, style = MaterialTheme.typography.bodyLarge) }
                if (item.message.isNotBlank()) { Spacer(Modifier.height(10.dp)); Text(item.message, style = MaterialTheme.typography.bodyLarge) }
                if (item.snooze.isNotEmpty()) { Spacer(Modifier.height(10.dp)); Text("Snooze: " + item.snooze.joinToString(", ") + " min", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
            }
        }
        if (item.manager) {
            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            // the one that was tapped first, then by when they come; the ones with nothing to come last
            for (l in item.lines.sortedWith(compareBy({ it.index != line }, { !it.armed || it.next == null }, { it.next ?: Long.MAX_VALUE }))) {
                val asked = l.index == line
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp).clip(RoundedCornerShape(12.dp))
                    .then(if (asked) Modifier.background(c.secondaryContainer) else Modifier).padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SelectionContainer(Modifier.weight(1f)) {
                            Column {
                                Text(l.text.ifBlank { "Reminder" }, style = MaterialTheme.typography.bodyLarge, color = if (l.armed) c.onSurface else c.onSurfaceVariant)
                                val over = if (l.next == null) Upcoming.overdueAt(l.time, now) else null
                                Text(listOfNotNull(if (l.armed && l.next != null) whenText(l.next!!, now) else null, if (over != null) "Overdue" else null,
                                    l.time?.let { FamilyClock.describe(it) } ?: "No time".takeIf { l.next == null }).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall, color = if (over != null) c.error else c.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        EuSwitch(checked = l.armed, onCheckedChange = { arm(it, l.index) })
                    }
                    if (l.link.isNotBlank()) link(l)
                }
            }
            HorizontalDivider()
        } else {
            EuSwitchRow("On", item.armed, { arm(it) }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            item.lines.singleOrNull()?.takeIf { it.link.isNotBlank() }?.let { Row(Modifier.padding(horizontal = 12.dp)) { link(it) } }
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { edit(item) }) { EuLabel(if (item.manager) "Edit in eumeter" else "Edit") }
            if (mine) TextButton(onClick = { place.openInEumeter(item, EumeterView.DATA) }) { EuLabel("Open its data in eumeter") }
        }
    }
}

/** eumeter's reminder or set of reminders on the family's one page (ui-core FamilyReminderPage), with eutime's own ways at its foot: onto a home, and delete. */
@Composable
private fun ReminderHere(item: FamilyClock.Item, line: Int?, clocks: Clocks, place: EditorPlace, onBack: () -> Unit, say: (String) -> Unit, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf(false) }
    com.eumeter.ui.reminder.FamilyReminderPage(
        uid = item.uid, line = line, words = line?.let { l -> item.lines.firstOrNull { it.index == l }?.text }, at = null,
        ask = { clocks.reminders(it) }, onBack = { scope.launch { clocks.refresh() }; onBack() },
        onOpenEumeter = { place.openInEumeter(item, EumeterView.REMINDERS) }, say = say, modifier = modifier,
        foot = { name ->
            if (!item.tile) PutOnHome(clocks, FamilyClock.itemLink(item.uid), name.ifBlank { itemTitle(item) })
            TextButton(onClick = { deleting = true }) { EuLabel(if (item.manager) "Delete this set" else "Delete", color = MaterialTheme.colorScheme.error) }
        },
    )
    if (deleting) com.eumeter.look.EuConfirm(
        title = "Delete ${itemTitle(item)}?", confirm = "Delete", destructive = true,
        text = "It is archived in eumeter and stops reminding. It can be brought back from eumeter's archive, with its history.",
        onConfirm = { deleting = false; scope.launch { if (clocks.delete(item)) onBack() else say("It wasn't deleted: " + place.eumeterGone) } },
        onDismiss = { deleting = false },
    )
}
