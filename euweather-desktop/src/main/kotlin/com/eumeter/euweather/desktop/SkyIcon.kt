package com.eumeter.euweather.desktop

import com.eumeter.euweather.core.Sky
import com.eumeter.euweather.core.SkyPart
import com.eumeter.euweather.core.skyParts
import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage

/**
 * THE SKY FOR THE TRAY ICON: the app's own sky mark ([skyParts], the one place
 * its shape is decided — the page and the widgets draw the same parts) drawn
 * in white on nothing, large, for TrayMark to make bitone at the bar's sizes.
 * One tone only: every part is the silhouette (no colours to lose, no dark
 * knockouts to read as an outline).
 */
object SkyIcon {
    /** The side drawn at; TrayMark takes it down to each size the bar may use. */
    const val SIDE = 256

    fun image(sky: Sky, night: Boolean, side: Int = SIDE): BufferedImage {
        val img = BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.color = Color.WHITE
            val u = side.toDouble()
            fun disc(cx: Float, cy: Float, r: Float) = Ellipse2D.Double((cx - r) * u, (cy - r) * u, 2.0 * r * u, 2.0 * r * u)
            for (p in skyParts(sky, night)) when (p) {
                is SkyPart.Disc -> if (p.stroke > 0f) { g.stroke = BasicStroke((p.stroke * u).toFloat()); g.draw(disc(p.cx, p.cy, p.r)) } else g.fill(disc(p.cx, p.cy, p.r))
                is SkyPart.Bar -> { g.stroke = BasicStroke((p.width * u).toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(Line2D.Double(p.x0 * u, p.y0 * u, p.x1 * u, p.y1 * u)) }
                is SkyPart.Block -> g.fill(Rectangle2D.Double(p.x * u, p.y * u, p.w * u, p.h * u))
                is SkyPart.Crescent -> g.fill(Area(disc(p.cx, p.cy, p.r)).apply { subtract(Area(disc(p.biteX, p.biteY, p.biteR))) })
                is SkyPart.Shape -> g.fill(Path2D.Double().apply {
                    for (k in p.points.indices step 2) if (k == 0) moveTo(p.points[0] * u, p.points[1] * u) else lineTo(p.points[k] * u, p.points[k + 1] * u)
                    closePath()
                })
            }
        } finally {
            g.dispose()
        }
        return img
    }
}
