package com.eumeter.eusync

import androidx.compose.foundation.background
import com.eumeter.look.EuLabel
import com.eumeter.look.EuTopBar
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.dp
import com.eumeter.eusync.core.DeviceRoster

/**
 * WHAT IS CONNECTED TO YOUR RECORD.
 *
 * Every device that has ever written carries an identity, and the record
 * has always known their names — but there was nowhere to see them. "Is my
 * laptop actually syncing?" and "what is that third thing?" were questions
 * eusync held the answers to and never showed.
 *
 * Read straight from the folder, never from a registry kept alongside it,
 * and sorted by [DeviceRoster] (2026-11-26): the person's own devices; the
 * ones no longer in use (removed, replaced, never named, long quiet) folded
 * apart; and the people of each shared room under that room, as theirs.
 */
@Composable
internal fun DevicesScreen(
    /** Null while the first read is under way. */
    roster: DeviceRoster.Roster?,
    scanning: Boolean,
    busy: String?,
    error: String?,
    /** This device's own name, editable — the one identity eusync owns. */
    myDeviceName: String,
    /** This device's maker and model ("Google Pixel 8"): a detail under its name. */
    myModel: String?,
    onRescan: () -> Unit,
    onRename: () -> Unit,
    /** Remove everything one device ever wrote. Destructive, confirmed. */
    onPurge: (DeviceRoster.Entry) -> Unit,
    /** Remove a device from the record: it stands down on its next sync. */
    onRevoke: (DeviceRoster.Entry, wipeLocal: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var confirmPurge by remember { mutableStateOf<DeviceRoster.Entry?>(null) }
    var confirmRevoke by remember { mutableStateOf<DeviceRoster.Entry?>(null) }
    /** The destructive half of this screen, shut until deliberately opened.
     *  Resets on every visit — arming it is never sticky. */
    var showDangerous by remember { mutableStateOf(false) }
    /** Old devices fold shut: they are there when asked for, never in the way. */
    var showOld by remember { mutableStateOf(false) }
    val mine = roster?.mine.orEmpty()
    val old = roster?.old.orEmpty()
    val strangers = roster?.strangers.orEmpty()
    /** Every device the removal flows may name: never this one, never a room's. */
    val removable = (mine + old).filter { !it.isSelf } + strangers
    // THE FAMILY'S PAGE (docs/FAMILY_UI.md): the bar with its back arrow
    // stays put, the content scrolls under it in the 16 dp gutter.
    Column(Modifier.fillMaxSize().background(EuColors.BackgroundDeep).safeDrawingPadding()) {
    EuTopBar("Devices", onBack = onBack)
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {

        StatusLines(busy, error)

        SectionCard {
            when {
                scanning && roster == null -> Text("Reading the record…")
                mine.isEmpty() && old.isEmpty() -> {
                    Text("Nothing has written yet.", style = MaterialTheme.typography.titleMedium)
                    Hint(
                        "Once this phone — or anything else of yours — carries the record, " +
                            "it appears here by name.",
                    )
                }
                else -> {
                    Text(
                        "Your devices: ${mine.size}",
                        style = MaterialTheme.typography.titleMedium,
                        color = EuColors.OnSurfaceWarm,
                    )
                    Hint(
                        "Your phones and computers that write to your record, read from " +
                            "the folder itself. People in your shared rooms are listed " +
                            "under their room, not here.",
                    )
                }
            }
            TextButton(onClick = onRescan) { EuLabel("Check again") }
        }

        mine.forEach { d ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (d.isSelf) myDeviceName.ifBlank { d.label } else d.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (d.isSelf) EuColors.AmberGlow else EuColors.OnSurfaceWarm,
                        )
                        Hint(DeviceRoster.seenLine(d, ::agoText))
                        // The model, and the id, quietly: details for telling
                        // two alike apart, never the name.
                        Hint(
                            listOfNotNull(
                                myModel?.takeIf { d.isSelf && !it.equals(myDeviceName, true) },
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
        // Removed, replaced by a reinstall, never named, long quiet: real
        // history, never current. Folded until asked.
        if (old.isNotEmpty()) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "No longer in use: ${old.size}",
                            style = MaterialTheme.typography.titleSmall,
                            color = EuColors.OnSurfaceWarm,
                        )
                        Hint("Earlier installs, removed devices, and ones that have gone quiet.")
                    }
                    TextButton(onClick = { showOld = !showOld }) { EuLabel(if (showOld) "Hide" else "Show") }
                }
                if (showOld) old.forEach { d ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(d.label, style = MaterialTheme.typography.bodyMedium, color = EuColors.OnSurfaceMuted)
                            Hint(DeviceRoster.whyOld(d, mine + old, ::agoText))
                            Hint("id ${d.shortId}")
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
            SectionCard {
                Text(
                    "Someone else has written to your record",
                    style = MaterialTheme.typography.titleSmall,
                    color = EuColors.OnSurfaceWarm,
                )
                Hint(
                    "These devices belong to another person, yet wrote outside any shared " +
                        "room. If that isn't expected, remove them and check who the folder " +
                        "is shared with.",
                )
                strangers.forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                listOfNotNull(d.person, d.label).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Hint(
                                if (d.status == DeviceRoster.Status.REMOVED) "removed"
                                else DeviceRoster.seenLine(d, ::agoText),
                            )
                        }
                        if (d.status != DeviceRoster.Status.REMOVED) {
                            TextButton(onClick = { confirmRevoke = d }) { EuLabel("Remove…", color = EuColors.WarmError) }
                        }
                    }
                }
            }
        }

        // ── Shared rooms: other people's devices, as theirs ─────────────
        roster?.rooms?.forEach { room ->
            SectionCard {
                Text(
                    "In “${room.name}”",
                    style = MaterialTheme.typography.titleSmall,
                    color = EuColors.OnSurfaceWarm,
                )
                Hint("Other people's devices in this shared room. Not yours, and not in your record.")
                room.others.forEach { d ->
                    Column(Modifier.padding(top = 4.dp)) {
                        Text(
                            listOfNotNull(d.person ?: "Someone", d.name).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Hint(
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
        // Both of the actions below are destructive and almost never
        // wanted: one stops a device syncing, the other erases everything
        // it ever wrote. They stay shut until asked for by name.
        if (removable.isNotEmpty()) {
            if (!showDangerous) {
                SectionCard {
                    Text(
                        "Something wrong with a device?",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Hint(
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
        }

        if (removable.isNotEmpty() && showDangerous) {
            SectionCard {
                Text("Removing a device", style = MaterialTheme.typography.titleMedium)
                Hint(
                    "Removing a device tells it to stop. The next time it syncs it " +
                        "stands down, says it was removed, and stops carrying your " +
                        "record — wherever it is.",
                )
                Hint(
                    "That works because the device cooperates, which covers the " +
                        "ordinary cases: a phone you sold, a laptop you retired, " +
                        "someone who left. If you think a device is in the wrong " +
                        "hands, also change the folder's own access — remove it from " +
                        "the Drive share, or change the WebDAV password — because a " +
                        "device that has been tampered with can ignore this.",
                )
                removable.filter { it.status != DeviceRoster.Status.REMOVED }.forEach { d ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    ) {
                        Text(
                            d.label,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { confirmRevoke = d }) { EuLabel("Remove…", color = EuColors.WarmError) }
                    }
                }
            }

            // The heavier of the two, below the other, and last on the
            // screen — you reach it only by having read everything above.
            SectionCard {
                Text("Remove a device's entries", style = MaterialTheme.typography.titleMedium)
                Hint(
                    "For the bad day: a device was lost, or something wrote to your " +
                        "record that shouldn't have. This removes everything that " +
                        "device ever wrote, everywhere — your own entries are " +
                        "untouched.",
                )
                Hint("It cannot be undone. Cut the device off first, or it may write again.")
                removable.forEach { d ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    ) {
                        Text(
                            d.label,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { confirmPurge = d }) {
                            EuLabel("Remove entries", color = EuColors.WarmError)
                        }
                    }
                }
            }
        }

        confirmRevoke?.let { d ->
            var alsoWipe by remember(d.writerId) { mutableStateOf(false) }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { confirmRevoke = null },
                title = { Text("Remove ${d.label}?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "It will stop carrying your record the next time it " +
                                "syncs, and will say it was removed. Everything it " +
                                "wrote before stays in your record.",
                        )
                        if (d.status == DeviceRoster.Status.CURRENT) Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { alsoWipe = !alsoWipe },
                        ) {
                            androidx.compose.material3.Checkbox(
                                checked = alsoWipe,
                                onCheckedChange = { alsoWipe = it },
                            )
                            Text(
                                "Also ask it to delete its local copy",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Hint(
                            "This relies on that device cooperating. If it " +
                                "might not, change the folder's access as well.",
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { onRevoke(d, alsoWipe); confirmRevoke = null }) {
                        EuLabel("Remove", color = EuColors.WarmError)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmRevoke = null }) { EuLabel("Cancel") }
                },
            )
        }

        confirmPurge?.let { d ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { confirmPurge = null },
                title = { Text("Remove everything from ${d.label}?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Every entry this device wrote will be removed from your " +
                                "record, on this device and every other one it syncs " +
                                "with. Anything you wrote yourself stays.",
                        )
                        Hint(
                            "This cannot be undone. If that device still has access " +
                                "to the folder it can write again — cut it off first.",
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { onPurge(d); confirmPurge = null }) {
                        EuLabel("Remove everything", color = EuColors.WarmError)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmPurge = null }) { EuLabel("Cancel") }
                },
            )
        }

        Spacer(Modifier.height(24.dp))
    }
    }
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
