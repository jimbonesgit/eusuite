package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Test
import java.io.File

/** The notification orb at PHONE scale (density 3, ~80 dp one-cell tiles)
 *  in three sizes, for a look: build/icon-preview/orb.png. */
class OrbPreviewTest {
    @Test fun render() {
        val sizes = listOf(45)
        val faces = listOf(Color(0xFF3A3530), Color(0xFF2E5A8C), Color(0xFFE8DCC8))
        val scene = ImageComposeScene(width = 3 * (sizes.size * 300 + 30), height = 3 * 330, density = Density(3f)) {
            Column(Modifier.fillMaxSize().background(Color(0xFF14110E)).padding(10.dp)) {
                Row {
                    sizes.forEach { s ->
                        Column(Modifier.padding(horizontal = 10.dp)) {
                            Text("$s dp" + " (now)", color = Color(0xFFE4DACD), fontSize = 13.sp,
                                modifier = Modifier.padding(bottom = 10.dp))
                            faces.forEach { face ->
                                Row(Modifier.padding(bottom = 14.dp)) {
                                    // A one-cell tile and a two-cell tile, as on home.
                                    listOf(80, 160).forEach { w ->
                                        Box(Modifier.padding(end = 10.dp).size(w.dp, 80.dp)) {
                                            Box(Modifier.fillMaxSize().background(face, RoundedCornerShape(12.dp)))
                                            if (w == 80 || true) com.eumeter.ui.panel.NotificationDot(
                                                Modifier.align(Alignment.TopEnd).offset(x = (s / 2f - 3.51f).dp, y = (3.51f - s / 2f).dp), size = s.dp,
                                            )
                                        }
                                        if (w == 80) Unit
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val dir = File("build/icon-preview").apply { mkdirs() }
        File(dir, "orb.png").writeBytes(scene.render().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        scene.close()
    }
}
