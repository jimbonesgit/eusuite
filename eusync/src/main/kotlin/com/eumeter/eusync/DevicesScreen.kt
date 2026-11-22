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
import com.eumeter.eusync.core.WriterNames

/**
 * WHAT IS CONNECTED TO YOUR RECORD.
 *
 * Every device that has ever written carries an identity, and the record
 * has always known their names — but there was nowhere to see them. "Is my
 * laptop actually syncing?" and "what is that third thing?" were questions
 * eusync held the answers to and never showed.
 *
 * Read straight from the folder, never from a registry kept alongside it:
 * a device that has written has a journal file named after it, and the
 * records carry the names. Nothing to keep in step, nothing to go stale,
 * and it stays honest about a device that has since been lost or replaced —
 * which is exactly the one you most want to notice.
 */
@Composable
internal fun DevicesScreen(
    devices: List<WriterNames.Device>,
    scanning: Boolean,
    busy: String?,
    error: String?,
    /** This device's own name, editable — the one identity eusync owns. */
    myDeviceName: String,
    onRescan: () -> Unit,
    onRename: () -> Unit,
    /** Remove everything one device ever wrote. Destructive, confirmed. */
    onPurge: (WriterNames.Device) -> Unit,
    /** Remove a device from the record: it stands down on its next sync. */
    onRevoke: (WriterNames.Device, wipeLocal: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var confirmPurge by remember { mutableStateOf<WriterNames.Device?>(null) }
    var confirmRevoke by remember { mutableStateOf<WriterNames.Device?>(null) }
    /** The destructive half of this screen, shut until deliberately opened.
     *  Resets on every visit — arming it is never sticky. */
    var showDangerous by remember { mutableStateOf(false) }
    // THE FAMILY'S PAGE (docs/FAMILY_UI.md): the bar with its back arrow
    // stays put, the content scrolls under it in the 16 dp gutter. (The
    // body below keeps its old indent on purpose — one less thing moved.)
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
                scanning -> Text("Reading the record…")
                devices.isEmpty() -> {
                    Text("Nothing has written yet.", style = MaterialTheme.typography.titleMedium)
                    Hint(
                        "Once this phone — or anything else — carries the record, " +
                            "it appears here by name.",
                    )
                }
                else -> {
                    Text(
                        "${devices.size} ${if (devices.size == 1) "device" else "devices"}",
                        style = MaterialTheme.typography.titleMedium,
                        color = EuColors.OnSurfaceWarm,
                    )
                    Hint(
                        "Everything that has written to your record. Read from the " +
                            "folder itself, so this is what is actually there.",
                    )
                }
            }
            TextButton(onClick = onRescan) { EuLabel("Check again") }
        }

        devices.forEach { d ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            d.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (d.isSelf) EuColors.AmberGlow else EuColors.OnSurfaceWarm,
                        )
                        Hint(
                            buildString {
                                if (d.isSelf) append("this device")
                                if (d.lastWriteMs > 0L) {
                                    if (isNotEmpty()) append(" · ")
                                    append("last wrote ").append(agoText(d.lastWriteMs))
                                } else if (!d.isSelf) {
                                    if (isNotEmpty()) append(" · ")
                                    append("hasn't written yet")
                                }
                            },
                        )
                        // The id, quietly. Two devices someone named the
                        // same thing are still told apart by this, and it
                        // is what appears in a conflict or a journal name.
                        Hint("id ${d.writerId.take(8)}")
                        if (d.unnamed) {
                            Hint(
                                "No name recorded for this one. It will name " +
                                    "itself the next time it writes.",
                            )
                        }
                    }
                    // Renaming is offered ONLY for this device. A name is
                    // authored where the device lives — eusync cannot rename
                    // someone else's phone, and pretending otherwise would
                    // put a control here that silently does nothing.
                    if (d.isSelf) {
                        TextButton(onClick = onRename) { EuLabel("Rename") }
                    }
                }
            }
        }

        // ── Behind a door ───────────────────────────────────────────────
        // Both of the actions below are destructive and almost never
        // wanted: one stops a device syncing, the other erases everything
        // it ever wrote. Neither should be a tap away from a screen people
        // open to read a list of names, so they stay shut until asked for
        // by name — an accidental brush cannot reach them.
        if (devices.any { !it.isSelf }) {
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

        if (devices.any { !it.isSelf } && showDangerous) {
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
                devices.filter { !it.isSelf }.forEach { d ->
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
                devices.filter { !it.isSelf }.forEach { d ->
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
                        Row(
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
                            "Both of these rely on that device cooperating. If it " +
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
        else -> java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault())
            .format(java.util.Date(ms))
    }
}
