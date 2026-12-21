package com.eumeter.euhome

/**
 * WHERE THE COVER GOES, AND WHEN ANYTHING IS DONE AT ALL: the plain logic of
 * hiding the clock in other apps (docs/ROUTINES.md §11.4; Jim, 2026-11-22,
 * answer 15). No Android here, so it is tested (ClockCoverTest); the service
 * that looks and draws is [ClockCoverService].
 *
 * The clock is FOUND, not guessed: Android's own system bar is asked where
 * its views named "clock" are, and only their place on screen is read. A
 * phone whose system bar doesn't answer gets a cover placed BY HAND instead
 * ([ByHand], set on euhome's page), and only over a status bar that is
 * really showing.
 */
object ClockCover {
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
        val empty: Boolean get() = width <= 0 || height <= 0
        fun touches(o: Box): Boolean = left <= o.right && o.left <= right && top <= o.bottom && o.top <= bottom
        fun with(o: Box): Box = Box(minOf(left, o.left), minOf(top, o.top), maxOf(right, o.right), maxOf(bottom, o.bottom))
    }

    /** The whole display in pixels, the status bar's height, and pixels per dp. */
    data class Screen(val width: Int, val height: Int, val barHeight: Int, val density: Float) {
        fun px(dp: Int): Int = (dp * density + 0.5f).toInt()
    }

    /** One window as Android lists it: whether it is the system's own, and where it is. Nothing of what it shows. */
    data class Win(val system: Boolean, val bounds: Box)

    enum class Side(val key: String, val word: String) {
        LEFT("left", "Left"), MIDDLE("middle", "Middle"), RIGHT("right", "Right");
        companion object { fun of(key: String?): Side = entries.firstOrNull { it.key == key } ?: LEFT }
    }

    /** The cover's place when the phone doesn't say where its clock is: which end of the status bar, and how wide. */
    data class ByHand(
        val side: Side = Side.LEFT,
        val widthDp: Int = DEFAULT_WIDTH_DP,
        /** "…and the icons beside it": the cover runs on from the clock over the notification icons, to the middle of the bar. */
        val icons: Boolean = true,
    ) {
        fun wider(): ByHand = copy(widthDp = (widthDp + STEP_DP).coerceAtMost(MAX_WIDTH_DP))
        fun narrower(): ByHand = copy(widthDp = (widthDp - STEP_DP).coerceAtLeast(MIN_WIDTH_DP))
    }

    const val SYSTEM_UI = "com.android.systemui"
    /** The status bar's clock, and the pulled-down shade's (both carry this name in Android's own system bar). */
    val BAR_IDS = listOf("clock")
    /** The lock screen's clock, by the names Android's system bar has given it over its versions. */
    val LOCK_IDS = listOf("lockscreen_clock_view", "lockscreen_clock_view_large", "animatable_clock_view", "animatable_clock_view_large")

    /**
     * WHAT A VIEW'S NAME SAYS IT IS (2026-12-21, Jim: "when clock hidden still shows on lock screen, still shows in
     * notif area"). The names above are stock Android's; a phone maker's system bar (Samsung's One UI on his Galaxy
     * A54) names its lock-screen and shade clocks its own way, so the exact lists found nothing there. Every view of
     * the SYSTEM's windows is now asked its name (only the name and its place, never its text), and this decides:
     * [Kind.CLOCK] for any name with "clock" in it but for the clock's neighbours (an alarm's icon, the next alarm),
     * [Kind.TIME] for a notification's time stamp ("android:id/time", a maker's "…_time"), else null.
     * [full] is Android's resource name, "package:id/entry".
     */
    enum class Kind { CLOCK, TIME }

    fun kind(full: String?): Kind? {
        if (full.isNullOrEmpty()) return null
        val entry = full.substringAfter(":id/", "").lowercase()
        if (entry.isEmpty()) return null
        if ("clock" in entry) return if (NOT_CLOCK.any { it in entry }) null else Kind.CLOCK
        if (entry == "time" || entry.endsWith("_time") || entry == "time_view" || entry == "header_time") {
            return if (NOT_TIME.any { it in entry }) null else Kind.TIME
        }
        return null
    }

    /** Neighbours of a clock that carry its name but show no time of day (an icon, the next alarm) or hold the whole lock screen's middle. */
    private val NOT_CLOCK = listOf("icon", "alarm", "stopwatch", "timer", "plugin_frame")
    /** Times that are not a time of day (screen time, a call's length). */
    private val NOT_TIME = listOf("screen", "duration", "elapsed", "remain", "left")

    /**
     * The notification icons' own area in the status bar (Jim, 2026-11-22:
     * "notification icons from other apps also dont want, just in bell"), by
     * the names Android's system bar gives it. Only its place is read.
     */
    val ICON_IDS = listOf("notification_icon_area", "notificationIcons", "notification_icon_area_inner")
    /** What must STAY visible: the status icons (signal, Wi-Fi, battery) at the bar's other end. Found so the cover can be kept off them. */
    val KEEP_IDS = listOf("system_icons", "statusIcons", "battery", "system_icon_area")

    const val DEFAULT_WIDTH_DP = 64
    const val MIN_WIDTH_DP = 40
    const val MAX_WIDTH_DP = 160
    const val STEP_DP = 8
    /** By hand, the cover starts this far in from the bar's end: where a stock status bar's own padding ends. */
    const val EDGE_DP = 8

    /**
     * IS ANYTHING DONE AT ALL. Only while eumeter asks for the clock to be
     * covered in other apps ([asked]), the person has not brought it back
     * from euhome's notification ([lifted]), and a set end ([until], 0 =
     * none) has not passed. Otherwise the service asks Android for nothing
     * and draws nothing.
     */
    fun active(asked: Boolean, lifted: Boolean, until: Long, now: Long): Boolean =
        asked && !lifted && (until <= 0L || now < until)

    /**
     * The covers for the clocks [found] on screen: a little wider than each
     * (digits change width), kept on the screen, overlapping ones joined.
     * A box too big to be a clock is NOT covered: some phones give the name
     * to a whole container, and a cover must never take the screen.
     */
    fun covers(found: List<Box>, screen: Screen): List<Box> {
        val padX = screen.px(4)
        val padY = screen.px(1)
        val sane = found.asSequence()
            .filter { !it.empty }
            .filter { clockSized(it, screen) }
            .map { Box((it.left - padX).coerceAtLeast(0), (it.top - padY).coerceAtLeast(0), (it.right + padX).coerceAtMost(screen.width), (it.bottom + padY).coerceAtMost(screen.height)) }
            .filter { !it.empty }
            .toMutableList()
        // join what overlaps (a clock and its own inner view, both named)
        var joined = true
        while (joined) {
            joined = false
            loop@ for (i in sane.indices) for (j in i + 1 until sane.size) if (sane[i].touches(sane[j])) {
                val u = sane[i].with(sane[j])
                sane.removeAt(j); sane[i] = u; joined = true
                break@loop
            }
        }
        return sane.filter { clockSized(it, screen) }
    }

    /**
     * THE STATUS BAR'S ONE COVER: from the [clock] across the notification
     * [icons] beside it, and never over what is to [keep] (signal, Wi-Fi,
     * battery). The clock is always inside it. Left, centre and right clocks
     * are the same case: the cover grows from the clock towards wherever the
     * icon area is, and is cut back from the side a status icon stands on.
     *
     * When the phone names no status icons to keep clear of, the cover is
     * held to the clock's own half of the bar (a centred clock: the clock
     * and what lies to its start side, no further). An icon area that is
     * not a strip in the bar (taller than two bars) is ignored.
     */
    fun barCover(clock: Box, icons: List<Box>, keep: List<Box>, screen: Screen): Box {
        val band = icons.filter { !it.empty && it.height <= screen.barHeight * 2 && it.top < clock.bottom && it.bottom > clock.top }
        if (band.isEmpty()) return clock
        var left = minOf(clock.left, band.minOf { it.left })
        var right = maxOf(clock.right, band.maxOf { it.right })
        val gap = screen.px(6)
        val guards = keep.filter { !it.empty && it.top < clock.bottom && it.bottom > clock.top }
        if (guards.isNotEmpty()) {
            for (k in guards) {
                if (k.right <= left || k.left >= right) continue
                // a status icon inside the stretch: the cover stops short of it, on the side away from the clock
                if (k.left >= clock.right) right = minOf(right, k.left - gap)
                else if (k.right <= clock.left) left = maxOf(left, k.right + gap)
                else return clock   // it overlaps the clock itself: nothing can be told apart, the clock alone
            }
        } else {
            val mid = screen.width / 2
            val centre = (clock.left + clock.right) / 2
            when {
                centre < screen.width * 2 / 5 -> right = minOf(right, maxOf(clock.right, mid))
                centre > screen.width * 3 / 5 -> left = maxOf(left, minOf(clock.left, mid))
                else -> right = clock.right
            }
        }
        left = minOf(left, clock.left); right = maxOf(right, clock.right)
        return Box(left, clock.top, right, clock.bottom)
    }

    /** Small enough to be a clock: at most a third of the screen's height and a fifth of its area, and never a full-width band taller than the bar. */
    fun clockSized(b: Box, screen: Screen): Boolean {
        if (b.height > screen.height * 35 / 100) return false
        if (b.width.toLong() * b.height > screen.width.toLong() * screen.height / 5) return false
        if (b.width >= screen.width * 9 / 10 && b.height > screen.barHeight * 2) return false
        return true
    }

    /** The status bar's own window among [windows]: the system's, across the top, about as tall as a status bar. Null = no status bar is showing. */
    fun statusBar(windows: List<Win>, screen: Screen): Box? = windows.firstOrNull {
        it.system && it.bounds.top <= 0 && it.bounds.left <= 0 && it.bounds.right >= screen.width &&
            it.bounds.height in 1..(screen.barHeight * 2).coerceAtLeast(1)
    }?.bounds

    /** A system window over the whole screen: the pulled-down shade, or the lock screen. */
    fun shadeOrLock(windows: List<Win>, screen: Screen): Boolean = windows.any {
        it.system && it.bounds.width >= screen.width * 9 / 10 && it.bounds.height >= screen.height * 8 / 10
    }

    /** The cover placed by hand in the status bar [bar]. */
    fun byHand(bar: Box, hand: ByHand, screen: Screen): Box {
        val w = screen.px(hand.widthDp.coerceIn(MIN_WIDTH_DP, MAX_WIDTH_DP)).coerceAtMost(bar.width)
        val edge = screen.px(EDGE_DP)
        val left = when (hand.side) {
            Side.LEFT -> bar.left + edge
            Side.RIGHT -> bar.right - edge - w
            Side.MIDDLE -> bar.left + (bar.width - w) / 2
        }.coerceIn(bar.left, (bar.right - w).coerceAtLeast(bar.left))
        val clock = Box(left, bar.top, left + w, bar.bottom)
        if (!hand.icons) return clock
        // "…and the icons beside it": on from the clock to the middle of the bar (a middle clock: from the start edge to the clock)
        val mid = bar.left + bar.width / 2
        return when (hand.side) {
            Side.LEFT -> clock.copy(right = maxOf(clock.right, mid))
            Side.RIGHT -> clock.copy(left = minOf(clock.left, mid))
            Side.MIDDLE -> clock.copy(left = bar.left + edge)
        }
    }

    /**
     * WHAT IS COVERED RIGHT NOW. [found]: the clocks the system bar named,
     * visible ones only. [everFound]: this phone has named its clock before,
     * so "none now" means none is showing (a full-screen video, a game) and
     * nothing is covered. Only a phone that has never named one is covered
     * by hand, and then only where a status bar shows, with no shade or lock
     * screen over it (its clock isn't in the bar there).
     */
    fun place(screen: Screen, windows: List<Win>, found: List<Box>, everFound: Boolean, keyguard: Boolean, hand: ByHand): List<Box> {
        val seen = covers(found, screen)
        if (seen.isNotEmpty()) return seen
        if (everFound || keyguard || shadeOrLock(windows, screen)) return emptyList()
        val bar = statusBar(windows, screen) ?: return emptyList()
        return listOf(byHand(bar, hand, screen))
    }

    // ── The words (euhome's page and notification read the same ones) ─────

    /** What the page says the service has found on this phone. [looked]: it has looked at least once. */
    fun foundLine(looked: Boolean, bar: Boolean, lock: Boolean): String? = when {
        !looked -> null
        bar && lock -> "This phone says where its clock is, in the status bar and on the lock screen: the cover follows it, and runs over the notification icons beside the clock."
        bar -> "This phone says where its status-bar clock is: the cover follows it, and runs over the notification icons beside it. It has not named a lock-screen clock so far, so that one isn't covered (it is looked for each time the lock screen shows)."
        lock -> "This phone has named its lock-screen clock, but not the status bar's: that one is covered where you place it below."
        else -> "This phone hasn't said where its clock is, so the cover sits where you place it below, over the status bar only. The lock screen's clock isn't covered."
    }

    /** The notification while eumeter asks: title and text, or null when none is due (nothing asked, brought back by hand, or the access is off). */
    fun notice(active: Boolean, service: BlockWords.Service): Pair<String, String>? = when {
        !active || service == BlockWords.Service.OFF -> null
        service == BlockWords.Service.STALLED -> "Not hiding the clock in other apps" to
            "“euhome · Hide the clock” is on in Android's settings but isn't running. Tap, then switch it off and on."
        else -> "Clock hidden in other apps" to "Battery and signal stay. “Show the clock” brings it back everywhere."
    }
}
