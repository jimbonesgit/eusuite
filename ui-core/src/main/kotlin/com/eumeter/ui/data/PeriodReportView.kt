package com.eumeter.ui.data

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.OnDismissRequest

/**
 * A period report's text, as it always was (the written text, monospace,
 * selectable), with each metric's bold figure a door to the entries behind
 * it: [onFigure] is handed the section's place in [report] (see
 * ReportBehind.kt). [canOpen] says which figures have entries to show (a
 * report from before anchors were kept has no known period; a metric that
 * no longer exists has no entries): the others stay plain text.
 */
@Composable
fun PeriodReportBody(
    report: ParsedReport,
    modifier: Modifier = Modifier,
    canOpen: (Int) -> Boolean = { true },
    onFigure: ((Int) -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    // Runs of plain lines are one Text each, so a long report is a handful of nodes, not one for every line.
    val parts = remember(report) {
        val out = mutableListOf<Pair<String, Int?>>()
        var run: MutableList<String>? = null     // a list, so a blank line that opens a run is kept
        report.lines.forEachIndexed { i, line ->
            val section = report.sectionAt(i)
            if (section == null) (run ?: mutableListOf<String>().also { run = it }).add(line)
            else {
                run?.let { out += it.joinToString("\n") to null }
                run = null
                out += line to section
            }
        }
        run?.let { out += it.joinToString("\n") to null }
        out.toList()
    }
    SelectionContainer(modifier) {
        Column {
            parts.forEach { (text, section) ->
                val open = onFigure?.takeIf { section != null && canOpen(section) }
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = if (open != null) c.primary else c.onSurface,
                    modifier = if (open != null) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { open(section!!) } else Modifier,
                )
            }
        }
    }
}

/**
 * A period report as a page of its own (the desktop's, where the log row
 * shows only the report's first lines): the title, Copy, then the whole
 * text with its figures as doors. Escape or Back closes it through the
 * shared [OnDismissRequest].
 */
@Composable
fun PeriodReportPage(
    title: String,
    text: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    canOpen: (Int) -> Boolean = { true },
    onFigure: ((Int) -> Unit)? = null,
) {
    OnDismissRequest(true, onBack)
    val clipboard = LocalClipboardManager.current
    val report = remember(text) { parsePeriodReport(text) }
    Column(modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { clipboard.setText(AnnotatedString(text)) }, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy report", modifier = Modifier.size(20.dp))
            }
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
            PeriodReportBody(report, canOpen = canOpen, onFigure = onFigure)
            Spacer(Modifier.height(48.dp))
        }
    }
}
