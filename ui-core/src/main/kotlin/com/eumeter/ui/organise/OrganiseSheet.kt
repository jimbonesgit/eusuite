package com.eumeter.ui.organise

import com.eumeter.look.EuLabel
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DoorFront
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.cabinet.FoldGroup
import com.eumeter.ui.cabinet.FoldRow
import com.eumeter.ui.cabinet.FoldSearchField
import com.eumeter.ui.cabinet.FoldedGroups
import com.eumeter.ui.cabinet.foldMatches

/** Which slice of the layer is shown. */
private sealed interface OrgFilter {
    data object All : OrgFilter
    data object Nowhere : OrgFilter
    data object Elsewhere : OrgFilter
    data object Twice : OrgFilter
    data object Loose : OrgFilter
    data class In(val drawerId: Long) : OrgFilter
}

/**
 * ORGANISE THIS LAYER (OrganiseModel.kt). Unfocused: pick any number of
 * things and Move them (out of every other place here), Add them to one
 * more place, or Take them off. Focused on a drawer (its "+" button):
 * ticking a thing marks it to go in, unticking marks it to come out, and
 * NOTHING CHANGES UNTIL ✓ (Jim, 2026-10-31: "don't add right away,
 * check the box and confirm") — a loose copy on the surface moves in
 * rather than doubling.
 *
 * The filters narrow EACH OTHER (Jim: "if filtered by apps already only
 * see drawer options that contain apps … and the other way around"): a
 * place chip shows only while something of the chosen kinds is there, a
 * kind chip only while the chosen place holds that kind.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun OrganiseSheet(
    items: List<OrgItem>,
    drawers: List<OrgDrawer>,
    surfaceName: String,
    focusDrawerId: Long?,
    onPut: (List<OrgItem>, OrgTarget, move: Boolean) -> Unit,
    onRemove: (List<OrgItem>) -> Unit,
    onApply: (drawerId: Long, ins: List<OrgItem>, outs: List<OrgItem>) -> Unit,
    onDismiss: () -> Unit,
    /** An app's own icon by its key ([OrgItem.pkg]) — the phone's launcher icon, the desktop's program icon; null: the kind's glyph. */
    appIcon: (@Composable (key: String) -> ImageBitmap?)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf<OrgFilter>(OrgFilter.All) }
    var kinds by remember { mutableStateOf(emptySet<OrgKind>()) }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    /** Focused mode: key → wanted in the drawer (true) or out (false), until ✓. */
    var pending by remember { mutableStateOf(emptyMap<String, Boolean>()) }
    var naming by remember { mutableStateOf<Boolean?>(null) }   // new drawer for a move (true) / add (false)
    val focusName = focusDrawerId?.let { id -> drawers.firstOrNull { it.id == id }?.name }

    fun placeName(p: OrgPlace) = if (p.loose) surfaceName else p.holderName
    fun matchesQuery(item: OrgItem) = query.isBlank() || item.name.contains(query.trim(), ignoreCase = true)
    fun matchesKinds(item: OrgItem) = kinds.isEmpty() || item.kind in kinds
    fun matches(item: OrgItem, f: OrgFilter) = when (f) {
        OrgFilter.All -> true
        OrgFilter.Nowhere -> item.nowhere
        OrgFilter.Elsewhere -> item.places.isEmpty() && item.elsewhere.isNotEmpty()
        OrgFilter.Twice -> item.places.size > 1
        OrgFilter.Loose -> item.places.any { it.loose }
        is OrgFilter.In -> item.places.any { it.holderId == f.drawerId }
    }
    // Each chip row is counted against the OTHER row's choice.
    val forPlaces = items.filter { matchesQuery(it) && matchesKinds(it) }
    val forKinds = items.filter { matchesQuery(it) && matches(it, filter) }
    val shown = forPlaces.filter { matches(it, filter) }

    // THE SHEET HOLDS STILL (2026-10-31: "the scroll is sometimes buggy"):
    // a list flung back to its top used to drag the whole sheet down
    // instead. The list keeps its own leftover scroll and fling; the sheet
    // closes from ✕, back, or a tap outside.
    val keepScroll = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource) = available
            override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity) = available
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheet, containerColor = cs.surface,
        dragHandle = null,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).padding(horizontal = 16.dp).padding(top = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (focusName != null) "Add to $focusName" else "Organise",
                    style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                androidx.compose.material3.IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, contentDescription = "Close") }
            }
            Text(
                if (focusName != null) "Tick what belongs in it, then ✓. Loose ones on $surfaceName move in."
                else "Everything on $surfaceName and in its drawers. Pick things, then move them. Anything left on no tile is asked about first.",
                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
            )
            com.eumeter.look.EuOutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                placeholder = { Text("Search") },
                modifier = Modifier.fillMaxWidth(),
            )
            // WHERE: the slices of the layer, each with its count.
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp),
            ) {
                @Composable fun chip(f: OrgFilter, label: String) {
                    val n = forPlaces.count { matches(it, f) }
                    if (n == 0 && filter != f && f != OrgFilter.All) return
                    FilterChip(
                        selected = filter == f, onClick = { filter = if (filter == f) OrgFilter.All else f },
                        label = { Text("$label  $n", maxLines = 1) },
                    )
                }
                chip(OrgFilter.All, "All")
                chip(OrgFilter.Loose, surfaceName)
                drawers.forEach { d -> chip(OrgFilter.In(d.id), d.name) }
                chip(OrgFilter.Twice, "Twice or more")
                chip(OrgFilter.Elsewhere, "Elsewhere")
                chip(OrgFilter.Nowhere, "Nowhere")
            }
            // WHAT: kinds, any number at once.
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
            ) {
                listOf(OrgKind.APP to "Apps", OrgKind.NOTE to "Notes", OrgKind.METRIC to "Trackers",
                    OrgKind.WIDGET to "Widgets", OrgKind.DRAWER to "Drawers",
                    OrgKind.CABINET_DOOR to "Cabinet doors", OrgKind.ROOM_DOOR to "Room doors")
                    .filter { (k, _) -> k in kinds || forKinds.any { it.kind == k } }
                    .forEach { (k, label) ->
                        FilterChip(
                            selected = k in kinds, onClick = { kinds = if (k in kinds) kinds - k else kinds + k },
                            label = { Text(label, maxLines = 1) },
                        )
                    }
            }
            HorizontalDivider()
            LazyColumn(Modifier.weight(1f).nestedScroll(keepScroll)) {
                items(shown, key = { it.key }) { item ->
                    val inFocus = focusDrawerId != null && item.places.any { it.holderId == focusDrawerId }
                    val wanted = pending[item.key] ?: inFocus
                    val isPicked = item.key in picked
                    val ownDrawer = focusDrawerId != null && item.panelId == focusDrawerId
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isPicked || item.key in pending) cs.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable(enabled = !ownDrawer) {
                                if (focusDrawerId != null) {
                                    pending = if (!wanted == inFocus) pending - item.key else pending + (item.key to !wanted)
                                } else picked = if (isPicked) picked - item.key else picked + item.key
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        OrgIcon(item, appIcon)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val here = item.places.joinToString(" · ") { placeName(it) }
                            val away = item.elsewhere.joinToString(" · ")
                            val where = when {
                                here.isNotEmpty() && away.isNotEmpty() -> "$here  ·  also $away"
                                here.isNotEmpty() -> here
                                away.isNotEmpty() -> away
                                item.kind == OrgKind.APP -> "Not on any tile"
                                else -> null
                            }
                            if (where != null) Text(
                                where, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (item.places.size > 1) Text(
                            "×${item.places.size}",
                            style = MaterialTheme.typography.labelMedium, color = cs.onTertiaryContainer,
                            modifier = Modifier.padding(start = 6.dp).clip(CircleShape).background(cs.tertiaryContainer)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                        if (focusDrawerId != null && !ownDrawer) Checkbox(
                            checked = wanted,
                            onCheckedChange = null,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
            }
            // THE PICKING BAR: what the picked things can do.
            if (focusDrawerId == null && picked.isNotEmpty()) {
                val pickedItems = items.filter { it.key in picked }
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${picked.size} picked", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        androidx.compose.material3.IconButton(onClick = { picked = shown.map { it.key }.toSet() }) {
                            Icon(Icons.Outlined.SelectAll, contentDescription = "Pick all shown")
                        }
                        androidx.compose.material3.IconButton(onClick = { picked = emptySet() }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Clear")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        TargetButton("Move to…", primary = true, drawers, surfaceName, Modifier.weight(1f),
                            onTarget = { t -> onPut(pickedItems, t, true); picked = emptySet() },
                            onNewDrawer = { naming = true })
                        TargetButton("Add to…", primary = false, drawers, surfaceName, Modifier.weight(1f),
                            onTarget = { t -> onPut(pickedItems, t, false); picked = emptySet() },
                            onNewDrawer = { naming = false })
                        val removable = pickedItems.filter { it.panelId == null && it.places.isNotEmpty() }
                        androidx.compose.material3.IconButton(
                            enabled = removable.isNotEmpty(),
                            onClick = { onRemove(removable); picked = emptySet() },
                        ) { Icon(Icons.Outlined.RemoveCircleOutline, contentDescription = "Take off this layer", tint = if (removable.isNotEmpty()) cs.error else cs.onSurfaceVariant) }
                    }
                }
            } else if (focusDrawerId != null && pending.isNotEmpty()) {
                // CONFIRM: nothing moved until ✓.
                val ins = pending.count { it.value }; val outs = pending.size - ins
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 8.dp),
                ) {
                    Text(
                        listOfNotNull(ins.takeIf { it > 0 }?.let { "$it in" }, outs.takeIf { it > 0 }?.let { "$it out" }).joinToString(" · "),
                        style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.weight(1f),
                    )
                    androidx.compose.material3.IconButton(onClick = { pending = emptyMap() }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Cancel")
                    }
                    FilledTonalButton(onClick = {
                        val byKey = items.associateBy { it.key }
                        onApply(
                            focusDrawerId,
                            pending.filterValues { it }.keys.mapNotNull { byKey[it] },
                            pending.filterValues { !it }.keys.mapNotNull { byKey[it] },
                        )
                        pending = emptyMap()
                    }) { Icon(Icons.Outlined.Check, contentDescription = "Apply") }
                }
            } else Spacer(Modifier.navigationBarsPadding().height(8.dp))
        }
    }

    naming?.let { move ->
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = null },
            title = { Text("New drawer") },
            text = {
                com.eumeter.look.EuOutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, placeholder = { Text("Name") })
            },
            confirmButton = {
                TextButton(onClick = {
                    onPut(items.filter { it.key in picked }, OrgTarget.NewDrawer(name.trim()), move)
                    naming = null; picked = emptySet()
                }) { EuLabel(if (move) "Move in" else "Add in") }
            },
            dismissButton = { TextButton(onClick = { naming = null }) { EuLabel("Cancel") } },
        )
    }
}

/** A button that asks where: the surface, any drawer on it, or a new drawer. */
@Composable
private fun TargetButton(
    label: String, primary: Boolean, drawers: List<OrgDrawer>, surfaceName: String, modifier: Modifier,
    onTarget: (OrgTarget) -> Unit, onNewDrawer: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    // A few drawers: one menu. A big layer: a chooser folded by page (reading
    // order within, nested ones indented), with a search — never one endless
    // run (Jim, 2026-11-07). Loose and New drawer stay at either end.
    val folded = drawers.size > MENU_UP_TO
    Box(modifier) {
        if (primary) FilledTonalButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text(label, maxLines = 1) }
        else TextButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text(label, maxLines = 1) }
        if (!folded) DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            com.eumeter.look.EuMenuItem(text = { EuLabel("Loose on $surfaceName") }, onClick = { open = false; onTarget(OrgTarget.Loose) })
            drawers.forEach { d ->
                com.eumeter.look.EuMenuItem(
                    text = { Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = (d.depth * 14).dp)) },
                    onClick = { open = false; onTarget(OrgTarget.Drawer(d.id)) },
                )
            }
            com.eumeter.look.EuMenuItem(text = { EuLabel("New drawer…") }, onClick = { open = false; onNewDrawer() })
        }
    }
    if (folded && open) {
        var query by remember { mutableStateOf("") }
        val q = query.trim()
        // "Work › Invoices": the chain above each drawer, from the depth walk.
        val paths = remember(drawers) {
            val stack = ArrayList<String>()
            drawers.map { d ->
                while (stack.size > d.depth) stack.removeAt(stack.size - 1)
                val path = stack.joinToString(" › ")
                stack += d.name
                path
            }
        }
        val groups = remember(drawers, q) {
            drawers.withIndex()
                .filter { (i, d) -> foldMatches(q, d.name, paths[i]) }
                .groupBy { (_, d) -> d.page }
                .toSortedMap()
                .map { (page, rows) -> FoldGroup("p:$page", "Page ${page + 1}", rows) }
        }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    FoldSearchField(query, { query = it }, placeholder = "Find a drawer")
                    FoldRow("Loose on $surfaceName", onClick = { open = false; onTarget(OrgTarget.Loose) })
                    FoldedGroups(groups, q, itemKey = { (_, d) -> d.id.toString() }, maxHeight = 300.dp) { (i, d) ->
                        Box(Modifier.padding(start = (d.depth * 14).dp)) {
                            FoldRow(d.name, detail = if (q.isNotBlank()) paths[i] else "", onClick = { open = false; onTarget(OrgTarget.Drawer(d.id)) })
                        }
                    }
                    FoldRow("New drawer…", onClick = { open = false; onNewDrawer() })
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { open = false }) { EuLabel("Cancel") } },
        )
    }
}

/** Up to this many drawers the target chooser is a plain menu. */
private const val MENU_UP_TO = 8

@Composable
private fun OrgIcon(item: OrgItem, appIcon: (@Composable (String) -> ImageBitmap?)?) {
    val cs = MaterialTheme.colorScheme
    if (item.pkg != null && appIcon != null) {
        val icon = appIcon(item.pkg)
        if (icon != null) { Image(icon, contentDescription = null, modifier = Modifier.size(36.dp)); return }
    }
    Box(Modifier.size(36.dp).clip(CircleShape).background(cs.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(
            when (item.kind) {
                OrgKind.APP -> Icons.Outlined.Apps
                OrgKind.NOTE -> Icons.Outlined.Description
                OrgKind.METRIC -> Icons.Outlined.ShowChart
                OrgKind.WIDGET -> Icons.Outlined.Widgets
                OrgKind.DRAWER -> Icons.Outlined.Inventory2
                OrgKind.CABINET_DOOR -> Icons.Outlined.DoorFront
                OrgKind.ROOM_DOOR -> Icons.Outlined.MeetingRoom
            },
            contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp),
        )
    }
}
