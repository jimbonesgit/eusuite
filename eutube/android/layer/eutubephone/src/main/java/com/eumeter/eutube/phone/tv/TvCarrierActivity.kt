package com.eumeter.eutube.phone.tv

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.data.CarrierLog
import com.eumeter.eutube.phone.ui.Look
import com.eumeter.eutube.phone.ui.Look.show

/**
 * "Remote control from eutube", on the TV: the switch (off until the person turns it on; off,
 * nothing listens), where the TV is on the network, pairing a phone (the code to compare, Allow
 * or Refuse), the phones paired and "Turn away" for each, "Away from this network" (a second
 * switch, off until turned on: what it opens, what the person must have, what eutube does not
 * do, remote.md §27), and the debug log's switch. Every button
 * takes the remote's focus; the family's dark tones, as the phone's screens.
 *
 * A phone never seen before is answered only while THIS screen is open with the switch on.
 */
class TvCarrierActivity : Activity() {
    private lateinit var page: LinearLayout
    private val clock = Handler(Looper.getMainLooper())
    private val again = Runnable { draw() }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        TvCarrier.init(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true; setBackgroundColor(Look.color(context, R.color.eutubephone_ground)) }
        page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(48), dp(27), dp(48), dp(27)) }
        root.addView(ScrollView(this).apply { addView(page) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
    }

    override fun onStart() { super.onStart(); TvCarrier.onChange = { draw() }; TvCarrier.pairing = TvCarrier.isOn(); draw() }

    override fun onStop() {
        TvCarrier.pairing = false
        TvCarrier.onChange = null
        TvCarrier.asking?.decide?.invoke(false)        // leaving the screen with a code on show is a no
        clock.removeCallbacks(again)
        super.onStop()
    }

    private fun dp(value: Int) = Look.dp(this, value)
    private fun below(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }
    private fun words(text: CharSequence, sp: Float = 16f, muted: Boolean = false) = Look.text(this, sp, if (muted) R.color.eutubephone_text_muted else R.color.eutubephone_text).apply { this.text = text; setLineSpacing(0f, 1.15f) }
    private fun heading(text: Int) = words(getString(text), 20f).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }

    /** A button the TV's remote can reach: it takes focus, and shows it. */
    private fun key(label: CharSequence, onClick: () -> Unit): TextView = Look.button(this, label, onClick).apply {
        isFocusable = true; isFocusableInTouchMode = false
        val rest = background
        val lit = Look.rounded(Look.color(context, R.color.eutubephone_raised), dp(20).toFloat(), dp(2), Look.color(context, R.color.eutubephone_text))
        setOnFocusChangeListener { v, has -> v.background = if (has) lit else rest }
    }

    private fun draw() {
        clock.removeCallbacks(again)
        val focused = (currentFocus?.tag as? String)
        page.removeAllViews()
        val on = TvCarrier.isOn()
        TvCarrier.pairing = on
        page.addView(heading(R.string.eutubephone_tv_title))
        page.addView(words(getString(R.string.eutubephone_tv_what), 15f, true), below(8))
        page.addView(key(getString(if (on) R.string.eutubephone_tv_turn_off else R.string.eutubephone_tv_turn_on)) { TvCarrier.set(!on) }.apply { tag = "switch" }, below(16))

        if (on) {
            val address = TvCarrier.address
            page.addView(words(if (address != null) getString(R.string.eutubephone_tv_listening, TvCarrier.name(), address) else getString(R.string.eutubephone_tv_no_network)), below(16))

            page.addView(heading(R.string.eutubephone_tv_pair), below(28))
            val asking = TvCarrier.asking
            val wait = TvCarrier.waitMs()
            when {
                asking != null -> {
                    page.addView(words(getString(R.string.eutubephone_tv_pair_asks, asking.name)), below(8))
                    page.addView(words(asking.code, 44f).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }, below(8))
                    page.addView(words(getString(R.string.eutubephone_tv_pair_compare), 15f, true), below(8))
                    val answers = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    answers.addView(key(getString(R.string.eutubephone_tv_refuse)) { asking.decide(false) }.apply { tag = "refuse" }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(12) })
                    answers.addView(key(getString(R.string.eutubephone_tv_allow)) { asking.decide(true) }.apply { tag = "allow" })
                    page.addView(answers, below(12))
                }
                wait > 0 -> {
                    page.addView(words(getString(R.string.eutubephone_tv_pair_wait, (wait + 59_999) / 60_000)), below(8))
                    clock.postDelayed(again, 15_000)
                }
                else -> page.addView(words(getString(R.string.eutubephone_tv_pair_how), 15f, true), below(8))
            }

            page.addView(heading(R.string.eutubephone_tv_remotes), below(28))
            val remotes = TvCarrier.remotes()
            if (remotes.isEmpty()) page.addView(words(getString(R.string.eutubephone_tv_no_remotes), 15f, true), below(8))
            for (remote in remotes) {
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
                row.addView(words(getString(R.string.eutubephone_tv_remote_row, remote.name, remote.id.take(8))), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(16) })
                row.addView(key(getString(R.string.eutubephone_tv_turn_away)) {
                    // A remote going is asked first: it can only come back by pairing again.
                    AlertDialog.Builder(this).setMessage(getString(R.string.eutubephone_tv_turn_away_ask, remote.name))
                        .setPositiveButton(R.string.eutubephone_tv_turn_away) { _, _ -> TvCarrier.turnAway(remote.id) }
                        .setNegativeButton(R.string.eutubephone_cancel, null).show()
                }.apply { tag = "away:" + remote.id })
                page.addView(row, below(8))
            }

            // Reaching this TV from outside its network: off until turned on, and said in full before it is.
            val away = TvCarrier.isAway()
            page.addView(heading(R.string.eutubephone_tv_away), below(28))
            page.addView(words(getString(if (away) R.string.eutubephone_tv_away_on else R.string.eutubephone_tv_away_off), 16f), below(8))
            page.addView(words(getString(R.string.eutubephone_tv_away_what), 15f, true), below(8))
            page.addView(words(getString(R.string.eutubephone_tv_away_need, TvCarrier.port()), 15f, true), below(8))
            page.addView(words(getString(R.string.eutubephone_tv_away_not), 15f, true), below(8))
            page.addView(key(getString(if (away) R.string.eutubephone_tv_away_turn_off else R.string.eutubephone_tv_away_turn_on)) { TvCarrier.setAway(!away) }.apply { tag = "away" }, below(12))
            if (away) {
                val others = TvCarrier.reach()
                page.addView(words(if (others.isEmpty()) getString(R.string.eutubephone_tv_away_none, TvCarrier.port()) else getString(R.string.eutubephone_tv_away_addresses, others.joinToString("\n")), 15f), below(12))
            }
        }

        val logging = CarrierLog.isOn(this)
        page.addView(key(getString(if (logging) R.string.eutubephone_log_off else R.string.eutubephone_log_on)) { CarrierLog.set(this, !logging); draw() }.apply { tag = "log" }, below(28))
        if (logging) page.addView(words(CarrierLog.text().ifEmpty { getString(R.string.eutubephone_log_empty) }, 12f, true).apply { typeface = Typeface.MONOSPACE }, below(8))

        // The focus stays on the button it was on (or the one that took its place), else on the first.
        val want = if (focused == "switch" || focused == null) "switch" else focused
        (page.findViewWithTag<View>(want) ?: page.findViewWithTag<View>(if (TvCarrier.asking != null) "allow" else "switch"))?.requestFocus()
    }
}
