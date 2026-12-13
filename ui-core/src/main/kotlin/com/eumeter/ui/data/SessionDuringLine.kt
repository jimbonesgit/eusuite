package com.eumeter.ui.data

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp

/** The line's figures in its own words, each with what a tap on it asks for. Plain, so the test reads what the line says. */
fun sessionDuringFigures(d: SessionUse.Summary): List<Pair<String, SessionUse.Figure>> {
    fun dur(ms: Long): String = sessionDuringDur(ms)
    return listOfNotNull(
        d.screenMs.takeIf { it > 0 }?.let { "screen on ${dur(it)}" to SessionUse.Figure(SessionUse.FigureKind.SCREEN) },
        d.unlocks.takeIf { it > 0 }?.let { "$it unlock${if (it == 1) "" else "s"}" to SessionUse.Figure(SessionUse.FigureKind.UNLOCKS) },
        d.messages?.let { "${d.messageCount} message${if (d.messageCount == 1) "" else "s"} arrived" to SessionUse.Figure(SessionUse.FigureKind.MESSAGES) },
    )
}

/**
 * How the line begins. Where the session was paused and the record does not
 * say when, the figures cover that time too, and the line says so: a length
 * of "30m" beside "screen on 55m" otherwise reads as a contradiction (2026-12-08).
 */
fun sessionDuringLead(d: SessionUse.Summary): String =
    if (d.pausedInside >= 60_000L) "During it and its ${sessionDuringDur(d.pausedInside)} of pauses:" else "During it:"

// Under a minute is said in seconds: 40 seconds of screen read "screen on 0m", a nought for what was not nought (2026-12-08, second pass).
internal fun sessionDuringDur(ms: Long): String {
    val m = ms / 60_000
    return when {
        m >= 60 -> "%dh %02dm".format(m / 60, m % 60)
        m >= 1 || ms <= 0L -> "${m}m"
        else -> "${(ms / 1000).coerceAtLeast(1L)}s"
    }
}

/**
 * One quiet line of what the phone did during the session, and the apps
 * behind "More" (sleek until asked). Read when shown; nothing of it is kept
 * in the room. One line for the phone's session page and the desktop's
 * visit, so both say it the same way.
 *
 * With [onFigure] (and the summary's window kept), every figure of the line
 * and of the list under More is a door to the rows behind it
 * ([SessionUse.behind], shown by the host in DataBehindPage): the figures
 * take the accent, as the data page's tappable figures do.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SessionDuringLine(
    d: SessionUse.Summary,
    label: (String) -> String,
    /** Whether More is open. A host that shows the rows in this line's place keeps it, so Back lands with More as it was left. */
    more: androidx.compose.runtime.MutableState<Boolean> = remember { mutableStateOf(false) },
    onFigure: ((SessionUse.Figure) -> Unit)? = null,
) {
    var open by more
    val tap = onFigure?.takeIf { d.window != null }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val door = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
    fun Modifier.door(f: SessionUse.Figure): Modifier =
        if (tap != null) pointerHoverIcon(PointerIcon.Hand).clickable { tap(f) } else this
    Column(Modifier.padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // the gaps are the arrangement's: a Text's own trailing space is not measured alike everywhere
            FlowRow(Modifier.weight(1f), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)) {
                Text(sessionDuringLead(d), style = MaterialTheme.typography.labelMedium, color = quiet)
                val figures = sessionDuringFigures(d)
                figures.forEachIndexed { i, (words, f) ->
                    Text(words, style = MaterialTheme.typography.labelMedium, color = if (tap != null) door else quiet, modifier = Modifier.door(f))
                    if (i < figures.lastIndex) Text("·", style = MaterialTheme.typography.labelMedium, color = quiet)
                }
            }
            if (d.apps.isNotEmpty() || (d.messages?.size ?: 0) > 1)
                androidx.compose.material3.TextButton(onClick = { open = !open }) { com.eumeter.look.EuLabel(if (open) "Less" else "More") }
        }
        if (open) {
            d.apps.take(8).forEach { (pkg, ms) ->
                Text("${label(pkg)} — ${sessionDuringDur(ms)}", style = MaterialTheme.typography.bodySmall, color = if (tap != null) door else quiet,
                    modifier = Modifier.door(SessionUse.Figure(SessionUse.FigureKind.APP, pkg)))
            }
            d.messages?.entries?.sortedByDescending { it.value }?.forEach { (pkg, n) ->
                Text("${label(pkg)} — $n message${if (n == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = if (tap != null) door else quiet,
                    modifier = Modifier.door(SessionUse.Figure(SessionUse.FigureKind.MESSAGES_FROM, pkg)))
            }
        }
    }
}
