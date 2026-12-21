package com.eumeter.eumessages

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel

/*
 * THE STRIP AND AN APP'S OWN PLACE (shared/Places.kt), one copy for the phone and the computer.
 */

/** One entry of the strip: a place, its name, and how many unread conversations it has. [quiet] = a count the person could work out (the inbox's sum): plain, never the accent. */
data class StripEntry(val place: String, val name: String, val unread: Int = 0, val quiet: Boolean = false)

/** The strip's entries, in order: the shared inbox where it is on, the apps used, All apps. */
fun stripEntries(order: ByApp.Order, rows: List<ByApp.Row>, at: String, inbox: Boolean, inboxUnread: Int): List<StripEntry> {
    val by = rows.associateBy { it.pkg }
    val apps = Places.strip(order, at).mapNotNull { by[it] }
    return buildList {
        if (inbox) add(StripEntry(Places.INBOX, Places.INBOX_NAME, inboxUnread, quiet = true))
        for (r in apps) add(StripEntry(r.pkg, r.name, r.unread))
        add(StripEntry(Places.APPS, Places.APPS_NAME, Places.unseenElsewhere(rows.associate { it.pkg to it.unread }, apps.map { it.pkg })))
    }
}

/**
 * THE STRIP: the home's one navigator (Jim, 2026-12-18: "at the top is like just filter for app with notif orbs if
 * any, and tapping goes and you just see that app"). An orb only where something is unseen. A press held on an app
 * goes to arranging them.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppStrip(entries: List<StripEntry>, at: String, look: HomeLook, go: (String) -> Unit, modifier: Modifier = Modifier, hold: (String) -> Unit = {}) {
    val c = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            for (e in entries) androidx.compose.runtime.key(e.place) {
                val on = e.place == at
                Column(
                    Modifier.clip(RoundedCornerShape(14.dp)).background(if (on) c.secondaryContainer else Color.Transparent)
                        .combinedClickable(onClick = { go(e.place) }, onLongClick = { if (Places.isApp(e.place)) hold(e.place) })
                        .semantics { role = Role.Tab; selected = on }
                        .defaultMinSize(minWidth = 64.dp).widthIn(max = 92.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        when (e.place) {
                            Places.INBOX -> Icon(Icons.Outlined.Inbox, null, Modifier.size(30.dp), tint = if (on) c.onSecondaryContainer else c.onSurfaceVariant)
                            Places.APPS -> Icon(Icons.Outlined.Apps, null, Modifier.size(30.dp), tint = if (on) c.onSecondaryContainer else c.onSurfaceVariant)
                            else -> look.icon(e.place, 30.dp)
                        }
                        if (e.unread > 0) Box(
                            Modifier.align(Alignment.TopEnd).offset(x = 9.dp, y = (-4).dp).clip(CircleShape)
                                .then(if (e.quiet) Modifier.background(c.surfaceVariant) else Modifier.background(look.news))
                                .defaultMinSize(minWidth = 16.dp).padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(if (e.unread > 99) "99+" else e.unread.toString(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = if (e.quiet) c.onSurfaceVariant else look.onNews, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.heightIn(min = 3.dp))
                    Text(
                        e.name, style = MaterialTheme.typography.labelSmall, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (on) c.onSecondaryContainer else c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.6f))
    }
}

/**
 * AN APP'S OWN PLACE, its head under the strip: what can be done with it here in plain words, what is not here
 * ([lacks]), the one button into the app itself, and the offer to link it where that would bring more.
 */
@Composable
fun AppHead(r: ByApp.Row, lacks: String?, openItself: () -> Unit, link: () -> Unit, noLink: () -> Unit, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    val c = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${r.name} · ${r.reach.label}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(8.dp))
            if (r.opens) OpenItself(r.name, openItself)
            trailing()
        }
        SelectionContainer { Text(r.reach.about(r.name), Modifier.padding(end = 10.dp), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant) }
        if (lacks != null) SelectionContainer { Text(lacks, Modifier.padding(top = 2.dp, end = 10.dp), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant) }
        if (r.linkable) LinkOffer(link, noLink)
    }
}

/** "Link it to see everything here", and the cross that puts the offer away for good. */
@Composable
fun LinkOffer(link: () -> Unit, noLink: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            TextButton(onClick = link, modifier = Modifier.heightIn(min = 36.dp), contentPadding = PaddingValues(horizontal = 0.dp)) { EuLabel(ByApp.LINK) }
        }
        IconButton(onClick = noLink, modifier = Modifier.size(36.dp)) { Icon(Icons.Outlined.Close, "Don't offer this again", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
