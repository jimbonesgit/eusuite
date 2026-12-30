package com.eumeter.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuFieldBox
import com.eumeter.look.EuLabel
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.LowBox
import com.eumeter.ui.cabinet.WindowDestination
import com.eumeter.ui.cabinet.WindowDestinationDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * eumeter's boxes with a field in them (the shared screens' and the computer's) are the family's one, `EuFieldBox`
 * (FAMILY_UI §7). On a phone on its side with its keyboard up 122 dp are left: what is typed and the buttons stay in
 * sight, and the box does what it did. Where there is room it is drawn as the material box was, to the dot: a
 * computer's boxes look as they did.
 */
class LowBoxTest {
    private val places = listOf(WindowDestination("home", "Home"), WindowDestination("c1", "Made-up cabinet"), WindowDestination("c2", "Another made-up cabinet"))

    /** "Add a window": a name typed, a place pressed; Cancel beside it all the while. */
    @Test fun `a place is picked and a name typed in what the keyboard leaves`() {
        var named: String? = null; var picked: String? = null
        LowBox { WindowDestinationDialog("Add a window", places, onPick = { picked = it.key }, onDismiss = { picked = "dismissed" }, onRename = { named = it }) }.use { b ->
            assertFalse("the box has no name over it where it is low", b.has("Add a window"))
            b.press("Name"); b.type("made up"); b.shot("low-window-box")
            b.fits("made up", "Cancel")
            b.wheelTo("Home"); b.fits("Home", "Cancel"); b.press("Home"); assertEquals("made up", named); assertEquals("home", picked)
        }
    }

    /** The keyboard comes up under an open box and goes again: the same field, with what was typed, in the other box. */
    @Test fun `the field is the same when the keyboard comes up and goes`() {
        LowBox(low = false) { WindowDestinationDialog("Add a window", places, onPick = { }, onDismiss = { }, onRename = { }) }.use { b ->
            assertTrue(b.has("Add a window")); b.press("Name"); b.type("before")
            b.keyboard(true); assertFalse(b.has("Add a window")); b.type(" and after"); b.fits("before and after", "Cancel")
            b.keyboard(false); b.type(", and down again"); assertTrue("${b.words().map { it.first }}", b.has("before and after, and down again") && b.has("Add a window"))
        }
    }

    /** A tile that takes words: its box opens with the field ready, in a roomy window and in a low one, as it did in the material box. */
    @Test fun `what a text tile asks is typed at once`() {
        for (low in listOf(false, true)) {
            var logged: String? = null
            LowBox(low) { Box(Modifier.size(180.dp)) { com.eumeter.ui.panel.StringPanelContent(metric = com.eumeter.ui.model.PanelMetric(1, "A made-up metric", com.eumeter.ui.model.PanelInputType.STRING), latestEntry = null, onLogString = { logged = it }, onLongPress = { }) } }.use { b ->
                b.press("A made-up metric"); b.pump(40); b.type("made up words"); assertTrue("low $low: ${b.words().map { it.first }}", b.has("made up words"))
                b.press("Save"); assertEquals("made up words", logged)
            }
        }
    }

    /** The two boxes side by side, focus asked from outside the box and from inside it: ours has the keys wherever the material box has them. */
    @Test fun `ours has the keys as it opens, as the material box does`() {
        for (low in listOf(false, true)) for (inside in listOf(false, true)) for (ours in listOf(false, true)) LowBox(low) {
            val f = remember { FocusRequester() }; var v by remember { mutableStateOf("") }
            if (!inside) LaunchedEffect(Unit) { f.requestFocus() }
            val field = @Composable { if (inside) LaunchedEffect(Unit) { f.requestFocus() }; EuOutlinedTextField(v, { v = it }, Modifier.focusRequester(f)) }
            if (ours) EuFieldBox({ }, "A box", content = { _ -> field() }, confirmButton = { TextButton({ }) { EuLabel("Keep") } })
            else AlertDialog(onDismissRequest = { }, title = { Text("A box") }, text = field, confirmButton = { TextButton({ }) { EuLabel("Keep") } })
        }.use { b -> b.type("typed"); assertTrue("low $low, asked inside $inside, ours $ours: ${b.words().map { it.first }}", b.has("typed")) }
    }

    // ── where there is room: the material box, to the dot ───────────────────────────────────────────────────────────

    private fun old(title: String, content: @Composable () -> Unit, buttons: Int) = @Composable {
        AlertDialog(onDismissRequest = { }, title = { Text(title) }, text = content, confirmButton = { Confirm(buttons) }, dismissButton = { TextButton({ }) { EuLabel("Cancel") } })
    }
    private fun new(title: String, content: @Composable () -> Unit, buttons: Int) = @Composable {
        EuFieldBox({ }, title, content = { _ -> content() }, confirmButton = { Confirm(buttons) }, dismissButton = { TextButton({ }) { EuLabel("Cancel") } })
    }
    @Composable private fun Confirm(buttons: Int) { if (buttons <= 2) FilledTonalButton({ }) { EuLabel("Keep") } else Row { TextButton({ }) { EuLabel("Save it for a later day") }; FilledTonalButton({ }) { EuLabel("Start the session now") } } }
    private fun where(w: Int, h: Int, box: @Composable () -> Unit) = LowBox(low = false, w = w, h = h, box = box).use { b -> b.shot("roomy-$w"); b.words().filter { it.second.height > 0f }.map { it.first to it.second } }
    private fun same(what: String, w: Int, h: Int, buttons: Int = 2, content: @Composable () -> Unit) {
        val was = where(w, h, old("A made-up box", content, buttons)); val now = where(w, h, new("A made-up box", content, buttons))
        assertEquals("$what: the same words", was.map { it.first }, now.map { it.first })
        for ((a, b) in was.zip(now)) assertTrue("$what: “${a.first}” stood at ${a.second} and stands at ${b.second}",
            listOf(a.second.left - b.second.left, a.second.top - b.second.top, a.second.right - b.second.right, a.second.bottom - b.second.bottom).all { kotlin.math.abs(it) <= 1f })
    }
    @Composable private fun Field(modifier: Modifier = Modifier) { var v by remember { mutableStateOf("a made-up name") }; EuOutlinedTextField(v, { v = it }, modifier, singleLine = true, label = { Text("Name") }) }

    @Test fun `a box with room is drawn as the material box was`() {
        // a field that asks for no width keeps its own, and the box is as narrow as it was (it grew to its widest)
        same("a field of its own width", 1200, 800) { Field() }
        same("a field as wide as the box", 1200, 800) { Field(Modifier.fillMaxWidth()) }
        // a phone held upright: four words of buttons go on to a second line, as they did
        same("long buttons on a narrow phone", 411, 800, buttons = 3) { Field(Modifier.fillMaxWidth()) }
        same("a narrow phone", 411, 800) { Field() }
    }
}
