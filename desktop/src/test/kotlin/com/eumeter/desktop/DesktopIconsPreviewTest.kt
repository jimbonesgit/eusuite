package com.eumeter.desktop

import androidx.compose.ui.graphics.asSkiaBitmap
import com.eumeter.desktop.ui.DesktopApps
import com.eumeter.desktop.ui.DesktopIcons
import org.junit.Test
import java.io.File

/** Renders this machine's own program icons as widget tiles into a folder
 *  named by -Deumeter.iconPreviewDir (skipped when unset): a look, not an assertion. */
class DesktopIconsPreviewTest {
    @Test fun renderAFew() {
        val dir = File(System.getProperty("eumeter.iconPreviewDir")?.takeIf { it.isNotBlank() } ?: "build/icon-preview")
        dir.mkdirs()
        val wanted = listOf("signal", "whatsapp", "firefox", "spotify", "gnome-calculator", "org.gnome.Nautilus")
        val apps = DesktopApps.list()
        wanted.forEach { w ->
            val app = apps.firstOrNull { it.id.contains(w, ignoreCase = true) || it.name.contains(w, ignoreCase = true) } ?: return@forEach
            val bmp = DesktopIcons.load(app.icon) ?: run { File(dir, "$w.missing").writeText(app.icon ?: "no icon"); return@forEach }
            val data = org.jetbrains.skia.Image.makeFromBitmap(bmp.asSkiaBitmap()).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)
            File(dir, "$w.png").writeBytes(data!!.bytes)
        }
    }
}
