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
/** [steady]: every card takes the same height whatever its words, for tiles that turn through them. */
internal class CardView(context: Context, private val wide: Boolean, private val steady: Boolean = false) : LinearLayout(context) {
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
    /** The card's menu, on its face (holding the card opens the same). */
    private val more = Look.icon(context, R.drawable.eutubephone_more, R.string.eutubephone_more, R.color.eutubephone_text_muted) { }
    private val subtitle = Look.text(context, 13f, R.color.eutubephone_text_muted, lines = if (wide) 2 else 1)

    init {
        orientation = VERTICAL
        if (steady) title.setLines(2)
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
        val head = LinearLayout(context).apply { orientation = HORIZONTAL }
        head.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { topMargin = Look.dp(context, 8) })
        head.addView(more, LayoutParams(Look.dp(context, 40), Look.dp(context, 40)).apply { marginEnd = -Look.dp(context, 8) })
        addView(head, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(subtitle, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(context, 2) })
    }

    fun bind(card: Card, onOpen: (Card) -> Unit, list: CardAdapter? = null) {
        title.text = card.title
        subtitle.text = card.subtitle
        subtitle.visibility = if (card.subtitle.isNotBlank()) View.VISIBLE else if (steady) View.INVISIBLE else View.GONE
        badge.text = card.badge
        badge.show(!card.badge.isNullOrBlank())
        watched.show(card.watchedPercent > 0)
        frame.post { (watched.layoutParams as FrameLayout.LayoutParams).let { it.width = frame.width * card.watchedPercent / 100; watched.layoutParams = it } }
        contentDescription = card.title
        setOnClickListener { onOpen(card) }
        setOnLongClickListener { CardMenu.show(this, card, list) }
        more.setOnClickListener { CardMenu.show(more, card, list) }
        if (card.thumbnail.isNullOrBlank()) { Glide.with(picture).clear(picture); picture.setImageDrawable(null) }
        else Glide.with(picture).load(card.thumbnail).into(picture)
    }
}

/** A card: a video, or a channel the person follows ([FaceView]). */
internal class CardHolder(view: View) : RecyclerView.ViewHolder(view)

/** A run of cards: sideways inside a shelf, or the cells of the grid. */
internal class CardAdapter(private val wide: Boolean, private val cardWidth: Int, private val steady: Boolean = false, private val onOpen: (Card) -> Unit) : RecyclerView.Adapter<CardHolder>() {
    /** No more than this many are shown (a large tile holds four). */
    var most = Int.MAX_VALUE
    private var cards: List<Card> = emptyList()
    private var all: List<Card> = emptyList()
    /** What stands over the cards and scrolls with them, the whole width (search's films); null for nothing. */
    var head: View? = null
        set(value) {
            val old = field
            if (old === value) return
            field = value
            if (old == null) notifyItemInserted(0) else if (value == null) notifyItemRemoved(0) else notifyItemChanged(0)
        }
    private val over get() = if (head == null) 0 else 1
    /** Videos taken out of "watched" from this list: their bar goes without the list being fetched again. */
    private val unwatched = HashSet<String>()

    /** What the person hid on this phone is left out of every list (core/Hidden). */
    fun show(given: List<Card>) {
        all = given
        val old = cards
        cards = (com.eumeter.eutube.phone.data.PhoneHub.hiddenOrNull()?.visible(given) ?: given).let { shown -> if (unwatched.isEmpty()) shown else shown.map { if (it.videoId in unwatched) it.copy(watchedPercent = 0) else it } }.take(most)
        val next = cards
        // Shelves only grow at the end while they are on screen: say so, and the row keeps its place.
        if (next.size >= old.size && next.subList(0, old.size) == old) notifyItemRangeInserted(over + old.size, next.size - old.size)
        else notifyDataSetChanged()
    }

    /** A card was hidden, or taken out of watched, from its menu. */
    fun changed(unwatchedId: String? = null) { if (unwatchedId != null) unwatched += unwatchedId; show(all) }

    override fun getItemCount() = over + cards.size
    fun isHead(position: Int) = head != null && position == 0
    override fun getItemViewType(position: Int) = if (isHead(position)) 2 else if (cards[position - over].isChannel) 1 else 0
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        if (viewType == 2) CardHolder(FrameLayout(parent.context).apply { layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) })
        else CardHolder((if (viewType == 1) FaceView(parent.context) else CardView(parent.context, wide, steady)).apply { layoutParams = RecyclerView.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT) })
    override fun onBindViewHolder(holder: CardHolder, position: Int): Unit = when (val view = holder.itemView) {
        is FaceView -> view.bind(cards[position - over], onOpen, this)
        is CardView -> view.bind(cards[position - over], onOpen, this)
        is FrameLayout -> head?.let { head -> if (head.parent !== view) { (head.parent as? ViewGroup)?.removeView(head); view.removeAllViews(); view.addView(head) } } ?: Unit
        else -> Unit
    }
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
        // A shelf whose every card the person hid takes no room.
        val any = cards.itemCount > 0
        title.show(any && !shelf.title.isNullOrBlank()); row.show(any)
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
 * What a card offers beyond playing here, from the dots on its face or by holding it: the queue
 * when there is one, a TV, sharing and copying its link (the system's chooser; no app named), its
 * channel, its page in the person's browser, hiding it, forgetting that it was watched. Which of
 * these, and in what order, is core/CardActions.
 */
internal object CardMenu {
    fun show(anchor: View, card: Card, list: CardAdapter? = null): Boolean {
        val context = anchor.context
        val remote = com.eumeter.eutube.phone.data.RemoteHub.model(context)
        val watched = com.eumeter.eutube.phone.data.Watched(context)
        val trail = com.eumeter.eutube.phone.data.Watched.trail
        val around = com.eumeter.eutube.phone.core.CardActions.Around(
            queueExists = trail.current != null, playingId = trail.current?.videoId,
            tvOffers = remote.offers(card), tvPlaying = remote.ui.connected && remote.ui.videoId != null,
            watched = card.watchedPercent > 0 || (!card.fromSource && watched.place(card.videoId) != null))
        val acts = com.eumeter.eutube.phone.core.CardActions.of(card, around)
        if (acts.isEmpty()) return false
        val menu = android.widget.PopupMenu(context, anchor)
        fun say(text: Int) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()
        for (act in acts) {
            val entry: Pair<Int, () -> Unit> = when (act) {
                com.eumeter.eutube.phone.core.CardAction.PLAY_NEXT -> R.string.eutubephone_play_next to { trail.playNext(card); PhonePlayerActivity.showing?.queueChanged(); say(R.string.eutubephone_plays_next) }
                com.eumeter.eutube.phone.core.CardAction.ADD_TO_QUEUE -> R.string.eutubephone_add_to_queue to { trail.addToQueue(card); PhonePlayerActivity.showing?.queueChanged(); say(R.string.eutubephone_queued) }
                com.eumeter.eutube.phone.core.CardAction.PLAY_ON_TV -> R.string.eutubephone_play_on_tv to { PhoneRemoteActivity.playOn(context, card, queue = false) }
                com.eumeter.eutube.phone.core.CardAction.QUEUE_ON_TV -> R.string.eutubephone_queue_on_tv to { PhoneRemoteActivity.playOn(context, card, queue = true) }
                com.eumeter.eutube.phone.core.CardAction.SHARE -> R.string.eutubephone_share to { com.eumeter.eutube.phone.core.Links.of(card)?.let { Look.share(context, it, card.title) }; Unit }
                com.eumeter.eutube.phone.core.CardAction.COPY_LINK -> R.string.eutubephone_copy_link to { com.eumeter.eutube.phone.core.Links.of(card)?.let { Look.copy(context, it) }; Unit }
                com.eumeter.eutube.phone.core.CardAction.OPEN_CHANNEL -> R.string.eutubephone_open_channel to { PhoneChannelActivity.open(context, card.channelId!!, card.author) }
                com.eumeter.eutube.phone.core.CardAction.OPEN_IN_BROWSER -> R.string.eutubephone_open_in_browser to { Look.openOutside(context, card.link!!) }
                com.eumeter.eutube.phone.core.CardAction.HIDE -> R.string.eutubephone_hide_video to {
                    com.eumeter.eutube.phone.data.PhoneHub.hidden(context).hide(card); list?.changed()
                    android.widget.Toast.makeText(context, R.string.eutubephone_hidden_said, android.widget.Toast.LENGTH_LONG).show()
                }
                com.eumeter.eutube.phone.core.CardAction.REMOVE_FROM_WATCHED -> R.string.eutubephone_remove_watched to { watched.forget(card.videoId); list?.changed(unwatchedId = card.videoId); say(R.string.eutubephone_removed_watched) }
            }
            menu.menu.add(entry.first).setOnMenuItemClickListener { entry.second(); true }
        }
        menu.show()
        return true
    }
}
