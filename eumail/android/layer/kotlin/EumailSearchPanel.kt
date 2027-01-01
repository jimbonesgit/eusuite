package com.fsck.k9.activity

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.view.isVisible
import androidx.lifecycle.Observer
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.fsck.k9.activity.compose.EumailSearchCore
import com.fsck.k9.activity.compose.EumailSearchCore.Mail
import com.fsck.k9.ui.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * eumail (layer file; docs/EUMAIL.md §20, §27): SEARCH SHOWS WHAT IT FINDS AS YOU TYPE, as eumail on the computer does
 * (Jim, 2026-12-20: "i search a name and it's just blank with nothing, very bad").
 *
 * A panel under the search box: People (a tap shows everything with them), then Mails, newest first. What is on the phone is
 * there at once; what every account's server finds joins it as it comes. This draws only: the search itself and all it found
 * are EumailFound's, so the panel can go and come back with the screen and nothing is lost.
 */
internal object EumailSearchPanel {
    fun attach(search: SearchView) {
        val activity = activityOf(search.context) ?: return
        val box = search.findViewById<EditText>(androidx.appcompat.R.id.search_src_text) ?: return
        val panel = Panel(activity, search, box)
        search.setTag(R.id.eumail_search_panel, panel)
        box.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) = panel.typed(s?.toString().orEmpty())
        })
        // the box leaves the screen with every menu made anew, and when a found mail is opened; it comes back with its search
        search.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { search.post { panel.back() } }
            override fun onViewDetachedFromWindow(v: View) { search.post { if (!search.isAttachedToWindow) panel.hide() } }
        })
        if (box.text.isNotBlank()) panel.typed(box.text.toString())
        search.post { panel.back() }
    }

    /** Enter: the panel stays, with the keyboard away. */
    fun submitted(search: SearchView): Boolean = (search.getTag(R.id.eumail_search_panel) as? Panel)?.entered() ?: false

    private tailrec fun activityOf(c: Context?): AppCompatActivity? = when (c) { is AppCompatActivity -> c; is ContextWrapper -> activityOf(c.baseContext); else -> null }

    private sealed class Row(val id: String) {
        class Title(val words: String, val asList: Boolean) : Row(words.substringBefore(' ') + asList)
        class Person(val address: String, val name: String?, val q: String) : Row("p$address")
        class Found(val mail: Mail, val q: String) : Row(mail.key)
        class Line(val words: String) : Row("line")

        fun same(o: Row) = when (this) {
            is Title -> o is Title && o.words == words
            is Person -> o is Person && o.name == name && o.q == q
            is Found -> o is Found && (o.mail === mail || o.mail.read == mail.read && o.mail.text == mail.text) && o.q == q
            is Line -> o is Line && o.words == words
        }
    }

    private class Panel(private val activity: AppCompatActivity, private val search: SearchView, private val box: EditText) {
        private var view: RecyclerView? = null
        private val rows = Rows()
        private var of = ""
        private val drawn = Observer<EumailFound.Shown> { show(it) }

        private val ink = color(com.google.android.material.R.attr.colorOnSurface)
        private val quiet = color(com.google.android.material.R.attr.colorOnSurfaceVariant)
        private val accent = color(androidx.appcompat.R.attr.colorPrimary)
        private val ground = color(com.google.android.material.R.attr.colorSurface)
        private val raised = color(com.google.android.material.R.attr.colorSurfaceContainerHigh)
        private val dp = activity.resources.displayMetrics.density
        private fun px(v: Int) = (v * dp + 0.5f).toInt()
        private fun color(attr: Int): Int = TypedValue().let { if (activity.theme.resolveAttribute(attr, it, true)) (if (it.resourceId != 0) activity.getColor(it.resourceId) else it.data) else 0xFF888888.toInt() }

        fun typed(text: String) {
            if (EumailFound.opening) return hide()
            EumailFound.start(text)
            if (text.isBlank()) hide() else appear()
        }

        fun entered(): Boolean {
            if (box.text.isBlank()) return false
            keyboardAway()
            return true
        }

        /** The box is on the screen again: with the search it had, where its list stood. */
        fun back() {
            if (!search.isShown || EumailFound.query.isEmpty()) return
            if (box.text.toString().trim() != EumailFound.query) {
                search.isIconified = false
                search.setQuery(EumailFound.query, false)
                keyboardAway()
            }
            EumailFound.seen()
            appear()
        }

        private fun keyboardAway() {
            activity.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(box.windowToken, 0)
            box.clearFocus()
        }

        fun hide() {
            EumailFound.changed.removeObserver(drawn)
            view?.isVisible = false
        }

        private fun appear() {
            val list = place() ?: return
            if (list.isVisible && rows.itemCount > 0) return
            list.isVisible = true
            val (at, by) = if (rows.itemCount == 0) EumailFound.place else 0 to 0
            EumailFound.changed.removeObserver(drawn)
            EumailFound.changed.observe(activity, drawn)
            if (at > 0) list.post { (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(at, by) }
        }

        private fun show(s: EumailFound.Shown) {
            val q = s.query
            if (q.isEmpty() || q != box.text.toString().trim()) return
            val all = ArrayList<Row>()
            if (s.people.isNotEmpty()) {
                all += Row.Title(activity.getString(R.string.eumail_search_people), asList = false)
                s.people.mapTo(all) { (address, name) -> Row.Person(address, name, q) }
            }
            if (s.mails.isNotEmpty()) {
                all += Row.Title(activity.getString(if (s.asking) R.string.eumail_search_mails_so_far else R.string.eumail_search_mails_count, s.count), asList = true)
                s.mails.mapTo(all) { Row.Found(it, q) }
            }
            all += Row.Line(when {
                s.asking -> activity.getString(R.string.eumail_search_looking)
                q.length < 2 -> activity.getString(R.string.eumail_search_more_letters)
                s.mails.isEmpty() && s.partly -> activity.getString(R.string.eumail_search_none_here, q)
                s.mails.isEmpty() -> activity.getString(R.string.eumail_search_none, q)
                s.partly -> activity.getString(R.string.eumail_search_partly)
                s.count > s.mails.size -> activity.getString(R.string.eumail_search_looking)
                else -> activity.getString(R.string.eumail_search_all_seen)
            })
            val list = view ?: return
            val top = (of.isNotEmpty() && of != q) || (!list.canScrollVertically(-1) && EumailFound.place.first == 0)
            of = q
            rows.submitList(all) { if (top) list.scrollToPosition(0) }
        }

        private fun place(): RecyclerView? {
            view?.takeIf { it.parent != null }?.let { return it }
            val root = activity.findViewById<View>(R.id.coordinator_layout) as? RelativeLayout ?: return null
            val top = root.findViewById<View>(R.id.app_bar_layout) ?: return null
            root.findViewById<View>(R.id.eumail_search_panel)?.let(root::removeView) // (another list's, gone since)
            val list = RecyclerView(activity).apply {
                id = R.id.eumail_search_panel
                setBackgroundColor(ground); isClickable = true; elevation = 2 * dp
                layoutManager = LinearLayoutManager(activity); adapter = rows; itemAnimator = null
                clipToPadding = false; setPadding(0, px(4), 0, px(24))
                addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(v: RecyclerView, dx: Int, dy: Int) {
                        if (dy == 0) return
                        val m = layoutManager as LinearLayoutManager
                        val at = m.findFirstVisibleItemPosition()
                        EumailFound.place = at to (m.findViewByPosition(at)?.top ?: 0)
                        if (m.findLastVisibleItemPosition() > rows.itemCount - 30) EumailFound.readMore()
                    }
                })
            }
            root.addView(list, RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { addRule(RelativeLayout.BELOW, top.id) })
            view = list
            return list
        }

        // ---- drawing -----------------------------------------------------------

        private inner class Rows : ListAdapter<Row, RecyclerView.ViewHolder>(object : DiffUtil.ItemCallback<Row>() {
            override fun areItemsTheSame(a: Row, b: Row) = a.id == b.id
            override fun areContentsTheSame(a: Row, b: Row) = a.same(b)
        }) {
            override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder = object : RecyclerView.ViewHolder(
                FrameLayout(activity).apply { layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) },
            ) {}
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, at: Int) = (holder.itemView as FrameLayout).run {
                removeAllViews()
                addView(when (val r = getItem(at)) {
                    is Row.Title -> title(r)
                    is Row.Person -> person(r.address, r.name, r.q)
                    is Row.Found -> mail(r.mail, r.q)
                    is Row.Line -> text(r.words, 14f, quiet, lines = 6).apply { setPadding(px(16), px(14), px(16), px(10)) }
                })
            }
        }

        private fun text(t: CharSequence, size: Float, tone: Int, lines: Int = 1, bold: Boolean = false) = TextView(activity).apply {
            text = t; textSize = size; setTextColor(tone); maxLines = lines; ellipsize = TextUtils.TruncateAt.END
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

        private fun title(r: Row.Title) = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text(r.words, 13f, quiet, bold = true).apply { setPadding(px(16), px(12), px(16), px(4)) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (r.asList) addView(text(activity.getString(R.string.eumail_search_as_list), 14f, accent, bold = true).apply {
                setPadding(px(16), px(12), px(16), px(12)); pressed(this); setOnClickListener { EumailFound.openAsList(activity) }
            })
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

        private fun person(address: String, name: String?, q: String): View {
            val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            body.addView(text(marked(name ?: address, q), 16f, ink))
            if (name != null) body.addView(text(marked(address, q), 14f, quiet))
            return row(initial(name ?: address), body) { box.setText(address); box.setSelection(address.length); keyboardAway() }
        }

        private fun mail(m: Mail, q: String): View {
            val from = m.from.firstOrNull()
            val who = (from?.name?.takeIf { it.isNotBlank() } ?: from?.address).orEmpty()
            val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            body.addView(LinearLayout(activity).apply {
                addView(text(marked(who, q), 15f, ink, bold = !m.read), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(text(day(m.at), 13f, quiet).apply { setPadding(px(10), 0, 0, 0) })
            })
            body.addView(text(marked(m.subject.ifBlank { activity.getString(R.string.general_no_subject) }, q), 15f, ink, bold = !m.read))
            val below = lineWith(m, q)
            if (below.isNotEmpty()) body.addView(text(marked(below, q), 14f, quiet))
            return row(initial(who), body) { EumailFound.open(activity, m) }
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
    }
}
