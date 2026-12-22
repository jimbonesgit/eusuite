package com.eumeter.eutube.phone.ui

import android.content.Context
import android.content.res.ColorStateList
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.ui.Look.show

/**
 * THE FAMILY'S SEARCH FIELD, IN PLAIN VIEWS (Jim, 2026-12-22: "one shared search field"; docs/FAMILY_UI.md §21).
 *
 * The rest of the family takes eu-look's `EuSearchField`. This layer cannot compile eu-look, so the same field is
 * drawn here by hand, once, and every search of the phone's screens is this one: a pill on one line, 56 dp tall,
 * the search glyph before the words, what is looked for as a quiet placeholder, and a × that empties it once
 * something is typed. Its line is the family's outline, 1 dp, and the accent, 2 dp, while the words have the
 * focus, a finger's or a remote's alike. Tones from eu-look, filled by apply.py.
 *
 * A screen says what is looked for ([hint]) and takes [input] for the words; it never gives the field a shape, a
 * line or an icon of its own. A field that is not a search (a name, a code, an address) is [Look.field].
 */
internal class SearchField(context: Context, hint: CharSequence, inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) : LinearLayout(context) {
    /** The words. The screen listens to this as to any field. */
    val input: EditText = EditText(context).apply {
        this.hint = hint
        setSingleLine()
        this.inputType = inputType
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        background = null
        setPadding(0, 0, 0, 0)
        setTextColor(Look.color(context, R.color.eutubephone_text))
        setHintTextColor(Look.color(context, R.color.eutubephone_text_muted))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
    }
    private val clear: ImageButton = Look.icon(context, R.drawable.eutubephone_clear, R.string.eutubephone_clear_search, R.color.eutubephone_text_muted) { empty() }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = Look.dp(context, HEIGHT)
        addView(ImageView(context).apply {
            setImageResource(R.drawable.eutubephone_search)
            imageTintList = ColorStateList.valueOf(Look.color(context, R.color.eutubephone_text_muted))
            scaleType = ImageView.ScaleType.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams(Look.dp(context, 48), Look.dp(context, 48)))
        addView(input, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(clear, LayoutParams(Look.dp(context, 48), Look.dp(context, 48)).apply { marginEnd = Look.dp(context, 4) })

        // A press anywhere on the pill is a press on the words. The pill itself is not a stop for a remote.
        setOnClickListener { keyboard() }
        isFocusable = false

        input.setOnFocusChangeListener { _, _ -> line() }
        // The × under a remote's focus says so in the accent: the ripple alone is too faint across a room.
        clear.setOnFocusChangeListener { _, has -> clear.imageTintList = ColorStateList.valueOf(Look.color(context, if (has) R.color.eutubephone_amber else R.color.eutubephone_text_muted)) }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = ends()
        })
        line(); ends()
    }

    /**
     * A remote coming to the field from elsewhere lands on the words, never on the × (which is nearer to a row
     * below it); from the words the × is one step on.
     */
    override fun addFocusables(views: ArrayList<View>, direction: Int, focusableMode: Int) {
        if (focusedChild == null) input.addFocusables(views, direction, focusableMode) else super.addFocusables(views, direction, focusableMode)
    }

    /** The outline at rest, the accent and a heavier line while the words have the focus. */
    private fun line() {
        val has = input.hasFocus()
        background = Look.rounded(0, PILL, Look.dp(context, if (has) 2 else 1), Look.color(context, if (has) R.color.eutubephone_amber else R.color.eutubephone_outline))
    }

    /** The × stands there only while there is something to empty; without it the words keep 16 dp from the end. */
    private fun ends() {
        val some = input.text.isNotEmpty()
        clear.show(some)
        input.setPaddingRelative(0, 0, if (some) 0 else Look.dp(context, 16), 0)
    }

    /** What the × does: the field is emptied and stays ready for the next words. */
    private fun empty() { input.setText(""); keyboard() }

    private fun keyboard() {
        input.requestFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(input, 0)
    }

    /** The row the field stands in, with whatever stands beside it (Back); the field itself where it stands alone. */
    internal fun row(page: View): View = (parent as? View)?.takeIf { it !== page } ?: this

    private companion object {
        /** Material's own height for a field on a phone, which is what `EuSearchField` has there. */
        const val HEIGHT = 56
        /** A pill: Android cuts a corner larger than half the height down to half the height. */
        const val PILL = 10000f
    }
}

/**
 * A page with a [SearchField] at its head, for arrow keys (a remote, a keyboard): **up from what is below the
 * field reaches the words.** Android goes by what is nearest, and from a card at the left that is Back, from a row
 * at the right the ×. Back stays one step left of the words (or up, where it stands above them), the × one step
 * right; nothing else changes, and a finger never sees this.
 */
internal class SearchPage(context: Context) : LinearLayout(context) {
    /** The page's field, said once it is built. */
    var field: SearchField? = null

    init { orientation = VERTICAL; fitsSystemWindows = true }

    override fun focusSearch(focused: View?, direction: Int): View? {
        val next = super.focusSearch(focused, direction)
        val field = field ?: return next
        if (direction != View.FOCUS_UP || focused == null || next == null || next === field.input || !field.input.isShown) return next
        val row = field.row(this)
        return if (!within(focused, row) && within(next, row)) field.input else next
    }

    private fun within(view: View, group: View): Boolean {
        var at: Any? = view
        while (at is View) { if (at === group) return true; at = at.parent }
        return false
    }
}
