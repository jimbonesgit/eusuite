package com.eumeter.eumessages

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuDragColumn
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuViewOption

/*
 * THE HOME'S SHARED PIECES, one copy for the phone and the computer (as MailParts is): By app, Sent, Reactions and a
 * community's heading. What an app's icon is, how a time reads and the accent are handed in by each.
 */

/** List, Grid, By app: the family's view glyphs, and the apps' own. */
fun homeViews(): List<EuViewOption<Int>> = listOf(
    EuViewOption(HomeView.LIST, EuIcons.ListView, "List"),
    EuViewOption(HomeView.GRID, EuIcons.GridView, "Grid"),
    EuViewOption(HomeView.BY_APP, Icons.Outlined.Apps, "By app"),
)

/** What an app looks like where the home is drawn: its icon at a size, a time's words, and the accent for news. */
class HomeLook(val icon: @Composable (String, Dp) -> Unit, val stamp: (Long) -> String, val news: Brush, val onNews: Color)

/** What can be done from the By app view. [hand] = what is set by hand now. */
class ByAppActs(
    val open: (String) -> Unit, val openItself: (String) -> Unit, val link: (String) -> Unit, val noLink: (String) -> Unit,
    val hand: (ByApp.Hand) -> Unit, val arrange: (Boolean) -> Unit,
)

/**
 * BY APP: the apps messages come from, the ones really used first (ByApp.order), each with who wrote last and when, its
 * unread, and what can be done with it here. A tap opens that app's own conversations. Apps not used in thirty days fold
 * under "Others". While [arranging], each row has the family's grip, as every list arranged by hand.
 */
@Composable
fun ByAppView(
    rows: List<ByApp.Row>, order: ByApp.Order, hand: ByApp.Hand, arranging: Boolean, look: HomeLook, acts: ByAppActs, modifier: Modifier = Modifier,
    othersOpen: Boolean = false, setOthersOpen: (Boolean) -> Unit = {},
) {
    val by = remember(rows) { rows.associateBy { it.pkg } }
    val shown = order.shown.mapNotNull { by[it] }
    val others = order.others.mapNotNull { by[it] }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        if (shown.isEmpty() && others.isEmpty()) Text(
            "The apps your messages come from stand here once one has written.", Modifier.padding(24.dp),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (arranging) EuDragColumn(shown, { from, to -> acts.hand(ByApp.moved(shown.map { it.pkg }, hand, from, to)) }) { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Handle()
                AppRow(r, hand, look, acts, true, shown, Modifier.weight(1f))
            }
        } else for (r in shown) androidx.compose.runtime.key(r.pkg) { AppRow(r, hand, look, acts, false, shown) }
        if (others.isNotEmpty() && !arranging) {
            Fold("Others", others.size, "Nothing in ${ByApp.DAYS} days", othersOpen) { setOthersOpen(!othersOpen) }
            if (othersOpen) for (r in others) androidx.compose.runtime.key(r.pkg) { AppRow(r, hand, look, acts, false, shown) }
        }
    }
}

@Composable
private fun Fold(label: String, count: Int, about: String, open: Boolean, toggle: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = toggle).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$label $count", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = c.onSurfaceVariant)
        Text("  $about", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (open) "Fold $label" else "Show $label", tint = c.onSurfaceVariant)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppRow(r: ByApp.Row, hand: ByApp.Hand, look: HomeLook, acts: ByAppActs, arranging: Boolean, shown: List<ByApp.Row>, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val unread = r.unread > 0
    val pinned = r.pkg in hand.pinned
    var menu by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = { if (!arranging) acts.open(r.pkg) }, onLongClick = { if (!arranging) acts.arrange(true) })
                .padding(start = if (arranging) 4.dp else 16.dp, end = 4.dp, top = 10.dp, bottom = if (r.linkable && !arranging) 2.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            look.icon(r.pkg, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (pinned) { Spacer(Modifier.width(6.dp)); Icon(Icons.Outlined.PushPin, "Pinned", Modifier.size(14.dp), tint = c.onSurfaceVariant) }
                }
                if (r.who.isNotBlank()) Text(
                    r.who + if (r.line.isBlank()) "" else ": " + r.line.replace('\n', ' '), style = MaterialTheme.typography.bodyMedium,
                    color = if (unread) c.onSurface else c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                // what can be done with it here, in plain words (its longer line is in the row's menu)
                Text(r.reach.label, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 1)
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(look.stamp(r.time), style = MaterialTheme.typography.labelMedium, color = if (unread) c.primary else c.onSurfaceVariant)
                if (unread) Box(Modifier.padding(top = 4.dp).clip(CircleShape).background(look.news).padding(horizontal = 7.dp, vertical = 1.dp)) {
                    Text(r.unread.toString(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = look.onNews)
                }
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.padding(start = 2.dp).size(36.dp)) { Icon(Icons.Outlined.MoreVert, "More for ${r.name}", Modifier.size(20.dp), tint = c.onSurfaceVariant) }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    val now = shown.map { it.pkg }
                    Text(r.reach.about(r.name), Modifier.padding(horizontal = 12.dp, vertical = 6.dp).width(240.dp), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    EuMenuItem({ Text(if (pinned) "Unpin" else "Pin to top") }, { menu = false; acts.hand(ByApp.pinned(now, hand, r.pkg, !pinned)) })
                    if (!arranging) EuMenuItem({ Text("Arrange tiles") }, { menu = false; acts.arrange(true) })
                    if (hand.placed.isNotEmpty()) EuMenuItem({ Text("Order by use again") }, { menu = false; acts.hand(hand.copy(placed = emptyMap())) })
                    if (r.opens) EuMenuItem({ Text("Open ${r.name}") }, { menu = false; acts.openItself(r.pkg) })
                }
            }
        }
        if (r.linkable && !arranging) Row(Modifier.fillMaxWidth().padding(start = 60.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                TextButton(onClick = { acts.link(r.pkg) }, modifier = Modifier.heightIn(min = 36.dp), contentPadding = PaddingValues(horizontal = 12.dp)) { EuLabel(ByApp.LINK) }
            }
            IconButton(onClick = { acts.noLink(r.pkg) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Outlined.Close, "Don't offer this again", Modifier.size(18.dp), tint = c.onSurfaceVariant) }
        }
    }
}

/** The one button in the bar over an app's own conversations: "Open WhatsApp". */
@Composable
fun OpenItself(name: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalButton(onClick = onClick, modifier = modifier.heightIn(min = 36.dp), contentPadding = PaddingValues(horizontal = 14.dp)) {
        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); EuLabel("Open $name")
    }
}

// ── communities ─────────────────────────────────────────────────────────────

/** A community's heading over its groups: the word, its name, the app where there are several. */
@Composable
fun CommunityHead(name: String, app: String?, groups: Int) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Groups, null, Modifier.size(18.dp), tint = c.onSurfaceVariant); Spacer(Modifier.width(8.dp))
            SelectionContainer(Modifier.weight(1f)) {
                Text(Communities.head(name), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Text(listOfNotNull(app, if (groups == 1) "1 group" else "$groups groups").joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 1)
        }
        HorizontalDivider(Modifier.padding(top = 6.dp), color = c.outlineVariant.copy(alpha = 0.6f))
    }
}

/**
 * The list's rows with each community's groups under its heading ([Communities.arrange]); everything else as it stood.
 * [opened] = the communities shown in full ([Communities.SHOWN] groups at first), [all] = every one in full (a search's finds).
 */
fun <T> LazyListScope.withCommunities(
    blocks: List<Communities.Block<T>>, key: (T) -> Any, opened: Set<String>, toggle: (String) -> Unit, appName: (String) -> String?, all: Boolean = false, row: @Composable (T) -> Unit,
) {
    for (b in blocks) when (b) {
        is Communities.Block.One -> item(key(b.item)) { row(b.item) }
        is Communities.Block.Section -> {
            val id = b.app + "\n" + b.name
            val shown = if (all || id in opened) b.items else b.items.take(Communities.SHOWN)
            item("community $id") { CommunityHead(b.name, appName(b.app), b.items.size) }
            for (i in shown) item(key(i)) { row(i) }
            item("more $id") { CommunityMore(if (all) 0 else b.items.size - Communities.SHOWN, id in opened) { toggle(id) } }
        }
    }
}

/** Under a community's first groups: the rest, or back to the first; and the line that ends the section. */
@Composable
fun CommunityMore(hidden: Int, open: Boolean, toggle: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        if (hidden > 0) TextButton(onClick = toggle, modifier = Modifier.padding(start = 16.dp)) { EuLabel(if (open) "Show fewer" else if (hidden == 1) "1 more group" else "$hidden more groups") }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }
}

// ── sent, reactions ─────────────────────────────────────────────────────────

/** The line over Sent or Reactions: what is in it, and where an app could be linked the way to more. Put away, it is gone for good. */
@Composable
fun WhyLine(text: String, link: String?, onLink: () -> Unit, putAway: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f).padding(top = 6.dp)) {
            SelectionContainer { Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (link != null) TextButton(onClick = onLink, contentPadding = PaddingValues(0.dp)) { EuLabel("Link $link") }
        }
        if (link != null) IconButton(onClick = putAway, modifier = Modifier.size(36.dp)) { Icon(Icons.Outlined.Close, "Don't show this again", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** A long list read a page at a time: [more] is asked for as its end comes into view. */
@Composable
private fun <T> Paged(rows: List<T>, key: (T) -> Any, why: String?, link: String?, onLink: () -> Unit, putAway: () -> Unit, nothing: String, more: () -> Unit, modifier: Modifier, row: @Composable (T) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(state, rows.size) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { if (it >= rows.size - 10) more() }
    }
    LazyColumn(modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = 24.dp)) {
        if (why != null) item("why") { WhyLine(why, link, onLink, putAway) }
        if (rows.isEmpty()) item("nothing") { Text(nothing, Modifier.fillMaxWidth().padding(24.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(rows, key = key) { row(it) }
    }
}

/** SENT: everything of the person's own that is held, newest first, with whom and through which app. A tap opens the conversation at it. */
@Composable
fun SentList(rows: List<Kinds.Sent>, name: (String) -> String, look: HomeLook, why: String?, link: String?, onLink: () -> Unit, putAway: () -> Unit, more: () -> Unit, modifier: Modifier = Modifier, open: (conv: Long, msg: Long) -> Unit) {
    val c = MaterialTheme.colorScheme
    Paged(rows, { it.id }, why, link, onLink, putAway, Kinds.nothing(Kinds.SENT), more, modifier) { r ->
        Row(Modifier.fillMaxWidth().clickable { open(r.conv, r.id) }.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            look.icon(r.pkg, 30.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Head("To ${r.to}", name(r.pkg), look.stamp(r.time))
                if (r.note.isNotEmpty()) Text(r.note, style = MaterialTheme.typography.labelMedium, color = if (r.note == "Not sent") c.error else c.onSurfaceVariant)
                Text(r.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, color = c.onSurfaceVariant)
            }
        }
    }
}

/** REACTIONS: each with who gave it and the message it is about; where that message is not held, the line as it came. */
@Composable
fun ReactionList(rows: List<Kinds.Reaction>, name: (String) -> String, look: HomeLook, why: String?, link: String?, onLink: () -> Unit, putAway: () -> Unit, more: () -> Unit, modifier: Modifier = Modifier, open: (conv: Long, msg: Long) -> Unit) {
    val c = MaterialTheme.colorScheme
    // (one message may carry several of the page's reactions: the emoji is part of the key)
    Paged(rows, { "${it.id} ${it.emoji}" }, why, link, onLink, putAway, Kinds.nothing(Kinds.REACTIONS), more, modifier) { r ->
        Row(Modifier.fillMaxWidth().clickable { open(r.conv, r.at) }.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            look.icon(r.pkg, 30.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Head(r.title, name(r.pkg), look.stamp(r.time))
                Text(r.says, style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(r.of.replace('\n', ' '), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = c.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Head(title: String, app: String, stamp: String) {
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("  $app", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        Text(stamp, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
    }
}

/** An app's line of a reaction whose message isn't held, in the conversation it came in: the line as it came, quiet, between the messages; never a message's bubble. */
@Composable
fun ReactionLine(emoji: String, text: String, stamp: String, ring: Boolean) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(vertical = 5.dp), contentAlignment = Alignment.Center) {
        SelectionContainer(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(if (ring) c.primary.copy(alpha = 0.16f) else Color.Transparent).padding(horizontal = 10.dp, vertical = 4.dp)) {
            Text((if (emoji in text) "" else "$emoji ") + text + (if (stamp.isEmpty()) "" else " · $stamp"), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}
