package com.eumeter.eutube.phone.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Card
import com.eumeter.eutube.phone.core.Place
import com.eumeter.eutube.phone.core.TileSize
import com.eumeter.eutube.phone.core.TileState
import com.eumeter.eutube.phone.core.Together
import com.eumeter.eutube.phone.core.TogetherModel
import com.eumeter.eutube.phone.ui.Look.show

/** What a tile may ask of home. */
internal class TileActs(val open: (Place) -> Unit, val play: (Card) -> Unit, val again: (Place) -> Unit, val arrange: () -> Unit, val signIn: () -> Unit, val say: (Place, TileState) -> String, val nameOf: (Place) -> String)

/**
 * Home as one page of tiles (core/Together.kt): each place's name, which opens it whole, over the
 * first of what is in it. A small tile turns through its videos sideways, a wide one is a row, a
 * large one holds four. Holding a tile's name arranges home.
 */
internal class TogetherAdapter(private val model: TogetherModel, private val acts: TileActs) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private var tiles: List<Place> = emptyList()
    private var asks = false                          // the line that offers signing in stands above the tiles

    fun show(next: List<Place>, asksToSignIn: Boolean) { tiles = next; asks = asksToSignIn; notifyDataSetChanged() }

    /** A tile's contents came. */
    fun changed(key: String) { val at = tiles.indexOfFirst { it.key == key }; if (at >= 0) notifyItemChanged(at + first, Unit) }

    private val first get() = if (asks) 1 else 0

    /** How many of the grid's columns the item at [position] takes. */
    fun span(position: Int, columns: Int): Int = tiles.getOrNull(position - first)?.let { Together.span(it.size, columns) } ?: columns

    override fun getItemCount() = tiles.size + first
    override fun getItemViewType(position: Int): Int = tiles.getOrNull(position - first)?.let { it.size.ordinal } ?: SIGN_IN

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        if (viewType == SIGN_IN) object : RecyclerView.ViewHolder(signInLine(parent.context)) {} else TileHolder(TileView(parent.context, TileSize.values()[viewType], acts))

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val place = tiles.getOrNull(position - first) ?: return
        model.seen(place)                              // asked for now that it is on screen, and only now
        (holder as? TileHolder)?.tile?.bind(place, model.state(place.key))
    }

    private fun signInLine(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = tileParams(context)
        setPadding(Look.dp(context, 8), Look.dp(context, 4), Look.dp(context, 8), Look.dp(context, 8))
        addView(Look.text(context, 15f, R.color.eutubephone_text_muted).apply { setText(R.string.eutubephone_together_sign_in); setLineSpacing(0f, 1.15f) })
        addView(Look.button(context, context.getString(R.string.eutubephone_sign_in)) { acts.signIn() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(context, 10) })
    }

    private companion object { const val SIGN_IN = -1 }
}

private fun tileParams(context: Context) = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { Look.dp(context, 5).let { setMargins(it, it, it, it) } }

internal class TileHolder(val tile: TileView) : RecyclerView.ViewHolder(tile)

@SuppressLint("ViewConstructor")
internal class TileView(context: Context, private val size: TileSize, private val acts: TileActs) : LinearLayout(context) {
    private fun dp(value: Int) = Look.dp(context, value)
    private val name = Look.text(context, 16f, lines = 1).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); gravity = Gravity.CENTER_VERTICAL; minHeight = dp(44); setPadding(dp(12), 0, dp(12), 0) }
    private val row = RecyclerView(context)
    private val wait = ProgressBar(context)
    private val said = Look.text(context, 13f, R.color.eutubephone_text_muted).apply { setTextIsSelectable(true); setLineSpacing(0f, 1.1f) }
    private val act = Look.chip(context, "", false) { }
    private val other = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(12), 0, dp(12), dp(12)) }
    private val videos = CardAdapter(wide = false, cardWidth = if (size == TileSize.WIDE) dp(208) else ViewGroup.LayoutParams.MATCH_PARENT, steady = true, onOpen = { acts.play(it) })
    private val faces = CardAdapter(wide = false, cardWidth = if (size == TileSize.LARGE) ViewGroup.LayoutParams.MATCH_PARENT else dp(92), onOpen = { acts.play(it) })
    private var key: String? = null

    init {
        orientation = VERTICAL
        layoutParams = tileParams(context)
        background = Look.rounded(Look.color(context, R.color.eutubephone_raised), dp(14).toFloat())
        clipToOutline = true
        val open = context.resources.getDrawable(R.drawable.eutubephone_open, context.theme).mutate().apply { setTint(Look.color(context, R.color.eutubephone_text_muted)) }
        name.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, open, null)
        name.background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Look.color(context, R.color.eutubephone_overlay)), null, android.graphics.drawable.ColorDrawable(-1))
        addView(name, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val body = FrameLayout(context)
        row.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        row.itemAnimator = null
        row.clipToPadding = false
        row.setPadding(if (size == TileSize.SMALL) 0 else dp(4), 0, if (size == TileSize.SMALL) 0 else dp(4), dp(4))
        if (size == TileSize.SMALL) PagerSnapHelper().attachToRecyclerView(row)
        if (size == TileSize.LARGE) row.isNestedScrollingEnabled = false
        body.addView(row, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        other.addView(said)
        other.addView(act, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        body.addView(other, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        body.addView(wait, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun bind(place: Place, state: TileState) {
        val another = key != place.key
        key = place.key
        name.text = acts.nameOf(place)
        name.contentDescription = context.getString(R.string.eutubephone_open_place, acts.nameOf(place))
        name.setOnClickListener { acts.open(place) }
        name.setOnLongClickListener { acts.arrange(); true }
        setOnLongClickListener { acts.arrange(); true }
        wait.show(state is TileState.Loading)
        row.show(state is TileState.Shown)
        other.show(state !is TileState.Loading && state !is TileState.Shown)
        // Room is kept while a tile waits, so what is below it is not asked for before it is scrolled to.
        minimumHeight = if (state is TileState.Loading) dp(if (size == TileSize.LARGE) 420 else 210) else 0
        when (state) {
            is TileState.Shown -> {
                val people = state.cards.firstOrNull()?.isChannel == true
                val cards = if (people) faces else videos
                if (row.adapter !== cards) row.adapter = cards
                if (size == TileSize.LARGE) (row.layoutManager as? GridLayoutManager)?.let { it.spanCount = if (people) 3 else 2 } ?: run { row.layoutManager = GridLayoutManager(context, if (people) 3 else 2) }
                cards.most = if (size != TileSize.LARGE) Int.MAX_VALUE else if (people) 9 else 4
                cards.show(state.cards)
                if (another) row.scrollToPosition(0)
            }
            TileState.Loading -> Unit
            else -> {
                said.text = acts.say(place, state)
                val page = state is TileState.Page
                act.setText(if (page) R.string.eutubephone_open_page else R.string.eutubephone_try_again)
                act.setOnClickListener { if (page) acts.open(place) else acts.again(place) }
            }
        }
    }
}

/** A channel the person follows: its face, its name, and a dot when it has something new. */
internal class FaceView(context: Context) : LinearLayout(context) {
    private val face = android.widget.ImageView(context).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP }
    private val letter = Look.text(context, 24f).apply { gravity = Gravity.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private val dot = android.view.View(context).apply { background = Look.rounded(Look.color(context, R.color.eutubephone_amber), Look.dp(context, 6).toFloat(), Look.dp(context, 2), Look.color(context, R.color.eutubephone_raised)) }
    private val name = Look.text(context, 13f, lines = 2).apply { gravity = Gravity.CENTER_HORIZONTAL; setLines(2) }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val pad = Look.dp(context, 8)
        setPadding(Look.dp(context, 4), pad, Look.dp(context, 4), pad)
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Look.color(context, R.color.eutubephone_overlay)), null, android.graphics.drawable.ColorDrawable(-1))
        val size = Look.dp(context, 64)
        val round = FrameLayout(context)
        val inner = FrameLayout(context).apply { background = Look.rounded(Look.color(context, R.color.eutubephone_overlay), size / 2f); clipToOutline = true }
        inner.addView(letter, FrameLayout.LayoutParams(size, size)); inner.addView(face, FrameLayout.LayoutParams(size, size))
        round.addView(inner, FrameLayout.LayoutParams(size, size))
        round.addView(dot, FrameLayout.LayoutParams(Look.dp(context, 14), Look.dp(context, 14), Gravity.TOP or Gravity.END))
        addView(round, LayoutParams(size, size))
        addView(name, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(context, 6) })
    }

    fun bind(card: Card, onOpen: (Card) -> Unit, list: CardAdapter?) {
        name.text = card.title
        letter.text = card.title.trim().take(1).uppercase()
        dot.show(card.hasNew)
        contentDescription = if (card.hasNew) context.getString(R.string.eutubephone_has_new, card.title) else card.title
        setOnClickListener { onOpen(card) }
        setOnLongClickListener { CardMenu.show(this, card, list) }
        if (card.thumbnail.isNullOrBlank()) { com.bumptech.glide.Glide.with(face).clear(face); face.setImageDrawable(null) } else com.bumptech.glide.Glide.with(face).load(card.thumbnail).into(face)
    }
}
