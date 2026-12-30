package com.eumeter.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.common.FamilyCapture
import com.eumeter.desk.FamilySocket
import com.eumeter.desktop.store.DesktopCapture
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow

/*
 * ANOTHER FAMILY APP ASKS TO ADD (DesktopCapture; the phone's CaptureActivity
 * dialogs, in eumeter's window): what, into which metric or tile, and
 * "without asking" for that app from now on. Not now = nothing written.
 */

// the clock hidden (EuClock): the day alone
private val whenFmt get() = java.text.SimpleDateFormat(com.eumeter.look.EuClock.pattern("EEE yyyy/MM/dd HH:mm", "EEE yyyy/MM/dd"))

@Composable
fun CaptureAskHost(store: DesktopStore) {
    val asks by DesktopCapture.asks.collectAsState()
    val ask = asks.firstOrNull() ?: return
    androidx.compose.runtime.key(ask) {
        val e = ask.entry
        val r = ask.reminder
        val set = ask.set
        // in a room's session its own metrics come first, named as the room's (an entry there goes into the room's record)
        val roomChoices = remember { if (e != null) DesktopCapture.roomDurationMetrics(ask.room) else emptyList() }
        val roomName = remember { DesktopCapture.roomName(ask.room) }
        val choices = remember { roomChoices + (if (e != null) DesktopCapture.durationMetrics(store) else DesktopCapture.reminderTiles(store)) }
        val newUid = "\u0000new"
        var into by remember { mutableStateOf(e?.metricUid?.takeIf { u -> choices.any { it.optString("uid") == u } } ?: choices.firstOrNull()?.optString("uid") ?: newUid) }
        // a set comes by itself at every save: its first Add is the yes, unless the person switches this off
        var always by remember(ask) { mutableStateOf(set != null) }
        fun decline() = DesktopCapture.notNow(store, ask, FamilySocket.err("declined"))
        AlertDialog(
            onDismissRequest = ::decline,
            title = { Text(if (e != null) "A length of time from ${ask.app}" else if (ask.add.size > 1) "${ask.add.size} reminders from ${ask.app}" else "A reminder from ${ask.app}") },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    if (e != null) {
                        Text(com.eumeter.ui.time.formatTimerWords(e.secs), style = MaterialTheme.typography.titleLarge)
                        Text(
                            (e.start?.let { whenFmt.format(java.util.Date(it)) + " – " } ?: "Ended ") + whenFmt.format(java.util.Date(e.at)) +
                                (e.note?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                        )
                    } else if (set != null) {
                        for (one in ask.add) Text("“${one.optString("text")}”", style = MaterialTheme.typography.bodyLarge)
                        Text("For the events that have a reminder; a changed or deleted event's follows it · opens it in ${ask.app}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                        )
                    } else if (r != null) {
                        Text("“${r.text}”", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            (r.at?.let { "At " + whenFmt.format(java.util.Date(it)) } ?: "No time") +
                                if (r.link.isNotBlank()) " · opens it in ${com.eumeter.common.EuLink.parse(r.link)?.app ?: ask.app}" else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                        )
                    }
                    Text("Into", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    for (m in choices) Choice(m.optString("name") + if (m in roomChoices) " · in $roomName" else "", into == m.optString("uid")) { into = m.optString("uid") }
                    // an entry goes into a metric the person already has: the "new duration metric “Stopwatch”" line is gone (Jim, 2026-11-22)
                    if (e == null) Choice("A new reminders tile on the home", into == newUid) { into = newUid }
                    else if (choices.isEmpty()) Text("There is no duration metric to put it in yet. Make one in eumeter, then send it again.",
                        style = MaterialTheme.typography.bodyMedium)
                    EuSwitchRow(
                        if (e != null) "Let ${ask.app} add entries without asking" else "Let ${ask.app} add reminders without asking",
                        always, { always = it },
                        about = (if (e != null) "Into the metric it names." else "Into the same tile, from now on.") + " Settings › Family turns it off.",
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = into.takeIf { it != newUid }
                    val reply = if (e != null) {
                        DesktopCapture.addEntry(store, e, target, ask.room)?.let { (uid, name) ->
                            if (always) DesktopCapture.allowEntries(ask.app)
                            FamilySocket.ok().put(FamilyCapture.KEY_METRIC, uid).put(FamilyCapture.KEY_METRIC_NAME, name)
                        }
                    } else {
                        var name: String? = null
                        val put = { items: List<org.json.JSONObject> -> name = DesktopCapture.addReminders(store, items, target); name != null }
                        val written = if (set != null) DesktopCapture.takeSet(store, ask.app, set, ask.byHand, put) != null else put(listOf(FamilyCapture.reminderItem(r!!)))
                        if (!written) null else {
                            val uid = target ?: DesktopCapture.reminderTiles(store).lastOrNull()?.optString("uid")
                            if (always && uid != null) DesktopCapture.allowReminders(ask.app, uid)
                            FamilySocket.ok().apply { name?.let { put(FamilyCapture.KEY_METRIC_NAME, it) } }
                        }
                    }
                    DesktopCapture.done(ask, reply ?: FamilySocket.err("failed"))
                }, enabled = e == null || into != newUid) { EuLabel("Add") }
            },
            dismissButton = { TextButton(onClick = ::decline) { EuLabel("Not now") } },
        )
    }
}

@Composable
private fun Choice(label: String, on: Boolean, pick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = pick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = on, onClick = pick)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Settings › Family: the apps allowed to add without asking (shown only when there are any), each turned off here. */
@Composable
fun FamilyCaptureSettings() {
    val allowed by DesktopCapture.allowed.collectAsState()
    if (allowed.isEmpty()) return
    Text("Family", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
    Text("These apps add to eumeter without asking. Turn one off and it asks again.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    for (key in allowed.keys.sorted()) EuSwitchRow(key, true, { if (!it) DesktopCapture.revoke(key) })
}
