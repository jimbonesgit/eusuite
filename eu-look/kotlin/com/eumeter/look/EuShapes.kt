package com.eumeter.look

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * THE FAMILY'S CORNERS, by name (docs/FAMILY_UI.md §21; Jim, 2026-12-20: "rounded vs sharp corner at app
 * edges, wildly varying!!! make aesthetics CONSISTENT please").
 *
 * Five steps and two ends, the same numbers [EuFamilyTheme.shapes] and eumeter's two themes give Material's own
 * parts. A screen that draws a corner itself names the KIND of thing it is drawing, never a number:
 * `scripts/check-family-look.py` reports every `RoundedCornerShape(…)` written anywhere but here and in a theme.
 *
 * What a thing is decides its corner, not how big it happens to be drawn:
 *
 * | Name | dp | For |
 * |---|---|---|
 * | [Square] | 0 | what reaches an edge: a bar, a full-width row, a divider, a page, a picture filling its page |
 * | [Badge] | 4 | a badge, a tag, a count, a key cap, a small mark beside words |
 * | [Small] | 8 | what sits INSIDE a card or a row: a row's own ground under a pointer or a press, a field drawn by hand, a thumbnail, a small button |
 * | [Card] | 12 | a tile, a card, a panel on a page, a picture shown as a thing of its own |
 * | [Sheet] | 20 | what floats over the page and is not a dialog: a popup, an overlay, a sheet that does not reach the edges |
 * | [Full] | 28 | a dialog, and a sheet that reaches the screen's edges ([SheetTop]: only its top corners) |
 * | [Pill] | half its height | a chip drawn by hand, a search field, a pill, a slim bar (a progress line, a drag handle), a round button |
 *
 * A thing inside another never has a larger corner than what holds it.
 */
object EuShapes {
    /** Reaches an edge: no corner at all. */
    val Square: Shape = RectangleShape

    /** 4 dp: a badge, a tag, a count, a key cap. */
    val Badge: CornerBasedShape = RoundedCornerShape(4.dp)

    /** 8 dp: what sits inside a card or a row; a field, a thumbnail, a small button drawn by hand. */
    val Small: CornerBasedShape = RoundedCornerShape(8.dp)

    /** 12 dp: a tile, a card, a panel. */
    val Card: CornerBasedShape = RoundedCornerShape(12.dp)

    /** 20 dp: a popup, an overlay, a sheet that floats clear of the edges. */
    val Sheet: CornerBasedShape = RoundedCornerShape(20.dp)

    /** 28 dp: a dialog. */
    val Full: CornerBasedShape = RoundedCornerShape(28.dp)

    /** A sheet rising from the foot of the screen: [Full] at the top, square where it meets the edges. */
    val SheetTop: CornerBasedShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    /** Fully round ends: a chip, a pill, a search field, a slim bar. */
    val Pill: CornerBasedShape = RoundedCornerShape(50)

    private val none = CornerSize(0.dp)

    /** Only the top corners of [shape]: a card's head, the first row of a group. */
    fun top(shape: CornerBasedShape): CornerBasedShape = shape.copy(bottomStart = none, bottomEnd = none)

    /** Only the bottom corners of [shape]: a card's foot, the last row of a group. */
    fun bottom(shape: CornerBasedShape): CornerBasedShape = shape.copy(topStart = none, topEnd = none)

    /** Only the leading corners of [shape]: the first of a joined pair. */
    fun start(shape: CornerBasedShape): CornerBasedShape = shape.copy(topEnd = none, bottomEnd = none)

    /** Only the trailing corners of [shape]: the last of a joined pair. */
    fun end(shape: CornerBasedShape): CornerBasedShape = shape.copy(topStart = none, bottomStart = none)
}
