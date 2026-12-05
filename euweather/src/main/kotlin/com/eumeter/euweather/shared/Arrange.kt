package com.eumeter.euweather

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.Arrangement
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.Line
import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.GlyphIcon
import com.eumeter.euweather.core.PageTile
import com.eumeter.euweather.core.Place
import com.eumeter.look.EuDragColumn
import com.eumeter.look.EuLabel
import com.eumeter.ui.filesmanager.FolderLayout
import com.eumeter.ui.grid.EditPickBar
import com.eumeter.ui.grid.EditTileGrid
import com.eumeter.ui.grid.EditTileLook
import com.eumeter.ui.grid.GRID_COLUMNS
import com.eumeter.ui.grid.GridEdit
import com.eumeter.ui.grid.GridUndoState
import com.eumeter.ui.grid.PanelGridItem
import com.eumeter.ui.grid.PanelGridLayout
import com.eumeter.ui.model.PanelBox
import com.eumeter.ui.grid.UndoChip
import com.eumeter.ui.grid.contentRowTops
import com.eumeter.ui.grid.ownsHold
import com.eumeter.ui.grid.spreadRowTops

// ──────────────────────────────────────────────────────────────────────────────
// A PLACE'S PAGE AS TILES (Jim, 2026-11-22; docs/GRID_PRINCIPLE.md).
//
// The page is a SUGGESTED arrangement of tiles (core/Arrangement.kt) that the
// person may change: move, make narrower or wider, take off, put back, or go
// back to the suggestion. It is ARRANGED on eumeter's home grid in eumeter's
// edit mode — ui-core's EditTileGrid, EditPickBar, UndoChip, EditDoneButton,
// nothing of euweather's own (docs/FAMILY_UI.md §13) — AS THE PAGE ITSELF
// (Jim, 2026-11-23: "grids should always maintain sizes and relative
// placements on arrange mode"): every tile drawn as it is when looked at, at
// that size and in that place, under the edit grid's outline and pills. The
// edit grid is handed where the rows stand (the tiles' own heights) instead of
// its even 36 dp rows. (Until 2026-11-23 it was a plan of named boxes on even
// rows, whose sizes were not the page's.)
//
// It is DRAWN by the same grid too: ui-core's PanelGridLayout in its "content
// rows" mode (Jim, 2026-11-22: "seems fine yeah"), in which a tile keeps its
// columns and is as tall as what it says — words at the person's text size, a
// day opened in place, a fold opened onto a table. [PageTiles] only hands the
// cells over. See docs/GRID_PRINCIPLE.md §1.
//
// ONE ARRANGEMENT FOR EVERY PLACE, OR A PLACE'S OWN (Jim: "ideally users
// choose if same for all places or per place"): one plain choice at the top of
// the arranging page says which is being changed (Store.arrangementOf).
//
// HOW ARRANGING IS ENTERED (Jim, 2026-11-23: it "was hard when pretending to
// be naive user long holding spaces that seem available"): the gear's
// "Arrange", or A HOLD WHEREVER THE PAGE HAS NO OTHER USE FOR IT (a right-click
// with a mouse) — ui-core's arrangeOnHold, on the whole page. Tile by tile:
//  · the margins, the space between tiles and under the last one: arrange;
//  · a tile's own padding, the air round its chips, its labels that are not
//    figures ("Next 2 days" beside the slider): arrange;
//  · the graph: its own (a tap sets the hour, a drag moves along it — it
//    takes the press);
//  · chips, the slider, a day's row, a fold's heading, buttons: their own;
//  · WORDS AND FIGURES (the head, a day's detail, a fold's text, the tables):
//    a hold selects them — everything shown can be copied. They are the
//    blocks in a SelectionContainer, which here ([SelectionContainer], below)
//    says so to the grid (ownsHold).
// ──────────────────────────────────────────────────────────────────────────────

/**
 * Words a hold selects — everywhere in euweather. Compose's own
 * SelectionContainer, marked as having a hold of its own, so a hold on the
 * words of a page that can be arranged selects them and does not arrange
 * (ui-core's ownsHold / arrangeOnHold).
 */
@Composable
internal fun SelectionContainer(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    androidx.compose.foundation.text.selection.SelectionContainer(modifier.ownsHold(), content)

/** What one more row is worth to a tile that only stands taller for it: the grid's row (36 dp). */
private val EXTRA_ROW = 36.dp

/**
 * One tile as the page shows it: whatever [tile] draws (nothing at all, for a tile with nothing to say just now),
 * and under it the room the person gave it — a row of air for each row it was made taller, unless the tile uses
 * its rows itself (the graph's plot, the chips' lines).
 */
@Composable
private fun TileBody(key: String, cells: Map<String, FolderLayout.Cell>, modifier: Modifier, tile: @Composable (String) -> Unit) {
    val t = Arrangement.tileOf(key)
    Column(modifier.fillMaxWidth()) {
        tile(key)
        val extra = Arrangement.extraRows(cells, key)
        if (extra > 0 && t != PageTile.LINES && t != PageTile.MODELS) Spacer(Modifier.height(EXTRA_ROW * extra))
    }
}

/** How a saved place is named in a tile's name and its choices: "Here" for where the phone is. */
internal fun placeName(p: Place): String = if (p.here) "Here" else p.name

/** The tile [key]'s name while arranging: its kind, and the place it shows when that is not the page's own. */
internal fun tileTitle(store: Store, key: String): String {
    val t = Arrangement.tileOf(key)?.title.orEmpty()
    val page = Arrangement.placeOf(key) ?: return t
    return "$t · " + (store.places.firstOrNull { it.page == page }?.let(::placeName) ?: "a place no longer saved")
}

/**
 * The page's tiles where the arrangement puts them ([Arrangement.drawn]), on the family's grid; [tile] draws one.
 * Each tile is one column of whatever it draws, with no gaps of the grid's between tiles: the tiles bring their
 * own air, as the page always had it. How tall each stands is noted in [heights] (arranging begins from it).
 */
@Composable
internal fun PageTiles(cells: Map<String, FolderLayout.Cell>, heights: MutableMap<String, Int>? = null, tile: @Composable (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val drawn = remember(cells, maxWidth) { Arrangement.drawn(cells, maxWidth.value) }
        PanelGridLayout(
            items = drawn.map { (k, c) ->
                PanelGridItem(PanelBox(id = Arrangement.idOf(k), gridCol = c.col, gridRow = c.row, gridColSpan = c.colSpan, gridRowSpan = c.rowSpan)) {
                    key(k) { TileBody(k, cells, if (heights == null) Modifier else Modifier.onSizeChanged { heights[k] = it.height }, tile) }
                }
            },
            modifier = Modifier.fillMaxWidth(), columnGap = 0.dp, rowGap = 0.dp, contentRows = true,
        )
    }
}

/**
 * A tile's face on the arranging grid: the tile itself ([TileBody]), measured as tall as it wants (whatever the
 * frame it is shown in) and that height noted — the grid's rows follow it. A tile with nothing to say just now
 * (no models to list yet) is shown by its name, so it can still be moved and taken off.
 *
 * A frame narrower than a tile reads at (half a phone's width) shows the tile as it is at [FACE_READ], made
 * smaller to fit, instead of its words broken a few letters a line (2026-12-03). A tile of another place keeps
 * the strip under the gear and ✕ free, so its place's name is never under them.
 */
@Composable
private fun ArrangeFace(key: String, title: String, cells: Map<String, FolderLayout.Cell>, heights: MutableMap<String, Int>, tile: @Composable (String) -> Unit) {
    Box(Modifier.fillMaxSize()) {
        val clear = if (Arrangement.placeOf(key) != null) CORNER_BUTTONS else 0.dp
        TileBody(
            key, cells,
            Modifier.align(Alignment.TopStart).wrapContentHeight(Alignment.Top, unbounded = true).onSizeChanged { heights[key] = it.height }
                .padding(top = clear).readable(),
            tile,
        )
        if ((heights[key] ?: 0) == 0) Text(title, Modifier.align(Alignment.Center), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** The width a tile is laid out at on the arranging grid when its frame is narrower: then shown smaller. */
private val FACE_READ = 300.dp

/** The gear and ✕ in a tile's top corners while arranging (28 dp and their 4 dp margin). */
private val CORNER_BUTTONS = 32.dp

/** Laid out at least [FACE_READ] wide, and scaled down to the frame when that is narrower (from the top left). */
private fun Modifier.readable(): Modifier = this.layout { m, c ->
    val read = FACE_READ.roundToPx()
    if (!c.hasBoundedWidth || c.maxWidth >= read) {
        val p = m.measure(c); layout(p.width, p.height) { p.place(0, 0) }
    } else {
        val k = c.maxWidth.toFloat() / read
        val p = m.measure(c.copy(minWidth = read, maxWidth = read))
        layout(c.maxWidth, (p.height * k).toInt()) {
            p.placeWithLayer(0, 0) { scaleX = k; scaleY = k; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f) }
        }
    }
}

/**
 * WHICH PLACE A TILE SHOWS (Jim, 2026-12-03: "each tile to be for its own location … changeable/addable/editable
 * across and between"): the tile's gear while arranging. The page's own place (as the tile has always been), or any
 * saved place; a place that already has this kind of tile on the page is greyed. The tiles of chips also keep
 * their order here.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TilePlaceDialog(store: Store, key: String, cells: Map<String, FolderLayout.Cell>, except: String?, ownName: String, onPlace: (String?) -> Unit, onOrder: (() -> Unit)?, onDone: () -> Unit) {
    val t = Arrangement.tileOf(key) ?: return
    val now = Arrangement.placeOf(key)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDone,
        title = { Text(t.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Shows the weather of", style = MaterialTheme.typography.labelMedium)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = now == null, enabled = now == null || t.key !in cells, onClick = { onPlace(null) }, label = { EuLabel(ownName, Modifier.widthIn(max = 220.dp)) })
                    for (p in store.places) {
                        // (on a page arranged its own way, its own place is the first chip)
                        if (p.page == except) continue
                        val k = Arrangement.keyOf(t, p.page)
                        FilterChip(selected = now == p.page, enabled = now == p.page || k !in cells, onClick = { onPlace(p.page) }, label = { EuLabel(placeName(p), Modifier.widthIn(max = 220.dp)) })
                    }
                }
                if (onOrder != null) TextButton(onClick = onOrder, modifier = Modifier.padding(top = 8.dp)) { EuLabel(if (t == PageTile.LINES) "Order of the lines" else "Order of the models") }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { EuLabel("Done") } },
    )
}

/** A TILE OF ANOTHER PLACE, added: the place, then which of its tiles (those it has not got on the page yet). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AddOtherDialog(store: Store, cells: Map<String, FolderLayout.Cell>, except: String?, onAdd: (String) -> Unit, onDone: () -> Unit) {
    val choices = store.places.filter { it.page != except }
    var page by remember { mutableStateOf(choices.firstOrNull()?.page) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDone,
        title = { Text("A tile of another place") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Place", style = MaterialTheme.typography.labelMedium)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                    for (p in choices) FilterChip(selected = page == p.page, onClick = { page = p.page }, label = { EuLabel(placeName(p), Modifier.widthIn(max = 220.dp)) })
                }
                val pg = page
                if (pg != null) {
                    Text("Tile", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelMedium)
                    for (t in Arrangement.offFor(cells, pg)) Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { onAdd(Arrangement.keyOf(t, pg)) }
                            .heightIn(min = 44.dp).padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlyphIcon(Glyph.ADD, MaterialTheme.colorScheme.primary, Modifier.padding(end = 12.dp).size(18.dp))
                        Text(t.title, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { EuLabel("Done") } },
    )
}

/** The order of a tile's chips, changed by dragging (the family's drag list): the lines', the models'. */
@Composable
private fun <T> OrderDialog(title: String, items: List<T>, name: (T) -> String, onMove: (Int, Int) -> Unit, onDone: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDone,
        title = { Text(title) },
        // (a dialog's text does not scroll by itself)
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                EuDragColumn(items, onMove = onMove) { item ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Handle("Drag to move ${name(item)}")
                        Text(name(item), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { EuLabel("Done") } },
    )
}

/**
 * THE PAGE BEING ARRANGED: its tiles on eumeter's grid — each drawn by
 * [face] as the page draws it, at the size and place it has there ([heights],
 * [scroll]: the page's own), or by name on even rows when there is nothing to
 * draw yet ([face] null: no forecast). Drag to move (what is covered steps
 * aside), drag a corner to resize within the tile's limits (what is below
 * goes down as it grows), ✕ to take off, tap to pick (the pick bar); the gear
 * on a tile of chips opens their order; a tap on empty space puts the picked
 * down, then leaves ([onDone]). Under the grid: what is not on the page, to
 * put back, and the way back to the suggested arrangement. Every change can
 * be taken back ([undo]).
 *
 * Above the grid, WHOSE arrangement this is: every place's, or only
 * [place]'s. Choosing "Only …" gives the place its own, begun as a copy of
 * the one it had; choosing "Every place" again shows it as every place is —
 * its own is kept, and is what "Only …" comes back to.
 */
@Composable
internal fun ArrangePage(
    store: Store, place: Place, undo: GridUndoState, onDone: () -> Unit,
    heights: MutableMap<String, Int>? = null, scroll: ScrollState? = null, face: (@Composable (String) -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    var picked by remember { mutableStateOf(setOf<Long>()) }
    // The tile whose chips are being put in order.
    var ordering by remember { mutableStateOf<PageTile?>(null) }
    // The tile whose place is being chosen (its gear), and whether a tile of another place is being added.
    var editing by remember { mutableStateOf<String?>(null) }
    var addingOther by remember { mutableStateOf(false) }
    fun hasOrder(t: PageTile?) = t == PageTile.LINES || t == PageTile.MODELS
    // What is changed here: this page's own arrangement, or (null) the one for every place.
    val own = store.hasOwnArrangement(place.page)
    val whose = if (own) place.page else null
    val cells = store.arrangementOf(place.page)
    fun change(after: Map<String, FolderLayout.Cell>, label: String) {
        val before = cells
        if (Arrangement.normal(after) == before) return
        store.arrange(after, whose)
        // the undo puts back the arrangement that was changed, whichever is being looked at by then
        undo.offer(label) { store.arrange(before, whose) }
    }
    val done = { if (picked.isNotEmpty()) picked = emptySet() else onDone() }
    // New objects whenever the cells change: the edit grid reads a tile's box again only for a new list.
    class Placed(val key: String, val tile: PageTile, val box: GridEdit.Box)
    val placed = remember(cells) {
        Arrangement.order(cells).map { k -> val c = cells.getValue(k); Placed(k, Arrangement.tileOf(k)!!, GridEdit.Box(Arrangement.idOf(k), c.col, c.row, c.colSpan, c.rowSpan, isSpacer = true)) }
    }
    fun keyAt(id: Long) = placed.firstOrNull { it.box.id == id }?.key
    // WHERE THE ROWS STAND: the tiles' own heights, as the page draws them (ui-core's contentRowTops — the page's
    // own arithmetic). A tile not measured yet stands as tall as suggested; one with nothing to say keeps a
    // finger's height, to be taken hold of.
    val density = LocalDensity.current
    val rowTops: List<Float>? = if (face == null || heights == null) null else {
        val rowPx = with(density) { 36.dp.roundToPx() }
        val leastPx = with(density) { 44.dp.roundToPx() }
        val tall = placed.map { p -> (heights[p.key] ?: (p.tile.rows * rowPx)).coerceAtLeast(leastPx) }
        remember(placed, tall) {
            val rowOf = IntArray(placed.size) { placed[it].box.row }
            val spanOf = IntArray(placed.size) { placed[it].box.rowSpan }
            spreadRowTops(contentRowTops(rowOf, spanOf, tall.toIntArray(), 0), rowOf, spanOf)
        }
    }
    val pageScroll = scroll ?: rememberScrollState()
    // What was on screen stays where it was: the page scrolls on by the height of the lines put above the grid
    // (unless it stood at its very top, where they are simply shown), and back by as much on leaving.
    var aboveGrid by remember { mutableIntStateOf(0) }
    if (scroll != null) {
        val startedAt = remember { scroll.value }
        var shifted by remember { mutableIntStateOf(0) }
        LaunchedEffect(aboveGrid) {
            if (aboveGrid > 0 && shifted == 0 && startedAt > 0) { shifted = aboveGrid; scroll.scrollBy(aboveGrid.toFloat()) }
        }
        DisposableEffect(Unit) { onDispose { if (shifted > 0) scroll.dispatchRawDelta(-shifted.toFloat()) } }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // the grid's width: the page's, inside its 12 dp margins
        val widthDp = (maxWidth - 24.dp).value
        Box(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
            fun remove(id: Long) { picked = picked - id; keyAt(id)?.let { change(Arrangement.removed(cells, it), "Undo remove") } }
            Column(Modifier.fillMaxSize().verticalScroll(pageScroll)) {
                Column(Modifier.fillMaxWidth().onSizeChanged { aboveGrid = it.height }) {
                // Whose arrangement this is. A choice, not a switch: both answers are said.
                Text("This arrangement is for", Modifier.padding(start = 8.dp, top = 8.dp), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                ChipRow(Modifier.padding(bottom = 4.dp)) {
                    FilterChip(selected = !own, onClick = { picked = emptySet(); store.useOwnArrangement(place.page, false) }, label = { EuLabel("Every place") })
                    FilterChip(selected = own, onClick = { picked = emptySet(); store.useOwnArrangement(place.page, true) }, label = { EuLabel("Only ${place.name}", Modifier.widthIn(max = 220.dp)) })
                }
                }
                EditTileGrid(
                    items = placed,
                    boxOf = { it.box },
                    lookOf = { p ->
                        val title = tileTitle(store, p.key)
                        if (rowTops == null || face == null || heights == null) EditTileLook(label = title)
                        else EditTileLook(label = title, face = { ArrangeFace(p.key, title, cells, heights, face) })
                    },
                    onMove = { id, c, r, _, _ -> keyAt(id)?.let { change(Arrangement.moved(cells, it, c, r), "Undo move") } },
                    onDisplace = { id, c, r, _, _ -> keyAt(id)?.let { change(Arrangement.moved(cells, it, c, r), "Undo move") } },
                    onRemove = ::remove,
                    // the gear: which place the tile shows (and, on the tiles of chips, the chips' order)
                    onOpenSettings = { id -> editing = keyAt(id) },
                    hasSettings = { true },
                    onResizeWithPush = { id, _, _, cs, rs, _ -> keyAt(id)?.let { change(Arrangement.resized(cells, it, cs, rs, widthDp), "Undo resize") } },
                    picked = picked,
                    onTogglePick = { id -> picked = if (id in picked) picked - id else picked + id },
                    onDeadSpaceTap = done,
                    secondaryIsHold = true,
                    // the corner shows only what the tile may be: never narrower than it can be read, as tall as it may stand
                    spanLimit = { id, cs, rs ->
                        keyAt(id)?.let { Arrangement.tileOf(it) }?.let { t -> cs.coerceIn(Arrangement.minCols(t, widthDp), GRID_COLUMNS) to Arrangement.rowsFor(t, rs) } ?: (cs to rs)
                    },
                    // the page's own geometry: no gaps of the grid's (the tiles bring their air), rows as tall as the tiles
                    gap = if (rowTops == null) 8.dp else 0.dp,
                    rowTops = rowTops,
                )
                // What is not on the page, to put back (nothing is said while everything is on it).
                val off = Arrangement.off(cells)
                if (off.isNotEmpty()) {
                    Text("Not on the page", Modifier.padding(start = 8.dp, top = 4.dp, bottom = 2.dp), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                    for (t in off) Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) { change(Arrangement.added(cells, t.key), "Undo") }
                            .heightIn(min = 48.dp).padding(horizontal = 8.dp)
                            .semantics { contentDescription = "Put ${t.title} back on the page" },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlyphIcon(Glyph.ADD, scheme.primary, Modifier.padding(end = 12.dp).size(18.dp))
                        Text(t.title, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                    }
                }
                // A tile of another saved place, on this page (each tile shows one place: its gear changes which).
                if (store.places.any { it.page != whose }) Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button) { picked = emptySet(); addingOther = true }
                        .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlyphIcon(Glyph.ADD, scheme.primary, Modifier.padding(end = 12.dp).size(18.dp))
                    Text("A tile of another place", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                }
                TextButton(onClick = { picked = emptySet(); change(Arrangement.suggested, "Undo") }, enabled = cells != Arrangement.suggested, modifier = Modifier.padding(top = 4.dp)) {
                    // (a sentence, not a one-word label: it may wrap on a narrow phone with large text rather than be cut)
                    Text("Back to the suggested arrangement")
                }
                // A place with its own arrangement can begin again from everyone's (its own comes back with the undo).
                if (own && cells != store.arrangement) TextButton(onClick = { picked = emptySet(); change(store.arrangement, "Undo") }) {
                    Text("Start again from the arrangement for every place")
                }
                // below it all, as on eumeter's home: a tap on nothing is the way out
                Spacer(Modifier.fillMaxWidth().height(160.dp).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = done))
            }
        }
        val pickedBoxes = placed.map { it.box }.filter { it.id in picked }
        val u = undo.current
        if (pickedBoxes.isNotEmpty()) EditPickBar(
            picked = pickedBoxes,
            onCancel = { picked = emptySet() },
            onSettings = if (pickedBoxes.size == 1) ({ id -> editing = keyAt(id) }) else null,
            onRemove = { id -> picked = picked - id; keyAt(id)?.let { change(Arrangement.removed(cells, it), "Undo remove") } },
            onSize = { cs, rs ->
                var now = cells
                for (b in pickedBoxes) keyAt(b.id)?.let { now = Arrangement.resized(now, it, cs, rs, widthDp) }
                change(now, "Undo resize")
            },
            onNewDrawer = null,
            hint = "Hold a tile to pick it too.",
            undoLabel = u?.label,
            onUndo = { undo.take() },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        else if (u != null) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp)) {
            UndoChip(u.label, onClick = { undo.take() }, onDismiss = { undo.dismiss() })
        }
    }
    // WHICH PLACE A TILE SHOWS, from its gear (the change can be taken back like any other).
    // (a tile taken back by an undo meanwhile: nothing to choose for)
    val editKey = editing?.takeIf { it in cells }
    val editTile = editKey?.let { Arrangement.tileOf(it) }
    if (editKey != null && editTile != null) {
        val k = editKey; val t = editTile
        // the page's own place, named: this page's when it is its own arrangement, else whichever page it is shown on
        TilePlaceDialog(
            store, k, cells, except = whose, ownName = if (own) "This page (${placeName(place)})" else "Each page's own place",
            onPlace = { pg -> val to = Arrangement.keyOf(t, pg); if (to != k) { change(Arrangement.retargeted(cells, k, pg), "Undo"); picked = emptySet(); editing = to } },
            onOrder = if (hasOrder(t)) ({ editing = null; ordering = t }) else null,
            onDone = { editing = null },
        )
    }
    if (addingOther) AddOtherDialog(store, cells, except = whose, onAdd = { k -> change(Arrangement.added(cells, k), "Undo") }, onDone = { addingOther = false })
    // THE ORDER OF A TILE'S CHIPS (Jim, 2026-11-23: "should be able to customize their order"), by dragging.
    when (ordering) {
        PageTile.LINES -> OrderDialog("Order of the lines", store.lineOrder, { if (it == Line.SPREAD) "Likely range" else it.title }, store::moveLine) { ordering = null }
        PageTile.MODELS -> OrderDialog("Order of the models", store.modelOrder, { it.title }, store::moveModel) { ordering = null }
        else -> {}
    }
}
