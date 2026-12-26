package com.eumeter.eufiles.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desk.DesktopApps
import com.eumeter.look.EuLabel
import com.eumeter.ui.cabinet.FoldGroup
import com.eumeter.ui.cabinet.FoldRow
import com.eumeter.ui.cabinet.FoldSearchField
import com.eumeter.ui.cabinet.FoldedGroups
import com.eumeter.ui.cabinet.foldMatches

/**
 * "OPEN WITH…" ON THE DESKTOP: the apps this computer has for the file's
 * kind, the person's default first and marked, then every other app that
 * takes files behind one fold — the family's chooser shape (ui-core
 * FoldedGroups, its search and rows). A tap opens the file with that app;
 * nothing is remembered and the system's defaults are never changed.
 */
@Composable
fun OpenWithDialog(lib: DesktopLibrary) {
    val ask = lib.openWithAsk ?: return
    var q by remember(ask.file) { mutableStateOf("") }
    val close = { lib.openWithAsk = null }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Open “${ask.file.name}” with") },
        text = {
            val c = ask.choice
            Column(Modifier.widthIn(min = 360.dp)) {
                if (c == null) {
                    Text("Looking for the apps on this computer…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    return@Column
                }
                fun hit(a: DesktopApps.App) = foldMatches(q, a.name, a.comment.orEmpty(), a.id)
                val mine = c.forType.filter(::hit)
                val rest = c.others.filter(::hit)
                if (c.forType.size + c.others.size > 8) FoldSearchField(q, { q = it }, Modifier.padding(bottom = 6.dp), placeholder = "Find an app")
                Text(
                    "For this kind (${c.mime})",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                )
                if (mine.isEmpty()) Text(
                    if (q.isBlank()) "No app here says it opens this kind. Any app below may still manage it." else "Nothing matches.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp),
                )
                // (the list of apps can be long: the family's bar at its edge, eu-look EuScrollbar)
                val appsScroll = rememberScrollState()
                Box(Modifier.heightIn(max = 330.dp)) {
                Column(Modifier.verticalScroll(appsScroll)) {
                    mine.forEach { a ->
                        FoldRow(a.name, detail = if (a.id == c.default?.id) "Default" else a.comment.orEmpty(),
                            onClick = { lib.openWithApp(a) })
                        // the same app, its tab in this window (docs/SHARED_TABS.md)
                        if (a.id == "euview.desktop" && lib.openInTabHere != null) FoldRow("${a.name}, in a tab here", detail = "", onClick = { lib.openAskedInTabHere() })
                    }
                }
                com.eumeter.look.desk.EuScrollbar(androidx.compose.foundation.rememberScrollbarAdapter(appsScroll), Modifier.matchParentSize().wrapContentWidth(androidx.compose.ui.Alignment.End))
                }
                if (c.others.isNotEmpty()) FoldedGroups(
                    listOf(FoldGroup("others", "Other apps", rest)), q, itemKey = { it.id },
                    maxHeight = 240.dp, noMatchText = "",
                ) { a -> FoldRow(a.name, detail = a.comment.orEmpty(), onClick = { lib.openWithApp(a) }) }
            }
        },
        confirmButton = { TextButton(onClick = close) { EuLabel("Cancel") } },
    )
}
