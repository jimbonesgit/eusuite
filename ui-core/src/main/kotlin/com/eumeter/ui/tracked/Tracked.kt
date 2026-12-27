package com.eumeter.ui.tracked

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSelectable
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "WHAT IS RECORDED" (docs/TRACKED.md; Jim, 2026-11-23: "an easily
 * available what's being tracked manager that shows and has switches for all
 * the data across apps, location to weather to all").
 *
 * One page, the same on the phone and the computer: every kind of data the
 * family's apps on this device keep or send, grouped by KIND OF DATA (never
 * by app, never by the alphabet), each with the switch that really governs
 * it. The page owns no setting of its own and changes no default: a row is a
 * second hand on a switch that lives where it always did.
 *
 * The host (the phone's `TrackedPhone`, the desktop's `DesktopTracked`)
 * supplies the rows; this file is the shape of a row, the order of the
 * groups and the drawing.
 */

/** The kinds of data, in the order the page shows them. */
enum class TrackedGroup(private val onPhone: String, private val onComputer: String = onPhone) {
    WHERE("Where you are"),
    USE("Phone and app use", "Computer and app use"),
    MESSAGES("Messages and notifications"),
    WEATHER("Weather"),
    TIME("Time"),
    FILES("Files"),
    SYNC("Sync and backups"),
    LEAVES("What leaves this device");

    fun title(phone: Boolean): String = if (phone) onPhone else onComputer
}

/** What sits at the end of a row. */
sealed interface TrackedControl {
    /**
     * The real switch: [set] turns the setting where it is kept (eumeter's
     * own, or another app's through the family door). Called off the main
     * thread; the page reads every row again afterwards, so the switch shows
     * what was really kept, not what was asked.
     */
    class Switch(val on: Boolean, val set: (Boolean) -> Unit) : TrackedControl

    /**
     * The setting lives where eumeter can't turn it (another app with no
     * door for it yet, or an access Android grants): how it stands when that
     * can be read ([state], e.g. "On"; null = can't be read from here), and
     * the way to it ([actionLabel] + [action]).
     */
    class Elsewhere(val state: String?, val actionLabel: String? = null, val action: (() -> Unit)? = null) : TrackedControl
}

/** One kind of data. [line] is the one quiet line: which app, kept where, whether it leaves. */
class TrackedRow(
    /** Stable for the row's life (the page keys what was just flipped by it). */
    val id: String,
    val group: TrackedGroup,
    val name: String,
    val line: String,
    val control: TrackedControl,
    /** What stands in the way right now (an access not granted), said only while the row is on. */
    val trouble: String? = null,
)

object Tracked {
    /** The page's name, everywhere it is named (Settings' row, search, eusync's line). */
    const val TITLE = "What is recorded"
    /** Under the name on Settings' row. */
    const val ABOUT = "Every kind of data the eu apps keep or send, with its switch"
    /** What a search finds the page by, beyond its name: a sentence, since a hit shows the passage around the word. */
    const val SEARCH_WORDS = "What is being tracked: every kind of data the eu apps keep or send, each with its switch. " +
        "Tracking, privacy, location, where you are, phone use, app use, notifications, messages, weather, alarms, timers, " +
        "files, sync, backups, internet, what leaves this device."
    /** The page's key among home search's entries. */
    const val SEARCH_KEY = "page:tracked"

    /** The family link that opens the page from another app: eu://eumeter/page/tracked. */
    const val LINK_KIND = "page"
    const val LINK_ID = "tracked"

    /** "On" / "Off", or null when it can't be read from here. */
    fun onOff(on: Boolean?): String? = when (on) { true -> "On"; false -> "Off"; null -> null }

    /**
     * The control of a row whose switch is another app's. A switch ONLY when
     * the app answered for it over the family door ([offered] = how it stands
     * there); otherwise never a dead switch: how it stands when that can be
     * read some other way ([read]) and the way into the app.
     */
    fun theirs(offered: Boolean?, read: Boolean?, set: (Boolean) -> Unit, openLabel: String, open: () -> Unit): TrackedControl =
        if (offered != null) TrackedControl.Switch(offered, set) else TrackedControl.Elsewhere(onOff(read), openLabel, open)

    /** One of an app's switches that the app names itself (one per app or program the person has). */
    class Named(val id: String, val on: Boolean, val name: String)

    /**
     * One switch row per [named] switch, in the app's order; [set] turns one by
     * its id. Empty when the app answered none (the host then shows its one
     * "Elsewhere" row instead).
     */
    fun eachNamed(
        rowPrefix: String, group: TrackedGroup, named: List<Named>,
        name: (Named) -> String, line: (Named) -> String, set: (id: String, on: Boolean) -> Unit,
    ): List<TrackedRow> = named.map { n -> TrackedRow(rowPrefix + n.id, group, name(n), line(n), TrackedControl.Switch(n.on) { on -> set(n.id, on) }) }

    /** [rows] by group, groups in the page's order, rows as the host gave them; a group with nothing is not there. */
    fun grouped(rows: List<TrackedRow>): List<Pair<TrackedGroup, List<TrackedRow>>> =
        TrackedGroup.entries.mapNotNull { g -> rows.filter { it.group == g }.takeIf { it.isNotEmpty() }?.let { g to it } }
}

/**
 * The page. [load] reads every row as it stands now (blocking is fine: it
 * runs off the main thread); it is asked again after every flip and whenever
 * [refresh] changes (the host bumps it when the app comes back to the front,
 * since a switch may have been turned in another app meanwhile).
 */
@Composable
fun TrackedPage(
    load: () -> List<TrackedRow>,
    onPhone: Boolean,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    refresh: Int = 0,
) {
    var rows by remember { mutableStateOf<List<TrackedRow>?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    // what was just flipped, shown at once until the next read says how it really stands
    val flipped = remember { mutableStateMapOf<String, Boolean>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(tick, refresh) {
        val next = withContext(Dispatchers.IO) { runCatching { load() }.getOrNull() }
        if (next != null) { rows = next; flipped.clear() }
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxSize()) {
        EuTopBar(Tracked.TITLE, onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            SelectionContainer {
                Text(
                    "Every kind of data the eu apps on this ${if (onPhone) "phone" else "computer"} keep or send, by kind. " +
                        "Each switch is the real one: it is the same switch as in the app that owns it. " +
                        "Opening this page turns nothing on or off.",
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
            }
            val groups = rows?.let { Tracked.grouped(it) }.orEmpty()
            groups.forEachIndexed { i, (group, list) ->
                Spacer(Modifier.height(if (i == 0) 16.dp else 20.dp))
                if (i > 0) { HorizontalDivider(); Spacer(Modifier.height(16.dp)) }
                Text(group.title(onPhone), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(4.dp))
                for (row in list) {
                    when (val c = row.control) {
                        is TrackedControl.Switch -> {
                            val on = flipped[row.id] ?: c.on
                            EuSwitchRow(
                                row.name, on,
                                onChange = { v ->
                                    flipped[row.id] = v
                                    scope.launch {
                                        withContext(Dispatchers.IO) { runCatching { c.set(v) } }
                                        tick++
                                    }
                                },
                                modifier = Modifier.padding(vertical = 2.dp),
                                about = row.line,
                            )
                            if (on && row.trouble != null) Text(row.trouble, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                        }
                        is TrackedControl.Elsewhere -> Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EuSelectable(Modifier.weight(1f)) {
                                Column {
                                    Text(row.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                                    Text(row.line, style = MaterialTheme.typography.bodySmall, color = muted)
                                    if (row.trouble != null) Text(row.trouble, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                if (c.state != null) Text(c.state, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                                if (c.actionLabel != null && c.action != null) TextButton(onClick = c.action) { EuLabel(c.actionLabel) }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
