package com.eumeter.eumessages

import com.eumeter.look.EuTopBar
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Calendar

private const val WEEKS = 8

/** What the mirror shows, counted from the rows (the rows themselves stay as they are). */
private class Reflection(val total: Int, val byHour: Array<IntArray>, val byApp: List<Pair<String, Int>>, val night: Int, val conversations: Int, val rows: List<Arrival>)

/**
 * THE MIRROR — "know thyself", for messages: when they reach the person and
 * through which apps, counted on this phone from what arrived here. Figures
 * and where they come from; no scores. Every figure opens the arrivals it
 * was counted from ([MirrorRows], 2026-12-06): when, through which app, in
 * which conversation; never what a message said. A row opens its conversation.
 * It can only know what arrived here: what the person sent from other apps
 * is not in it, and the page says so.
 */
@Composable
fun Mirror(store: Store, open: ((conv: Long) -> Unit)? = null, back: () -> Unit) {
    var behind by rememberSaveable(stateSaver = BehindSaver) { mutableStateOf<BehindKey?>(null) }
    BackHandler(onBack = { if (behind != null) behind = null else back() })
    val context = LocalContext.current
    val r = loaded(store, initial = null as Reflection?) {
        val rows = store.arrivalRows(System.currentTimeMillis() - WEEKS * 7 * 86_400_000L)
        val grid = Array(7) { IntArray(24) }
        val cal = Calendar.getInstance()
        var night = 0
        for (a in rows) {
            cal.timeInMillis = a.time
            val day = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7        // Monday first
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            grid[day][hour]++
            if (hour < 6) night++
        }
        Reflection(rows.size, grid, rows.groupingBy { it.pkg }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }, night, rows.map { it.conv }.toSet().size, rows)
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize()) {
        val shown = behind?.let { k -> r?.let { k.of(it.rows, context) } }
        if (shown != null) { BehindList(shown, context, open) { behind = null }; return@Column }
        EuTopBar("Mirror", back)
        if (r == null) return@Column
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)) {
                item {
                    Text("${r.total} messages reached you in the last $WEEKS weeks,", Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { behind = BehindKey("all") }.padding(vertical = 3.dp), style = MaterialTheme.typography.bodyLarge)
                    Text("in ${r.conversations} conversations.", Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { behind = BehindKey("conversations") }.padding(vertical = 3.dp), style = MaterialTheme.typography.bodyLarge)
                    Text("Tap any figure, square or bar to see what is behind it.", style = MaterialTheme.typography.bodySmall, color = muted)
                    Text("Counted on this phone from what arrived here. What you sent from the other apps is not in it.", style = MaterialTheme.typography.bodySmall, color = muted)
                    Spacer(Modifier.height(20.dp))
                    Text("When", style = MaterialTheme.typography.titleMedium)
                    Text("Each square is an hour of a weekday; the fuller, the more arrived then.", style = MaterialTheme.typography.bodySmall, color = muted)
                    Spacer(Modifier.height(8.dp))
                    com.eumeter.look.EuWeekHours(Array(7) { d -> DoubleArray(24) { h -> r.byHour[d][h].toDouble() } }, onHour = { d, h -> behind = BehindKey("hour", d, h) })
                    Spacer(Modifier.height(8.dp))
                    Text("${r.night} of them arrived between midnight and six.", Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { behind = BehindKey("night") }.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(20.dp))
                    Text("Through", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                }
                items(r.byApp, key = { it.first }) { (pkg, n) ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { behind = BehindKey("through", pkg = pkg) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(pkg, 26); Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${appLabel(context, pkg)} · $n", style = MaterialTheme.typography.bodyMedium)
                            Box(Modifier.fillMaxWidth(n.toFloat() / r.byApp.first().second).height(6.dp).clip(RoundedCornerShape(3.dp)).background(accentBrush()))
                        }
                    }
                }
            }
        }
    }
}


/** Which figure's rows are open (kept across a turn of the phone, and while a conversation opened from them is read). */
private data class BehindKey(val what: String, val day: Int = 0, val hour: Int = 0, val pkg: String = "") {
    fun of(rows: List<Arrival>, context: android.content.Context): MirrorBehind = when (what) {
        "conversations" -> MirrorRows.conversations(rows, WEEKS)
        "hour" -> MirrorRows.hour(rows, day, hour)
        "night" -> MirrorRows.night(rows)
        "through" -> MirrorRows.through(rows, pkg, appLabel(context, pkg))
        else -> MirrorRows.all(rows, WEEKS)
    }
}

private val BehindSaver = Saver<BehindKey?, String>(
    save = { k -> k?.let { "${it.what}|${it.day}|${it.hour}|${it.pkg}" } ?: "" },
    restore = { s -> s.split('|', limit = 4).takeIf { it.size == 4 }?.let { BehindKey(it[0], it[1].toIntOrNull() ?: 0, it[2].toIntOrNull() ?: 0, it[3]) } },
)

private fun whenText(at: Long): String =
    com.eumeter.look.EuClock.fullDate(at, java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(at)))

/** The rows behind one of the mirror's figures, in the mirror's place. A row opens its conversation. */
@Composable
private fun BehindList(b: MirrorBehind, context: android.content.Context, open: ((Long) -> Unit)?, back: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    EuTopBar(b.title, back)
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)) {
            item {
                Text(b.how, style = MaterialTheme.typography.bodyMedium, color = muted)
                Spacer(Modifier.height(8.dp))
                Text(if (b.conversations.isNotEmpty()) (if (b.count == 1) "1 conversation" else "${b.count} conversations") else (if (b.count == 1) "1 message" else "${b.count} messages"),
                    style = MaterialTheme.typography.titleSmall)
                if (b.count == 0) Text("Nothing here.", style = MaterialTheme.typography.bodySmall, color = muted)
                Spacer(Modifier.height(8.dp))
            }
            items(b.conversations, key = { "c${it.conv}" }) { c ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).then(if (open != null) Modifier.clickable { open(c.conv) } else Modifier).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(c.pkg, 26); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.title.ifBlank { "No name" }, style = MaterialTheme.typography.bodyLarge)
                        Text("${c.count} ${if (c.count == 1) "message" else "messages"} · ${appLabel(context, c.pkg)} · latest ${whenText(c.latest)}", style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
            }
            items(b.arrivals.size, key = { "a$it" }) { i ->
                val a = b.arrivals[i]
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).then(if (open != null) Modifier.clickable { open(a.conv) } else Modifier).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(a.pkg, 26); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.title.ifBlank { "No name" }, style = MaterialTheme.typography.bodyLarge)
                        Text("${whenText(a.time)} · ${appLabel(context, a.pkg)}", style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
            }
        }
    }
}
