package com.eumeter.eumessages.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.eumeter.eumessages.CommunityHead
import org.junit.Assert.assertTrue
import org.junit.Test

/** A community's heading in the inbox: however long its name, the app and the count of its groups after it are on the page (2026-12-26: they were not). */
class CommunityHeadRowTest {
    /** Where the words that hold [text] stand on a page 360 wide that shows the heading of [name]. */
    private fun where(name: String, text: String): Rect {
        var at: Rect? = null
        ImageComposeScene(360, 200, Density(1f)) { MaterialTheme { Box(Modifier.width(360.dp)) { CommunityHead(name, "WhatsApp", 3) } } }.use { scene ->
            scene.render(); scene.render(16_000_000)
            // Compose 1.7 gives a scene's tree to no one outside its own test kit, so it is looked up by name
            fun Any.field(n: String): Any? = javaClass.getDeclaredField(n).apply { isAccessible = true }.get(this)
            val owner = scene.field("scene")!!.field("mainOwner")!!.field("semanticsOwner") as SemanticsOwner
            at = owner.getAllSemanticsNodes(mergingEnabled = false).firstOrNull { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { text in it.text } }?.boundsInRoot
        }
        return at ?: error("\"$text\" is not in the heading at all")
    }

    @Test fun `the count of groups stays after a long name`() {
        val long = where("A community whose name is a good deal longer than the page it stands on is wide", "3 groups")
        assertTrue("after a long name: $long", long.width > 40f && long.right <= 344.5f)
        val short = where("Choir", "3 groups")
        assertTrue("after a short name it stands at the row's end: $short", short.width > 40f && short.right > 343f && short.right <= 344.5f)
    }
}
