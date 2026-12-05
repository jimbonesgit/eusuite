package com.eumeter.ui.goal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuIcons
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
import com.eumeter.ui.gesture.LocalPointerDialect
import com.eumeter.ui.gesture.PointerDialect
import com.eumeter.ui.note.LabelTooltip

/*
 * THE SHELF OF CONDITIONS: everything a goal can be built from, kept the
 * way the family keeps everything else there is a lot of: in named groups
 * that stay closed until opened (the metric's own kind first, and open),
 * with a search, and a plain list for whoever wants one, in the shelf's
 * order or by name. A row is tapped to add it, or carried into the tree by
 * its grip.
 */

/** One thing on the shelf: a kind of condition, and for a tile's leaves the metric it is about. */
data class GoalShelfItem(
    val kind: GoalAtomKind,
    val about: GoalMetricInfo?,
    val label: String,
    val detail: String,
    val group: GoalShelfGroup,
    /** Its place in the shelf's own order. */
    val order: Int,
) {
    val key: String get() = kind.name + ":" + (about?.id ?: "")
}

/**
 * The shelf for [owner], group by group. A tile's own group lists its
 * metrics one by one, in the tile's order: each one's goal, and a check on
 * each.
 */
fun goalShelfItems(owner: GoalOwner): List<Pair<GoalShelfGroup, List<GoalShelfItem>>> {
    var n = 0
    return GoalAtoms.shelf(owner).map { (group, kinds) ->
        group to if (group == GoalShelfGroup.MEMBERS) {
            owner.members.flatMap { m ->
                listOf(
                    GoalShelfItem(GoalAtomKind.MEMBER_GOAL, m, "${m.name}: its own goal", "Met when ${m.name}'s goal is met", group, n++),
                    GoalShelfItem(GoalAtomKind.MEMBER_CHECK, m, "${m.name}: a check", "Any condition, looked for in ${m.name}'s entries", group, n++),
                )
            }
        } else kinds.map { k -> GoalShelfItem(k, null, k.label, k.about, group, n++) }
    }
}

private val ShelfSortKeys = listOf(EuSortKey("order", "In order", directed = false), EuSortKey("name", "Name"))

@Composable
internal fun GoalShelf(
    owner: GoalOwner,
    onAdd: (GoalAtomKind, GoalMetricInfo?) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Conditions",
    /** With these the rows can be carried into the tree. */
    drag: GoalDragState? = null,
    env: GoalEnv? = null,
    /** Takes the height it is given (a side column) rather than only what it needs. */
    fill: Boolean = false,
    maxHeight: Dp = 420.dp,
) {
    val c = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    val listView = rememberEuListView("goal-shelf", defaultList = false)
    val sort = rememberEuSort("goal-shelf", ShelfSortKeys, EuSort("order", true))
    val shelf = remember(owner) { goalShelfItems(owner) }
    fun matches(i: GoalShelfItem) = foldMatches(query, i.label, i.detail, i.group.title)
    val mouse = LocalPointerDialect.current == PointerDialect.Mouse

    val row: @Composable (GoalShelfItem) -> Unit = { item ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).pointerHoverIcon(PointerIcon.Hand)
                .clickable(onClickLabel = "Add") { onAdd(item.kind, item.about) },
        ) {
            if (drag != null && env != null) {
                val grip: @Composable () -> Unit = {
                    Box(
                        Modifier.size(32.dp).goalGrip(drag, env, item.key) { GoalCarried.New(item.kind, item.about, item.label) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(EuIcons.Drag, contentDescription = "Drag into the goal", tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
                }
                if (mouse) LabelTooltip("Drag into the goal") { grip() } else grip()
            } else Spacer(Modifier.size(width = 8.dp, height = 32.dp))
            Column(Modifier.weight(1f).padding(top = 6.dp, bottom = 6.dp, end = 8.dp)) {
                Text(item.label, style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.detail, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.onSurface, modifier = Modifier.weight(1f))
            if (listView.value) EuSortButton(sort.value, ShelfSortKeys, { sort.set(it) })
            EuViewPick(
                listOf(EuViewOption(false, EuIcons.Browse, "In groups"), EuViewOption(true, EuIcons.ListView, "As a list")),
                listView.value, { listView.set(it) },
                tooltip = { label, content -> LabelTooltip(label) { content() } },
            )
        }
        Spacer(Modifier.height(8.dp))
        FoldSearchField(query, { query = it }, placeholder = "Find a condition")
        Spacer(Modifier.height(4.dp))
        val body = if (fill) Modifier.weight(1f) else Modifier
        if (!listView.value) {
            val groups = shelf.mapIndexed { i, (g, items) ->
                FoldGroup(g.name, g.title, items.filter(::matches), startsOpen = i == 0)
            }
            FoldedGroups(groups, query, { it.key }, body, maxHeight = if (fill) Dp.Infinity else maxHeight, noMatchText = "No condition matches.", row = row)
        } else {
            val all = shelf.flatMap { it.second }.filter(::matches)
            val sorted = when (sort.value.key) {
                "name" -> all.sortedBy { it.label.lowercase() }.let { if (sort.value.ascending) it else it.reversed() }
                else -> all.sortedBy { it.order }
            }
            LazyColumn(body.fillMaxWidth().heightIn(max = if (fill) Dp.Infinity else maxHeight)) {
                if (sorted.isEmpty()) item("none") {
                    Text("No condition matches.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                }
                items(sorted, key = { it.key }) { row(it) }
            }
        }
    }
}
