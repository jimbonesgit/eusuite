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
        /** The page's rectangle in pixels, [host] being the inside of the host's window. */
        fun over(host: Rectangle, p: TabWire.Place, scale: Double): Rectangle {
            fun px(v: Int) = Math.round(v * scale).toInt()
            return Rectangle(host.x + px(p.left), host.y + px(p.top),
                (host.width - px(p.left) - px(p.right)).coerceAtLeast(1), (host.height - px(p.top) - px(p.bottom)).coerceAtLeast(1))
        }
    }
}
