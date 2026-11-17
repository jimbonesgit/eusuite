package com.eumeter.desktop.ui

import com.eumeter.ui.files.EuLabel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.PanelOps
import com.eumeter.desktop.store.Prefs
import org.json.JSONObject
import java.io.File

/**
 * MOVING A PANEL INTO A ROOM — deliberately, never accidentally (Jim:
 * "don't want anyone to ever do it accidentally, only fully informed").
 *
 * The gesture is pick-up-and-place: hold (or right-click) a panel on the
 * home grid to lift it, then click a room's door. What follows is this
 * flow: a choice between the two things "into a room" can actually mean,
 * and — for the one with consequences — a second screen that spells every
 * consequence out before anything moves. The intent is not to discourage
 * the move; it is exactly what shared rooms are for. It is to make sure
 * the person doing it knows precisely what it does.
 */

/** The panel being carried across the grid. */
data class CarriedPanel(
    val panelId: Long,
    val label: String,
    /** All metric uids on the panel (compounds carry several). */
    val metricUids: List<String>,
    /** Set when the panel holds exactly one metric — the only shape that
     *  can be MOVED into a room; compounds get the window option only. */
    val singleMetricUid: String?,
)

/**
 * Does this room's folder belong to more people than just [myUserUid]?
 *
 * Read straight from the room record's writers registry — the actual list
 * of who syncs this folder — plus "joined from elsewhere" (a linked dir is
 * someone's share by definition). Errs on the side of TRUE: if the record
 * cannot be read, the warnings are shown; over-warning about visibility is
 * a nuisance, under-warning is a breach.
 */
internal fun roomLooksShared(roomDir: File, myUserUid: String): Boolean {
    if (Prefs.linkedRoomDirs().any { File(it).absolutePath == roomDir.absolutePath }) return true
    return runCatching {
        val record = JSONObject(File(roomDir, "data.json").readText())
        val writers = record.optJSONArray("writers") ?: return@runCatching true
        (0 until writers.length()).any { i ->
            val uu = writers.optJSONObject(i)?.optString("userUid").orEmpty()
            uu.isNotBlank() && uu != myUserUid
        }
    }.getOrDefault(true)
}

@Composable
internal fun AddToRoomDialog(
    store: DesktopStore,
    carried: CarriedPanel,
    roomUid: String,
    roomName: String,
    roomDir: File?,
    resolveRoomStore: (roomUid: String, roomName: String) -> DesktopStore?,
    onCompound: () -> Unit,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shared = remember(roomUid) {
        roomDir?.let { roomLooksShared(it, store.userUid) } ?: true
    }
    var confirmingMove by remember { mutableStateOf(false) }

    fun addWindow() {
        val rs = resolveRoomStore(roomUid, roomName) ?: return
        rs.ensureOwnRoomLayout()
        carried.metricUids.forEach { uid ->
            PanelOps.addPanelForMetric(
                rs, uid, metricId = null,
                displayConfig = """{"superRoom":true}""",
            )
        }
        onDone()
    }

    fun moveIn() {
        val uid = carried.singleMetricUid ?: return
        val rs = resolveRoomStore(roomUid, roomName) ?: return
        rs.ensureOwnRoomLayout()
        PanelOps.addPanelForMetric(rs, uid, metricId = null)
        // The home panel goes WITH the metric — a metric that has left the
        // personal record must not keep a live panel above the room
        // claiming otherwise (the same agreement rule as archive ⇔ home).
        PanelOps.removePanel(store, carried.panelId)
        onDone()
    }

    if (!confirmingMove) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("“${carried.label}” into “$roomName”") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "A few different things can be meant by this — they " +
                            "differ in where the metric and its history LIVE.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    ChoiceCardLocal(
                        title = "Make a drawer of them",
                        body = "The panels simply join on your home screen — " +
                            "\u201c${carried.label}\u201d and the room door share one panel. " +
                            "Nothing enters the room and nothing changes hands.",
                        onClick = onCompound,
                    )
                    Spacer(Modifier.height(8.dp))
                    if (carried.metricUids.isNotEmpty()) ChoiceCardLocal(
                        title = "A window into the room",
                        body = "A panel with hard-cut corners appears in your " +
                            "arrangement of the room, and the metric STAYS " +
                            "YOURS: it remains on your home screen, in your " +
                            "personal record, and everything logged through " +
                            "the window records to your general data — " +
                            (if (shared) {
                                "nothing about it becomes visible to the " +
                                    "room's other members."
                            } else {
                                "the room never owns it."
                            }),
                        onClick = { addWindow() },
                    )
                    Spacer(Modifier.height(8.dp))
                    if (carried.singleMetricUid != null) {
                        ChoiceCardLocal(
                            title = "Move it into the room",
                            body = "The metric moves house: it leaves your home " +
                                "screen and, on your phone's next backup, its " +
                                "entire record moves into the room's own folder." +
                                (if (shared) " In a shared room that has real consequences — the next step spells them out." else ""),
                            onClick = { confirmingMove = true },
                        )
                    } else if (carried.metricUids.isNotEmpty()) {
                        Text(
                            "Moving isn't offered for a drawer — a " +
                                "drawer holds several metrics; move them one " +
                                "panel at a time so each move is its own " +
                                "deliberate act.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
        )
    } else {
        AlertDialog(
            onDismissRequest = { confirmingMove = false },
            title = { Text("Move “${carried.label}” into “$roomName”?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "This is intended and reversible only by moving it " +
                            "back — but it must never happen by accident, so " +
                            "here is everything it does:",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    Bullet("Its panel leaves your home screen; the metric lives behind this room's door from now on.")
                    Bullet(
                        "On your phone's next backup, the metric AND ALL ITS PAST ENTRIES move out of " +
                            "your personal record and into the room's folder — the room becomes their only home.",
                    )
                    if (shared) {
                        Bullet(
                            "THIS ROOM IS SHARED. Everyone in it syncs its folder, so the metric — " +
                                "including its entire history from before this moment — becomes visible " +
                                "to the room's other members.",
                            emphasis = true,
                        )
                        Bullet("Everything you log to it from now on is likewise theirs to see.")
                    }
                    Bullet("Your personal log, reports and analysis stop including it; the room's own record carries it instead.")
                }
            },
            confirmButton = {
                Button(onClick = { moveIn() }) { EuLabel("Move it — I understand") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingMove = false }) { EuLabel("Back") }
            },
        )
    }
}

@Composable
private fun ChoiceCardLocal(title: String, body: String, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().handCursor()
            .clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(2.dp))
            Text(body, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Bullet(text: String, emphasis: Boolean = false) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Text("•  ", style = MaterialTheme.typography.bodySmall)
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = if (emphasis) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurface,
        )
    }
}

