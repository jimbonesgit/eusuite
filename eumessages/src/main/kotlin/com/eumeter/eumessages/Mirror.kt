package com.eumeter.eumessages

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Calendar

private const val WEEKS = 8

/** What the mirror shows, counted from the rows (the rows themselves stay as they are). */
private class Reflection(val total: Int, val byHour: Array<IntArray>, val byApp: List<Pair<String, Int>>, val night: Int, val conversations: Int)

/**
 * THE MIRROR — "know thyself", for messages: when they reach the person and
 * through which apps, counted on this phone from what arrived here. Figures
 * and where they come from; no scores, and nothing about any one person.
 * It can only know what arrived here: what the person sent from other apps
 * is not in it, and the page says so.
 */
@Composable
fun Mirror(store: Store, back: () -> Unit) {
    BackHandler(onBack = back)
    val context = LocalContext.current
    val r = loaded(store, initial = null as Reflection?) {
        val rows = store.arrivals(System.currentTimeMillis() - WEEKS * 7 * 86_400_000L)
        val grid = Array(7) { IntArray(24) }
        val cal = Calendar.getInstance()
        var night = 0
        for ((t, _) in rows) {
            cal.timeInMillis = t
            val day = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7        // Monday first
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            grid[day][hour]++
            if (hour < 6) night++
        }
        Reflection(rows.size, grid, rows.groupingBy { it.second }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }, night, store.arrivalConversations(System.currentTimeMillis() - WEEKS * 7 * 86_400_000L))
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Text("Mirror", style = MaterialTheme.typography.titleLarge)
        }
        if (r == null) return@Column
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                item {
                    Text("${r.total} messages reached you in the last $WEEKS weeks, in ${r.conversations} conversations.", style = MaterialTheme.typography.bodyLarge)
                    Text("Counted on this phone from what arrived here. What you sent from the other apps is not in it.", style = MaterialTheme.typography.bodySmall, color = muted)
                    Spacer(Modifier.height(20.dp))
                    Text("When", style = MaterialTheme.typography.titleMedium)
                    Text("Each square is an hour of a weekday; the fuller, the more arrived then.", style = MaterialTheme.typography.bodySmall, color = muted)
                    Spacer(Modifier.height(8.dp))
                    val peak = r.byHour.maxOf { it.max() }.coerceAtLeast(1)
                    val accent = MaterialTheme.colorScheme.primary
                    val empty = MaterialTheme.colorScheme.surfaceVariant
                    for ((d, name) in listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").withIndex()) Row(Modifier.fillMaxWidth().padding(vertical = 1.5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.width(38.dp), style = MaterialTheme.typography.labelMedium, color = muted)
                        Canvas(Modifier.weight(1f).height(16.dp)) {
                            val w = size.width / 24f
                            for (h in 0 until 24) {
                                val n = r.byHour[d][h]
                                drawRoundRect(
                                    if (n == 0) empty else accent.copy(alpha = 0.25f + 0.75f * n / peak),
                                    topLeft = Offset(h * w + 1f, 0f), size = Size(w - 2f, size.height), cornerRadius = CornerRadius(4f),
                                )
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 38.dp, top = 2.dp)) {
                        for (h in listOf("0", "6", "12", "18")) Text(h, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = muted)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("${r.night} of them arrived between midnight and six.", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(20.dp))
                    Text("Through", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                }
                items(r.byApp, key = { it.first }) { (pkg, n) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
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
