package com.eumeter.eutube.phone.ui

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Arrangement
import com.eumeter.eutube.phone.core.Place
import com.eumeter.eutube.phone.core.Shape
import com.eumeter.eutube.phone.core.Sources
import com.eumeter.eutube.phone.core.TileSize
import com.eumeter.eutube.phone.data.PhoneStore
import com.eumeter.eutube.phone.ui.Look.show

/**
 * Arranging home (docs/GRID_PRINCIPLE.md): every place of home, YouTube's sections and the
 * person's sources alike, in the person's order; each can be moved, put first, hidden, shown
 * again, and drawn as rows or a grid; and one button goes back to the suggested arrangement, with
 * an undo. The rules are core/Arrangement. Stage 1 of arranging is this list; dragging tiles on
 * home itself is the home grid still to come (eutube/docs/home-grid.md).
 */
class PhoneArrangeActivity : Activity() {
    private lateinit var store: PhoneStore
    private lateinit var arrangement: Arrangement
    private lateinit var rows: LinearLayout
    private lateinit var reset: TextView
    private lateinit var undo: TextView
    private var before: String? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        store = PhoneStore(this)
        arrangement = Arrangement(store)
        setContentView(build())
        draw()
    }

    private fun dp(value: Int) = Look.dp(this, value)
    private fun below(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }
    private fun beside() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
    private fun sources() = Sources(store).list

    private fun build(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), 0, dp(16), 0) }
        top.addView(Look.icon(this, R.drawable.eutubephone_back, R.string.eutubephone_back) { finish() })
        top.addView(Look.text(this, 20f).apply { setText(R.string.eutubephone_arrange_title); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(32)) }
        val ends = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        reset = Look.button(this, getString(R.string.eutubephone_arrange_reset)) { before = arrangement.reset(); draw() }
        undo = Look.button(this, getString(R.string.eutubephone_undo)) { before?.let { arrangement.restore(it) }; before = null; draw() }
        ends.addView(reset, beside()); ends.addView(undo, beside())
        page.addView(ends, below(0))
        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(rows, below(4))
        root.addView(ScrollView(this).apply { addView(page) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun act(change: () -> Unit) { before = null; change(); draw() }

    private fun draw() {
        val sources = sources()
        val places = arrangement.places(sources)
        reset.show(!arrangement.suggested)
        undo.show(before != null)
        rows.removeAllViews()
        places.forEachIndexed { at, place -> rows.addView(row(place, at, places.lastIndex), below(12)) }
    }

    private fun row(place: Place, at: Int, last: Int): View {
        val sources = sources()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Look.rounded(Look.color(context, R.color.eutubephone_raised), dp(12).toFloat())
            setPadding(dp(14), dp(10), dp(14), dp(8))
        }
        val name = place.source?.name ?: getString(if (place.together) R.string.eutubephone_together else PhoneHomeActivity.sectionName(place.section!!))
        box.addView(Look.text(this, 16f, if (place.hidden) R.color.eutubephone_text_muted else R.color.eutubephone_text).apply { text = if (place.hidden) getString(R.string.eutubephone_hidden_name, name) else name })
        val acts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (at > 0) {
            acts.addView(Look.button(this, "↑") { act { arrangement.move(sources, place.key, -1) } }.apply { contentDescription = getString(R.string.eutubephone_move_earlier) }, beside())
            acts.addView(Look.button(this, getString(R.string.eutubephone_put_first)) { act { arrangement.first(sources, place.key) } }, beside())
        }
        if (at < last) acts.addView(Look.button(this, "↓") { act { arrangement.move(sources, place.key, 1) } }.apply { contentDescription = getString(R.string.eutubephone_move_later) }, beside())
        acts.addView(Look.button(this, getString(if (place.hidden) R.string.eutubephone_show else R.string.eutubephone_hide)) { act { arrangement.hide(sources, place.key, !place.hidden) } }, beside())
        box.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(acts) }, below(6))
        if (place.together) return box
        val sizes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((size, label) in listOf(TileSize.SMALL to R.string.eutubephone_size_small, TileSize.WIDE to R.string.eutubephone_size_wide, TileSize.LARGE to R.string.eutubephone_size_large))
            sizes.addView(Look.chip(this, getString(label), place.size == size) { act { arrangement.size(sources, place.key, size) } }, beside())
        box.addView(Look.text(this, 13f, R.color.eutubephone_text_muted).apply { setText(R.string.eutubephone_on_home) }, below(8))
        box.addView(sizes, below(4))
        box.addView(Look.text(this, 13f, R.color.eutubephone_text_muted).apply { setText(R.string.eutubephone_when_opened) }, below(8))
        val shapes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((shape, label) in listOf(Shape.AUTO to R.string.eutubephone_shape_auto, Shape.ROWS to R.string.eutubephone_shape_rows, Shape.GRID to R.string.eutubephone_shape_grid))
            shapes.addView(Look.chip(this, getString(label), place.shape == shape) { act { arrangement.shape(sources, place.key, shape) } }, beside())
        box.addView(shapes, below(4))
        return box
    }
}
