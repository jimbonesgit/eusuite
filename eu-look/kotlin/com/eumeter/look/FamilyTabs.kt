package com.eumeter.look

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Path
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

/**
 * One tab: [id] is its own for as long as it is open (it stays the same when the tab moves).
 * The colours are for a host whose tabs wear their own (eumeter: a room's colour, a note's paper);
 * null = the family's ([FamilyTabs]).
 */
data class TabItem(
    val id: String,
    val title: String,
    val icon: ImageVector? = null,
    /** The chosen tab's fill: the page under it continuing up. Null = `background`. */
    val fill: Color? = null,
    /** A fill while not chosen (a room's colour, faint). Null = none. */
    val idleFill: Color? = null,
    /** The words and ✕ on it. Null = the family's. */
    val content: Color? = null,
    /** Chosen: CUT OUT of the band, so what is behind the strip (a home picture) shows through it.
     *  The host draws the strip in its own layer (`CompositingStrategy.Offscreen`). */
    val cutout: Boolean = false,
)

/** The strip's arithmetic, plain so it can be tested. */
object FamilyTabsRules {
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
 * THE FAMILY'S TABS, ONE STRIP FOR EVERY APP: a list of [TabItem]s, nothing
 * of any app in it. eumeter, eufiles and euview draw this; euoffice's own
 * strip (HTML) is dressed to the same numbers ([EuTabs]); docs/FAMILY_UI.md
 * §16 says the rules. (Tester, 2026-11-27: "the tab consistency can 100% be
 * improved … consistency is bigger than any existing one being prioritized".)
 *
 *  - a band in `surface`; the chosen tab is the page's colour continuing up
 *    into it: top corners round and, at its foot, a curve OUTWARD on each
 *    side into the page (euoffice's), so tab and page read as one surface;
 *  - one width for every tab, no gaps: a short line parts two tabs, gone
 *    beside the chosen one and the one under the pointer (which takes a
 *    light fill);
 *  - a ✕ on every tab, the last one too (a round ground under the pointer):
 *    closing the last tab is closing the window, whatever the app's window
 *    close does (Jim, 2026-12-01: "even those last tabs can have an x to
 *    close the last window … for consistency"); + after the last tab, round;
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
fun FamilyTabs(
    tabs: List<TabItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onClose: ((Int) -> Unit)?,
    onNew: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onMove: ((from: Int, to: Int) -> Unit)? = null,
    onDragOut: ((index: Int, at: Offset) -> Unit)? = null,
    /** More for the tab at an index (eufiles: somewhere to drop files). */
    tabModifier: @Composable (Int) -> Modifier = { Modifier },
    /** The last tab has its ✕ too: [onClose] on it closes the window (the family's way since 2026-12-01). False only where the last tab must stay (a phone's). */
    closeLast: Boolean = true,
    /** The window's own, while the app shows none ([StripExtras.strips]). */
    standIn: Boolean = false,
    /** The strip's sideways position; a host that moves it by its own means (a mouse's side buttons) passes one. */
    scroll: androidx.compose.foundation.ScrollState = rememberScrollState(),
    /** Wraps the ✕ and + in the host's hint (a desktop tooltip naming the key). Plain by default. */
    hint: @Composable (words: String, content: @Composable () -> Unit) -> Unit = { _, content -> content() },
    closeHint: String = "Close tab",
    newHint: String = "New tab",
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
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val slotPx = with(density) { (EuTabs.WIDTH + EuTabs.GAP).toPx() }
    var hoverId by remember { mutableStateOf<String?>(null) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var drag by remember { mutableStateOf(Offset.Zero) }
    // (a drag carried out of the window ends without the strip hearing the button come up)
    LaunchedEffect(extras?.dragsEnded) { dragId = null; drag = Offset.Zero }
    var menuFor by remember { mutableStateOf<String?>(null) }
    // A WINDOW DRAGGED OVER THE STRIP (§22): where each guest stands, so the marker shows where the window would go
    val guestAt = remember { HashMap<String, androidx.compose.ui.geometry.Rect>() }
    val incomingX = extras?.incoming
    val incomingAt = if (incomingX == null) -1 else guests.indexOfFirst { g -> guestAt[g.id]?.let { incomingX < it.center.x } == true }.let { if (it < 0) guests.size else it }
    if (extras != null) androidx.compose.runtime.SideEffect { if (incomingAt >= 0) extras.incomingAt = incomingAt }
    val markColor = MaterialTheme.colorScheme.primary
    val mark: (Boolean, Boolean) -> Modifier = { before, after ->
        if (!before && !after) Modifier else Modifier.drawWithContent {
            drawContent()
            val w = 3.dp.toPx()
            val inset = 5.dp.toPx()
            drawRoundRect(markColor, Offset(if (before) 0f else size.width - w, inset), Size(w, size.height - 2 * inset), CornerRadius(w / 2))
        }
    }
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
            .padding(end = 4.dp, top = EuTabs.TOP),
        verticalAlignment = Alignment.Bottom,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
        // (the strip's own start padding is inside the scroll, so the first tab's foot is never cut off)
        Row(Modifier.weight(1f, fill = false).horizontalScroll(scroll).padding(start = EuTabs.FOOT + 2.dp), verticalAlignment = Alignment.Bottom) {
            val ids = tabs.map { it.id } + guests.map { "guest " + it.id }
            val lit = { k: Int -> k in ids.indices && (ids[k] == hoverId || (k < tabs.size && k == selected && guestIn == null) || (k >= tabs.size && guests[k - tabs.size].id == guestIn)) }
            tabs.forEachIndexed { i, tab ->
                key(tab.id) {
                    val on = i == selected && guestIn == null
                    val dragging = dragId == tab.id
                    val fg = tab.content ?: if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
                    Row(
                        Modifier.height(EuTabs.HEIGHT).width(EuTabs.WIDTH)
                            .zIndex(if (dragging) 2f else if (on) 1f else 0f)
                            .then(mark(false, guests.isEmpty() && incomingAt == 0 && i == tabs.size - 1))
                            .offset { IntOffset(if (dragging) drag.x.roundToInt() else 0, 0) }
                            .onGloballyPositioned { place[0] = it }
                            .tabGround(
                                on = on, hovered = hoverId == tab.id, parted = i > 0 && !lit(i) && !lit(i - 1),
                                fill = tab.fill ?: MaterialTheme.colorScheme.background, idleFill = tab.idleFill, cutout = tab.cutout,
                            )
                            // a middle click closes, as in every browser and file manager
                            .pointerInput(tab.id) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val e = awaitPointerEvent(PointerEventPass.Initial)
                                        if (e.type == PointerEventType.Enter) hoverId = tab.id
                                        else if (e.type == PointerEventType.Exit) { if (hoverId == tab.id) hoverId = null }
                                        else if (e.type == PointerEventType.Press && e.buttons.isTertiaryPressed && closable) {
                                            e.changes.forEach { it.consume() }
                                            now.indexOfFirst { it.id == tab.id }.takeIf { it >= 0 }?.let { close?.invoke(it) }
                                        }
                                        else if (extras != null && e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; menuFor = tab.id }
                                    }
                                }
                            }
                            .then(tabModifier(i))
                            // no square hover wash over the shaped ground: the ground itself shows the hover
                            .clickable(remember { MutableInteractionSource() }, indication = null) { extras?.shown = null; select(i) }
                            .then(extras?.ownDrag?.invoke(i) ?: Modifier)
                            .then(
                                if (onMove == null && onDragOut == null) Modifier else Modifier.pointerInput(tab.id, extras?.dragsEnded) {
                                    detectDragGestures(
                                        onDragStart = { dragId = tab.id; drag = Offset.Zero },
                                        onDragEnd = {
                                            val at = now.indexOfFirst { it.id == tab.id }
                                            val p = place[0]
                                            val out = dragOut
                                            if (out != null && at >= 0 && p != null && p.isAttached && FamilyTabsRules.out(drag.y, size.height.toFloat()))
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
                                        when (FamilyTabsRules.step(drag.x, slotPx, at, now.size)) {
                                            1 -> { m(at, at + 1); drag -= Offset(slotPx, 0f) }
                                            -1 -> { m(at, at - 1); drag += Offset(slotPx, 0f) }
                                        }
                                    }
                                },
                            )
                            .padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (tab.icon != null) Icon(tab.icon, null, tint = fg, modifier = Modifier.padding(end = 6.dp).size(14.dp))
                        Text(tab.title, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1, softWrap = false,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (canClose) hint(closeHint) { CloseMark(fg) { close?.invoke(i) } } else Spacer(Modifier.width(6.dp))
                        if (extras != null) TabMenu(extras, tab.id, menuFor, { menuFor = it }) { extras.ownMenu(i) + reopen(extras) + bringIn(extras) }
                    }
                }
            }
            if (extras != null) guests.forEach { g ->
                key("guest " + g.id) {
                    val on = guestIn == g.id
                    val k = tabs.size + guests.indexOf(g)
                    val fg = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (g.asleep) 0.6f else 1f)
                    Row(
                        Modifier.height(EuTabs.HEIGHT).width(EuTabs.WIDTH).zIndex(if (on) 1f else 0f)
                            .onGloballyPositioned { guestAt[g.id] = it.boundsInWindow() }
                            .then(mark(incomingAt == guests.indexOf(g), incomingAt == guests.size && g == guests.last()))
                            .tabGround(on = on, hovered = hoverId == "guest " + g.id, parted = k > 0 && !lit(k) && !lit(k - 1),
                                fill = MaterialTheme.colorScheme.background, idleFill = null, cutout = false)
                            .pointerInput(g.id) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val e = awaitPointerEvent(PointerEventPass.Initial)
                                        if (e.type == PointerEventType.Enter) { hoverId = "guest " + g.id; continue }
                                        if (e.type == PointerEventType.Exit) { if (hoverId == "guest " + g.id) hoverId = null; continue }
                                        if (e.type != PointerEventType.Press) continue
                                        if (e.buttons.isTertiaryPressed) { e.changes.forEach { it.consume() }; extras.onClose(g.id) }
                                        else if (e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; menuFor = "guest " + g.id }
                                    }
                                }
                            }
                            .clickable(remember { MutableInteractionSource() }, indication = null) { extras.onPick(g.id) }
                            .then(extras.guestDrag(g.id))
                            .padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // the owner's own icon, as a site's in a browser tab (Jim, 2026-12-01)
                        (if (g.iconFile != null) extras.windowIcon(g.iconFile) else extras.guestIcon(g.owner))?.let { androidx.compose.foundation.Image(it, null, Modifier.padding(end = 6.dp).size(14.dp)) }
                        Text(g.title, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1, softWrap = false,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        // something new there: the family's orb in the ✕'s place, the ✕ back under the pointer (as euoffice's unsaved orb)
                        if (g.badge && hoverId != "guest " + g.id) Box(Modifier.padding(start = 4.dp).size(18.dp).drawBehind { drawEuOrb(center, size.minDimension / 2f) })
                        else if (g.fixed) Spacer(Modifier.width(22.dp))
                        else CloseMark(fg) { extras.onClose(g.id) }
                        TabMenu(extras, "guest " + g.id, menuFor, { menuFor = it }) { extras.guestMenu(g.id) + reopen(extras) + bringIn(extras) }
                    }
                }
            }
        }
        if (onNew != null) hint(newHint) {
            Box(
                Modifier.padding(start = 6.dp, bottom = (EuTabs.HEIGHT - EuTabs.NEW) / 2).size(EuTabs.NEW).clip(CircleShape)
                    // a right click: New tab, and the open windows of other programs to bring in (§22)
                    .then(if (extras == null) Modifier else Modifier.pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val e = awaitPointerEvent(PointerEventPass.Initial)
                                if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; extras.plusMenuOpen = true }
                            }
                        }
                    })
                    .clickable { onNew() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "New tab", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
        // the +'s menu (a right click on it, or a tab's "Bring in a window…"): New tab, and the windows to bring in; where
        // there is no +, the windows alone, under the strip's end
        if (extras != null && extras.plusMenuOpen) Box(Modifier.padding(start = if (onNew == null) 6.dp else 0.dp).size(1.dp)) {
            TabMenu(extras, "plus", "plus", { if (it == null) extras.plusMenuOpen = false }) {
                (if (onNew != null) listOf<Pair<String, () -> Unit>>("New tab" to onNew) else emptyList()) + extras.plusMenu()
            }
        }
        }
        extras?.end?.invoke()
    }
}

/** "Reopen closed tab" on a tab's menu, while a tab closed in this window can come back (Ctrl+Shift+T; [ClosedTabs]). */
private fun reopen(extras: StripExtras): List<Pair<String, () -> Unit>> =
    if (extras.closed.isEmpty) emptyList() else listOf(ClosedTabs.REOPEN to { extras.reopenClosed(); Unit })

/** "Bring in a window…" on a tab's menu, where the host can bring one in: the +'s menu, listing the windows. */
private fun bringIn(extras: StripExtras): List<Pair<String, () -> Unit>> =
    if (extras.plusMenu === StripExtras.NONE) emptyList() else listOf("Bring in a window…" to { extras.plusMenuOpen = true })

/** A tab's right-click menu, when its host has one for it. */
@Composable
private fun TabMenu(extras: StripExtras, id: String, open: String?, set: (String?) -> Unit, entries: () -> List<Pair<String, () -> Unit>>) {
    if (open != id) return
    val list = remember(id) { entries() }
    if (list.isEmpty()) { LaunchedEffect(id) { set(null) }; return }
    androidx.compose.runtime.DisposableEffect(id) { extras.menuOpen = true; onDispose { extras.menuOpen = false } }
    androidx.compose.material3.DropdownMenu(true, { set(null) }) {
        list.forEach { (words, run) -> EuMenuItem({ EuLabel(words) }, { set(null); run() }) }
    }
}

/** A tab's ✕: 12 dp drawn, a round 18 dp ground under the pointer (and the press lands on all of it). */
@Composable
private fun CloseMark(tint: Color, onClick: () -> Unit) {
    Box(
        Modifier.padding(start = 4.dp).size(18.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Outlined.Close, contentDescription = "Close tab", tint = tint, modifier = Modifier.size(12.dp)) }
}

/**
 * THE TAB'S GROUND. Chosen: [fill] (or a hole in the band, [cutout]) in the
 * family's shape — top corners round, and at the foot a curve outward on
 * each side, reaching [EuTabs.FOOT] into the neighbours (drawn over them).
 * Under the pointer: a light fill, top corners round. [parted]: the short
 * line on its start edge that parts it from the tab before.
 */
@Composable
private fun Modifier.tabGround(on: Boolean, hovered: Boolean, parted: Boolean, fill: Color, idleFill: Color?, cutout: Boolean): Modifier {
    val hover = MaterialTheme.colorScheme.surfaceContainerHigh
    val line = MaterialTheme.colorScheme.outlineVariant
    return drawBehind {
        if (on) {
            val path = tabShape(size.width, size.height, EuTabs.CORNER.toPx(), EuTabs.FOOT.toPx())
            if (cutout) drawPath(path, Color.Black, blendMode = BlendMode.Clear) else drawPath(path, fill)
            return@drawBehind
        }
        val r = CornerRadius(EuTabs.CORNER.toPx())
        val top = Path().apply {
            addRoundRect(RoundRect(0f, 0f, size.width, size.height, topLeftCornerRadius = r, topRightCornerRadius = r,
                bottomLeftCornerRadius = CornerRadius.Zero, bottomRightCornerRadius = CornerRadius.Zero))
        }
        if (idleFill != null) drawPath(top, idleFill)
        if (hovered) drawPath(top, hover)
        if (parted) {
            val h = size.height / 2f
            drawRect(line, topLeft = Offset(0f, (size.height - h) / 2f), size = Size(1.dp.toPx(), h))
        }
    }
}

/** The chosen tab's outline: [w] × [h], corners [r] at the top, feet [foot] curving out at the bottom. */
fun tabShape(w: Float, h: Float, r: Float, foot: Float): Path = Path().apply {
    moveTo(-foot, h)
    quadraticTo(0f, h, 0f, h - foot)
    lineTo(0f, r)
    quadraticTo(0f, 0f, r, 0f)
    lineTo(w - r, 0f)
    quadraticTo(w, 0f, w, r)
    lineTo(w, h - foot)
    quadraticTo(w, h, w + foot, h)
    close()
}
