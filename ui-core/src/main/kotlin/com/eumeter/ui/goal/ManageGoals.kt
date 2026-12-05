package com.eumeter.ui.goal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuSort
import com.eumeter.look.EuSortButton
import com.eumeter.look.EuSortKey
import com.eumeter.look.EuViewOption
import com.eumeter.look.EuViewPick
import com.eumeter.look.rememberEuListView
import com.eumeter.look.rememberEuSort
import com.eumeter.ui.cabinet.FoldGroup
import com.eumeter.ui.cabinet.FoldSearchField
import com.eumeter.ui.cabinet.FoldedGroups
import com.eumeter.ui.cabinet.foldMatches
import com.eumeter.ui.note.LabelTooltip

/*
 * MANAGE GOALS (Jim, 2026-12-04: "in the gear settings like manage tags
 * manage surveys … need manage goals there"): every goal in the record in
 * one place: each metric's, simple or built, and each compound tile's.
 * A row is the name, the goal in one sentence, and whether it is met right
 * now. They stand where the things themselves live (the home page by page
 * and tile by tile, then the cabinets), folded by place, with a search and
 * a plain list that can be sorted.
 *
 * The hosts make the rows ([goalRows]) and act on a tap; this draws them.
 */

private val GoalSortKeys = listOf(
    EuSortKey("order", "In order", directed = false),
    EuSortKey("name", "Name"),
    EuSortKey("met", "Not met first", directed = false),
)

@Composable
fun ManageGoalsList(
    rows: List<GoalRow>,
    /** A row was tapped: a built goal opens in the builder, a simple one in its own settings. */
    onOpen: (GoalRow) -> Unit,
    /** "Build on this": the simple goal, as its equivalent tree, in the builder. */
    onBuildOn: (GoalRow) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    val listView = rememberEuListView("manage-goals", defaultList = false)
    val sort = rememberEuSort("manage-goals", GoalSortKeys, EuSort("order", true))
    fun matches(r: GoalRow) = foldMatches(query, r.name, r.words, r.place)
    val shown = rows.filter(::matches)

    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FoldSearchField(query, { query = it }, Modifier.weight(1f), placeholder = "Find a goal")
            Spacer(Modifier.width(8.dp))
            EuViewPick(
                listOf(EuViewOption(false, EuIcons.Browse, "By place"), EuViewOption(true, EuIcons.ListView, "As a list")),
                listView.value, { listView.set(it) },
                tooltip = { label, content -> LabelTooltip(label) { content() } },
            )
        }
        if (listView.value) Row(Modifier.fillMaxWidth()) { EuSortButton(sort.value, GoalSortKeys, { sort.set(it) }) }
        else Spacer(Modifier.height(4.dp))

        if (!listView.value) {
            // One group per place, in the order the places come: never A to Z.
            val places = shown.map { it.place }.distinct()
            val groups = places.mapIndexed { i, p -> FoldGroup("p:$p", p, shown.filter { it.place == p }, startsOpen = i == 0) }
            FoldedGroups(
                groups, query, { it.key }, Modifier.weight(1f), maxHeight = Dp.Infinity,
                emptyText = "No goals yet.", noMatchText = "No goal matches.",
            ) { GoalRowItem(it, showPlace = false, onOpen, onBuildOn) }
        } else {
            val sorted = when (sort.value.key) {
                "name" -> shown.sortedBy { it.name.lowercase() }.let { if (sort.value.ascending) it else it.reversed() }
                // What still needs doing first; within each, as they live.
                "met" -> shown.sortedWith(compareBy<GoalRow> { when (it.met) { false -> 0; true -> 1; null -> 2 } }.thenBy { it.order })
                else -> shown.sortedBy { it.order }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                if (sorted.isEmpty()) item("none") {
                    Text(if (query.isBlank()) "No goals yet." else "No goal matches.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                }
                items(sorted, key = { it.key }) { GoalRowItem(it, showPlace = true, onOpen, onBuildOn) }
            }
        }
    }
}

@Composable
private fun GoalRowItem(row: GoalRow, showPlace: Boolean, onOpen: (GoalRow) -> Unit, onBuildOn: (GoalRow) -> Unit) {
    val c = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).pointerHoverIcon(PointerIcon.Hand)
            .clickable { onOpen(row) }.padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
    ) {
        // Met: a full dot. Not yet: a ring. Not something the engine judges: nothing, rather than a guess.
        val dot = Modifier.size(10.dp)
        when (row.met) {
            true -> Box(dot.clip(CircleShape).background(c.primary).semantics { contentDescription = "Met" })
            false -> Box(dot.border(1.5.dp, c.outline, CircleShape).semantics { contentDescription = "Not met yet" })
            null -> Spacer(dot)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(row.name, style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(row.words, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (showPlace) Text(row.place, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val sat = row.saturation
        if (row.met != null && sat != null) {
            Spacer(Modifier.width(10.dp))
            GoalNowBar(row.met, sat, Modifier.width(44.dp), words = false)
        }
        if (row.canBuildOn) Box {
            LabelTooltip("More") {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) {
                    Icon(EuIcons.More, contentDescription = "More", tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                EuMenuItem(text = { EuLabel("Open its settings") }, onClick = { menu = false; onOpen(row) })
                EuMenuItem(text = { EuLabel("Build on this") }, onClick = { menu = false; onBuildOn(row) })
            }
        } else Spacer(Modifier.width(12.dp))
    }
}
