package com.eumeter.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A PAGE IS A PAGE (Jim, 2026-09-23). One home page on screen, at a
 * chosen width — never stretched across a wide window into slabs, never
 * a row of pages, never a page cut off at the edge. The two principles:
 * panels are not overly wide, and pages mean pages.
 *
 * What the window has to spare goes to two GUTTERS, one each side of the
 * page, and they are not dead space: each is the page arrow for its side
 * (click, or wheel over it), and dragging one sets the page width — the
 * page's edge follows the pointer and the choice is remembered
 * (Prefs.homePageWidth). Narrower windows simply lose the gutters and the
 * page takes the window, as the phone's does.
 */
internal val GUTTER_ARROW_MIN: Dp = 28.dp
/** The strip along the page's edge that shows the resize cursor. */
private val EDGE_ZONE: Dp = 10.dp
private val ResizeCursor = PointerIcon(java.awt.Cursor(java.awt.Cursor.E_RESIZE_CURSOR))

/** The page's width: the chosen width, or the window when that is narrower. */
internal fun pageWidthFor(window: Dp, chosen: Dp): Dp = if (window <= 0.dp) chosen else minOf(window, chosen)

/** Each gutter's width: half of what the window has to spare, never negative. */
internal fun gutterFor(window: Dp, page: Dp): Dp = ((window - page) / 2).coerceAtLeast(0.dp)

/**
 * One gutter. [direction] is -1 on the left, +1 on the right. The arrow
 * shows only when a page lies that way; the resize drag works regardless.
 */
@Composable
internal fun PageGutter(
    width: Dp,
    direction: Int,
    hasPage: Boolean,
    onFlip: (Int) -> Unit,
    /** The page grew or shrank by this many dp during a drag. */
    onResize: (Dp) -> Unit,
    onResizeEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (width <= 0.dp) return
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    // A vertical wheel over the gutter flips too — through the same
    // accumulator the swipe uses, because a trackpad sends a stream of
    // tiny deltas and flipping on each one ran to the last page from a
    // millimetre of travel (Jim, 2026-09-23).
    val wheelTravel = remember { SwipeTravel() }
    val wheelGate = remember { PushGate() }
    // NO TOOLTIP. Material's tooltip is a FOCUSABLE popup on the desktop,
    // and a focusable popup swallows the click that lands outside it: once
    // the tooltip had appeared over a hovered gutter, the next click went
    // to dismissing it instead of turning the page — dead arrows, and
    // depending on hover timing sometimes not (Jim: "chaos"). The cue
    // for the drag is the cursor and the grip line; the arrow explains
    // itself.
    // THE ALIGNMENT LIVES ON THIS BOX. The caller's modifier carries the
    // Box-scope align; handed to a wrapper it applied to nothing and both
    // gutters landed top-left, one on top of the other.
    Box(modifier.width(width).fillMaxHeight()) {
    run {
        Box(
            Modifier
                .fillMaxSize()
                .hoverable(interaction)
                .background(
                    if (hovered) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)
                    else androidx.compose.ui.graphics.Color.Transparent,
                )
                .pointerHoverIcon(if (hasPage) PointerIcon.Hand else PointerIcon.Default)
                // A sideways push here is the same gesture as over the
                // grid: one push, one page (PressVote / SwipeTravel).
                .pageSwipe(enabled = hasPage, onFlip = onFlip)
                .clickable(interactionSource = interaction, indication = null, enabled = hasPage) {
                    SwipeProbeLog.log("gutter click dir=$direction")
                    onFlip(direction)
                }
                .pointerInput(direction) {
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent()
                            if (ev.type != PointerEventType.Scroll) continue
                            val dy = ev.changes.sumOf { if (it.isConsumed) 0.0 else it.scrollDelta.y.toDouble() }.toFloat()
                            if (dy == 0f) continue
                            if (wheelGate.event()) wheelTravel.reset()
                            ev.changes.forEach { it.consume() }
                            if (!wheelGate.open) continue   // this push has turned its page
                            val step = wheelTravel.feed(dy)
                            if (step != 0) { wheelGate.flipped(); onFlip(step) }
                        }
                    }
                }
                // DRAG SETS THE PAGE WIDTH. Dragging the left gutter towards
                // the page narrows it; away widens it. Both gutters move
                // together (the page stays centred), so the page changes by
                // twice the pointer's travel.
                .pointerInput(direction) {
                    detectDragGestures(onDragEnd = { onResizeEnd() }, onDragCancel = { onResizeEnd() }) { change, drag ->
                        change.consume()
                        val dp = with(density) { drag.x.toDp() }
                        onResize(if (direction < 0) -dp * 2 else dp * 2)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            // THE ONE CUE that the edge can be dragged, kept very small
            // (Jim): along the page's edge the cursor becomes the
            // horizontal-resize arrows, and while the gutter is hovered a
            // short grip line sits on that edge. Nothing at rest.
            Box(
                Modifier
                    .align(if (direction < 0) Alignment.CenterEnd else Alignment.CenterStart)
                    .width(EDGE_ZONE)
                    .fillMaxHeight()
                    .pointerHoverIcon(ResizeCursor),
                contentAlignment = Alignment.Center,
            ) {
                if (hovered) {
                    Box(
                        Modifier
                            .size(3.dp, 28.dp)
                            .background(
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                androidx.compose.foundation.shape.RoundedCornerShape(2.dp),
                            ),
                    )
                }
            }
            if (hasPage && width >= GUTTER_ARROW_MIN) {
                Icon(
                    if (direction < 0) Icons.Outlined.ChevronLeft else Icons.Outlined.ChevronRight,
                    contentDescription = if (direction < 0) "Previous page" else "Next page",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (hovered) 0.9f else 0.35f),
                    modifier = Modifier.size(minOf(40.dp, width - 4.dp)),
                )
            }
        }
    }
    }
}
