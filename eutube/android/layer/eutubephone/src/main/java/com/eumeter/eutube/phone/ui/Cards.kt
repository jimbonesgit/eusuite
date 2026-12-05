package com.eumeter.eutube.phone.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Card
import com.eumeter.eutube.phone.core.Shelf
import com.eumeter.eutube.phone.ui.Look.show

/** One video as a card: its picture at 16:9 with SmartTube's badge and the watched bar, its title, its line of detail. */
internal class CardView(context: Context, private val wide: Boolean) : LinearLayout(context) {
    private val picture = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(Look.color(context, R.color.eutubephone_raised)) }
    private val badge = Look.text(context, 12f).apply {
        setPadding(Look.dp(context, 4), Look.dp(context, 1), Look.dp(context, 4), Look.dp(context, 1))
        background = Look.rounded(0xCC000000.toInt(), Look.dp(context, 4).toFloat())
        setTextColor(Color.WHITE)
    }
    private val watched = View(context).apply { setBackgroundColor(Look.color(context, R.color.eutubephone_amber)) }
    private val frame = object : FrameLayout(context) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {   // 16:9 whatever the width
            val width = MeasureSpec.getSize(widthSpec)
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(width * 9 / 16, MeasureSpec.EXACTLY))
        }
    }
    private val title = Look.text(context, 15f, lines = 2)
    private val subtitle = Look.text(context, 13f, R.color.eutubephone_text_muted, lines = if (wide) 2 else 1)

    init {
        orientation = VERTICAL
        val pad = Look.dp(context, 8)
        setPadding(pad, pad, pad, pad)
        background = RippleDrawable(ColorStateList.valueOf(Look.color(context, R.color.eutubephone_overlay)), null, ColorDrawable(Color.WHITE))
        frame.clipToOutline = true
        frame.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setRoundRect(0, 0, view.width, view.height, Look.dp(context, 10).toFloat())
        }
        frame.addView(picture, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(badge, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, Look.dp(context, 6), Look.dp(context, 8)) })
        frame.addView(watched, FrameLayout.LayoutParams(0, Look.dp(context, 3), Gravity.BOTTOM or Gravity.START))
        addView(frame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(title, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(context, 8) })
        addView(subtitle, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(context, 2) })
    }

    fun bind(card: Card, onOpen: (Card) -> Unit) {
        title.text = card.title
        subtitle.text = card.subtitle
        subtitle.show(card.subtitle.isNotBlank())
        badge.text = card.badge
        badge.show(!card.badge.isNullOrBlank())
        watched.show(card.watchedPercent > 0)
        frame.post { (watched.layoutParams as FrameLayout.LayoutParams).let { it.width = frame.width * card.watchedPercent / 100; watched.layoutParams = it } }
        contentDescription = card.title
        setOnClickListener { onOpen(card) }
        setOnLongClickListener { CardMenu.show(this, card) }
        if (card.thumbnail.isNullOrBlank()) { Glide.with(picture).clear(picture); picture.setImageDrawable(null) }
        else Glide.with(picture).load(card.thumbnail).into(picture)
    }
}

internal class CardHolder(val card: CardView) : RecyclerView.ViewHolder(card)

/** A run of cards: sideways inside a shelf, or the cells of the grid. */
internal class CardAdapter(private val wide: Boolean, private val cardWidth: Int, private val onOpen: (Card) -> Unit) : RecyclerView.Adapter<CardHolder>() {
    private var cards: List<Card> = emptyList()

    fun show(next: List<Card>) {
        val old = cards
        cards = next
        // Shelves only grow at the end while they are on screen: say so, and the row keeps its place.
        if (next.size >= old.size && next.subList(0, old.size) == old) notifyItemRangeInserted(old.size, next.size - old.size)
        else notifyDataSetChanged()
    }

    override fun getItemCount() = cards.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        CardHolder(CardView(parent.context, wide).apply { layoutParams = RecyclerView.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT) })
    override fun onBindViewHolder(holder: CardHolder, position: Int) = holder.card.bind(cards[position], onOpen)
}

/** A shelf of home: its title over a row of cards that scrolls sideways. */
internal class ShelfView(context: Context, onOpen: (Card) -> Unit, private val onEnd: (Int) -> Unit) : LinearLayout(context) {
    private val title = Look.text(context, 17f).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); setPadding(Look.dp(context, 16), Look.dp(context, 12), Look.dp(context, 16), 0) }
    private val cards = CardAdapter(wide = false, cardWidth = Look.dp(context, 232), onOpen = onOpen)
    private val row = RecyclerView(context)
    private var place = -1

    init {
        orientation = VERTICAL
        layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        row.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        row.adapter = cards
        row.clipToPadding = false
        row.setPadding(Look.dp(context, 8), 0, Look.dp(context, 8), 0)
        row.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
                val last = (view.layoutManager as LinearLayoutManager).findLastVisibleItemPosition()
                if (place >= 0 && last >= cards.itemCount - 3) onEnd(place)
            }
        })
        addView(title, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun bind(shelf: Shelf, place: Int) {
        val moved = this.place != place
        this.place = place
        title.text = shelf.title
        title.show(!shelf.title.isNullOrBlank())
        cards.show(shelf.cards)
        if (moved) row.scrollToPosition(0)   // a recycled row starts at its own beginning
    }
}

internal class ShelfHolder(val shelf: ShelfView) : RecyclerView.ViewHolder(shelf)

internal class ShelfAdapter(private val onOpen: (Card) -> Unit, private val onEnd: (Int) -> Unit) : RecyclerView.Adapter<ShelfHolder>() {
    private var shelves: List<Shelf> = emptyList()

    fun show(next: List<Shelf>) {
        val old = shelves
        shelves = next
        when {
            next.size >= old.size && old.indices.all { old[it].title == next[it].title } -> {
                for (i in old.indices) if (old[i] != next[i]) notifyItemChanged(i, Unit)
                if (next.size > old.size) notifyItemRangeInserted(old.size, next.size - old.size)
            }
            else -> notifyDataSetChanged()
        }
    }

    override fun getItemCount() = shelves.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = ShelfHolder(ShelfView(parent.context, onOpen, onEnd))
    override fun onBindViewHolder(holder: ShelfHolder, position: Int) = holder.shelf.bind(shelves[position], position)
}

/** A line of text that can be tapped (a search suggestion). */
internal class LineHolder(val line: TextView) : RecyclerView.ViewHolder(line)

internal class LineAdapter(private val onPick: (String) -> Unit) : RecyclerView.Adapter<LineHolder>() {
    private var lines: List<String> = emptyList()
    fun show(next: List<String>) { lines = next; notifyDataSetChanged() }
    override fun getItemCount() = lines.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LineHolder {
        val context = parent.context
        return LineHolder(Look.text(context, 16f, lines = 1).apply {
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(context, 48))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Look.dp(context, 20), 0, Look.dp(context, 20), 0)
            background = RippleDrawable(ColorStateList.valueOf(Look.color(context, R.color.eutubephone_overlay)), null, ColorDrawable(Color.WHITE))
        })
    }
    override fun onBindViewHolder(holder: LineHolder, position: Int) {
        holder.line.text = lines[position]
        holder.line.setOnClickListener { onPick(lines[holder.adapterPosition.takeIf { it >= 0 } ?: return@setOnClickListener]) }
    }
}

/**
 * What a held card offers beyond playing here: on a TV (YouTube's videos, core/Remote.kt), and
 * its page in the person's browser when it has one. Nothing to offer, no menu.
 */
internal object CardMenu {
    fun show(anchor: View, card: Card): Boolean {
        val context = anchor.context
        val remote = com.eumeter.eutube.phone.data.RemoteHub.model(context)
        val sendable = remote.offers(card)
        if (!sendable && card.link == null) return false
        val menu = android.widget.PopupMenu(context, anchor)
        if (sendable) {
            menu.menu.add(R.string.eutubephone_play_on_tv).setOnMenuItemClickListener { PhoneRemoteActivity.playOn(context, card, queue = false); true }
            if (remote.ui.connected && remote.ui.videoId != null) menu.menu.add(R.string.eutubephone_queue_on_tv).setOnMenuItemClickListener { PhoneRemoteActivity.playOn(context, card, queue = true); true }
        }
        card.link?.let { link -> menu.menu.add(R.string.eutubephone_open_in_browser).setOnMenuItemClickListener { Look.openOutside(context, link); true } }
        menu.show()
        return true
    }
}
