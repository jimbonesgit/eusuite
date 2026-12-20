package com.eumeter.eutube.phone.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Arrangement
import com.eumeter.eutube.phone.core.Place
import com.eumeter.eutube.phone.core.Shape
import com.eumeter.eutube.phone.core.Source
import com.eumeter.eutube.phone.core.TileDrag
import com.eumeter.eutube.phone.core.TileSize
import com.eumeter.eutube.phone.core.TileGrid
import com.eumeter.eutube.phone.ui.Look.show
import kotlin.math.abs

/**
 * Home being arranged, on home itself (docs/GRID_PRINCIPLE.md): every place of home is a tile.
 * A tile held is picked up and dragged to its place, the others stepping aside; near the top or
 * the bottom the board scrolls. On each tile: put first, hide or show, and how it is drawn. Above:
 * Done, the way back to the suggested arrangement, and its undo. The same things by buttons alone
 * are the list ([PhoneArrangeActivity]), one tap away, for a keyboard, a switch or a screen reader.
 *
 * Where tiles sit, which place a finger is over, how the others step aside and how fast the edge
 * scrolls are core/Tiles.kt; this lays views where it says.
 */
@SuppressLint("ViewConstructor")
class ArrangeBoard(context: Context, private val arrangement: Arrangement, private val sources: () -> List<Source>, private val nameOf: (Place) -> String, private val onDone: () -> Unit) : LinearLayout(context) {
    private val field = FrameLayout(context)
    private val scroll = ScrollView(context)
    private val reset: TextView
    private val undo: TextView
    private var before: String? = null
    private var grid = TileGrid(1, 1, 1, 0)
    private val tiles = LinkedHashMap<String, View>()
    private val main = Handler(Looper.getMainLooper())

    // The tile in the hand.
    private var drag: TileDrag? = null
    private var held: View? = null
    private var grabX = 0f; private var grabY = 0f      // where in the tile the finger took it
    private var fingerY = 0f                            // in the scroll's window
    private var fingerFieldX = 0f; private var fingerFieldY = 0f

    private fun dp(value: Int) = Look.dp(context, value)

    init {
        orientation = VERTICAL
        fitsSystemWindows = true
        isClickable = true                                    // nothing under the board is touched through it
        setBackgroundColor(Look.color(context, R.color.eutubephone_ground))
        val top = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), 0, dp(12), 0) }
        top.addView(Look.text(context, 20f).apply { setText(R.string.eutubephone_arrange_title); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(Look.button(context, context.getString(R.string.eutubephone_done)) { onDone() })
        addView(top, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        val tools = LinearLayout(context).apply { orientation = HORIZONTAL; setPadding(dp(16), 0, dp(16), 0) }
        fun beside() = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
        reset = Look.button(context, context.getString(R.string.eutubephone_arrange_reset)) { before = arrangement.reset(); fill() }
        undo = Look.button(context, context.getString(R.string.eutubephone_undo)) { before?.let { arrangement.restore(it) }; before = null; fill() }
        tools.addView(reset, beside()); tools.addView(undo, beside())
        tools.addView(Look.button(context, context.getString(R.string.eutubephone_arrange_as_list)) { context.startActivity(Intent(context, PhoneArrangeActivity::class.java)) }, beside())
        addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(tools) })
        addView(Look.text(context, 14f, R.color.eutubephone_text_muted).apply { setText(R.string.eutubephone_arrange_how); setPadding(dp(16), dp(10), dp(16), dp(6)) })
        scroll.addView(field)
        scroll.setPadding(dp(16), dp(6), dp(16), dp(24)); scroll.clipToPadding = false
        addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) post { fill() } }
    }

    /** Called when the list screen or anything else may have changed the arrangement. */
    fun fill() {
        endDrag(keep = false)
        val room = scroll.width - scroll.paddingLeft - scroll.paddingRight
        if (room <= 0) return
        grid = TileGrid.fit(room, dp(150), dp(132), dp(10))
        val places = arrangement.places(sources())
        reset.show(!arrangement.suggested)
        undo.show(before != null)
        field.removeAllViews(); tiles.clear()
        field.layoutParams = FrameLayout.LayoutParams(grid.width, grid.height(places.size))
        places.forEachIndexed { at, place ->
            val tile = tile(place, at)
            tiles[place.key] = tile
            field.addView(tile, FrameLayout.LayoutParams(grid.tileWidth, grid.tileHeight))
            tile.translationX = grid.x(at).toFloat(); tile.translationY = grid.y(at).toFloat()
        }
    }

    private fun act(change: () -> Unit) { before = null; change(); fill() }

    @SuppressLint("ClickableViewAccessibility")
    private fun tile(place: Place, at: Int): View {
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            background = Look.rounded(Look.color(context, R.color.eutubephone_raised), dp(14).toFloat(), dp(1), Look.color(context, R.color.eutubephone_outline))
            setPadding(dp(12), dp(10), dp(8), dp(8))
            alpha = if (place.hidden) 0.55f else 1f
            contentDescription = nameOf(place)
        }
        box.addView(Look.text(context, 16f, if (place.hidden) R.color.eutubephone_text_muted else R.color.eutubephone_text, lines = 2).apply {
            text = if (place.hidden) context.getString(R.string.eutubephone_hidden_name, nameOf(place)) else nameOf(place)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        fun small(label: CharSequence, on: Boolean = false, onClick: () -> Unit) = Look.chip(context, label, on, onClick).apply { minHeight = dp(32); setPadding(dp(10), 0, dp(10), 0); textSize = 13f }
        fun beside() = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
        val src = sources()
        val acts = LinearLayout(context).apply { orientation = HORIZONTAL }
        if (at > 0) acts.addView(small(context.getString(R.string.eutubephone_put_first)) { act { arrangement.first(src, place.key) } }, beside())
        acts.addView(small(context.getString(if (place.hidden) R.string.eutubephone_show else R.string.eutubephone_hide)) { act { arrangement.hide(src, place.key, !place.hidden) } }, beside())
        box.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(acts) })
        if (place.together) return held(box, place)
        val how = LinearLayout(context).apply { orientation = HORIZONTAL }
        // Its size on home, then how it is drawn when opened: each a chip that says it and goes to the next when tapped.
        val (sized, larger) = when (place.size) {
            TileSize.SMALL -> R.string.eutubephone_size_small to TileSize.WIDE
            TileSize.WIDE -> R.string.eutubephone_size_wide to TileSize.LARGE
            TileSize.LARGE -> R.string.eutubephone_size_large to TileSize.SMALL
        }
        how.addView(small(context.getString(sized)) { act { arrangement.size(src, place.key, larger) } }, beside())
        val (label, next) = when (place.shape) {
            Shape.AUTO -> R.string.eutubephone_shape_auto to Shape.ROWS
            Shape.ROWS -> R.string.eutubephone_shape_rows to Shape.GRID
            Shape.GRID -> R.string.eutubephone_shape_grid to Shape.AUTO
        }
        how.addView(small(context.getString(label), place.shape != Shape.AUTO) { act { arrangement.shape(src, place.key, next) } }, beside())
        box.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(how) }, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        return held(box, place)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun held(box: LinearLayout, place: Place): View {
        // Held, the tile is picked up; moved first, the board scrolls as any list does.
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f; var downY = 0f
        val pick = Runnable { pickUp(box, place.key, downX, downY) }
        box.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; track(view, event); main.postDelayed(pick, ViewConfiguration.getLongPressTimeout().toLong()) }
                MotionEvent.ACTION_MOVE -> {
                    if (held === view) { track(view, event); follow() }
                    else if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) main.removeCallbacks(pick)
                }
                MotionEvent.ACTION_UP -> { main.removeCallbacks(pick); if (held === view) endDrag(keep = true) }
                MotionEvent.ACTION_CANCEL -> { main.removeCallbacks(pick); if (held === view) endDrag(keep = false) }
            }
            true
        }
        return box
    }

    /** Where the finger is, in the field's own coordinates and in the scroll's window. */
    private fun track(view: View, event: MotionEvent) {
        fingerFieldX = view.translationX + event.x
        fingerFieldY = view.translationY + event.y
        fingerY = fingerFieldY - scroll.scrollY + scroll.paddingTop
    }

    private fun pickUp(view: View, key: String, x: Float, y: Float) {
        if (drag != null) return
        drag = TileDrag(tiles.keys.toList(), key)
        held = view
        grabX = x; grabY = y
        view.parent?.requestDisallowInterceptTouchEvent(true)
        view.bringToFront()
        view.animate().scaleX(1.05f).scaleY(1.05f).alpha(0.9f).setDuration(120).start()
        if (android.os.Build.VERSION.SDK_INT >= 21) view.translationZ = dp(8).toFloat()
        view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        main.post(edge)
    }

    /** The held tile goes with the finger; the others go where the order now puts them. */
    private fun follow() {
        val view = held ?: return
        val now = drag ?: return
        view.translationX = (fingerFieldX - grabX).coerceIn(-grid.tileWidth / 2f, grid.width - grid.tileWidth / 2f)
        view.translationY = (fingerFieldY - grabY).coerceIn(-grid.tileHeight / 2f, grid.height(tiles.size) - grid.tileHeight / 2f)
        val over = grid.placeAt((view.translationX + grid.tileWidth / 2f).toInt(), (view.translationY + grid.tileHeight / 2f).toInt(), tiles.size)
        if (now.over(over)) settle(except = view)
    }

    private fun settle(except: View?) {
        val order = drag?.order ?: tiles.keys.toList()
        order.forEachIndexed { at, key ->
            val tile = tiles[key] ?: return@forEachIndexed
            if (tile !== except) tile.animate().translationX(grid.x(at).toFloat()).translationY(grid.y(at).toFloat()).setDuration(140).start()
        }
    }

    /** While a tile is held near the top or the bottom, the board scrolls under it. */
    private val edge = object : Runnable {
        override fun run() {
            if (held == null) return
            val by = TileGrid.edgeScroll(fingerY.toInt(), 0, scroll.height, dp(72), dp(14))
            if (by != 0) {
                val was = scroll.scrollY
                scroll.scrollBy(0, by)
                val moved = scroll.scrollY - was
                if (moved != 0) { fingerFieldY += moved; follow() }
            }
            main.postDelayed(this, 16)
        }
    }

    /** Let go ([keep]) or called off: kept in the arrangement, or everything back where it was. */
    private fun endDrag(keep: Boolean) {
        val now = drag ?: return
        val view = held
        drag = null; held = null
        main.removeCallbacks(edge)
        view?.parent?.requestDisallowInterceptTouchEvent(false)
        val to = if (keep) now.drop() else null
        if (to != null) { before = null; arrangement.moveTo(sources(), now.key, to) } else now.cancel()
        fill()
    }

    /** Back while a tile is held calls the drag off; otherwise it is Done. */
    fun back() { if (drag != null) endDrag(keep = false) else onDone() }

    override fun onDetachedFromWindow() { main.removeCallbacksAndMessages(null); super.onDetachedFromWindow() }
}
