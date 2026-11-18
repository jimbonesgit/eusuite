package com.eumeter.ui.cabinet

import com.eumeter.look.EuLabel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * One row of the classic view (FILING_CABINET_SPEC.md §8): "name /
 * modified / size, sort by any, drawers first". A file-manager row — the
 * host fills in whatever attributes it knows; nulls render as "—".
 */
data class DrawerListItem(
    val key: String,
    val kind: Kind,
    val name: String,
    /** The kind column's text: "note", "to-do", "room", "2 metrics", "pdf"… */
    val detail: String = "",
    /** When its content last changed — a note's latest version, a drawer's
     *  own row, a file's mtime. */
    val modifiedAt: Long? = null,
    /** When THIS device last opened it — device-local, never in the record. */
    val openedAt: Long? = null,
    /** Notes: the length of their text; files: bytes on disk. */
    val sizeBytes: Long? = null,
    /** Drawers and cabinets: what they hold. */
    val count: Int? = null,
) {
    enum class Kind { CABINET, DRAWER, NOTE, PANEL, FILE }

    val isFolder: Boolean get() = kind == Kind.CABINET || kind == Kind.DRAWER
}

/** The attributes a classic view can be sorted by — one per column. */
enum class DrawerSort(val label: String) {
    NAME("Name"), KIND("Kind"), MODIFIED("Modified"), OPENED("Opened"), SIZE("Size");

    companion object {
        fun fromName(name: String?): DrawerSort = entries.firstOrNull { it.name == name } ?: NAME
    }
}

/**
 * Drawers first (the spec), then the chosen attribute, name as the tie-break.
 * Sorting BY KIND is the one exception: there the kind order itself is the
 * whole point (cabinet, drawer, note, panel, file), so the folders-first
 * pin steps aside and flipping the direction really does put notes above
 * drawers — pinned, the arrow changed nothing anyone could see.
 *
 * [keepOrder]: the host's order IS the name order. A host that hands over a
 * flattened tree (the Cabinets screen: parents before children, each level
 * A–Z, depth in the indent) has already sorted by name in the only sense
 * that keeps the tree readable — re-sorting those names flat floated deep
 * drawers up between cabinets. With it set, the Name column leaves the
 * given order alone (reversed when descending); every other column sorts
 * as usual.
 */
fun sortDrawerItems(
    items: List<DrawerListItem>,
    sort: DrawerSort,
    ascending: Boolean,
    keepOrder: Boolean = false,
): List<DrawerListItem> {
    if (keepOrder && sort == DrawerSort.NAME) return if (ascending) items else items.reversed()
    val kindOrder = listOf(
        DrawerListItem.Kind.CABINET, DrawerListItem.Kind.DRAWER, DrawerListItem.Kind.NOTE,
        DrawerListItem.Kind.PANEL, DrawerListItem.Kind.FILE,
    )
    fun sizeKey(it: DrawerListItem): Long = it.sizeBytes ?: it.count?.toLong() ?: -1L
    val attribute: Comparator<DrawerListItem> = when (sort) {
        DrawerSort.NAME     -> compareBy { it.name.lowercase() }
        DrawerSort.KIND     -> compareBy({ kindOrder.indexOf(it.kind) }, { it.detail.lowercase() })
        DrawerSort.MODIFIED -> compareBy { it.modifiedAt ?: Long.MIN_VALUE }
        DrawerSort.OPENED   -> compareBy { it.openedAt ?: Long.MIN_VALUE }
        DrawerSort.SIZE     -> compareBy { sizeKey(it) }
    }
    val directed = if (ascending) attribute else attribute.reversed()
    val foldersFirst: Comparator<DrawerListItem> =
        if (sort == DrawerSort.KIND) Comparator { _, _ -> 0 }
        else compareBy { if (it.isFolder) 0 else 1 }
    return items.sortedWith(
        foldersFirst
            .then(directed)
            .thenBy { it.name.lowercase() },
    )
}

/**
 * The CLASSIC view of a drawer surface: the same items as the grid — doors,
 * notes, other panels, then the folder's own files — as a sortable list.
 * Wide enough, it lays out as columns under a clickable header (a file
 * manager); narrower, the attributes fold under the name and the header
 * becomes a row of sort chips. Shared by both platforms; the host builds
 * the items, remembers the sort, and handles taps.
 */
/**
 * One thing a row's menu can do. The platforms supply the list per row
 * ([DrawerListView.actionsFor]); the list draws the menu, so long-press
 * (touch) and right-click (mouse) open the same menu in the same place
 * on both. [destructive] draws in the error colour.
 */
data class RowAction(val label: String, val destructive: Boolean = false, val onPick: () -> Unit)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DrawerListView(
    items: List<DrawerListItem>,
    onOpen: (DrawerListItem) -> Unit,
    modifier: Modifier = Modifier,
    sort: DrawerSort = DrawerSort.NAME,
    ascending: Boolean = true,
    onSortChange: (DrawerSort, Boolean) -> Unit = { _, _ -> },
    /** The row's menu (long-press / right-click): Open, Rename, Move, Delete… Null = no menu. */
    actionsFor: ((DrawerListItem) -> List<RowAction>)? = null,
    /** Middle-click: open aside (a new tab on the desktop). Null = nothing. */
    onAltOpen: ((DrawerListItem) -> Unit)? = null,
    /** The given order stands for the Name column (see [sortDrawerItems]). */
    keepOrder: Boolean = false,
) {
    val sorted = remember(items, sort, ascending, keepOrder) { sortDrawerItems(items, sort, ascending, keepOrder) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    fun pick(column: DrawerSort) {
        // Clicking the active column flips its direction; a new column
        // starts the way a file manager does — names A→Z, dates newest first.
        if (column == sort) onSortChange(column, !ascending)
        else onSortChange(column, column == DrawerSort.NAME || column == DrawerSort.KIND)
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val wide = maxWidth >= 560.dp
        Column(Modifier.fillMaxWidth()) {
            if (wide) {
                ColumnHeader(sort, ascending, ::pick)
            } else {
                SortChips(sort, ascending, ::pick)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            if (sorted.isEmpty()) {
                Text(
                    "Nothing here yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp),
                )
            }
            sorted.forEach { item ->
                Box(Modifier.fillMaxWidth()) {
                RowMenu(
                    expanded = menuFor == item.key,
                    actions = actionsFor?.invoke(item).orEmpty(),
                    onDismiss = { menuFor = null },
                    copyText = item.name,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .mouseButtons(
                            onSecondary = actionsFor?.let { { menuFor = item.key } },
                            onTertiary = onAltOpen?.let { { it(item) } },
                        )
                        .combinedClickable(
                            onClick = { onOpen(item) },
                            onLongClick = actionsFor?.let { { menuFor = item.key } },
                        )
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = glyphFor(item.kind),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(12.dp))
                    // COPYABLE — the name is the person's own. A row with a
                    // menu copies from it ("Copy name": its long-press is
                    // taken); a row without one selects in place, and a tap
                    // still opens it (the sticky-note card's arrangement).
                    Copyable(enabled = actionsFor == null, modifier = Modifier.weight(1f)) {
                    if (wide) {
                        Text(
                            item.name, style = MaterialTheme.typography.bodyLarge,
                            // A long name wraps rather than losing its end.
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Column(Modifier.fillMaxWidth()) {
                            Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = listOfNotNull(
                                    item.detail.takeIf { it.isNotBlank() },
                                    item.modifiedAt?.let { "edited " + formatListDate(it) },
                                    item.openedAt?.let { "opened " + formatListDate(it) },
                                    sizeText(item).takeIf { it != "—" },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    }
                    if (wide) {
                        Cell(item.detail, KIND_W)
                        Cell(formatListDate(item.modifiedAt), DATE_W)
                        Cell(formatListDate(item.openedAt), DATE_W)
                        Cell(sizeText(item), SIZE_W, alignEnd = true)
                    }
                }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
        }
    }
}

/**
 * The row's menu, anchored at the row's start — the same DropdownMenu on
 * both platforms. [copyText] adds "Copy name" last: the row's long-press
 * belongs to this menu, so copying its text lives here too.
 */
@Composable
internal fun RowMenu(expanded: Boolean, actions: List<RowAction>, onDismiss: () -> Unit, copyText: String? = null) {
    if (actions.isEmpty()) return
    val clipboard = LocalClipboardManager.current
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        actions.forEach { a ->
            DropdownMenuItem(
                text = {
                    Text(
                        a.label,
                        color = if (a.destructive) MaterialTheme.colorScheme.error else Color.Unspecified,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    )
                },
                onClick = { onDismiss(); a.onPick() },
            )
        }
        if (copyText != null) {
            DropdownMenuItem(
                text = { EuLabel("Copy name") },
                onClick = { onDismiss(); clipboard.setText(AnnotatedString(copyText)) },
            )
        }
    }
}

/**
 * Selectable text inside a tappable row (COPYABLE, Jim): the selection
 * container sits INSIDE the clickable, so a tap still opens the row and a
 * long-press (touch) or drag (mouse) selects the words. Off when the row's
 * long-press already means something — then the menu carries "Copy name".
 */
@Composable
internal fun Copyable(enabled: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    // The modifier (a row weight, at the one call) goes on a Box:
    // SelectionContainer drops a weight on this Compose version.
    if (enabled) Box(modifier, propagateMinConstraints = true) { SelectionContainer { content() } }
    else Box(modifier) { content() }
}

private val KIND_W = 76.dp
private val DATE_W = 104.dp
private val SIZE_W = 72.dp

@Composable
private fun Cell(text: String, width: androidx.compose.ui.unit.Dp, alignEnd: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
        modifier = Modifier.width(width).padding(start = 8.dp),
    )
}

@Composable
private fun ColumnHeader(sort: DrawerSort, ascending: Boolean, onPick: (DrawerSort) -> Unit) {
    @Composable
    fun Head(column: DrawerSort, modifier: Modifier, alignEnd: Boolean = false) {
        val active = column == sort
        Text(
            text = column.label + if (active) (if (ascending) " ▲" else " ▼") else "",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
            maxLines = 1,
            modifier = modifier.clickable { onPick(column) }.padding(vertical = 6.dp),
        )
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
    ) {
        // The glyph column's width, so the header lines up with the rows.
        Spacer(Modifier.width(26.dp))
        Head(DrawerSort.NAME, Modifier.weight(1f))
        Head(DrawerSort.KIND, Modifier.width(KIND_W).padding(start = 8.dp))
        Head(DrawerSort.MODIFIED, Modifier.width(DATE_W).padding(start = 8.dp))
        Head(DrawerSort.OPENED, Modifier.width(DATE_W).padding(start = 8.dp))
        Head(DrawerSort.SIZE, Modifier.width(SIZE_W).padding(start = 8.dp), alignEnd = true)
    }
}

@Composable
private fun SortChips(sort: DrawerSort, ascending: Boolean, onPick: (DrawerSort) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp).horizontalScroll(rememberScrollState()),
    ) {
        Text(
            "Sort", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DrawerSort.entries.forEach { column ->
            val active = column == sort
            FilterChip(
                selected = active,
                onClick = { onPick(column) },
                label = { EuLabel(column.label + if (active) (if (ascending) " ▲" else " ▼") else "") },
            )
        }
    }
}

internal fun glyphFor(kind: DrawerListItem.Kind): String = when (kind) {
    DrawerListItem.Kind.CABINET -> "▣"
    DrawerListItem.Kind.DRAWER -> "▭"
    DrawerListItem.Kind.NOTE -> "≡"
    DrawerListItem.Kind.PANEL -> "◫"
    DrawerListItem.Kind.FILE -> "◌"
}

private fun sizeText(item: DrawerListItem): String = when {
    item.sizeBytes != null -> humanListSize(item.sizeBytes)
    item.count != null -> when (item.count) { 0 -> "empty"; 1 -> "1 item"; else -> "${item.count} items" }
    else -> "—"
}

/** "512 B" / "12 KB" / "1.3 MB" — the same shape on both platforms. */
fun humanListSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
}

/** Compact file-manager dates: "14:02" today, "Yesterday", "3 Sep", "3 Sep 2025". */
fun formatListDate(at: Long?, now: Long = System.currentTimeMillis()): String {
    if (at == null || at <= 0L) return "—"
    val cal = Calendar.getInstance().apply { timeInMillis = at }
    val today = Calendar.getInstance().apply { timeInMillis = now }
    val sameDay = cal.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
        cal.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
    if (sameDay) return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(at))
    val yesterday = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    if (cal.get(Calendar.YEAR) == yesterday.get(Calendar.YEAR) &&
        cal.get(Calendar.DAY_OF_YEAR) == yesterday.get(Calendar.DAY_OF_YEAR)
    ) return "Yesterday"
    val pattern = if (cal.get(Calendar.YEAR) == today.get(Calendar.YEAR)) "d MMM" else "d MMM yyyy"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(at))
}

/**
 * The device-local "last opened" ledger behind the Opened column: a small
 * JSON object of item key → epoch ms, kept in each platform's preferences
 * (never the record — when YOU opened something is not a fact about it).
 * Capped so it can't grow without bound.
 *
 * It also keeps HOW OFTEN, for search (2026-11-18, [SearchRank]): under
 * [USES] a key → a decayed count of opens (each open adds 1, and the whole
 * count halves every [SearchRank.HALF_LIFE_MS] since the last open). The
 * last-opened map is unchanged, so an older reader still reads it.
 */
object OpenedLedger {
    private const val CAP = 400
    /** The member holding the decayed open counts; never an item key (items are "kind:id"). */
    const val USES = "~uses"

    /** One item's use: when it was last opened, and its decayed open count as of then. */
    data class Use(val lastOpened: Long, val count: Double)

    fun parse(json: String?): Map<String, Long> {
        if (json.isNullOrBlank()) return emptyMap()
        val o = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return emptyMap()
        return o.keys().asSequence().filter { it != USES }.associateWith { o.optLong(it) }.filterValues { it > 0L }
    }

    /** Every item's last open and decayed count; an item opened before counts were kept counts as one open. */
    fun uses(json: String?): Map<String, Use> {
        if (json.isNullOrBlank()) return emptyMap()
        val o = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return emptyMap()
        val counts = o.optJSONObject(USES)
        return parse(json).mapValues { (k, at) -> Use(at, counts?.optDouble(k, 1.0)?.takeIf { !it.isNaN() } ?: 1.0) }
    }

    fun withOpened(json: String?, key: String, at: Long = System.currentTimeMillis()): String {
        val last = parse(json).toMutableMap()
        val uses = uses(json)
        val before = uses[key]
        val count = (before?.let { SearchRank.decayed(it, at) } ?: 0.0) + 1.0
        last[key] = at
        val kept = if (last.size > CAP) last.entries.sortedByDescending { it.value }.take(CAP).associate { it.key to it.value } else last
        val out = org.json.JSONObject(kept as Map<*, *>)
        val c = org.json.JSONObject()
        kept.keys.forEach { k ->
            val n = if (k == key) count else uses[k]?.count ?: 1.0
            // Rounded: a ledger is preferences, not a log.
            c.put(k, Math.round(n * 1000.0) / 1000.0)
        }
        out.put(USES, c)
        return out.toString()
    }
}
