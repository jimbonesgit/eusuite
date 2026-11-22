package com.eumeter.euweather

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.Arrangement
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.GlyphIcon
import com.eumeter.euweather.core.PageTile
import com.eumeter.euweather.core.Place
import com.eumeter.look.EuLabel
import com.eumeter.ui.filesmanager.FolderLayout
import com.eumeter.ui.grid.EditPickBar
import com.eumeter.ui.grid.EditTileGrid
import com.eumeter.ui.grid.EditTileLook
import com.eumeter.ui.grid.GridEdit
import com.eumeter.ui.grid.GridUndoState
import com.eumeter.ui.grid.PanelGridItem
import com.eumeter.ui.grid.PanelGridLayout
import com.eumeter.ui.model.PanelBox
import com.eumeter.ui.grid.UndoChip

// ──────────────────────────────────────────────────────────────────────────────
// A PLACE'S PAGE AS TILES (Jim, 2026-11-22; docs/GRID_PRINCIPLE.md).
//
// The page is a SUGGESTED arrangement of tiles (core/Arrangement.kt) that the
// person may change: move, make narrower or wider, take off, put back, or go
// back to the suggestion. It is ARRANGED on eumeter's home grid in eumeter's
// edit mode — ui-core's EditTileGrid, EditPickBar, UndoChip, EditDoneButton,
// nothing of euweather's own (docs/FAMILY_UI.md §13) — as a plan of the page:
// each tile by its name.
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
// HOW ARRANGING IS ENTERED — the rule, so the graph's own hold is never taken:
// the gear's "Arrange", or a hold on the empty space under the last tile (a
// right-click there with a mouse). NEVER from inside a tile: a hold in the
// graph moves along it, a hold on words selects them, a chip or a row is
// tapped. This is the shared grid's own rule for an app's grid (PagedTileGrid:
// "a hold on empty space arranges; a hold on a tile is the tile's own").
// ──────────────────────────────────────────────────────────────────────────────

/**
 * The page's tiles where the arrangement puts them ([Arrangement.drawn]), on the family's grid; [tile] draws one.
 * Each tile is one column of whatever it draws (nothing at all, for a tile with nothing to say just now), with no
 * gaps of the grid's between tiles: the tiles bring their own air, as the page always had it.
 */
@Composable
internal fun PageTiles(cells: Map<String, FolderLayout.Cell>, tile: @Composable (PageTile) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val drawn = remember(cells, maxWidth) { Arrangement.drawn(cells, maxWidth.value) }
        PanelGridLayout(
            items = drawn.map { (t, c) ->
                PanelGridItem(PanelBox(id = t.ordinal.toLong(), gridCol = c.col, gridRow = c.row, gridColSpan = c.colSpan, gridRowSpan = c.rowSpan)) {
                    key(t) { Column(Modifier.fillMaxWidth()) { tile(t) } }
                }
            },
            modifier = Modifier.fillMaxWidth(), columnGap = 0.dp, rowGap = 0.dp, contentRows = true,
        )
    }
}

/** A hold here (or a right-click) arranges the page: the empty space under the last tile. */
@Composable
internal fun Modifier.holdToArrange(onArrange: () -> Unit): Modifier {
    val arrange by rememberUpdatedState(onArrange)
    return this
        .pointerInput(Unit) { detectTapGestures(onLongPress = { arrange() }) }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) arrange()
                }
            }
        }
}

/**
 * THE PAGE BEING ARRANGED: its tiles on eumeter's grid, by name. Drag to
 * move (what is covered steps aside), drag a corner to resize within the
 * tile's limits, ✕ to take off, tap to pick (the pick bar); a tap on empty
 * space puts the picked down, then leaves ([onDone]). Under the grid: what is
 * not on the page, to put back, and the way back to the suggested arrangement.
 * Every change can be taken back ([undo]).
 *
 * Above the grid, WHOSE arrangement this is: every place's, or only
 * [place]'s. Choosing "Only …" gives the place its own, begun as a copy of
 * the one it had; choosing "Every place" again shows it as every place is —
 * its own is kept, and is what "Only …" comes back to.
 */
@Composable
internal fun ArrangePage(store: Store, place: Place, undo: GridUndoState, onDone: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var picked by remember { mutableStateOf(setOf<Long>()) }
    // What is changed here: this page's own arrangement, or (null) the one for every place.
    val own = store.hasOwnArrangement(place.page)
    val whose = if (own) place.page else null
    val cells = store.arrangementOf(place.page)
    fun keyAt(id: Long) = Arrangement.keys.getOrNull(id.toInt())
    fun change(after: Map<String, FolderLayout.Cell>, label: String) {
        val before = cells
        if (Arrangement.normal(after) == before) return
        store.arrange(after, whose)
        // the undo puts back the arrangement that was changed, whichever is being looked at by then
        undo.offer(label) { store.arrange(before, whose) }
    }
    val done = { if (picked.isNotEmpty()) picked = emptySet() else onDone() }
    // New objects whenever the cells change: the edit grid reads a tile's box again only for a new list.
    class Placed(val tile: PageTile, val box: GridEdit.Box)
    val placed = remember(cells) {
        PageTile.entries.mapNotNull { t -> cells[t.key]?.let { c -> Placed(t, GridEdit.Box(t.ordinal.toLong(), c.col, c.row, c.colSpan, c.rowSpan, isSpacer = true)) } }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // the grid's width: the page's, inside its 12 dp margins
        val widthDp = (maxWidth - 24.dp).value
        Box(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
            fun remove(id: Long) { picked = picked - id; keyAt(id)?.let { change(Arrangement.removed(cells, it), "Undo remove") } }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                // Whose arrangement this is. A choice, not a switch: both answers are said.
                Text("This arrangement is for", Modifier.padding(start = 8.dp, top = 8.dp), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                ChipRow(Modifier.padding(bottom = 4.dp)) {
                    FilterChip(selected = !own, onClick = { picked = emptySet(); store.useOwnArrangement(place.page, false) }, label = { EuLabel("Every place") })
                    FilterChip(selected = own, onClick = { picked = emptySet(); store.useOwnArrangement(place.page, true) }, label = { EuLabel("Only ${place.name}", Modifier.widthIn(max = 220.dp)) })
                }
                EditTileGrid(
                    items = placed,
                    boxOf = { it.box },
                    lookOf = { EditTileLook(label = it.tile.title) },
                    onMove = { id, c, r, _, _ -> keyAt(id)?.let { change(Arrangement.moved(cells, it, c, r), "Undo move") } },
                    onDisplace = { id, c, r, _, _ -> keyAt(id)?.let { change(Arrangement.moved(cells, it, c, r), "Undo move") } },
                    onRemove = ::remove,
                    onOpenSettings = null,
                    onResizeWithPush = { id, _, _, cs, rs, _ -> keyAt(id)?.let { change(Arrangement.resized(cells, it, cs, rs, widthDp), "Undo resize") } },
                    picked = picked,
                    onTogglePick = { id -> picked = if (id in picked) picked - id else picked + id },
                    onDeadSpaceTap = done,
                    secondaryIsHold = true,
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
            onSettings = null,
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
}
