package com.eumeter.look

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * THE FAMILY'S COMMON PARTS (docs/FAMILY_UI.md) — the pieces every eu app
 * draws the same way, with eumeter's own screens as the model: the bar at
 * the top of a page, a settings section and its rows, the ask before
 * something goes, a label that never breaks a word. Beside the theme and,
 * like it, free of anything but Compose and Material's CORE icons (which
 * material3 itself brings), so an app outside ui-core compiles these files
 * alone (euview takes the whole package, eumessages copies the two files).
 */

/**
 * ONE ICON PER MEANING. The Outlined set, as eumeter uses it. These are the
 * meanings every app has; an app with the extended icon library uses the
 * same set for the rest (the table in docs/FAMILY_UI.md).
 */
object EuIcons {
    val Back: ImageVector get() = Icons.AutoMirrored.Outlined.ArrowBack
    /** Up to the parent (a folder's bar in a file browser). Back is the way you came; this is the place above. */
    val Up: ImageVector get() = EuGlyphs.Up
    val Close: ImageVector get() = Icons.Outlined.Close
    val Search: ImageVector get() = Icons.Outlined.Search
    val Settings: ImageVector get() = Icons.Outlined.Settings
    val Edit: ImageVector get() = Icons.Outlined.Edit
    /** Always drawn in the error colour (see [EuDeleteIcon]). */
    val Delete: ImageVector get() = Icons.Outlined.Delete
    val Share: ImageVector get() = Icons.Outlined.Share
    val More: ImageVector get() = Icons.Outlined.MoreVert
    val Add: ImageVector get() = Icons.Outlined.Add
    val Done: ImageVector get() = Icons.Outlined.Check
    val Previous: ImageVector get() = Icons.Outlined.KeyboardArrowUp
    val Next: ImageVector get() = Icons.Outlined.KeyboardArrowDown
    /** A row that leads somewhere. */
    val Into: ImageVector get() = EuGlyphs.Into
    /** Open in another app. */
    val OpenWith: ImageVector get() = EuGlyphs.OpenWith
    /** Drag to reorder: the grip on a row of [EuDragColumn]. */
    val Drag: ImageVector get() = EuGlyphs.Drag
    /** A list in ascending order (A→Z, oldest first): the arrow beside the sort key ([EuSortButton]). */
    val Ascending: ImageVector get() = EuGlyphs.Up
    /** A list in descending order (Z→A, newest first). */
    val Descending: ImageVector get() = EuGlyphs.Down
    /** Shown as a list ([EuViewToggle]): the same glyph as eumeter's cabinet list view (Material's ViewList). */
    val ListView: ImageVector get() = EuGlyphs.ListView
    /** Shown as a grid ([EuViewToggle]): Material's GridView, as eumeter's cabinets use it. */
    val GridView: ImageVector get() = EuGlyphs.GridView
    /** Browse by kind: eumeter's log Browse (Material's outlined Category). */
    val Browse: ImageVector get() = EuGlyphs.Browse
    /** In time order: eumeter's log Timeline (drawn in [EuGlyphs]). */
    val Timeline: ImageVector get() = EuGlyphs.Timeline
}

/**
 * A label that stays on ONE line: every button, chip and tab in the family.
 * A label too long for its place is shortened to an ellipsis, never wrapped
 * and never a word broken in half — and the fix for one that does not fit is
 * a shorter label or an icon, not a second line.
 */
@Composable
fun EuLabel(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current) {
    Text(text, modifier, color = color, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
}

/** The trash, in the error colour — the only place red is spent besides the word on a destructive button. */
@Composable
fun EuDeleteIcon(description: String?, modifier: Modifier = Modifier) {
    Icon(EuIcons.Delete, description, modifier, tint = MaterialTheme.colorScheme.error)
}

/**
 * The bar at the top of a page, as eumeter draws it: the back arrow (48 dp
 * touch, 24 dp icon), the title in titleLarge on one line, icon actions at
 * the end, and a divider under it. No coloured band, no elevation.
 *
 * EVERY PAGE'S BAR IS THIS ONE (A2, 2026-12-21). What a bar needs beyond
 * arrow, title and actions is a parameter here, never a copy drawn by hand:
 * a quiet line under the title ([sub]), Forward beside Back ([onForward]),
 * the arrow as Up ([up]), icon buttons at the very edge before the arrow
 * ([lead]: a drawer's door), a title that may take a second line
 * ([titleLines]). In a padded page the bar reaches both edges with
 * `Modifier.euBarBleed(gutter, gutter)`.
 */
@Composable
fun EuTopBar(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    divider: Boolean = true,
    /** The title can be pressed (a calendar's month: go to another); it carries a small arrow then. */
    onTitle: (() -> Unit)? = null,
    /** What stands before the title on an app's home (its mark, 28 dp); a page with a way back has the arrow there. */
    start: (@Composable RowScope.() -> Unit)? = null,
    /** A quiet line under the title (bodySmall, muted): a count, a motto, what the page is. Shown also when empty, so the bar keeps its height while it fills in. */
    sub: String? = null,
    /** How many lines [sub] may take; one, but for a line whose end must not be cut. */
    subLines: Int = 1,
    /** How many lines the title may take; one, but for a title that is a sentence (a figure's name). */
    titleLines: Int = 1,
    /** The arrow leads to the folder above and not the way you came: the Up glyph, named so. */
    up: Boolean = false,
    /** Forward, beside Back (a file browser's history); shown when there is somewhere forward to go. */
    onForward: (() -> Unit)? = null,
    /** Icon buttons at the very edge, before the arrow (a drawer's door, Back and Forward as a dimmed pair): no gutter before them. */
    lead: (@Composable RowScope.() -> Unit)? = null,
    /** The title can be selected and copied (a page whose title is the thing to copy: an entry's name). For a plain title: not with [sub] or [onTitle], where a press on it means something else. */
    selectable: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = if (onBack != null || lead != null) 0.dp else 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (lead != null) lead()
            if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
                if (up) Icon(EuIcons.Up, contentDescription = "Up to the folder above") else Icon(EuIcons.Back, contentDescription = "Back")
            }
            else if (start != null) { start(); Spacer(Modifier.width(10.dp)) }
            if (onForward != null) IconButton(onClick = onForward, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = "Forward")
            }
            val wraps = titleLines > 1
            if (sub != null) Column(Modifier.weight(1f).then(if (onTitle != null) Modifier.clickable(onClick = onTitle) else Modifier)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleLarge, maxLines = titleLines, softWrap = wraps, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (onTitle != null) Icon(androidx.compose.material.icons.Icons.Outlined.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = subLines, softWrap = subLines > 1, overflow = TextOverflow.Ellipsis)
            }
            else if (onTitle == null && selectable) Box(Modifier.weight(1f)) {
                androidx.compose.foundation.text.selection.SelectionContainer { Text(title, style = MaterialTheme.typography.titleLarge, maxLines = titleLines, softWrap = wraps, overflow = TextOverflow.Ellipsis) }
            }
            else if (onTitle == null) Text(title, style = MaterialTheme.typography.titleLarge, maxLines = titleLines, softWrap = wraps, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            else Row(Modifier.weight(1f)) {
                Row(Modifier.heightIn(min = 48.dp).clickable(onClick = onTitle), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleLarge, maxLines = titleLines, softWrap = wraps, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Icon(androidx.compose.material.icons.Icons.Outlined.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            actions()
        }
        if (divider) HorizontalDivider()
    }
}

/**
 * A BAR INSIDE A PADDED PAGE reaches the screen's edges all the same. Most
 * of eumeter's pages are one column in the 16 dp gutter with the bar as its
 * first row, which left the back arrow 16 dp further in than on the pages
 * whose bar sits outside the gutter. With this on the bar's row the arrow
 * is at the start edge and the last action 4 dp from the end, wherever the
 * row lives ([end] = [gutter] takes a divider to both edges).
 */
fun Modifier.euBarBleed(gutter: Dp = 16.dp, end: Dp = gutter - 4.dp): Modifier = layout { measurable, constraints ->
    val s = gutter.roundToPx()
    val extra = s + end.roundToPx()
    val wide = if (constraints.hasBoundedWidth) constraints.copy(
        minWidth = if (constraints.minWidth == 0) 0 else constraints.minWidth + extra,
        maxWidth = constraints.maxWidth + extra,
    ) else constraints
    val p = measurable.measure(wide)
    layout((p.width - extra).coerceAtLeast(0), p.height) { p.placeRelative(-s, 0) }
}

/** A settings section's heading: the name in titleMedium, and what it is in bodySmall, muted. */
@Composable
fun EuSection(title: String, about: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * THE FAMILY'S SWITCH COLOURS. On stays the accent. OFF HAS TO BE SEEN:
 * Material draws an off switch's thumb and border in `outline`, which in
 * this palette is the divider colour (#332C26 on a #1C1815 surface, 1.3:1 —
 * an off switch could hardly be found in the dark look, 2026-11-17). The off
 * thumb and border take the muted text colour (`onSurfaceVariant`) and the
 * track the top surface step: 4.3:1 thumb on track and 5.2:1 border on the
 * surface in dark, 5.4:1 and 5.9:1 in light. `outline` itself is left alone:
 * text-field, chip and segment borders read it too and stay as quiet as they were.
 */
@Composable
fun euSwitchColors(): SwitchColors = MaterialTheme.colorScheme.let { c ->
    SwitchDefaults.colors(
        uncheckedThumbColor = c.onSurfaceVariant,
        uncheckedBorderColor = c.onSurfaceVariant,
        uncheckedTrackColor = c.surfaceContainerHighest,
        uncheckedIconColor = c.surfaceContainerHighest,
    )
}

/** Material's Switch in the family's colours ([euSwitchColors]). Every switch in the family is this one. */
@Composable
fun EuSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) =
    // on the desktop at GNOME's size (EuDesk.SwitchScale), not the phone's 52 x 32
    Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = euDeskSwitch(modifier),
        enabled = enabled, colors = euSwitchColors())

/** A settings switch: the label (and what it does, muted) on the left, the switch at the end. The whole row flips it. */
@Composable
fun EuSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, about: String? = null, enabled: Boolean = true) {
    Row(modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        EuSwitch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/** A settings row that leads to another page: the label, and the arrow at the end. */
@Composable
fun EuNavRow(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, about: String? = null) {
    Row(modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(EuIcons.Into, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Which button of an ask ([EuConfirm]) has the keyboard when it opens, for a window used with one: true the confirming
 * one (Enter does it: only where the act can be taken back), false the one that changes nothing, null neither (as on a
 * phone, and as it was). With it the keyboard is IN the ask, so a key never goes to what stands behind it.
 */
val LocalEuAskFirst = androidx.compose.runtime.staticCompositionLocalOf<Boolean?> { null }

/**
 * The ask before something happens: the action on the right, Cancel on its
 * left, both plain text buttons. A [destructive] action's word is in the
 * error colour (eumeter's "Delete"). [other]: a second, harsher way to do it
 * beside the gentle one, in the error colour ("Archive", and beside it
 * "Delete for good"), so one question holds both and no second one follows.
 */
@Composable
fun EuConfirm(
    title: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    text: String? = null,
    destructive: Boolean = false,
    dismiss: String = "Cancel",
    other: String? = null,
    onOther: () -> Unit = {},
) {
    EuClosesOnBack(onDismiss)
    // where a window says so ([LocalEuAskFirst]) one of the two buttons has the keyboard when the ask opens
    val first = LocalEuAskFirst.current; val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    if (first != null) androidx.compose.runtime.LaunchedEffect(Unit) { for (i in 0 until 20) { if (runCatching { focus.requestFocus() }.isSuccess) break; androidx.compose.runtime.withFrameNanos { } } }
    fun androidx.compose.ui.Modifier.has(it: Boolean) = if (first == it) focusRequester(focus) else this
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        // a long ask (a list of what goes) scrolls: an AlertDialog's text slot doesn't by itself
        text = text?.let { { Text(it, modifier = androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) } },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = androidx.compose.ui.Modifier.has(true)) { EuLabel(confirm, color = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = androidx.compose.ui.Modifier.has(false)) { EuLabel(dismiss) }
            if (other != null) TextButton(onClick = onOther) { EuLabel(other, color = MaterialTheme.colorScheme.error) }
        },
    )
}

/**
 * THE GEAR AT THE TOP RIGHT OF AN APP'S HOME. Tapping it drops down the few
 * settings worth changing without leaving the page; the last item, under a
 * divider, is always "Open settings", which leads to full control. No way to
 * the other apps stands here (Jim, 2026-12-20: he means the links where one
 * app's thing shows in another, "not a top bar or gear menu").
 *
 * The quick items are written in the [EuGearMenuScope]: [EuGearMenuScope.Switch]
 * (flips in place, the menu stays open), [EuGearMenuScope.Choice] (one of
 * several: the row shows the chosen one, a tap unfolds the others — with two
 * it just flips), [EuGearMenuScope.Action] (does it and closes) and
 * [EuGearMenuScope.Divider] between groups. Only settings that also live on
 * the settings page belong here; order by use, never alphabetically.
 */
@Composable
fun EuGearMenu(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
    items: @Composable EuGearMenuScope.() -> Unit = {},
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }) {
            if (tint == Color.Unspecified) Icon(EuIcons.Settings, contentDescription = "Quick settings")
            else Icon(EuIcons.Settings, contentDescription = "Quick settings", tint = tint)
        }
        EuMenu(expanded = open, onDismissRequest = { open = false }) {
            EuGearMenuItems(close = { open = false }, onOpenSettings = onOpenSettings, items = items)
        }
    }
}

/**
 * THE GEAR'S CONTENTS, for a home that draws its own gear button and its own
 * `DropdownMenu` (eumeter: a 34 dp button in a tight row on the phone; on the
 * desktop the button is in the window's strip and the menu is anchored in the
 * page). Called inside that menu: the quick items, then the divider and
 * "Open settings" — the same order and words as [EuGearMenu]. [style] is the
 * menu's text style where the app's other menus use a different one.
 */
@Composable
fun EuGearMenuItems(
    close: () -> Unit,
    onOpenSettings: () -> Unit,
    style: TextStyle = if (EuDesk.active) MaterialTheme.typography.labelLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal) else MaterialTheme.typography.bodyLarge,
    items: @Composable EuGearMenuScope.() -> Unit,
) {
    val closeNow by rememberUpdatedState(close)
    val scope = remember(style) { EuGearMenuScope(style) { closeNow() } }
    scope.items()
    HorizontalDivider()
    EuMenuItem(text = { EuLabel("Open settings", style = style) }, onClick = { close(); onOpenSettings() })
}

/** What goes in an [EuGearMenu] above "Open settings". */
class EuGearMenuScope internal constructor(private val style: TextStyle, private val close: () -> Unit) {
    /** On or off, flipped where it stands; the menu stays open so several can be set in one visit. */
    @Composable
    fun Switch(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
        EuMenuItem(
            text = { EuLabel(label, style = style) },
            onClick = { onChange(!checked) },
            enabled = enabled,
            trailingIcon = {
                // The menu's row is 48 dp; the switch is drawn a little smaller so the row keeps its height.
                EuSwitch(checked = checked, onCheckedChange = onChange, enabled = enabled, modifier = Modifier.graphicsLayer(scaleX = 0.8f, scaleY = 0.8f))
            },
        )
    }

    /**
     * One of several. The row reads "label   chosen"; a tap unfolds the
     * options under it (the chosen one in the accent) and a pick folds them
     * again. With two options the tap simply takes the other.
     */
    @Composable
    fun Choice(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
        var unfolded by remember { mutableStateOf(false) }
        EuMenuItem(
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EuLabel(label, style = style)
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.width(24.dp))
                    EuLabel(options.getOrElse(selected) { "" }, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                }
            },
            onClick = {
                if (options.size == 2) onSelect(if (selected == 0) 1 else 0) else unfolded = !unfolded
            },
            trailingIcon = if (options.size > 2) {
                { Icon(if (unfolded) EuIcons.Previous else EuIcons.Next, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else null,
        )
        if (unfolded) options.forEachIndexed { i, name ->
            EuMenuItem(
                text = {
                    EuLabel(name, color = if (i == selected) MaterialTheme.colorScheme.primary else Color.Unspecified, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 16.dp))
                },
                onClick = { onSelect(i); unfolded = false },
                trailingIcon = if (i == selected) {
                    { Icon(EuIcons.Done, contentDescription = "Chosen", tint = MaterialTheme.colorScheme.primary) }
                } else null,
            )
        }
    }

    /**
     * THE THEME, in the gear: "Theme   Dark", unfolding Dark, Light, As the device, the same words and
     * order as [EuThemeRow] on the settings page (docs/SWEEP_2026-12-20.md E1). With nothing given it is
     * [EuTheme]'s own choice; an app that keeps the choice itself gives what is chosen and takes the pick.
     */
    @Composable
    fun Theme(choice: EuThemeChoice = EuTheme.choice, onChoose: (EuThemeChoice) -> Unit = { EuTheme.set(it) }) {
        Choice("Theme", EuThemeChoice.entries.map { it.label }, EuThemeChoice.entries.indexOf(choice)) { onChoose(EuThemeChoice.entries[it]) }
    }

    /**
     * HOW A LIST IS SHOWN, in the gear: "View" and the two view glyphs at
     * the end, the chosen one lit ([EuViewPick]). Never the words "List" /
     * "Grid" — the family shows a view by its icon everywhere (FAMILY_UI.md §12).
     */
    @Composable
    fun View(listView: Boolean, label: String = "View", onChange: (listView: Boolean) -> Unit) {
        EuMenuItem(
            text = { EuLabel(label, style = style) },
            onClick = { onChange(!listView) },
            trailingIcon = { EuViewPick(listView = listView, onChange = onChange) },
        )
    }

    /** The same, for a screen with more than two views (eumessages: List, Grid, By app): every glyph, the chosen one lit. A tap on the row goes to the next. */
    @Composable
    fun <V> View(options: List<EuViewOption<V>>, selected: V, label: String = "View", onSelect: (V) -> Unit) {
        EuMenuItem(
            text = { EuLabel(label, style = style) },
            onClick = { onSelect(options[(options.indexOfFirst { it.value == selected } + 1) % options.size].value) },
            trailingIcon = { EuViewPick(options, selected, onSelect) },
        )
    }

    /**
     * THE ORDER A LIST STANDS IN, in the gear: "Sort by   Modified ↓". A tap
     * unfolds the keys; picking the chosen one again flips its direction,
     * another starts its own way ([EuSorts.pick]) — the same rule as
     * [EuSortButton] and [EuSortHead].
     */
    @Composable
    fun <K> Sort(sort: EuSort<K>, keys: List<EuSortKey<K>>, label: String = "Sort by", onSort: (EuSort<K>) -> Unit) {
        var unfolded by remember { mutableStateOf(false) }
        val current = keys.firstOrNull { it.key == sort.key }
        EuMenuItem(
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EuLabel(label, style = style)
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.width(24.dp))
                    EuLabel(current?.label.orEmpty(), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                    EuSortArrow(sort.ascending, tint = MaterialTheme.colorScheme.primary)
                }
            },
            onClick = { if (keys.size == 1) onSort(EuSorts.pick(sort, keys[0])) else unfolded = !unfolded },
            trailingIcon = if (keys.size > 1) {
                { Icon(if (unfolded) EuIcons.Previous else EuIcons.Next, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else null,
        )
        if (unfolded) keys.forEach { k ->
            val on = k.key == sort.key
            EuMenuItem(
                text = {
                    EuLabel(k.label, color = if (on) MaterialTheme.colorScheme.primary else Color.Unspecified, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 16.dp))
                },
                onClick = { onSort(EuSorts.pick(sort, k)); unfolded = false },
                trailingIcon = if (on) {
                    { EuSortArrow(sort.ascending, tint = MaterialTheme.colorScheme.primary) }
                } else null,
            )
        }
    }

    /** A plain act: does it and closes the menu. */
    @Composable
    fun Action(label: String, enabled: Boolean = true, onClick: () -> Unit) {
        EuMenuItem(text = { EuLabel(label, style = style) }, onClick = { close(); onClick() }, enabled = enabled)
    }

    /** Between groups of quick items. */
    @Composable
    fun Divider() { HorizontalDivider() }
}


/**
 * A ONE-LINE LABEL THAT ALWAYS FITS ITS PLACE (Jim, 2026-12-06 and 12-07, eutime's tabs: "metronome word goes off
 * screen edge", "gets cut off right side last letters on some devices"). The word is laid out whole at its own size,
 * and where its place is narrower it is drawn smaller by exactly what is missing: never cut, never wrapped, on any
 * width of phone and at any size of the system's font. One pass, by arithmetic: nothing is tried and tried again
 * (the first cure stepped the font down until a floor of 8 sp, and below a narrow tab at a large font the floor
 * still cut it).
 */
@androidx.compose.runtime.Composable
fun EuFitLabel(text: String, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    androidx.compose.material3.Text(
        text, maxLines = 1, softWrap = false, letterSpacing = androidx.compose.ui.unit.TextUnit(0f, androidx.compose.ui.unit.TextUnitType.Sp),
        modifier = modifier.then(androidx.compose.ui.Modifier.layout { m, c ->
            val p = m.measure(c.copy(minWidth = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity))
            val w = if (c.hasBoundedWidth) minOf(p.width, c.maxWidth) else p.width
            val k = euFitScale(p.width, w)
            layout(w, p.height) {
                p.placeWithLayer(0, 0) { scaleX = k; scaleY = k; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }
            }
        }),
    )
}

/** How much smaller a word [wide] px wide is drawn to stand in [room] px: 1 when it fits. */
fun euFitScale(wide: Int, room: Int): Float = if (wide <= 0 || room >= wide) 1f else room.coerceAtLeast(0).toFloat() / wide
