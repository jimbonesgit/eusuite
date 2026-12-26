package com.eumeter.eureferences.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import com.eumeter.eureferences.shared.LocalQuietSelects
import com.eumeter.eureferences.shared.Quiet
import org.junit.Assert.assertTrue
import org.junit.Test

/** A long text that can be selected, and a button after it in the same row: the button is still on the page (2026-12-26: "Merge all" was not). */
class SelectionWeightTest {
    private val long = "a sentence that is longer than the row is wide ".repeat(8)

    /** Where the button stands in a row 400 wide, after [text], which is given the row's weight. */
    private fun button(text: @Composable (Modifier) -> Unit): Rect { var at = Rect.Zero
        ImageComposeScene(400, 300) { Row(Modifier.fillMaxWidth()) { text(Modifier.weight(1f)); BasicText("Button", Modifier.onGloballyPositioned { at = it.boundsInRoot() }) } }.use { it.render(); it.render(16_000_000) }
        return at }
    private fun there(r: Rect) = r.width > 10f && r.right <= 400f

    @Test fun `a button after a long selectable text stays on the page`() {
        val held = button { m -> Box(m, propagateMinConstraints = true) { SelectionContainer { BasicText(long) } } }; assertTrue("in a box: $held", there(held))
        val quiet = button { m -> androidx.compose.runtime.CompositionLocalProvider(LocalQuietSelects provides true) { Quiet(long, m) } }; assertTrue("Quiet: $quiet", there(quiet))
        // the form that does not hold; when this fails, a newer Compose has mended it and the box is no longer needed
        val bare = button { m -> SelectionContainer(m) { BasicText(long) } }; println("SELECTION bare $bare, in a box $held"); assertTrue("bare: $bare", !there(bare))
    }
}
