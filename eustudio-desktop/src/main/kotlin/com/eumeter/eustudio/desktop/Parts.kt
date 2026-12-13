package com.eumeter.eustudio.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuMouseTooltip
import com.eumeter.look.EuOutlinedTextField

/**
 * A press, what follows it while the button is held, and the letting go, for
 * the canvases (the wave, the note grid, the timeline). [onDown] says whether
 * the press is taken ([secondary]: the right button); [onMove] is called once
 * the pointer has really moved (a few pixels: a click is not a drag);
 * [onUp] says whether it did.
 */
@Composable
fun Modifier.press(
    onDown: (at: Offset, secondary: Boolean) -> Boolean,
    onMove: (at: Offset) -> Unit,
    onUp: (moved: Boolean) -> Unit,
): Modifier = pressWith({ at, secondary, _ -> onDown(at, secondary) }, onMove, onUp)

/** Which of the keys that change what a press means were held when it began. */
class Mods(val shift: Boolean, val ctrl: Boolean, val alt: Boolean = false) {
    /** Shift or Ctrl: the keys that choose. */
    val any: Boolean get() = shift || ctrl
}

/** [press], for a canvas where Shift or Ctrl held at the press means something else (choosing notes). */
@Composable
fun Modifier.pressWith(
    onDown: (at: Offset, secondary: Boolean, mods: Mods) -> Boolean,
    onMove: (at: Offset) -> Unit,
    onUp: (moved: Boolean) -> Unit,
): Modifier {
    val down by rememberUpdatedState(onDown)
    val move by rememberUpdatedState(onMove)
    val up by rememberUpdatedState(onUp)
    return pointerInput(Unit) {
        val slop = 3.dp.toPx()
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                if (e.type != PointerEventType.Press) continue
                val c0 = e.changes.firstOrNull() ?: continue
                val start = c0.position
                val k = e.keyboardModifiers
                if (!down(start, e.buttons.isSecondaryPressed, Mods(k.isShiftPressed, k.isCtrlPressed || k.isMetaPressed, k.isAltPressed))) continue
                c0.consume()
                var moved = false
                while (true) {
                    val m = awaitPointerEvent()
                    val c = m.changes.firstOrNull() ?: break
                    if (m.type == PointerEventType.Release || !c.pressed) break
                    if (!moved && (c.position - start).getDistance() > slop) moved = true
                    if (moved) move(c.position)
                    c.consume()
                }
                up(moved)
            }
        }
    }
}

/** An icon-only button: always with its name on demand (the family's tooltip, after a rest of the pointer). */
@Composable
fun IconAct(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = Color.Unspecified, size: Dp = 32.dp, onClick: () -> Unit) {
    EuMouseTooltip(label) {
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(size)) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(size * 0.6f),
                tint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f) else tint)
        }
    }
}

/**
 * A small text field that keeps what is typed until Enter or until it is
 * left, then hands it over ([onDone] gives back what should be shown, so a
 * value that was not understood snaps back). While it has the keys, the
 * computer keyboard is not a piano ([Studio.typing]).
 */
@Composable
fun StudioField(s: Studio, value: String, label: String, width: Dp, onDone: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    EuOutlinedTextField(
        value = text, onValueChange = { text = it }, singleLine = true,
        label = { Text(label, maxLines = 1) },
        textStyle = MaterialTheme.typography.bodyMedium,
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        modifier = Modifier.width(width).onFocusChanged {
            if (focused && !it.isFocused && text != value) onDone(text)
            focused = it.isFocused
            s.typing = it.isFocused
        },
    )
}

/** One setting as a slider: its name, the slider, and its value in words that can be selected. */
@Composable
fun Knob(
    label: String, value: Double, from: Double, to: Double, shown: String,
    /** Sliders of times and pitches feel right when the low end has more room. */
    curve: Double = 1.0,
    onChange: (Double) -> Unit, onDone: () -> Unit,
    /** Room for the value's words, when they are longer than a number and its unit. */
    shownWidth: Dp = 76.dp,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(30.dp)) {
        // wide enough for the longest name in use ("Resonance", "Brightness") to be read whole
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.width(80.dp))
        val pos = Math.pow(((value - from) / (to - from)).coerceIn(0.0, 1.0), 1.0 / curve).toFloat()
        Slider(value = pos, onValueChange = { onChange(from + (to - from) * Math.pow(it.toDouble(), curve)) }, onValueChangeFinished = onDone,
            modifier = Modifier.width(150.dp))
        SelectionContainer { Text(shown, style = MaterialTheme.typography.bodyMedium, maxLines = 1, modifier = Modifier.width(shownWidth)) }
    }
}

@Composable
fun Gap(w: Dp = 8.dp) = Spacer(Modifier.width(w))

fun r2(d: Double): Double = Math.round(d * 100.0) / 100.0
fun r3(d: Double): Double = Math.round(d * 1000.0) / 1000.0
fun num(d: Double): String = com.eumeter.eustudio.Json.number(r2(d))
fun secs(d: Double): String = if (d < 1) "${Math.round(d * 1000)} ms" else "${num(d)} s"
