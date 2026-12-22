package com.eumeter.desk

import java.awt.Color
import java.awt.Frame
import java.awt.Graphics
import java.awt.Panel
import java.io.File

/**
 * A PLAIN WINDOW THAT DRAGS OUT THE FAMILY'S WAY, for `eu-desk/tests/drag_out_any_test.sh`: not eufiles and not
 * Compose, only [DragOut]. Its left half drags the file named, its right half drags words (and their HTML). It shows
 * that the one starter is what makes a drop land on a dense screen, whichever app uses it.
 *   DragOutProbeKt <a file>
 */
fun main(args: Array<String>) {
    val file = File(args[0])
    val f = Frame("eu drag probe")
    val p = object : Panel() {
        override fun paint(g: Graphics) {
            g.color = Color(0x2A, 0x22, 0x1C); g.fillRect(0, 0, width / 2, height)
            g.color = Color(0x1A, 0x16, 0x12); g.fillRect(width / 2, 0, width / 2, height)
            g.color = Color(0xEE, 0xE6, 0xDC); g.drawString("a file", 20, 30); g.drawString("words", width / 2 + 20, 30)
        }
    }
    DragOut.from(p, "euprobe") { e ->
        if (e.dragOrigin.x < p.width / 2) DragOut.files(listOf(file))
        else DragOut.text("Made up, A. (2026). A title of no book.", "Made up, A. (2026). <i>A title of no book</i>.")
    }
    f.add(p); f.setSize(600, 600); f.setLocation(0, 80)
    f.addWindowListener(object : java.awt.event.WindowAdapter() { override fun windowClosing(e: java.awt.event.WindowEvent) { System.exit(0) } })
    f.isVisible = true
}
