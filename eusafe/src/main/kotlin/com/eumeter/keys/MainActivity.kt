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
 * WHERE A ONE-TIME-CODE LINK COMES IN (otpauth://…: from the phone's QR scanner, a camera, or a link tapped on a page), a
 * screen with nothing on it that is gone at once (2026-12-26, docs/EUSAFE.md §14.54). It was [MainActivity] itself, and a
 * link that STARTED eusafe became what Android keeps of eusafe's place among the recent apps: the key stood in
 * Android's own record of them, and was offered again, after "Don't take it" too, whenever eusafe was opened from
 * there with its process gone. This screen has a place of its own that is left out of the recent apps and removed as
 * it ends; what it was handed goes on in memory alone, and eusafe's own screen is started with nothing in hand. It
 * is only held until the vault is open and the person says which login it belongs to; nothing is saved by arriving.
 */
class CodeActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent?.data; val text = data?.toString().orEmpty()
        // (made again by Android from its own record, it brings nothing: a link is taken once)
        if (savedInstanceState == null && (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0 && CodeDoor.takes(intent.action, data?.scheme, text.length)) {
            // WHO SENT IT, only where Android itself says so (the sender's own word for it, the "referrer", is whatever the
            // sender likes and is not read): Android 14 and later, and only for an app that shares its identity.
            val sender = runCatching { if (android.os.Build.VERSION.SDK_INT >= 34) launchedFromPackage else null }.getOrNull()
            // It waits for onStart: a vault that was out of sight too long locks there first, and a lock drops what waited.
            CodeDoor.leave(text, CodeDoor.from(sender, packageName), SystemClock.elapsedRealtime())
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finishAndRemoveTask()
    }
}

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
        // OPENED WITH SOMETHING IN HAND, OR IN SOMEBODY ELSE'S TASK: not this screen, a clean one ([MainDoor]). Before anything of
        // the vault is touched; and gone first, or Android would hand the clean start to this very screen.
        val answer = MainDoor.answer(MainDoor.clean(intent), isTaskRoot, SystemClock.elapsedRealtime())
        if (answer != MainDoor.Answer.GO_ON) {
            if (isTaskRoot) finishAndRemoveTask() else finish()
            if (answer == MainDoor.Answer.ANEW) startActivity(anew(intent))
            return
        }
        Obscured.hide(this)
        com.eumeter.look.euBarsAtStart(this)
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        // this app's theme: dark unless the person chose light or the phone's (eu-look EuTheme, eu-seam ThemePref)
        com.eumeter.look.EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        model = Held.attach(this)
        ProtectWorker.schedule(applicationContext)
        takeDoor(intent)
        setContent {
            // Back on a page with a "‹ Back" goes back a page; on the list it leaves eusafe.
            CompositionLocalProvider(LocalBackKey provides { onBack -> BackHandler(onBack = onBack) }) {
                // the family's own status bar while the clock is hidden (eu-look/android EuClockBar)
                val dark = com.eumeter.look.euDark()
                // the bars' icons follow the app's own dark or light from the first frame (eu-look EuBars)
                com.eumeter.look.EuBars(this@MainActivity, dark)
                com.eumeter.look.EuFamily(dark) {
                    com.eumeter.look.EuClockBar(window) {
                        androidx.compose.foundation.layout.Column(Modifier.safeDrawingPadding()) {
                            // (a build that can be read over USB says so, always: DebugBuild)
                            DebugBuild.words(this@MainActivity)?.let { DebugBuild.Banner(it) }
                            // one clipboard and one selection bar for the whole app (OwnToolbar.kt)
                            Box(Modifier.weight(1f)) { OwnTextRoot({ model.copy(it, sensitive = true) }) { EulockApp(model) } }
                        }
                    }
                }
            }
        }
    }

    // (a start that reaches the screen while it runs gets the same answer: Android has the task carry what came last, so a clean one
    //  follows it at once; the screen itself, with whatever is being typed on it, stays as it is)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!MainDoor.clean(intent)) { startActivity(anew(intent)); return }
        takeDoor(intent)
    }

    /** The clean start that answers [came]: eusafe's own screen, in a task of its own, and of all that came at most which of eusafe's two shortcuts it was. */
    private fun anew(came: Intent?): Intent =
        Intent(this, MainActivity::class.java).setAction(came?.action?.takeIf { it == ACTION_SEARCH || it == ACTION_CODES }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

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

    // (eusafe's own screen is up: what a fill in another app had opened is locked; fill/FillOpen)
    override fun onStart() {
        super.onStart(); com.eumeter.keys.fill.FillOpen.close(); model.shown()
        CodeDoor.take(SystemClock.elapsedRealtime())?.let { (text, from) -> model.offerCode(text, from) }
    }
    // (a link that comes while eusafe is in front: there is no onStart after it)
    override fun onResume() { super.onResume(); CodeDoor.take(SystemClock.elapsedRealtime())?.let { (text, from) -> model.offerCode(text, from) } }
    // (a tap that came through another app's window is not taken: [Obscured])
    // (and on the unlock itself, also one that came while another app's window lay anywhere over eusafe: there the words
    // decide, as on the prompts. Another app's see-through screen on top is not among the windows Android hides.)
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean =
        if (Obscured.drop(this, ev, prompt = Obscured.asPrompt(model.screen == com.eumeter.keys.ui.LockModel.Screen.Locked))) true else super.dispatchTouchEvent(ev)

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
        ScreenOff.watch(activity.applicationContext)
        val m = model ?: LockModel(p, MainScope(), clock = SystemClock::elapsedRealtime).also { model = it; Vaults.add(it); it.start()
            // the known-breach check's errands to eusync: nothing is asked unless the person switched the check on
            it.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { p.breachLoop(it) } }
        }
        p.errand = { m.expectBack() }
        p.handedOver = { text, from -> m.offerCode(text, from) }
        // (what did not happen ends the errand it was: the next absence is an ordinary one, [LockModel.errandOver])
        p.problem = { m.errandOver(); m.fail(it) }
        return m
    }

    fun isShowing(activity: MainActivity): Boolean = platform?.activity === activity

    /** The vault of eusafe's own screen while it is open (within its own grace): a fill in another app is served from it ([com.eumeter.keys.fill.FillOpen]). */
    fun open(): LockModel? = model?.takeIf { it.stillOpen() }

    fun detach(activity: MainActivity) {
        if (!isShowing(activity)) return   // a newer screen has taken over
        platform?.activity = null
        model?.windowGone()
    }
}

/**
 * THE SCREEN GOING OFF LOCKS EUSAFE (2026-12-24, docs/EUSAFE.md §14.41): its own screen's vault and the one opened
 * for filling. A phone asleep runs no timers, so "half a minute out of sight" was counted only while it was awake;
 * the clock is now asked whenever an open vault is to be used ([LockModel.stillOpen]), and this is the plain rule
 * beside it: nobody is reading a screen that is off. Android tells a running app without any permission; heard
 * once per process, and only while the process lives (a process that is gone holds no key).
 */
object ScreenOff {
    private var watching = false

    @Synchronized fun watch(context: android.content.Context) {
        if (watching) return
        val heard = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context?, i: android.content.Intent?) {
                if (i?.action != android.content.Intent.ACTION_SCREEN_OFF) return
                Vaults.lockAll("Locked because the phone's screen went off.")
                com.eumeter.keys.passkey.PasskeyHold.screenOff()
            }
        }
        val filter = android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF)
        // (only Android itself sends this; eusafe's receiver is not for other apps)
        if (android.os.Build.VERSION.SDK_INT >= 33) context.registerReceiver(heard, filter, android.content.Context.RECEIVER_NOT_EXPORTED)
        else context.registerReceiver(heard, filter)
        watching = true
    }
}

/**
 * EUSAFE'S OWN SCREEN IS OPENED WITH NOTHING IN HAND (2026-12-27, docs/EUSAFE.md §14.54). Its door is open, as every
 * launcher needs it to be, and an app that names it outright can hand it whatever it likes. eusafe reads none of that; but
 * ANDROID keeps what started a screen for as long as the screen lives, and in its record of the recent apps: a
 * one-time-code link sent that way stood there, key and all. And asked for with "tell me the answer", the screen was
 * built in the ASKING app's task, under its name. Such a start is answered by a clean one, in a task of eusafe's own, and
 * what was built goes at once. (So does a link that an EARLIER eusafe left in that record: it starts this screen the next
 * time eusafe is opened from there.)
 */
internal object MainDoor {
    private val ACTIONS = setOf(null, "android.intent.action.MAIN", MainActivity.ACTION_SEARCH, MainActivity.ACTION_CODES)
    private val CATEGORIES = setOf("android.intent.category.LAUNCHER", "android.intent.category.INFO", "android.intent.category.DEFAULT")

    /** On plain values: only what a launcher, a shortcut or eusafe itself says, and nothing beside it that Android would write down. */
    fun clean(action: String?, data: Boolean, type: String?, clip: Boolean, identifier: String?, categories: Set<String>?, selector: Boolean): Boolean =
        action in ACTIONS && !data && type == null && !clip && identifier == null && !selector && categories.orEmpty().all { it in CATEGORIES }

    fun clean(i: Intent?): Boolean = i == null || clean(i.action, i.data != null, i.type, i.clipData != null, if (android.os.Build.VERSION.SDK_INT >= 29) i.identifier else null, i.categories, i.selector != null)

    enum class Answer { GO_ON, /** this one ends, a clean one is started */ ANEW, /** this one ends, and nothing is started */ END }

    private var at = Long.MIN_VALUE
    /**
     * ONLY A CLEAN START AT THE ROOT OF ITS OWN TASK EVER GOES ON (2026-12-27, the tenth read's finding 1). In another app's task eusafe's
     * real screen stood where that app may lay a see-through one over it. Until this read the second such start within five seconds
     * went on there, so that there would be no ring; now it ends and starts nothing, which is no ring either.
     */
    @Synchronized fun answer(clean: Boolean, root: Boolean, now: Long): Answer = when {
        clean && root -> Answer.GO_ON
        root -> Answer.ANEW   // (the clean one that follows is clean: once each)
        at == Long.MIN_VALUE || now - at !in 0..5_000 -> { at = now; Answer.ANEW }
        else -> Answer.END
    }
}

/**
 * THE CODE DOOR'S RULE, on plain values (2026-12-24, docs/EUSAFE.md §14.46). The manifest names one scheme, "otpauth";
 * but an app that names eusafe's screen outright is held to no filter, and until this date anything whose scheme
 * BEGAN with "otpauth" was read: an "otpauth-migration:" export of any length, whose names then stood in eusafe's
 * own warning after the unlock. Now: a VIEW of exactly "otpauth", no longer than a code link is.
 */
internal object CodeDoor {
    /** The link that came, in this process's memory alone, until eusafe's screen shows ([CodeActivity]), and no longer than [KEPT_MS]. */
    private var waiting: Pair<String, String>? = null
    private var since = 0L
    @Synchronized fun leave(text: String, from: String, now: Long) { waiting = text to from; since = now }
    @Synchronized fun take(now: Long): Pair<String, String>? = waiting?.takeIf { now - since in 0..KEPT_MS }.also { waiting = null }

    /** eusafe's screen comes right after the link; one that never came (Android ended it on the way) leaves nothing for a later day. */
    const val KEPT_MS = 60_000L

    /** No one-time-code link is near this long (a key, a name, an issuer). */
    const val MAX = 2_000

    fun takes(action: String?, scheme: String?, length: Int): Boolean =
        action == "android.intent.action.VIEW" && scheme.equals("otpauth", ignoreCase = true) && length in 1..MAX

    /** Who handed the link over, as the screens say it after "handed to eusafe by": the app's id where Android says it, else only that it came from outside. */
    fun from(sender: String?, own: String): String = when {
        sender.isNullOrBlank() || sender == own -> "a link from another app or a page (Android does not say which)"
        else -> "a link from the app " + com.eumeter.keys.core.Shown.name(sender, 80)
    }

    /** The scanner app that answered, as the screens say it: its name (cleaned) and its id; where several apps could answer, only that it was one of them. */
    fun scanner(app: Pair<String?, String>?): String =
        if (app == null) "a scanner app on this phone (Android does not say which one answered)"
        else "the scanner app \"" + com.eumeter.keys.core.Shown.name(app.first).ifBlank { "(no name)" } + "\" (" + com.eumeter.keys.core.Shown.name(app.second, 80) + ")"
}
