package com.eumeter.eumessages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.RowScope
import com.eumeter.look.EuLabel
import com.eumeter.look.EuListBar
import com.eumeter.look.EuListChoice
import com.eumeter.look.EuListMemory
import com.eumeter.look.EuSort
import com.eumeter.look.EuSortKey
import com.eumeter.look.rememberEuSort
import com.eumeter.look.EuSwitch

/*
 * MAIL'S SCREENS, ONE COPY FOR BOTH APPS (compiled by the phone and by
 * eumessages desktop, like MailView): a thread's row, Settings › Mail's
 * choices and the "Which inboxes" dialog. Everything app-specific (how a
 * row opens, the accent, the clock's words, where choices are kept) is
 * handed in; nothing here reaches eumail itself.
 */

/** One of eumail's threads as a row: the same shape as a conversation's, eumail's mark at the face's corner. */
@Composable
fun MailThreadLine(
    t: MailView.Thread, showSource: Boolean, compact: Boolean, stamp: String, badge: Brush, onBadge: Color,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val unread = t.unread > 0
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (compact) 5.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
        val size = if (compact) 38.dp else 46.dp
        Box(Modifier.size(size)) {
            Box(Modifier.size(size).clip(CircleShape).background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
                Text(t.from.trim().take(1).uppercase().ifEmpty { "@" }, style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant)
            }
            if (showSource) Box(Modifier.align(Alignment.BottomEnd).size(18.dp).clip(CircleShape).background(colors.surface), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Email, "eumail", Modifier.size(13.dp), tint = colors.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                t.from.ifBlank { t.address }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium, fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(
                listOf(t.subject, t.preview).filter { it.isNotBlank() }.joinToString(" · ").replace('\n', ' '), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = if (unread) colors.onSurface else colors.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(stamp, style = MaterialTheme.typography.labelMedium, color = if (unread) colors.primary else colors.onSurfaceVariant)
            if (unread) {
                Spacer(Modifier.height(4.dp))
                Box(Modifier.clip(CircleShape).background(badge).padding(horizontal = 7.dp, vertical = 1.dp)) {
                    Text(t.unread.toString(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = onBadge)
                }
            }
        }
    }
}

/** Settings › Mail: "How mail shows here" and its choices (MailView.Shows.offered), the chosen one lit. Shown once mail is on. */
@Composable
fun MailShowsChoices(shows: MailView.Shows, pick: (MailView.Shows) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Spacer(Modifier.height(10.dp))
    Text(MailView.HOW_TITLE, style = MaterialTheme.typography.titleSmall)
    for (s in MailView.Shows.offered) Row(
        Modifier.fillMaxWidth().clickable { pick(s) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(s.label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (s == shows) FontWeight.Bold else FontWeight.Normal,
                color = if (s == shows) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(s.about, style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}

/** The way into "Which inboxes", saying what is chosen now. */
@Composable
fun WhichInboxesButton(picked: Set<String>?, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(0.dp)) { EuLabel(MailView.whichLabel(picked)) }
}

/**
 * Which of eumail's folders show here. [accounts] null = still asking eumail.
 * Done keeps the switches as set; "Every Inbox" goes back to eumail's own
 * default (null).
 */
@Composable
fun WhichInboxesDialog(accounts: List<MailView.Account>?, initial: Set<String>?, done: (Set<String>?) -> Unit, close: () -> Unit) {
    var picked by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Which inboxes") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when {
                    accounts == null -> Text("Asking eumail…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    accounts.isEmpty() -> Text("eumail has no accounts yet, or didn't answer.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> {
                        val on = MailView.chosen(accounts, picked).map { it.id }.toSet()
                        for (a in accounts) {
                            Text(a.name, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall)
                            if (a.address.isNotBlank() && a.address != a.name) Text(a.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            for (f in a.folders) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(f.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                EuSwitch(checked = f.id in on, onCheckedChange = { want -> picked = if (want) on + f.id else on - f.id })
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ done(picked); close() }) { EuLabel("Done") } },
        dismissButton = { TextButton({ done(null); close() }) { EuLabel("Every Inbox") } },
    )
}

// ── the Email side's order, the same on both apps ───────────────────────────

/** The orders eumail's threads can stand in on the Email side. */
enum class MailSort { TIME, FROM, SUBJECT }

val MailSortKeys = listOf(
    EuSortKey(MailSort.TIME, "Date", startsAscending = false),
    EuSortKey(MailSort.FROM, "From"),
    EuSortKey(MailSort.SUBJECT, "Subject"),
)

fun sortThreads(ts: List<MailView.Thread>, sort: EuSort<MailSort>): List<MailView.Thread> {
    // by date: a mail with no believable date (MailTime) stands last whichever way the list is turned
    if (sort.key == MailSort.TIME) return ts.sortedWith(MailTime.order(sort.ascending) { it.time })
    val by: Comparator<MailView.Thread> = when (sort.key) {
        MailSort.TIME -> compareBy { it.time }
        MailSort.FROM -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.from.ifBlank { it.address } }
        MailSort.SUBJECT -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.subject }
    }
    return ts.sortedWith(if (sort.ascending) by else by.reversed())
}

/** The Email side's order, newest first until the person picks another; kept in the app's own [memory]. */
@Composable
fun rememberMailSort(memory: EuListMemory?): EuListChoice<EuSort<MailSort>> =
    rememberEuSort("eumail-threads", MailSortKeys, EuSort(MailSort.TIME, ascending = false), memory)

/** The row above the Email side's threads: the family's sort control (eu-look EuListBar) and whatever the app adds. */
@Composable
fun MailSortBar(sort: EuListChoice<EuSort<MailSort>>, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    EuListBar(sort.value, MailSortKeys, { sort.set(it) }, modifier, actions = actions)
}
