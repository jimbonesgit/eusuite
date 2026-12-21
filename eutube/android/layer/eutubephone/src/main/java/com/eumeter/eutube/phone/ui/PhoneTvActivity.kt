package com.eumeter.eutube.phone.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.eumeter.eutube.films.FilmDoors
import com.eumeter.eutube.films.FilmShelf
import com.eumeter.eutube.films.Place
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Dial
import com.eumeter.eutube.phone.core.TvApp
import com.eumeter.eutube.phone.core.TvApps
import com.eumeter.eutube.phone.core.TvLink
import com.eumeter.eutube.phone.core.TvState
import com.eumeter.eutube.phone.core.TvUi
import com.eumeter.eutube.phone.core.TvWhy
import com.eumeter.eutube.phone.core.TvWire
import com.eumeter.eutube.phone.core.TvWire.Keys
import com.eumeter.eutube.phone.core.TvWire.Press
import com.eumeter.eutube.phone.core.WholeTv
import com.eumeter.eutube.phone.core.WholeTvs
import com.eumeter.eutube.phone.data.LocalNetwork
import com.eumeter.eutube.phone.data.PhoneStore
import com.eumeter.eutube.phone.data.TvFind
import com.eumeter.eutube.phone.data.TvHub
import com.eumeter.eutube.phone.ui.Look.show

/**
 * The phone as the remote of the whole TV, whatever app is on it (Jim, 2026-12-20: "a really
 * thoroughly controlled by phone as remote, not only eutube even but also as taken to other apps
 * like disney plus"). It opens on the TV used last and connects by itself; the first time, a TV is
 * chosen and the code it shows typed here. While it is open the phone's own volume keys are the TV's.
 *
 * The rules are core/TvLink and core/TvWire; this draws their state and sends their keys.
 */
class PhoneTvActivity : Activity() {
    private lateinit var link: TvLink
    private lateinit var store: PhoneStore
    private val main = Handler(Looper.getMainLooper())
    private val find by lazy { TvFind(this, { found = it; followMoved(); draw(link.ui) }, { looked = true; draw(link.ui) }) }
    private var found: List<WholeTv> = emptyList()
    private var looked = false
    /** The person asked for another TV than the one used last. */
    private var choosing = false
    /** What is to be opened as soon as a TV is there (a film chosen in the search). */
    private var toOpen: String? = null

    private lateinit var title: TextView
    private lateinit var power: View
    private lateinit var status: TextView
    private lateinit var again: TextView
    private lateinit var pairAgain: TextView
    private lateinit var other: TextView
    private lateinit var choose: LinearLayout
    private lateinit var tvs: LinearLayout
    private lateinit var hint: TextView
    private lateinit var lookAgain: View
    private lateinit var codePart: LinearLayout
    private lateinit var codeHow: TextView
    private lateinit var code: EditText
    private lateinit var remote: LinearLayout
    private lateinit var level: TextView
    private lateinit var typed: EditText
    private lateinit var apps: LinearLayout

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        link = TvHub.link(this)
        store = PhoneStore(this)
        toOpen = if (saved == null) intent.getStringExtra(OPEN) else null
        setContentView(build())
        drawApps()
    }

    private fun dp(value: Int) = Look.dp(this, value)
    private fun wide(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }
    private fun own(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun muted(size: Float = 15f) = Look.text(this, size, R.color.eutubephone_text_muted).apply { setTextIsSelectable(true); setLineSpacing(0f, 1.2f) }

    private fun build(): View {
        val root = column().apply { fitsSystemWindows = true }
        val top = row().apply { setPadding(dp(4), 0, dp(4), 0) }
        top.addView(Look.icon(this, R.drawable.eutubephone_back, R.string.eutubephone_back) { finish() })
        title = Look.text(this, 20f, lines = 1).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
        top.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        power = Look.icon(this, R.drawable.eutubephone_power, R.string.eutubephone_whole_power, R.color.eutubephone_amber) { tap(power, Keys.POWER) }
        top.addView(power)
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))

        val page = column().apply { setPadding(dp(16), dp(4), dp(16), dp(32)) }
        status = muted()
        page.addView(status, wide(0))
        again = Look.button(this, getString(R.string.eutubephone_try_again)) { link.ui.tv?.let { link.connect(it) } }
        pairAgain = Look.button(this, getString(R.string.eutubephone_whole_pair_again)) { link.ui.tv?.let { link.pair(it) } }
        val ways = row(); ways.addView(again, own(0).apply { marginEnd = dp(8) }); ways.addView(pairAgain, own(0))
        page.addView(ways, wide(8))

        codePart = column()
        codeHow = Look.text(this, 17f)
        codePart.addView(codeHow)
        code = Look.field(this, getString(R.string.eutubephone_whole_code_hint), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS).apply {
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, _, _ -> sendCode(); true }
        }
        val line = row()
        line.addView(code, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        line.addView(Look.button(this, getString(R.string.eutubephone_whole_pair)) { sendCode() })
        codePart.addView(line, wide(8))
        page.addView(codePart, wide(12))

        remote = column()
        buildRemote(remote)
        page.addView(remote, wide(4))

        choose = column()
        choose.addView(muted().apply { setText(R.string.eutubephone_whole_how) })
        tvs = column(); choose.addView(tvs, wide(4))
        hint = muted(); choose.addView(hint, wide(16))
        lookAgain = Look.button(this, getString(R.string.eutubephone_look_again)) { look() }
        choose.addView(lookAgain, own(12))
        val place = Look.field(this, getString(R.string.eutubephone_whole_address), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val at = row()
        at.addView(place, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        at.addView(Look.button(this, getString(R.string.eutubephone_whole_use)) {
            val host = place.text.toString().trim()
            if (':' in host || '/' in host || Dial.local("http://$host") == null) place.error = getString(R.string.eutubephone_address_problem) else use(WholeTv(host, host))
        })
        choose.addView(at, wide(20))
        page.addView(choose, wide(12))

        other = Look.button(this, getString(R.string.eutubephone_whole_others)) { choosing = true; link.stop(); look(); draw(link.ui) }
        page.addView(other, own(24))

        root.addView(ScrollView(this).apply { addView(page) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    // ── the remote itself ──

    private fun buildRemote(into: LinearLayout) {
        val size = minOf(dp(248), resources.displayMetrics.widthPixels - dp(64))
        val pad = FrameLayout(this).apply { background = Look.rounded(Look.color(context, R.color.eutubephone_raised), size / 2f, dp(1), Look.color(context, R.color.eutubephone_outline)) }
        val third = size / 3
        fun arrow(key: Int, name: Int, turn: Float, where: Int) = ImageView(this).apply {
            setImageResource(R.drawable.eutubephone_up); rotation = turn
            scaleType = ImageView.ScaleType.CENTER
            imageTintList = ColorStateList.valueOf(Look.color(context, R.color.eutubephone_text))
            ripple(this, third / 2f); contentDescription = getString(name)
            hold(this, key, repeats = true)
            pad.addView(this, FrameLayout.LayoutParams(third, third, where))
        }
        arrow(Keys.UP, R.string.eutubephone_whole_up, 0f, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        arrow(Keys.RIGHT, R.string.eutubephone_whole_right, 90f, Gravity.END or Gravity.CENTER_VERTICAL)
        arrow(Keys.DOWN, R.string.eutubephone_whole_down, 180f, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        arrow(Keys.LEFT, R.string.eutubephone_whole_left, 270f, Gravity.START or Gravity.CENTER_VERTICAL)
        pad.addView(Look.text(this, 20f, R.color.eutubephone_amber).apply {
            setText(R.string.eutubephone_whole_ok); gravity = Gravity.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            background = RippleDrawable(ColorStateList.valueOf(Look.color(context, R.color.eutubephone_amber_dim)), Look.rounded(Look.color(context, R.color.eutubephone_overlay), third / 2f), null)
            hold(this, Keys.OK, repeats = false)
        }, FrameLayout.LayoutParams(third, third, Gravity.CENTER))
        into.addView(pad, LinearLayout.LayoutParams(size, size).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(8) })

        fun keys(top: Int, vararg items: Pair<View, Int>) {
            val line = row()
            items.forEachIndexed { i, (view, key) ->
                if (key != 0) hold(view, key, repeats = key in REPEATS)
                line.addView(view, LinearLayout.LayoutParams(0, dp(52), 1f).apply { if (i > 0) marginStart = dp(8) })
            }
            into.addView(line, wide(top))
        }
        fun word(text: Int) = key(getString(text), getString(text))
        keys(16, word(R.string.eutubephone_back) to Keys.BACK, word(R.string.eutubephone_whole_home) to Keys.HOME, word(R.string.eutubephone_whole_menu) to Keys.MENU)
        level = key("", getString(R.string.eutubephone_whole_mute))
        keys(8, key("−", getString(R.string.eutubephone_volume_down), 22f) to Keys.QUIETER, level to Keys.MUTE, key("+", getString(R.string.eutubephone_volume_up), 22f) to Keys.LOUDER)
        keys(8, key("◀◀", getString(R.string.eutubephone_whole_rewind)) to Keys.REWIND, key("▶ ❙❙", getString(R.string.eutubephone_whole_play)) to Keys.PLAY_PAUSE, key("▶▶", getString(R.string.eutubephone_whole_forward)) to Keys.FORWARD)

        typed = Look.field(this, getString(R.string.eutubephone_whole_type), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS).apply {
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, _, _ -> sendText(); true }
        }
        val line = row()
        line.addView(typed, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        line.addView(Look.button(this, getString(R.string.eutubephone_whole_send)) { sendText() })
        into.addView(line, wide(20))
        keys(8, word(R.string.eutubephone_whole_delete) to Keys.DELETE, word(R.string.eutubephone_whole_enter) to Keys.ENTER)
        into.addView(muted(13f).apply { setText(R.string.eutubephone_whole_type_note) }, wide(8))

        val heading = row()
        heading.addView(Look.text(this, 17f).apply { setText(R.string.eutubephone_whole_apps); typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        heading.addView(Look.button(this, getString(R.string.eutubephone_whole_more_apps)) { chooseApps() })
        into.addView(heading, wide(24))
        apps = column(); into.addView(apps, wide(4))
    }

    private fun key(label: String, name: String, size: Float = 15f) = Look.button(this, label) { }.apply { setPadding(dp(4), 0, dp(4), 0); maxLines = 1; setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, size); contentDescription = name }
    private fun ripple(view: View, radius: Float) { view.background = RippleDrawable(ColorStateList.valueOf(Look.color(this, R.color.eutubephone_overlay)), null, Look.rounded(-1, radius)) }

    private fun tap(view: View, key: Int) { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); link.press(key) }

    /**
     * A key as a remote's: a tap is one press, a long hold is the key held down on the TV until the
     * finger leaves. [repeats]: the press goes at the touch, not at its end (arrows, volume); OK
     * waits for the end, because held it means something else on the TV.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun hold(view: View, key: Int, repeats: Boolean) {
        var held = false; var sent = false
        val holding = Runnable { held = true; view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); link.press(key, Press.DOWN) }
        view.isClickable = true; view.isFocusable = true
        view.setOnClickListener { tap(view, key) }          // a screen reader's press, or a keyboard's
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { view.isPressed = true; held = false; sent = repeats; if (repeats) tap(view, key); main.postDelayed(holding, HOLD_MS) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false; main.removeCallbacks(holding)
                    if (held) link.press(key, Press.UP) else if (!sent && event.actionMasked == MotionEvent.ACTION_UP) tap(view, key)
                    held = false
                }
            }
            true
        }
    }

    /** While the TV is there, the phone's volume keys are its remote's. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val key = when (event.keyCode) { KeyEvent.KEYCODE_VOLUME_UP -> Keys.LOUDER; KeyEvent.KEYCODE_VOLUME_DOWN -> Keys.QUIETER; else -> 0 }
        if (key == 0 || link.ui.state != TvState.ON) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) link.press(key)
        return true
    }

    private fun sendText() { link.type(typed.text.toString()); typed.setText("") }
    private fun sendCode() { if (!link.code(code.text.toString())) code.error = getString(R.string.eutubephone_whole_code_hint) else code.setText("") }

    // ── the apps ──

    private fun shown() = TvApps.shown(store, FilmShelf(this).ticked)

    private fun drawApps() {
        apps.removeAllViews()
        for (pair in shown().chunked(2)) {
            val line = row()
            pair.forEachIndexed { i, app ->
                line.addView(key(app.name, app.name).apply { ellipsize = android.text.TextUtils.TruncateAt.MIDDLE; setOnClickListener { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); link.open(app.link) } },
                    LinearLayout.LayoutParams(0, dp(52), 1f).apply { if (i > 0) marginStart = dp(8) })
            }
            if (pair.size == 1) line.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(8) })
            apps.addView(line, wide(8))
        }
    }

    /** The apps with a button, each on or off; the one on the TV now; and any other by its package or address. */
    private fun chooseApps() {
        val shown = shown()
        val front = link.ui.app?.takeIf { TvWire.isPackage(it) }?.let { TvApp(TvApps.name(it), it) }
        val all = (shown + TvApps.known).distinctBy { it.address }
        val rows = ArrayList<Sheet.Row>()
        if (front != null && all.none { it.address == front.address }) rows += Sheet.Row(getString(R.string.eutubephone_whole_this_app), front.name) { nameApp(front) }
        rows += Sheet.Row(getString(R.string.eutubephone_whole_by_package)) { typeApp() }
        for (app in all) {
            val on = shown.any { it.address == app.address }
            rows += Sheet.Row(app.name, if (on) getString(R.string.eutubephone_whole_shown) else null, chosen = on) {
                setApps(if (on) shown.filter { it.address != app.address } else shown + app); chooseApps()
            }
        }
        Sheet.show(this, getString(R.string.eutubephone_whole_apps), rows)
    }

    private fun setApps(list: List<TvApp>) { TvApps.set(store, list); drawApps() }

    private fun ask(heading: Int, hintText: Int, start: String, take: (String) -> Unit) {
        val field = Look.field(this, getString(hintText), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS).apply { setText(start); setSelection(start.length) }
        val box = LinearLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        AlertDialog.Builder(this).setTitle(heading).setView(box).setPositiveButton(R.string.eutubephone_save) { _, _ -> take(field.text.toString()) }.setNegativeButton(R.string.eutubephone_cancel, null).show()
    }
    private fun typeApp() = ask(R.string.eutubephone_whole_by_package, R.string.eutubephone_whole_package_hint, "") { text ->
        val app = TvApps.typed(text)
        if (app == null) android.widget.Toast.makeText(this, R.string.eutubephone_whole_package_hint, android.widget.Toast.LENGTH_LONG).show() else nameApp(app)
    }
    private fun nameApp(app: TvApp) = ask(R.string.eutubephone_name_hint, R.string.eutubephone_name_hint, app.name) { name -> setApps(shown().filter { it.address != app.address } + app.copy(name = name.trim().ifEmpty { app.name })) }

    // ── which TV ──

    private fun kept() = WholeTvs.read(store)

    private fun use(tv: WholeTv) {
        choosing = false
        find.stop()
        val known = kept().firstOrNull { it.host == tv.host }
        if (known != null) link.connect(known) else link.pair(tv)
    }

    private fun look() { looked = false; find.start(); draw(link.ui) }

    /** The TV used last does not answer where it was, and one of its name answers elsewhere: the router gave it a new address. Its kept certificate still decides. */
    private fun followMoved() {
        val ui = link.ui; val tv = ui.tv ?: return
        if (choosing || ui.state != TvState.FAILED || ui.why != TvWhy.NO_ANSWER || tv.seal == null) return
        val moved = WholeTvs.moved(tv, found)
        if (moved.host != tv.host) { find.stop(); link.connect(moved) }
    }

    private fun forget(tv: WholeTv) {
        AlertDialog.Builder(this).setMessage(getString(R.string.eutubephone_whole_forget_ask, tv.name))
            .setPositiveButton(R.string.eutubephone_forget) { _, _ -> WholeTvs.write(store, kept().filter { it.host != tv.host }); draw(link.ui) }
            .setNegativeButton(R.string.eutubephone_cancel, null).show()
    }

    private var was: TvState? = null
    private fun draw(ui: TvUi) {
        val name = ui.tv?.name.orEmpty()
        title.text = name.ifEmpty { getString(R.string.eutubephone_whole) }
        val picking = ui.state == TvState.OFF
        val vpn = ui.why == TvWhy.NO_ANSWER && LocalNetwork.behindVpn(this)
        status.text = when (ui.state) {
            TvState.OFF -> ""
            TvState.CONNECTING -> getString(R.string.eutubephone_connecting_to, name)
            TvState.CODE -> if (ui.why == TvWhy.WRONG_CODE) getString(R.string.eutubephone_whole_wrong_code) else ""
            TvState.CHECKING -> getString(R.string.eutubephone_whole_checking)
            TvState.ON -> if (ui.awake == false) getString(R.string.eutubephone_whole_asleep) else ui.app?.let { getString(R.string.eutubephone_whole_front, TvApps.name(it)) }.orEmpty()
            TvState.FAILED -> when (ui.why) {
                TvWhy.NO_ANSWER, null -> getString(if (vpn) R.string.eutubephone_whole_no_answer_vpn else R.string.eutubephone_whole_no_answer, name)
                TvWhy.NOT_THIS -> getString(R.string.eutubephone_whole_not_this)
                TvWhy.WRONG_CODE -> getString(R.string.eutubephone_whole_wrong_code_end)
                TvWhy.NOT_PAIRED -> getString(R.string.eutubephone_whole_not_paired, name)
                TvWhy.ANOTHER_TV -> getString(R.string.eutubephone_whole_another, name)
                TvWhy.LOST -> getString(R.string.eutubephone_whole_lost, name)
            }
        }
        status.show(status.text.isNotEmpty())
        val failed = ui.state == TvState.FAILED
        again.show(failed && ui.tv?.seal != null && ui.why != TvWhy.NOT_PAIRED && ui.why != TvWhy.ANOTHER_TV)
        pairAgain.show(failed)
        codePart.show(ui.state == TvState.CODE)
        codeHow.text = getString(R.string.eutubephone_whole_code, name)
        remote.show(ui.state == TvState.ON)
        power.show(ui.state == TvState.ON)
        level.text = if (ui.muted) getString(R.string.eutubephone_whole_muted) else if (ui.volumeMax > 0) "${ui.volume}" else getString(R.string.eutubephone_whole_mute)
        choose.show(picking)
        other.show(!picking)
        if (picking) drawTvs()
        if (ui.state == TvState.CODE && was != TvState.CODE) { code.setText(""); code.requestFocus(); keyboard(code) }
        if (ui.state == TvState.CHECKING && was == TvState.CODE) (getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.hideSoftInputFromWindow(code.windowToken, 0)
        if (ui.state == TvState.ON && was != TvState.ON) { find.stop(); toOpen?.let { toOpen = null; link.open(it) } }
        // The one used last does not answer: it may have moved.
        if (failed && was != TvState.FAILED && ui.why == TvWhy.NO_ANSWER && ui.tv?.seal != null) find.start()
        was = ui.state
    }

    private fun drawTvs() {
        tvs.removeAllViews()
        val kept = kept()
        for (tv in kept + found.filter { f -> kept.none { it.host == f.host } }) {
            val line = row()
            line.addView(Look.button(this, tv.name) { use(tv) }.apply { gravity = Gravity.CENTER_VERTICAL or Gravity.START; minHeight = dp(56); setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17f) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (tv.seal != null) line.addView(Look.button(this, getString(R.string.eutubephone_forget)) { forget(tv) }, own(0).apply { marginStart = dp(8) })
            tvs.addView(line, wide(8))
        }
        hint.text = when {
            !looked -> getString(R.string.eutubephone_looking)
            LocalNetwork.of(this) == null -> getString(R.string.eutubephone_no_wifi)
            found.isEmpty() -> getString(R.string.eutubephone_whole_none)
            else -> ""
        }
        hint.show(hint.text.isNotEmpty())
        lookAgain.show(looked)
    }

    private fun keyboard(view: View) { (getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.showSoftInput(view, 0) }

    override fun onStart() {
        super.onStart()
        TvHub.here()
        TvHub.listener = { draw(it) }
        val ui = link.ui
        when {
            ui.state == TvState.ON || ui.state == TvState.CODE || ui.state == TvState.CHECKING || ui.state == TvState.CONNECTING -> Unit
            !choosing && kept().isNotEmpty() -> link.connect(kept().first())
            else -> look()
        }
        was = null
        draw(link.ui)
    }

    override fun onStop() {
        TvHub.listener = null
        find.stop()
        TvHub.away()
        super.onStop()
    }

    companion object {
        private const val OPEN = "open"
        private const val HOLD_MS = 450L
        private val REPEATS = setOf(Keys.LOUDER, Keys.QUIETER, Keys.DELETE, Keys.REWIND, Keys.FORWARD)

        fun open(context: Context) = Look.go(context, Intent(context, PhoneTvActivity::class.java))

        /** Whether a whole TV was ever paired: only then is a film offered there. */
        fun paired(context: Context) = WholeTvs.read(PhoneStore(context)).isNotEmpty()

        /** A video of YouTube's opened on the TV by the TV itself, in whichever app there takes YouTube's addresses: no link through YouTube is needed for it. */
        fun video(context: Context, id: String) { if (id.matches(Regex("[A-Za-z0-9_-]{6,20}"))) Look.go(context, Intent(context, PhoneTvActivity::class.java).putExtra(OPEN, "https://www.youtube.com/watch?v=$id")) else open(context) }

        /** A film opened in its service's app on the TV, with the remote for it in the hand. */
        fun film(context: Context, place: Place) =
            Look.go(context, Intent(context, PhoneTvActivity::class.java).putExtra(OPEN, FilmDoors.ask(place, FilmDoors.apps(place.service.id).firstOrNull().orEmpty()).address))
    }
}
