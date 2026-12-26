package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.ui.model.PanelBox
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.panel.PanelCard
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import com.eumeter.common.EuApps
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.ui.DesktopWidgetHost
import com.eumeter.ui.widget.LocalWidgetDefaults
import com.eumeter.ui.widget.LocalWidgetHost
import com.eumeter.ui.widget.WidgetDefaults
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetLook
import com.eumeter.ui.widget.WidgetSpec
import org.junit.Test
import java.io.File

/**
 * Every family app's tile beside itself: installed (left of each pair) and not on this computer (right), in each icon
 * style, then larger tiles, a drawer of them, and another person's app that is not here.
 * build/icon-preview/family-tiles.png.
 */
class FamilyTilesPreviewTest {
    /**
     * Drawn on the desktop's event thread, as the window is. Compose sends its notices of changed state from there; a scene
     * drawn on the test's own thread meets them from a second one and now and then loses one, and a tile whose icon had
     * loaded stayed empty (13 scenes of 80; on the event thread none of 800).
     */
    private object Edt : kotlinx.coroutines.CoroutineDispatcher() {
        override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) = javax.swing.SwingUtilities.invokeLater(block)
    }
    private fun <T> onEdt(work: () -> T): T { var r: Result<T>? = null; javax.swing.SwingUtilities.invokeAndWait { r = runCatching(work) }; return r!!.getOrThrow() }

    @Test fun render() {
        val dir = java.nio.file.Files.createTempDirectory("eu-family-look").toFile()
        val store = DesktopStore(dir, writerId = "desk-t", deviceName = "Desk").also { it.load() }
        val yes = DesktopWidgetHost(store, isHere = { true }); val no = DesktopWidgetHost(store, isHere = { false })
        val tiles = EuApps.ALL.mapIndexed { i, a -> PanelMetric(i + 1L, "App", PanelInputType.WIDGET, config = WidgetSpec(WidgetKind.APP, packageName = a.androidPackage!!).toConfig()) }
        val other = PanelMetric(90L, "WhatsApp", PanelInputType.WIDGET, config = WidgetSpec(WidgetKind.APP, packageName = "com.whatsapp").toConfig())
        val link = PanelMetric(91L, "Anna", PanelInputType.WIDGET, config = WidgetSpec(WidgetKind.LINK, url = "eu://eumessages/thread/1").toConfig())
        fun single(m: PanelMetric, cs: Int = 1, rs: Int = 1) = PanelWithContent(panel = PanelBox(m.id, 0, 0, cs, rs), metrics = listOf(m))
        val drawer = PanelWithContent(panel = PanelBox(200, 0, 0, 4, 4, displayConfig = """{"drawer":true,"showFrontPage":true,"panelName":"Family","frontStyle":"icons"}"""), metrics = tiles.take(12) + other)
        val list = PanelWithContent(panel = PanelBox(201, 0, 0, 4, 4, displayConfig = """{"drawer":true,"showFrontPage":true,"panelName":"Family","frontStyle":"list"}"""), metrics = tiles.take(5) + other)
        val places = LinkedHashMap<String, androidx.compose.ui.geometry.Rect>()
        val scene = onEdt { ImageComposeScene(width = 2 * 1120, height = 2 * 780, density = Density(2f), coroutineContext = Edt) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Column(Modifier.fillMaxSize().background(Color(0xFF14110E)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (look in WidgetLook.entries) CompositionLocalProvider(LocalWidgetDefaults provides WidgetDefaults(look = look), com.eumeter.ui.panel.LocalArgbImage provides com.eumeter.desktop.ui.DesktopArgbImage) {
                        Text(look.title, color = Color(0xFF9A8F80))
                        for (row in tiles.chunked(11)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (m in row) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { for (h in listOf(yes, no)) Box(Modifier.size(44.dp).onGloballyPositioned { places["${look.key} ${WidgetSpec.parse(m.config)!!.packageName} ${h === yes}"] = it.boundsInRoot() }) { CompositionLocalProvider(LocalWidgetHost provides h) { card(single(m)) } } }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (h in listOf(yes, no)) CompositionLocalProvider(LocalWidgetHost provides h) {
                            for (m in listOf(tiles[13], link, other)) Box(Modifier.size(92.dp)) { card(single(m, 2, 2)) }
                            Box(Modifier.size(150.dp)) { card(drawer) }
                        }
                        CompositionLocalProvider(LocalWidgetHost provides no) { Box(Modifier.width(150.dp).height(150.dp)) { card(list) } }
                    }
                }
            }
        } }
        // the icons load off the frame: drawn until every tile has its mark, and never a tile left empty
        var frame = 0L
        fun empty(): List<String> {
            val px = org.jetbrains.skia.Bitmap.makeFromImage(onEdt { scene.render(frame++ * 16_000_000L) })
            return places.filterValues { r ->
                val ground = px.getColor((r.left + r.width / 2).toInt(), (r.top + 3).toInt())
                (r.left.toInt() + 8 until r.right.toInt() - 8).none { x -> (r.top.toInt() + 8 until r.bottom.toInt() - 8).any { y -> px.getColor(x, y) != ground } }
            }.keys.toList()
        }
        var none = empty(); val until = System.currentTimeMillis() + 20_000
        while (none.isNotEmpty() && System.currentTimeMillis() < until) { Thread.sleep(50); none = empty() }
        File("build/icon-preview").mkdirs()
        File("build/icon-preview/family-tiles.png").writeBytes(onEdt { scene.render(frame * 16_000_000L) }.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        org.junit.Assert.assertEquals(WidgetLook.entries.size * EuApps.ALL.size * 2, places.size)
        org.junit.Assert.assertEquals("tiles left empty", emptyList<String>(), none)
        onEdt { scene.close() }; dir.deleteRecursively()
    }

    @androidx.compose.runtime.Composable
    private fun card(p: PanelWithContent) = PanelCard(
        panelWithMetrics = p, allMetrics = p.metrics,
        onTapBoolean = { _, _ -> }, onTapIncrement = { _, _, _ -> }, onTapIncrementInt = { _, _, _ -> },
        onLogString = { _, _ -> }, onLogChoice = { _, _ -> }, onSliderRelease = { _, _ -> }, onSliderReleaseInt = { _, _ -> },
        onSliderActivate = { _, _, _, _, _, _ -> }, onSizeChange = { _, _ -> }, onMetricsChange = {},
        onDisplayConfigChange = {}, onDelete = {},
    )
}
