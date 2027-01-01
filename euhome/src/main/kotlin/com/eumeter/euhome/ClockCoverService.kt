package com.eumeter.euhome

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

/**
 * COVERS THE SYSTEM'S CLOCK IN OTHER APPS while eumeter hides the clock
 * "and in other apps" (docs/ROUTINES.md §11.4; Jim, 2026-11-22, answer 15:
 * "euhome can get that permission for that yes, just ask users when it would
 * be of use and make clear what for letting other things that dont need it
 * work without it"). A THIRD, SEPARATE accessibility service: the person
 * switches it on by itself, and the lock and App blocking services keep
 * seeing nothing at all.
 *
 * WHY AN ACCESSIBILITY SERVICE: only its window type
 * (TYPE_ACCESSIBILITY_OVERLAY) may be drawn over the status bar, the shade
 * and the lock screen. "Display over other apps" windows are kept BELOW the
 * status bar by Android ("below critical system windows like the status
 * bar", WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY), so that
 * access would cover nothing here and is not asked for.
 *
 * WHAT IT IS TRUE TO, in code and not only in words:
 *  - WHILE NO HIDE IS ACTIVE it does nothing: it asks Android for no events
 *    and no windows (event types 0, no flags), draws nothing, runs no timer.
 *  - WHILE ONE IS, it is told only THAT the set of windows changed
 *    (TYPE_WINDOWS_CHANGED: no text, no app content travels with it), and
 *    looks only at the SYSTEM's own windows, never an app's. In those it
 *    reads each view's NAME (its resource id, the same for every phone of a
 *    kind) to find the ones named as a clock or a notification's time
 *    ([ClockCover.kind]; since 2026-12-21, because Samsung's names are not
 *    stock Android's), and of those two things: whether it shows, and where.
 *    Never any text, never anything else on screen. It is also told when the
 *    system bar's own shade scrolls (the kind of event only).
 *  - Nothing is logged, kept or sent. euhome has no internet permission.
 *  - The cover is not touchable: every touch goes to what is under it.
 *
 * NO FEEDBACK TYPE, as the other two services (lock_service.xml): with one,
 * Compose switches every app onto its slow accessibility path.
 *
 * WHAT IT CANNOT DO, said on euhome's page: the always-on display, the
 * a notification time the phone gives no name, a clock an app draws itself, and the
 * blink between the screen changing and the cover following it.
 */
class ClockCoverService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    /** A hide is active and this service is looking and drawing. */
    private var working = false
    private val shown = ArrayList<View>()
    private var shownBoxes: List<ClockCover.Box> = emptyList()
    private var shownColour = 0
    private var listening = false

    private val looks = ClockLooks()
    private val look = Runnable { looks.ran(SystemClock.uptimeMillis()); lookNow(); lookNext() }
    private val settleNow = Runnable { settleHere() }
    /** The system bar moves its clock without any window changing (a heads-up, the lock screen's clock sizes): looked at again, slowly, while the screen is on. */
    private val poll = object : Runnable {
        override fun run() {
            if (!working) return
            if (getSystemService(PowerManager::class.java)?.isInteractive != false) lookNow()
            main.postDelayed(this, POLL_MS)
        }
    }
    private val screen = object : BroadcastReceiver() {
        // the screen going dark brings the lock screen up; coming on shows it: looked at both times, so the cover is there first where it can be
        override fun onReceive(context: Context, intent: Intent) { lookSoon() }
    }

    override fun onServiceConnected() {
        instance = this
        settleHere()
        runCatching { ClockHiding.notify(this) }
        // bound again (a reboot, an update) with a cover still asked for: eumeter is asked whether that still holds
        if (ClockHiding.asked(this)) ClockHiding.confirm(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // the one event asked for, and only its kind is read
        if (!working || event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) lookSoon()
        // the shade scrolled (its notifications' times moved): only the kind and that it is the system bar's are read
        else if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED && event.packageName == ClockCover.SYSTEM_UI) lookSoon()
    }

    override fun onInterrupt() = Unit

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // turned, or light/dark changed: the old cover is in the wrong place or colour at once
        if (working) { clear(); lookSoon() }
    }

    override fun onUnbind(intent: Intent?): Boolean { gone(); return super.onUnbind(intent) }
    override fun onDestroy() { gone(); super.onDestroy() }

    private fun gone() {
        if (instance !== this) return
        instance = null
        stop()
        runCatching { ClockHiding.notify(applicationContext) }
    }

    /** Brought in line with whether a hide is active ([ClockHiding.active]). Main thread. */
    private fun settleHere() {
        main.removeCallbacks(settleNow)
        val now = System.currentTimeMillis()
        val want = ClockHiding.active(this, now)
        if (want && !working) start() else if (!want && working) stop()
        if (want) {
            lookSoon()
            // a routine's end: the cover goes on time, with nobody to say so
            ClockHiding.until(this).takeIf { it > now }?.let { main.postDelayed(settleNow, it - now + 200L) }
        } else runCatching { ClockHiding.notify(this) }
    }

    private fun start() {
        working = true
        ask(
            events = AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_VIEW_SCROLLED,
            flags = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS,
        )
        if (!listening) runCatching {
            registerReceiver(screen, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
            })
            listening = true
        }
        main.removeCallbacks(poll)
        main.postDelayed(poll, POLL_MS)
    }

    private fun stop() {
        working = false
        main.removeCallbacks(look); main.removeCallbacks(poll); main.removeCallbacks(settleNow)
        clear()
        if (listening) { runCatching { unregisterReceiver(screen) }; listening = false }
        // nothing asked of Android any more: no events, no windows
        ask(events = 0, flags = 0)
    }

    /** What Android is asked for: these event kinds and flags, and nothing else. */
    private fun ask(events: Int, flags: Int) {
        runCatching {
            val info = serviceInfo ?: return
            info.eventTypes = events
            info.flags = AccessibilityServiceInfo.DEFAULT or flags
            info.feedbackType = 0
            info.packageNames = null
            info.notificationTimeout = 0
            serviceInfo = info
        }
    }

    /**
     * At once, and again while the system's own animation runs ([ClockLooks]): a look already due is never put off by
     * the next change (the lock screen coming in is a burst of them, and each one put the cover off; T74, 2027-01-01).
     */
    private fun lookSoon() { looks.changed(SystemClock.uptimeMillis()); lookNext() }

    private fun lookNext() {
        main.removeCallbacks(look)
        if (!working) return
        looks.next(SystemClock.uptimeMillis())?.let { main.postDelayed(look, it) }
    }

    private fun lookNow() {
        if (!working) return
        if (!ClockHiding.active(this)) { settleHere(); return }
        val scr = screenNow() ?: return
        val wins = ArrayList<ClockCover.Win>()
        val found = ArrayList<ClockCover.Box>()
        var bar = false
        var lock = false
        val r = Rect()
        for (w in runCatching { windows }.getOrNull().orEmpty()) {
            // the system's own windows only: an app's window is never opened
            if (w.type != AccessibilityWindowInfo.TYPE_SYSTEM) continue
            w.getBoundsInScreen(r)
            // the status bar's own window (not the shade's or the lock screen's, which are the whole screen)
            val inBar = r.height() <= scr.barHeight * 2
            wins += ClockCover.Win(true, ClockCover.Box(r.left, r.top, r.right, r.bottom))
            val root = runCatching { w.root }.getOrNull() ?: continue
            /** The views of this system window with one of [ids], that show: where each is. Nothing else of them is read. */
            fun where(ids: List<String>): List<Pair<String, ClockCover.Box>> = ids.flatMap { id ->
                runCatching { root.findAccessibilityNodeInfosByViewId("${ClockCover.SYSTEM_UI}:id/$id") }.getOrNull().orEmpty()
                    .filter { it.isVisibleToUser }
                    .map { n -> n.getBoundsInScreen(r); id to ClockCover.Box(r.left, r.top, r.right, r.bottom) }
                    .filter { !it.second.empty }
            }
            // every view of this system window named as a clock or a time stamp (ClockCover.kind): its name and place only
            val named = ArrayList<Pair<ClockCover.Kind, ClockCover.Box>>()
            fun walk(n: android.view.accessibility.AccessibilityNodeInfo?, depth: Int) {
                if (n == null || depth > 40 || named.size > 60) return
                val k = ClockCover.kind(runCatching { n.viewIdResourceName }.getOrNull())
                if (k != null && n.isVisibleToUser) {
                    n.getBoundsInScreen(r)
                    val b = ClockCover.Box(r.left, r.top, r.right, r.bottom)
                    if (!b.empty && ClockCover.clockSized(b, scr)) named += k to b
                }
                for (i in 0 until n.childCount) walk(runCatching { n.getChild(i) }.getOrNull(), depth + 1)
            }
            walk(root, 0)
            val clocks = named.filter { it.first == ClockCover.Kind.CLOCK }.map { it.second }
            if (!inBar && clocks.isNotEmpty()) lock = true
            if (inBar && clocks.isNotEmpty()) {
                bar = true
                // IN THE STATUS BAR the cover runs on from the clock over the notification icons, and is kept
                // off the status icons (signal, battery): their places are asked for too, for that only
                val icons = where(ClockCover.ICON_IDS).map { it.second }
                val keep = if (icons.isEmpty()) emptyList() else where(ClockCover.KEEP_IDS).map { it.second }
                for (box in clocks) found += ClockCover.barCover(box, icons, keep, scr)
            } else found += clocks
            // the time stamps on notifications in the pulled-down shade and on the lock screen
            if (!inBar) found += named.filter { it.first == ClockCover.Kind.TIME }.map { it.second }
        }
        ClockHiding.sawClocks(this, bar, lock)
        val keyguard = runCatching { getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true }.getOrDefault(false)
        val boxes = ClockCover.place(scr, wins, found, ClockHiding.foundBar(this), keyguard, ClockHiding.hand(this))
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        // the bar's ground can't be read without reading the screen: dark over the lock screen and in dark mode, light otherwise
        draw(boxes, if (keyguard || night) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
    }

    private fun screenNow(): ClockCover.Screen? = runCatching {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val (w, h) = if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.let { it.width() to it.height() }
        else android.util.DisplayMetrics().also { @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(it) }.let { it.widthPixels to it.heightPixels }
        val density = resources.displayMetrics.density
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        val bar = if (id != 0) resources.getDimensionPixelSize(id) else (24 * density).toInt()
        ClockCover.Screen(w, h, bar.coerceAtLeast(1), density)
    }.getOrNull()

    private fun draw(boxes: List<ClockCover.Box>, colour: Int) {
        if (boxes == shownBoxes && colour == shownColour) return
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        while (shown.size > boxes.size) runCatching { wm.removeViewImmediate(shown.removeAt(shown.size - 1)) }
        boxes.forEachIndexed { i, b ->
            val ground = GradientDrawable().apply { setColor(colour); cornerRadius = minOf(b.height, b.width) / 3f }
            if (i < shown.size) { shown[i].background = ground; runCatching { wm.updateViewLayout(shown[i], params(b)) } }
            else {
                val v = View(this).apply { background = ground; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
                if (runCatching { wm.addView(v, params(b)) }.isSuccess) shown += v
            }
        }
        shownBoxes = if (shown.size == boxes.size) boxes else emptyList()
        shownColour = colour
    }

    /** The cover's window: over the system bar, exactly [b] on the screen, taking no touch and no focus. */
    private fun params(b: ClockCover.Box) = WindowManager.LayoutParams(
        b.width, b.height, b.left, b.top,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        title = "euhome clock cover"
        windowAnimations = 0
        layoutInDisplayCutoutMode =
            if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        // measured from the screen's own corner, not from inside the bars
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
    }

    private fun clear() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        shown.forEach { v -> runCatching { wm.removeViewImmediate(v) } }
        shown.clear()
        shownBoxes = emptyList()
    }

    companion object {
        /** While a hide is active and the screen is on: how often the clock's place is asked again with no window change. */
        const val POLL_MS = 2_000L

        @Volatile var instance: ClockCoverService? = null
            private set

        /** From anywhere (eumeter's word, the notification, the page): the running service looks at what holds now. */
        fun settle() { instance?.let { s -> s.main.post(s.settleNow) } }

        /** Is it switched on under Accessibility? (The string eumeter reads too: Euhome.clockCoverOn.) */
        fun enabled(context: Context): Boolean = runCatching {
            val me = "${context.packageName}/${ClockCoverService::class.java.name}"
            val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            list.split(':').any { it.equals(me, ignoreCase = true) }
        }.getOrDefault(false)

        /** On must mean working (BlockWords): switched on in Android's settings AND connected here. */
        /** "Turn everything off" (OffPlan): switches itself off in Android's settings; false when not connected. */
        fun switchOff(): Boolean = instance?.let { runCatching { it.disableSelf() }.isSuccess } ?: false

        fun state(context: Context): BlockWords.Service = BlockWords.service(enabled(context), instance != null, BlockService.processAgeMs())
    }
}
