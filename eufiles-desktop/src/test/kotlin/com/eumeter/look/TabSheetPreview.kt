package com.eumeter.look

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * THE TAB SHEET (2026-11-27): eumeter's, eufiles' and euview's tab rows as they were and as they are, drawn off
 * screen to PNGs for the before/after sheet. Synthetic tab names only. Runs only when TABSHEET_OUT names a folder.
 */
class TabSheetPreview {
    private val eumeter = listOf("Home", "Morning pages", "Garden room", "Metrics")
    private val eufiles = listOf("Home", "Documents", "Pictures", "Downloads")
    private val euview = listOf("report.pdf", "notes.md", "photo.jpg")
    private val room = Color(0xFF3E6B5A)

    private fun shot(out: File, name: String, body: @Composable () -> Unit) {
        val scene = ImageComposeScene(620, 64, Density(1f)) {
            EuFamily(true) {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    body()
                    // a little of the page under the strip, so the chosen tab is seen to join it
                    Box(Modifier.fillMaxWidth().weight(1f).background(MaterialTheme.colorScheme.background))
                }
            }
        }
        try {
            repeat(3) { scene.render(it * 16_000_000L).close() }
            val img = scene.render(64_000_000L)
            File(out, "$name.png").writeBytes(img.encodeToData()!!.bytes)
            img.close()
        } finally { scene.close() }
    }

    @Test fun sheet() {
        val outName = System.getenv("TABSHEET_OUT")
        assumeTrue(outName != null)
        val out = File(outName!!).apply { mkdirs() }

        // BEFORE
        shot(out, "eumeter-before") { OldEumeterStrip(eumeter, 1) }
        shot(out, "eufiles-before") { OldFamilyTabs(eufiles.mapIndexed { i, t -> OldTabItem("$i", t) }, 1, {}, {}, {}, onMove = { _, _ -> }) }
        shot(out, "euview-before") { OldFamilyTabs(euview.mapIndexed { i, t -> OldTabItem("$i", t) }, 0, {}, {}, {}) }

        // AFTER: the one family strip
        shot(out, "eumeter-after") {
            val paper = com.eumeter.ui.theme.notePaperColor()
            FamilyTabs(
                eumeter.mapIndexed { i, t ->
                    when (i) {
                        1 -> TabItem("$i", t, fill = paper)
                        2 -> TabItem("$i", t, fill = room, idleFill = room.copy(alpha = 0.35f))
                        else -> TabItem("$i", t)
                    }
                },
                1, {}, {}, {}, onMove = { _, _ -> },
            )
        }
        shot(out, "eufiles-after") { FamilyTabs(eufiles.mapIndexed { i, t -> TabItem("$i", t) }, 1, {}, {}, {}, onMove = { _, _ -> }) }
        shot(out, "euview-after") { FamilyTabs(euview.mapIndexed { i, t -> TabItem("$i", t) }, 0, {}, {}, {}) }
    }

    /** eumeter desktop's own strip as it was drawn in App.kt (its looks only: colours, sizes). */
    @Composable
    private fun OldEumeterStrip(titles: List<String>, selected: Int) {
        val paper = com.eumeter.ui.theme.notePaperColor()
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(start = 10.dp, end = 10.dp, top = 4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            titles.forEachIndexed { i, label ->
                val sel = i == selected
                val roomColour = if (i == 2) room else null
                val bg = when {
                    roomColour != null && sel -> roomColour
                    roomColour != null -> roomColour.copy(alpha = 0.35f)
                    sel && i == 1 -> paper
                    sel -> MaterialTheme.colorScheme.background
                    else -> Color.Transparent
                }
                val fg = if (sel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                Row(
                    Modifier.padding(end = 6.dp).width(120.dp).background(bg, RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                        .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Icon(Icons.Outlined.Close, null, tint = fg, modifier = Modifier.padding(start = 6.dp).size(12.dp))
                }
            }
            Icon(Icons.Outlined.Add, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 2.dp).padding(horizontal = 6.dp).size(18.dp))
        }
    }
}
