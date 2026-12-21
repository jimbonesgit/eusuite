package com.eumeter.eutube.phone.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Card
import com.eumeter.eutube.phone.core.Link
import com.eumeter.eutube.phone.core.PlayerModel
import com.eumeter.eutube.phone.core.RemoteDevice
import com.eumeter.eutube.phone.core.RemoteModel
import com.eumeter.eutube.phone.core.RemoteUi
import com.eumeter.eutube.phone.core.TvPhase
import com.eumeter.eutube.phone.data.RemoteHub
import com.eumeter.eutube.phone.ui.Look.show

/**
 * The phone as the TV's remote. The plain case first (Jim, 2026-12-08: "less intense info
 * overload and make it easy to set up easiest one almost auto"): the TVs, each by its name, one
 * tap to connect: the ones linked before first, then the ones that answered on this network just
 * now (core/Dial.kt, data/DialFind). While a TV is linked, what it plays and its controls.
 * Beside them, linking by a code the TV shows, open by itself when there is no TV to choose. All the
 * rest is behind one "More": eutube's own link on the local network, renaming and forgetting, what the link is and is not, the debug log.
 *
 * Every rule is core/RemoteModel (one for the app, data/RemoteHub); this only draws its state.
 * The network is looked at when the screen opens, when the person asks, and quietly for a minute while none is found.
 */
class PhoneRemoteActivity : Activity() {
    private lateinit var model: RemoteModel
    private lateinit var status: TextView
    private lateinit var again: TextView
    private lateinit var waiting: LinearLayout
    private lateinit var waitingText: TextView
    private lateinit var ownRemote: TextView
    private lateinit var playing: LinearLayout
    private lateinit var title: TextView
    private lateinit var position: TextView
    private lateinit var duration: TextView
    private lateinit var bar: SeekBar
    private lateinit var playPause: TextView
    private lateinit var volume: TextView
    private lateinit var queue: TextView
    private lateinit var devices: LinearLayout
    private lateinit var devicesTitle: TextView
    private lateinit var code: EditText
    private lateinit var codeProblem: TextView
    private var holdingBar = false
    private var forgotten: Pair<RemoteDevice, Int>? = null
    private lateinit var undo: LinearLayout
    private lateinit var undoText: TextView
    private var settingCode = false
    private lateinit var compare: LinearLayout
    private lateinit var compareCode: TextView
    private lateinit var place: EditText
    private lateinit var placeProblem: TextView
    private lateinit var foundRows: LinearLayout
    private lateinit var logSwitch: TextView
    private lateinit var logText: TextView
    private val find by lazy { com.eumeter.eutube.phone.data.CarrierFind(this, onChange = { drawFound(it) }) }
    private val dial by lazy { com.eumeter.eutube.phone.data.DialFind(this, { model.found(it) }, { onWifi, vpn -> model.looked(onWifi, vpn); lookLater() }) }
    private lateinit var tvRows: LinearLayout
    private lateinit var hint: TextView
    private lateinit var lookAgain: TextView
    private lateinit var codeSwitch: TextView
    private lateinit var codePart: LinearLayout
    /** The code part as the person left it; until they touch it, it is open when there is no TV to choose. */
    private var codeOpen: Boolean? = null
    private var quietLooks = 0
    private val quiet = Runnable { if (model.ui.found.isEmpty() && model.ui.link != Link.ON) dial.look(everyone = false) }
    private lateinit var moreSwitch: TextView
    private lateinit var more: LinearLayout
    private var moreOpen = false
    private val clock = Handler(Looper.getMainLooper())
    private val tick = object : Runnable { override fun run() { model.tick(); clock.postDelayed(this, 500) } }
    private val listener: (RemoteUi) -> Unit = { draw(it) }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        model = RemoteHub.model(this)
        moreOpen = saved?.getBoolean(KEY_MORE) ?: false
        setContentView(build())
        draw(model.ui)
    }

    private fun dp(value: Int) = Look.dp(this, value)
    private fun below(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }
    private fun beside() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
    private fun heading(text: Int) = Look.text(this, 17f).apply { setText(text); typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    private fun build(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        val top = row().apply { setPadding(dp(4), 0, dp(16), 0) }
        top.addView(Look.icon(this, R.drawable.eutubephone_back, R.string.eutubephone_back) { finish() })
        top.addView(Look.text(this, 20f).apply { setText(R.string.eutubephone_play_on_tv); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))

        var page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(32)) }

        // What was chosen to play and waits for a TV.
        waiting = row()
        waitingText = Look.text(this, 15f).apply { setTextIsSelectable(true) }
        waiting.addView(waitingText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        waiting.addView(Look.button(this, getString(R.string.eutubephone_cancel)) { model.dropWaiting() })
        page.addView(waiting, below(0))

        status = Look.text(this, 15f, R.color.eutubephone_text_muted).apply { setTextIsSelectable(true) }
        page.addView(status, below(8))
        again = Look.button(this, getString(R.string.eutubephone_try_again)) { model.retry() }
        page.addView(again, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        // A TV found here that YouTube would not link: its own remote needs nothing of YouTube's, and takes what waits with it.
        ownRemote = Look.button(this, getString(R.string.eutubephone_whole_instead)) {
            val video = model.ui.waiting?.takeIf { it.address == null }?.videoId
            if (video != null) { model.dropWaiting(); PhoneTvActivity.video(this, video) } else PhoneTvActivity.open(this)
        }
        page.addView(ownRemote, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        // Notifications were refused: said plainly, with the way to change it.
        notices = row()
        notices.addView(Look.text(this, 14f, R.color.eutubephone_text_muted).apply { setText(R.string.eutubephone_notifications_off); setTextIsSelectable(true) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        notices.addView(Look.button(this, getString(R.string.eutubephone_notifications_settings)) { notificationSettings() })
        page.addView(notices, below(8))

        // Linking a eutube: the code both ends worked out, to compare with the TV's.
        compare = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        compare.addView(Look.text(this, 15f).apply { setText(R.string.eutubephone_compare_how); setTextIsSelectable(true); setLineSpacing(0f, 1.15f) })
        compareCode = Look.text(this, 34f).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); setTextIsSelectable(true) }
        compare.addView(compareCode, below(8))
        val answers = row()
        answers.addView(Look.button(this, getString(R.string.eutubephone_code_same)) { model.codeIsSame(true) }, beside())
        answers.addView(Look.button(this, getString(R.string.eutubephone_code_not_same)) { model.codeIsSame(false) }, beside())
        compare.addView(answers, below(8))
        page.addView(compare, below(12))

        // The TV's playback, while linked.
        playing = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        title = Look.text(this, 18f).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); setTextIsSelectable(true) }
        playing.addView(title, below(12))
        val times = row()
        position = Look.text(this, 13f, R.color.eutubephone_text_muted)
        duration = Look.text(this, 13f, R.color.eutubephone_text_muted)
        bar = SeekBar(this).apply {
            max = BAR_STEPS
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(seekBar: SeekBar) { holdingBar = true }
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) { if (fromUser) position.text = PlayerModel.clock(model.ui.durationMs * progress / BAR_STEPS) }
                override fun onStopTrackingTouch(seekBar: SeekBar) { holdingBar = false; model.seekTo(model.ui.durationMs * seekBar.progress / BAR_STEPS) }
            })
        }
        times.addView(position)
        times.addView(bar, LinearLayout.LayoutParams(0, dp(48), 1f))
        times.addView(duration)
        playing.addView(times, below(4))
        val keys = row()
        keys.addView(Look.button(this, getString(R.string.eutubephone_previous)) { model.previous() }, beside())
        keys.addView(Look.button(this, PlayerModel.skipLabel(-PlayerModel.SKIP_SECONDS)) { model.skip(-PlayerModel.SKIP_SECONDS) }, beside())
        playPause = Look.button(this, getString(R.string.eutubephone_pause)) { model.playPause() }
        keys.addView(playPause, beside())
        keys.addView(Look.button(this, PlayerModel.skipLabel(PlayerModel.SKIP_SECONDS)) { model.skip(PlayerModel.SKIP_SECONDS) }, beside())
        keys.addView(Look.button(this, getString(R.string.eutubephone_next)) { model.next() }, beside())
        playing.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(keys) }, below(4))
        val sound = row()
        sound.addView(Look.button(this, "−") { model.volumeBy(-VOLUME_STEP) }.apply { contentDescription = getString(R.string.eutubephone_volume_down) }, beside())
        volume = Look.text(this, 15f).apply { gravity = Gravity.CENTER; minWidth = dp(96) }
        sound.addView(volume, beside())
        sound.addView(Look.button(this, "+") { model.volumeBy(VOLUME_STEP) }.apply { contentDescription = getString(R.string.eutubephone_volume_up) }, beside())
        playing.addView(sound, below(12))
        queue = Look.text(this, 14f, R.color.eutubephone_text_muted).apply { setTextIsSelectable(true); setLineSpacing(0f, 1.2f) }
        playing.addView(queue, below(12))
        val ends = row()
        ends.addView(Look.button(this, getString(R.string.eutubephone_stop)) { model.stop() }, beside())
        ends.addView(Look.button(this, getString(R.string.eutubephone_disconnect)) { model.disconnect() }, beside())
        playing.addView(ends, below(12))
        page.addView(playing, below(0))

        undo = row()
        undoText = Look.text(this, 15f, R.color.eutubephone_text_muted)
        undo.addView(undoText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        undo.addView(Look.button(this, getString(R.string.eutubephone_undo)) { forgotten?.let { (device, at) -> forgotten = null; model.putBack(device, at); draw(model.ui) } })
        page.addView(undo, below(20))

        // Not only what eutube plays there: the whole TV, whatever app is on it.
        page.addView(Look.button(this, getString(R.string.eutubephone_whole_open)) { PhoneTvActivity.open(this) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        page.addView(Look.text(this, 14f, R.color.eutubephone_text_muted).apply { setText(R.string.eutubephone_whole_note); setTextIsSelectable(true) }, below(6))

        // The TVs, each one tap: linked before first, then found on this network now.
        tvRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(tvRows, below(8))
        hint = Look.text(this, 15f, R.color.eutubephone_text_muted).apply { setTextIsSelectable(true); setLineSpacing(0f, 1.2f) }
        page.addView(hint, below(16))
        lookAgain = Look.button(this, getString(R.string.eutubephone_look_again)) { look() }
        page.addView(lookAgain, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })

        // Linking any TV by the code it shows: the way that needs nothing of the Wi-Fi, so never hidden away.
        codeSwitch = Look.button(this, getString(R.string.eutubephone_link_a_tv)) { codeOpen = !codeShown(model.ui); draw(model.ui); if (codeOpen == true) typeCode() }
        page.addView(codeSwitch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        codePart = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(codePart, below(0))
        codePart.addView(Look.text(this, 14f, R.color.eutubephone_text_muted).apply { setText(R.string.eutubephone_link_how); setTextIsSelectable(true); setLineSpacing(0f, 1.15f) }, below(12))
        val link = row()
        code = Look.field(this, getString(R.string.eutubephone_code_hint), InputType.TYPE_CLASS_NUMBER).apply {
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (settingCode) return
                    // Groups of three, as the TV shows it.
                    val shown = RemoteModel.showCode(s?.toString().orEmpty())
                    if (shown != s?.toString()) { settingCode = true; setText(shown); setSelection(shown.length); settingCode = false }
                    model.codeEdited()
                }
            })
            // A number field takes digits only; the spaces between the groups are ours.
            keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789 ")
        }
        link.addView(code, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        link.addView(Look.button(this, getString(R.string.eutubephone_link)) { if (model.pair(code.text.toString())) code.setText("") })
        codePart.addView(link, below(8))
        codeProblem = Look.text(this, 14f, R.color.eutubephone_error).apply { setText(R.string.eutubephone_code_problem) }
        codePart.addView(codeProblem, below(4))

        // Everything else, until asked for.
        moreSwitch = Look.button(this, getString(R.string.eutubephone_more)) { moreOpen = !moreOpen; draw(model.ui) }
        page.addView(moreSwitch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(28) })
        val plain = page
        more = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        plain.addView(more, below(0))
        page = more                                   // what follows is built into More

        // Linking a eutube on this network, over our own carrier.
        page.addView(heading(R.string.eutubephone_link_eutube), below(28))
        page.addView(Look.text(this, 14f, R.color.eutubephone_text_muted).apply { setText(R.string.eutubephone_link_eutube_how); setTextIsSelectable(true); setLineSpacing(0f, 1.15f) }, below(6))
        foundRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(foundRows, below(4))
        val at = row()
        place = Look.field(this, getString(R.string.eutubephone_tv_address_hint), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI).apply {
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { model.codeEdited() }
            })
        }
        at.addView(place, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        at.addView(Look.button(this, getString(R.string.eutubephone_link)) { if (model.pairAt(place.text.toString())) place.setText("") })
        page.addView(at, below(8))
        placeProblem = Look.text(this, 14f, R.color.eutubephone_error).apply { setText(R.string.eutubephone_address_problem) }
        page.addView(placeProblem, below(4))

        // The TVs linked before, to rename or forget.
        devicesTitle = heading(R.string.eutubephone_your_tvs)
        page.addView(devicesTitle, below(28))
        devices = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(devices, below(4))

        // What the link is and is not.
        page.addView(Look.text(this, 13f, R.color.eutubephone_text_muted).apply { setText(R.string.eutubephone_link_note); setTextIsSelectable(true); setLineSpacing(0f, 1.15f) }, below(28))

        // The carrier's debug log: off until switched on here.
        logSwitch = Look.button(this, "") { com.eumeter.eutube.phone.data.CarrierLog.set(this, !com.eumeter.eutube.phone.data.CarrierLog.isOn(this)); draw(model.ui) }
        page.addView(logSwitch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(24) })
        logText = Look.text(this, 12f, R.color.eutubephone_text_muted).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        page.addView(logText, below(8))

        root.addView(ScrollView(this).apply { addView(plain) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun draw(ui: RemoteUi) {
        waiting.show(ui.waiting != null)
        ui.waiting?.let { waitingText.text = getString(R.string.eutubephone_waiting_to_play, it.title) }
        val name = ui.device?.name.orEmpty()
        // Not linked and nothing going on: no line says so. The list of TVs below is the screen.
        status.show(ui.link != Link.OFF)
        status.text = when (ui.link) {
            Link.OFF -> ""
            Link.PAIRING -> when {
                ui.compare != null -> getString(R.string.eutubephone_comparing)
                ui.linkingFound != null -> getString(R.string.eutubephone_connecting_to, ui.linkingFound)
                else -> getString(R.string.eutubephone_finding_tv)
            }
            Link.CONNECTING -> getString(R.string.eutubephone_connecting_to, name)
            Link.ON -> getString(R.string.eutubephone_connected_to, name)
            Link.FAILED -> when {
                ui.screenGone -> getString(R.string.eutubephone_tv_closed, name)
                ui.linkingFound != null -> getString(R.string.eutubephone_link_failed, ui.linkingFound, ui.error.orEmpty())
                ui.device == null -> getString(R.string.eutubephone_code_not_found, ui.error.orEmpty())
                else -> getString(R.string.eutubephone_link_failed, name, ui.error.orEmpty())
            }
        }
        again.show(ui.link == Link.FAILED && (ui.device != null || ui.linkingFound != null))
        ownRemote.show(ui.link == Link.FAILED && ui.linkingFound != null && !ui.screenGone)
        drawTvs(ui)
        // More opens by itself only when something in it has to be seen: a complaint about what was typed there.
        if (ui.addressProblem) moreOpen = true
        codePart.show(codeShown(ui))
        more.show(moreOpen)
        moreSwitch.setText(if (moreOpen) R.string.eutubephone_less else R.string.eutubephone_more)
        compare.show(ui.compare != null)
        askNotifications(ui)
        ui.compare?.let { compareCode.text = it }
        placeProblem.show(ui.addressProblem)
        val logging = com.eumeter.eutube.phone.data.CarrierLog.isOn(this)
        logSwitch.text = getString(if (logging) R.string.eutubephone_log_off else R.string.eutubephone_log_on)
        logText.show(logging)
        if (logging) logText.text = com.eumeter.eutube.phone.data.CarrierLog.text().ifEmpty { getString(R.string.eutubephone_log_empty) }
        playing.show(ui.connected)
        if (ui.connected) {
            title.text = when {
                ui.videoId == null -> getString(R.string.eutubephone_nothing_playing)
                else -> ui.title ?: getString(R.string.eutubephone_playing_unknown, ui.videoId)
            }
            playPause.text = getString(if (ui.offersPause) R.string.eutubephone_pause else R.string.eutubephone_play)
            bar.isEnabled = ui.canSeek
            if (!holdingBar) {
                bar.progress = if (ui.durationMs > 0) (ui.positionMs * BAR_STEPS / ui.durationMs).toInt() else 0
                position.text = if (ui.videoId == null) "" else PlayerModel.clock(ui.positionMs)
            }
            duration.text = if (ui.durationMs > 0) PlayerModel.clock(ui.durationMs) else ""
            volume.text = ui.volume?.let { getString(R.string.eutubephone_volume, it) } ?: getString(R.string.eutubephone_volume_unknown)
            val line = when (ui.phase) { TvPhase.BUFFERING -> getString(R.string.eutubephone_tv_loading); else -> null }
            val sent = if (ui.queue.size > 1) getString(R.string.eutubephone_sent_queue) + "\n" + ui.queue.mapIndexed { i, q -> "${i + 1}. ${q.title}" }.joinToString("\n") else null
            queue.text = listOfNotNull(line, sent).joinToString("\n\n")
            queue.show(queue.text.isNotEmpty())
        }
        if (forgotten != null && ui.devices.any { it.id == forgotten!!.first.id }) forgotten = null
        undo.show(forgotten != null)
        forgotten?.let { undoText.text = getString(R.string.eutubephone_forgot, it.first.name) }
        devicesTitle.show(ui.devices.isNotEmpty())
        devices.removeAllViews()
        for (device in ui.devices) devices.addView(deviceRow(device, ui), below(8))
        codeProblem.show(ui.codeProblem)
    }

    /**
     * The plain case: every TV by its name, a tap connects. Under them, only what is true and
     * useful now: that the network is being looked at, or that no TV answered and what to do.
     */
    private fun drawTvs(ui: RemoteUi) {
        val rows = ui.tvs
        tvRows.removeAllViews()
        for (tv in rows) {
            val line = Look.button(this, tv.name) { if (!tv.current) model.choose(tv) }.apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                minHeight = dp(56)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17f)
                if (tv.current) setTextColor(Look.color(context, R.color.eutubephone_amber))
                isSelected = tv.current
            }
            tvRows.addView(line, below(8))
        }
        val text = when {
            ui.looking -> getString(R.string.eutubephone_looking)
            !looked -> ""
            !ui.onLocalNetwork -> getString(R.string.eutubephone_no_wifi)
            ui.found.isEmpty() && rows.isEmpty() -> (if (ui.behindVpn) getString(R.string.eutubephone_vpn_on) + "\n\n" else "") + getString(R.string.eutubephone_none_found)
            ui.found.isEmpty() -> getString(R.string.eutubephone_none_found_short)
            else -> ""
        }
        hint.text = text
        hint.show(text.isNotEmpty())
        lookAgain.show(!ui.looking && ui.looked && com.eumeter.eutube.phone.data.DialFind.ENABLED)
    }

    private val looked: Boolean get() = model.ui.looked

    /** One look at this network for TVs: when the screen opens, and when the person asks again. */
    private fun look() {
        clock.removeCallbacks(quiet)
        quietLooks = 0
        if (dial.look()) model.looking()
    }

    /** None yet: a TV just being turned on, or SmartTube just being opened on it, is looked for again for about a minute, without a word. */
    private fun lookLater() {
        clock.removeCallbacks(quiet)
        if (model.ui.found.isEmpty() && model.ui.onLocalNetwork && quietLooks < QUIET_LOOKS) { quietLooks++; clock.postDelayed(quiet, QUIET_MS) }
    }

    private fun codeShown(ui: RemoteUi): Boolean = ui.codeProblem || (codeOpen ?: (ui.tvs.isEmpty() && ui.looked && ui.link == Link.OFF))

    private fun typeCode() {
        code.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.showSoftInput(code, 0)
    }

    private fun deviceRow(device: RemoteDevice, ui: RemoteUi): View {
        val row = row()
        val current = ui.device?.id == device.id && ui.link != Link.OFF && ui.link != Link.FAILED
        row.addView(Look.text(this, 16f, if (current) R.color.eutubephone_amber else R.color.eutubephone_text).apply { text = device.name; setTextIsSelectable(true) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        row.addView(Look.button(this, getString(R.string.eutubephone_rename)) { rename(device) }, beside())
        // A eutube linked over our own carrier can also be reached away from this network, where the TV allows it.
        if (device.id.startsWith(com.eumeter.eutube.phone.core.Transports.CARRIER)) row.addView(Look.button(this, getString(R.string.eutubephone_away)) { away(device) }, beside())
        row.addView(Look.button(this, getString(R.string.eutubephone_forget)) { forget(device) })
        return android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; isFillViewport = true; addView(row) }
    }

    /** Reaching a paired eutube from outside its network (remote.md §27): what it takes, the addresses the TV gave for itself, and one the person may type. */
    private fun away(device: RemoteDevice) {
        val carrier = RemoteHub.carrier() ?: return
        val id = device.id.removePrefix(com.eumeter.eutube.phone.core.Transports.CARRIER)
        val kept = carrier.awayOf(id)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(Look.text(this, 14f, R.color.eutubephone_text_muted).apply { setText(R.string.eutubephone_away_what); setTextIsSelectable(true); setLineSpacing(0f, 1.15f) })
        box.addView(Look.text(this, 14f, R.color.eutubephone_text).apply {
            text = if (kept.reported.isEmpty()) getString(R.string.eutubephone_away_none) else getString(R.string.eutubephone_away_given, kept.reported.joinToString("\n"))
            setTextIsSelectable(true); setLineSpacing(0f, 1.15f)
        }, below(12))
        val field = Look.field(this, getString(R.string.eutubephone_away_hint), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI).apply { setText(kept.typed); setSelection(kept.typed.length) }
        box.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        val problem = Look.text(this, 14f, R.color.eutubephone_error).apply { setText(R.string.eutubephone_away_problem); show(false) }
        box.addView(problem, below(4))
        val dialog = AlertDialog.Builder(this).setTitle(getString(R.string.eutubephone_away_title, device.name)).setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(R.string.eutubephone_save, null)
            .setNegativeButton(R.string.eutubephone_cancel, null).show()
        // Save stays on the page when what was typed is not an address, and says so.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (carrier.typeAway(id, field.text.toString())) dialog.dismiss() else problem.show(true) }
    }

    private fun rename(device: RemoteDevice) {
        val field = Look.field(this, getString(R.string.eutubephone_name_hint), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES).apply { setText(device.name); setSelection(device.name.length) }
        val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        AlertDialog.Builder(this).setTitle(R.string.eutubephone_rename).setView(box)
            .setPositiveButton(R.string.eutubephone_save) { _, _ -> model.rename(device, field.text.toString()) }
            .setNegativeButton(R.string.eutubephone_cancel, null).show()
    }

    /** A TV leaving the list is asked first; gone, it can be put back while this screen is up. */
    private fun forget(device: RemoteDevice) {
        AlertDialog.Builder(this).setMessage(getString(R.string.eutubephone_forget_ask, device.name))
            .setPositiveButton(R.string.eutubephone_forget) { _, _ ->
                val at = model.ui.devices.indexOfFirst { it.id == device.id }
                forgotten = device to at
                model.forget(device)
                draw(model.ui)
            }
            .setNegativeButton(R.string.eutubephone_cancel, null).show()
    }

    override fun onStart() {
        super.onStart()
        RemoteHub.listen(listener)
        find.start()
        look()
        draw(model.ui)
        clock.post(tick)
    }

    override fun onStop() {
        clock.removeCallbacks(tick)
        clock.removeCallbacks(quiet)
        RemoteHub.unlisten(listener)
        find.stop()
        dial.stop()
        model.stoppedLooking()
        super.onStop()
    }

    /** The eutubes that say they are on this network: a tap links one never linked, or notes where a linked one is now. */
    private fun drawFound(found: List<com.eumeter.eutube.phone.data.CarrierFind.Found>) {
        foundRows.removeAllViews()
        for (tv in found) {
            // One this phone is linked to (by the id it announces): its address is noted, and a tap connects with the key kept
            // from pairing. Whether it really is that TV is decided by the key, not by the announcement.
            val known = tv.id?.let { id -> model.ui.devices.firstOrNull { it.id == com.eumeter.eutube.phone.core.Transports.CARRIER + id }?.takeIf { RemoteHub.carrier()?.seenAt(id, tv.host, tv.port) == true } }
            foundRows.addView(Look.button(this, if (known != null) getString(R.string.eutubephone_found_linked_tv, known.name, tv.address) else getString(R.string.eutubephone_found_tv, tv.name, tv.address)) { if (known != null) model.connect(known) else model.pairAt(tv.address) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        }
    }

    // ── notifications, asked for when a TV is first linked and not before ──
    private lateinit var notices: LinearLayout

    /**
     * The link's notification (its controls while the app is away) needs the person's leave on
     * Android 13 and later. It is asked once, the first time a TV is being linked; refused, the
     * link works all the same, and a line here says what is missing and where to change it.
     */
    private fun askNotifications(ui: RemoteUi) {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val linking = ui.link == Link.CONNECTING || ui.link == Link.ON
        val allowed = checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val prefs = getSharedPreferences("eutube_phone_asked", MODE_PRIVATE)
        if (linking && !allowed && !prefs.getBoolean("notifications", false)) {
            prefs.edit().putBoolean("notifications", true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), ASK_NOTIFICATIONS)
        }
        notices.show(linking && !allowed && prefs.getBoolean("notifications", false))
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == ASK_NOTIFICATIONS) {
            // Allowed while a TV is linked: the service's notification is posted again so it shows now.
            if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED && (model.ui.link == Link.ON || model.ui.link == Link.CONNECTING)) com.eumeter.eutube.phone.data.LinkService.start(this)
            draw(model.ui)
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean(KEY_MORE, moreOpen)
    }

    private fun notificationSettings() = try {
        startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName))
    } catch (e: Exception) { }

    companion object {
        private const val BAR_STEPS = 1000
        private const val VOLUME_STEP = 5
        private const val ASK_NOTIFICATIONS = 7
        private const val KEY_MORE = "more"
        private const val QUIET_LOOKS = 6
        private const val QUIET_MS = 6_000L

        /**
         * "Play on TV" from a card or the player. The remote is told, and its screen is shown:
         * there it either plays at once, or says what it waits for (the link opening, a TV to
         * choose, a code to type).
         */
        fun playOn(context: Context, card: Card, queue: Boolean) {
            val model = RemoteHub.model(context)
            if (queue) model.queueOn(card) else model.playOn(card)
            context.startActivity(Intent(context, PhoneRemoteActivity::class.java))
        }
    }
}
