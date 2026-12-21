package com.eumeter.euhome

import com.eumeter.euhome.ClockCover.Box
import com.eumeter.euhome.ClockCover.ByHand
import com.eumeter.euhome.ClockCover.Screen
import com.eumeter.euhome.ClockCover.Side
import com.eumeter.euhome.ClockCover.Win
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hiding the clock in other apps (docs/ROUTINES.md §11.4): when anything is done at all, and where the cover goes. */
class ClockCoverTest {
    // a 1080 × 2400 phone, status bar 72 px, 3 px per dp
    private val scr = Screen(1080, 2400, 72, 3f)
    private val bar = Win(true, Box(0, 0, 1080, 72))
    private val nav = Win(true, Box(0, 2340, 1080, 2400))
    private val app = Win(false, Box(0, 0, 1080, 2400))
    private val shade = Win(true, Box(0, 0, 1080, 2400))
    private val barClock = Box(48, 9, 168, 63)

    @Test fun nothingIsDoneUnlessAHideIsAskedForAndNotLiftedAndNotOver() {
        assertFalse(ClockCover.active(asked = false, lifted = false, until = 0, now = 100))
        assertTrue(ClockCover.active(asked = true, lifted = false, until = 0, now = 100))
        // brought back from the notification: at once, whatever eumeter still says
        assertFalse(ClockCover.active(asked = true, lifted = true, until = 0, now = 100))
        // a routine's step ends by itself
        assertTrue(ClockCover.active(asked = true, lifted = false, until = 200, now = 199))
        assertFalse(ClockCover.active(asked = true, lifted = false, until = 200, now = 200))
    }

    @Test fun aFoundClockIsCoveredWhereItIsALittleWiderAndNothingElse() {
        val out = ClockCover.place(scr, listOf(bar, app, nav), listOf(barClock), everFound = true, keyguard = false, hand = ByHand())
        assertEquals(listOf(Box(36, 6, 180, 66)), out)
        // battery and signal, at the far end, are clear of it
        assertTrue(out.single().right < 1080 / 2)
    }

    @Test fun theCoverStaysOnTheScreen() {
        val out = ClockCover.covers(listOf(Box(0, 0, 100, 72), Box(1000, 0, 1080, 72)), scr)
        // (a pixel's worth below the bar is fine; off the screen's edges is not)
        assertEquals(listOf(Box(0, 0, 112, 75), Box(988, 0, 1080, 75)), out)
    }

    @Test fun aClockAndItsInnerViewAreOneCover() {
        val out = ClockCover.covers(listOf(Box(300, 500, 780, 900), Box(320, 520, 760, 880)), scr)
        assertEquals(1, out.size)
        assertEquals(Box(288, 497, 792, 903), out.single())
    }

    @Test fun aContainerThatOnlyCarriesTheNameIsNeverCovered() {
        // the whole screen, a full-width band, a block over a third of the height
        assertTrue(ClockCover.covers(listOf(Box(0, 0, 1080, 2400)), scr).isEmpty())
        assertTrue(ClockCover.covers(listOf(Box(0, 72, 1080, 600)), scr).isEmpty())
        assertTrue(ClockCover.covers(listOf(Box(200, 300, 800, 1300)), scr).isEmpty())
        // and it does not take a real clock down with it
        assertEquals(1, ClockCover.covers(listOf(Box(0, 0, 1080, 2400), barClock), scr).size)
        // an empty box is nothing
        assertTrue(ClockCover.covers(listOf(Box(10, 10, 10, 40)), scr).isEmpty())
    }

    @Test fun aLockScreensLargeClockIsCovered() {
        val large = Box(270, 500, 810, 1100)
        val out = ClockCover.place(scr, listOf(shade), listOf(large), everFound = true, keyguard = true, hand = ByHand())
        assertEquals(1, out.size)
        assertTrue(out.single().left <= large.left && out.single().right >= large.right)
    }

    @Test fun aPhoneThatNamesItsClockIsNeverCoveredByGuess() {
        // a full-screen video: the bar is gone, no clock is named, nothing is covered
        assertTrue(ClockCover.place(scr, listOf(app), emptyList(), everFound = true, keyguard = false, hand = ByHand()).isEmpty())
        // even with the bar there (the clock gave way to something else in it)
        assertTrue(ClockCover.place(scr, listOf(bar, app), emptyList(), everFound = true, keyguard = false, hand = ByHand()).isEmpty())
    }

    @Test fun byHandOnlyOverAStatusBarThatShows() {
        val hand = ByHand(Side.LEFT, 64, icons = false)
        // an app with the status bar: the left end, from the bar's own padding
        assertEquals(listOf(Box(24, 0, 216, 72)), ClockCover.place(scr, listOf(bar, app, nav), emptyList(), everFound = false, keyguard = false, hand = hand))
        // no status bar (full screen): nothing
        assertTrue(ClockCover.place(scr, listOf(app, nav), emptyList(), everFound = false, keyguard = false, hand = hand).isEmpty())
        // the shade pulled down, or the lock screen: the bar's clock isn't there
        assertTrue(ClockCover.place(scr, listOf(bar, shade), emptyList(), everFound = false, keyguard = false, hand = hand).isEmpty())
        assertTrue(ClockCover.place(scr, listOf(bar), emptyList(), everFound = false, keyguard = true, hand = hand).isEmpty())
    }

    @Test fun byHandSitsAtTheChosenEndAndInsideTheBar() {
        val b = bar.bounds
        assertEquals(Box(864, 0, 1056, 72), ClockCover.byHand(b, ByHand(Side.RIGHT, 64, icons = false), scr))
        assertEquals(Box(444, 0, 636, 72), ClockCover.byHand(b, ByHand(Side.MIDDLE, 64, icons = false), scr))
        // turned on its side: the bar is wider, the cover keeps its end
        val wide = Box(0, 0, 2400, 72)
        assertEquals(Box(2184, 0, 2376, 72), ClockCover.byHand(wide, ByHand(Side.RIGHT, 64, icons = false), Screen(2400, 1080, 72, 3f)))
        // never wider than allowed, never outside the bar
        val huge = ClockCover.byHand(b, ByHand(Side.LEFT, 900, icons = false), scr)
        assertEquals(ClockCover.MAX_WIDTH_DP * 3, huge.width)
        assertTrue(huge.left >= 0 && huge.right <= 1080)
    }

    // ── the notification icons beside the clock (Jim, 2026-11-22: "also dont want") ──

    private val iconArea = Box(180, 0, 700, 72)          // a stock bar: the icon area runs from the clock to the status icons
    private val statusIcons = Box(760, 0, 1040, 72)

    @Test fun theBarCoverRunsFromTheClockOverTheIconsAndStopsBeforeTheStatusIcons() {
        assertEquals(Box(48, 9, 700, 63), ClockCover.barCover(barClock, listOf(iconArea), listOf(statusIcons), scr))
        // an icon area that reaches under the status icons is cut back, with a gap
        val greedy = Box(180, 0, 1080, 72)
        val out = ClockCover.barCover(barClock, listOf(greedy), listOf(statusIcons), scr)
        assertEquals(Box(48, 9, 760 - 18, 63), out)
        // and through covers() it is one patch, still clear of signal and battery
        val drawn = ClockCover.covers(listOf(out), scr).single()
        assertTrue(drawn.right < statusIcons.left)
        assertTrue(drawn.left <= barClock.left && drawn.right >= barClock.right)
    }

    @Test fun aClockAtTheRightOrInTheMiddleIsTheSameCase() {
        // clock right, icons to its left, status icons at the far left
        val rightClock = Box(900, 9, 1020, 63)
        val leftStatus = Box(40, 0, 300, 72)
        assertEquals(Box(300 + 18, 9, 1020, 63), ClockCover.barCover(rightClock, listOf(Box(200, 0, 900, 72)), listOf(leftStatus), scr))
        // clock in the middle, icons left of it, status icons right of it: the right side is untouched
        val midClock = Box(480, 9, 600, 63)
        val out = ClockCover.barCover(midClock, listOf(Box(24, 0, 480, 72)), listOf(statusIcons), scr)
        assertEquals(Box(24, 9, 600, 63), out)
    }

    @Test fun withNoStatusIconsNamedTheCoverKeepsToTheClocksHalf() {
        val greedy = Box(180, 0, 1080, 72)
        assertEquals(Box(48, 9, 540, 63), ClockCover.barCover(barClock, listOf(greedy), emptyList(), scr))
        val rightClock = Box(900, 9, 1020, 63)
        assertEquals(Box(540, 9, 1020, 63), ClockCover.barCover(rightClock, listOf(Box(0, 0, 900, 72)), emptyList(), scr))
        // a centred clock: its start side only, never past the clock
        val midClock = Box(480, 9, 600, 63)
        assertEquals(Box(0, 9, 600, 63), ClockCover.barCover(midClock, listOf(Box(0, 0, 1080, 72)), emptyList(), scr))
    }

    @Test fun theClockAloneWhenTheIconAreaCannotBeTrusted() {
        // none named; one that is not a strip in the bar; a status icon lying over the clock itself
        assertEquals(barClock, ClockCover.barCover(barClock, emptyList(), listOf(statusIcons), scr))
        assertEquals(barClock, ClockCover.barCover(barClock, listOf(Box(0, 0, 1080, 2400)), listOf(statusIcons), scr))
        assertEquals(barClock, ClockCover.barCover(barClock, listOf(iconArea), listOf(Box(100, 0, 300, 72)), scr))
    }

    @Test fun byHandTheIconsBesideTheClockRunToTheMiddle() {
        val b = bar.bounds
        assertEquals(Box(24, 0, 540, 72), ClockCover.byHand(b, ByHand(Side.LEFT, 64, icons = true), scr))
        assertEquals(Box(540, 0, 1056, 72), ClockCover.byHand(b, ByHand(Side.RIGHT, 64, icons = true), scr))
        assertEquals(Box(24, 0, 636, 72), ClockCover.byHand(b, ByHand(Side.MIDDLE, 64, icons = true), scr))
    }

    @Test fun widerAndNarrowerStayWithinBounds() {
        var h = ByHand()
        repeat(40) { h = h.wider() }
        assertEquals(ClockCover.MAX_WIDTH_DP, h.widthDp)
        repeat(40) { h = h.narrower() }
        assertEquals(ClockCover.MIN_WIDTH_DP, h.widthDp)
        assertEquals(Side.LEFT, Side.of("nonsense"))
        assertEquals(Side.RIGHT, Side.of("right"))
    }

    @Test fun theStatusBarIsTheSystemsWindowAcrossTheTop() {
        assertEquals(bar.bounds, ClockCover.statusBar(listOf(app, nav, bar), scr))
        // an app's own window across the top is not it, nor the navigation bar, nor the whole-screen shade
        assertNull(ClockCover.statusBar(listOf(Win(false, Box(0, 0, 1080, 72)), nav, shade), scr))
        assertTrue(ClockCover.shadeOrLock(listOf(shade), scr))
        assertFalse(ClockCover.shadeOrLock(listOf(bar, nav, app), scr))
    }

    @Test fun theNotificationSaysWhatIsTrue() {
        assertNull(ClockCover.notice(active = false, service = BlockWords.Service.RUNNING))
        // refused: hiding stays on eumeter's own screens, and euhome says nothing
        assertNull(ClockCover.notice(active = true, service = BlockWords.Service.OFF))
        assertEquals("Clock hidden in other apps", ClockCover.notice(true, BlockWords.Service.RUNNING)!!.first)
        assertEquals("Not hiding the clock in other apps", ClockCover.notice(true, BlockWords.Service.STALLED)!!.first)
        assertNull(ClockCover.foundLine(looked = false, bar = false, lock = false))
        assertTrue(ClockCover.foundLine(looked = true, bar = false, lock = false)!!.contains("place"))
    }

    @Test fun namesOfClocksOnAnyPhone() {
        // stock Android
        assertEquals(ClockCover.Kind.CLOCK, ClockCover.kind("com.android.systemui:id/clock"))
        assertEquals(ClockCover.Kind.CLOCK, ClockCover.kind("com.android.systemui:id/lockscreen_clock_view_large"))
        // a maker's own names (Samsung-like): found by "clock" in the name
        assertEquals(ClockCover.Kind.CLOCK, ClockCover.kind("com.android.systemui:id/keyguard_clock_view"))
        assertEquals(ClockCover.Kind.CLOCK, ClockCover.kind("com.android.systemui:id/qs_header_clock"))
        assertEquals(ClockCover.Kind.CLOCK, ClockCover.kind("com.android.systemui:id/left_clock"))
        // a notification's time stamp
        assertEquals(ClockCover.Kind.TIME, ClockCover.kind("android:id/time"))
        assertEquals(ClockCover.Kind.TIME, ClockCover.kind("com.android.systemui:id/notification_time"))
        // neighbours that are no time of day
        assertNull(ClockCover.kind("com.android.systemui:id/clock_alarm_icon"))
        assertNull(ClockCover.kind("com.android.systemui:id/next_alarm_clock"))
        assertNull(ClockCover.kind("com.android.systemui:id/screen_time"))
        assertNull(ClockCover.kind("com.android.systemui:id/battery"))
        assertNull(ClockCover.kind(null))
        assertNull(ClockCover.kind("clock"))
    }
}
