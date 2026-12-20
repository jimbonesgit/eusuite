package com.eumeter.ui.bell

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.common.NotifBell
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow

/*
 * EUMETER'S BELL, drawn once (moved from the phone's TrayBell, 2026-11-20).
 *
 * WHAT IT IS (Jim, 2026-11-22: "this was supposed to be where they all go
 * if you don't want them popping the screen just collected in common
 * place"): the ONE QUIET PLACE every held-back notification collects, from
 * any app, of any kind. The headline is holding them back; keeping a copy
 * of what arrives as usual is a second, smaller choice. No kind of
 * notification is named as special in its words: what is never held
 * (ringing calls, alarms) is said once, as a plain fact, where holding is
 * switched on.
 *
 * NO SPACE UNLESS IT IS IN USE (same day: "only show it when anything that
 * might use it is on, otherwise it's just dead ass space"): the button
 * draws nothing at all while nothing feeds it and it holds nothing
 * ([BellState.shows]).
 *
 * Here:
 * the bell button with its count and drop-down, and Settings ›
 * Notifications. Shared as source by the phone (the bell is a window on
 * euhome's listener) and the desktop (a window on eumessages desktop's,
 * which watches the notification bus). Where the bell is read, and how a
 * problem is fixed, is each platform's; the rules are eu-common NotifBell.
 */

/** The one switch of the bell's count, the same words in its drop-down and in Settings. */
internal const val ORB_SWITCH = "Show a count of new ones on the bell"

/** One notification the bell kept. */
data class BellItem(val id: Long, val pkg: String, val app: String, val title: String, val text: String, val at: Long)

/** The bell as last read. [problem] = why it can't hear, in words; [fixLabel] = the way to fix it, when there is one. */
data class BellState(
    val settings: NotifBell.Settings,
    val onlyInBell: Boolean,
    val since: Long,
    val room: String,
    val items: List<BellItem>,
    val problem: String? = null,
    val fixLabel: String? = null,
) {
    /** The bell keeps nothing now. */
    val off: Boolean get() = settings.keep == NotifBell.KEEP_OFF && !onlyInBell

    /**
     * Does the bell take any space at all? Only while something feeds it
     * ([inUse]: it keeps or holds, or a room asks), while it still holds
     * something that came (so nothing collected is ever out of reach), or
     * while its drop-down is open. Otherwise nothing is drawn.
     */
    fun shows(inUse: Boolean, open: Boolean): Boolean = inUse || open || items.isNotEmpty()

    /**
     * The count the bell wears: what came since [seenAt], and only where the person switched it on. Quiet is the
     * start (Jim, 2026-12-20: "too distracting or eye catching when we want the notifs quiet … just have it silent
     * and the notifs accumulate there to check if desired").
     */
    fun worn(seenAt: Long): Int = if (settings.orb) items.count { it.at > seenAt } else 0
}

/**
 * The bell: nothing at all while it is not in use and holds nothing
 * ([BellState.shows]); otherwise a quiet bell, a count of what came since
 * [seenAt] only where the drop-down's own switch asks for one, red when it can't hear while in
 * use ([inUse]: the bell keeps something, or a room asks for it), and the
 * drop-down: the problem with its fix, the line saying what holds, the
 * items, Clear.
 */
@Composable
fun BellButton(
    state: BellState,
    seenAt: Long,
    inUse: Boolean,
    open: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onKeep: (String) -> Unit,
    /** The switch at the top of the drop-down: the bell wears a count of new ones, or stays quiet. */
    onOrb: (Boolean) -> Unit,
    onItem: (BellItem) -> Unit,
    onClear: () -> Unit,
    onFix: () -> Unit,
    /** "5 minutes ago". */
    ago: (Long) -> String,
    /** "14:05". */
    clock: (Long) -> String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    size: Dp = 48.dp,
) {
    val s = state
    if (!s.shows(inUse, open)) return
    // the clock hidden (ui-core ClockHide): what came is listed, never when
    val clockHidden = com.eumeter.ui.time.ClockHide.hidden
    val fresh = s.worn(seenAt)
    val problem = s.problem
    val deaf = problem != null && inUse
    Box {
        IconButton(onClick = onOpen, modifier = Modifier.size(size)) {
            Box {
                Icon(Icons.Outlined.Notifications, contentDescription = "Notifications", tint = if (deaf) MaterialTheme.colorScheme.error else tint)
                if (fresh > 0) Surface(
                    shape = CircleShape, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-4).dp),
                ) {
                    Text(
                        if (fresh > 99) "99+" else fresh.toString(),
                        fontSize = 9.sp, color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = onDismiss, modifier = Modifier.widthIn(min = 260.dp, max = 340.dp).heightIn(max = 460.dp)) {
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            // the listener can't hear: said plainly, with the way to fix it
            if (problem != null) com.eumeter.look.EuMenuItem(
                enabled = s.fixLabel != null,
                onClick = onFix,
                text = {
                    Text(
                        problem,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (deaf) MaterialTheme.colorScheme.error else muted,
                    )
                },
            )
            Text(
                when {
                    s.onlyInBell && s.since > 0L && s.room.isNotBlank() ->
                        if (clockHidden) "Held here · ${s.room}" else "Held here since ${clock(s.since)} · ${s.room}"
                    s.onlyInBell -> "Notifications are held here instead of popping up"
                    else -> "Notifications"
                },
                style = MaterialTheme.typography.labelMedium, color = muted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            // decided here, in the moment (Jim, 2026-12-20): does the bell say that something new came?
            if (!s.off || s.items.isNotEmpty()) EuSwitchRow(ORB_SWITCH, s.settings.orb, onOrb, modifier = Modifier.padding(horizontal = 16.dp))
            // Nothing feeds it now (it shows only because it still holds what came, or was
            // asked open): one way to switch it on, here; the rest is Settings › Notifications.
            if (s.off) com.eumeter.look.EuMenuItem(
                text = { EuLabel("Keep a copy of every notification here") },
                onClick = { onKeep(NotifBell.KEEP_ALL) },
            ) else if (s.items.isEmpty()) Text(
                "Nothing yet.", style = MaterialTheme.typography.bodyMedium, color = muted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            for (it in s.items.take(60)) com.eumeter.look.EuMenuItem(
                onClick = { onItem(it) },
                text = {
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(it.app, style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!clockHidden) Text(ago(it.at), style = MaterialTheme.typography.labelSmall, color = muted)
                        }
                        if (it.title.isNotBlank()) Text(it.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (it.text.isNotBlank()) Text(it.text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                },
            )
            if (s.items.isNotEmpty()) {
                HorizontalDivider()
                com.eumeter.look.EuMenuItem(text = { EuLabel("Clear") }, onClick = onClear)
            }
        }
    }
}

/**
 * SETTINGS › NOTIFICATIONS (Jim, 2026-11-20): every switch of the bell,
 * here and nowhere else. HOLDING leads (2026-11-22): notifications are held
 * in the bell instead of popping up — always here; a room can ask for it
 * in its own settings. Under it, the smaller choice: a COPY of what arrives
 * as usual (nothing, every notification, or only conversations). This
 * device's behaviour, not the record. [intro] and [onlyAbout] say what the
 * device's listener does; [problem] is shown while the bell is in use.
 */
@Composable
fun BellSettingsSection(
    now: NotifBell.Settings,
    onSet: (NotifBell.Settings) -> Unit,
    intro: String,
    onlyAbout: String,
    problem: String?,
    fixLabel: String?,
    onFix: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Text("Notifications", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
    Text(intro, style = MaterialTheme.typography.bodySmall, color = muted)
    Spacer(Modifier.height(8.dp))
    // HOLDING, the headline: every notification, from any app, of any kind.
    EuSwitchRow("Hold notifications in the bell", now.always, { onSet(now.copy(always = it)) }, about = onlyAbout)
    Spacer(Modifier.height(8.dp))
    // The smaller choice: a copy of what arrives as usual. Wide first, narrow second.
    Text("Also keep a copy of what arrives as usual", style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((k, label) in listOf(NotifBell.KEEP_OFF to "None", NotifBell.KEEP_ALL to "Every notification", NotifBell.KEEP_MESSAGES to "Only conversations")) {
            FilterChip(selected = now.keep == k, onClick = { onSet(now.copy(keep = k)) }, label = { EuLabel(label) })
        }
    }
    // said only for a choice that is on (never a label for an absence)
    when (now.keep) {
        NotifBell.KEEP_ALL -> "From any app, of any kind: everything that says something. Not what only runs (media, navigation, progress)."
        NotifBell.KEEP_MESSAGES -> "Chats and texts from every app, and nothing else."
        else -> null
    }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = muted) }
    if (now.keep == NotifBell.KEEP_MESSAGES) EuSwitchRow(
        "Emails count as conversations", now.emails, { onSet(now.copy(emails = it)) },
        modifier = Modifier.padding(top = 4.dp),
    )
    // what stands in the way, with the way to fix it (only while the bell is in use)
    val inUse = now.keep != NotifBell.KEEP_OFF || now.always
    if (inUse) EuSwitchRow(ORB_SWITCH, now.orb, { onSet(now.copy(orb = it)) }, modifier = Modifier.padding(top = 4.dp))
    if (inUse && problem != null) {
        Text(problem, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp))
        if (fixLabel != null) TextButton(onClick = onFix) { EuLabel(fixLabel) }
    }
}
