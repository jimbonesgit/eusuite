package com.eumeter.look

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * WORDS A PERSON CAN SELECT AND COPY, WHERE THEY TAKE A PLACE AMONG OTHER
 * THINGS: a share of a row (`Modifier.weight(1f)`), a place in a column or a
 * box (`Modifier.align(…)`), or any modifier a part was handed by its caller.
 *
 * Compose's own `SelectionContainer(modifier)` LOSES what its parent reads
 * from that modifier (Compose 1.7, the computer and the phone alike): it
 * stands in a box of its own, the one that carries the copy menu, and the
 * modifier lands on a layout inside that box. A weight or an align is then
 * never seen by the row. The words take all the room they can use, and
 * whatever stands after them in the row is given none: a button, a count, a
 * switch is 0 wide and gone, as soon as the words are long or the window
 * narrow (2026-12-26: eureferences' "Merge all"). With short words nothing
 * vanishes, but what follows stands right after the words and not at the
 * row's end.
 *
 * So the modifier goes on a box of ours, which the parent does read, and the
 * container stands inside it with the box's least size handed down, as
 * Compose's own container would have had it. This is the family's one form
 * for it: `scripts/check-family-look.py` (kind `select`) fails a
 * `SelectionContainer(` that is given a weight, an align or a modifier it was
 * handed. A container with no modifier, or with only its own padding, ground
 * or scroll, loses nothing and may stay as it is.
 */
@Composable
fun EuSelectable(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier, propagateMinConstraints = true) { SelectionContainer(content = content) }
}
