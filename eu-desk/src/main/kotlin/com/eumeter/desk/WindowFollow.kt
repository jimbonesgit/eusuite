package com.eumeter.desk

import java.awt.Rectangle

/**
 * A PAGE'S WINDOW FOLLOWS ITS HOST'S (docs/SHARED_TABS.md, "follows"): the
 * owner keeps its own window over the page area of another program's window,
 * on the X server. It trails a little while the host is dragged; eushell does
 * it without. [lost] when the host's window is gone (closed or crashed).
 */
class WindowFollow(
    private val mine: Long,
    private val scale: Double,
    private val lost: () -> Unit,
) : AutoCloseable {
    @Volatile private var at: TabWire.Place? = null
    @Volatile private var closed = false
    private val watch = X11.watch()

    fun place(p: TabWire.Place) { at = p }

    fun start(): Boolean {
        val w = watch ?: return false
        Thread({
            var was: Rectangle? = null
            var missing = 0
            var movedAt = 0L
            while (!closed) {
                val p = at
                if (p != null && p.shown && p.window != 0L) {
                    val h = w.inside(p.window)
                    if (h == null) { if (++missing > 5) { if (!closed) lost(); break } }
                    else {
                        missing = 0
                        val r = over(h, p, scale)
                        if (r != was) { w.put(mine, r); was = r; movedAt = System.nanoTime() }
                    }
                } else was = null
                // quick while something moves, seldom while nothing does
                Thread.sleep(if (System.nanoTime() - movedAt < 1_500_000_000L) 8 else 40)
            }
            w.close()
        }, "eu-follow").apply { isDaemon = true }.start()
        return true
    }

    override fun close() { closed = true }

    companion object {
        /**
         * Where the page stands now, in AWT's units (pixels / [scale]); null when the host cannot be asked. Asked
         * BEFORE the page's window is shown, so that it is shown there: given only a default size, it was shown
         * at the window manager's place first and then moved over its host (docs/FIRST_FRAME_2026-12.md).
         */
        fun pageNow(p: TabWire.Place, scale: Double): Rectangle? {
            if (!p.shown || p.window == 0L || scale <= 0) return null
            val w = X11.watch() ?: return null
            return try {
                w.inside(p.window)?.let { h -> over(h, p, scale) }?.let { r ->
                    Rectangle(Math.round(r.x / scale).toInt(), Math.round(r.y / scale).toInt(), Math.max(1, Math.round(r.width / scale).toInt()), Math.max(1, Math.round(r.height / scale).toInt()))
                }
            } catch (_: Throwable) { null } finally { w.close() }
        }

        /** The scale AWT draws the default screen at (1 where it cannot say). */
        fun awtScale(): Double = runCatching { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.defaultTransform.scaleX }.getOrDefault(1.0)

        /** The page's rectangle in pixels, [host] being the inside of the host's window. */
        fun over(host: Rectangle, p: TabWire.Place, scale: Double): Rectangle {
            fun px(v: Int) = Math.round(v * scale).toInt()
            return Rectangle(host.x + px(p.left), host.y + px(p.top),
                (host.width - px(p.left) - px(p.right)).coerceAtLeast(1), (host.height - px(p.top) - px(p.bottom)).coerceAtLeast(1))
        }
    }
}
