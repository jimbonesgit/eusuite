package com.eumeter.eubooks

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.eubooks.core.Annotation
import com.eumeter.look.EuChip
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One thing just done, in words, and the way to take it back. [ms]: for how long that is offered. */
class Undoable(val words: String, val ms: Long = 9_000, val back: () -> Unit)

/**
 * WHAT LIES OVER EVERY PAGE OF EUBOOKS, in one place ([BoardOver]): the way back from what was just done, which stays
 * when the book is left within its time; that eubooks cannot write just now, said once and on the page one is on; and
 * long work on many rows, which shows that it works.
 */
class Board {
    var undo by mutableStateOf<Undoable?>(null)
        private set
    fun offer(u: Undoable) { undo = u }
    fun done() { undo = null }
    /** Why nothing can be written just now (core Keeper), or null. */
    var trouble by mutableStateOf<String?>(null)
        internal set
    /** The person has put the word of it away; it is said again only when it comes again. */
    var troubleSeen by mutableStateOf(false)
        internal set
    /** It could be written again, and everything held is kept: said for a moment. */
    var mended by mutableStateOf(false)
        internal set
    /** A word on something done while the page that asked for it was gone; said for a while. */
    var word by mutableStateOf<String?>(null)
    /** What is being done to many at once ("Removing 5,000…"); null when nothing is. */
    var busy by mutableStateOf<String?>(null)
    /** How high over the window's foot the chip stands: over a reader's bar, never on its buttons. */
    var foot by mutableStateOf(14)
    /** The window was asked to close while something could not be written down yet. */
    var leaving by mutableStateOf<(() -> Unit)?>(null)
}

/** The chips of [Board], over whatever page is open. */
@Composable
internal fun BoxScope.BoardOver(store: Store) {
    val b = store.board; val host = LocalHost.current; val colors = MaterialTheme.colorScheme
    val u = b.undo
    LaunchedEffect(u) { if (u != null) { kotlinx.coroutines.delay(u.ms); if (b.undo === u) b.done() } }
    val foot = Modifier.align(Alignment.BottomCenter).padding(bottom = b.foot.dp)
    val busy = b.busy
    if (busy != null) Surface(foot, shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceVariant, tonalElevation = 4.dp) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(12.dp)); Text(busy, color = colors.onSurface)
        }
    } else if (u != null) EuChip(u.words, onDismiss = { b.done() }, action = "Undo", onAction = { b.done(); u.back() }, modifier = foot)
    else b.word?.let { w -> LaunchedEffect(w) { kotlinx.coroutines.delay(9_000); if (b.word == w) b.word = null }; EuChip(w, onDismiss = { b.word = null }, lines = 4, modifier = foot) }
    // while there is trouble it is tried again by the clock
    LaunchedEffect(b.trouble != null) { while (b.trouble != null) { kotlinx.coroutines.delay(3_000); withContext(Dispatchers.IO) { store.keeper.retry() } } }
    LaunchedEffect(b.mended) { if (b.mended) { kotlinx.coroutines.delay(6_000); b.mended = false } }
    val why = b.trouble
    if (why != null && !b.troubleSeen) Surface(Modifier.align(Alignment.TopCenter).padding(top = 60.dp, start = 12.dp, end = 12.dp).widthIn(max = 560.dp), shape = MaterialTheme.shapes.medium, color = colors.surfaceVariant, tonalElevation = 4.dp, shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(troubleWords(host.device, why), Modifier.weight(1f), color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
            EuIconAction(EuIcons.Close, "Close this", onClick = { b.troubleSeen = true })
        }
    } else if (why == null && b.mended) EuChip("Everything is kept again.", onDismiss = { b.mended = false }, modifier = Modifier.align(Alignment.TopCenter).padding(top = 60.dp))
    b.leaving?.let { leave ->
        EuConfirm(title = "Close without keeping?", confirm = "Close", destructive = true,
            text = "What you did last is not written on this ${host.device} yet: ${b.trouble ?: "it is being written"}. If eubooks closes now, that is lost.",
            onConfirm = { b.leaving = null; leave() }, onDismiss = { b.leaving = null })
    }
}

internal fun troubleWords(device: String, why: String) =
    "eubooks can't write on this $device: $why. Read on: your highlights, notes and place are held, and are kept as soon as it can be written. Leave eubooks open until then."

/**
 * A NOTE BEING TYPED (docs/EUBOOKS.md, "Half typed"), as it stands in its box: kept on the disk a moment after each
 * letter, so it is there again when the window was closed, the phone ended eubooks, or the power went.
 */
class Draft(val book: String, /** The highlight it is about, whole: one not made yet too. */ val row: Annotation, val text: String,
    /** The notes that stood when the box was opened (core Marks): what is typed takes the place of those, and of none that came since. */ val over: List<String>,
    /** The highlight is made when the note is kept. */ val fresh: Boolean, /** The highlights that then become one with it. */ val joins: List<String>)
