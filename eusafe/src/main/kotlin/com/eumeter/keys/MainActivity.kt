package com.eumeter.keys

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import com.eumeter.keys.ui.EulockApp
import com.eumeter.keys.ui.LocalBackKey
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.MainScope

/**
 * eusafe's one screen. FLAG_SECURE: no screenshots, no recent-apps
 * thumbnail, nothing on a screen share. Config changes don't recreate the
 * activity (manifest), so turning the phone doesn't lock the vault; going
 * away for more than LockModel.HIDDEN_GRACE_MS does — whichever way: Home,
 * Recents, or Back (which ends this screen; the vault is [Held]'s).
 */
class MainActivity : ComponentActivity() {
    private lateinit var model: LockModel

    /**
     * ONE BACK = ONE STEP (2026-11-18, the fix eufiles found first). Android
     * hands Back to the window as a key; Compose reads an unconsumed Back key
     * as "move focus out" (Key.Back -> FocusDirection.Exit), so while anything
     * on screen held keyboard focus (a text field after its keyboard closed, a
     * focusable list) the first Back only dropped that focus. Back goes
     * straight to the back handlers here. A showing soft keyboard still takes
     * Back first: the IME sees the key before the window does.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        com.eumeter.look.euBarsAtStart(this)
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        // this app's theme: dark unless the person chose light or the phone's (eu-look EuTheme, eu-seam ThemePref)
        com.eumeter.look.EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        model = Held.attach(this)
        ProtectWorker.schedule(applicationContext)
        takeCode(intent)
        takeDoor(intent)
        setContent {
            // Back on a page with a "‹ Back" goes back a page; on the list it leaves eusafe.
            CompositionLocalProvider(LocalBackKey provides { onBack -> BackHandler(onBack = onBack) }) {
                // the family's own status bar while the clock is hidden (eu-look/android EuClockBar)
                val dark = com.eumeter.look.euDark()
                // the bars' icons follow the app's own dark or light from the first frame (eu-look EuBars)
                com.eumeter.look.EuBars(this@MainActivity, dark)
                com.eumeter.look.EuFamily(dark) {
                    com.eumeter.look.EuClockBar(window) { Box(Modifier.safeDrawingPadding()) { EulockApp(model) } }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); takeCode(intent); takeDoor(intent) }

    /**
     * A launcher shortcut (a long press on eusafe's icon: "Search", "Codes").
     * It only says where to go once the vault is open — the unlock comes
     * first, as always. Taken once, like a code link.
     */
    private fun takeDoor(intent: Intent?) {
        val door = when (intent?.action) { ACTION_SEARCH -> "search"; ACTION_CODES -> "codes"; else -> return }
        model.wanted = door
        setIntent(Intent(this, MainActivity::class.java))
    }

    /**
     * A one-time-code link (otpauth://…) opened with eusafe — from the
     * phone's QR scanner, a camera, or a link tapped on a page. It is only
     * held, in memory, until the vault is open and the person says which
     * login it belongs to; nothing is saved by arriving. Taken once: the
     * intent is emptied so a later re-creation doesn't bring it back.
     */
    private fun takeCode(intent: Intent?) {
        val data = intent?.data ?: return
        if (intent.action != Intent.ACTION_VIEW || !data.scheme.orEmpty().startsWith("otpauth", ignoreCase = true)) return
        model.offerCode(data.toString())
        intent.data = null
        setIntent(Intent(this, MainActivity::class.java))
    }

    // (eusafe's own screen is up: what a fill in another app had opened is locked; fill/FillOpen)
    override fun onStart() { super.onStart(); com.eumeter.keys.fill.FillOpen.close(); model.shown() }

    override fun onStop() { if (Held.isShowing(this)) model.hidden(); super.onStop() }

    override fun onDestroy() { Held.detach(this); super.onDestroy() }

    companion object {
        const val ACTION_SEARCH = "com.eumeter.keys.SEARCH"
        const val ACTION_CODES = "com.eumeter.keys.CODES"
    }
}

/**
 * The vault of this process, behind eusafe's own screen. It used to live in
 * the activity, which Back ends: an accidental Back locked the vault at once
 * (24 words to retype without quick unlock) although the stated rule is
 * "leaving for more than 30 s". Held here, leaving is one thing however it
 * is done, and the rule is the model's alone: [LockModel.hidden] starts the
 * grace when the screen stops, its timer runs in this process whether or not
 * a screen exists, and [LockModel.shown] checks again on the way back. The
 * clock is the phone's time since boot — it counts sleep and no setting moves
 * it. Nothing here keeps the process alive: if Android ends it, the keys go
 * with it. (Filling in other apps has its own short-lived model: FillActivity.)
 */
object Held {
    private var platform: AndroidPlatform? = null
    private var model: LockModel? = null

    fun attach(activity: MainActivity): LockModel {
        val p = platform ?: AndroidPlatform(activity.applicationContext).also { platform = it }
        p.activity = activity
        val m = model ?: LockModel(p, MainScope(), clock = SystemClock::elapsedRealtime).also { model = it; it.start()
            // the known-breach check's errands to eusync: nothing is asked unless the person switched the check on
            it.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { p.breachLoop(it) } }
        }
        p.errand = { m.expectBack() }
        p.problem = { m.fail(it) }
        return m
    }

    fun isShowing(activity: MainActivity): Boolean = platform?.activity === activity

    /** The vault of eusafe's own screen while it is open (within its own grace): a fill in another app is served from it ([com.eumeter.keys.fill.FillOpen]). */
    fun open(): LockModel? = model?.takeIf { it.isOpen }

    fun detach(activity: MainActivity) {
        if (!isShowing(activity)) return   // a newer screen has taken over
        platform?.activity = null
        model?.windowGone()
    }
}
