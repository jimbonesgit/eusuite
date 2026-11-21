package com.eumeter.eumessages

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.eumeter.common.EuApps
import com.eumeter.look.EuSection
import com.eumeter.seam.EuSeam
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * EUMAIL, SEEN FROM EUMESSAGES (MailView has the rules and the seam's
 * shape). Asked when a screen shows, over the family seam; nothing of it is
 * written down here. Absent eumail = empty answers, never an error.
 */
object Eumail {

    fun installed(context: Context) = EuSeam.installed(context, EuApps.EUMAIL)

    private fun prefs(context: Context) = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** Where the Email side's order is kept: this phone's prefs (eu-look EuListMemory). */
    fun listMemory(context: Context) = com.eumeter.look.EuListMemory.of(
        { prefs(context).getString(it, null) }, { k, v -> prefs(context).edit().putString(k, v).apply() },
    )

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
        return heldAsRead(context, MailView.threads(b.getString("json"))) to b.getInt("unread")
    }

    fun search(context: Context, words: String): List<MailView.Thread> =
        if (words.isBlank()) emptyList() else heldAsRead(context, MailView.threads(EuSeam.call(context, EuApps.EUMAIL, "search", words.trim())?.getString("json")))

    /** A Mark all read waiting for its Undo ([HeldRead]) already shows its threads read here. */
    private fun heldAsRead(context: Context, threads: List<MailView.Thread>): List<MailView.Thread> {
        val held = HeldRead.of(context).heldMail()
        return if (held.isEmpty()) threads else threads.map { if (it.id in held) it.copy(unread = 0) else it }
    }

    /**
     * MARKING MAIL READ (Jim, 2026-11-21: "why cant eumessage communicate with eumail"): eumail's seam
     * offers `read` / `unread` from layer version 2 (EumailFamilyProvider). An eumail that doesn't offer it
     * yet is left as it is, and the chip says so.
     */
    fun canMarkRead(context: Context): Boolean =
        EuSeam.call(context, EuApps.EUMAIL, "hello")?.getStringArrayList("offers")?.contains("read") == true

    /** The newest mail of each thread (a thread's id names it) unread again in eumail; false = not done. */
    fun markUnread(context: Context, threads: List<String>): Boolean =
        threads.isEmpty() || EuSeam.call(context, EuApps.EUMAIL, "unread", null, Bundle().apply { putStringArrayList("ids", ArrayList(threads)) }) != null

    /** Every unread mail of these threads (ids as the inbox gave them) read in eumail; false = not done. */
    fun markRead(context: Context, threads: List<String>): Boolean =
        threads.isEmpty() || EuSeam.call(context, EuApps.EUMAIL, "read", null, Bundle().apply { putStringArrayList("ids", ArrayList(threads)) }) != null

    // ── into eumail: links, started from the screen the person is on ────────
    fun open(context: Context, t: MailView.Thread) = EuSeam.open(context, MailView.openLink(t))
    fun reply(context: Context, t: MailView.Thread) = EuSeam.open(context, MailView.replyLink(t))

    /** eumail's composer, else whatever the phone writes mail with; false = nothing took it. */
    fun compose(context: Context, to: String = ""): Boolean {
        if (installed(context) && EuSeam.open(context, MailView.composeLink(to))) return true
        return runCatching { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(to, "@,"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
}

/** One of eumail's threads as a row (the row itself is shared with the desktop: shared/MailParts.kt). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun MailThreadRow(t: MailView.Thread, showSource: Boolean) {
    val context = LocalContext.current
    val store = remember { Store.get(context) }
    var menu by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        MailThreadLine(
            t, showSource, LocalLook.current.compact, shortWhen(context, t.time), accentBrush(), onAccent(),
            Modifier.combinedClickable(onLongClick = { menu = true }) { Eumail.open(context, t) },
        )
        // READ IS ONE RULE (docs/EUMESSAGES_CLIENTS.md §Read): eumail is told, as every source eumessages can tell
        val canMark by produceState<Boolean?>(null, menu) { if (menu) value = withContext(Dispatchers.IO) { Eumail.canMarkRead(context) } }
        androidx.compose.material3.DropdownMenu(menu, onDismissRequest = { menu = false }) {
            androidx.compose.material3.DropdownMenuItem(
                {
                    androidx.compose.foundation.layout.Column {
                        androidx.compose.material3.Text(if (t.unread > 0) "Mark read" else "Mark unread")
                        canMark?.let { androidx.compose.material3.Text(ReadReach.mailLine(it), style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                },
                {
                    menu = false
                    kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                        if (t.unread > 0) Eumail.markRead(context, listOf(t.id)) else Eumail.markUnread(context, listOf(t.id))
                        store.bump()
                    }
                },
                enabled = canMark == true,
            )
            androidx.compose.material3.DropdownMenuItem({ androidx.compose.material3.Text("Open in eumail") }, { menu = false; Eumail.open(context, t) })
        }
    }
}

/** Settings › Mail: how mail shows here, and which of eumail's inboxes (the choices are shared with the desktop). */
@Composable
internal fun MailSettings(store: Store) {
    val context = LocalContext.current
    val shows = loaded(store, initial = MailView.DEFAULT) { Eumail.shows(context) }
    val hasEumail = loaded(store, initial = false) { Eumail.installed(context) }
    val fromNotifications = loaded(store, initial = false) { store.showEmails }
    var choosing by remember { mutableStateOf(false) }
    EuSection(MailView.SETTINGS_TITLE, if (hasEumail) MailView.SETTINGS_ABOUT else null)
    com.eumeter.look.EuSwitchRow(
        "Show emails from notifications", fromNotifications, { store.showEmails = it },
        about = "Mail as mail apps announce it: sender and the first lines, read out of their notifications. Off: none is recorded; earlier ones are kept, hidden.",
    )
    // how mail shows applies once mail comes in at all
    if (hasEumail || fromNotifications) MailShowsChoices(shows) { Eumail.setShows(context, it) }
    if (hasEumail && shows != MailView.Shows.MAIL_ELSEWHERE) {
        val picked = loaded(store, initial = null as Set<String>?) { Eumail.picked(context) }
        WhichInboxesButton(picked) { choosing = true }
    }
    Spacer(Modifier.height(20.dp))
    if (choosing) {
        val accounts by produceState<List<MailView.Account>?>(null) { value = withContext(Dispatchers.IO) { Eumail.accounts(context) } }
        WhichInboxesDialog(accounts, remember { Eumail.picked(context) }, done = { Eumail.setPicked(context, it) }) { choosing = false }
    }
}
