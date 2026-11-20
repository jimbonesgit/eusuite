package com.eumeter.ui.filesmanager

import com.eumeter.ui.grid.GRID_COLUMNS
import com.eumeter.ui.grid.GridEdit

/**
 * A FOLDER, ARRANGED (Jim, 2026-11-18: "eufiles should let you arrange ALL
 * your files and folders in a grid like eumeter … spatial analogies").
 *
 * The grid is eumeter's: [GRID_COLUMNS] columns, and every file or folder a
 * tile [SPAN] columns wide and one row tall — four to a row, the way two-wide
 * tiles sit on eumeter's home — so the placement questions are answered by
 * eumeter's own rules ([GridEdit]): a drop on an arranged tile bumps it to
 * the nearest free cell, the flow fills reading order in steps of two.
 *
 * Nothing is stored for a folder nobody arranged. Moving a tile stores THAT
 * tile's cell (and those of arranged tiles it bumps), keyed by name, in
 * eufiles' own settings on this device — never in the folder. Everything not
 * arranged flows, in the folder's sort order, into the free cells from the
 * top, after the arranged tiles have taken theirs; so a file that appears
 * takes the first free cell and one that goes leaves its cell free, and the
 * arranged tiles never move by themselves.
 *
 * Pure: names in, cells out.
 */
internal object FolderLayout {
    const val SPAN = 2
    /** Tiles per row. */
    const val PER_ROW = GRID_COLUMNS / SPAN

    data class Cell(val col: Int, val row: Int)

    /** Clamped into the grid: a tile two wide fits columns 0..[GRID_COLUMNS]-[SPAN]. */
    fun clamp(c: Cell) = Cell(c.col.coerceIn(0, GRID_COLUMNS - SPAN), c.row.coerceAtLeast(0))

    /**
     * Where every one of [order] goes: the arranged ones at their cells (in
     * reading order; one that would overlap an earlier one goes to the nearest
     * free cell), then the rest, in order, into the first free cells.
     * Duplicate names (possible in eumeter's cabinet views) keep the first's
     * cell; later twins flow.
     */
    fun place(order: List<String>, arranged: Map<String, Cell>): Map<String, Cell> {
        val out = LinkedHashMap<String, Cell>(order.size * 2)
        val occupied = HashSet<Pair<Int, Int>>()
        fun take(name: String, c: Cell) { out[name] = c; for (dc in 0 until SPAN) occupied += (c.col + dc) to c.row }
        fun free(c: Cell) = (0 until SPAN).all { dc -> ((c.col + dc) to c.row) !in occupied }
        val present = order.toHashSet()
        arranged.entries.filter { it.key in present }
            .sortedWith(compareBy({ clamp(it.value).row }, { clamp(it.value).col }, { it.key }))
            .forEach { (name, cell) ->
                val c = clamp(cell)
                if (free(c)) take(name, c)
                else { val (fc, fr) = GridEdit.nearestFreeCell(SPAN, 1, c.col, c.row, occupied); take(name, Cell(fc, fr)) }
            }
        // the flow: a cursor in reading order, steps of SPAN (GridEdit.firstFreeCell's rule, without rescanning from the top)
        var row = 0; var col = 0
        for (name in order) {
            if (name in out) continue
            while (!free(Cell(col, row))) { col += SPAN; if (col > GRID_COLUMNS - SPAN) { col = 0; row++ } }
            take(name, Cell(col, row))
            col += SPAN; if (col > GRID_COLUMNS - SPAN) { col = 0; row++ }
        }
        return out
    }

    /**
     * [name] dropped on [to]: what is stored afterwards. The mover takes [to];
     * every ARRANGED tile its footprint covers goes to the nearest free cell
     * among the arranged (GridEdit.displacementsFor) and is stored there; the
     * unarranged simply flow around. Entries for names no longer in [order]
     * are dropped — a move is when the folder's arrangement is written, so
     * that is when it is tidied.
     */
    fun move(order: List<String>, arranged: Map<String, Cell>, name: String, to: Cell): Map<String, Cell> {
        val target = clamp(to)
        val placed = place(order, arranged)
        val keep = arranged.filterKeys { it in placed }
        val ids = (keep.keys + name).toList()
        val boxes = ids.mapIndexed { i, n ->
            val c = if (n == name) placed[n] ?: target else placed.getValue(n)
            GridEdit.Box(i.toLong(), c.col, c.row, SPAN, 1)
        }
        val movingId = ids.indexOf(name).toLong()
        val pushes = GridEdit.displacementsFor(movingId, target.col, target.row, SPAN, 1, boxes)
        val out = LinkedHashMap<String, Cell>()
        keep.forEach { (n, _) -> out[n] = placed.getValue(n) }
        pushes.forEach { (id, c, r) -> out[ids[id.toInt()]] = Cell(c, r) }
        out[name] = target
        return out
    }

    /** Does going from arrangement [before] to [after] move anything on screen? (A drop back on its own cell doesn't.) */
    fun changes(order: List<String>, before: Map<String, Cell>, after: Map<String, Cell>): Boolean =
        place(order, before) != place(order, after)

    /** Rows the placement takes (0 for an empty folder). */
    fun rows(placed: Map<String, Cell>): Int = (placed.values.maxOfOrNull { it.row } ?: -1) + 1

    // ── stored as one line per tile: "<col>,<row>\t<name>" ──
    fun encode(m: Map<String, Cell>): String? =
        m.filterKeys { '\n' !in it }.takeIf { it.isNotEmpty() }?.entries?.joinToString("\n") { (n, c) -> "${c.col},${c.row}\t$n" }

    fun decode(s: String?): Map<String, Cell> {
        if (s.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, Cell>()
        for (line in s.split('\n')) {
            val tab = line.indexOf('\t'); if (tab <= 0) continue
            val (c, r) = line.substring(0, tab).split(',').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 } ?: continue
            val name = line.substring(tab + 1)
            if (name.isEmpty()) continue
            out[name] = clamp(Cell(c, r))
        }
        return out
    }
}
