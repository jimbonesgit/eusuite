package com.eumeter.euweather.desktop

import com.eumeter.desk.TrayMark
import com.eumeter.euweather.core.Sky
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File

/**
 * The tray icon's sky (2026-12-03): every sky, by day and by night, drawn
 * from the app's own sky parts and made bitone at the bar's sizes — each
 * pixel the tone or transparent, and something there. The sizes are laid
 * out on a dark and a light bar in build/preview/tray-sky.png to be looked at.
 */
class SkyIconTest {
    @Test fun everySkyIsBitoneAtEveryTraySize() {
        for (sky in Sky.entries) for (night in listOf(false, true)) {
            val img = SkyIcon.image(sky, night)
            for (size in TrayMark.SIZES) for (white in listOf(true, false)) {
                val b = TrayMark.bitone(img, size, white)
                val tone = if (white) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
                var shown = 0
                for (y in 0 until size) for (x in 0 until size) {
                    val p = b.getRGB(x, y)
                    assertTrue("$sky night=$night $size: only the tone or nothing", p == tone || p ushr 24 == 0)
                    if (p == tone) shown++
                }
                assertTrue("$sky night=$night $size: something drawn", shown > 0)
            }
        }
    }

    @Test fun drawnForALook() {
        val skies = Sky.entries.filter { it != Sky.UNKNOWN }.flatMap { s -> if (s == Sky.CLEAR || s == Sky.PARTLY) listOf(s to false, s to true) else listOf(s to false) }
        val cell = 40
        val sheet = BufferedImage(cell * skies.size, cell * 4, BufferedImage.TYPE_INT_ARGB)
        val g = sheet.createGraphics()
        // rows: 22 px and 16 px on a dark bar, then on a light bar
        for ((row, look) in listOf(22 to true, 16 to true, 22 to false, 16 to false).withIndex()) {
            g.color = if (look.second) java.awt.Color(0x1d, 0x1d, 0x1d) else java.awt.Color(0xf2, 0xf2, 0xf2)
            g.fillRect(0, row * cell, sheet.width, cell)
            for ((i, sn) in skies.withIndex()) {
                val b = TrayMark.bitone(SkyIcon.image(sn.first, sn.second), look.first, look.second)
                g.drawImage(b, i * cell + (cell - look.first) / 2, row * cell + (cell - look.first) / 2, null)
            }
        }
        g.dispose()
        val out = File("build/preview/tray-sky.png").apply { parentFile.mkdirs() }
        javax.imageio.ImageIO.write(sheet, "png", out)
        assertTrue(out.length() > 0)
    }
}
