package com.eumeter.desktop

import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.SurveyOps
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.MainScaffold
import com.eumeter.ui.model.PanelInputType
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** A tap on a tag or a survey in its manager shows what belongs to it (Jim, 2026-12-28), in the real window's own page. */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class ManageOpensWhatBelongsTest {
    private val size = IntSize(1200, 900)
    private val owners = LinkedHashSet<SemanticsOwner>()
    private val context = object : PlatformContext by PlatformContext.Empty {
        override val windowInfo = object : androidx.compose.ui.platform.WindowInfo { override val isWindowFocused = true; override val containerSize = size }
        override val semanticsOwnerListener = object : PlatformContext.SemanticsOwnerListener {
            override fun onSemanticsOwnerAppended(semanticsOwner: SemanticsOwner) { owners += semanticsOwner }
            override fun onSemanticsOwnerRemoved(semanticsOwner: SemanticsOwner) { owners -= semanticsOwner }
            override fun onSemanticsChange(semanticsOwner: SemanticsOwner) {}
            override fun onLayoutChange(semanticsOwner: SemanticsOwner, semanticsNodeId: Int) {}
        }
    }

    @Test(timeout = 180_000) fun aTagAndASurveyOpenWhatBelongsToThem() {
        val store = DesktopStore(Files.createTempDirectory("manage-opens").toFile(), writerId = "desk-1", deviceName = "desk").also { it.load() }
        store.addTag("garden")
        val water = Ops.createMetric(store, "Watering", PanelInputType.INTEGER.name)
        val tagged = Ops.logEntry(store, water, valueInt = 3, note = "tomatoes watered")
        store.editRow(com.eumeter.desktop.model.T.ENTRIES, tagged.optString("uid")) { put("tags", "garden") }
        Ops.logEntry(store, water, valueInt = 4, note = "nothing to do with it")
        SurveyOps.submitResponse(store, SurveyOps.createSurvey(store, "Sleep"), emptyList(), emptyMap())

        // every touch of the scene on the event thread, one short step at a time (TabScrollKeptHarnessTest)
        fun <T> ui(step: () -> T): T { var out: Result<T>? = null; java.awt.EventQueue.invokeAndWait { out = runCatching(step) }; return out!!.getOrThrow() }
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(size.width, size.height)
        val scene = ui { CanvasLayersComposeScene(density = Density(1f), size = size, coroutineContext = kotlinx.coroutines.Dispatchers.Main,
            composeSceneContext = object : ComposeSceneContext { override val platformContext = context }) }
        fun settle(ms: Long) { val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) { ui { surface.canvas.clear(0xFF000000.toInt()); scene.render(surface.canvas.asComposeCanvas(), System.nanoTime()) }; Thread.sleep(8) } }
        fun nodes(): List<SemanticsNode> = owners.flatMap { o -> ArrayList<SemanticsNode>().also { l -> fun go(n: SemanticsNode) { l += n; n.children.forEach(::go) }; go(o.unmergedRootSemanticsNode) } }
        fun words(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        fun words() = ui { nodes().flatMap(::words) }
        fun click(text: String) {
            val at = ui { nodes().firstOrNull { text in words(it) && it.boundsInRoot.width > 0 }?.boundsInRoot?.center } ?: throw AssertionError("“$text” isn't on the screen: ${words()}")
            ui { scene.sendPointerEvent(PointerEventType.Move, at) }; settle(40)
            ui { scene.sendPointerEvent(PointerEventType.Press, at, buttons = PointerButtons(isPrimaryPressed = true), button = PointerButton.Primary) }; settle(40)
            ui { scene.sendPointerEvent(PointerEventType.Release, at, buttons = PointerButtons(), button = PointerButton.Primary) }; settle(1_000)
        }
        fun save(name: String) = File("build/icon-preview").apply { mkdirs() }.resolve(name)
            .writeBytes(surface.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        try {
            ui { scene.setContent { EumeterTheme { MainScaffold(store, onRelink = {}) } } }
            settle(2_500)
            click("Tags"); save("manage-tags.png")
            click("garden"); save("manage-tag-tapped.png")
            val log = words().joinToString(" | ")
            assertTrue("says which tag: $log", "tag garden" in log)
            assertTrue("its entry is there: $log", "tomatoes watered" in log)
            assertTrue("and nothing else: $log", "nothing to do with it" !in log)
            click("Surveys"); save("manage-surveys.png")
            click("Sleep"); save("manage-survey-tapped.png")
            val answers = words()
            assertTrue("the survey's sitting: $answers", "No answers recorded." in answers)
            // a metric page's "Timeline" button: the entries themselves, not the log's Browse page
            ui { scene.setContent { EumeterTheme { com.eumeter.desktop.ui.LogScreen(store, initialMetricUid = water.optString("uid")) } } }
            settle(1_500); save("metric-timeline.png")
            val timeline = words().joinToString(" | ")
            assertTrue("both entries: $timeline", "tomatoes watered" in timeline && "nothing to do with it" in timeline)
        } finally { ui { scene.close() } }
    }
}
