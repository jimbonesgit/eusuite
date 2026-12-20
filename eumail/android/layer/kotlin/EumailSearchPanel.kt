package com.fsck.k9.activity

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.view.isVisible
import app.k9mail.legacy.di.DI
import app.k9mail.legacy.mailstore.MessageStoreManager
import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.activity.compose.EumailPeople
import com.fsck.k9.activity.compose.EumailPeopleCore
import com.fsck.k9.activity.compose.EumailSearchCore
import com.fsck.k9.activity.compose.EumailSearchCore.Mail
import com.fsck.k9.backend.BackendManager
import com.fsck.k9.ui.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import net.thunderbird.legacy.logging.Log

/**
 * eumail (layer file; docs/EUMAIL.md §19): SEARCH SHOWS WHAT IT FINDS AS YOU TYPE, as eumail on the computer does
 * (Jim, 2026-12-20: "i search a name and it's just blank with nothing, very bad" · "all of that we did should be on both").
 *
 * Upstream's search waits for Enter, opens another screen, and looks only through the mails on the phone, often those of
 * the one open folder: the newest 25. Here a panel stands under the search box: People (a tap shows everything with them),
 * then Mails, best first by the desktop's rules (EumailSearchCore). What is on the phone is there at once; a moment after
 * the typing pauses, and on Enter, each account's own server is asked too, over all its mail, and what it finds joins the
 * list. A line always says what is happening: it is never just empty. Nothing found is stored; a mail that is only on the
 * server is fetched when it is tapped. "Show as a list" opens upstream's own result list, for its selecting and swiping.
 */
internal object EumailSearchPanel {
    private const val PAUSE_MS = 600L
    private const val ASK_FROM = 2
    private const val FROM_SERVER = 60
    /** Asked for outright (Enter, a person tapped): everything there is, this many a folder at most. */
    private const val EVERYTHING = 1000
    private const val STEP = 60
    private const val PEOPLE_TYPING = 4

    /**
     * The words of a search a found mail was opened from. Upstream opens a mail by a new intent on the same screen, which
     * throws the list and its search box away, so Back came to the Inbox with the search gone (seen on an emulator,
     * 2026-12-20). The next search box shown takes them back, with the results, within [REOPEN_MS].
     */
    private var reopen: Pair<String, Long>? = null
    private const val REOPEN_MS = 10 * 60 * 1000L

    /** [list]: upstream's own search for the words. */
    fun attach(search: SearchView, list: (String) -> Unit) {
        val activity = activityOf(search.context) ?: return
        val box = search.findViewById<TextView>(androidx.appcompat.R.id.search_src_text) ?: return
        val panel = Panel(activity, box, list)
        search.setTag(R.id.eumail_search_panel, panel)
        box.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) = panel.typed(s?.toString().orEmpty())
        })
        fun again() {
            val (q, at) = reopen ?: return
            if (!search.isShown) return
            reopen = null
            if (SystemClock.elapsedRealtime() - at > REOPEN_MS) return
            search.isIconified = false
            search.setQuery(q, false)
            panel.entered(q)
        }
        search.post { again() }
        search.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { search.post { again() } }
            override fun onViewDetachedFromWindow(v: View) = panel.hide()
        })
    }

    /** Enter: the panel stays, whole, with the keyboard away. False where there is no panel (upstream's search then). */
    fun submitted(search: SearchView, query: String): Boolean = (search.getTag(R.id.eumail_search_panel) as? Panel)?.entered(query) ?: false

    private tailrec fun activityOf(c: Context?): AppCompatActivity? = when (c) { is AppCompatActivity -> c; is ContextWrapper -> activityOf(c.baseContext); else -> null }

    private class Panel(private val activity: AppCompatActivity, private val box: TextView, private val list: (String) -> Unit) {
        private val main = Handler(Looper.getMainLooper())
        private val here = Executors.newSingleThreadExecutor()
        private val servers = Executors.newFixedThreadPool(3)
        private var view: ScrollView? = null
        private var rows: LinearLayout? = null
        @Volatile private var turn = 0
        private var query = ""
        private var whole = false
        private var shown = STEP
        private var asking = 0
        private var silent = false
        private val found = LinkedHashMap<String, Mail>()
        private val askLater = Runnable { ask(query) }

        private val ink = color(com.google.android.material.R.attr.colorOnSurface)
        private val quiet = color(com.google.android.material.R.attr.colorOnSurfaceVariant)
        private val accent = color(androidx.appcompat.R.attr.colorPrimary)
        private val ground = color(com.google.android.material.R.attr.colorSurface)
        private val raised = color(com.google.android.material.R.attr.colorSurfaceContainerHigh)
        private val dp = activity.resources.displayMetrics.density
        private fun px(v: Int) = (v * dp + 0.5f).toInt()
        private fun color(attr: Int): Int = TypedValue().let { if (activity.theme.resolveAttribute(attr, it, true)) (if (it.resourceId != 0) activity.getColor(it.resourceId) else it.data) else 0xFF888888.toInt() }

        fun typed(text: String) {
            val q = text.trim()
            if (q == query && q.isNotEmpty() && view?.isVisible == true) return
            main.removeCallbacks(askLater)
            turn++
            query = q; whole = false; shown = STEP; asking = 0; silent = false
            synchronized(found) { found.clear() }
            if (q.isEmpty()) return hide()
            look()
            if (q.length >= ASK_FROM) main.postDelayed(askLater, PAUSE_MS)
        }

        fun entered(text: String): Boolean {
            if (text.isBlank()) return false
            if (text.trim() != query) typed(text)
            main.removeCallbacks(askLater)
            whole = true; shown = STEP
            turn++ // (what has been found stays; the servers are asked again, this time for all of it)
            activity.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(box.windowToken, 0)
            ask(query)
            return true
        }

        fun hide() {
            main.removeCallbacks(askLater)
            turn++
            view?.isVisible = false
            rows?.removeAllViews()
            query = ""
        }

        /** What is known now, from the phone and from what the servers have answered so far. */
        private fun look() {
            val mine = turn; val q = query; val all = whole; val most = if (all) shown else 25
            here.execute {
                val book = runCatching { EumailPeople.book() }.onFailure { Log.w(it, "eumail: search") }.getOrNull() ?: return@execute
                val people = book.people.find(q, most = if (all) 12 else PEOPLE_TYPING)
                val asked = EumailPeopleCore.words(q)
                // the addresses that go by the words, also in mails where the name is written otherwise
                val known = people.filter { (a, n) -> asked.all { w -> (EumailPeopleCore.words(n.orEmpty()) + EumailPeopleCore.words(a)).any { it.startsWith(w) } } }.map { it.first }.toSet()
                val hits = EumailSearchCore.search(q, book.mails + synchronized(found) { found.values.toList() }, known, System.currentTimeMillis(), most + 1)
                val count = people.map { book.people.mailsWith(it.first) }
                main.post { if (mine == turn) show(q, people, count, hits.take(most), hits.size > most && all) }
            }
        }

        /** Every account's server, over all its mail. */
        private fun ask(q: String) {
            if (q.isEmpty()) return
            val mine = turn; val newest = if (whole) EVERYTHING else FROM_SERVER
            val accounts = runCatching { EumailPeople.accounts() }.getOrNull().orEmpty()
            asking = accounts.size; silent = false
            look()
            for (account in accounts) servers.execute {
                var well = false
                try {
                    val backend = DI.get(BackendManager::class.java).getBackend(account.uuid)
                    for ((folder, server) in EumailPeople.foldersToSearch(account)) {
                        if (mine != turn) return@execute
                        val got = backend.eumailHeaders(server, asServerWords(q), newest)
                        well = true
                        synchronized(found) {
                            for (h in got) Mail(account.uuid, folder, h.uid, EumailPeople.who(h.from), EumailPeople.who(h.to + h.cc), h.subject, "", h.at, h.read, here = false)
                                .let { if (mine == turn) found.putIfAbsent(it.same, it) }
                        }
                        if (got.isNotEmpty()) main.post { if (mine == turn) look() }
                    }
                } catch (e: Exception) {
                    Log.w(e, "eumail: an account's server could not be searched")
                } finally {
                    main.post { if (mine == turn) { asking--; if (!well) silent = true; look() } }
                }
            }
        }

        /** Servers look for the letters as sent, and many take plain letters only: "Zoë" is asked as "Zoe". */
        private fun asServerWords(q: String): String =
            java.text.Normalizer.normalize(q, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").let { p -> if (p.all { it.code < 128 }) p else q }

        // ---- drawing -----------------------------------------------------------

        private fun show(q: String, people: List<Pair<String, String?>>, count: List<Int>, hits: List<EumailSearchCore.Hit>, more: Boolean) {
            val list = place() ?: return
            list.removeAllViews()
            if (people.isNotEmpty()) {
                list.addView(title(R.string.eumail_search_people))
                people.forEachIndexed { i, (address, name) -> list.addView(person(address, name, count[i], q)) }
            }
            if (hits.isNotEmpty()) {
                list.addView(title(R.string.eumail_search_mails))
                for (h in hits) list.addView(mail(h, q))
                if (more) list.addView(action(activity.getString(R.string.eumail_search_show_more)) { shown += STEP; look() })
            }
            list.addView(line(when {
                asking > 0 -> activity.getString(R.string.eumail_search_looking)
                hits.isEmpty() && people.isEmpty() && silent -> activity.getString(R.string.eumail_search_none_here, q)
                hits.isEmpty() && people.isEmpty() && q.length < ASK_FROM -> activity.getString(R.string.eumail_search_more_letters)
                hits.isEmpty() -> activity.getString(R.string.eumail_search_none, q)
                silent -> activity.getString(R.string.eumail_search_partly)
                else -> activity.getString(R.string.eumail_search_all_seen)
            }))
            if (hits.isNotEmpty()) list.addView(action(activity.getString(R.string.eumail_search_as_list)) { list(q) })
            view?.isVisible = true
        }

        private fun place(): LinearLayout? {
            rows?.takeIf { view?.parent != null }?.let { return it }
            val root = activity.findViewById<View>(R.id.coordinator_layout) as? RelativeLayout ?: return null
            val top = root.findViewById<View>(R.id.app_bar_layout) ?: return null
            val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(4), 0, px(24)) }
            val scroll = ScrollView(activity).apply {
                id = R.id.eumail_search_panel
                setBackgroundColor(ground); isClickable = true; elevation = 2 * dp; isFillViewport = true
                addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            root.addView(scroll, RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { addRule(RelativeLayout.BELOW, top.id) })
            view = scroll; rows = column
            return column
        }

        private fun text(t: CharSequence, size: Float, tone: Int, lines: Int = 1, bold: Boolean = false) = TextView(activity).apply {
            text = t; textSize = size; setTextColor(tone); maxLines = lines; ellipsize = TextUtils.TruncateAt.END
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

        private fun title(words: Int) = text(activity.getString(words), 13f, quiet, bold = true).apply { setPadding(px(16), px(12), px(16), px(4)) }
        private fun line(words: String) = text(words, 14f, quiet, lines = 6).apply { setPadding(px(16), px(14), px(16), px(10)) }

        private fun action(words: String, go: () -> Unit) = text(words, 14f, accent, bold = true).apply {
            setPadding(px(16), px(12), px(16), px(12)); pressed(this); setOnClickListener { go() }
        }

        private fun pressed(v: View) { TypedValue().let { if (activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)) v.setBackgroundResource(it.resourceId) } }

        private fun row(letter: String, body: LinearLayout, go: () -> Unit) = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(16), px(8), px(16), px(8)); minimumHeight = px(56)
            pressed(this)
            addView(text(letter, 16f, ink, bold = true).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(raised) }
            }, LinearLayout.LayoutParams(px(38), px(38)).apply { marginEnd = px(14) })
            addView(body, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            setOnClickListener { go() }
        }

        private fun initial(name: String) = name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"

        private fun marked(t: String, q: String): CharSequence = SpannableString(t).apply {
            for (r in EumailSearchCore.marks(t, q)) {
                setSpan(StyleSpan(Typeface.BOLD), r.first, r.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(accent), r.first, r.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        private fun person(address: String, name: String?, mails: Int, q: String): View {
            val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            body.addView(text(marked(name ?: address, q), 16f, ink))
            val n = if (mails > 0) activity.resources.getQuantityString(R.plurals.eumail_search_mails_with, mails, mails) else null
            body.addView(text(marked(listOfNotNull(address.takeIf { name != null }, n).joinToString(" · "), q), 14f, quiet))
            return row(initial(name ?: address), body) {
                (box as? android.widget.EditText)?.let { it.setText(address); it.setSelection(address.length) }
                entered(address)
            }
        }

        private fun mail(h: EumailSearchCore.Hit, q: String): View {
            val m = h.mail
            val from = m.from.firstOrNull()
            val who = (from?.name?.takeIf { it.isNotBlank() } ?: from?.address).orEmpty()
            val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            body.addView(LinearLayout(activity).apply {
                addView(text(marked(who, q), 15f, ink, bold = !m.read), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(text((if (h.mails > 1) "${h.mails} · " else "") + day(m.at), 13f, quiet).apply { setPadding(px(10), 0, 0, 0) })
            })
            body.addView(text(marked(m.subject.ifBlank { activity.getString(R.string.general_no_subject) }, q), 15f, ink, bold = !m.read))
            val below = lineWith(m, q)
            if (below.isNotEmpty()) body.addView(text(marked(below, q), 14f, quiet))
            return row(initial(who), body) { open(m) }
        }

        /** The part of the text the words are in; else who it went to, when that is why it was found; else how it begins. */
        private fun lineWith(m: Mail, q: String): String {
            val at = EumailSearchCore.marks(m.text, q).firstOrNull()
            if (at != null) return (if (at.first > 30) "…" else "") + m.text.substring(if (at.first > 30) m.text.indexOf(' ', at.first - 30).coerceIn(0, at.first) else 0).trim().replace('\n', ' ')
            val to = m.to.firstOrNull { EumailSearchCore.marks(it.name.orEmpty() + " " + it.address, q).isNotEmpty() }
            if (to != null) return activity.getString(R.string.eumail_search_to, to.name?.takeIf { it.isNotBlank() } ?: to.address)
            return m.text.trim().replace('\n', ' ')
        }

        /** The time for today, else the family's date. */
        private fun day(at: Long): String {
            if (at <= 0L) return ""
            val today = Calendar.getInstance().let { c -> c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.timeInMillis }
            return SimpleDateFormat(if (at >= today) "HH:mm" else "yyyy/MM/dd", Locale.ROOT).format(Date(at))
        }

        /** On the phone: opened. Only on the server: fetched first, which takes a moment and is said. */
        private fun open(m: Mail) {
            val ref = MessageReference(m.account, m.folder, m.uid)
            reopen = query to SystemClock.elapsedRealtime()
            fun go() { if (!activity.isFinishing) activity.startActivity(MessageHomeActivity.actionDisplayMessageIntent(activity, ref)) }
            if (m.here) return go()
            val wait = Toast.makeText(activity, R.string.eumail_search_fetching, Toast.LENGTH_LONG).also { it.show() }
            servers.execute {
                val got = runCatching {
                    val account = EumailPeople.accounts().first { it.uuid == m.account }
                    val server = DI.get(MessageStoreManager::class.java).getMessageStore(account.id).getFolderServerId(m.folder)!!
                    DI.get(BackendManager::class.java).getBackend(m.account).downloadMessageStructure(server, m.uid)
                }.onFailure { Log.w(it, "eumail: a found mail could not be fetched") }.isSuccess
                main.post { wait.cancel(); if (got) go() else Toast.makeText(activity, R.string.eumail_search_not_fetched, Toast.LENGTH_LONG).show() }
            }
        }
    }
}
