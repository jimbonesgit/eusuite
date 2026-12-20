package com.eumeter.eumessages

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * EVERYTHING OF ONE KIND, across every conversation (or one app's, [pkg]), newest first: the
 * pictures as a wall of pictures, the rest as the messages they came in; what the person sent and
 * every reaction in lists of their own (shared/HomeParts.kt). A tap goes to the conversation, at that message.
 */
@Composable
fun FoundList(store: Store, kind: String, pkg: String? = null, link: (String) -> Unit = {}, open: (conv: Long, msg: Long) -> Unit) {
    val context = LocalContext.current
    if (Kinds.always(kind)) {
        var max by rememberSaveable(kind, pkg) { mutableStateOf(Kinds.PAGE) }
        val look = homeLook()
        val name = { p: String -> appLabel(context, p) }
        // which app could bring more, if any: the one lately heard from first; put away, it is not offered again
        val offer = loaded(store, kind, pkg, initial = null as String?) { if (kind in store.noLink) null else Frame.linkable(context, pkg?.let { listOf(it) } ?: store.lastByApp(Rules.MESSAGES).map { it.pkg }).firstOrNull() }
        fun why(empty: Boolean) = Kinds.why(kind, empty, offer?.let(name))
        val putAway = { store.noLink = store.noLink + kind }
        if (kind == Kinds.SENT) {
            val rows = loaded(store, kind, pkg, max, initial = null as List<Kinds.Sent>?, keep = "sent$pkg") { store.sent(max, pkg) } ?: return
            SentList(rows, name, look, why(rows.isEmpty()), offer?.let(name), { offer?.let(link) }, putAway, { if (rows.size >= max) max += Kinds.PAGE }, open = open)
        } else {
            val rows = loaded(store, kind, pkg, max, initial = null as List<Kinds.Reaction>?, keep = "reactions$pkg") { store.reactions(max, pkg) } ?: return
            ReactionList(rows, name, look, why(rows.isEmpty()), offer?.let(name), { offer?.let(link) }, putAway, { if (rows.size >= max) max += Kinds.PAGE }, open = open)
        }
        return
    }
    val found = loaded(store, kind, pkg, initial = emptyList()) { store.found(kind, pkg = pkg) }
    var shown by remember { mutableStateOf<File?>(null) }
    if (kind == "pictures") LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(6.dp)) {
        items(found, key = { it.msg.id }) { f ->
            val file = f.msg.media?.let { File(store.mediaDir, it) }
            val bmp by produceState<ImageBitmap?>(null, file) { value = file?.let { withContext(Dispatchers.IO) { decode(it, 360) } } }
            bmp?.let {
                Image(it, f.title, Modifier.padding(3.dp).aspectRatio(1f).clip(RoundedCornerShape(10.dp)).clickable { shown = file }, contentScale = ContentScale.Crop)
            }
        }
    } else LazyColumn(Modifier.fillMaxSize()) {
        items(found, key = { it.msg.id }) { f ->
            Row(Modifier.fillMaxWidth().clickable { open(f.conv, f.msg.id) }.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(f.pkg, 30); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row {
                        Text(f.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(shortWhen(context, f.msg.time), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        (if (f.msg.out) "You: " else "") + f.msg.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    shown?.let { PictureView(it) { shown = null } }
}

/** This phone's dress for the shared home pieces. */
@Composable
internal fun homeLook(): HomeLook {
    val context = LocalContext.current
    return HomeLook({ p, size -> AppIcon(p, size.value.toInt()) }, { shortWhen(context, it) }, accentBrush(), onAccent())
}
