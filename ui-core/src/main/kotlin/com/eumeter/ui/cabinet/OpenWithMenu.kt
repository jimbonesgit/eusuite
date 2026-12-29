package com.eumeter.ui.cabinet

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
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
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSelectable

/** One program in "Open with…": [id] is the host's own name for it (a desktop file's id). */
class OpenWithApp(val id: String, val name: String, val about: String = "")

/** What "Open with…" knows about a file's [kind]; [defaultId] opens it today. */
class OpenWithKind(val kind: String, val forKind: List<OpenWithApp>, val others: List<OpenWithApp>, val defaultId: String? = null)

/**
 * THE FAMILY'S "OPEN WITH…" (eufiles and euview on the computer draw this one): the programs for the file's kind,
 * the default marked, every other program behind one fold, and in the same place whether the choice is for now or
 * for good (Jim, 2026-12-27: "open with menu needs to have switch to make it the default or just once"): with
 * "Always" lit, the program pressed opens the file and becomes the kind's default.
 *
 * [extraRow] draws what a host adds under a program's row (eufiles: "euview, in a tab here").
 * [scrollbar] draws the host's own bar beside the list.
 */
@Composable
fun OpenWithMenu(
    fileName: String,
    kind: OpenWithKind?,
    onOpen: (app: OpenWithApp, always: Boolean) -> Unit,
    onClose: () -> Unit,
    extraRow: @Composable (OpenWithApp) -> Unit = {},
    scrollbar: @Composable BoxScope.(ScrollState) -> Unit = {},
) {
    var q by remember(fileName) { mutableStateOf("") }
    var always by remember(fileName) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Open “$fileName” with") },
        text = {
            val c = kind
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            Column(Modifier.widthIn(min = 360.dp)) {
                if (c == null) {
                    Text("Looking for the apps on this computer…", color = muted)
                    return@Column
                }
                fun hit(a: OpenWithApp) = foldMatches(q, a.name, a.about, a.id)
                val mine = c.forKind.filter(::hit)
                val rest = c.others.filter(::hit)
                if (c.forKind.size + c.others.size > 8) FoldSearchField(q, { q = it }, Modifier.padding(bottom = 6.dp), placeholder = "Find an app")
                // for now, or for good: the one control, where the program is picked
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !always, onClick = { always = false }, label = { EuLabel(JUST_ONCE) })
                    FilterChip(selected = always, onClick = { always = true }, label = { EuLabel(ALWAYS) })
                }
                EuSelectable {
                    Text(
                        if (always) "The app you press opens every file of this kind from now on (${c.kind})." else "For this kind (${c.kind})",
                        style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
                    )
                }
                if (mine.isEmpty()) Text(
                    if (q.isBlank()) "No app here says it opens this kind. Any app below may still manage it." else "Nothing matches.",
                    style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(8.dp),
                )
                val appsScroll = rememberScrollState()
                Box(Modifier.heightIn(max = 300.dp)) {
                    Column(Modifier.verticalScroll(appsScroll)) {
                        mine.forEach { a ->
                            FoldRow(a.name, detail = if (a.id == c.defaultId) "Your default for this kind" else a.about, onClick = { onOpen(a, always) })
                            extraRow(a)
                        }
                    }
                    scrollbar(appsScroll)
                }
                if (c.others.isNotEmpty()) FoldedGroups(
                    listOf(FoldGroup("others", "Other apps", rest)), q, itemKey = { it.id },
                    maxHeight = 200.dp, noMatchText = "",
                ) { a -> FoldRow(a.name, detail = a.about, onClick = { onOpen(a, always) }) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { EuLabel("Cancel") } },
    )
}

const val JUST_ONCE = "Just this once"
const val ALWAYS = "Always"
