package com.eumeter.ui.panel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuSwitchRow
import com.eumeter.ui.cabinet.FoldGroup
import com.eumeter.ui.cabinet.FoldRow
import com.eumeter.ui.cabinet.FoldSearchField
import com.eumeter.ui.cabinet.FoldedGroups
import com.eumeter.ui.cabinet.foldMatches
import com.eumeter.ui.model.FillFrom
import com.eumeter.ui.model.TileChannel
import com.eumeter.ui.model.TileChannels
import com.eumeter.ui.model.TileChoice
import com.eumeter.ui.model.TileChoices
import com.eumeter.ui.model.TileFill
import com.eumeter.ui.model.TileSource
import com.eumeter.ui.model.tidy
import com.eumeter.ui.util.contrastingContentColor

/**
 * HOW A TILE SHOWS ITSELF, in the metric's settings on the phone and the
 * desktop alike (docs/TILE_COLOUR_CHANNELS.md).
 *
 * Plain case plain: one line of three choices (Colour, which is every tile
 * until its person says otherwise; Bar; Both). Everything else sits behind
 * "More": what each channel follows, which way a bar grows, and putting
 * ingredients together. Nothing here depends on the metric's type: every
 * ingredient may drive either channel of any tile.
 */
@Composable
fun TileLookEditor(
    channels: TileChannels,
    onChange: (TileChannels) -> Unit,
    completeColor: Color,
    incompleteColor: Color,
    name: String,
    unit: String? = null,
    /** The metric's own scale, offered as the starting range for "value on a scale". */
    valueRange: Pair<Double, Double>? = null,
    modifier: Modifier = Modifier,
    /** Open at "More" from the start (a tile that only shows has nothing but this to set). */
    startOpen: Boolean = false,
    /** The metric this look belongs to, for "a goal of its own" (the goal builder); null = not offered. */
    goalOwner: com.eumeter.ui.goal.GoalOwner? = null,
    /** The metric on this device, for the composer's live tile; null = the goal owner's, when it has one. */
    metricId: Long? = null,
    /** The tile as it stands now, asked by [metricId]; a metric's by default (a compound tile hands in its own). */
    liveOf: (suspend (Long) -> com.eumeter.ui.model.TileLive?)? = TileChoices.live,
) {
    // The other tiles a look may follow, in place order, read when this opens.
    val choices by produceState(emptyList<TileChoice>()) { value = runCatching { TileChoices.source?.invoke() }.getOrNull() ?: emptyList() }
    CompositionLocalProvider(LocalTileChoices provides choices, LocalTileGoalOwner provides goalOwner) {
        TileLookEditorBody(channels, onChange, completeColor, incompleteColor, name, unit, valueRange, modifier, startOpen,
            metricId ?: goalOwner?.owner?.id?.takeIf { it > 0 }, liveOf)
    }
}

internal val LocalTileChoices = staticCompositionLocalOf<List<TileChoice>> { emptyList() }
internal val LocalTileGoalOwner = staticCompositionLocalOf<com.eumeter.ui.goal.GoalOwner?> { null }

@Composable
internal fun nameOfTile(): (String) -> String? {
    val choices = LocalTileChoices.current
    return { uid -> choices.firstOrNull { it.uid == uid }?.name }
}

@Composable
private fun TileLookEditorBody(
    channels: TileChannels,
    onChange: (TileChannels) -> Unit,
    completeColor: Color,
    incompleteColor: Color,
    name: String,
    unit: String?,
    valueRange: Pair<Double, Double>?,
    modifier: Modifier,
    startOpen: Boolean,
    metricId: Long?,
    liveOf: (suspend (Long) -> com.eumeter.ui.model.TileLive?)?,
) {
    val nameOf = nameOfTile()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val satOn = channels.saturation?.on ?: true
    val fillOn = channels.fill?.on ?: false
    val sat = channels.saturation ?: TileChannel()
    val fill = channels.fill ?: TileChannel(on = false)
    var more by remember { mutableStateOf(startOpen || !channels.isDefault && (sat.follow != TileSource.Goal || fill.follow != TileSource.Goal || fill.from != FillFrom.LEFT)) }
    var tryAt by remember { mutableStateOf(0.6f) }
    var composing by remember { mutableStateOf(false) }
    if (composing) TileComposerDialog(
        initial = channels, onDismiss = { composing = false }, onDone = { composing = false; onChange(it) },
        completeColor = completeColor, incompleteColor = incompleteColor, name = name, unit = unit, valueRange = valueRange,
        metricId = metricId, goalOwner = LocalTileGoalOwner.current, liveOf = liveOf,
    )

    fun set(satOn: Boolean, fillOn: Boolean) = onChange(
        TileChannels(saturation = sat.copy(on = satOn), fill = fill.copy(on = fillOn)).tidy()
    )

    Column(modifier.fillMaxWidth()) {
        Text("Tile look", style = MaterialTheme.typography.labelMedium, color = muted)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LookPill("Colour", satOn && !fillOn) { set(satOn = true, fillOn = false) }
            LookPill("Bar", !satOn && fillOn) { set(satOn = false, fillOn = true) }
            LookPill("Both", satOn && fillOn) { set(satOn = true, fillOn = true) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { more = !more }) { EuLabel(if (more) "Less" else "More") }
        }

        if (fillOn || more) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The tile as it would stand with every ingredient at the
                // slider's level: a look, not this metric's data.
                val tileColor = if (satOn) lerp(incompleteColor, completeColor, tryAt) else completeColor
                Box(Modifier.size(width = 132.dp, height = 60.dp)) {
                    CompositionLocalProvider(
                        LocalTileFill provides if (fillOn) TileFillLook(TileFill(tryAt, fill.from), incompleteColor) else null,
                    ) {
                        TileSurface(color = tileColor, modifier = Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.BottomStart) {
                                Text(
                                    name.ifBlank { "Tile" }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelMedium, color = contrastingContentColor(tileColor),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Try it", style = MaterialTheme.typography.labelSmall, color = muted)
                    Slider(value = tryAt, onValueChange = { tryAt = it })
                }
            }
        }

        if (more) {
            Spacer(Modifier.height(4.dp))
            // The same choices as below on one board: the tile as it stands, and ingredients carried onto it.
            androidx.compose.material3.FilledTonalButton(onClick = { composing = true }) { EuLabel("Open the composer") }
            Spacer(Modifier.height(4.dp))
            EuSwitchRow("Colour", satOn, { set(satOn = it, fillOn = fillOn) },
                about = if (satOn) "Follows: " + sat.follow.describe(unit, nameOf) else "Steady")
            if (satOn) SourceEditor(sat.follow, unit, valueRange) {
                onChange(TileChannels(sat.copy(follow = it), fill).tidy())
            }
            EuSwitchRow("Bar", fillOn, { set(satOn = satOn, fillOn = it) },
                about = if (fillOn) "Follows: " + fill.follow.describe(unit, nameOf) else null)
            if (fillOn) {
                SourceEditor(fill.follow, unit, valueRange) {
                    onChange(TileChannels(sat, fill.copy(follow = it)).tidy())
                }
                Spacer(Modifier.height(4.dp))
                Text("The bar grows", style = MaterialTheme.typography.labelSmall, color = muted)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FillFrom.entries.forEach { f ->
                        LookPill(f.label, fill.from == f) { onChange(TileChannels(sat, fill.copy(from = f)).tidy()) }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
internal fun LookPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) c.secondaryContainer else c.surfaceContainerHigh,
        contentColor = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
        modifier = Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

// ── What a channel follows ───────────────────────────────────────────────────

private typealias Joining = com.eumeter.ui.model.TileJoin

/** A source as the editor can show it: one or more parts and how they are joined; null when it is deeper than that. */
private fun partsOf(s: TileSource): Pair<Joining, List<TileSource>>? {
    fun flat(l: List<TileSource>) = l.all { it !is TileSource.AllOf && it !is TileSource.AnyOf && it !is TileSource.Mean && it !is TileSource.Times }
    return when (s) {
        is TileSource.AllOf -> if (flat(s.of)) Joining.ALL to s.of else null
        is TileSource.AnyOf -> if (flat(s.of)) Joining.ANY to s.of else null
        is TileSource.Mean -> if (flat(s.of)) Joining.MEAN to s.of else null
        is TileSource.Times -> if (flat(s.of)) Joining.TIMES to s.of else null
        else -> Joining.ALL to listOf(s)
    }
}

@Composable
private fun SourceEditor(
    source: TileSource,
    unit: String?,
    valueRange: Pair<Double, Double>?,
    onChange: (TileSource) -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val nameOf = nameOfTile()
    val shape = partsOf(source)
    if (shape == null) {
        // Built somewhere this editor does not reach (a deeper tree): shown,
        // kept, and replaceable, never silently flattened.
        Text(source.describe(unit, nameOf), style = MaterialTheme.typography.bodySmall, color = muted,
            modifier = Modifier.padding(start = 8.dp))
        TextButton(onClick = { onChange(TileSource.Goal) }) { EuLabel("Replace with goal progress") }
        return
    }
    val (joining, parts) = shape
    fun emit(j: Joining, p: List<TileSource>) = onChange(if (p.size == 1) p[0] else j.make(p))

    Column(Modifier.fillMaxWidth().padding(start = 8.dp)) {
        parts.forEachIndexed { i, part ->
            PartEditor(
                part = part, unit = unit, valueRange = valueRange,
                onChange = { emit(joining, parts.toMutableList().also { l -> l[i] = it }) },
                onRemove = if (parts.size > 1) ({ emit(joining, parts.filterIndexed { k, _ -> k != i }) }) else null,
            )
        }
        if (parts.size > 1) {
            Text("Put together as", style = MaterialTheme.typography.labelSmall, color = muted)
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Joining.entries.forEach { j -> LookPill(j.label, j == joining) { emit(j, parts) } }
            }
        }
        TextButton(onClick = { emit(joining, parts + TileSource.Active) }) { EuLabel("+ add another ingredient") }
    }
}

/** One ingredient: what it is (tap to choose another), its own numbers, turned round or not. */
@Composable
internal fun PartEditor(
    part: TileSource,
    unit: String?,
    valueRange: Pair<Double, Double>?,
    onChange: (TileSource) -> Unit,
    onRemove: (() -> Unit)?,
    /** Offer other tiles on the shelf (not inside "of another tile", where the tile is already chosen). */
    otherTiles: Boolean = true,
) {
    val reversed = part is TileSource.Reversed
    val base = if (part is TileSource.Reversed) part.of else part
    fun wrap(b: TileSource) = if (reversed) TileSource.Reversed(b) else b
    var open by remember { mutableStateOf(false) }
    val nameOf = nameOfTile()
    // A goal of its own: the family's goal builder, its result kept on this channel only.
    val owner = LocalTileGoalOwner.current.takeIf { otherTiles }
    var building by remember { mutableStateOf(false) }
    if (building && owner != null) com.eumeter.ui.goal.GoalBuilderDialog(
        owner = owner,
        initial = (base as? TileSource.Expr)?.expr,
        onDismiss = { building = false },
        onDone = { e -> building = false; if (e != null) onChange(wrap(TileSource.Expr(e))) },
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand).clickable { open = !open }.padding(vertical = 6.dp),
    ) {
        Text(part.describe(unit, nameOf), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (onRemove != null) TextButton(onClick = onRemove) { EuLabel("Remove") }
        EuLabel(if (open) "Done" else "Change", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp, end = 12.dp))
    }
    if (!open) return
    // Open: its own numbers, turned round or not, and the shelf to choose another.
    when (base) {
        is TileSource.Fresh -> NumberRow("Over how many hours", base.hours) { onChange(wrap(TileSource.Fresh(it.coerceAtLeast(0.01)))) }
        is TileSource.Value -> {
            NumberRow("Empty at", base.lo) { onChange(wrap(base.copy(lo = it))) }
            NumberRow("Full at", base.hi) { onChange(wrap(base.copy(hi = it))) }
        }
        is TileSource.Total -> NumberRow("Full at a total of", base.target) { onChange(wrap(TileSource.Total(it))) }
        is TileSource.Count -> NumberRow("Full at this many entries", base.target) { onChange(wrap(TileSource.Count(it))) }
        is TileSource.Expr -> if (owner != null) Column(Modifier.fillMaxWidth().padding(start = 8.dp)) {
            Text(com.eumeter.ui.goal.GoalEnglish.sentence(base.expr, owner), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { building = true }) { EuLabel("Change this goal…") }
        }
        // Another tile: what of it is followed is an ingredient like any other, read on that tile.
        is TileSource.Of -> Column(Modifier.fillMaxWidth().padding(start = 8.dp)) {
            Text("Of " + (nameOf(base.metricUid) ?: "another tile"), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            PartEditor(part = base.of, unit = null, valueRange = null,
                onChange = { onChange(wrap(base.copy(of = it))) }, onRemove = null, otherTiles = false)
        }
        else -> Unit
    }
    EuSwitchRow("Turned round", reversed, { onChange(if (it) TileSource.Reversed(base) else base) },
        about = "Full becomes empty")
    IngredientChooser(valueRange, otherTiles, onBuildGoal = if (owner != null) ({ building = true }) else null) { picked -> onChange(picked) }
}

@Composable
private fun NumberRow(label: String, value: Double, onChange: (Double) -> Unit) {
    fun show(v: Double) = if (v == Math.floor(v) && Math.abs(v) < 1e15) v.toLong().toString() else v.toString()
    // The text is the person's own while they type; the number follows when it parses.
    var text by remember { mutableStateOf(show(value)) }
    if (text.toDoubleOrNull() != value && text.toDoubleOrNull() != null) text = show(value)
    EuOutlinedTextField(
        value = text,
        onValueChange = { t -> text = t; t.trim().replace(',', '.').toDoubleOrNull()?.let(onChange) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    )
}

// ── The shelf of ingredients ─────────────────────────────────────────────────

internal const val BUILD_GOAL = "expr"

internal class Ingredient(val key: String, val group: String, val name: String, val detail: String, val make: () -> TileSource)

internal fun ingredients(valueRange: Pair<Double, Double>?): List<Ingredient> {
    val (lo, hi) = valueRange ?: (0.0 to 10.0)
    return listOf(
        Ingredient("goal", "Goal", "Goal progress", "How far toward the goal, as the tile's colour shows today") { TileSource.Goal },
        Ingredient("met", "Goal", "Goal reached", "Full once the goal is reached, empty until then") { TileSource.GoalMet },
        Ingredient("period", "Time", "Time passed this period", "Fills as the period runs") { TileSource.PeriodPassed },
        Ingredient("left", "Time", "Time left this period", "Empties as the period runs") { TileSource.Reversed(TileSource.PeriodPassed) },
        Ingredient("fresh", "Time", "Freshness", "Full at the last entry, fading over the hours you set") { TileSource.Fresh(24.0) },
        Ingredient("value", "Value", "Value on a scale", "The latest value between a low and a high") { TileSource.Value(lo, hi) },
        Ingredient("total", "Value", "Total toward a number", "This period's total against a number you set") { TileSource.Total(if (hi > 0) hi else 1.0) },
        Ingredient("count", "Value", "Entries toward a number", "How many entries this period against a number you set") { TileSource.Count(3.0) },
        Ingredient("active", "Activity", "Logged this period", "Full once anything is logged this period") { TileSource.Active },
        Ingredient("full", "Fixed", "Always full", "Does not move") { TileSource.Full },
    )
}

/**
 * The ingredients, shelved the way the family's choosers are: closed groups
 * that open to their items, a search across all of them, and a plain list
 * that can be sorted by name for those who want one run.
 */
@Composable
private fun IngredientChooser(
    valueRange: Pair<Double, Double>?,
    otherTiles: Boolean,
    /** Opens the goal builder for "a goal of its own"; null = not offered here. */
    onBuildGoal: (() -> Unit)? = null,
    onPick: (TileSource) -> Unit,
) {
    val choices = if (otherTiles) LocalTileChoices.current else emptyList()
    val all = remember(valueRange, choices, onBuildGoal != null) {
        ingredients(valueRange).let { own ->
            // Beside the goal's own two, where a goal belongs.
            if (onBuildGoal == null) own else own.take(2) +
                Ingredient(BUILD_GOAL, "Goal", "A goal of its own", "Built for this look only; the metric's own goal stays as it is") { TileSource.Goal } +
                own.drop(2)
        } + choices.map { c ->
            // The tiles in place order, then the record's metrics that are on no tile, each in its own closed group.
            Ingredient("of:" + c.uid, otherGroup(c), c.name, otherDetail(c, "after choosing")) {
                TileSource.Of(c.uid, c.first)
            }
        }
    }
    var q by remember { mutableStateOf("") }
    var asList by remember { mutableStateOf(false) }
    var byName by remember { mutableStateOf(false) }
    val shown = all.filter { foldMatches(q, it.name, it.detail, it.group) }

    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        FoldSearchField(q, { q = it }, placeholder = "Find an ingredient")
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LookPill("Groups", !asList) { asList = false }
            LookPill("List", asList) { asList = true }
            if (asList) {
                LookPill("In order", !byName) { byName = false }
                LookPill("By name", byName) { byName = true }
            }
        }
        val groups = if (asList) {
            listOf(FoldGroup("all", "Ingredients", if (byName) shown.sortedBy { it.name.lowercase() } else shown, startsOpen = true))
        } else {
            shown.groupBy { it.group }.map { (g, items) -> FoldGroup(g, g, items) }
        }
        FoldedGroups(
            groups = groups,
            // Groups stay closed until opened and a search opens what matches; the list is one open run.
            query = q,
            itemKey = { it.key },
            maxHeight = 280.dp,
        ) { ing -> FoldRow(ing.name, ing.detail, onClick = { if (ing.key == BUILD_GOAL) onBuildGoal?.invoke() else onPick(ing.make()) }) }
    }
}

/** The shelf group another metric is offered under: with the tiles, or with the metrics that are on no tile. */
internal fun otherGroup(c: TileChoice): String = if (c.onTile) "Another tile" else com.eumeter.ui.model.TILE_PLACE_NONE

/** A tile is said with where it sits; a metric on no tile has nowhere to say (its group says so already). */
internal fun otherDetail(c: TileChoice, whenChanged: String): String {
    val before = listOfNotNull(c.place.takeIf { c.onTile }, c.what.ifBlank { null }).joinToString(" · ")
    // A note starts on how lately it was edited (it has versions, not values); everything else on its goal.
    val follows = (c.first as? TileSource.Fresh)?.let { f ->
        val h = f.hours.let { if (it == Math.floor(it)) it.toLong().toString() else it.toString() }
        "how lately it was edited (full at an edit, empty after $h h)"
    } ?: "its goal"
    return (if (before.isEmpty()) "Follows " else "$before · follows ") + follows + "; change what of it " + whenChanged
}

/**
 * A COMPOUND TILE'S OWN LOOK, in its tile settings on the phone and the
 * desktop: the same editor and composer every tile has. The look is kept in
 * the tile's displayConfig under `tileChannels` (beside its built goal), and
 * a tile put back to plain has the key removed. Its two colours are the ones
 * its face has always had: unlit, and its own colour.
 */
@Composable
fun CompoundTileLookEditor(
    displayConfig: String,
    /** The compound tile's panel on this device, for the composer's live tile. */
    panelId: Long,
    onDisplayConfigChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cfg = remember(displayConfig) { runCatching { org.json.JSONObject(displayConfig) }.getOrDefault(org.json.JSONObject()) }
    val channels = remember(displayConfig) { TileChannels.fromJson(cfg.optJSONObject(TileChannels.KEY)) }
    TileLookEditor(
        channels = channels,
        onChange = { onDisplayConfigChange(TileChannels.write(displayConfig, it)) },
        completeColor = com.eumeter.ui.util.parseColorOrDefault(cfg.optString("colorHex", ""), com.eumeter.ui.theme.AmberGlow),
        incompleteColor = com.eumeter.ui.theme.TileGround.unlit,
        name = cfg.optString("panelName", ""),
        modifier = modifier,
        metricId = panelId.takeIf { it > 0 },
        liveOf = TileChoices.livePanel,
    )
}

/** The kinds of tile whose body the channels draw on (those built on [TileSurface]). */
fun tileLookApplies(type: com.eumeter.ui.model.PanelInputType): Boolean = when (type) {
    com.eumeter.ui.model.PanelInputType.BOOLEAN, com.eumeter.ui.model.PanelInputType.NUMERIC,
    com.eumeter.ui.model.PanelInputType.INTEGER, com.eumeter.ui.model.PanelInputType.STRING,
    com.eumeter.ui.model.PanelInputType.MULTIPLE_CHOICE, com.eumeter.ui.model.PanelInputType.SURVEY,
    com.eumeter.ui.model.PanelInputType.DURATION, com.eumeter.ui.model.PanelInputType.TODO -> true
    else -> false
}
