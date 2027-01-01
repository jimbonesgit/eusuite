package com.eumeter.desk

import java.awt.GraphicsEnvironment
import java.awt.Insets
import java.awt.Point
import java.awt.Rectangle
import java.awt.Toolkit
import kotlin.math.roundToInt

/**
 * WHERE A POP-OUT FROM THE TRAY STANDS (euweather's graph panel today; the
 * next family app's the same way): on the screen its icon is on, under the
 * bar, inside what a window may use there — or where the person dragged it
 * to, while that spot is still on a screen.
 *
 * Why this is not `GraphicsEnvironment.maximumWindowBounds` (what
 * euweather's panel asked until 2026-12-04; Jim, with two screens: "it
 * popped out on opposite screen display to where tray icon was"): that is
 * ONE screen, Java's first, whatever screen the icon was clicked on, and its
 * usable part is Java's own guess. Measured on his two screens that day
 * (GNOME 50 on Wayland, the programs on XWayland): Java said the screen WITH
 * the top bar had no bar, and gave the bar's 32 px to the screen WITHOUT one;
 * so the panel was asked for 8 px from the very top of the screen, under the
 * bar, and 16 px higher than a window may be there. Here the screen is the
 * one that holds the click, and its usable part is the window manager's own
 * word where it gives one per screen (X11.workAreas).
 *
 * Everything is in AWT's units (what `Window.bounds` and a tray click's
 * point are in). The choosing is plain arithmetic over rectangles handed in
 * ([at], [kept], [screensFrom]), so it is tested without a screen; only
 * [screens] asks the desktop.
 */
object PopPlace {
    /** One screen: [whole], and [work], the part of it a window may use (the bar and the dock left out). */
    data class Screen(val whole: Rectangle, val work: Rectangle, val primary: Boolean = false)

    /** Where a pop-out stands: its top-left corner, how high it may be from there, and the screen it is on. */
    data class Spot(val x: Int, val y: Int, val maxHeight: Int, val screen: Screen)

    /** The screen that holds [p]; a point on none (a gap between screens, a screen since gone): the nearest. */
    fun screenOf(p: Point, screens: List<Screen>): Screen? =
        screens.firstOrNull { it.whole.contains(p) } ?: screens.minByOrNull { far(p, it.whole) }

    private fun far(p: Point, r: Rectangle): Long {
        val dx = maxOf(r.x - p.x, 0, p.x - (r.x + r.width - 1)).toLong()
        val dy = maxOf(r.y - p.y, 0, p.y - (r.y + r.height - 1)).toLong()
        return dx * dx + dy * dy
    }

    /**
     * Opened from the tray: on the screen of [icon] (where the icon was clicked), centred under it and kept inside
     * that screen's usable part. No point (opened from the icon's menu): the screen where the icon was clicked
     * last ([lastIcon]), else the main screen (the desktop's bar is there), at the right, where trays are.
     */
    fun at(icon: Point?, lastIcon: Point?, screens: List<Screen>, width: Int, margin: Int = 8): Spot? {
        val s = (icon ?: lastIcon)?.let { screenOf(it, screens) } ?: screens.firstOrNull { it.primary } ?: screens.firstOrNull() ?: return null
        val left = s.work.x + margin
        val right = maxOf(left, s.work.x + s.work.width - width - margin)
        val x = if (icon == null) right else (icon.x - width / 2).coerceIn(left, right)
        return Spot(x, s.work.y + margin, (s.work.height - 2 * margin).coerceAtLeast(0), s)
    }

    /** Another window's place to drop down from: under ([x], [y]), ending there ([end]) or beginning there. */
    data class Edge(val x: Int, val y: Int, val end: Boolean)

    /**
     * Dropped down from [e] (eubrowser's button, a login box): on the screen that place is on, wholly inside its usable
     * part whatever [e] says, and moved up as far as it must be to have [minHeight].
     */
    fun under(e: Edge, width: Int, minHeight: Int, screens: List<Screen>, margin: Int = 8): Spot? {
        // (an end at the screen's very edge is this screen's, not the next one's)
        val s = screenOf(Point(if (e.end) e.x - 1 else e.x, e.y), screens) ?: return null
        val left = s.work.x + margin
        val bottom = s.work.y + s.work.height - margin
        val x = (if (e.end) e.x - width else e.x).coerceIn(left, maxOf(left, s.work.x + s.work.width - width - margin))
        val y = e.y.coerceIn(s.work.y, maxOf(s.work.y, bottom - minHeight))
        return Spot(x, y, (bottom - y).coerceAtLeast(0), s)
    }

    /**
     * Where the person put it ([corner]), if it can still stand there: its top ([width] × [head]) wholly inside one
     * screen's usable part. Moved up as far as it must be to have [minHeight] under it. Null: that spot is on no
     * screen now (a screen unplugged, another arrangement) — the pop-out opens from the tray again, and the spot
     * is not forgotten for when the screen is back.
     */
    fun kept(corner: Point, width: Int, head: Int, minHeight: Int, screens: List<Screen>, margin: Int = 8): Spot? {
        val top = Rectangle(corner.x, corner.y, width, head)
        val s = screens.firstOrNull { it.work.contains(top) } ?: return null
        val bottom = s.work.y + s.work.height - margin
        val y = minOf(corner.y, maxOf(s.work.y, bottom - minHeight))
        return Spot(corner.x, y, (bottom - y).coerceAtLeast(0), s)
    }

    /** What Java says of one screen: its bounds and its insets in AWT's units, and how many of X's pixels one unit is. */
    class Device(val bounds: Rectangle, val scale: Double, val insets: Insets, val main: Boolean)

    /**
     * The screens from what Java says ([devices]) and the window manager's usable part of each ([workAreas], X's
     * pixels; empty where it gives none). A screen's usable part is the manager's area lying on it. Without one:
     * Java's insets when there is one screen (they are right then), the whole screen when there are several
     * (Java's insets are then another screen's as often as not, see above).
     */
    fun screensFrom(devices: List<Device>, workAreas: List<Rectangle>): List<Screen> = devices.map { d ->
        val s = d.scale.takeIf { it > 0 } ?: 1.0
        val mine = workAreas
            .map { Rectangle((it.x / s).roundToInt(), (it.y / s).roundToInt(), (it.width / s).roundToInt(), (it.height / s).roundToInt()) }
            .filter { !it.isEmpty && d.bounds.contains(Point(it.x + it.width / 2, it.y + it.height / 2)) }
            .maxByOrNull { val i = it.intersection(d.bounds); if (i.isEmpty) 0L else i.width.toLong() * i.height }
            ?.intersection(d.bounds)?.takeIf { !it.isEmpty }
        val work = mine ?: if (devices.size == 1) Rectangle(
            d.bounds.x + d.insets.left, d.bounds.y + d.insets.top,
            d.bounds.width - d.insets.left - d.insets.right, d.bounds.height - d.insets.top - d.insets.bottom,
        ) else Rectangle(d.bounds)
        Screen(Rectangle(d.bounds), work, d.main)
    }

    /** The screens now. Empty where there is no screen to ask (a test, a headless run). */
    fun screens(): List<Screen> = runCatching {
        val ge = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val main = ge.defaultScreenDevice
        val devices = ge.screenDevices.map { d ->
            val c = d.defaultConfiguration
            Device(
                Rectangle(c.bounds), c.defaultTransform.scaleX,
                runCatching { Toolkit.getDefaultToolkit().getScreenInsets(c) }.getOrDefault(Insets(0, 0, 0, 0)), d == main,
            )
        }
        screensFrom(devices, runCatching { X11.workAreas() }.getOrDefault(emptyList()))
    }.getOrDefault(emptyList())
}
