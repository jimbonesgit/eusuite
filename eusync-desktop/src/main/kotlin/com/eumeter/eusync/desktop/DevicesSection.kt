package com.eumeter.eusync.desktop

import androidx.compose.foundation.clickable
import com.eumeter.look.EuLabel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.eumeter.eusync.core.DeviceRoster

/**
 * WHAT IS CONNECTED TO YOUR RECORD — a port of the phone's DevicesScreen
 * (eusync/DevicesScreen.kt), which is the spec.
 *
 * Every device that has ever written carries an identity, and the record has
 * always known their names — but on the desktop there was nowhere to see
 * them. "Is my phone actually syncing?" and "what is that third thing?" were
 * questions this app held the answers to and never showed.
 *
 * Read straight from the folder, never from a registry kept alongside it: a
 * device that has written has a journal file named after it, and the records
 * carry the names. Nothing to keep in step, nothing to go stale, and it stays
 * honest about a device that has since been lost or replaced — which is
 * exactly the one you most want to notice.
 */
@Composable
internal fun DevicesSection(
    /** Null while the first read is under way. */
    roster: DeviceRoster.Roster?,
    scanning: Boolean,
    /** This device's own name, editable — the one identity eusync owns. */
    myDeviceName: String,
    /** This computer's host name: a detail under its name, never the title. */
    myHost: String?,
    onRescan: () -> Unit,
    onRename: () -> Unit,
    /** Remove everything one device ever wrote. Destructive, confirmed. */
    onPurge: (DeviceRoster.Entry) -> Unit,
    /** Remove a device from the record: it stands down on its next sync. */
    onRevoke: (DeviceRoster.Entry, wipeLocal: Boolean) -> Unit,
) {
    var confirmPurge by remember { mutableStateOf<DeviceRoster.Entry?>(null) }
    var confirmRevoke by remember { mutableStateOf<DeviceRoster.Entry?>(null) }
    /** The destructive half of this screen, shut until deliberately opened.
     *  Resets on every visit — arming it is never sticky. */
    var showDangerous by remember { mutableStateOf(false) }
    /** Old devices fold shut: there when asked for, never in the way. */
    var showOld by remember { mutableStateOf(false) }
    val mine = roster?.mine.orEmpty()
    val old = roster?.old.orEmpty()
    val strangers = roster?.strangers.orEmpty()
    /** Every device the removal flows may name: never this one, never a room's. */
    val removable = (mine + old).filter { !it.isSelf } + strangers

    Column(verticalArrangement = Arrangement.spacedBy(10.dp2p())) {
        DeviceCard {
            when {
                scanning && roster == null -> Text("Reading the record…", color = Eu.OnSurfaceWarm)
                mine.isEmpty() && old.isEmpty() -> {
                    Text(
                        "Nothing has written yet.",
                        style = MaterialTheme.typography.titleSmall,
                        color = Eu.OnSurfaceWarm,
                    )
                    DeviceHint(
                        "Once this computer — or anything else of yours — carries " +
                            "the record, it appears here by name.",
                    )
                }
                else -> {
                    Text(
                        "Your devices: ${mine.size}",
                        style = MaterialTheme.typography.titleSmall,
                        color = Eu.OnSurfaceWarm,
                    )
                    DeviceHint(
                        "Your phones and computers that write to your record, read " +
                            "from the folder itself. People in your shared rooms are " +
                            "listed under their room, not here.",
                    )
                }
            }
            TextButton(onClick = onRescan) { EuLabel("Check again") }
        }

        mine.forEach { d ->
            DeviceCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (d.isSelf) myDeviceName.ifBlank { d.label } else d.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (d.isSelf) Eu.AmberGlow else Eu.OnSurfaceWarm,
                        )
                        DeviceHint(DeviceRoster.seenLine(d, ::agoText))
                        // The host name and the id, quietly: details for
                        // telling two alike apart, never the name.
                        DeviceHint(
                            listOfNotNull(
                                myHost?.takeIf { d.isSelf && !it.equals(myDeviceName, true) },
                                "id ${d.shortId}",
                            ).joinToString(" · "),
                        )
                    }
                    // Renaming is offered ONLY for this device. A name is
                    // authored where the device lives.
                    if (d.isSelf) {
                        TextButton(onClick = onRename) { EuLabel("Rename") }
                    }
                }
            }
        }

        // ── No longer in use ────────────────────────────────────────────
        if (old.isNotEmpty()) {
            DeviceCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "No longer in use: ${old.size}",
                            style = MaterialTheme.typography.titleSmall,
                            color = Eu.OnSurfaceWarm,
                        )
                        DeviceHint("Earlier installs, removed devices, and ones that have gone quiet.")
                    }
                    TextButton(onClick = { showOld = !showOld }) { EuLabel(if (showOld) "Hide" else "Show") }
                }
                if (showOld) old.forEach { d ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp2p()),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(d.label, style = MaterialTheme.typography.bodyMedium, color = Eu.OnSurfaceMuted)
                            DeviceHint(DeviceRoster.whyOld(d, mine + old, ::agoText))
                            DeviceHint("id ${d.shortId}")
                        }
                        if (d.status != DeviceRoster.Status.REMOVED) {
                            TextButton(onClick = { confirmRevoke = d }) { EuLabel("Remove…") }
                        }
                    }
                }
            }
        }

        // ── Someone else, in your own record ────────────────────────────
        if (strangers.isNotEmpty()) {
            DeviceCard {
                Text(
                    "Someone else has written to your record",
                    style = MaterialTheme.typography.titleSmall,
                    color = Eu.OnSurfaceWarm,
                )
                DeviceHint(
                    "These devices belong to another person, yet wrote outside any " +
                        "shared room. If that isn't expected, remove them and check who " +
                        "the folder is shared with.",
                )
                strangers.forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                listOfNotNull(d.person, d.label).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Eu.OnSurfaceWarm,
                            )
                            DeviceHint(
                                if (d.status == DeviceRoster.Status.REMOVED) "removed"
                                else DeviceRoster.seenLine(d, ::agoText),
                            )
                        }
                        if (d.status != DeviceRoster.Status.REMOVED) {
                            TextButton(onClick = { confirmRevoke = d }) { EuLabel("Remove…", color = Eu.WarmError) }
                        }
                    }
                }
            }
        }

        // ── Shared rooms: other people's devices, as theirs ─────────────
        roster?.rooms?.forEach { room ->
            DeviceCard {
                Text(
                    "In “${room.name}”",
                    style = MaterialTheme.typography.titleSmall,
                    color = Eu.OnSurfaceWarm,
                )
                DeviceHint("Other people's devices in this shared room. Not yours, and not in your record.")
                room.others.forEach { d ->
                    Column(Modifier.padding(top = 4.dp2p())) {
                        Text(
                            listOfNotNull(d.person ?: "Someone", d.name).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Eu.OnSurfaceWarm,
                        )
                        DeviceHint(
                            if (d.lastWriteMs > 0L) {
                                (if (d.status == DeviceRoster.Status.QUIET) "not seen since " else "last wrote ") +
                                    agoText(d.lastWriteMs)
                            } else "nothing written in the room yet",
                        )
                    }
                }
            }
        }

        // ── Behind a door ───────────────────────────────────────────────
        // Both of the actions below are destructive and almost never wanted.
        // They stay shut until asked for by name.
        if (removable.isNotEmpty() && !showDangerous) {
            DeviceCard {
                Text(
                    "Something wrong with a device?",
                    style = MaterialTheme.typography.titleSmall,
                    color = Eu.OnSurfaceWarm,
                )
                DeviceHint(
                    "If a device was lost, sold, or shouldn't be on your record " +
                        "any more, there are ways to remove it and to clear what " +
                        "it wrote. They can't be undone, so they stay out of the " +
                        "way until you ask.",
                )
                TextButton(onClick = { showDangerous = true }) {
                    EuLabel("Show removal options")
                }
            }
        }

        if (removable.isNotEmpty() && showDangerous) {
            DeviceCard {
                Text(
                    "Removing a device",
                    style = MaterialTheme.typography.titleSmall,
                    color = Eu.OnSurfaceWarm,
                )
                DeviceHint(
                    "Removing a device tells it to stop. The next time it syncs it " +
                        "stands down, says it was removed, and stops carrying your " +
                        "record — wherever it is.",
                )
                DeviceHint(
                    "That works because the device cooperates, which covers the " +
                        "ordinary cases: a phone you sold, a laptop you retired, " +
                        "someone who left. If you think a device is in the wrong " +
                        "hands, also change the folder's own access — remove it " +
                        "from the Drive share, or change the WebDAV password — " +
                        "because a device that has been tampered with can ignore " +
                        "this.",
                )
                removable.filter { it.status != DeviceRoster.Status.REMOVED }.forEach { d ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp2p()),
                    ) {
                        Text(
                            d.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = Eu.OnSurfaceWarm,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { confirmRevoke = d }) { EuLabel("Remove…", color = Eu.WarmError) }
                    }
                }
            }

            // The heavier of the two, below the other, and last on the
            // screen — you reach it only by having read everything above.
            DeviceCard {
                Text(
                    "Remove a device's entries",
                    style = MaterialTheme.typography.titleSmall,
                    color = Eu.OnSurfaceWarm,
                )
                DeviceHint(
                    "For the bad day: a device was lost, or something wrote to " +
                        "your record that shouldn't have. This removes everything " +
                        "that device ever wrote, everywhere — your own entries are " +
                        "untouched.",
                )
                DeviceHint(
                    "It cannot be undone. Cut the device off first, or it may " +
                        "write again.",
                )
                removable.forEach { d ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp2p()),
                    ) {
                        Text(
                            d.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = Eu.OnSurfaceWarm,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { confirmPurge = d }) {
                            EuLabel("Remove entries", color = Eu.WarmError)
                        }
                    }
                }
            }
        }
    }

    confirmRevoke?.let { d ->
        var alsoWipe by remember(d.writerId) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { confirmRevoke = null },
            title = { Text("Remove ${d.label}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp2p())) {
                    Text(
                        "It will stop carrying your record the next time it " +
                            "syncs, and will say it was removed. Everything it " +
                            "wrote before stays in your record.",
                    )
                    if (d.status == DeviceRoster.Status.CURRENT) Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { alsoWipe = !alsoWipe },
                    ) {
                        Checkbox(checked = alsoWipe, onCheckedChange = { alsoWipe = it })
                        Text(
                            "Also ask it to delete its local copy",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    DeviceHint(
                        "This relies on that device cooperating. If it " +
                            "might not, change the folder's access as well.",
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { onRevoke(d, alsoWipe); confirmRevoke = null }) {
                    EuLabel("Remove", color = Eu.WarmError)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRevoke = null }) { EuLabel("Cancel") }
            },
        )
    }

    confirmPurge?.let { d ->
        AlertDialog(
            onDismissRequest = { confirmPurge = null },
            title = { Text("Remove everything from ${d.label}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp2p())) {
                    Text(
                        "Every entry this device wrote will be removed from your " +
                            "record, on this computer and every other device it " +
                            "syncs with. Anything you wrote yourself stays.",
                    )
                    DeviceHint(
                        "This cannot be undone. If that device still has access " +
                            "to the folder it can write again — cut it off first.",
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { onPurge(d); confirmPurge = null }) {
                    EuLabel("Remove everything", color = Eu.WarmError)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmPurge = null }) { EuLabel("Cancel") }
            },
        )
    }
}

/** The surface every block here sits on — the phone's SectionCard. */
@Composable
private fun DeviceCard(
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp2p()),
        color = Eu.SurfaceDark,
    ) {
        Column(
            Modifier.padding(14.dp2p()),
            verticalArrangement = Arrangement.spacedBy(6.dp2p()),
            content = content,
        )
    }
}

/** The phone's Hint: the quiet explanatory line under a heading. */
@Composable
private fun DeviceHint(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted)
}

/** "3 days ago", "just now" — a person places time relatively, not by stamp. */
private fun agoText(ms: Long): String {
    val delta = System.currentTimeMillis() - ms
    val mins = delta / 60_000
    val hours = mins / 60
    val days = hours / 24
    // the clock hidden (eu-look EuClock): under a day, how long ago is the hour; "today" stands for it
    if (hours < 24 && com.eumeter.look.EuClock.hidden) return "today"
    return when {
        delta < 0 -> "just now"
        mins < 2 -> "just now"
        mins < 60 -> "$mins minutes ago"
        hours < 24 -> "$hours ${if (hours == 1L) "hour" else "hours"} ago"
        days < 30 -> "$days ${if (days == 1L) "day" else "days"} ago"
        else -> com.eumeter.common.EuDate.date(ms)
    }
}
