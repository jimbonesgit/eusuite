package com.eumeter.eumessages

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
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
    fun setShows(context: Context, s: MailView.Shows) { prefs(context).edit().putInt("mailShows", s.key).apply(); changed(); Store.get(context).bump() }

    /**
     * WHEN EUMAIL IS ASKED AGAIN (Jim, 2026-11-23: "responsiveness and like calm flows"). eumail's inbox used to be
     * asked over the seam at every change of eumessages' own store (each message arriving, each tap that wrote
     * anything), though nothing of eumail's had changed. eumail does not say when its mail changes, so it is asked
     * again only when something here changes what is asked or what eumail holds (the switches, the inboxes picked,
     * a mark read or unread sent to it: [changed]), when eumessages comes back to the front (the person may have read
     * in eumail), and every [EVERY_MS] while a list of mail is on screen.
     */
    val asks = kotlinx.coroutines.flow.MutableStateFlow(0)
    fun changed() { asks.value++ }
    const val EVERY_MS = 60_000L

    /**
     * "Show mail from eumail" (Settings › Mail; Jim, 2026-11-22: mail is off here until asked for). Never
     * touched = off — except for whoever already had eumail's mail here on purpose
     * ([MailView.hadEumailOnPurpose]), read once and written down, so nothing they set up goes unasked.
     */
    fun fromEumail(context: Context): Boolean {
        val p = prefs(context)
        if (!p.contains(FROM_EUMAIL)) {
            val had = MailView.hadEumailOnPurpose(
                if (p.contains("mailShows")) shows(context) else null, p.getBoolean("mailPicked", false), installed(context),
            )
            p.edit().putBoolean(FROM_EUMAIL, had).apply()
        }
        return p.getBoolean(FROM_EUMAIL, false)
    }
    fun setFromEumail(context: Context, on: Boolean) { prefs(context).edit().putBoolean(FROM_EUMAIL, on).apply(); changed(); Store.get(context).bump() }
    private const val FROM_EUMAIL = "mailFromEumail"

    /** eumail's mail shows here: the switch is on and eumail is on this phone. Everything that asks eumail goes through this. */
    fun on(context: Context): Boolean = installed(context) && fromEumail(context)

    /** The choice in force ([MailView.inForce]): neither switch on = only messages, no Email tab, eumail not asked. */
    fun effective(context: Context, store: Store): MailView.Shows = MailView.inForce(store.showEmails, on(context), shows(context))

    /**
     * STOP SHOWING MAIL HERE ([MailView.STOP_TITLE]): both of Settings › Mail's switches off at once. Nothing
     * kept is deleted (mail taken from notifications stays in the store, hidden, as with the switch itself)
     * and eumail is no longer asked. Returns the way back: the switches as they stood.
     */
    fun stopShowing(context: Context, store: Store): () -> Unit {
        val app = context.applicationContext
        val alone = store.showEmails; val eumail = fromEumail(app)
        if (eumail) setFromEumail(app, false)
        if (alone) store.showEmails = false
        return { if (eumail) setFromEumail(app, true); if (alone) store.showEmails = true }
    }

    /**
     * THE ONE QUIET LINE for whoever's mail was kept on from before ([MailView.keptHintDue]). [noteKept]
     * judges it once, when the inbox first shows after the update (0 = not due, 1 = due, 2 = said);
     * [takeKeptHint] is asked where mail shows and answers true exactly once.
     */
    fun noteKept(context: Context, store: Store) {
        val p = prefs(context)
        if (!p.contains(KEPT_HINT)) p.edit().putInt(KEPT_HINT, if (MailView.keptHintDue(store.showEmails, on(context))) 1 else 0).apply()
    }
    fun takeKeptHint(context: Context, store: Store): Boolean {
        noteKept(context, store)
        val p = prefs(context)
        if (p.getInt(KEPT_HINT, 0) != 1) return false
        p.edit().putInt(KEPT_HINT, 2).apply()
        return true
    }
    private const val KEPT_HINT = "mailKeptHint"

    /** The addresses of the accounts eumail shows here ([MailView.heldAddresses]); null = eumail didn't say. Blocking. */
    fun heldAddresses(context: Context): Set<String>? = if (!on(context)) null else MailView.heldAddresses(accounts(context), picked(context))

    /** The inboxes the person chose ("<account>/<folder>"); null = every account's Inbox. */
    fun picked(context: Context): Set<String>? =
        if (!prefs(context).getBoolean("mailPicked", false)) null else prefs(context).getStringSet("mailInboxes", emptySet())
    fun setPicked(context: Context, ids: Set<String>?) {
        prefs(context).edit().apply { if (ids == null) remove("mailInboxes").putBoolean("mailPicked", false) else putStringSet("mailInboxes", ids).putBoolean("mailPicked", true) }.apply()
        changed(); Store.get(context).bump()
    }

    // ── the seam: blocking, call off the main thread ────────────────────────
    fun accounts(context: Context): List<MailView.Account> = MailView.accounts(EuSeam.call(context, EuApps.EUMAIL, "accounts")?.getString("json"))

    /** eumail's threads for the chosen inboxes, newest first, and the unread count; null = eumail absent or silent. */
    fun inbox(context: Context, max: Int = 60): Pair<List<MailView.Thread>, Int>? =
        inboxAsIs(context, max)?.let { (t, n) -> heldAsRead(context, t) to n }

    /** [inbox] as eumail gave it, before a Mark all read waiting for its Undo is laid over it ([heldAsRead]). */
    fun inboxAsIs(context: Context, max: Int = 60): Pair<List<MailView.Thread>, Int>? {
        if (!on(context)) return null
        val extras = MailView.only(picked(context))?.let { Bundle().apply { putStringArrayList("only", it) } }
        val b = EuSeam.call(context, EuApps.EUMAIL, "inbox", max.toString(), extras) ?: return null
        return MailView.threads(b.getString("json")) to b.getInt("unread")
    }

    fun search(context: Context, words: String): List<MailView.Thread> =
        if (words.isBlank() || !on(context)) emptyList() else heldAsRead(context, MailView.threads(EuSeam.call(context, EuApps.EUMAIL, "search", words.trim())?.getString("json")))

    /** A Mark all read waiting for its Undo ([HeldRead]) already shows its threads read here. */
    fun heldAsRead(context: Context, threads: List<MailView.Thread>): List<MailView.Thread> {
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
        threads.isEmpty() || (EuSeam.call(context, EuApps.EUMAIL, "unread", null, Bundle().apply { putStringArrayList("ids", ArrayList(threads)) }) != null).also { changed() }

    /** Every unread mail of these threads (ids as the inbox gave them) read in eumail; false = not done. */
    fun markRead(context: Context, threads: List<String>): Boolean =
        threads.isEmpty() || (EuSeam.call(context, EuApps.EUMAIL, "read", null, Bundle().apply { putStringArrayList("ids", ArrayList(threads)) }) != null).also { changed() }

    /** eumail says "busy" after 4.5 s of its own; it may have to start first. */
    private const val TRANSLATE_MS = 10_000L

    /** A message in another language, by eumail's own translator and rules (Translating); null = no eumail, or one that can't yet. Blocking. */
    fun translate(context: Context, text: String, sample: String, asked: Boolean): Translating.Said? = if (!installed(context)) null else
        EuSeam.call(context, EuApps.EUMAIL, "translate", null, Bundle().apply { putString("text", text); putString("sample", sample); putBoolean("asked", asked) }, TRANSLATE_MS)?.let { b ->
            fun s(k: String) = b.getString(k).orEmpty()
            Translating.Said(s("state").ifEmpty { return null }, s("from"), s("to"), s("fromName"), s("toName"), s("text"), b.getLong("toFetch"), s("why"))
        }
    fun neverTranslate(context: Context, language: String): Boolean = EuSeam.call(context, EuApps.EUMAIL, "never", language)?.getBoolean("ok") == true

    // ── into eumail: links, started from the screen the person is on ────────
    fun open(context: Context, t: MailView.Thread) = EuSeam.open(context, MailView.openLink(t))
    fun reply(context: Context, t: MailView.Thread) = EuSeam.open(context, MailView.replyLink(t))

    /** eumail's composer, else whatever the phone writes mail with; false = nothing took it. */
    fun compose(context: Context, to: String = ""): Boolean {
        if (installed(context) && EuSeam.open(context, MailView.composeLink(to))) return true
        return runCatching { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(to, "@,"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
}

/**
 * What eumail answers, asked over the seam only when there is reason to think it changed ([Eumail.asks]): when
 * [keys] change, when something here changed what eumail holds or what is asked of it, when eumessages comes back
 * to the front, and every [Eumail.EVERY_MS] while this is on screen and in front. Never at a change of eumessages'
 * own store. [keep] as in [loaded]: drawn at once with the last answer.
 */
@Composable
internal fun <T> askedOfEumail(vararg keys: Any?, initial: T, keep: String? = null, read: () -> T): T {
    val asked by Eumail.asks.collectAsState()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var back by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        var away = false
        val watch = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> away = true
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> if (away) { away = false; back++ }
                else -> Unit
            }
        }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch) }
    }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(Eumail.EVERY_MS)
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) tick++
        }
    }
    @Suppress("UNCHECKED_CAST")
    val start = if (keep != null && Kept.has(keep)) Kept.get(keep) as T else initial
    val state by produceState(start, asked, back, tick, *keys) {
        val r = withContext(Dispatchers.IO) { read() }
        if (keep != null) Kept.put(keep, r)
        value = r
    }
    return state
}

/** [Eumail.stopShowing], and the chip that says so with Undo: from the Email side's gear and from a mail row's menu. */
internal fun stopShowingMail(context: Context, store: Store, chips: com.eumeter.look.EuChips) {
    val back = Eumail.stopShowing(context, store)
    chips.offer(MailView.STOP_DONE) { back() }
}

/** One of eumail's threads as a row (the row itself is shared with the desktop: shared/MailParts.kt). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun MailThreadRow(
    t: MailView.Thread, showSource: Boolean,
    /** Picked like any conversation (Picks): a long press starts or adds; while picking a tap picks. */
    selection: com.eumeter.look.EuSelection<String>? = null, canPick: Boolean = false, pick: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val key = Picks.mail(t.id)
    val selecting = canPick && selection?.active == true
    val picked = selecting && key in selection!!
    MailThreadLine(
        t, showSource, LocalLook.current.compact, shortWhen(context, t.time), accentBrush(), onAccent(),
        Modifier
            .background(if (picked) androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .combinedClickable(onLongClick = { if (canPick) pick(key) }) { if (selecting) pick(key) else Eumail.open(context, t) },
    )
}

/**
 * Settings › Mail: the two ways mail shows here, both off until switched on (each switch is the whole consent);
 * then how it shows, and which of eumail's inboxes (the choices are shared with the desktop).
 */
@Composable
internal fun MailSettings(store: Store) {
    val context = LocalContext.current
    val hasEumail = loaded(store, initial = false) { Eumail.installed(context) }
    val alone = loaded(store, initial = false) { store.showEmails }
    val fromEumail = loaded(store, initial = false) { Eumail.on(context) }
    val shows = loaded(store, initial = MailView.DEFAULT) { Eumail.effective(context, store) }
    var choosing by remember { mutableStateOf(false) }
    EuSection(MailView.SETTINGS_TITLE)
    com.eumeter.look.EuSwitchRow(MailView.ALONE_TITLE, alone, { store.showEmails = it }, about = MailView.ALONE_ABOUT)
    // offered only with eumail here; without it the row is ghosted and says so, and nothing asks for it to be installed
    com.eumeter.look.EuSwitchRow(
        MailView.EUMAIL_TITLE, fromEumail, { Eumail.setFromEumail(context, it) },
        about = if (hasEumail) MailView.EUMAIL_ABOUT else MailView.eumailAbsent("phone"), enabled = hasEumail,
    )
    // how mail shows applies once mail shows at all
    if (shows != MailView.Shows.MAIL_ELSEWHERE) MailShowsChoices(shows) { Eumail.setShows(context, it) }
    if (fromEumail) {
        val picked = loaded(store, initial = null as Set<String>?) { Eumail.picked(context) }
        WhichInboxesButton(picked) { choosing = true }
    }
    Spacer(Modifier.height(20.dp))
    if (choosing) {
        val accounts by produceState<List<MailView.Account>?>(null) { value = withContext(Dispatchers.IO) { Eumail.accounts(context) } }
        WhichInboxesDialog(accounts, remember { Eumail.picked(context) }, done = { Eumail.setPicked(context, it) }) { choosing = false }
    }
}
