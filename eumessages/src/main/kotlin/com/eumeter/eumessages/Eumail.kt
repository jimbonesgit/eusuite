package com.eumeter.eumessages

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitch
import com.eumeter.seam.EuSeam
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * EUMAIL, SEEN FROM EUMESSAGES (MailView has the rules and the seam's
 * shape). Asked when a screen shows, over the family seam; nothing of it is
 * written down here. Absent eumail = empty answers, never an error.
 */
object Eumail {

    fun installed(context: Context) = EuSeam.installed(context, EuApps.EUMAIL)

    private fun prefs(context: Context) = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** How mail shows here (MailView.Shows); unset = [MailView.DEFAULT]. */
    fun shows(context: Context): MailView.Shows = MailView.Shows.of(prefs(context).getInt("mailShows", MailView.DEFAULT.key))
    fun setShows(context: Context, s: MailView.Shows) { prefs(context).edit().putInt("mailShows", s.key).apply(); Store.get(context).bump() }

    /**
     * The choice in force: it applies only once mail comes in at all — from eumail, or from mail apps'
     * notifications when the person switched those on. Neither = only messages, and no Email tab.
     */
    fun effective(context: Context, store: Store): MailView.Shows =
        if (!installed(context) && !store.showEmails) MailView.Shows.MAIL_ELSEWHERE else shows(context)

    /** The inboxes the person chose ("<account>/<folder>"); null = every account's Inbox. */
    fun picked(context: Context): Set<String>? =
        if (!prefs(context).getBoolean("mailPicked", false)) null else prefs(context).getStringSet("mailInboxes", emptySet())
    fun setPicked(context: Context, ids: Set<String>?) {
        prefs(context).edit().apply { if (ids == null) remove("mailInboxes").putBoolean("mailPicked", false) else putStringSet("mailInboxes", ids).putBoolean("mailPicked", true) }.apply()
        Store.get(context).bump()
    }

    // ── the seam: blocking, call off the main thread ────────────────────────
    fun accounts(context: Context): List<MailView.Account> = MailView.accounts(EuSeam.call(context, EuApps.EUMAIL, "accounts")?.getString("json"))

    /** eumail's threads for the chosen inboxes, newest first, and the unread count; null = eumail absent or silent. */
    fun inbox(context: Context, max: Int = 60): Pair<List<MailView.Thread>, Int>? {
        val extras = MailView.only(picked(context))?.let { Bundle().apply { putStringArrayList("only", it) } }
        val b = EuSeam.call(context, EuApps.EUMAIL, "inbox", max.toString(), extras) ?: return null
        return MailView.threads(b.getString("json")) to b.getInt("unread")
    }

    fun search(context: Context, words: String): List<MailView.Thread> =
        if (words.isBlank()) emptyList() else MailView.threads(EuSeam.call(context, EuApps.EUMAIL, "search", words.trim())?.getString("json"))

    // ── into eumail: links, started from the screen the person is on ────────
    fun open(context: Context, t: MailView.Thread) = EuSeam.open(context, EuLink(EuApps.EUMAIL.name, "thread", t.id, label = t.subject))
    fun reply(context: Context, t: MailView.Thread) = EuSeam.open(context, EuLink(EuApps.EUMAIL.name, "reply", t.id, label = t.subject))

    /** eumail's composer, else whatever the phone writes mail with; false = nothing took it. */
    fun compose(context: Context, to: String = ""): Boolean {
        if (installed(context) && EuSeam.open(context, EuLink(EuApps.EUMAIL.name, "compose", params = if (to.isBlank()) emptyMap() else mapOf("to" to to)))) return true
        return runCatching { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(to, "@,"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
}

/** One of eumail's threads as a row: the same shape as a conversation's, eumail's mark at the face's corner. */
@Composable
internal fun MailThreadRow(t: MailView.Thread, showSource: Boolean) {
    val context = LocalContext.current
    val look = LocalLook.current
    val colors = MaterialTheme.colorScheme
    val unread = t.unread > 0
    Row(
        Modifier.fillMaxWidth().clickable { Eumail.open(context, t) }.padding(horizontal = 16.dp, vertical = if (look.compact) 5.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val size = if (look.compact) 38.dp else 46.dp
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
            Text(shortWhen(context, t.time), style = MaterialTheme.typography.labelMedium, color = if (unread) colors.primary else colors.onSurfaceVariant)
            if (unread) {
                Spacer(Modifier.height(4.dp))
                Box(Modifier.clip(CircleShape).background(accentBrush()).padding(horizontal = 7.dp, vertical = 1.dp)) {
                    Text(t.unread.toString(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = onAccent())
                }
            }
        }
    }
}

/** Settings › Mail: how mail shows here, and which of eumail's inboxes. */
@Composable
internal fun MailSettings(store: Store) {
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val shows = loaded(store, initial = MailView.DEFAULT) { Eumail.shows(context) }
    val hasEumail = loaded(store, initial = false) { Eumail.installed(context) }
    val fromNotifications = loaded(store, initial = false) { store.showEmails }
    var choosing by remember { mutableStateOf(false) }
    EuSection("Mail", if (hasEumail) "Mail comes from eumail, read when you look; eumessages keeps no copy of it." else null)
    com.eumeter.look.EuSwitchRow(
        "Show emails from notifications", fromNotifications, { store.showEmails = it },
        about = "Mail as mail apps announce it: sender and the first lines, read out of their notifications. Off: none is recorded; earlier ones are kept, hidden.",
    )
    // how mail shows applies once mail comes in at all
    if (hasEumail || fromNotifications) {
        Spacer(Modifier.height(10.dp))
        Text("How mail shows here", style = MaterialTheme.typography.titleSmall)
    }
    if (hasEumail || fromNotifications) for (s in MailView.Shows.entries) Row(
        Modifier.fillMaxWidth().clickable { Eumail.setShows(context, s) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(s.label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (s == shows) FontWeight.Bold else FontWeight.Normal,
                color = if (s == shows) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(s.about, style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
    if (hasEumail && shows != MailView.Shows.MAIL_ELSEWHERE) {
        val picked = loaded(store, initial = null as Set<String>?) { Eumail.picked(context) }
        TextButton(onClick = { choosing = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            EuLabel(if (picked == null) "Which inboxes: every account's Inbox" else "Which inboxes: ${picked.size} chosen")
        }
    }
    Spacer(Modifier.height(20.dp))
    if (choosing) WhichInboxes(store) { choosing = false }
}

@Composable
private fun WhichInboxes(store: Store, close: () -> Unit) {
    val context = LocalContext.current
    val accounts by produceState<List<MailView.Account>?>(null) { value = withContext(Dispatchers.IO) { Eumail.accounts(context) } }
    var picked by remember { mutableStateOf(Eumail.picked(context)) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Which inboxes") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val list = accounts
                when {
                    list == null -> Text("Asking eumail…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    list.isEmpty() -> Text("eumail has no accounts yet, or didn't answer.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> {
                        val on = MailView.chosen(list, picked).map { it.id }.toSet()
                        for (a in list) {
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
        confirmButton = { TextButton({ Eumail.setPicked(context, picked); close() }) { EuLabel("Done") } },
        dismissButton = { TextButton({ Eumail.setPicked(context, null); close() }) { EuLabel("Every Inbox") } },
    )
}
