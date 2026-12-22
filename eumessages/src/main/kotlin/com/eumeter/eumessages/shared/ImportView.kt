package com.eumeter.eumessages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuTopBar

/** What the import screen starts from and says (plain, so it can be tested). */
object ImportWords {
    const val NOBODY = "\u0000nobody"

    /** Who the person is, where the file itself says so: Signal's export names them "You"; of two people, the one the chat is not named after. */
    fun me(export: ChatExport): String? = when {
        export.signal && "You" in export.participants -> "You"
        export.participants.size == 2 && export.title in export.participants -> export.participants.first { it != export.title }
        else -> null
    }

    /** "12 messages, 2026/01/02 to 2026/03/04, 3 pictures." */
    fun summary(export: ChatExport, pictures: Int): String =
        "${export.messages.size} messages, ${com.eumeter.common.EuDate.date(export.messages.first().time)} to ${com.eumeter.common.EuDate.date(export.messages.last().time)}" +
            if (pictures > 0) ", $pictures pictures." else "."

    /** What bringing in Signal's whole history says when it is done ([r] null = the file could not be read). */
    fun signalSaid(r: Imported?): String = if (r == null || r.conversations == 0) "Nothing readable was found in that file."
        else "Brought in ${r.messages} new messages across ${r.conversations} conversations."

    /** The file's messages as the store takes them: the person's own carry no sender; a picture by its kept name, marked used. */
    fun <M> messages(export: ChatExport, me: String, pictures: Map<String, String>, used: MutableSet<String>, make: (sender: String, text: String, time: Long, out: Boolean, media: String?) -> M): List<M> =
        export.messages.map { m ->
            val out = m.sender == me
            make(if (out) "" else m.sender, m.text, m.time, out, m.attachment?.let { pictures[it] }?.also { used += it })
        }
}

/**
 * IMPORT A CHAT (the phone's screen and the computer's): the one question an export cannot answer itself, which
 * of the names in it is the person's own (the file calls everyone by name, them included), and the conversation
 * it joins. [import] is given who they are ([ImportWords.NOBODY] = none of them) and the conversation's name.
 */
@Composable
fun ImportView(export: ChatExport, pictures: Int, working: Boolean, cancel: () -> Unit, import: (me: String, title: String) -> Unit) {
    val two = export.participants.size == 2
    // the answer chosen and the name typed stay through a rotation
    var me by rememberSaveable { mutableStateOf(ImportWords.me(export)) }
    var title by rememberSaveable { mutableStateOf(export.title ?: "") }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize()) {
        EuTopBar("Import a chat", onBack = { if (!working) cancel() })
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)) {
            item {
                Text(ImportWords.summary(export, pictures), style = MaterialTheme.typography.bodyMedium, color = muted)
                Spacer(Modifier.height(18.dp))
                Text("Conversation", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                EuOutlinedTextField(title, { title = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Its name") })
                Text("Joins the conversation of this name if eumessages already has one. Messages already here are not doubled.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = muted)
                Spacer(Modifier.height(18.dp))
                Text("Which of these is you?", style = MaterialTheme.typography.titleMedium)
            }
            items(export.participants + ImportWords.NOBODY) { name ->
                Row(
                    Modifier.fillMaxWidth().clickable {
                        me = name
                        if (title.isBlank() && two && name != ImportWords.NOBODY) title = export.participants.first { it != name }
                    }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = me == name, onClick = null, modifier = Modifier.padding(10.dp))
                    Text(if (name == ImportWords.NOBODY) "None of them" else name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (name == ImportWords.NOBODY) muted else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = !working, onClick = cancel) { EuLabel("Cancel") }
            Spacer(Modifier.width(8.dp))
            Button(enabled = !working && me != null && title.isNotBlank(), onClick = { import(me!!, title.trim()) }) { EuLabel(if (working) "Importing…" else "Import") }
        }
    }
}
