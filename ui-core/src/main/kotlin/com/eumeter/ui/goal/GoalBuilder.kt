package com.eumeter.ui.goal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.ui.gesture.LocalPointerDialect
import com.eumeter.ui.gesture.PointerDialect
import com.eumeter.ui.model.GoalExpr
import com.eumeter.ui.model.GoalResult
import com.eumeter.ui.note.LabelTooltip
import kotlin.math.roundToInt

/*
 * THE GOAL BUILDER (docs/GOAL_LOGIC_SPEC.md Part 10): a goal as a tree of
 * cards. A condition is a card that reads as a line of words with its
 * numbers and choices in it; a group ("all of" / "any of") is a card that
 * holds cards. Cards are carried by their grip to another place (GoalDrag),
 * and everything a drag does is also in each card's menu. Under the tree is
 * the shelf of every condition there is (GoalShelf).
 *
 * One implementation for the phone and the desktop, as every shared screen
 * of eumeter's: the hosts hand it the goal, what it belongs to, and (where
 * they have the entries) a way to ask whether a goal is met right now.
 */

/** What the cards need to reach, handed down the tree in one piece. */
internal class GoalEnv(
    val root: GoalExpr?,
    val owner: GoalOwner,
    val drag: GoalDragState,
    val set: (GoalExpr?) -> Unit,
    val land: (GoalCarried, GoalDrop) -> Unit,
    val pickFor: (GoalPick) -> Unit,
    val moveInto: (GoalPath) -> Unit,
)

/** What the condition picker was opened for. */
internal sealed class GoalPick {
    /** A new condition for the node at [path] (into a group, or beside anything else). */
    data class AddAt(val path: GoalPath) : GoalPick()

    /** Another kind for the condition at [path]. */
    data class Change(val path: GoalPath) : GoalPick()
}

@Composable
fun GoalBuilder(
    expr: GoalExpr?,
    onChange: (GoalExpr?) -> Unit,
    owner: GoalOwner,
    modifier: Modifier = Modifier,
    /** Is this goal met right now? Null where the host has no entries to judge it on. */
    result: ((GoalExpr) -> GoalResult?)? = null,
    drag: GoalDragState = rememberGoalDragState(),
) {
    val rootNow by rememberUpdatedState(expr)
    val change by rememberUpdatedState(onChange)
    var asking by remember { mutableStateOf<Pair<GoalCarried, GoalDrop.Onto>?>(null) }
    var picking by remember { mutableStateOf<GoalPick?>(null) }
    var movingInto by remember { mutableStateOf<GoalPath?>(null) }

    fun land(c: GoalCarried, d: GoalDrop) {
        if (d is GoalDrop.Onto) asking = c to d else change(applyDrop(rootNow, c, d, owner))
    }
    fun addFromShelf(kind: GoalAtomKind, about: GoalMetricInfo?) {
        change(GoalTree.add(rootNow, newCondition(kind, owner, GoalContext(), about)))
    }
    val env = GoalEnv(expr, owner, drag, { change(it) }, ::land, { picking = it }, { movingInto = it })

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
                if (by != 0f && scroll.scrollBy(by) != 0f) drag.moveTo(drag.pointer, rootNow, owner)
            }
        }

        val tree: @Composable () -> Unit = {
            GoalReadout(expr, owner, result)
            Spacer(Modifier.height(10.dp))
            GoalTreeArea(env)
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier.weight(1f).fillMaxHeight().onGloballyPositioned { viewport = it }
                        .verticalScroll(scroll).padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
                ) { tree() }
                Column(Modifier.width(320.dp).fillMaxHeight().padding(end = 16.dp, bottom = 12.dp)) {
                    GoalShelf(owner, ::addFromShelf, Modifier.fillMaxSize(), drag = drag, env = env, fill = true)
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize().onGloballyPositioned { viewport = it }
                    .verticalScroll(scroll).padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
            ) {
                tree()
                Spacer(Modifier.height(18.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(10.dp))
                GoalShelf(owner, ::addFromShelf, Modifier.fillMaxWidth(), drag = drag, env = env)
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

    asking?.let { (c, d) ->
        GoalAllOrAny(
            onPick = { any -> asking = null; change(applyDrop(rootNow, c, d, owner, any)) },
            onDismiss = { asking = null },
        )
    }
    picking?.let { pick ->
        GoalPickerDialog(
            owner, title = if (pick is GoalPick.Change) "Change to" else "Add a condition",
            onDismiss = { picking = null },
        ) { kind, about ->
            picking = null
            val root = rootNow
            when (pick) {
                is GoalPick.AddAt -> {
                    val at = GoalTree.at(root, pick.path)
                    // Beside a single condition the new one shares its surroundings; in a group it is inside it.
                    val ctx = contextAt(root, if (at?.isGroup == true) pick.path else pick.path.dropLast(1))
                    change(GoalTree.addAt(root, pick.path, newCondition(kind, owner, ctx, about)))
                }
                is GoalPick.Change -> if (root != null) {
                    val ctx = contextAt(root, pick.path.dropLast(1))
                    val from = GoalTree.at(root, pick.path)
                    if (from != null) {
                        val to = if (kind.group == GoalShelfGroup.MEMBERS || (owner.compound && ctx.aboutId == null)) newCondition(kind, owner, ctx, about)
                        else GoalAtoms.convert(from, kind, owner, ctx.aboutId?.let { owner.member(it) } ?: owner.owner, ctx.inSub != null)
                        change(GoalTree.replace(root, pick.path, to))
                    }
                }
            }
        }
    }
    movingInto?.let { from ->
        GoalMoveIntoDialog(expr, from, owner, onDismiss = { movingInto = null }) { group ->
            movingInto = null
            rootNow?.let { r -> change(GoalTree.move(r, from, group, GoalTree.at(r, group)?.kids()?.size ?: 0)) }
        }
    }
}

// ── The line of words, and whether it is met ────────────────────────────────

@Composable
private fun GoalReadout(expr: GoalExpr?, owner: GoalOwner, result: ((GoalExpr) -> GoalResult?)?) {
    val c = MaterialTheme.colorScheme
    val words = remember(expr, owner) { GoalEnglish.words(expr, owner) }
    Surface(shape = RoundedCornerShape(12.dp), color = c.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            // The words are what the goal means: they can be selected and copied.
            SelectionContainer {
                val outline = words.outline
                if (outline == null) Text(words.sentence, style = MaterialTheme.typography.bodyLarge, color = c.onSurface)
                else Column {
                    outline.forEach { line ->
                        Text(line.text, style = MaterialTheme.typography.bodyMedium, color = c.onSurface,
                            modifier = Modifier.padding(start = (line.indent * 14).dp, top = 1.dp, bottom = 1.dp))
                    }
                }
            }
            words.advice?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            }
            val now = remember(expr, result) { expr?.let { e -> result?.invoke(e) } }
            if (now != null) {
                Spacer(Modifier.height(10.dp))
                GoalNowBar(now.met, now.saturation, Modifier.fillMaxWidth())
            }
        }
    }
}

/** The percent an UNMET goal prints: rounded, and never 100 (it is not met). */
fun unmetPercent(progress: Float): Int = (progress.coerceIn(0f, 1f) * 100).roundToInt().coerceAtMost(99)

/**
 * A level (0..1) as the whole percent printed beside it: 100 only when full and 0 only when empty
 * (2026-12-08, second pass: the information tile and the look editor read "100%" at 99.6%, of a goal not met).
 */
fun levelPercent(level: Float): Int {
    val l = level.coerceIn(0f, 1f)
    return when {
        l >= 1f -> 100
        l <= 0f -> 0
        else -> (l * 100).roundToInt().coerceIn(1, 99)
    }
}

/**
 * How much of the bar is drawn. A met goal is a full bar: the level handed in may be the DIMMED colour level
 * (0.85 for "met over its window, not done today"), and the dim is a colour, never a length
 * (2026-12-08, second pass: a met goal drew an 85% bar beside "Met").
 */
fun goalBarFraction(met: Boolean, saturation: Float): Float = if (met) 1f else saturation.coerceIn(0f, 1f)

/** Met or not, and how far along: a word and a small bar. */
@Composable
fun GoalNowBar(met: Boolean, saturation: Float, modifier: Modifier = Modifier, words: Boolean = true) {
    val c = MaterialTheme.colorScheme
    val at = goalBarFraction(met, saturation)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.then(if (words) Modifier.weight(1f) else Modifier.fillMaxWidth()).height(6.dp).clip(RoundedCornerShape(50)).background(c.surfaceContainerHighest)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(at).clip(RoundedCornerShape(50)).background(if (met) c.primary else c.primary.copy(alpha = 0.55f)))
        }
        if (words) {
            Spacer(Modifier.width(10.dp))
            Text(
                // A goal that is not met never reads 100%: 99.5% and up rounded to it (2026-12-08).
                if (met) "Met" else "Not met yet · ${unmetPercent(at)}%",
                style = MaterialTheme.typography.labelMedium, color = if (met) c.primary else c.onSurfaceVariant,
            )
        }
    }
}

// ── The tree ────────────────────────────────────────────────────────────────

@Composable
private fun GoalTreeArea(env: GoalEnv) {
    val c = MaterialTheme.colorScheme
    val root = env.root
    if (root == null) {
        Surface(shape = RoundedCornerShape(12.dp), color = Color.Transparent, border = BorderStroke(1.dp, c.outlineVariant), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text("Take a condition from below, or drag one here.", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = { env.pickFor(GoalPick.AddAt(emptyList())) }) { EuLabel("+ Add condition") }
            }
        }
        return
    }
    GoalNode(env, emptyList(), root, GoalContext(), inGroup = false)
    // One condition alone: adding another makes the two a group (Part 10.2).
    if (!root.isGroup) {
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = { env.pickFor(GoalPick.AddAt(emptyList())) }) { EuLabel("+ Add condition") }
    }
    // The carried card would go to the top level: said where it would arrive.
    DropLine(env.drag.drop == GoalDrop.Root && env.drag.carried != null)
}

/** The gap between two cards; lit where the carried card would be put. */
@Composable
private fun DropLine(on: Boolean) {
    Box(Modifier.fillMaxWidth().height(8.dp), contentAlignment = Alignment.Center) {
        if (on) Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary))
    }
}

@Composable
private fun GoalNode(env: GoalEnv, path: GoalPath, e: GoalExpr, ctx: GoalContext, inGroup: Boolean) {
    val c = MaterialTheme.colorScheme
    val drag = env.drag
    val carried = (drag.carried as? GoalCarried.Card)?.path == path
    val onto = drag.carried != null && drag.drop == GoalDrop.Onto(path)
    val group = e.isGroup
    Surface(
        shape = RoundedCornerShape(12.dp),
        // Each level in is a step lighter, so a group reads as holding what is in it.
        color = when (path.size % 3) { 0 -> c.surfaceContainer; 1 -> c.surfaceContainerHigh; else -> c.surfaceContainerLow },
        border = if (onto) BorderStroke(2.dp, c.primary) else if (group) BorderStroke(1.dp, c.outlineVariant.copy(alpha = 0.6f)) else null,
        modifier = Modifier.fillMaxWidth().alpha(if (carried) 0.4f else 1f).goalBox(drag, path, group, inGroup),
    ) {
        Column(Modifier.padding(start = 6.dp, end = 4.dp, top = 2.dp, bottom = 8.dp)) {
            if (group) GroupCard(env, path, e, ctx) else AtomCard(env, path, e, ctx)
        }
    }
}

@Composable
private fun CardHead(env: GoalEnv, path: GoalPath, e: GoalExpr, title: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    val root = env.root ?: return
    var menu by remember { mutableStateOf(false) }
    val mouse = LocalPointerDialect.current == PointerDialect.Mouse
    Row(verticalAlignment = Alignment.CenterVertically) {
        // The root has nowhere to be carried to.
        if (path.isNotEmpty()) {
            val grip: @Composable () -> Unit = {
                Box(
                    Modifier.size(32.dp).pointerHoverIcon(PointerIcon.Hand)
                        .goalGrip(env.drag, env, path) { GoalCarried.Card(path, GoalEnglish.label(e, env.owner)) },
                    contentAlignment = Alignment.Center,
                ) { Icon(EuIcons.Drag, contentDescription = "Drag to move", tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
            }
            if (mouse) LabelTooltip("Drag to move") { grip() } else grip()
        } else Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) { title() }
        Box {
            LabelTooltip("More") {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                    Icon(EuIcons.More, contentDescription = "More", tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                @Composable
                fun item(label: String, enabled: Boolean = true, run: () -> Unit) =
                    EuMenuItem(text = { EuLabel(label) }, enabled = enabled, onClick = { menu = false; run() })
                if (path.isNotEmpty()) {
                    if (GoalTree.canShift(root, path, -1)) item("Move up") { env.set(GoalTree.shift(root, path, -1)) }
                    if (GoalTree.canShift(root, path, 1)) item("Move down") { env.set(GoalTree.shift(root, path, 1)) }
                    if (GoalTree.groupsFor(root, path).isNotEmpty()) item("Move into…") { env.moveInto(path) }
                    if (path.size > 1 && !root.isGroup) item("Move to the top level") { env.set(GoalTree.moveToRoot(root, path)) }
                }
                if (e.isGroup) item("Add condition") { env.pickFor(GoalPick.AddAt(path)) }
                else item("Change condition…") { env.pickFor(GoalPick.Change(path)) }
                item("Wrap in a group") { env.set(GoalTree.wrap(root, path)) }
                item("Duplicate") { env.set(GoalTree.duplicate(root, path)) }
                item("Delete") { env.set(GoalTree.remove(root, path)) }
            }
        }
    }
}

@Composable
private fun GroupCard(env: GoalEnv, path: GoalPath, e: GoalExpr, ctx: GoalContext) {
    val root = env.root ?: return
    val drag = env.drag
    CardHead(env, path, e) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Tapping the other word flips the group (Part 10.2).
            GoalEither("All of", "Any of", e is GoalExpr.And) { env.set(GoalTree.flip(root, path)) }
        }
    }
    val kids = e.kids()
    val into = (drag.drop as? GoalDrop.Into)?.takeIf { drag.carried != null && it.group == path }
    Column(Modifier.padding(start = 4.dp, end = 4.dp)) {
        kids.forEachIndexed { i, kid ->
            DropLine(into?.index == i)
            key(i) { GoalNode(env, path + i, kid, ctx, inGroup = true) }
        }
        DropLine(into?.index == kids.size)
    }
    TextButton(onClick = { env.pickFor(GoalPick.AddAt(path)) }) { EuLabel("+ Add condition") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AtomCard(env: GoalEnv, path: GoalPath, e: GoalExpr, ctx: GoalContext) {
    val c = MaterialTheme.colorScheme
    val root = env.root ?: return
    val owner = env.owner
    val about = ctx.aboutId?.let { owner.member(it) } ?: owner.owner
    val scale = owner.scaleOf(about)
    val unit = owner.unitOf(about)
    val inSub = ctx.inSub
    fun set(next: GoalExpr) = env.set(GoalTree.replace(root, path, next))
    val kind = GoalAtomKind.of(e)

    // What a card keeps behind "More": skipped days, counting only some entries. Open when something is set there.
    val extras = when (e) {
        is GoalExpr.BoolSubPeriodFrequency -> e.excludeFilter != null
        is GoalExpr.NumSubPeriodFrequency -> e.excludeFilter != null
        is GoalExpr.StrSubPeriodFrequency -> e.excludeFilter != null
        is GoalExpr.NumCount -> e.valueFilter != null
        is GoalExpr.StrCount -> e.valueFilter != null
        else -> null
    }
    var more by remember(path) { mutableStateOf(extras == true) }

    CardHead(env, path, e) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                kind?.label.orEmpty(), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            if (extras != null) TextButton(onClick = { more = !more }) { EuLabel(if (more) "Less" else "More") }
        }
    }

    Column(Modifier.padding(start = 8.dp, end = 6.dp)) {
        val line = Arrangement.spacedBy(6.dp)
        FlowRow(horizontalArrangement = line, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when (e) {
                is GoalExpr.BoolInPeriod -> {
                    GoalWord("Latest entry is")
                    GoalEither("Yes", "No", e.target) { set(e.copy(target = it)) }
                    GoalPeriodChip(e.period, { set(e.copy(period = it)) }, owner, inSub)
                    GoalPeriodDetail(e.period) { set(e.copy(period = it)) }
                }
                is GoalExpr.BoolCount -> {
                    GoalWord("Logged")
                    GoalEither("Yes", "No", e.target) { set(e.copy(target = it)) }
                    GoalWord("at least")
                    GoalCount(e.count, { set(e.copy(count = it)) }, "How many times")
                    GoalWord(if (e.count == 1) "time" else "times")
                    GoalPeriodChip(e.period, { set(e.copy(period = it)) }, owner, inSub)
                    GoalPeriodDetail(e.period) { set(e.copy(period = it)) }
                }
                is GoalExpr.BoolSubPeriodFrequency -> {
                    GoalEither("Yes", "No", e.target) { set(e.copy(target = it)) }
                    GoalWord("on at least")
                    GoalCount(e.count, { set(e.copy(count = it)) }, "How many")
                    GoalSliceChip(e.subPeriod, e.count) { set(e.copy(subPeriod = it)) }
                    GoalPeriodChip(e.period, { set(e.copy(period = it)) }, owner, inSub)
                    GoalPeriodDetail(e.period) { set(e.copy(period = it)) }
                }
                is GoalExpr.NumLatest -> {
                    GoalWord("Latest value")
                    GoalEither("at least", "at most", e.direction == "over") { set(e.copy(direction = if (it) "over" else "under")) }
                    GoalNumberField(e.threshold / scale, { set(e.copy(threshold = it * scale)) }, "Value")
                    unit?.let { GoalWord(it) }
                    GoalPeriodChip(e.period, { set(e.copy(period = it)) }, owner, inSub)
                    GoalPeriodDetail(e.period) { set(e.copy(period = it)) }
                }
                is GoalExpr.NumSum -> {
                    GoalWord("Total at least")
                    GoalNumberField(e.target / scale, { set(e.copy(target = it * scale)) }, "Total")
                    unit?.let { GoalWord(it) }
                    GoalPeriodChip(e.period, { set(e.copy(period = it)) }, owner, inSub)
                    GoalPeriodDetail(e.period) { set(e.copy(period = it)) }
                }
                is GoalExpr.NumCount -> {
                    GoalWord("Logged at least")
                    GoalCount(e.count, { set(e.copy(count = it)) }, "How many times")
                    GoalWord(if (e.count == 1) "time" else "times")
                    GoalPeriodChip(e.period, { set(e.copy(period = it)) }, owner, inSub)
                    GoalPeriodDetail(e.period) { set(e.copy(period = it)) }
                }
                is GoalExpr.NumAverage -> {
                    GoalWord("Average")
                    GoalEither("at least", "at most", e.direction == "over") { set(e.copy(direction = if (it) "over" else "under")) }
                    GoalNumberField(e.threshold / scale, { set(e.copy(threshold = it * scale)) }, "Average")
                    unit?.let { GoalWord(it) }
                    GoalPeriodChip(e.period, { set(e.copy(period = it)) }, owner, inSub)
                    GoalPeriodDetail(e.period) { set(e.copy(period = it)) }
                }
                is GoalExpr.NumSubPeriodFrequency -> {
                    GoalWord("On at least")
                    GoalCount(e.count, { set(e.copy(count = it)) }, "How many")
                    GoalSliceChip(e.subPeriod, e.count) { set(e.copy(subPeriod = it)) }
                    GoalPeriodChip(e.period, { set(e.copy(period = it)) }, owner, inSub)
                    GoalPeriodDetail(e.period) { set(e.copy(period = it)) }
                }
                is GoalExpr.StrCount -> {
                    GoalWord("Logged at least")
                    GoalCount(e.count, { set(e.copy(count = it)) }, "How many times")
                    GoalWord(if (e.count == 1) "time" else "times")
                    GoalPeriodChip(e.period, { set(e.copy(period = it)) }, owner, inSub)
                    GoalPeriodDetail(e.period) { set(e.copy(period = it)) }
                }
                is GoalExpr.StrLatestIs -> {
                    GoalWord("Latest entry is")
                    GoalAnswers(e.values, { set(e.copy(values = it)) }, about?.options.orEmpty())
                    GoalPeriodChip(e.period, { set(e.copy(period = it)) }, owner, inSub)
                    GoalPeriodDetail(e.period) { set(e.copy(period = it)) }
                }
                is GoalExpr.StrSubPeriodFrequency -> {
                    GoalWord("On at least")
                    GoalCount(e.count, { set(e.copy(count = it)) }, "How many")
                    GoalSliceChip(e.subPeriod, e.count) { set(e.copy(subPeriod = it)) }
                    GoalPeriodChip(e.period, { set(e.copy(period = it)) }, owner, inSub)
                    GoalPeriodDetail(e.period) { set(e.copy(period = it)) }
                }
                is GoalExpr.ConstituentSat -> {
                    GoalMemberChip(owner, e.metricId) { set(e.copy(metricId = it.id)) }
                    GoalWord("goal met")
                }
                is GoalExpr.RawCheck -> {
                    GoalWord("In")
                    GoalMemberChip(owner, e.metricId) { set(e.copy(metricId = it.id)) }
                }
                else -> {}
            }
        }

        if (more) {
            Spacer(Modifier.height(6.dp))
            when (e) {
                is GoalExpr.BoolSubPeriodFrequency -> GoalSkipDays(e.excludeFilter) { set(e.copy(excludeFilter = it)) }
                is GoalExpr.NumSubPeriodFrequency -> GoalSkipDays(e.excludeFilter) { set(e.copy(excludeFilter = it)) }
                is GoalExpr.StrSubPeriodFrequency -> GoalSkipDays(e.excludeFilter) { set(e.copy(excludeFilter = it)) }
                is GoalExpr.NumCount -> FlowRow(horizontalArrangement = line, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    GoalNumberFilter(e.valueFilter, { set(e.copy(valueFilter = it)) }, scale, unit)
                }
                is GoalExpr.StrCount -> FlowRow(horizontalArrangement = line, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    GoalAnswerFilter(e.valueFilter, { set(e.copy(valueFilter = it)) }, about?.options.orEmpty())
                }
                else -> {}
            }
        }

        GoalAtoms.note(e, owner)?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = MaterialTheme.typography.labelSmall, color = c.primary)
        }

        // The one place inside: what must hold on each day, or the check made on that metric.
        if (e.isHolder) {
            val inside = contextAt(root, path)
            val unitWord = when (e) {
                is GoalExpr.NumSubPeriodFrequency -> "On each ${GoalEnglish.sliceWord(e.subPeriod, false)}:"
                is GoalExpr.StrSubPeriodFrequency -> "On each ${GoalEnglish.sliceWord(e.subPeriod, false)}:"
                else -> null
            }
            Spacer(Modifier.height(6.dp))
            unitWord?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp)) }
            key("in") { GoalNode(env, path + 0, e.kids().first(), inside, inGroup = false) }
        }
    }
}

// ── Carrying ────────────────────────────────────────────────────────────────

/** Tells the drag where this card is, and forgets it when the card goes. */
internal fun Modifier.goalBox(drag: GoalDragState, path: GoalPath, isGroup: Boolean, inGroup: Boolean): Modifier = composed {
    DisposableEffect(path) { onDispose { drag.forget(path) } }
    val flags = rememberUpdatedState(isGroup to inGroup)
    onGloballyPositioned { drag.place(path, it) { flags.value } }
}

/** A grip: dragging from it carries [what] until it is let go. */
internal fun Modifier.goalGrip(drag: GoalDragState, env: GoalEnv, key: Any?, what: () -> GoalCarried): Modifier = composed {
    val at = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val whatNow by rememberUpdatedState(what)
    val envNow by rememberUpdatedState(env)
    DisposableEffect(key) { onDispose { drag.grips.remove(key) } }
    onGloballyPositioned { at[0] = it; drag.grips[key] = it }.pointerInput(key) {
        detectDragGestures(
            onDragStart = { p -> drag.inContainer(at[0], p)?.let { drag.start(whatNow(), it) } },
            onDrag = { change, _ ->
                change.consume()
                drag.inContainer(at[0], change.position)?.let { drag.moveTo(it, envNow.root, envNow.owner) }
            },
            onDragEnd = { drag.end()?.let { (c, d) -> envNow.land(c, d) } },
            onDragCancel = { drag.cancel() },
        )
    }
}

// ── The small questions ─────────────────────────────────────────────────────

/** One card was put onto another: must both hold, or is either enough? */
@Composable
private fun GoalAllOrAny(onPick: (any: Boolean) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Group these two") },
        text = { Text("Should both be met, or is either one enough?") },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { onPick(false) }) { EuLabel("All of") }
                FilledTonalButton(onClick = { onPick(true) }) { EuLabel("Any of") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** The shelf, as a question: which condition? */
@Composable
internal fun GoalPickerDialog(owner: GoalOwner, title: String, onDismiss: () -> Unit, onPick: (GoalAtomKind, GoalMetricInfo?) -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.padding(16.dp).widthIn(max = 440.dp).fillMaxWidth()) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp)) {
                GoalShelf(owner, onPick, Modifier.fillMaxWidth(), title = title)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { EuLabel("Cancel") }
                }
            }
        }
    }
}

/** "Move into…": the groups this card could go to, in the tree's own order. */
@Composable
private fun GoalMoveIntoDialog(root: GoalExpr?, from: GoalPath, owner: GoalOwner, onDismiss: () -> Unit, onPick: (GoalPath) -> Unit) {
    val groups = remember(root, from) { GoalTree.groupsFor(root, from) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move into") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                groups.forEach { g ->
                    val node = GoalTree.at(root, g) ?: return@forEach
                    val first = node.kids().firstOrNull()?.let { GoalEnglish.label(it, owner) }.orEmpty()
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).pointerHoverIcon(PointerIcon.Hand)
                            .clickable { onPick(g) }.padding(start = (8 + g.size * 14).dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
                    ) {
                        Text(if (g.isEmpty()) "The top level · ${GoalEnglish.label(node, owner)}" else GoalEnglish.label(node, owner), style = MaterialTheme.typography.bodyMedium)
                        if (first.isNotEmpty()) Text("starting “$first”", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}
