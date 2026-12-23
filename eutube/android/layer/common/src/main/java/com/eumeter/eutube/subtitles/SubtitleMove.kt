package com.eumeter.eutube.subtitles

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.exoplayer2.text.Cue
import com.google.android.exoplayer2.ui.SubtitleView
import com.liskovsoft.sharedutils.helpers.MessageHelpers
import com.liskovsoft.smartyoutubetv2.common.R
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData
import java.lang.ref.WeakReference

/**
 * What [SubtitlePlace.Kept] is kept in: a small preference file of our own, the same for the TV's buttons and the
 * phone's sheet, so the place a person set is theirs on both faces.
 */
class SubtitleKept(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("eutube_subtitle_place", Context.MODE_PRIVATE)

    fun read(): SubtitlePlace.Kept = SubtitlePlace.Kept.of { key -> try { prefs.getString(key, null) } catch (e: ClassCastException) { null } }

    fun write(kept: SubtitlePlace.Kept) {
        val edit = prefs.edit()
        for ((key, word) in kept.words()) if (word == null) edit.remove(key) else edit.putString(key, word)
        edit.remove("yours")        // the first build's memory of "where they were": not a place the person set
        edit.apply()
    }
}

/**
 * A LINE TO SEE WHILE THE SUBTITLES ARE MOVED AND NONE IS ON SCREEN. Every list of cues on its way to the view
 * passes [or], which lets it through as it is, but puts the sample in the place of an empty one while a move is
 * on. So the sample is drawn by the player's own view, in the person's own style and size, at the very place the
 * subtitles will stand, and a real line takes its place the moment one comes.
 */
object SubtitleSample {
    private var view = WeakReference<SubtitleView>(null)
    private var last: List<Cue> = emptyList()
    private var sample: List<Cue>? = null

    /** The cues to draw on [on] for the cues that came. */
    @JvmStatic
    @Synchronized
    fun or(on: SubtitleView?, cues: List<Cue>?): List<Cue> {
        val real = cues ?: emptyList()
        if (on != null) { view = WeakReference(on); last = real }
        val shown = sample
        return if (shown != null && real.isEmpty()) shown else real
    }

    @Synchronized
    internal fun begin(on: SubtitleView, words: String) {
        if (view.get() !== on) { view = WeakReference(on); last = emptyList() }     // nothing is known of this view: nothing is on it
        val shown = listOf(Cue(words))
        sample = shown
        if (last.isEmpty()) on.setCues(shown)
    }

    @Synchronized
    internal fun end(on: SubtitleView) {
        val had = sample != null
        sample = null
        if (had && last.isEmpty()) on.setCues(emptyList())
    }
}

/**
 * MOVE SUBTITLE POSITION (Jim, 2026-12-23): the second button. While it is up the subtitles are moved and seen
 * moving: Up and Down on a remote or a keyboard, a finger dragged anywhere on the picture. OK (or Keep) keeps
 * them there, and that is "Where you set them" from then on; Back (or Leave as it was) puts them back.
 *
 * One window for both faces: the TV player's button ([onTv]) and the phone player's sheet ([show]). It draws
 * nothing of the subtitles itself: the player's own view does, at each place tried.
 */
object SubtitleMove {
    /** The player's own subtitles view, wherever SmartTube put it in this window. */
    private fun find(view: View?): SubtitleView? {
        if (view is SubtitleView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun activity(context: Context?): Activity? {
        var at = context
        while (at is ContextWrapper) { if (at is Activity) return at; at = at.baseContext }
        return null
    }

    private fun said(stop: SubtitlePlace.Stop, yours: Float): Int = when (stop) {
        SubtitlePlace.Stop.TOP -> R.string.eutube_subtitle_place_top
        SubtitlePlace.Stop.BOTTOM -> R.string.eutube_subtitle_place_bottom
        SubtitlePlace.Stop.YOURS -> if (SubtitlePlace.isSet(yours)) R.string.eutube_subtitle_place_yours else R.string.eutube_subtitle_place_yours_unset
    }

    /** The TV's first button: on to the next of Top, Bottom, Where you set them, through SmartTube's own setting. */
    @JvmStatic
    fun turnOnTv(context: Context) {
        val data = PlayerData.instance(context)
        val store = SubtitleKept(context)
        val kept = store.read()
        val turn = SubtitlePlace.turn(data.subtitlePosition, kept.yours, kept.tv)
        store.write(kept.copy(yours = turn.yours, tv = turn.stop))
        // SmartTube's own setter, as its list calls it: saved, and its SubtitleManager lays the subtitles out again
        data.subtitlePosition = turn.place
        MessageHelpers.showMessage(context, context.getString(said(turn.stop, turn.yours)))
    }

    /** The TV's second button. False when this is no player with subtitles to move. */
    @JvmStatic
    fun onTv(context: Context): Boolean {
        val activity = activity(context) ?: return false
        val view = find(activity.window?.decorView) ?: return false
        val data = PlayerData.instance(context)
        val store = SubtitleKept(context)
        show(activity, view, data.subtitlePosition, context.getString(R.string.eutube_subtitle_move), context.getString(R.string.eutube_subtitle_move_sample), { data.subtitlePosition = it }) { place ->
            val set = SubtitlePlace.snap(place)
            if (data.subtitlePosition != set) data.subtitlePosition = set
            store.write(store.read().moved(set, onPhone = false))
            MessageHelpers.showMessage(context, context.getString(R.string.eutube_subtitle_place_yours))
        }
        return true
    }

    /**
     * The window. [from] is where the subtitles stand; [title] is what the button was called and [sample] the line
     * shown while none is on screen; [place] puts them somewhere (at once, as they are moved, and back to [from]
     * when the person leaves); [kept] is told where they were kept.
     */
    fun show(activity: Activity, view: SubtitleView, from: Float, title: CharSequence, sample: String, place: (Float) -> Unit, kept: (Float) -> Unit): Dialog {
        val dialog = Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar)
        var now = from
        var keep = false
        val wasShown = view.visibility
        fun dp(value: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, activity.resources.displayMetrics)
        fun color(id: Int) = activity.resources.getColor(id)
        var settle: () -> Unit = {}
        fun go(to: Float) { if (to != now) { now = to; place(to); settle() } }
        fun done(keeping: Boolean) { keep = keeping; dialog.dismiss() }

        // ── the card: what this is, how to move, and the two ways out for a finger ──
        fun words(id: Int, sp: Float, tone: Int) = TextView(activity).apply {
            setText(id); setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(color(tone)); gravity = Gravity.CENTER
        }
        fun button(id: Int, press: () -> Unit) = words(id, 15f, R.color.eutube_tone_text).apply {
            minHeight = dp(48f).toInt()
            setPadding(dp(20f).toInt(), 0, dp(20f).toInt(), 0)
            background = RippleDrawable(ColorStateList.valueOf(color(R.color.eutube_tone_amber_dim)),
                GradientDrawable().apply { setColor(color(R.color.eutube_tone_overlay)); cornerRadius = dp(24f) }, null)
            setOnClickListener { press() }
            isFocusable = false         // the arrows move the subtitles; they never walk between these
        }
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20f).toInt(), dp(14f).toInt(), dp(20f).toInt(), dp(14f).toInt())
            background = GradientDrawable().apply { setColor(color(R.color.eutube_tone_surface)); cornerRadius = dp(20f); setStroke(dp(1f).toInt(), color(R.color.eutube_tone_outline)) }
            isClickable = true          // a press on the card is not a drag of the subtitles
            isFocusable = false
        }
        card.addView(words(R.string.eutube_subtitle_move, 17f, R.color.eutube_tone_text).apply { text = title })
        card.addView(words(R.string.eutube_subtitle_move_how, 14f, R.color.eutube_tone_text_muted).apply { setPadding(0, dp(4f).toInt(), 0, dp(10f).toInt()) })
        val ways = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        ways.addView(button(R.string.eutube_subtitle_move_keep) { done(true) })
        ways.addView(button(R.string.eutube_subtitle_move_leave) { done(false) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(12f).toInt() })
        card.addView(ways)

        // ── the picture under it: a finger dragged anywhere moves the subtitles by as much ──
        val root = object : FrameLayout(activity) {
            private var downY = 0f
            private var downAt = 0f
            override fun onTouchEvent(event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { downY = event.y; downAt = now }
                    // by as much of the PICTURE as the finger went, so the line stays under it
                    MotionEvent.ACTION_MOVE -> if (view.height > 0) go(SubtitlePlace.dragged(downAt, (downY - event.y) / view.height))
                }
                return true
            }
        }
        val where = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        where.leftMargin = dp(24f).toInt(); where.rightMargin = dp(24f).toInt()
        root.addView(card, where)
        // The card keeps out of the subtitles' way: under the picture where the screen has room there (a phone held
        // upright), else in the half of the picture the subtitles are not in.
        settle = {
            val gap = dp(16f).toInt()
            // On the screen, since the picture and this card are in two windows; and never past this window's own
            // edge (the system's bars may be taken off it), nor by the card's height once it has been squeezed.
            val at = IntArray(2).also { view.getLocationOnScreen(it) }
            val own = IntArray(2).also { root.getLocationOnScreen(it) }
            val top = (at[1] - own[1]).coerceAtLeast(0)
            val bottom = (at[1] - own[1] + view.height).coerceAtMost(root.height)
            card.measure(View.MeasureSpec.makeMeasureSpec((root.width - where.leftMargin - where.rightMargin).coerceAtLeast(0), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            val tall = card.measuredHeight
            val y = when {
                root.height == 0 || view.height == 0 || tall == 0 -> where.topMargin
                root.height - bottom >= tall + 2 * gap -> bottom + gap
                now < SubtitlePlace.CARD_ABOVE -> top + gap
                else -> (bottom - tall - gap).coerceAtLeast(top)
            }
            if (y != where.topMargin) { where.topMargin = y; card.layoutParams = where }
        }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> root.post { settle() } }
        dialog.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // ── a remote or a keyboard ──
        var pressed = 0     // a key let go here counts only when it went down here: the OK that opened this is not "keep"
        dialog.setOnKeyListener { _, code, event ->
            val down = event.action == KeyEvent.ACTION_DOWN
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> { if (down) go(SubtitlePlace.nudge(now, 1)); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) go(SubtitlePlace.nudge(now, -1)); true }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A,
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B -> {
                    if (down) pressed = code
                    else if (pressed == code) done(code != KeyEvent.KEYCODE_BACK && code != KeyEvent.KEYCODE_ESCAPE && code != KeyEvent.KEYCODE_BUTTON_B)
                    true
                }
                else -> false
            }
        }

        dialog.setOnDismissListener {
            SubtitleSample.end(view)
            view.visibility = wasShown
            if (keep) kept(now) else if (now != from) place(from)
        }
        // The player gone from under it (the video ended, the app was left): this goes with it, nothing kept.
        val gone = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { v.removeOnAttachStateChangeListener(this); if (dialog.isShowing) dialog.dismiss() }
        }
        view.addOnAttachStateChangeListener(gone)

        dialog.window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            // The player's window as it is (its bars hidden or not): this one changes nothing about it.
            activity.window?.decorView?.let { window.decorView.systemUiVisibility = it.systemUiVisibility }
            activity.window?.attributes?.let { if (it.flags and WindowManager.LayoutParams.FLAG_FULLSCREEN != 0) window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN) }
        }
        view.visibility = View.VISIBLE                       // subtitles switched off are still to be seen where they would stand
        SubtitleSample.begin(view, sample)
        dialog.show()
        return dialog
    }
}
