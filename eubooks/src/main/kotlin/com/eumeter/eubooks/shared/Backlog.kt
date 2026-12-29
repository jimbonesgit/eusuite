package com.eumeter.eubooks

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * THE BOOKS LAST OPENED, at the shelf's foot (Jim, 2026-12-27: "that type of quick access button should be on bottom,
 * maybe last book bigger on the left with history of backlog behind for last opened"; 2026-12-28: "its just history
 * of last opened"). Every book that was opened, newest first, the newest larger at the left; a press opens it where
 * it was left. It keeps no record of its own: when a book was last opened is the place this device keeps in it.
 */
internal object Backlog {
    const val LAST = "Last opened"

    fun of(books: List<Shelved>, places: Map<String, Place>): List<Pair<Shelved, Place>> =
        books.mapNotNull { b -> places[b.id]?.let { b to it } }.sortedByDescending { it.second.at }

    /** What a screen reader says of one after the first (the first says its own words). */
    fun behindWords(b: Shelved): String = b.title + ", opened before"
}

/** The row itself; it scrolls sideways. [low]: a phone on its side, where the shelf has little height: a step smaller. */
@Composable
internal fun BacklogRow(list: List<Pair<Shelved, Place>>, low: Boolean, onOpen: (Shelved) -> Unit, modifier: Modifier = Modifier) {
    if (list.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val big = if (low) 60.dp else 84.dp
    val small = if (low) 48.dp else 60.dp
    Surface(modifier.fillMaxWidth(), color = colors.surface, tonalElevation = 2.dp) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = if (low) 6.dp else 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            itemsIndexed(list, key = { _, it -> it.first.id }) { i, (b, place) ->
                if (i == 0) Row(Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Open") { onOpen(b) }.semantics(mergeDescendants = true) { }.widthIn(max = 260.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    BacklogCover(b, big)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(Backlog.LAST, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        Text(b.title, color = colors.onSurface, maxLines = if (low) 1 else 2, overflow = TextOverflow.Ellipsis)
                        if (place.percent > 0) Text("${place.percent}%", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    }
                }
                else Box(Modifier.clip(MaterialTheme.shapes.extraSmall).clickable(onClickLabel = "Open") { onOpen(b) }.semantics { contentDescription = Backlog.behindWords(b) }) { BacklogCover(b, small) }
            }
        }
    }
}

/** A cover [tall] high; a book with none wears its name, small. The picture is not named to a screen reader: the words with it are. */
@Composable
private fun BacklogCover(b: Shelved, tall: Dp) {
    val host = LocalHost.current
    val colors = MaterialTheme.colorScheme
    val cover by produceState<ImageBitmap?>(null, Covers.key(b), b.read) { value = coverOf(b, host) }
    Box(Modifier.size(tall * 2 / 3, tall).clip(MaterialTheme.shapes.extraSmall).background(colors.surfaceVariant), Alignment.Center) {
        val c = cover
        if (c != null) Image(c, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(b.title, Modifier.padding(3.dp).clearAndSetSemantics { }, color = colors.onSurface, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize * 0.8f, lineHeight = MaterialTheme.typography.labelSmall.lineHeight * 0.8f))
    }
}
