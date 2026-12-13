package com.eumeter.eutube.phone.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Card
import com.eumeter.eutube.phone.core.Follow
import com.eumeter.eutube.phone.core.HomeModel
import com.eumeter.eutube.phone.core.HomeState
import com.eumeter.eutube.phone.core.Links
import com.eumeter.eutube.phone.core.Sources
import com.eumeter.eutube.phone.core.newCards
import com.eumeter.eutube.phone.data.PhoneHub
import com.eumeter.eutube.phone.data.PhoneStore
import com.eumeter.eutube.phone.ui.Look.show

/**
 * One channel: its name, "Follow", and its shelves from SmartTube's data layer, by the rules of a
 * section of home (core/HomeModel.openChannel). Reached from a card's menu and from the player.
 *
 * "Follow" needs no account: it keeps the channel's public feed as one of the person's own
 * sources (core/Follow, eutube/docs/sources.md), where it shows on home beside the rest and is
 * fetched only when opened, as every source is. Following asks nothing of the network.
 */
class PhoneChannelActivity : Activity() {
    private lateinit var model: HomeModel
    private lateinit var channelId: String
    private var name: String? = null
    private lateinit var list: RecyclerView
    private lateinit var spinner: ProgressBar
    private lateinit var message: TextView
    private lateinit var again: TextView
    private lateinit var follow: TextView
    private lateinit var followNote: TextView
    private val shelves = ShelfAdapter(::play) { model.reachedEnd(it) }
    private val grid = CardAdapter(wide = true, cardWidth = ViewGroup.LayoutParams.MATCH_PARENT, onOpen = ::play)
    private var showingGrid = false

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        val id = intent.getStringExtra(EXTRA_ID)
        if (id == null || !Links.isChannel(id)) { finish(); return }
        channelId = id
        name = intent.getStringExtra(EXTRA_NAME)?.takeIf { it.isNotBlank() }
        PhoneHub.hidden(this)
        setContentView(build())
        model = HomeModel(PhoneHomeActivity.dataFor(this), ::draw)
        model.openChannel(channelId)
    }

    private fun dp(value: Int) = Look.dp(this, value)

    private fun build(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), 0, dp(4), 0) }
        top.addView(Look.icon(this, R.drawable.eutubephone_back, R.string.eutubephone_back) { finish() })
        top.addView(Look.text(this, 20f, lines = 1).apply { text = name ?: getString(R.string.eutubephone_channel); typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); setTextIsSelectable(true) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(Look.icon(this, R.drawable.eutubephone_refresh, R.string.eutubephone_refresh) { model.refresh() })
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))

        val acts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(16), 0, dp(16), 0) }
        val beside = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) } }
        follow = Look.button(this, "") { follow(this, channelId, name) { drawFollow() } }
        acts.addView(follow, beside())
        acts.addView(Look.button(this, getString(R.string.eutubephone_share)) { Look.share(this, Links.channel(channelId), name) }, beside())
        acts.addView(Look.button(this, getString(R.string.eutubephone_copy_link)) { Look.copy(this, Links.channel(channelId)) }, beside())
        acts.addView(Look.button(this, getString(R.string.eutubephone_open_in_browser)) { Look.openOutside(this, Links.channel(channelId)) }, beside())
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(acts) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        followNote = Look.text(this, 13f, R.color.eutubephone_text_muted).apply { setTextIsSelectable(true); setLineSpacing(0f, 1.15f); setPadding(dp(16), dp(8), dp(16), dp(8)) }
        root.addView(followNote, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val body = FrameLayout(this)
        list = RecyclerView(this).apply { clipToPadding = false; setPadding(0, 0, 0, dp(24)) }
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
                val manager = view.layoutManager as? GridLayoutManager ?: return
                if (showingGrid && (model.state as? HomeState.Shown)?.shelves?.size == 1 && manager.findLastVisibleItemPosition() >= grid.itemCount - 4) model.reachedEnd(0)
            }
        })
        body.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        spinner = ProgressBar(this)
        body.addView(spinner, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))
        val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(32), 0, dp(32), 0) }
        message = Look.text(this, 16f, R.color.eutubephone_text_muted).apply { gravity = Gravity.CENTER; setTextIsSelectable(true) }
        again = Look.button(this, getString(R.string.eutubephone_try_again)) { model.refresh() }
        stack.addView(message)
        stack.addView(again, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        body.addView(stack, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    override fun onResume() {
        super.onResume()
        if (::follow.isInitialized) drawFollow()
    }

    private fun drawFollow() {
        val followed = Follow.find(Sources(PhoneStore(this)).list, channelId)
        follow.setText(if (followed != null) R.string.eutubephone_following else R.string.eutubephone_follow)
        followNote.text = if (followed != null) getString(R.string.eutubephone_following_note, followed.name) else getString(R.string.eutubephone_follow_note)
    }

    private fun draw(state: HomeState) {
        spinner.show(state is HomeState.Loading)
        message.show(state is HomeState.Empty || state is HomeState.Failed)
        again.show(state is HomeState.Failed || state is HomeState.Empty)
        list.show(state is HomeState.Shown)
        when (state) {
            is HomeState.Shown -> if (state.asGrid) {
                if (!showingGrid || list.adapter !== grid) { showingGrid = true; list.layoutManager = GridLayoutManager(this, columns()); list.adapter = grid }
                grid.show(newCards(emptyList(), state.shelves[0].cards))
            } else {
                if (showingGrid || list.adapter !== shelves) { showingGrid = false; list.layoutManager = LinearLayoutManager(this); list.adapter = shelves }
                shelves.show(state.shelves)
            }
            is HomeState.Empty -> message.text = PhoneSignInActivity.say(this, state.blank, name ?: getString(R.string.eutubephone_channel))
            is HomeState.Failed -> message.text = if (state.offline) getString(R.string.eutubephone_blank_offline) + "\n\n" + state.message else getString(R.string.eutubephone_failed_said, name ?: getString(R.string.eutubephone_channel), state.message)
            HomeState.Loading -> Unit
        }
    }

    private fun columns(): Int = (resources.configuration.screenWidthDp / 300).coerceAtLeast(1)

    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config)
        (list.layoutManager as? GridLayoutManager)?.spanCount = columns()
    }

    private fun play(card: Card) = PhonePlayerActivity.open(this, card)

    override fun onDestroy() {
        if (::model.isInitialized) model.close()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_ID = "eutube.channelId"
        private const val EXTRA_NAME = "eutube.channelName"

        fun open(context: Context, channelId: String, name: String?) =
            Look.go(context, Intent(context, PhoneChannelActivity::class.java).putExtra(EXTRA_ID, channelId).putExtra(EXTRA_NAME, name))

        /**
         * "Follow" pressed, here or in the player. Not followed: the channel's feed joins the
         * person's sources. Followed: leaving is a source going, so it is asked first.
         */
        fun follow(activity: Activity, channelId: String, name: String?, onChanged: () -> Unit) {
            val sources = Sources(PhoneStore(activity))
            val followed = Follow.find(sources.list, channelId)
            if (followed == null) {
                val made = Follow.add(sources, channelId, name) ?: return
                android.widget.Toast.makeText(activity, activity.getString(R.string.eutubephone_followed_said, made.name), android.widget.Toast.LENGTH_LONG).show()
                onChanged()
            } else AlertDialog.Builder(activity).setMessage(activity.getString(R.string.eutubephone_unfollow_ask, followed.name))
                .setPositiveButton(R.string.eutubephone_unfollow) { _, _ -> Sources(PhoneStore(activity)).remove(followed.id); onChanged() }
                .setNegativeButton(R.string.eutubephone_cancel, null).show()
        }
    }
}
