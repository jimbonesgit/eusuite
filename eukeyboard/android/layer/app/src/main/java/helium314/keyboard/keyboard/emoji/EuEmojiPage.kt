// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.eumeter.eukeyboard.emoji.EmojiSections
import com.eumeter.eukeyboard.emoji.EuEmoji
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.emoji.EmojiCategory.Category
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.DictionaryInfoUtils
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.prefs

/**
 * THE EMOJI PAGE ARRANGED AS PEOPLE KNOW IT (Jim, 2026-12-23: "more like gboard would be better"), over
 * HeliBoard's own emoji page and with nothing of HeliBoard's taken away.
 *
 * This file is ours but lives in HeliBoard's package, because the things it stands on (the categories, their
 * keyboards, the page view) are visible only from inside it. It adds two things to [EmojiPalettesView]:
 *
 *  1. A SEARCH FIELD at the left of the row of category icons, shown only where search can work (an emoji
 *     dictionary is there for a language in use). It opens HeliBoard's own emoji search, by the same key code
 *     as the search key of the bottom row, which stays where it is.
 *
 *  2. ONE LIST. HeliBoard shows a category at a time and moves between them sideways. Here, while "Emoji as
 *     one list" is on (it starts on), every category is in one list that scrolls up and down: a heading, then
 *     that category's emoji, then the next heading. What was used lately comes first when there is any, and
 *     the page opens there. Pressing a category's icon goes to its heading, and the marked icon follows the
 *     scrolling. The emoji themselves are HeliBoard's own page views fed by HeliBoard's own keyboards, so a
 *     press, a hold for the skin tones or the name, and the bin on a recent one are exactly theirs.
 *
 * A category's file is read the first time its size is needed. Reading all of them when the page opens would
 * stall the opening, so the list starts with what is seen first and the others are added one by one while
 * nothing is being scrolled, or at once when they are asked for (an icon pressed, the end of the list reached).
 *
 * Whatever goes wrong in here, the list is taken out and HeliBoard's page is shown as it was: emoji never
 * depend on this file.
 */
internal class EuEmojiPage private constructor(
    private val view: EmojiPalettesView,
    private val pager: ViewPager2,
    private val categories: EmojiCategory,
    private val indicator: View,
    private val tabs: LinearLayout?,
) {
    /** The one list; null while HeliBoard's pages are shown (the setting is off, or the list failed). */
    private var list: RecyclerView? = null
    private var search: View? = null
    private val sections = EmojiSections<Category>()
    /** Categories whose size has been read since the keyboards were last thrown away: adding them costs nothing. */
    private val known = HashSet<Category>()
    /** True while WE are moving the mark because the list scrolled: the list must not then jump to it. */
    private var following = false
    /** True after a jump to a heading, until a finger moves the list: the mark stays on what was asked for. */
    private var held = false
    private var wanting = false
    /** True while some category is not in the list yet. */
    private var more = true
    private var generation = 0

    // ── what EmojiPalettesView calls (each line of it is a named edit in eukeyboard/android/edits_emoji.py) ──

    /** The page has just been opened (or laid again): begin at the top, on what was used lately. */
    fun opened() {
        try {
            search?.visibility =
                if (DictionaryInfoUtils.getLocalesWithEmojiDicts(view.context).isNotEmpty()) View.VISIBLE else View.GONE
        } catch (t: Throwable) {
            Log.w(TAG, "the search field could not be decided", t)
        }
        val rv = list ?: return
        try {
            size(rv)
            start(rv)
        } catch (t: Throwable) {
            fail(t)
        }
    }

    /**
     * A category was chosen. Answers true when the one list has dealt with it (HeliBoard then leaves its pager
     * alone), false when HeliBoard's pages are the ones shown.
     */
    fun show(category: Category, initial: Boolean): Boolean {
        val rv = list ?: return false
        if (following || initial) return true
        return try {
            while (category !in sections && loadNext(rv)) { /* everything before it has to be in the list first */ }
            val at = sections.headingOf(category)
            held = true
            (rv.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(if (at < 0) 0 else at, 0)
            true
        } catch (t: Throwable) {
            fail(t)
            false
        }
    }

    /** The recent emoji changed. Answers true when the one list has shown it. */
    fun recentsChanged(): Boolean {
        val rv = list ?: return false
        return try {
            val shown = Category.RECENTS in sections
            if (shown != hasRecents()) restructure(rv)
            else if (shown) rv.adapter?.notifyItemChanged(sections.rowOf(Category.RECENTS, 0))
            true
        } catch (t: Throwable) {
            fail(t)
            false
        }
    }

    /** HeliBoard threw its emoji keyboards away (a setting changed, memory is short): every size is unknown again. */
    fun reset() {
        val rv = list ?: return
        try {
            generation++
            known.clear()
            sections.clear()
            rv.adapter?.notifyDataSetChanged()
            // When the page is being laid again, opened() follows at once and fills the list. When it is not
            // (memory was short while the page is in front of the person), fill it ourselves.
            rv.post {
                try {
                    if (list === rv && sections.count == 0 && view.isShown) start(rv)
                } catch (t: Throwable) {
                    fail(t)
                }
            }
        } catch (t: Throwable) {
            fail(t)
        }
    }

    // ── the search field ──

    private fun addSearch() {
        val strip = tabs ?: return
        // no icons, no row: HeliBoard adds them only while the strip above the keys is in use
        if (!Settings.getValues().isSecondaryStripVisible || strip.childCount == 0) return
        val context = strip.context
        val colors = Settings.getValues().mColors
        val density = context.resources.displayMetrics.density
        fun dp(n: Int) = (n * density).toInt()
        val field = TextView(context).apply {
            text = context.getString(R.string.eu_emoji_search)
            contentDescription = context.getString(R.string.emoji_search_title)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(colors.get(ColorType.EMOJI_SEARCH_TEXT))
            alpha = 0.8f
            setPadding(dp(8), 0, dp(6), 0)
            KeyboardIconsSet.instance.getNewDrawable(KeyboardIconsSet.NAME_SEARCH_KEY, context)?.let { icon ->
                icon.setBounds(0, 0, dp(16), dp(16))
                colors.setColor(icon, ColorType.EMOJI_CATEGORY)
                setCompoundDrawables(icon, null, null, null)
                compoundDrawablePadding = dp(4)
            }
            // the shape of a field (the corner the layer's other strip buttons have), in the tone of
            // HeliBoard's own emoji search field
            background = GradientDrawable().apply {
                cornerRadius = 8 * density
                setColor(colors.get(ColorType.EMOJI_SEARCH_BACKGROUND))
            }
            setOnClickListener {
                try {
                    AudioAndHapticFeedbackManager.getInstance()
                        .performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, view, HapticEvent.KEY_PRESS)
                    view.euCode(KeyCode.EMOJI_SEARCH)
                } catch (t: Throwable) {
                    Log.w(TAG, "emoji search could not be opened", t)
                }
            }
        }
        val holder = FrameLayout(context)
        colors.setBackground(holder, ColorType.STRIP_BACKGROUND)
        holder.addView(field, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            .apply { setMargins(dp(6), dp(6), dp(3), dp(6)) })
        holder.visibility = View.GONE // opened() shows it where search can work
        strip.addView(holder, 0, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT,
            EuEmoji.searchWeight(strip.childCount)))
        search = holder
    }

    // ── the one list ──

    private fun makeList() {
        val context = view.context
        val at = view.indexOfChild(pager)
        check(at >= 0) { "HeliBoard's pager is not where it was" }
        val rv = RecyclerView(context)
        rv.layoutManager = LinearLayoutManager(context)
        rv.itemAnimator = null // a recent emoji arriving is not an event to animate
        rv.layoutDirection = View.LAYOUT_DIRECTION_LTR // as HeliBoard's emoji pages are
        rv.setPersistentDrawingCache(ViewGroup.PERSISTENT_NO_CACHE) // as HeliBoard sets on its own lists
        rv.adapter = Rows()
        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) held = false
            }

            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                try {
                    follow(recyclerView)
                } catch (t: Throwable) {
                    // not fail(): a list may not be taken apart in the middle of its own scrolling
                    Log.w(TAG, "the mark could not follow", t)
                }
            }
        })
        view.addView(rv, at, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height()))
        // HeliBoard's pager keeps its adapter and its place; it is only not shown. Its thin line that tells
        // which page of a category is in front has nothing to tell in one list, and the list takes its height.
        pager.visibility = View.GONE
        indicator.visibility = View.GONE
        list = rv
    }

    /** The height HeliBoard gives its pager plus that of the line under it, so the page is as tall as it was. */
    private fun height(): Int {
        val h = (pager.layoutParams?.height ?: 0) + (indicator.layoutParams?.height ?: 0).coerceAtLeast(0)
        check(h > 0) { "HeliBoard's pager has no height" }
        return h
    }

    private fun size(rv: RecyclerView) {
        val lp = rv.layoutParams
        val h = height()
        if (lp.height != h) {
            lp.height = h
            rv.layoutParams = lp
        }
        // the sides HeliBoard has just given its pager (the side padding setting)
        rv.setPadding(pager.paddingLeft, rv.paddingTop, pager.paddingRight, rv.paddingBottom)
    }

    private fun hasRecents() = categories.getKeyboard(Category.RECENTS, 0).sortedKeys.isNotEmpty()

    private fun order() = EuEmoji.order(categories.shownCategories.map { it.category }, Category.RECENTS, !hasRecents())

    /** Fills the list with what is seen first and what is already known, and goes to the top. */
    private fun start(rv: RecyclerView) {
        fill(emptySet())
        rv.adapter?.notifyDataSetChanged()
        held = false
        (rv.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(0, 0)
        sections.categoryAt(0)?.let { mark(it) }
        later(rv)
    }

    /**
     * Lays the sections again in order: the recent ones (their size is always known), then every category
     * that is known or was in the list, and at least the first, stopping at the first that would have to be
     * read (the list only ever grows at its end).
     */
    private fun fill(inList: Set<Category>) {
        sections.clear()
        var real = 0
        for (category in order()) {
            if (category != Category.RECENTS) {
                if (real > 0 && category !in known && category !in inList) break
                real++
                known.add(category)
            }
            sections.add(category, categories.getCategoryPageCount(category))
        }
        more = order().any { it !in sections }
    }

    /** The recent emoji appeared or were all removed: the same list with or without them, kept where it was. */
    private fun restructure(rv: RecyclerView) {
        val lm = rv.layoutManager as LinearLayoutManager
        val first = lm.findFirstVisibleItemPosition()
        val offset = (lm.findViewByPosition(first)?.top ?: 0) - rv.paddingTop
        val category = sections.categoryAt(first)
        val page = sections.pageAt(first)
        fill(sections.categories().toSet())
        rv.adapter?.notifyDataSetChanged()
        val row = if (category == null) -1 else sections.rowOf(category, page)
        if (row >= 0) lm.scrollToPositionWithOffset(row, offset) else lm.scrollToPositionWithOffset(0, 0)
    }

    /** Adds the next category that is not in the list yet. Answers false when there is none left. */
    private fun loadNext(rv: RecyclerView): Boolean {
        val rest = order().filter { it !in sections }
        val next = rest.firstOrNull() ?: run { more = false; return false }
        more = rest.size > 1
        val pages = categories.getCategoryPageCount(next)
        known.add(next)
        val at = sections.add(next, pages)
        rv.adapter?.notifyItemRangeInserted(at, 1 + pages.coerceAtLeast(0))
        return true
    }

    /** The other categories, one at a time, while the page is in front and nothing is being scrolled. */
    private fun later(rv: RecyclerView) {
        val mine = ++generation
        rv.postDelayed(object : Runnable {
            override fun run() {
                if (mine != generation || list !== rv) return
                try {
                    if (!view.isShown) return // closed: the next opening goes on from here
                    if (rv.scrollState != RecyclerView.SCROLL_STATE_IDLE || rv.isComputingLayout) {
                        rv.postDelayed(this, GAP)
                    } else if (loadNext(rv)) {
                        rv.postDelayed(this, GAP)
                    }
                } catch (t: Throwable) {
                    fail(t)
                }
            }
        }, FIRST_GAP)
    }

    /** The marked icon follows what is at the top; near the end of what is in the list, the next category is fetched. */
    private fun follow(rv: RecyclerView) {
        val lm = rv.layoutManager as LinearLayoutManager
        val first = lm.findFirstVisibleItemPosition()
        if (first == RecyclerView.NO_POSITION) return
        if (!held) {
            val atEnd = !more && !rv.canScrollVertically(1) && rv.canScrollVertically(-1)
            sections.marked(first, atEnd)?.let { mark(it) }
        }
        if (more && !wanting && lm.findLastVisibleItemPosition() >= sections.count - 2) {
            wanting = true
            val mine = generation
            // not here: a list may not be changed while it is telling that it scrolled
            rv.post {
                wanting = false
                try {
                    if (mine == generation && list === rv) loadNext(rv)
                } catch (t: Throwable) {
                    fail(t)
                }
            }
        }
    }

    private fun mark(category: Category) {
        if (category == categories.currentCategory) return
        following = true
        try {
            view.euMark(category)
        } finally {
            following = false
        }
    }

    /** Something of ours failed: HeliBoard's page as it was, on the category that is marked. */
    private fun fail(t: Throwable) {
        Log.w(TAG, "the one list failed; HeliBoard's pages are shown", t)
        generation++
        val rv = list
        list = null
        try {
            if (rv != null) view.removeView(rv)
        } catch (_: Throwable) {
        }
        try {
            pager.visibility = View.VISIBLE
            indicator.visibility = View.VISIBLE
            pager.setCurrentItem(categories.getTabIdFromCategoryId(categories.currentCategory), false)
        } catch (_: Throwable) {
        }
    }

    private inner class Rows : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = sections.count

        override fun getItemViewType(position: Int) = if (sections.isHeading(position)) HEADING else PAGE

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val context = parent.context
            if (viewType == HEADING) {
                val density = context.resources.displayMetrics.density
                val heading = TextView(context).apply {
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.END
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(Settings.getValues().mColors.get(ColorType.KEY_TEXT))
                    alpha = 0.7f
                    setPadding((12 * density).toInt(), (8 * density).toInt(), (12 * density).toInt(), (2 * density).toInt())
                    layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                }
                return object : RecyclerView.ViewHolder(heading) {}
            }
            // exactly what HeliBoard's own EmojiPalettesAdapter makes
            val page = LayoutInflater.from(context).inflate(R.layout.emoji_keyboard_page, parent, false) as EmojiPageKeyboardView
            page.setEmojiViewCallback(view)
            return object : RecyclerView.ViewHolder(page) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            try {
                val category = sections.categoryAt(position) ?: return
                val row = holder.itemView
                if (row is EmojiPageKeyboardView) {
                    row.setKeyboard(categories.getKeyboardFromAdapterPosition(category, sections.pageAt(position)))
                    row.requestLayout() // the recent ones grow and shrink by rows
                } else if (row is TextView) {
                    // HeliBoard's own name of the category, in every language it has
                    row.text = categories.getAccessibilityDescription(category)
                }
            } catch (t: Throwable) {
                // not fail(): a list may not be taken apart while it lays its rows out
                Log.w(TAG, "a row of the one list could not be filled", t)
            }
        }

        override fun onViewDetachedFromWindow(holder: RecyclerView.ViewHolder) {
            (holder.itemView as? EmojiPageKeyboardView)?.let {
                it.releaseCurrentKey(false)
                it.deallocateMemory()
            }
        }
    }

    companion object {
        private const val TAG = "EuEmojiPage"
        private const val HEADING = 0
        private const val PAGE = 1
        /** After the page opened, before the first of the other categories is read: the opening comes first. */
        private const val FIRST_GAP = 250L
        private const val GAP = 60L

        /**
         * Called once by [EmojiPalettesView.initialize], after HeliBoard has made its own page. Answers null
         * when nothing of ours could be added: HeliBoard's page is then exactly as it was.
         */
        @JvmStatic
        fun attach(view: EmojiPalettesView, pager: ViewPager2, categories: EmojiCategory, indicator: View, tabs: LinearLayout?): EuEmojiPage? =
            try {
                val page = EuEmojiPage(view, pager, categories, indicator, tabs)
                try {
                    page.addSearch()
                } catch (t: Throwable) {
                    Log.w(TAG, "no search field beside the categories", t)
                }
                if (view.context.prefs().getBoolean(EuEmoji.PREF_ONE_LIST, EuEmoji.DEFAULT_ONE_LIST)) {
                    try {
                        page.makeList()
                    } catch (t: Throwable) {
                        page.fail(t)
                    }
                }
                page
            } catch (t: Throwable) {
                Log.w(TAG, "nothing of ours on the emoji page", t)
                null
            }
    }
}
