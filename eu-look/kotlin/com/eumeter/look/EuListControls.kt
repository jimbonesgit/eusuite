package com.eumeter.look

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * LISTS: SORT AND VIEW — the family's one set of controls (Jim, 2026-11-20:
 * "why is it like 20 bespoke versions of that? the whole angle is internal
 * consistency in design"). docs/FAMILY_UI.md §12 is the rule; no app builds
 * its own.
 *
 *  - [EuSortButton]  a list's order, compact: "Modified ↓", a tap opens the keys.
 *  - [EuSortHead]    a table's column heading: the same words, the same arrow.
 *  - [EuViewToggle]  list ⇄ grid in a bar: ONE icon, the view a tap goes to.
 *  - [EuViewPick]    list | grid where a setting is chosen (gear, settings page);
 *                    or any screen's several views as glyphs ([EuViewOption]).
 *  - [EuListBar]     the order and the view in one quiet row above a list.
 *  - [EuGearMenuScope.Sort] / [EuGearMenuScope.View], [EuSortRow] / [EuViewRow]
 *    the same choices in the gear and on a settings page.
 *
 * One rule for every one of them ([EuSorts.pick]): picking the key a list is
 * already sorted by flips its direction; a new key starts its own way (names
 * A→Z, dates newest first). Direction is ALWAYS the arrow glyph (up =
 * ascending, down = descending) — never "▲", "↓" typed in a label or the
 * words "Ascending"/"Descending". A view is ALWAYS its icon, never the word.
 * Each screen remembers its choice on the device ([rememberEuSort],
 * [rememberEuListView] over the app's [EuListMemory]).
 */

/**
 * One key a list can be sorted by. [startsAscending]: the way a first pick of it goes (names true, dates and sizes false).
 * [directed] false = an order with no direction (eufiles' "Custom": the person's own arrangement): no arrow is drawn
 * for it and picking it again changes nothing. Every key is directed unless it says otherwise.
 */
data class EuSortKey<K>(val key: K, val label: String, val startsAscending: Boolean = true, val directed: Boolean = true)

/** The order a list stands in. */
data class EuSort<K>(val key: K, val ascending: Boolean)

/** The rules and the stored form, shared by every control above and by the screens' memories. */
object EuSorts {
    /** Picking [option]: the current key flips; another starts its own way. */
    fun <K> pick(current: EuSort<K>, option: EuSortKey<K>): EuSort<K> =
        if (option.key == current.key && option.directed) current.copy(ascending = !current.ascending)
        else EuSort(option.key, option.startsAscending)

    /**
     * The same rule for a TABLE THAT HAS ITS OWN ORDER (euweather's tables:
     * years in time order, months in the calendar's): a new key starts its
     * own way, the next pick of it flips it, and the pick after that gives
     * the table back its own order (null). [current] null = in its own order.
     */
    fun <K> cycle(current: EuSort<K>?, option: EuSortKey<K>): EuSort<K>? = when {
        current == null || current.key != option.key -> EuSort(option.key, option.startsAscending)
        current.ascending == option.startsAscending -> current.copy(ascending = !current.ascending)
        else -> null
    }

    /** "NAME:asc" / "MODIFIED:desc" — the form eumeter's cabinets have stored since 2026-09-09. */
    fun <K> encode(sort: EuSort<K>, name: (K) -> String = { it.toString() }): String =
        name(sort.key) + ":" + (if (sort.ascending) "asc" else "desc")

    /** The stored form read back; a key no longer offered, or nothing stored, gives [default]. */
    fun <K> decode(text: String?, keys: List<EuSortKey<K>>, default: EuSort<K>, name: (K) -> String = { it.toString() }): EuSort<K> {
        if (text.isNullOrBlank()) return default
        val parts = text.split(":")
        val key = keys.firstOrNull { name(it.key) == parts[0] }?.key ?: return default
        return EuSort(key, parts.getOrNull(1) != "desc")
    }

    /** The memory's names for one screen's choices. */
    fun sortSlot(screen: String) = "list.$screen.sort"
    fun viewSlot(screen: String) = "list.$screen.view"

    fun <K> read(memory: EuListMemory?, screen: String, keys: List<EuSortKey<K>>, default: EuSort<K>, name: (K) -> String = { it.toString() }): EuSort<K> =
        decode(memory?.read(sortSlot(screen)), keys, default, name)

    fun <K> write(memory: EuListMemory?, screen: String, sort: EuSort<K>, name: (K) -> String = { it.toString() }) {
        memory?.write(sortSlot(screen), encode(sort, name))
    }

    fun readView(memory: EuListMemory?, screen: String, defaultList: Boolean): Boolean =
        when (memory?.read(viewSlot(screen))) { "list" -> true; "grid" -> false; else -> defaultList }

    fun writeView(memory: EuListMemory?, screen: String, listView: Boolean) {
        memory?.write(viewSlot(screen), if (listView) "list" else "grid")
    }
}

/**
 * WHERE A SCREEN'S ORDER AND VIEW ARE KEPT: the app's own device-local
 * preferences (SharedPreferences on a phone, the desktop's Prefs) — never
 * the record. Two calls, so any store fits; an app provides it once through
 * [LocalEuListMemory] or hands it to [rememberEuSort] directly.
 */
interface EuListMemory {
    fun read(slot: String): String?
    fun write(slot: String, value: String)

    companion object {
        fun of(read: (String) -> String?, write: (String, String) -> Unit): EuListMemory = object : EuListMemory {
            override fun read(slot: String) = read(slot)
            override fun write(slot: String, value: String) = write(slot, value)
        }
    }
}

/** The app's [EuListMemory]; null = choices last as long as the screen does. */
val LocalEuListMemory = staticCompositionLocalOf<EuListMemory?> { null }

/** A screen's remembered choice: read [value], change it with [set] (which also stores it). */
class EuListChoice<T> internal constructor(initial: T, private val save: (T) -> Unit) {
    var value: T by mutableStateOf(initial)
        private set

    fun set(v: T) { value = v; save(v) }
}

/** This screen's order, remembered on the device under [screen] (a short stable name: "quick-notes", "cabinets"). */
@Composable
fun <K> rememberEuSort(
    screen: String,
    keys: List<EuSortKey<K>>,
    default: EuSort<K>,
    memory: EuListMemory? = LocalEuListMemory.current,
    name: (K) -> String = { it.toString() },
): EuListChoice<EuSort<K>> = remember(screen, memory) {
    EuListChoice(EuSorts.read(memory, screen, keys, default, name)) { EuSorts.write(memory, screen, it, name) }
}

/** This screen's view (true = list), remembered on the device under [screen]. */
@Composable
fun rememberEuListView(
    screen: String,
    defaultList: Boolean,
    memory: EuListMemory? = LocalEuListMemory.current,
): EuListChoice<Boolean> = remember(screen, memory) {
    EuListChoice(EuSorts.readView(memory, screen, defaultList)) { EuSorts.writeView(memory, screen, it) }
}

/** The direction, as the family draws it: the up or down arrow. */
@Composable
fun EuSortArrow(ascending: Boolean, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, size: Dp = 16.dp) {
    Icon(
        if (ascending) EuIcons.Ascending else EuIcons.Descending,
        contentDescription = if (ascending) "ascending" else "descending",
        tint = tint,
        modifier = modifier.padding(start = 4.dp).size(size),
    )
}

/**
 * A LIST'S ORDER, compact: a quiet text button reading the key and the
 * arrow ("Modified ↓"). With several keys a tap opens them (the chosen one
 * in the accent with its arrow); with one key (a list that only sorts by
 * date) a tap simply flips it.
 */
@Composable
fun <K> EuSortButton(
    sort: EuSort<K>,
    keys: List<EuSortKey<K>>,
    onSort: (EuSort<K>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Box(modifier) {
        TextButton(onClick = { if (keys.size == 1) onSort(EuSorts.pick(sort, keys[0])) else open = true }) {
            val now = keys.firstOrNull { it.key == sort.key }
            EuLabel(now?.label.orEmpty(), style = MaterialTheme.typography.labelLarge, color = muted)
            if (now?.directed != false) EuSortArrow(sort.ascending, tint = muted)
        }
        EuMenu(expanded = open, onDismissRequest = { open = false }) {
            keys.forEach { k ->
                val on = k.key == sort.key
                EuMenuItem(
                    text = { EuLabel(k.label, color = if (on) MaterialTheme.colorScheme.primary else Color.Unspecified) },
                    onClick = { open = false; onSort(EuSorts.pick(sort, k)) },
                    trailingIcon = if (on && k.directed) { { EuSortArrow(sort.ascending, tint = MaterialTheme.colorScheme.primary) } } else null,
                )
            }
        }
    }
}

/**
 * A TABLE'S COLUMN HEADING: the key's word, and on the column the table is
 * sorted by semibold and the arrow, in the text's own tone. A tap sorts by it
 * ([EuSorts.pick]). The host lays the columns out (their widths are its own).
 *
 * A table with an order of its own passes [onClear] (and [sort] null while
 * it stands in that order): then a tap goes by [EuSorts.cycle] — its own
 * way, the other way, then [onClear] gives the table back its own order.
 * Added 2026-11-20 for euweather's tables; without [onClear] nothing changes.
 */
@Composable
fun <K> EuSortHead(
    key: EuSortKey<K>,
    sort: EuSort<K>?,
    onSort: (EuSort<K>) -> Unit,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = false,
    onClear: (() -> Unit)? = null,
) {
    val active = sort != null && key.key == sort.key
    // (the column a table is sorted by is told by its weight and its arrow, in the text's own tone: the accent is for news)
    val colour = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier
            .clickable(role = Role.Button, onClickLabel = "Sort by ${key.label}") {
                if (onClear != null) EuSorts.cycle(sort, key).let { if (it == null) onClear() else onSort(it) }
                else onSort(if (sort == null) EuSort(key.key, key.startsAscending) else EuSorts.pick(sort, key))
            }
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start,
    ) {
        Text(
            key.label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = colour,
            textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (active) EuSortArrow(sort!!.ascending, tint = colour, size = 14.dp)
    }
}

/**
 * LIST ⇄ GRID in a bar: one icon button showing the view a tap goes TO (the
 * grid glyph while you look at the list), as eumeter's cabinets have since
 * 2026-11-06 ("an ICON for the view it switches to, not the word"). A host
 * with mouse tooltips wraps it in its own (the label is [euViewToggleLabel]).
 */
@Composable
fun EuViewToggle(
    listView: Boolean,
    onChange: (listView: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    IconButton(onClick = { onChange(!listView) }, modifier = modifier) {
        Icon(if (listView) EuIcons.GridView else EuIcons.ListView, contentDescription = euViewToggleLabel(listView), tint = tint)
    }
}

/** What [EuViewToggle] does, in words: for its tooltip and for screen readers. */
fun euViewToggleLabel(listView: Boolean): String = if (listView) "View as a grid" else "View as a list"

/** One of a screen's views for [EuViewPick]: its glyph, and its name for the tooltip and screen readers. */
data class EuViewOption<V>(val value: V, val icon: ImageVector, val label: String)

/** A host's tooltip around one control ([EuViewPick]'s segments): desktop passes its LabelTooltip; null = none (a phone). */
typealias EuTooltip = @Composable (label: String, content: @Composable () -> Unit) -> Unit

/** The list and the grid, as [EuViewPick] offers them. */
fun euListGridOptions(): List<EuViewOption<Boolean>> = listOf(
    EuViewOption(true, EuIcons.ListView, "List"),
    EuViewOption(false, EuIcons.GridView, "Grid"),
)

/**
 * LIST | GRID where a view is CHOSEN rather than flipped (a gear item, a
 * settings row, a default for every folder): both glyphs in one soft pill,
 * the chosen one lit in the accent.
 */
@Composable
fun EuViewPick(listView: Boolean, onChange: (listView: Boolean) -> Unit, modifier: Modifier = Modifier, tooltip: EuTooltip? = null) {
    EuViewPick(euListGridOptions(), listView, onChange, modifier, tooltip)
}

/**
 * A SCREEN'S VIEWS, any number of them (eumeter's log: Browse · Timeline ·
 * Grid): one soft pill of glyphs, the chosen one lit in the accent — never
 * the words. Each glyph's [EuViewOption.label] is its content description
 * and, where the host passes [tooltip], its tooltip.
 */
@Composable
fun <V> EuViewPick(
    options: List<EuViewOption<V>>,
    selected: V,
    onSelect: (V) -> Unit,
    modifier: Modifier = Modifier,
    tooltip: EuTooltip? = null,
) {
    val c = MaterialTheme.colorScheme
    Row(modifier.clip(EuShapes.Pill).background(c.surfaceVariant).selectableGroup()) {
        for (option in options) {
            val on = option.value == selected
            val segment: @Composable () -> Unit = {
                Box(
                    Modifier.clip(EuShapes.Pill)
                        .then(if (on) Modifier.background(c.primary.copy(alpha = 0.20f)) else Modifier)
                        .selectable(selected = on, role = Role.Tab, onClick = { onSelect(option.value) })
                        .pointerHoverIcon(PointerIcon.Hand)
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                ) {
                    Icon(
                        option.icon,
                        contentDescription = option.label,
                        tint = if (on) c.primary else c.onSurfaceVariant,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            if (tooltip != null) tooltip(option.label, segment) else segment()
        }
    }
}

/**
 * THE ROW ABOVE A LIST: its order at the start, anything the screen adds
 * ([actions]) and the view toggle at the end. Either half may be absent
 * (null [sort] = a list with one fixed order; null [listView] = no grid).
 */
@Composable
fun <K> EuListBar(
    sort: EuSort<K>?,
    keys: List<EuSortKey<K>>,
    onSort: (EuSort<K>) -> Unit,
    modifier: Modifier = Modifier,
    listView: Boolean? = null,
    onListView: (Boolean) -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (sort != null) EuSortButton(sort, keys, onSort)
        Spacer(Modifier.weight(1f))
        actions()
        if (listView != null) EuViewToggle(listView, onListView)
    }
}

/** A settings row for a list's order: the label (and what it is, muted) on the left, [EuSortButton] at the end. */
@Composable
fun <K> EuSortRow(
    sort: EuSort<K>,
    keys: List<EuSortKey<K>>,
    onSort: (EuSort<K>) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Sort by",
    about: String? = null,
) {
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        EuSortButton(sort, keys, onSort)
    }
}

/** A settings row for a list's view: the label on the left, [EuViewPick] at the end. */
@Composable
fun EuViewRow(
    listView: Boolean,
    onChange: (listView: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "View",
    about: String? = null,
) {
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        EuViewPick(listView, onChange)
    }
}

/** The same row for a screen with more than two views: every glyph, the chosen one lit. */
@Composable
fun <V> EuViewRow(
    options: List<EuViewOption<V>>,
    selected: V,
    onSelect: (V) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "View",
    about: String? = null,
) {
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        EuViewPick(options, selected, onSelect)
    }
}
