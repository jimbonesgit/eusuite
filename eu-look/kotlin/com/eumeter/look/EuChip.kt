package com.eumeter.look

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * THE FAMILY'S CHIP: the bubble eumeter shows after a metric is recorded
 * ("Coffee  ✎ Edit | Undo"), for every app's word after an act (Jim,
 * 2026-11-21: eumessages' "marked all as read" toast "has no reason not to
 * be eumeter chip metric recorded style including undo button"). One
 * component: eumeter's entry chips and every other app's notes draw this.
 *
 * - [text] says what happened. With [onText] it is a segment of its own
 *   (eumeter: tap the name to edit the entry); with [edit] it carries the
 *   pencil and "Edit" and is drawn in the accent, as eumeter's is.
 * - [action] ("Undo") is the far-right segment after a hairline; the words
 *   never shrink, the text gives way with an ellipsis (docs/FAMILY_UI.md §3).
 * - Swiped sideways, it goes ([onDismiss]).
 * - [lines]: a word that is a sentence (a refusal, a reason) may wrap onto
 *   this many lines rather than be cut off; a label never does (1).
 * - With no [onText] the words can be selected and copied (everything shown
 *   is copyable); with one, a tap on them is the act.
 *
 * Every app's word after an act is this chip: docs/FAMILY_UI.md §14.
 */
@Composable
fun EuChip(
    text: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onText: (() -> Unit)? = null,
    edit: Boolean = false,
    action: String? = null,
    onAction: () -> Unit = {},
    lines: Int = 1,
    /** Put on the [action] before it is made pressable: a host hands the keyboard to it through this ([EuChipHost]). */
    actionModifier: Modifier = Modifier,
) {
    var swipeX by remember { mutableStateOf(0f) }
    val dismiss by rememberUpdatedState(onDismiss)
    val c = MaterialTheme.colorScheme
    Surface(
        shape          = MaterialTheme.shapes.extraLarge,
        color          = c.surfaceVariant,
        tonalElevation = 4.dp,
        modifier       = modifier
            .offset { IntOffset(swipeX.roundToInt(), 0) }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd    = { if (abs(swipeX) > 80.dp.toPx()) dismiss() else swipeX = 0f },
                    onDragCancel = { swipeX = 0f },
                ) { _, amount -> swipeX += amount }
            }
            .wrapContentWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .then(if (onText != null) Modifier.clickable(onClick = onText) else Modifier)
                    .padding(start = 16.dp, end = if (action != null) 12.dp else 16.dp, top = 8.dp, bottom = 8.dp),
            ) {
                val words = @Composable {
                    Text(
                        text     = text,
                        style    = MaterialTheme.typography.labelLarge,
                        color    = if (edit) c.primary else c.onSurfaceVariant,
                        maxLines = lines.coerceAtLeast(1), overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(Modifier.weight(1f, fill = false)) {
                    if (onText == null) SelectionContainer { words() } else words()
                }
                if (edit) {
                    Icon(
                        Icons.Outlined.Edit, contentDescription = null, tint = c.primary,
                        modifier = Modifier.padding(start = 10.dp, end = 4.dp).size(16.dp),
                    )
                    Text("Edit", style = MaterialTheme.typography.labelLarge, color = c.primary, maxLines = 1, softWrap = false)
                }
            }
            if (action != null) {
                Box(Modifier.width(1.dp).height(18.dp).background(c.outlineVariant))
                Text(
                    text     = action,
                    style    = MaterialTheme.typography.labelLarge,
                    color    = c.onSurfaceVariant,
                    maxLines = 1, softWrap = false,
                    modifier = actionModifier
                        .clickable(onClick = onAction)
                        .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                )
            }
        }
    }
}

/** One word on [EuChips]: what happened, and what taking it back does (null = nothing to take back). */
class EuChipNote(val id: Long, val text: String, val action: String?, val run: (() -> Unit)?)

/**
 * The words an app has on screen, newest last (several stack, as eumeter's
 * do). Plain state: an Activity, a store or a screen may hold it; [EuChipHost]
 * draws it and puts each note away after its time.
 */
@Stable
class EuChips {
    var notes by mutableStateOf<List<EuChipNote>>(emptyList())
        private set
    private var next = 1L

    /** A plain word: a tap or a swipe puts it away. */
    fun say(text: String) = add(EuChipNote(next++, text, null, null))

    /**
     * A word with a way back ("Undo"): pressing it runs [undo] once and the chip goes. [stacked]: it is also one of the
     * acts the keyboard's Undo walks back through ([takeBack]); a word that a way back itself brings up ("Taken back",
     * with "Bring it back") is not, or the keyboard's Undo would do again what it has just undone.
     */
    fun offer(text: String, action: String = "Undo", undo: () -> Unit) = offer(text, action, !taking, undo)
    fun offer(text: String, action: String = "Undo", stacked: Boolean, undo: () -> Unit) = EuChipNote(next++, text, action, undo).let { if (stacked) remember(it); add(it) }

    /** A way back with no chip of its own, for an act too small for a word on screen (one tag put on one work): the keyboard's Undo still takes it back, in its turn, and says [text]. */
    fun keep(text: String, undo: () -> Unit) { if (!taking) remember(EuChipNote(next++, text, "Undo", undo)) }

    // every way back that was not taken yet, the oldest first, whether its chip is still shown or has gone after its time
    private val backs = ArrayList<EuChipNote>()
    private fun remember(n: EuChipNote) { backs += n; if (backs.size > KEPT) backs.removeAt(0) }

    /** True while a way back is being run: what it offers in turn is not stacked. Read it where an offer is made later than the call that leads to it. */
    var taking = false
        private set
    private fun run(n: EuChipNote) { taking = true; try { n.run?.invoke() } finally { taking = false } }

    /**
     * The newest way back that was not taken yet: what the keyboard's Undo (Ctrl+Z on a computer) takes back next, so a
     * way back is never only six seconds long, and never only one deep.
     */
    val last: EuChipNote? get() = backs.lastOrNull()

    /** Takes the newest way back, once, and returns it (its [EuChipNote.text] says what was taken back); null when there is none. Again, it takes the one before. */
    fun takeBack(): EuChipNote? {
        val n = backs.removeLastOrNull() ?: return null
        dismiss(n.id); run(n)
        return n
    }

    /** Takes [last] back, once; false when there is nothing to take back. */
    fun takeLast(): Boolean = takeBack() != null

    fun take(id: Long) {
        val n = notes.firstOrNull { it.id == id } ?: return
        backs.removeAll { it.id == id }
        dismiss(id)
        run(n)
    }

    fun dismiss(id: Long) { notes = notes.filterNot { it.id == id } }

    private fun add(n: EuChipNote) { notes = (notes + n).takeLast(3) }

    private companion object { /** How many ways back are kept for the keyboard's Undo. */ const val KEPT = 100 }
}

/**
 * The chips of [chips], stacked where the caller places them (eumeter: bottom centre, above the bar); each goes after [lifeMs].
 * [toAction], asked for the keyboard (`requestFocus()`), puts it on the newest chip's way back ("Undo"), where Enter
 * presses it; a chip whose way back has the keyboard stays until the keyboard leaves it.
 */
@Composable
fun EuChipHost(chips: EuChips, modifier: Modifier = Modifier, lifeMs: Long = 6_000, toAction: FocusRequester? = null) {
    val newest = chips.notes.lastOrNull { it.run != null }?.id
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        for (n in chips.notes) key(n.id) {
            var held by remember { mutableStateOf(false) }
            LaunchedEffect(n.id, held) { if (!held) { delay(lifeMs); chips.dismiss(n.id) } }
            AnimatedVisibility(visible = true, enter = fadeIn(), exit = fadeOut()) {
                EuChip(
                    text = n.text, onDismiss = { chips.dismiss(n.id) },
                    onText = if (n.run == null) ({ chips.dismiss(n.id) }) else null,
                    action = n.action, onAction = { chips.take(n.id) },
                    actionModifier = if (toAction != null && n.id == newest) Modifier.focusRequester(toAction).onFocusChanged { held = it.hasFocus } else Modifier,
                    // a plain word may be a sentence (a reason something failed): it wraps, never cut off
                    lines = if (n.run == null) 3 else 1,
                )
            }
        }
    }
}
