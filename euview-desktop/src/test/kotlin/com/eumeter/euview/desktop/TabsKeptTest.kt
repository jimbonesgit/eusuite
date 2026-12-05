package com.eumeter.euview.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.ui.files.FileCommands
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A TAB COMES BACK AS IT WAS LEFT (Jim, 2026-11-27: "jumping between tabs … jumps between scroll levels"): the
 * real strip and tabs (Main.kt Tabs), two text files, the first paged down, the second brought up and the first
 * again — the first must be drawn exactly as it was left, from its first frame back.
 */
class TabsKeptTest {
    @Test fun `a tab switched away from and back keeps its place`() {
        val tmp: File = Files.createTempDirectory("euview-tabs").toFile()
        val a = Win(201); val b = Win(202)
        assertTrue(a.show(File(tmp, "a.txt").apply { writeText((1..400).joinToString("\n") { "line $it of the first file" }) }))
        assertTrue(b.show(File(tmp, "b.txt").apply { writeText((1..400).joinToString("\n") { "line $it of the second file" }) }))
        Session.windows.clear(); Session.windows += a; Session.windows += b
        var shown by mutableStateOf(a)
        val scene = ImageComposeScene(width = 1000, height = 700, density = Density(1f)) {
            com.eumeter.look.EuFamily(dark = true) { Tabs(shown) }
        }
        val t0 = System.currentTimeMillis()
        fun frame(): org.jetbrains.skia.Image {
            var img: org.jetbrains.skia.Image? = null
            java.awt.EventQueue.invokeAndWait { img = scene.render((System.currentTimeMillis() - t0) * 1_000_000L) }
            return img!!
        }
        fun frames(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { frame().close(); Thread.sleep(8) } }
        /** The page, below the strip (whose titles do not move). */
        fun body(name: String): IntArray {
            val img = frame()
            File("build/tabskept").apply { mkdirs() }.resolve("$name.png").writeBytes(img.encodeToData()!!.bytes)
            val bmp = org.jetbrains.skia.Bitmap.makeFromImage(img)
            val out = IntArray(bmp.width * (bmp.height - 60)); var n = 0
            for (y in 60 until bmp.height) for (x in 0 until bmp.width) out[n++] = bmp.getColor(x, y)
            img.close(); return out
        }
        try {
            frames(800)
            val top = body("0-top")
            repeat(3) { java.awt.EventQueue.invokeAndWait { a.commands.run(FileCommands.PAGE_DOWN) }; frames(250) }
            frames(600)
            val left = body("1-left")
            assertTrue("the file did not scroll (the control)", !top.contentEquals(left))
            shown = b; frames(600); body("2-other")
            shown = a
            val first = body("3-first-frame-back")
            frames(600)
            val back = body("4-back")
            assertTrue("the tab came back changed: " + left.indices.count { left[it] != back[it] } + " pixels", left.contentEquals(back))
            assertTrue("its first frame back was not as left: " + left.indices.count { left[it] != first[it] } + " pixels", left.contentEquals(first))
        } finally { scene.close(); Session.windows.clear() }
    }
}
