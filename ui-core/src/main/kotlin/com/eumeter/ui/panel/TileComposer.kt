package com.eumeter.ui.panel

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuSort
import com.eumeter.look.EuSortButton
import com.eumeter.look.EuSortKey
import com.eumeter.look.EuSwitch
import com.eumeter.look.EuViewOption
import com.eumeter.look.EuViewPick
import com.eumeter.look.rememberEuListView
import com.eumeter.look.rememberEuSort
import com.eumeter.ui.cabinet.FoldGroup
import com.eumeter.ui.cabinet.FoldSearchField
import com.eumeter.ui.cabinet.FoldedGroups
import com.eumeter.ui.cabinet.foldMatches
import com.eumeter.ui.gesture.LocalPointerDialect
import com.eumeter.ui.gesture.PointerDialect
import com.eumeter.ui.goal.GoalBuilderDialog
import com.eumeter.ui.goal.GoalOwner
import com.eumeter.ui.model.FillFrom
import com.eumeter.ui.model.TileBox
import com.eumeter.ui.model.TileCarried
import com.eumeter.ui.model.TileChannel
import com.eumeter.ui.model.TileChannels
import com.eumeter.ui.model.TileChoice
import com.eumeter.ui.model.TileChoices
import com.eumeter.ui.model.TileDrop
import com.eumeter.ui.model.TileFill
import com.eumeter.ui.model.TileJoin
import com.eumeter.ui.model.TileLive
import com.eumeter.ui.model.TileLook
import com.eumeter.ui.model.TilePath
import com.eumeter.ui.model.TileSource
import com.eumeter.ui.model.TileTree
import com.eumeter.ui.model.TileZone
import com.eumeter.ui.model.isJoined
import com.eumeter.ui.model.parts
import com.eumeter.ui.model.resolveTileDrop
import com.eumeter.ui.model.unturned
import com.eumeter.ui.note.LabelTooltip
import com.eumeter.ui.util.contrastingContentColor
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/*
 * THE TILE COMPOSER (docs/TILE_COLOUR_CHANNELS.md section 5; Jim,
 * 2026-12-04: "drag and droppable logic interface … compose any personally
 * desirable combination").
 *
 * At the top, the tile as it would stand with the person's own entries.
 * Under it the two channels, Colour and Bar, each holding what it follows as
 * cards: an ingredient is a card, several put together are a card that holds
 * cards, to any depth. Below (beside, on a wide window) the shelf of every
 * ingredient there is.
 *
 * An ingredient is CARRIED by its grip from the shelf onto a channel (the
 * channel follows it), onto a card (the two are put together, in the way the
 * person then says), or between the cards of a group. A card is carried the
 * same way, to the other channel too, and carried off everything it is taken
 * away. Where a carried thing lands is decided by one pure function
 * ([resolveTileDrop]) and done by another ([TileTree.drop]).
 *
 * EVERY CARRY HAS A TAP (one thumb, or a keyboard): tap an ingredient on the
 * shelf and it is held; then tap a channel or a card. Each card's own row
 * changes it, turns it round or removes it.
 *
 * One implementation for the phone and the desktop.
 */

/** The composer as a window over the settings that opened it. Nothing is changed until Done. */
@Composable
fun TileComposerDialog(
    initial: TileChannels,
    onDismiss: () -> Unit,
    onDone: (TileChannels) -> Unit,
    completeColor: Color,
    incompleteColor: Color,
    name: String,
    unit: String? = null,
    valueRange: Pair<Double, Double>? = null,
    metricId: Long? = null,
    goalOwner: GoalOwner? = null,
    /** The tile as it stands now; a metric's by default, a compound tile's own when that is what is being composed. */
    liveOf: (suspend (Long) -> TileLive?)? = TileChoices.live,
) {
    var channels by remember { mutableStateOf(initial) }
    var past by remember { mutableStateOf(listOf<TileChannels>()) }
    // A tap outside would throw away the work: only Cancel and Done close it.
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(
            shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp).widthIn(max = 1080.dp).fillMaxWidth().fillMaxHeight(),
        ) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Tile look", style = MaterialTheme.typography.titleMedium)
                        if (name.isNotBlank()) Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (past.isNotEmpty()) TextButton(onClick = { channels = past.last(); past = past.dropLast(1) }) { EuLabel("Undo") }
                    TextButton(onClick = onDismiss) { EuLabel("Cancel") }
                    FilledTonalButton(onClick = { onDone(channels) }) { EuLabel("Done") }
                }
                TileComposer(
                    channels, { next -> if (next != channels) { past = (past + channels).takeLast(50); channels = next } },
                    completeColor, incompleteColor, name, Modifier.weight(1f), unit, valueRange, metricId, goalOwner,
                    liveOf = liveOf,
                )
            }
        }
    }
}

/** What the cards need to reach, handed down in one piece. */
private class ComposerEnv(
    val board: TileChannels,
    val drag: TileDragState,
    val set: (TileChannels) -> Unit,
    val land: (TileCarried, TileDrop) -> Unit,
    /** An ingredient taken from the shelf by a tap, waiting to be put somewhere. */
    val held: TileCarried.New?,
    val read: ((TileSource) -> Float)?,
    val unit: String?,
    val valueRange: Pair<Double, Double>?,
)

@Composable
fun TileComposer(
    channels: TileChannels,
    onChange: (TileChannels) -> Unit,
    completeColor: Color,
    incompleteColor: Color,
    name: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    valueRange: Pair<Double, Double>? = null,
    /** The metric on this device, for the live tile; null (a metric not saved yet) shows the look on a slider. */
    metricId: Long? = null,
    goalOwner: GoalOwner? = null,
    drag: TileDragState = rememberTileDragState(),
    /** The metric as it stands now; the engine's own by default. */
    liveOf: (suspend (Long) -> TileLive?)? = TileChoices.live,
) {
    val boardNow by rememberUpdatedState(channels)
    val change by rememberUpdatedState(onChange)
    var asking by remember { mutableStateOf<Pair<TileCarried, TileDrop.Onto>?>(null) }
    var held by remember { mutableStateOf<TileCarried.New?>(null) }

    val choices by produceState(emptyList<TileChoice>()) { value = runCatching { TileChoices.source?.invoke() }.getOrNull() ?: emptyList() }
    val live by produceState<TileLive?>(null, metricId) { value = metricId?.let { id -> runCatching { liveOf?.invoke(id) }.getOrNull() } }
    // Ingredients that follow the clock move without anything being logged.
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(30_000); value = System.currentTimeMillis() } }
    val read = remember(live, now) { live?.reader(now) }

    // A goal of its own, carried from the shelf: built where it was let go, then it lands there.
    var buildAt by remember { mutableStateOf<TileDrop?>(null) }
    fun land(c: TileCarried, d: TileDrop) {
        held = null
        if (c is TileCarried.New && c.toBuild) { buildAt = d; return }
        if (d is TileDrop.Onto) asking = c to d else change(TileTree.drop(boardNow, c, d))
    }
    buildAt?.let { at ->
        if (goalOwner != null) GoalBuilderDialog(
            owner = goalOwner, initial = null, onDismiss = { buildAt = null },
            onDone = { e -> buildAt = null; if (e != null) land(TileCarried.New(TileSource.Expr(e), GOAL_OF_ITS_OWN), at) },
        )
    }
    val env = ComposerEnv(channels, drag, { change(it) }, ::land, held, read, unit, valueRange)

    CompositionLocalProvider(LocalTileChoices provides choices, LocalTileGoalOwner provides goalOwner) {
        val nameOf = nameOfTile()
        BoxWithConstraints(modifier.fillMaxWidth().onGloballyPositioned { drag.container = it }) {
            val wide = maxWidth >= 720.dp
            val scroll = rememberScrollState()
            var viewport by remember { mutableStateOf<LayoutCoordinates?>(null) }
            val edge = with(LocalDensity.current) { 56.dp.toPx() }

            // A card carried to the top or bottom edge brings the rest of the page to it.
            val carrying = drag.carried != null
            LaunchedEffect(carrying) {
                if (!carrying) return@LaunchedEffect
                while (true) {
                    withFrameNanos { }
                    val v = viewport?.takeIf { it.isAttached } ?: continue
                    val c = drag.container?.takeIf { it.isAttached } ?: continue
                    val box = c.localBoundingBoxOf(v)
                    val y = drag.pointer.y
                    val by = when {
                        y < box.top + edge -> -((box.top + edge - y) / edge).coerceAtMost(1f) * 18f
                        y > box.bottom - edge -> ((y - (box.bottom - edge)) / edge).coerceAtMost(1f) * 18f
                        else -> 0f
                    }
                    if (by != 0f && scroll.scrollBy(by) != 0f) drag.moveTo(drag.pointer, boardNow)
                }
            }

            val board: @Composable () -> Unit = {
                LiveTile(channels, live, now, completeColor, incompleteColor, name, unit, nameOf, wide)
                Spacer(Modifier.height(12.dp))
                ChannelZone(env, TileTree.COLOUR)
                Spacer(Modifier.height(10.dp))
                ChannelZone(env, TileTree.BAR)
                // A card carried off both channels is taken away: said while it is so.
                if (drag.carried is TileCarried.Card && drag.drop == TileDrop.Out) Text(
                    "Let go to take it off", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            val shelf: @Composable (Modifier, Boolean) -> Unit = { m, fill ->
                TileShelf(
                    valueRange = valueRange, env = env, modifier = m, fill = fill,
                    onHold = { held = if (held?.source == it.source && held?.label == it.label) null else it },
                    onBoard = { held = null; change(it) },
                )
            }
            // Room under the page for the line that says what is held.
            val foot = if (held != null) 76.dp else 24.dp
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.weight(1f).fillMaxHeight().onGloballyPositioned { viewport = it }
                            .verticalScroll(scroll).padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = foot),
                    ) { board() }
                    Column(Modifier.width(320.dp).fillMaxHeight().padding(end = 16.dp, bottom = 12.dp)) { shelf(Modifier.fillMaxSize(), true) }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().onGloballyPositioned { viewport = it }
                        .verticalScroll(scroll).padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = foot),
                ) {
                    board()
                    Spacer(Modifier.height(18.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Spacer(Modifier.height(10.dp))
                    shelf(Modifier.fillMaxWidth(), false)
                }
            }

            // Held by a tap: where it can go, always in reach, whatever has scrolled away.
            held?.let { h ->
                Surface(
                    shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer, shadowElevation = 6.dp,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp).widthIn(max = 560.dp).fillMaxWidth(),
                ) {
                    Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(h.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Put it on a channel, or tap a card to join it", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = { land(h, TileDrop.Wire(TileTree.COLOUR)) }) { EuLabel("Colour") }
                        TextButton(onClick = { land(h, TileDrop.Wire(TileTree.BAR)) }) { EuLabel("Bar") }
                        TextButton(onClick = { held = null }) { EuLabel("Put back") }
                    }
                }
            }

            // What is being carried, under the pointer.
            drag.carried?.let { c ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shadowElevation = 6.dp,
                    modifier = Modifier.offset { IntOffset(drag.pointer.x.roundToInt() + 14, drag.pointer.y.roundToInt() + 10) }.widthIn(max = 260.dp),
                ) {
                    Text(c.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
        }
    }

    asking?.let { (c, d) ->
        JoinQuestion(
            onPick = { join -> asking = null; change(TileTree.drop(boardNow, c, d, join)) },
            onDismiss = { asking = null },
        )
    }
}

// ── The tile, as it stands ──────────────────────────────────────────────────

@Composable
private fun LiveTile(
    channels: TileChannels,
    live: TileLive?,
    now: Long,
    completeColor: Color,
    incompleteColor: Color,
    name: String,
    unit: String?,
    nameOf: (String) -> String?,
    wide: Boolean,
) {
    val c = MaterialTheme.colorScheme
    val sat = TileTree.channel(channels, TileTree.COLOUR)
    val fill = TileTree.channel(channels, TileTree.BAR)
    var tryAt by remember { mutableStateOf(0.6f) }
    // With the metric's entries, the tile is what it will be; without (a metric not saved yet), a level to try.
    val look = remember(channels, live, now, tryAt) {
        live?.look(channels, now) ?: TileLook(if (sat.on) tryAt else 1f, if (fill.on) TileFill(tryAt, fill.from) else null)
    }
    Surface(shape = RoundedCornerShape(12.dp), color = c.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            val tile: @Composable () -> Unit = {
                val tileColor = lerp(incompleteColor, completeColor, (look.saturation ?: 1f).coerceIn(0f, 1f))
                Box(Modifier.size(width = 148.dp, height = 84.dp)) {
                    CompositionLocalProvider(LocalTileFill provides look.fill?.let { TileFillLook(it, incompleteColor) }) {
                        TileSurface(color = tileColor, modifier = Modifier.fillMaxSize()) {
                            val on = contrastingContentColor(tileColor)
                            Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.SpaceBetween) {
                                Text(name.ifBlank { "Tile" }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelMedium, color = on)
                                live?.latestWords?.let { v ->
                                    Text(v + (unit?.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.titleMedium, color = on)
                                }
                            }
                        }
                    }
                }
            }
            val words: @Composable () -> Unit = {
                // What the look means, in words that can be selected and copied.
                SelectionContainer {
                    Column {
                        Text(
                            if (sat.on) "Colour: " + sat.follow.describe(unit, nameOf).replaceFirstChar { it.lowercase() } + "." else "Colour: steady.",
                            style = MaterialTheme.typography.bodyMedium, color = c.onSurface,
                        )
                        if (fill.on) Text(
                            "Bar: " + fill.follow.describe(unit, nameOf).replaceFirstChar { it.lowercase() } + ", " + fill.from.label.lowercase() + ".",
                            style = MaterialTheme.typography.bodyMedium, color = c.onSurface,
                        )
                    }
                }
                if (live == null) {
                    Spacer(Modifier.height(4.dp))
                    Text("Try it", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                    Slider(value = tryAt, onValueChange = { tryAt = it })
                }
            }
            // Beside the tile where there is room; under it on a phone, where a long sentence would be a thin column.
            if (wide) Row(verticalAlignment = Alignment.CenterVertically) {
                tile()
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) { words() }
            } else {
                tile()
                Spacer(Modifier.height(10.dp))
                words()
            }
        }
    }
}

// ── The channels and their cards ────────────────────────────────────────────

@Composable
private fun ChannelZone(env: ComposerEnv, channel: Int) {
    val c = MaterialTheme.colorScheme
    val drag = env.drag
    val setting = TileTree.channel(env.board, channel)
    val root = TileTree.root(env.board, channel)
    val aimed = drag.carried != null && drag.drop == TileDrop.Wire(channel)
    val held = env.held
    Surface(
        shape = RoundedCornerShape(14.dp), color = c.surfaceContainerLowest,
        border = BorderStroke(if (aimed) 2.dp else 1.dp, if (aimed) c.primary else c.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth().tileZone(drag, channel),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (channel == TileTree.COLOUR) "Colour" else "Bar", style = MaterialTheme.typography.titleSmall, color = c.onSurface)
                    val about = when {
                        aimed -> "Let go and it follows only this"
                        root == null -> if (channel == TileTree.COLOUR) "Steady" else null
                        else -> env.read?.let { "Now at ${com.eumeter.ui.goal.levelPercent(it(root))}%" }
                    }
                    if (about != null) Text(about, style = MaterialTheme.typography.labelSmall, color = if (aimed) c.primary else c.onSurfaceVariant)
                }
                if (held != null) TextButton(onClick = { env.land(held, TileDrop.Wire(channel)) }) { EuLabel("Put it here") }
                EuSwitch(checked = setting.on, onCheckedChange = { env.set(TileTree.switch(env.board, channel, it)) })
            }
            if (channel == TileTree.BAR && setting.on) Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(top = 2.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FillFrom.entries.forEach { f ->
                    LookPill(f.label, setting.from == f) { env.set(TileChannels(env.board.saturation, setting.copy(from = f))) }
                }
            }
            if (root == null) Text(
                "Carry an ingredient here by its grip, or tap one and then here.",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
            ) else {
                Spacer(Modifier.height(4.dp))
                TileNode(env, listOf(channel), root, inGroup = false)
            }
        }
    }
}

/** The gap between two cards; lit where the carried card would be put. */
@Composable
private fun DropLine(on: Boolean) {
    Box(Modifier.fillMaxWidth().height(8.dp), contentAlignment = Alignment.Center) {
        if (on) Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary))
    }
}

@Composable
private fun TileNode(env: ComposerEnv, path: TilePath, source: TileSource, inGroup: Boolean) {
    val c = MaterialTheme.colorScheme
    val drag = env.drag
    val nameOf = nameOfTile()
    val carried = (drag.carried as? TileCarried.Card)?.path == path
    val onto = drag.carried != null && drag.drop == TileDrop.Onto(path)
    val group = source.isJoined
    val held = env.held
    val mouse = LocalPointerDialect.current == PointerDialect.Mouse
    Surface(
        shape = RoundedCornerShape(12.dp),
        // Each level in is a step lighter, so a group reads as holding what is in it.
        color = when (path.size % 3) { 1 -> c.surfaceContainer; 2 -> c.surfaceContainerHigh; else -> c.surfaceContainerLow },
        border = if (onto) BorderStroke(2.dp, c.primary) else if (group) BorderStroke(1.dp, c.outlineVariant.copy(alpha = 0.6f)) else null,
        modifier = Modifier.fillMaxWidth().alpha(if (carried) 0.4f else 1f).tileBox(drag, path, group, inGroup),
    ) {
        Column {
            Row(Modifier.padding(start = 2.dp, end = 4.dp), verticalAlignment = if (group) Alignment.CenterVertically else Alignment.Top) {
                val grip: @Composable () -> Unit = {
                    Box(
                        Modifier.padding(top = if (group) 0.dp else 8.dp).size(32.dp).pointerHoverIcon(PointerIcon.Hand)
                            .tileGrip(drag, path, { env.board }, env.land) { TileCarried.Card(path, source.describe(env.unit, nameOf)) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(EuIcons.Drag, contentDescription = "Drag to move", tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
                }
                if (mouse) LabelTooltip("Drag to move") { grip() } else grip()
                Box(Modifier.weight(1f)) {
                    if (group) GroupHead(env, path, source)
                    // One ingredient: the same row as in the settings (change it, its own numbers, turned round).
                    else Column {
                        PartEditor(
                            part = source, unit = env.unit, valueRange = env.valueRange,
                            onChange = { env.set(TileTree.replace(env.board, path, it)) },
                            onRemove = { env.set(TileTree.remove(env.board, path)) },
                        )
                    }
                    // Holding something from the shelf: a tap on this card joins the two.
                    if (held != null) Box(
                        Modifier.matchParentSize().pointerHoverIcon(PointerIcon.Hand)
                            .clickable(onClickLabel = "Join with what is held") { env.land(held, TileDrop.Onto(path)) },
                    )
                }
            }
            if (group) {
                val kids = source.parts()
                val into = (drag.drop as? TileDrop.Into)?.takeIf { drag.carried != null && it.group == path }
                Column(Modifier.padding(start = 10.dp, end = 8.dp, bottom = 6.dp)) {
                    kids.forEachIndexed { i, kid ->
                        DropLine(into?.index == i)
                        key(i) { TileNode(env, path + i, kid, inGroup = true) }
                    }
                    DropLine(into?.index == kids.size)
                }
            }
            // Where this card stands right now, on the person's own entries.
            env.read?.let { read ->
                val at = read(source)
                Box(Modifier.fillMaxWidth().height(3.dp).background(c.surfaceContainerHighest)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(at).background(c.primary.copy(alpha = 0.7f)))
                }
            }
        }
    }
}

@Composable
private fun GroupHead(env: ComposerEnv, path: TilePath, source: TileSource) {
    val c = MaterialTheme.colorScheme
    val (plain, turned) = source.unturned()
    val join = TileJoin.of(plain) ?: return
    var joins by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box {
            // The way they are put together, as a word to tap.
            Surface(
                shape = RoundedCornerShape(50), color = c.secondaryContainer, contentColor = c.onSecondaryContainer,
                modifier = Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClickLabel = "Put together another way") { joins = true },
            ) {
                Text(join.head, style = MaterialTheme.typography.labelMedium, maxLines = 1, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }
            DropdownMenu(expanded = joins, onDismissRequest = { joins = false }) {
                TileJoin.entries.forEach { j ->
                    EuMenuItem(text = { Column { EuLabel(j.label); Text(j.about, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant) } },
                        onClick = { joins = false; env.set(TileTree.rejoin(env.board, path, j)) })
                }
            }
        }
        if (turned) Text("turned round", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
        Spacer(Modifier.weight(1f))
        Box {
            LabelTooltip("More") {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                    Icon(EuIcons.More, contentDescription = "More", tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                EuMenuItem(text = { EuLabel(if (turned) "Turn back" else "Turn round") }, onClick = { menu = false; env.set(TileTree.turn(env.board, path)) })
                EuMenuItem(text = { EuLabel("Add an ingredient") }, onClick = {
                    menu = false; env.set(TileTree.insert(env.board, path, source.parts().size, TileSource.Active))
                })
                EuMenuItem(text = { EuLabel("Remove") }, onClick = { menu = false; env.set(TileTree.remove(env.board, path)) })
            }
        }
    }
}

/** One card was put onto another: how are the two put together? */
@Composable
private fun JoinQuestion(onPick: (TileJoin) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Put these two together") },
        text = {
            Column {
                TileJoin.entries.forEach { j ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).pointerHoverIcon(PointerIcon.Hand)
                            .clickable { onPick(j) }.padding(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(j.label, style = MaterialTheme.typography.bodyLarge)
                        Text(j.about, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

// ── The shelf ───────────────────────────────────────────────────────────────

/** One thing on the composer's shelf: an ingredient to carry, a whole look to start from, or the goal builder. */
private class ShelfItem(
    val key: String, val group: String, val name: String, val detail: String, val order: Int,
    val source: (() -> TileSource)? = null,
    val board: TileChannels? = null,
)

private const val SUGGESTED = "Suggested"
private const val GOAL_OF_ITS_OWN = "A goal of its own"

/** The shelf row for a goal of its own, as its grip is known to the carry (a test's pointer starts from it). */
const val TILE_SHELF_GOAL_KEY = BUILD_GOAL

private fun suggested(): List<ShelfItem> = listOf(
    ShelfItem("s:bar-fresh", SUGGESTED, "Progress as the bar, freshness as the colour", "The bar fills toward the goal; the colour fades over a day since the last entry", 0,
        board = TileChannels(TileChannel(follow = TileSource.Fresh(24.0)), TileChannel(on = true))),
    ShelfItem("s:bar-time", SUGGESTED, "The period as the bar, the goal as the colour", "The bar fills as the period runs; the colour follows the goal", 1,
        board = TileChannels(null, TileChannel(on = true, follow = TileSource.PeriodPassed))),
    ShelfItem("s:bar-only", SUGGESTED, "A bar on a steady colour", "The bar fills toward the goal; the colour does not move", 2,
        board = TileChannels(TileChannel(on = false), TileChannel(on = true))),
    ShelfItem("s:plain", SUGGESTED, "As every tile starts", "The colour follows the goal; no bar", 3, board = TileChannels.DEFAULT),
)

private val TileShelfSortKeys = listOf(EuSortKey("order", "In order", directed = false), EuSortKey("name", "Name"))

@Composable
private fun TileShelf(
    valueRange: Pair<Double, Double>?,
    env: ComposerEnv,
    modifier: Modifier,
    fill: Boolean,
    onHold: (TileCarried.New) -> Unit,
    onBoard: (TileChannels) -> Unit,
    maxHeight: Dp = 420.dp,
) {
    val c = MaterialTheme.colorScheme
    val choices = LocalTileChoices.current
    val owner = LocalTileGoalOwner.current
    var building by remember { mutableStateOf(false) }
    if (building && owner != null) GoalBuilderDialog(
        owner = owner, initial = null, onDismiss = { building = false },
        onDone = { e -> building = false; if (e != null) onHold(TileCarried.New(TileSource.Expr(e), GOAL_OF_ITS_OWN)) },
    )
    val all = remember(valueRange, choices, owner != null) {
        var n = 10
        suggested() + ingredients(valueRange).flatMap { i ->
            listOfNotNull(
                ShelfItem(i.key, i.group, i.name, i.detail, n++, source = i.make),
                // Beside the goal's own two, where a goal belongs.
                if (i.key == "met" && owner != null) ShelfItem(BUILD_GOAL, "Goal", GOAL_OF_ITS_OWN, "Built for this look only; the metric's own goal stays as it is", n++) else null,
            )
        } + choices.map { ch ->
            // The tiles in place order, then the record's metrics that are on no tile, each in its own closed group.
            ShelfItem("of:" + ch.uid, otherGroup(ch), ch.name, otherDetail(ch, "once it is placed"), n++, source = { TileSource.Of(ch.uid, ch.first) })
        }
    }
    var query by remember { mutableStateOf("") }
    val listView = rememberEuListView("tile-shelf", defaultList = false)
    val sort = rememberEuSort("tile-shelf", TileShelfSortKeys, EuSort("order", true))
    fun matches(i: ShelfItem) = foldMatches(query, i.name, i.detail, i.group)
    val mouse = LocalPointerDialect.current == PointerDialect.Mouse

    val row: @Composable (ShelfItem) -> Unit = { item ->
        val make = item.source
        // What a grip on this row carries: the ingredient, or (a goal of its own) one still to be built where it lands.
        val carry: (() -> TileCarried.New)? = when {
            make != null -> ({ TileCarried.New(make(), item.name) })
            item.key == BUILD_GOAL -> ({ TileCarried.New(TileSource.Goal, item.name, toBuild = true) })
            else -> null
        }
        val isHeld = make != null && env.held?.label == item.name
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(if (isHeld) c.secondaryContainer else Color.Transparent)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(onClickLabel = if (make != null) "Hold" else "Use") {
                    when {
                        item.board != null -> onBoard(item.board)
                        make != null -> onHold(TileCarried.New(make(), item.name))
                        else -> building = true
                    }
                },
        ) {
            if (carry != null) {
                val grip: @Composable () -> Unit = {
                    Box(
                        Modifier.size(32.dp).tileGrip(env.drag, item.key, { env.board }, env.land) { carry() },
                        contentAlignment = Alignment.Center,
                    ) { Icon(EuIcons.Drag, contentDescription = "Drag onto the tile", tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
                }
                if (mouse) LabelTooltip("Drag onto the tile") { grip() } else grip()
            } else Spacer(Modifier.size(width = 8.dp, height = 32.dp))
            Column(Modifier.weight(1f).padding(top = 6.dp, bottom = 6.dp, end = 8.dp)) {
                Text(item.name, style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(item.detail, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Ingredients", style = MaterialTheme.typography.titleSmall, color = c.onSurface, modifier = Modifier.weight(1f))
            if (listView.value) EuSortButton(sort.value, TileShelfSortKeys, { sort.set(it) })
            EuViewPick(
                listOf(EuViewOption(false, EuIcons.Browse, "In groups"), EuViewOption(true, EuIcons.ListView, "As a list")),
                listView.value, { listView.set(it) },
                tooltip = { label, content -> LabelTooltip(label) { content() } },
            )
        }
        Spacer(Modifier.height(8.dp))
        FoldSearchField(query, { query = it }, placeholder = "Find an ingredient")
        Spacer(Modifier.height(4.dp))
        val body = if (fill) Modifier.weight(1f) else Modifier
        if (!listView.value) {
            // The shelf's own order of groups, the suggested looks first and open; the rest closed until opened.
            val groups = all.filter(::matches).groupBy { it.group }.map { (g, items) -> FoldGroup(g, g, items, startsOpen = g == SUGGESTED) }
            FoldedGroups(groups, query, { it.key }, body, maxHeight = if (fill) Dp.Infinity else maxHeight, noMatchText = "No ingredient matches.", row = row)
        } else {
            val shown = all.filter(::matches)
            val sorted = when (sort.value.key) {
                "name" -> shown.sortedBy { it.name.lowercase() }.let { if (sort.value.ascending) it else it.reversed() }
                else -> shown.sortedBy { it.order }
            }
            LazyColumn(body.fillMaxWidth().heightIn(max = if (fill) Dp.Infinity else maxHeight)) {
                if (sorted.isEmpty()) item("none") {
                    Text("No ingredient matches.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                }
                items(sorted, key = { it.key }) { row(it) }
            }
        }
    }
}

// ── Carrying ────────────────────────────────────────────────────────────────

/**
 * The carry in progress, held above the composer so the channels, the shelf
 * and a test can all see it. Places are in the coordinates of [container]
 * (the composer's outer box).
 */
class TileDragState {
    var container: LayoutCoordinates? = null

    // Each card's layout, asked for its place only when a drop is being decided:
    // a place read then is right however the page has scrolled since.
    private class Placed(val at: LayoutCoordinates, val flags: () -> Pair<Boolean, Boolean>)
    private val placed = HashMap<TilePath, Placed>()
    private val zones = HashMap<Int, LayoutCoordinates>()

    fun place(path: TilePath, at: LayoutCoordinates, flags: () -> Pair<Boolean, Boolean>) { placed[path] = Placed(at, flags) }
    fun forget(path: TilePath) { placed.remove(path) }
    fun zone(channel: Int, at: LayoutCoordinates) { zones[channel] = at }

    /** Every grip on screen by what it carries (a card's path, a shelf row's key), so a carry can be started from outside: a test's pointer. */
    val grips = HashMap<Any?, LayoutCoordinates>()

    /** The middle of the grip for [key], in the composer's coordinates. */
    fun gripCentre(key: Any?): Offset? {
        val g = grips[key]?.takeIf { it.isAttached } ?: return null
        return inContainer(g, Offset(g.size.width / 2f, g.size.height / 2f))
    }

    /** Where every card is now, in the composer's coordinates. */
    fun boxes(): List<TileBox> {
        val c = container?.takeIf { it.isAttached } ?: return emptyList()
        return placed.mapNotNull { (path, p) ->
            if (!p.at.isAttached) return@mapNotNull null
            val r = c.localBoundingBoxOf(p.at, clipBounds = false)
            val (group, inGroup) = p.flags()
            TileBox(path, r.left, r.top, r.right, r.bottom, group, inGroup)
        }
    }

    /** Where each channel is now, in the composer's coordinates. */
    fun zones(): List<TileZone> {
        val c = container?.takeIf { it.isAttached } ?: return emptyList()
        return zones.mapNotNull { (ch, at) ->
            if (!at.isAttached) return@mapNotNull null
            val r = c.localBoundingBoxOf(at, clipBounds = false)
            TileZone(ch, r.left, r.top, r.right, r.bottom)
        }
    }

    var carried by mutableStateOf<TileCarried?>(null)
        private set
    var pointer by mutableStateOf(Offset.Zero)
        private set
    var drop by mutableStateOf<TileDrop?>(null)
        private set

    fun start(what: TileCarried, at: Offset) { carried = what; pointer = at; drop = null }

    fun moveTo(at: Offset, board: TileChannels) {
        val c = carried ?: return
        pointer = at
        val d = resolveTileDrop(boxes(), zones(), at.x, at.y, (c as? TileCarried.Card)?.path)
        // A landing that would change nothing is not offered as one. (What is still to be built cannot be judged so.)
        drop = d?.takeIf { d is TileDrop.Onto || (c is TileCarried.New && c.toBuild) || TileTree.drop(board, c, d) != board }
    }

    /** Lets go: the carried thing and where it would land, both cleared. */
    fun end(): Pair<TileCarried, TileDrop>? {
        val c = carried
        val d = drop
        carried = null; drop = null
        return if (c != null && d != null) c to d else null
    }

    fun cancel() { carried = null; drop = null }

    /** A point given in [from]'s own coordinates, in the composer's. */
    fun inContainer(from: LayoutCoordinates?, local: Offset): Offset? {
        val c = container ?: return null
        if (from == null || !from.isAttached || !c.isAttached) return null
        return c.localPositionOf(from, local)
    }
}

@Composable
fun rememberTileDragState(): TileDragState = remember { TileDragState() }

/** Tells the carry where this card is, and forgets it when the card goes. */
private fun Modifier.tileBox(drag: TileDragState, path: TilePath, isGroup: Boolean, inGroup: Boolean): Modifier = composed {
    DisposableEffect(path) { onDispose { drag.forget(path) } }
    val flags = rememberUpdatedState(isGroup to inGroup)
    onGloballyPositioned { drag.place(path, it) { flags.value } }
}

private fun Modifier.tileZone(drag: TileDragState, channel: Int): Modifier = onGloballyPositioned { drag.zone(channel, it) }

/** A grip: dragging from it carries [what] until it is let go. */
private fun Modifier.tileGrip(
    drag: TileDragState,
    key: Any?,
    board: () -> TileChannels,
    land: (TileCarried, TileDrop) -> Unit,
    what: () -> TileCarried,
): Modifier = composed {
    val at = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val whatNow by rememberUpdatedState(what)
    val boardNow by rememberUpdatedState(board)
    val landNow by rememberUpdatedState(land)
    DisposableEffect(key) { onDispose { drag.grips.remove(key) } }
    onGloballyPositioned { at[0] = it; drag.grips[key] = it }.pointerInput(key) {
        detectDragGestures(
            onDragStart = { p -> drag.inContainer(at[0], p)?.let { drag.start(whatNow(), it) } },
            onDrag = { change, _ ->
                change.consume()
                drag.inContainer(at[0], change.position)?.let { drag.moveTo(it, boardNow()) }
            },
            onDragEnd = { drag.end()?.let { (c, d) -> landNow(c, d) } },
            onDragCancel = { drag.cancel() },
        )
    }
}
