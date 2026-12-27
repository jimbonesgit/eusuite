package com.eumeter.desktop

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.use
import com.eumeter.look.EuSelectable
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Words that can be selected, and what stands after them in the same row (eumeter's Undo and OK after a restored note, Undo in a routine's history, Remove this part, a tracked thing's state):
 * it is on the page and at the row's end, however long the words are. The family's one form is eu-look's
 * [EuSelectable]; Compose's own container given the weight loses it (2026-12-26), which the last lines of each test
 * keep saying until a newer Compose mends it.
 */
class SelectableRowTest {
    private val long = "a sentence that is longer than the row is wide ".repeat(8)

    /** Where "Button" stands in a row 400 wide, after what [before] puts there. */
    private fun after(before: @Composable RowScope.() -> Unit): Rect { var at = Rect.Zero
        ImageComposeScene(400, 300) { Row(Modifier.fillMaxWidth()) { before(); BasicText("Button", Modifier.onGloballyPositioned { at = it.boundsInRoot() }) } }.use { it.render(); it.render(16_000_000) }
        return at }
    private fun there(r: Rect) = r.width > 10f && r.right <= 400f
    private fun atEnd(r: Rect) = there(r) && r.right > 399f

    @Test fun `what follows long words is still on the page`() {
        val ours = after { EuSelectable(Modifier.weight(1f)) { BasicText(long) } }; assertTrue("EuSelectable: $ours", atEnd(ours))
        val bare = after { SelectionContainer(Modifier.weight(1f)) { BasicText(long) } }; assertTrue("Compose's own keeps the weight now ($bare): EuSelectable's box is no longer needed", !there(bare))
    }

    @Test fun `what follows short words stands at the end of the row`() {
        val ours = after { EuSelectable(Modifier.weight(1f)) { BasicText("Short") } }; assertTrue("EuSelectable: $ours", atEnd(ours))
        val bare = after { SelectionContainer(Modifier.weight(1f)) { BasicText("Short") } }; assertTrue("Compose's own keeps the weight now ($bare)", there(bare) && !atEnd(bare))
    }

    /** Words in the middle of their share, as a day's name between two arrows: the second arrow is there. */
    @Test fun `what follows centred words is still on the page`() {
        val ours = after { EuSelectable(Modifier.weight(1f)) { BasicText("Tomorrow", Modifier.fillMaxWidth()) } }; assertTrue("EuSelectable: $ours", atEnd(ours))
        val bare = after { SelectionContainer(Modifier.weight(1f)) { BasicText("Tomorrow", Modifier.fillMaxWidth()) } }; assertTrue("Compose's own keeps the weight now ($bare)", !there(bare))
    }

    /** A share that is taken only as far as the words need it (fill = false): short words leave what follows beside them, long ones leave it room. */
    @Test fun `a share taken only as needed leaves room too`() {
        val long = after { EuSelectable(Modifier.weight(1f, fill = false)) { BasicText(long) } }; assertTrue("long: $long", atEnd(long))
        val short = after { EuSelectable(Modifier.weight(1f, fill = false)) { BasicText("Short") } }; assertTrue("short: $short", there(short) && !atEnd(short))
    }
}
