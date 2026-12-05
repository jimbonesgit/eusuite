package com.eumeter.look

// THE STRIP AS IT WAS (HEAD, before 2026-11-27's one family style), copied for the before/after sheet
// (TabSheetPreview). Not used by any program.

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** One tab: [id] is its own for as long as it is open (it stays the same when the tab moves). */
data class OldTabItem(val id: String, val title: String, val icon: ImageVector? = null)

/** The strip's arithmetic, plain so it can be tested. */
object OldRules {
    /**
     * The tab at [at] dragged [dx] pixels from its slot, slots [slot] wide: -1 / +1 when it has passed the
     * middle of the neighbour on that side (the two swap), 0 while it has not.
     */
    fun step(dx: Float, slot: Float, at: Int, count: Int): Int = when {
        dx > slot / 2f && at < count - 1 -> 1
        dx < -slot / 2f && at > 0 -> -1
        else -> 0
    }

    /** Where the tab in view is after the tab at [from] moved to [to]. */
    fun selectedAfterMove(selected: Int, from: Int, to: Int): Int = when {
        selected == from -> to
        from < selected && to >= selected -> selected - 1
        from > selected && to <= selected -> selected + 1
        else -> selected
    }

    /** Let go [dy] pixels from the strip, [height] tall: pulled out of it (more than a whole strip away). */
    fun out(dy: Float, height: Float): Boolean = height > 0f && abs(dy) > height * 1.5f
}

/**
 * THE FAMILY'S TABS, ONE STRIP FOR EVERY APP: a list of [OldTabItem]s, nothing
 * of any app in it. eumeter desktop's strip is the model and these are its
 * numbers ([OldEuTabs]); docs/FAMILY_UI.md §16 says the rules.
 *
 *  - a click picks, the ✕ or a middle click closes, + opens a new one;
 *  - a drag along the strip reorders ([onMove], one neighbour at a time);
 *  - a tab let go well outside the strip is handed to [onDragOut] with where
 *    it was let go, in the window's pixels (an app that can give it a window
 *    or the other half of a split does so there; null = it goes back);
 *  - more tabs than fit: the wheel moves the strip, and the tab in view is
 *    brought into it.
 *
 * Keys (Ctrl+T, Ctrl+W, Ctrl+Tab) are the app's own: they must work wherever
 * the focus is, and the strip never has it.
 */
@Composable
fun OldFamilyTabs(
    tabs: List<OldTabItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onClose: ((Int) -> Unit)?,
    onNew: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onMove: ((from: Int, to: Int) -> Unit)? = null,
    onDragOut: ((index: Int, at: Offset) -> Unit)? = null,
    /** More for the tab at an index (eufiles: somewhere to drop files). */
    tabModifier: @Composable (Int) -> Modifier = { Modifier },
    /** The last tab has its ✕ too (an app whose last tab may close). */
    closeLast: Boolean = false,
    /** The window's own, while the app shows none ([StripExtras.strips]). */
    standIn: Boolean = false,
) {
    val extras = LocalStripExtras.current
    val guests = extras?.guests.orEmpty()
    val guestIn = extras?.shown?.takeIf { id -> guests.any { it.id == id } }
    if (extras != null) {
        // the app turned to a tab of its own (a key, a new tab): the guest is no longer the one in view
        val first = remember { booleanArrayOf(true) }
        LaunchedEffect(selected) { if (first[0]) first[0] = false else extras.shown = null }
        androidx.compose.runtime.DisposableEffect(extras) { if (!standIn) extras.strips++; onDispose { if (!standIn) extras.strips--; extras.strip = null } }
    }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val slotPx = with(density) { (OldEuTabs.WIDTH + OldEuTabs.GAP).toPx() }
    var dragId by remember { mutableStateOf<String?>(null) }
    var drag by remember { mutableStateOf(Offset.Zero) }
    // (a drag carried out of the window ends without the strip hearing the button come up)
    LaunchedEffect(extras?.dragsEnded) { dragId = null; drag = Offset.Zero }
    var menuFor by remember { mutableStateOf<String?>(null) }
    val now by rememberUpdatedState(tabs)
    val select by rememberUpdatedState(onSelect)
    val move by rememberUpdatedState(onMove)
    val close by rememberUpdatedState(onClose)
    val dragOut by rememberUpdatedState(onDragOut)
    val canClose = onClose != null && (tabs.size > 1 || closeLast)
    val closable by rememberUpdatedState(canClose)

    // the tab in view is always in view
    LaunchedEffect(selected, tabs.size) {
        val viewport = scroll.viewportSize
        if (selected < 0 || viewport <= 0) return@LaunchedEffect
        val start = (selected * slotPx).toInt()
        val end = start + slotPx.toInt()
        if (start < scroll.value) scroll.animateScrollTo(start)
        else if (end > scroll.value + viewport) scroll.animateScrollTo(end - viewport)
    }

    Row(
        modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
            .then(if (extras == null) Modifier else Modifier.onGloballyPositioned { extras.strip = it.boundsInWindow() }.then(extras.bar))
            // the wheel moves the strip sideways: one notch, half a tab
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Main)
                        if (e.type != PointerEventType.Scroll) continue
                        val d = e.changes.firstOrNull()?.takeIf { !it.isConsumed }?.scrollDelta ?: continue
                        val notches = if (d.x != 0f) d.x else d.y
                        if (notches == 0f) continue
                        e.changes.forEach { it.consume() }
                        scope.launch { scroll.scrollBy(notches * slotPx / 2f) }
                    }
                }
            }
            .padding(start = 8.dp, end = 4.dp, top = 4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
        Row(Modifier.weight(1f, fill = false).horizontalScroll(scroll), verticalAlignment = Alignment.Bottom) {
            tabs.forEachIndexed { i, tab ->
                key(tab.id) {
                    val on = i == selected && guestIn == null
                    val dragging = dragId == tab.id
                    val fg = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
                    Row(
                        Modifier.padding(end = OldEuTabs.GAP).width(OldEuTabs.WIDTH)
                            .zIndex(if (dragging) 1f else 0f)
                            .offset { IntOffset(if (dragging) drag.x.roundToInt() else 0, 0) }
                            .onGloballyPositioned { place[0] = it }
                            .background(
                                if (on) MaterialTheme.colorScheme.background else Color.Transparent,
                                RoundedCornerShape(topStart = OldEuTabs.CORNER, topEnd = OldEuTabs.CORNER),
                            )
                            // a middle click closes, as in every browser and file manager
                            .pointerInput(tab.id) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val e = awaitPointerEvent(PointerEventPass.Initial)
                                        if (e.type == PointerEventType.Press && e.buttons.isTertiaryPressed && closable) {
                                            e.changes.forEach { it.consume() }
                                            now.indexOfFirst { it.id == tab.id }.takeIf { it >= 0 }?.let { close?.invoke(it) }
                                        }
                                        else if (extras != null && e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; menuFor = tab.id }
                                    }
                                }
                            }
                            .then(tabModifier(i))
                            .clickable { extras?.shown = null; select(i) }
                            .then(extras?.ownDrag?.invoke(i) ?: Modifier)
                            .then(
                                if (onMove == null && onDragOut == null) Modifier else Modifier.pointerInput(tab.id, extras?.dragsEnded) {
                                    detectDragGestures(
                                        onDragStart = { dragId = tab.id; drag = Offset.Zero },
                                        onDragEnd = {
                                            val at = now.indexOfFirst { it.id == tab.id }
                                            val p = place[0]
                                            val out = dragOut
                                            if (out != null && at >= 0 && p != null && p.isAttached && OldRules.out(drag.y, size.height.toFloat()))
                                                out(at, p.localToWindow(Offset(size.width / 2f, size.height / 2f + drag.y)))
                                            dragId = null; drag = Offset.Zero
                                        },
                                        onDragCancel = { dragId = null; drag = Offset.Zero },
                                    ) { change, d ->
                                        change.consume()
                                        drag += d
                                        val at = now.indexOfFirst { it.id == tab.id }
                                        val m = move
                                        if (at < 0 || m == null) return@detectDragGestures
                                        // past the neighbour's middle the two swap; the offset gives the slot back,
                                        // so on screen the tab stays under the pointer
                                        when (OldRules.step(drag.x, slotPx, at, now.size)) {
                                            1 -> { m(at, at + 1); drag -= Offset(slotPx, 0f) }
                                            -1 -> { m(at, at - 1); drag += Offset(slotPx, 0f) }
                                        }
                                    }
                                },
                            )
                            .padding(start = 10.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (tab.icon != null) Icon(tab.icon, null, tint = fg, modifier = Modifier.padding(end = 6.dp).size(14.dp))
                        Text(tab.title, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1, softWrap = false,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (canClose) Icon(
                            Icons.Outlined.Close, contentDescription = "Close tab", tint = fg,
                            // (the press lands on more than the 12 dp it draws)
                            modifier = Modifier.clickable { close?.invoke(i) }.padding(horizontal = 6.dp, vertical = 2.dp).size(12.dp),
                        ) else Spacer(Modifier.width(6.dp))
                        if (extras != null) OldTabMenu(extras, tab.id, menuFor, { menuFor = it }) { extras.ownMenu(i) }
                    }
                }
            }
            if (extras != null) guests.forEach { g ->
                key("guest " + g.id) {
                    val on = guestIn == g.id
                    val fg = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (g.asleep) 0.6f else 1f)
                    Row(
                        Modifier.padding(end = OldEuTabs.GAP).width(OldEuTabs.WIDTH)
                            .background(if (on) MaterialTheme.colorScheme.background else Color.Transparent, RoundedCornerShape(topStart = OldEuTabs.CORNER, topEnd = OldEuTabs.CORNER))
                            .pointerInput(g.id) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val e = awaitPointerEvent(PointerEventPass.Initial)
                                        if (e.type != PointerEventType.Press) continue
                                        if (e.buttons.isTertiaryPressed) { e.changes.forEach { it.consume() }; extras.onClose(g.id) }
                                        else if (e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; menuFor = "guest " + g.id }
                                    }
                                }
                            }
                            .clickable { extras.onPick(g.id) }
                            .then(extras.guestDrag(g.id))
                            .padding(start = 10.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(g.title, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1, softWrap = false,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Icon(Icons.Outlined.Close, contentDescription = "Close tab", tint = fg,
                            modifier = Modifier.clickable { extras.onClose(g.id) }.padding(horizontal = 6.dp, vertical = 2.dp).size(12.dp))
                        OldTabMenu(extras, "guest " + g.id, menuFor, { menuFor = it }) { extras.guestMenu(g.id) }
                    }
                }
            }
        }
        if (onNew != null) Icon(
            Icons.Outlined.Add, contentDescription = "New tab", tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp, bottom = 4.dp).clickable { onNew() }.padding(horizontal = 6.dp).size(18.dp),
        )
        }
        extras?.end?.invoke()
    }
}

/** A tab's right-click menu, when its host has one for it. */
@Composable
private fun OldTabMenu(extras: StripExtras, id: String, open: String?, set: (String?) -> Unit, entries: () -> List<Pair<String, () -> Unit>>) {
    if (open != id) return
    val list = remember(id) { entries() }
    if (list.isEmpty()) { LaunchedEffect(id) { set(null) }; return }
    androidx.compose.runtime.DisposableEffect(id) { extras.menuOpen = true; onDispose { extras.menuOpen = false } }
    androidx.compose.material3.DropdownMenu(true, { set(null) }) {
        list.forEach { (words, run) -> androidx.compose.material3.DropdownMenuItem({ EuLabel(words) }, { set(null); run() }) }
    }
}

object OldEuTabs {
    val WIDTH = 120.dp
    val GAP = 6.dp
    val CORNER = 8.dp
}
