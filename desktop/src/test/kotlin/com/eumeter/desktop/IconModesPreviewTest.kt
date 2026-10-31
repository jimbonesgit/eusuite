package com.eumeter.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.ui.DesktopApps
import com.eumeter.desktop.ui.DesktopIcons
import com.eumeter.ui.panel.rememberStyledIcon
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.widget.WidgetIconMode
import org.junit.Test
import java.io.File

/** The three icon modes on a plain panel and on a coloured one, as a sheet
 *  (-Deumeter.iconPreviewDir, else build/icon-preview/modes.png): a look, not an assertion. */
class IconModesPreviewTest {
    @Test fun renderModes() {
        val dir = File(System.getProperty("eumeter.iconPreviewDir")?.takeIf { it.isNotBlank() } ?: "build/icon-preview")
        dir.mkdirs()
        val wanted = listOf("eumeter", "signal", "whatsapp", "firefox", "spotify", "com.google.Chrome", "jetbrains-studio", "org.gnome.Nautilus")
        val apps = DesktopApps.list()
        val icons0 = wanted.mapNotNull { w ->
            apps.firstOrNull { it.id == w || it.id.contains(w, true) || it.name.contains(w, true) }?.let { app -> DesktopIcons.load(app.icon)?.let { it to com.eumeter.ui.widget.isEuFamily(app.id) } }
        }
        // The phone's launcher icon too — its foreground alone, as the phone
        // host draws the eu family inside eumeter.
        val phone = File("../app/src/main/res/mipmap-xxhdpi/ic_launcher.png").takeIf { it.isFile }?.let { DesktopIcons.load(it.absolutePath) }?.let { it to true }
        // Two MADE icons the way a phone hands them over: a white ground under
        // a launcher's soft-edged round mask (Drive, Play), and a plain white
        // square with a blue triangle — the white must go, the glyph stay.
        fun made(masked: Boolean): androidx.compose.ui.graphics.ImageBitmap? {
            val n = 96; val px = IntArray(n * n)
            for (y in 0 until n) for (x in 0 until n) {
                val dx = x - n / 2f + 0.5f; val dy = y - n / 2f + 0.5f
                val d = kotlin.math.sqrt(dx * dx + dy * dy)
                val a = if (!masked) 255 else ((n / 2f - d).coerceIn(0f, 1f) * 255).toInt()
                // The triangle's slanted edge is ANTI-ALIASED against the white,
                // as a real icon's would be: a band of blends the rim unmix must handle.
                val edge = (20 - kotlin.math.abs(dy) * 1.6f) - dx
                val cover = if (dy > -22 && dy < 22 && dx > -16) edge.coerceIn(0f, 1.5f) / 1.5f else 0f
                fun mix(c: Int, wv: Float) = (c * wv + 255 * (1 - wv) + 0.5f).toInt()
                val rgb = if (cover > 0f) (mix(0x1E, cover) shl 16) or (mix(0x88, cover) shl 8) or mix(0xE5, cover)
                          else if (masked && d < 30 && d > 26) 0x43A047 else 0xFFFFFF
                px[y * n + x] = (a shl 24) or rgb
            }
            return com.eumeter.desktop.ui.DesktopArgbImage(px, n, n)
        }
        // (made(true) stands for a PHONE icon, cut to a round mask: judged as masked.)
        val madeMasked = made(true)
        val icons = listOfNotNull(phone) + icons0 + listOfNotNull(madeMasked?.let { it to false }, made(false)?.let { it to false })
        if (icons.isEmpty()) return
        val panels = listOf(Color(0xFF3A3530), Color(0xFF2E5A8C), Color(0xFFE8DCC8))
        val scene = ImageComposeScene(width = 110 * (icons.size + 2) + 120, height = 3 * 4 * 100 + 20, density = Density(1f)) {
            androidx.compose.runtime.CompositionLocalProvider(com.eumeter.ui.panel.LocalArgbImage provides com.eumeter.desktop.ui.DesktopArgbImage) {
            Column(Modifier.fillMaxSize().background(Color(0xFF1A1816)).padding(10.dp)) {
                panels.forEach { surface ->
                    val content = contrastingContentColor(surface)
                    WidgetIconMode.entries.forEach { mode ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(100.dp), contentAlignment = Alignment.Center) {
                                androidx.compose.material3.Text(mode.title, color = Color.White, fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp))
                            }
                            icons.forEachIndexed { i, (bmp, eu) ->
                                Box(Modifier.padding(5.dp).size(90.dp)) {
                                    Box(Modifier.fillMaxSize().background(surface, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                        Image(rememberStyledIcon(bmp, mode, surface, content, euFamily = eu, masked = bmp === madeMasked), null, modifier = Modifier.size(56.dp))
                                    }
                                    // Every third tile wears THE DOT, to see it on each face and mode.
                                    if (i % 3 == 1) com.eumeter.ui.panel.NotificationDot(Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-8).dp))
                                }
                            }
                            // Two THEMED glyphs, in the ink the mode gives them.
                            val ink = com.eumeter.ui.panel.glyphModeInk(mode, content)
                            listOf(com.eumeter.ui.widget.WidgetKind.CAMERA, com.eumeter.ui.widget.WidgetKind.CALCULATOR).forEach { kind ->
                                Box(Modifier.padding(5.dp).size(90.dp).background(surface, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(60.dp).background(content.copy(alpha = 0.10f), androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                                        androidx.compose.material3.Icon(com.eumeter.ui.panel.widgetKindIcon(kind, false), null, tint = ink, modifier = Modifier.size(44.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        }
        val img = scene.render()
        File(dir, "modes.png").writeBytes(img.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        scene.close()
        // THE RIM, large: the made icons at 4x in the filtered modes, to see
        // whether a halo is left where the white ground met the glyph.
        val madeTwo = listOfNotNull(made(true), made(false))
        val big = ImageComposeScene(width = 4 * 260 + 20, height = 2 * 260 + 20, density = Density(1f)) {
            androidx.compose.runtime.CompositionLocalProvider(com.eumeter.ui.panel.LocalArgbImage provides com.eumeter.desktop.ui.DesktopArgbImage) {
            Column(Modifier.fillMaxSize().background(Color(0xFF1A1816)).padding(10.dp)) {
                listOf(Color(0xFF3A3530), Color(0xFFE8DCC8)).forEach { surface ->
                    val content = contrastingContentColor(surface)
                    Row {
                        listOf(WidgetIconMode.MONO, WidgetIconMode.TONE).forEach { mode ->
                            madeTwo.forEach { bmp ->
                                Box(Modifier.padding(5.dp).size(250.dp)) {
                                    Box(Modifier.fillMaxSize().background(surface, androidx.compose.foundation.shape.RoundedCornerShape(24.dp)), contentAlignment = Alignment.Center) {
                                        Image(rememberStyledIcon(bmp, mode, surface, content, masked = bmp === madeTwo.first()), null, modifier = Modifier.size(224.dp), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
                                    }
                                    // The dot at 4x, as a one-cell phone tile of ~64 dp would show it.
                                    com.eumeter.ui.panel.NotificationDot(Modifier.align(Alignment.TopEnd).offset(x = 32.dp, y = (-32).dp), size = 120.dp)
                                }
                            }
                        }
                    }
                }
            }
            }
        }
        File(dir, "rim.png").writeBytes(big.render().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        big.close()
    }
}
